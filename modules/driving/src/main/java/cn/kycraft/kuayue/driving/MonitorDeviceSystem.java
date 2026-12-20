package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState;
import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.Level;

import java.util.*;

/**
 * TDS owns installed item runtimes. Factories and carrier persistence are explicit contributions.
 */
public final class MonitorDeviceSystem extends TrainDeviceSystem {
    private final DeviceIndicators indicators = new DeviceIndicators();
    private final Map<UUID, DeviceRuntime> devices = new LinkedHashMap<>();
    private final Map<UUID, MountedCabDevices.Mounted> mounted = new LinkedHashMap<>();

    public MonitorDeviceSystem(TrainDeviceManager manager) {
        super(manager);
    }

    public DeviceRuntime device(UUID id) {
        return devices.get(id);
    }

    public List<LkjMonitorHost> hosts() {
        return devices.values().stream()
                .filter(HostDevice.class::isInstance)
                .map(HostDevice.class::cast)
                .map(HostDevice::host)
                .toList();
    }

    public List<LkjMonitorHost> hosts(UUID carriageId) {
        return hosts().stream()
                .filter(
                        h ->
                                mounted.containsKey(h.id())
                                        && mounted.get(h.id()).carriageId().equals(carriageId))
                .toList();
    }

    public LkjMonitorHost host(UUID carriageId, UUID hostId) {
        return hosts(carriageId).stream()
                .filter(h -> h.id().equals(hostId))
                .findFirst()
                .orElse(null);
    }

    public List<SignalCollector> collectors() {
        return devices.values().stream()
                .filter(CollectorDevice.class::isInstance)
                .map(CollectorDevice.class::cast)
                .map(CollectorDevice::collector)
                .toList();
    }

    public void removeDevice(TrainDeviceLocation location, UUID id) {
        var entry = mounted.get(id);
        if (entry == null || !entry.carriageId().equals(location.carriageId()))
            throw new IllegalArgumentException("设备不属于本车厢");
        devices.remove(id).removed();
        mounted.remove(id);
        ((CarriageDeviceState) entry.carriage()).lattice$deviceState().remove("Device/" + id);
    }

    public void flush(UUID id) {
        var runtime = devices.get(id);
        var entry = mounted.get(id);
        if (runtime != null && entry != null) entry.save(runtime.save());
    }

    public void insulatedPassage(AxleReference reference, UUID insulator) {
        if (!reference.forwardReference() && !reference.reverseReference()) return;
        UUID event =
                UUID.nameUUIDFromBytes(
                        (reference.carriageId()
                                        + "/"
                                        + insulator
                                        + "/"
                                        + reference.tick()
                                        + "/"
                                        + reference.direction())
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for (var collector : collectors())
            if (mounted.get(collector.id()).carriageId().equals(reference.carriageId()))
                collector.referenceBogiePassed(event, reference);
    }

    @Override
    public void updateInputs(Level level) {
        if (level == null || level.isClientSide) return;
        reconcile(MountedCabDevices.observe(manager, level));
        devices.values().forEach(d -> d.updateInputs(level.getGameTime()));
    }

    void reconcile(MountedCabDevices.Observation observation) {
        var present = new HashSet<UUID>();
        for (var entry : observation.mounted()) {
            if (entry.type() == null) continue;
            var id = entry.id();
            present.add(id);
            var old = mounted.put(id, entry);
            if (old != null && !old.type().id().equals(entry.type().id())) {
                devices.remove(id).removed();
                ((CarriageDeviceState) old.carriage()).lattice$deviceState().remove("Device/" + id);
            }
            var store = ((CarriageDeviceState) entry.carriage()).lattice$deviceState();
            DeviceRuntime runtime =
                    store.get(
                            "Device/" + id,
                            () -> {
                                var saved = store.saved("Device/" + id);
                                return entry.type()
                                        .factory()
                                        .apply(id, saved.isEmpty() ? entry.nbt() : saved);
                            });
            devices.put(id, runtime);
            store.persist("Device/" + id, runtime::save);
        }
        for (var id : Set.copyOf(mounted.keySet())) {
            if (present.contains(id)) continue;
            var entry = mounted.get(id);
            var runtime = devices.get(id);
            if (!observation.observedCarriages().contains(entry.carriageId())
                    && observation.carriages().contains(entry.carriageId())) {
                // Carriage is still on the train (unloaded chunk / cross-dimension); keep registered
                // and do not call close() so LKJ does not trigger spurious emergency FAULT.
                continue;
            }
            devices.remove(id);
            mounted.remove(id);
            if (observation.observedCarriages().contains(entry.carriageId())) {
                runtime.removed();
                ((CarriageDeviceState) entry.carriage())
                        .lattice$deviceState()
                        .remove("Device/" + id);
            } else runtime.detach();
        }
        // All sibling devices must be visible before any instrument chooses a host.
        for (var entry : observation.mounted())
            if (entry.type() != null)
                devices.get(entry.id())
                        .connect(new DeviceRuntime.Context(manager, entry.location()));
    }

    public void flushAll() {
        for (var id : List.copyOf(devices.keySet())) flush(id);
    }

    @Override
    public void updateMonitors(Level level) {
        if (level == null || level.isClientSide) return;
        devices.values().forEach(d -> d.updateMonitors(level.getGameTime()));
        indicators.update(manager, mounted.values(), devices::get, level.getGameTime());
        var delivered = new HashSet<UUID>();
        for (var entry : mounted.values()) {
            var runtime = devices.get(entry.id());
            if (runtime.consumePersistenceDirty()) flush(entry.id());
            if (delivered.add(entry.carriageId()))
                manager.security().dispatch(entry.location(), level.getGameTime());
        }
    }

    @Override
    public void notifyDisassemble(Direction direction, BlockPos position) {
        flushAll();
        for (var id : List.copyOf(devices.keySet())) devices.get(id).close();
        devices.clear();
        mounted.clear();
    }
}
