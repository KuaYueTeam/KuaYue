package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.nbt.*;
import net.minecraft.world.level.Level;

import java.util.*;

/** Mounted driver inputs. Vehicle motion is exclusively owned by TCS execution adapters. */
public final class CabDevice extends TrainDeviceSystem {
    private static final Map<
                    com.simibubi.create.content.trains.entity.Carriage, Map<UUID, CabState>>
            RUNTIME = new WeakHashMap<>();
    private final Map<UUID, CabState> states = new LinkedHashMap<>();
    private final Map<UUID, TrainCircuitSystem.CabConnection> connections = new HashMap<>();
    private final Map<UUID, MountedCabDevices.Mounted> mounted = new HashMap<>();

    public CabDevice(TrainDeviceManager manager) {
        super(manager);
    }

    public CabState state(UUID id) {
        return states.get(id);
    }

    public Set<UUID> cabs() {
        return Set.copyOf(connections.keySet());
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
    public void updateInputs(Level level) {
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
            if (previous != null
                    && (!previous.location().trainId().equals(equipment.location().trainId())
                            || previous.location().carriageIndex()
                                    != equipment.location().carriageIndex()
                            || !previous.localPos().equals(equipment.localPos()))) {
                var old = connections.remove(id);
                if (old != null) old.close();
            }
            var state =
                    RUNTIME.computeIfAbsent(equipment.carriage(), key -> new HashMap<>())
                            .computeIfAbsent(
                                    id,
                                    key ->
                                            states.getOrDefault(
                                                    id,
                                                    CabPersistence.read(
                                                            equipment.nbt().getCompound("Cab"),
                                                            level.registryAccess())));
            states.put(id, state);
            String label = "驾驶台 " + (++index);
            var connection =
                    connections.computeIfAbsent(
                            id,
                            key -> manager.circuit().registerCab(equipment.location(), key, label));
            // FACING points from the panel toward its driver; the driver's view is opposite.
            connection.placement(equipment.state().getValue(CabBlock.FACING).getOpposite());
            connection.submit(state.input());
        }
        connections
                .entrySet()
                .removeIf(
                        entry -> {
                            if (present.contains(entry.getKey())) return false;
                            var previous = mounted.get(entry.getKey());
                            if (previous != null
                                    && observation.carriages().contains(previous.carriageId())
                                    && !observation
                                            .observedCarriages()
                                            .contains(previous.carriageId())) return false;
                            if (previous != null
                                    && (!observation.carriages().contains(previous.carriageId())
                                            || observation
                                                    .observedCarriages()
                                                    .contains(previous.carriageId()))) {
                                states.remove(entry.getKey());
                                var runtime = RUNTIME.get(previous.carriage());
                                if (runtime != null) {
                                    runtime.remove(entry.getKey());
                                    if (runtime.isEmpty()) RUNTIME.remove(previous.carriage());
                                }
                            }
                            entry.getValue().close();
                            mounted.remove(entry.getKey());
                            return true;
                        });
    }

    @Override
    public void notifyDisassemble(net.minecraft.core.Direction direction, net.minecraft.core.BlockPos position) {
        for (var previous : mounted.values()) {
            var runtime = RUNTIME.remove(previous.carriage());
            if (runtime != null) runtime.clear();
        }
        connections.values().forEach(TrainCircuitSystem.CabConnection::close);
        connections.clear();
        mounted.clear();
        states.clear();
    }

    @Override
    protected void writeData(CompoundTag tag) {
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
    protected void readData(CompoundTag tag, int version) {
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
