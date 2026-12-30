package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.nbt.*;
import net.minecraft.world.level.Level;

import java.util.*;

/** Physical desks on one carriage. Only the locomotive controller forwards their contacts to TCS. */
public final class CabDevice implements CarriageDeviceSystem {
    private final CarriageDeviceManager manager;
    private final Map<UUID, CabState> states = new LinkedHashMap<>();
    private final Map<UUID, MountedCabDevices.Mounted> mounted = new LinkedHashMap<>();

    public CabDevice(CarriageDeviceManager manager) {
        this.manager = manager;
    }

    public CabState state(UUID id) {
        return states.get(id);
    }

    public Set<UUID> cabs() {
        return Set.copyOf(mounted.keySet());
    }

    Collection<MountedCabDevices.Mounted> desks() {
        return Collections.unmodifiableCollection(mounted.values());
    }

    public void removeCab(UUID id) {
        states.remove(id);
        mounted.remove(id);
    }

    void key(net.minecraft.server.level.ServerPlayer player, UUID id, boolean insert) {
        var here = mounted.get(id);
        if (here == null) return;
        boolean occupied = states.entrySet().stream().anyMatch(e -> !e.getKey().equals(id) && e.getValue().keyed());
        DriverKey.exchange(player, states.get(id), insert, occupied,
                () -> here.write("Cab", CabPersistence.write(states.get(id))));
    }

    public boolean control(UUID id, int handle, int value) {
        var state = states.get(id);
        var equipment = mounted.get(id);
        if (state == null || equipment == null || !state.control(handle, value)) return false;
        equipment.write("Cab", CabPersistence.write(state));
        return true;
    }

    @Override
    public void scan(Level level) {
        if (level == null || level.isClientSide) return;
        var present = new HashSet<UUID>();
        var observation = MountedCabDevices.observe(manager, level);
        for (var equipment : observation.mounted()) {
            if (equipment.type() != null
                    || !(equipment.state().getBlock() instanceof DeviceContainer container)
                    || !container.controls()) continue;
            UUID id = equipment.id();
            present.add(id);
            mounted.put(id, equipment);
            states.computeIfAbsent(id, key -> CabPersistence.read(
                    equipment.nbt().getCompound("Cab"), level.registryAccess()));
        }
        if (!observation.observed()) return;
        states.keySet().retainAll(present);
        mounted.keySet().retainAll(present);
    }

    @Override
    public void suspended() {
        mounted.clear();
    }

    @Override
    public void notifyDisassemble(
            net.minecraft.core.Direction direction, net.minecraft.core.BlockPos position) {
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
        mounted.clear();
        states.clear();
        for (var item : tag.getList("Cabs", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) item;
            states.put(entry.getUUID("Id"), CabPersistence.read(entry));
        }
    }
}
