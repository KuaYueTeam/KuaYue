package cn.kycraft.kuayue.driving;

import lib.kasuga.create.compat.createconsist.CarriageDeviceState;
import lib.kasuga.create.content.train.device.*;

import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.Level;

import java.util.*;

/** System-side equipment discovery, collection and autonomous monitoring in existing TDS phases. */
public final class MonitorDeviceSystem extends TrainDeviceSystem {
    private final Map<UUID, LkjMonitorHost> hosts = new LinkedHashMap<>();
    private final Map<UUID, SignalCollector> collectors = new LinkedHashMap<>();
    private final Map<UUID, UUID> carriages = new HashMap<>();
    private List<MountedCabDevices.Mounted> mounted = List.of();

    public MonitorDeviceSystem(TrainDeviceManager manager) {
        super(manager);
    }

    public List<LkjMonitorHost> hosts() {
        return List.copyOf(hosts.values());
    }

    public List<LkjMonitorHost> hosts(UUID carriageId) {
        return hosts.values().stream()
                .filter(h -> carriageId.equals(carriages.get(h.id())))
                .toList();
    }

    public LkjMonitorHost host(UUID carriageId, UUID hostId) {
        return carriageId.equals(carriages.get(hostId)) ? hosts.get(hostId) : null;
    }

    public List<SignalCollector> collectors() {
        return List.copyOf(collectors.values());
    }

    public void removeDevice(TrainDeviceLocation location, UUID id) {
        if (!location.carriageId().equals(carriages.get(id)))
            throw new IllegalArgumentException("设备不属于本车厢");
        var host = hosts.remove(id);
        if (host != null) host.close();
        var collector = collectors.remove(id);
        if (collector != null) collector.close();
        carriages.remove(id);
        for (var c : manager.getTrain().carriages)
            if (c instanceof lib.kasuga.create.compat.createconsist.CarriageIdentity identity
                    && location.carriageId().equals(identity.kasuga$carriageId()))
                ((CarriageDeviceState) c).kasuga$deviceState().remove("Lkj/" + id);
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
        for (var collector : collectors.values())
            if (reference.carriageId().equals(carriages.get(collector.id())))
                collector.referenceBogiePassed(event, reference);
    }

    @Override
    public void updateInputs(Level level) {
        if (level == null || level.isClientSide) return;
        reconcile(MountedCabDevices.observe(manager, level));
        for (var collector : collectors.values())
            collector.publish(manager.getTrain(), level.getGameTime());
    }

    void reconcile(MountedCabDevices.Observation observation) {
        mounted = observation.mounted().stream().filter(block -> block.kind() != null).toList();
        Set<UUID> present = new HashSet<>();
        for (var block : mounted) {
            UUID id = block.id();
            present.add(id);
            carriages.put(id, block.carriageId());
            var location = block.location();
            if (block.kind() == MonitorEquipmentBlock.Kind.HOST) {
                var collector = collectors.remove(id);
                if (collector != null) collector.close();
                var store = ((CarriageDeviceState) block.carriage()).kasuga$deviceState();
                var memory =
                        store.get(
                                "Lkj/" + id,
                                () -> {
                                    var saved = store.saved("Lkj/" + id);
                                    return hosts.containsKey(id)
                                            ? hosts.get(id).memory()
                                            : new LkjMonitorHost(
                                                            id,
                                                            saved.isEmpty()
                                                                    ? block.nbt()
                                                                            .getCompound(
                                                                                    MonitorEquipmentBlockEntity
                                                                                            .DATA)
                                                                    : saved)
                                                    .memory();
                                });
                var host = hosts.computeIfAbsent(id, key -> new LkjMonitorHost(key, memory));
                host.connect(manager.circuit(), manager.security(), location);
                store.persist("Lkj/" + id, host::save);
            } else {
                var host = hosts.remove(id);
                if (host != null) host.close();
                var collector = collectors.get(id);
                if (collector == null || collector.kind() != block.kind()) {
                    if (collector != null) collector.close();
                    collector = new SignalCollector(id, block.kind());
                    collectors.put(id, collector);
                }
                collector.connect(manager.security(), location);
            }
        }
        for (UUID id : Set.copyOf(carriages.keySet())) {
            if (present.contains(id)) continue;
            UUID carriage = carriages.get(id);
            if (!observation.carriages().contains(carriage)) {
                // The physical carriage owns its memory. Mechanical transfer is not removal.
                var host = hosts.remove(id);
                if (host != null) host.detach();
                var collector = collectors.remove(id);
                if (collector != null) collector.close();
                carriages.remove(id);
                continue;
            }
            var host = hosts.get(id);
            if (host != null) host.close();
            var collector = collectors.get(id);
            if (collector != null) collector.close();
            if (observation.observedCarriages().contains(carriage)) {
                hosts.remove(id);
                collectors.remove(id);
                carriages.remove(id);
                for (var c : manager.getTrain().carriages)
                    if (c
                                    instanceof
                                    lib.kasuga.create.compat.createconsist.CarriageIdentity identity
                            && carriage.equals(identity.kasuga$carriageId()))
                        ((CarriageDeviceState) c).kasuga$deviceState().remove("Lkj/" + id);
            }
        }
    }

    @Override
    public void updateMonitors(Level level) {
        if (level == null || level.isClientSide) return;
        for (var host : hosts.values()) host.tick(level.getGameTime());
        Set<UUID> delivered = new HashSet<>();
        for (var block : mounted) {
            var host = hosts.get(block.id());
            if (host != null && host.consumePersistenceDirty())
                block.write(MonitorEquipmentBlockEntity.DATA, host.save());
            if (delivered.add(block.carriageId()))
                manager.security().dispatch(block.location(), level.getGameTime());
        }
    }

    @Override
    public void notifyDisassemble(Direction direction, BlockPos position) {
        for (var block : mounted) {
            var host = hosts.get(block.id());
            if (host != null) block.write(MonitorEquipmentBlockEntity.DATA, host.save());
        }
        hosts.values().forEach(LkjMonitorHost::close);
        collectors.values().forEach(SignalCollector::close);
        hosts.clear();
        collectors.clear();
        carriages.clear();
        mounted = List.of();
    }

    @Override
    protected void writeData(CompoundTag data) {
        ListTag entries = new ListTag();
        for (var host : hosts.values()) {
            var entry = host.save();
            entry.putUUID("Id", host.id());
            entry.putUUID("Carriage", carriages.get(host.id()));
            entries.add(entry);
        }
        data.put("Hosts", entries);
    }

    @Override
    protected void readData(CompoundTag data, int version) {
        notifyDisassemble(Direction.NORTH, BlockPos.ZERO);
        for (Tag value : data.getList("Hosts", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) value;
            UUID id = entry.getUUID("Id");
            hosts.put(id, new LkjMonitorHost(id, entry));
            carriages.put(id, entry.getUUID("Carriage"));
        }
    }
}
