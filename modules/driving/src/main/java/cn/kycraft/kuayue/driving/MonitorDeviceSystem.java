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
            try {
                info.close();
            } finally {
                connection.close();
            }
        }
    }

    private final Map<UUID, Binding> bindings = new HashMap<>();
    private final Set<UUID> ready = new HashSet<>();
    private final DeviceIndicators indicators = new DeviceIndicators();
    private final Map<UUID, TrainDeviceReg<?>.Instance> devices = new LinkedHashMap<>();
    private final Map<UUID, MountedCabDevices.Mounted> mounted = new LinkedHashMap<>();

    private final CarriageDeviceManager manager;

    public MonitorDeviceSystem(CarriageDeviceManager manager) {
        this.manager = manager;
    }

    private boolean attempt(UUID id, String action, Runnable operation) {
        try {
            operation.run();
            manager.store().failure("Device/" + id, action, null);
            return true;
        } catch (RuntimeException failure) {
            manager.store().failure("Device/" + id, action, failure);
            return false;
        }
    }

    InstalledDevice.Status status(UUID id) {
        if (!ready.contains(id)) return new InstalledDevice.Status(InstalledDevice.Lamp.FAULT,
                "设备接线故障", Long.MIN_VALUE);
        if (manager.store().failed("Device/" + id, "save") || manager.store().failed("Device/" + id, "handoff"))
            return new InstalledDevice.Status(InstalledDevice.Lamp.FAULT, "设备保存故障", Long.MIN_VALUE);
        var runtime = device(id);
        if (runtime == null) return InstalledDevice.Status.offline();
        try {
            var value = runtime.status();
            manager.store().failure("Device/" + id, "status", null);
            return value;
        } catch (RuntimeException failure) {
            manager.store().failure("Device/" + id, "status", failure);
            return new InstalledDevice.Status(InstalledDevice.Lamp.FAULT, "设备状态故障", Long.MIN_VALUE);
        }
    }

    public InstalledDevice device(UUID id) {
        var instance = devices.get(id);
        return instance == null ? null : instance.runtime();
    }

    LocomotiveController controller(UUID carriageId) {
        for (var entry : mounted.values()) {
            if (entry.carriageId().equals(carriageId) && ready.contains(entry.id())
                    && device(entry.id()) instanceof LocomotiveController controller) return controller;
        }
        return null;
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
        ready.remove(id);
        var binding = bindings.remove(id);
        var instance = devices.remove(id);
        if (instance != null) attempt(id, "remove", instance.runtime()::removed);
        if (binding != null) attempt(id, "disconnect", binding::close);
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
        // Collectors read the selected cab's physical facing. Resolve it before they sample,
        // regardless of which end of the carriage was scanned first.
        var ids = List.copyOf(devices.keySet());
        long tick = level.getGameTime();
        for (var id : ids)
            if (device(id) instanceof LocomotiveController) input(id, tick);
        for (var id : ids)
            if (!(device(id) instanceof LocomotiveController)) input(id, tick);
    }

    private void input(UUID id, long tick) {
        if (ready.contains(id) && !attempt(id, "input", () -> devices.get(id).inputs(tick)))
            ready.remove(id);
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
            if (devices.containsKey(id)) continue;
            attempt(id, "load", () -> {
                var store = manager.store();
                var key = "Device/" + id;
                TrainDeviceReg<?>.Instance runtime = store.get(key, () -> {
                    var saved = store.saved(key);
                    return TrainDeviceReg.find(entry.type()).create(id, saved.isEmpty() ? entry.nbt() : saved);
                });
                devices.put(id, runtime);
                store.persist(key, runtime.runtime()::save);
            });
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
            if (runtime == null || (runtime.runtime() instanceof InstrumentRuntime) != instruments) continue;
            var id = entry.id();
            ready.remove(id);
            if (attempt(id, "connect", () -> connect(id, entry.location(), entry.title()))) ready.add(id);
        }
    }

    private void connect(UUID id, TrainDeviceLocation location, String title) {
        var old = bindings.get(id);
        var mount = new TrainDeviceReg.Mount(id, manager.trainManager(), location);
        var runtime = devices.get(id);
        if (old != null && old.location().equals(location) && old.info().active()) {
            boolean moving = !old.location().sameRouting(location);
            try {
                runtime.refresh(mount);
                if (moving) {
                    old.info().relocate(location);
                    bindings.put(id, new Binding(location, old.connection(), old.info()));
                }
            } catch (RuntimeException failure) {
                if (moving) {
                    bindings.remove(id);
                    old.close();
                }
                throw failure;
            }
            return;
        }
        if (old != null) {
            bindings.remove(id);
            old.close();
        }
        var connection = runtime.mount(mount);
        try {
            bindings.put(id, new Binding(location, connection, manager.information().attach(location, id, title)));
        } catch (RuntimeException failure) {
            connection.close();
            throw failure;
        }
    }

    public void flushAll() {
        for (var id : List.copyOf(devices.keySet())) attempt(id, "handoff", () -> flush(id));
    }

    /** Collects a complete snapshot first. Only commit to matching physical slots on success. */
    String prepareDisassembly() {
        var snapshot = manager.store().write();
        var errors = manager.store().errors();
        for (var entry : mounted.values()) {
            var key = "Device/" + entry.id();
            if (!devices.containsKey(entry.id()) || errors.containsKey(key + "/save")
                    || !snapshot.contains(key, Tag.TAG_COMPOUND)) return slot(entry);
        }
        for (var name : errors.keySet())
            if (name.endsWith("/load") || name.endsWith("/save")) return name;
        for (var entry : mounted.values()) {
            var id = entry.id();
            if (!attempt(id, "handoff", () -> entry.save(snapshot.getCompound("Device/" + id))))
                return slot(entry);
        }
        return "";
    }

    private static String slot(MountedCabDevices.Mounted entry) {
        return entry.title() + " (" + entry.localPos().toShortString() + ") 槽位 " + (entry.slot() + 1);
    }

    @Override
    public void updateMonitors(Level level) {
        if (level == null || level.isClientSide) return;
        long tick = level.getGameTime();
        for (var id : List.copyOf(devices.keySet())) {
            if (!ready.contains(id)) continue;
            if (!attempt(id, "monitor", () -> devices.get(id).monitors(tick))) ready.remove(id);
        }
        var screens = new HashMap<UUID, ScreenLocation>();
        for (var id : List.copyOf(ready)) {
            if (!attempt(id, "update", () -> {
                var runtime = devices.get(id).runtime();
                if (level instanceof net.minecraft.server.level.ServerLevel server
                        && runtime instanceof DeviceRuntime device) {
                    if (device instanceof InstrumentRuntime) screens.put(id, locate(mounted.get(id)));
                    if (device instanceof CirInstrument radio) {
                        var at = screens.get(id);
                        radio.carrierTick(at == null ? server : at.level(),
                                at == null ? null : BlockPos.containing(at.center()));
                    } else device.carrierTick(server);
                }
                if (runtime.consumePersistenceDirty()
                        || manager.store().failed("Device/" + id, "handoff"))
                    attempt(id, "handoff", () -> flush(id));
                var binding = bindings.get(id);
                if (binding != null && tick % 20 == 0) {
                    var state = status(id);
                    binding.info.emit(INDICATION,
                            state.message().isBlank() ? state.lamp().name() : state.message(), tick);
                }
            })) ready.remove(id);
        }
        indicators.update(manager.trainManager(), mounted.values(), this::device, this::status, tick);
        manager.security().dispatch(manager.location(BlockPos.ZERO), level.getGameTime());
        for (var id : screens.keySet()) {
            if (!ready.contains(id) || !(device(id) instanceof InstrumentRuntime instrument)) continue;
            attempt(id, "screen", () -> {
                CabScreenSync stream;
                if (instrument instanceof LkjInstrument lkj) stream = lkj.broadcast();
                else if (instrument instanceof CirInstrument radio) stream = radio.broadcast();
                else return;
                var at = screens.get(id);
                var entry = mounted.get(id);
                if (at == null) stream.detach(instrument);
                else stream.update(at.level(), at.entity(), at.pos(), at.center(),
                        id, entry.type().id(), entry.slot(), instrument);
            });
        }
    }

    private record ScreenLocation(net.minecraft.server.level.ServerLevel level, int entity,
            BlockPos pos, net.minecraft.world.phys.Vec3 center) {}

    private ScreenLocation locate(MountedCabDevices.Mounted entry) {
        if (entry == null || !(entry.level() instanceof net.minecraft.server.level.ServerLevel level)) return null;
        var pos = entry.localPos();
        var entity = entry.entity();
        if (entity != null) return entity.isRemoved() ? null
                : new ScreenLocation(level, entity.getId(), pos, entity.toGlobalVector(pos.getCenter(), 1));
        for (var carrier : cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.carriers(
                manager.trainManager())) {
            if (!carrier.location(BlockPos.ZERO).carriageId().equals(entry.carriageId())) continue;
            var absolute = carrier.origin().offset(pos);
            return new ScreenLocation(level, -1, absolute, carrier.worldPosition(absolute));
        }
        return null;
    }

    @Override
    public void rerouted() {
        for (var id : List.copyOf(bindings.keySet())) {
            var old = bindings.get(id);
            if (old == null) continue;
            ready.remove(id);
            if (attempt(id, "connect", () -> connect(id,
                    manager.location(old.location().position()), mounted.get(id).title()))) ready.add(id);
        }
    }

    @Override
    public void suspended() {
        ready.clear();
        for (var id : List.copyOf(bindings.keySet()))
            attempt(id, "disconnect", bindings.remove(id)::close);
    }

    @Override
    public void notifyDisassemble(Direction direction, BlockPos position) {
        for (var id : List.copyOf(devices.keySet()))
            attempt(id, "close", devices.get(id).runtime()::close);
        suspended();
        devices.clear();
        mounted.clear();
    }
}
