package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.nbt.*;
import net.minecraft.world.level.Level;

import java.util.*;

/** Mounted driver inputs. Vehicle motion is exclusively owned by TCS execution adapters. */
public final class CabDevice implements CarriageDeviceSystem {
    private final CarriageDeviceManager manager;
    private final Map<UUID, CabState> states = new LinkedHashMap<>();
    private final Map<UUID, TrainCircuitSystem.CabConnection> connections = new HashMap<>();
    private final Map<UUID, MountedCabDevices.Mounted> mounted = new HashMap<>();

    public CabDevice(CarriageDeviceManager manager) {
        this.manager = manager;
    }

    public CabState state(UUID id) {
        return states.get(id);
    }

    public Set<UUID> cabs() {
        return Set.copyOf(connections.keySet());
    }

    public void removeCab(UUID id) {
        states.remove(id);
        mounted.remove(id);
        var connection = connections.remove(id);
        if (connection != null) connection.close();
    }

    public boolean control(UUID id, int handle, int value) {
        var state = states.get(id);
        var connection = connections.get(id);
        if (state == null || connection == null || !state.control(handle, value)) return false;
        connection.submit(state.input());
        var equipment = mounted.get(id);
        if (equipment != null) equipment.write("Cab", CabPersistence.write(state));
        return true;
    }

    @Override
    public void scan(Level level) {
        if (level == null || level.isClientSide) return;
        var present = new HashSet<UUID>();
        int index = 0;
        var observation = MountedCabDevices.observe(manager, level);
        for (var equipment : observation.mounted()) {
            if (equipment.type() != null
                    || !(equipment.state().getBlock() instanceof DeviceContainer container)
                    || !container.controls()) continue;
            UUID id = equipment.id();
            present.add(id);
            var previous = mounted.put(id, equipment);
            if (previous != null && !previous.localPos().equals(equipment.localPos())) {
                // Register the replacement first. Its lease supersedes the old position.
                var old = connections.remove(id);
                if (old != null) {
                    var next =
                            manager.circuit()
                                    .registerCab(equipment.location(), id, "驾驶台 " + (index + 1));
                    connections.put(id, next);
                    old.close();
                }
            }
            var state =
                    states.computeIfAbsent(
                            id,
                            key ->
                                    CabPersistence.read(
                                            equipment.nbt().getCompound("Cab"),
                                            level.registryAccess()));
            String label = "驾驶台 " + (++index);
            var connection =
                    connections.computeIfAbsent(
                            id,
                            key -> manager.circuit().registerCab(equipment.location(), key, label));
            // FACING points from the panel toward its driver; the driver's view is opposite.
            connection.placement(equipment.state().getValue(CabBlock.FACING).getOpposite());
            connection.submit(state.input());
        }
        if (!observation.observed()) return;
        states.keySet().retainAll(present);
        mounted.keySet().retainAll(present);
        connections
                .entrySet()
                .removeIf(
                        entry -> {
                            if (present.contains(entry.getKey())) return false;
                            entry.getValue().close();
                            return true;
                        });
    }

    @Override
    public void suspended() {
        connections.clear();
        mounted.clear();
    }

    @Override
    public void rerouted() {
        connections.entrySet().removeIf(e -> !e.getValue().active());
    }

    @Override
    public void notifyDisassemble(
            net.minecraft.core.Direction direction, net.minecraft.core.BlockPos position) {
        connections.values().forEach(TrainCircuitSystem.CabConnection::close);
        connections.clear();
        mounted.clear();
        states.clear();
    }

    @Override
    public void saveCarriage(CompoundTag tag) {
        ListTag cabs = new ListTag();
        states.forEach(
                (id, state) -> {
                    CompoundTag entry = CabPersistence.write(state);
                    entry.putUUID("Id", id);
                    cabs.add(entry);
                });
        tag.put("Cabs", cabs);
    }

    @Override
    public void loadCarriage(CompoundTag tag) {
        connections.values().forEach(TrainCircuitSystem.CabConnection::close);
        connections.clear();
        mounted.clear();
        states.clear();
        for (var item : tag.getList("Cabs", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) item;
            states.put(entry.getUUID("Id"), CabPersistence.read(entry));
        }
    }
}
