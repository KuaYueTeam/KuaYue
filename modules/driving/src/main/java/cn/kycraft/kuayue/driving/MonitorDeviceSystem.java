package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.content.equipment.InstalledDevice;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.security.CarriageEventBus;
import cn.kycraft.lattice.create.registration.train.TrainDeviceReg;

import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.Level;

import java.util.*;

/**
 * CDS owns installed item runtimes. Factories and carrier persistence are explicit contributions.
 */
public final class MonitorDeviceSystem implements CarriageDeviceSystem {
    private static final CarriageEventBus.Type<String> INDICATION =
            new CarriageEventBus.Type<>(
                    net.minecraft.resources.ResourceLocation.parse("kuayue:device_indication"),
                    String.class,
                    true);

    private record Binding(
            TrainDeviceLocation location,
            TrainDeviceReg.Connection connection,
            CarriageEventBus.Port info) {
        void close() {
            info.close();
            connection.close();
        }
    }

    private final Map<UUID, Binding> bindings = new HashMap<>();
    private final DeviceIndicators indicators = new DeviceIndicators();
    private final Map<UUID, TrainDeviceReg<?>.Instance> devices = new LinkedHashMap<>();
    private final Map<UUID, MountedCabDevices.Mounted> mounted = new LinkedHashMap<>();

    private final CarriageDeviceManager manager;

    public MonitorDeviceSystem(CarriageDeviceManager manager) {
        this.manager = manager;
    }

    public InstalledDevice device(UUID id) {
        var instance = devices.get(id);
        return instance == null ? null : instance.runtime();
    }

    public List<LkjMonitorHost> hosts() {
        return devices.values().stream()
                .map(i -> i.runtime())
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
                .map(i -> i.runtime())
                .filter(CollectorDevice.class::isInstance)
                .map(CollectorDevice.class::cast)
                .map(CollectorDevice::collector)
                .toList();
    }

    public void removeDevice(TrainDeviceLocation location, UUID id) {
        var entry = mounted.get(id);
        manager.check(location);
        if (entry == null || !entry.carriageId().equals(location.carriageId()))
            throw new IllegalArgumentException("设备不属于本车厢");
        release(id);
        mounted.remove(id);
        manager.store().remove("Device/" + id);
    }

    /**
     * Flushes any live runtime state back to its container item and detaches the device from this
     * carriage. Used when a real world container block on an external carrier is broken or
     * wrenched; safe if the device was never scanned on this tick.
     */
    public void detachDevice(TrainDeviceLocation location, UUID id) {
        manager.check(location);
        var entry = mounted.get(id);
        if (entry != null) {
            if (!entry.carriageId().equals(location.carriageId()))
                throw new IllegalArgumentException("设备不属于本车厢");
            flush(id);
            release(id);
            mounted.remove(id);
        }
        manager.store().remove("Device/" + id);
    }

    private void release(UUID id) {
        var binding = bindings.remove(id);
        var instance = devices.remove(id);
        try {
            instance.runtime().removed();
        } finally {
            if (binding != null) binding.close();
        }
    }

    public void flush(UUID id) {
        var runtime = device(id);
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
    public void scan(Level level) {
        if (level == null || level.isClientSide) return;
        reconcile(MountedCabDevices.observe(manager, level));
    }

    @Override
    public void updateInputs(Level level) {
        if (level == null || level.isClientSide) return;
        devices.values().forEach(d -> d.inputs(level.getGameTime()));
    }

    void reconcile(MountedCabDevices.Observation observation) {
        var present = new HashSet<UUID>();
        for (var entry : observation.mounted()) {
            if (entry.type() == null) continue;
            var id = entry.id();
            present.add(id);
            var old = mounted.put(id, entry);
            if (old != null && !old.type().id().equals(entry.type().id())) {
                release(id);
                manager.store().remove("Device/" + id);
            }
            var store = manager.store();
            TrainDeviceReg<?>.Instance runtime =
                    store.get(
                            "Device/" + id,
                            () -> {
                                var saved = store.saved("Device/" + id);
                                return TrainDeviceReg.find(entry.type())
                                        .create(id, saved.isEmpty() ? entry.nbt() : saved);
                            });
            devices.put(id, runtime);
            store.persist("Device/" + id, runtime.runtime()::save);
        }
        for (var id : Set.copyOf(mounted.keySet())) {
            if (present.contains(id)) continue;
            if (!observation.observed()) continue;
            release(id);
            mounted.remove(id);
            manager.store().remove("Device/" + id);
        }
        // Bring the host ports online before any display chooses one, regardless of scan order.
        bind(observation, false);
        bind(observation, true);
    }

    private void bind(MountedCabDevices.Observation observation, boolean instruments) {
        for (var entry : observation.mounted()) {
            if (entry.type() == null) continue;
            var runtime = devices.get(entry.id());
            if ((runtime.runtime() instanceof InstrumentRuntime) != instruments) continue;
            var location = entry.location();
            var old = bindings.get(entry.id());
            var mount = new TrainDeviceReg.Mount(entry.id(), manager.trainManager(), location);
            if (old == null
                    || !old.location().carriageId().equals(location.carriageId())
                    || !old.location().position().equals(location.position())) {
                if (old != null) old.close();
                bindings.put(
                        entry.id(),
                        new Binding(
                                location,
                                runtime.mount(mount),
                                manager.information().attach(location, entry.id(), entry.title())));
            } else if (!old.location().sameRouting(location)) {
                old.info().relocate(location);
                bindings.put(entry.id(), new Binding(location, old.connection(), old.info()));
                runtime.refresh(mount);
            } else {
                // A sibling host may have come online or an existing bus port may have expired.
                runtime.refresh(mount);
            }
        }
    }

    public void flushAll() {
        for (var id : List.copyOf(devices.keySet())) flush(id);
    }

    @Override
    public void updateMonitors(Level level) {
        if (level == null || level.isClientSide) return;
        devices.values().forEach(d -> d.monitors(level.getGameTime()));
        indicators.update(
                manager.trainManager(), mounted.values(), this::device, level.getGameTime());
        for (var entry : mounted.values()) {
            var runtime = devices.get(entry.id());
            if (level instanceof net.minecraft.server.level.ServerLevel server
                    && runtime.runtime() instanceof DeviceRuntime device) device.carrierTick(server);
            if (runtime.runtime().consumePersistenceDirty()) flush(entry.id());
            var binding = bindings.get(entry.id());
            if (binding != null && level.getGameTime() % 20 == 0) {
                var state = runtime.runtime().status();
                binding.info.emit(
                        INDICATION,
                        state.message().isBlank() ? state.lamp().name() : state.message(),
                        level.getGameTime());
            }
        }
        manager.security().dispatch(manager.location(BlockPos.ZERO), level.getGameTime());
    }

    @Override
    public void rerouted() {
        for (var id : List.copyOf(bindings.keySet())) {
            var old = bindings.get(id);
            if (old == null) continue;
            var nextLocation = manager.location(old.location().position());
            old.info().relocate(nextLocation);
            bindings.put(id, new Binding(nextLocation, old.connection(), old.info()));
            var runtime = devices.get(id);
            if (runtime != null) {
                runtime.refresh(
                        new TrainDeviceReg.Mount(id, manager.trainManager(), nextLocation));
            }
        }
    }

    @Override
    public void suspended() {
        bindings.values().forEach(Binding::close);
        bindings.clear();
    }

    @Override
    public void notifyDisassemble(Direction direction, BlockPos position) {
        flushAll();
        for (var id : List.copyOf(devices.keySet())) devices.get(id).runtime().close();
        bindings.values().forEach(Binding::close);
        bindings.clear();
        devices.clear();
        mounted.clear();
    }
}
