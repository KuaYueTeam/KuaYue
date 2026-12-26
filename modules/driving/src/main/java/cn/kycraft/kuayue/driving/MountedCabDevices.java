package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.content.equipment.DeviceContainer;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;

import com.simibubi.create.content.trains.entity.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/** Carrier adapters expose read/write handles. Device semantics come from installed item types. */
public final class MountedCabDevices implements CarriageDeviceSystem {
    static final CarriageSystemReg<MountedCabDevices> TYPE =
            CarriageSystemReg.create(
                    ResourceLocation.parse("kuayue:mounted_cab_devices"),
                    owner -> new MountedCabDevices());

    private MountedCabDevices() {}

    public record Observation(List<Mounted> mounted, boolean observed) {}

    public record Mounted(
            UUID id,
            UUID carriageId,
            BlockPos localPos,
            BlockState state,
            CompoundTag nbt,
            CarriageContraptionEntity entity,
            int slot,
            cn.kycraft.lattice.registration.lattice.equipment.DeviceReg<?> type,
            String title,
            Carriage carriage,
            Level level,
            Supplier<CompoundTag> reader,
            Consumer<CompoundTag> writer) {
        public TrainDeviceLocation location() {
            return new TrainDeviceLocation(
                    carriage.train.id,
                    carriage.train.carriages.indexOf(carriage),
                    carriageId,
                    localPos);
        }

        public void save(CompoundTag value) {
            if (state == null || level == null) {
                writer.accept(value.copy());
                return;
            }
            var root = reader.get().copy();
            var layout = (DeviceContainer) state.getBlock();
            var inventory = layout.inventory();
            inventory.read(deviceRoot(root, layout), level.registryAccess());
            var item = inventory.entries().stream()
                    .filter(e -> e.slot() == slot && e.id().equals(id) && e.type() == type)
                    .findFirst().orElseThrow(() -> new IllegalStateException("设备已移位"));
            if (item.data().equals(value)) return;
            inventory.state(id, value);
            inventory.write(deviceRoot(root, layout), level.registryAccess());
            writer.accept(root);
        }

        public void write(String key, CompoundTag value) {
            if (slot >= 0) throw new IllegalArgumentException("Use the item state handle");
            var root = reader.get().copy();
            var next = value.copy();
            // Handle updates cannot overwrite newer state written by an installed instrument.
            if (root.getCompound(key).contains(DeviceInventory.KEY))
                next.put(
                        DeviceInventory.KEY, root.getCompound(key).get(DeviceInventory.KEY).copy());
            root.put(key, next);
            writer.accept(root);
        }
    }

    private static boolean isConsole(DeviceContainer layout) {
        return layout instanceof cn.kycraft.kuayue.driving.DeviceContainer cab && cab.controls();
    }

    private static CompoundTag deviceRoot(CompoundTag root, DeviceContainer layout) {
        if (!isConsole(layout)) return root;
        if (!root.contains("Cab")) root.put("Cab", new CompoundTag());
        return root.getCompound("Cab");
    }

    public static UUID identity(UUID carriageId, BlockPos localPos) {
        return UUID.nameUUIDFromBytes(
                ("kuayue:mounted/"
                                + Objects.requireNonNull(carriageId)
                                + "/"
                                + Objects.requireNonNull(localPos).asLong())
                        .getBytes(StandardCharsets.UTF_8));
    }

    public static UUID identity(CarriageContraptionEntity entity, BlockPos pos) {
        if (entity == null || entity.getContraption() == null) return null;
        var info = entity.getContraption().getBlocks().get(pos);
        if (info == null) return null;
        var tag = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
        if (!tag.hasUUID("DeviceId")) {
            tag.putUUID("DeviceId", UUID.randomUUID());
            entity.getContraption()
                    .getBlocks()
                    .put(pos, new StructureBlockInfo(pos, info.state(), tag));
        }
        return tag.getUUID("DeviceId");
    }

    private record SlotKey(UUID carriageId, BlockPos localPos, int slot) {}

    private record ContraptionScan(int blockCount, List<BlockPos> positions) {}

    private int cacheTick;
    private Observation cached;
    private final WeakHashMap<CarriageContraptionEntity, ContraptionScan> positionsByEntity =
            new WeakHashMap<>();

    @Override
    public void suspended() {
        cached = null;
        positionsByEntity.clear();
    }

    @Override
    public void rerouted() {
        suspended();
    }

    @Override
    public void notifyDisassemble(net.minecraft.core.Direction face, BlockPos pos) {
        suspended();
    }

    public static void invalidate(CarriageDeviceManager manager) {
        if (manager != null) TYPE.get(manager).suspended();
    }

    public static Observation observe(CarriageDeviceManager manager, Level level) {
        if (manager == null || !(level instanceof ServerLevel server))
            return new Observation(List.of(), false);
        return TYPE.get(manager).observeCurrent(manager, server);
    }

    private Observation observeCurrent(CarriageDeviceManager manager, ServerLevel level) {
        int tick = level.getServer().getTickCount();
        if (cached != null && cacheTick == tick) return cached;
        var found = new LinkedHashMap<SlotKey, Mounted>();
        var seenIds = new HashSet<UUID>();
        boolean[] observed = {false};
        var carriage = manager.carriage();
        var carriageId = manager.id();
        var physical =
                cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.carriers(
                                manager.trainManager())
                        .stream()
                        .filter(c -> c.carriage() == carriage)
                        .findFirst();
        if (physical.isEmpty()) {
            var hidden = new HashSet<BlockPos>();
            var owners = new LinkedHashMap<BlockPos, CarriageContraptionEntity>();
            carriage.forEachPresentEntity(
                    entity -> {
                        if (entity.isRemoved() || entity.getContraption() == null) return;
                        observed[0] = true;
                        var blocks = entity.getContraption().getBlocks();
                        var scan = positionsByEntity.get(entity);
                        if (scan == null || scan.blockCount() != blocks.size()) {
                            var positions = new ArrayList<BlockPos>();
                            for (var info : blocks.values())
                                if (info.state().getBlock() instanceof DeviceContainer)
                                    positions.add(info.pos().immutable());
                            scan = new ContraptionScan(blocks.size(), List.copyOf(positions));
                            positionsByEntity.put(entity, scan);
                        }
                        for (var pos : scan.positions()) {
                            if (!(entity.getContraption() instanceof CarriageContraption cc)
                                    || !cc.isHiddenInPortal(pos)) owners.putIfAbsent(pos, entity);
                            else hidden.add(pos);
                        }
                    });
            if (!owners.keySet().containsAll(hidden)) observed[0] = false;
            for (var owner : owners.entrySet()) {
                var pos = owner.getKey();
                var entity = owner.getValue();
                var info = entity.getContraption().getBlocks().get(pos);
                if (info == null
                        || !(info.state().getBlock() instanceof DeviceContainer layout))
                    continue;
                if (isConsole(layout)) identity(entity, pos);
                Supplier<CompoundTag> read =
                        () -> {
                            var current = entity.getContraption().getBlocks().get(pos);
                            return current.nbt() == null
                                    ? new CompoundTag()
                                    : current.nbt().copy();
                        };
                Consumer<CompoundTag> write =
                        tag -> {
                            var current = entity.getContraption().getBlocks().get(pos);
                            if (current == null || current.state().getBlock() != info.state().getBlock())
                                throw new IllegalStateException("设备容器已移除");
                            entity.getContraption().getBlocks().put(pos,
                                    new StructureBlockInfo(pos, current.state(), tag.copy()));
                        };
                enumerate(
                        found,
                        seenIds,
                        carriageId,
                        pos,
                        info.state(),
                        entity,
                        carriage,
                        level,
                        read,
                        write);
            }
        } else {
            // External carriers hold real world blocks whose chunks may unload independently.
            // Keep observed=false so reconcile never wipes devices from an unloaded chunk;
            // explicit removal is handled by EquipmentMenu and block onRemove/onSneakWrenched.
            var carrier = physical.get();
            for (var be : carrier.blockEntities()) {
                if (!(be instanceof DeviceContainer.Host container)
                        || !(be.getBlockState().getBlock() instanceof DeviceContainer layout))
                    continue;
                // An external carrier takes runtime ownership from the stationary container.
                container.devices().closeRuntimes();
                var pos = be.getBlockPos().subtract(carrier.origin()).immutable();
                Supplier<CompoundTag> read =
                        () -> {
                            var root = new CompoundTag();
                            if (isConsole(layout)
                                    && container instanceof DeviceContainerEntity console) {
                                root.putUUID("DeviceId", console.controlIdentity());
                                root.put("Cab", console.controlData());
                            }
                            container
                                    .devices()
                                    .write(
                                            deviceRoot(root, layout),
                                            carrier.level().registryAccess());
                            return root;
                        };
                Consumer<CompoundTag> write =
                        tag -> {
                            if (isConsole(layout)
                                    && container instanceof DeviceContainerEntity console) {
                                if (tag.hasUUID("DeviceId"))
                                    console.controlIdentity(tag.getUUID("DeviceId"));
                                console.controlData(tag.getCompound("Cab"));
                            }
                            container
                                    .devices()
                                    .read(
                                            deviceRoot(tag, layout),
                                            carrier.level().registryAccess());
                            container.devicesChanged();
                        };
                enumerate(
                        found,
                        seenIds,
                        carriageId,
                        pos,
                        be.getBlockState(),
                        null,
                        carrier.carriage(),
                        carrier.level(),
                        read,
                        write);
            }
        }
        var result = new Observation(List.copyOf(found.values()), observed[0]);
        cached = result;
        cacheTick = tick;
        return result;
    }

    private static void enumerate(
            Map<SlotKey, Mounted> found,
            Set<UUID> seenIds,
            UUID carriageId,
            BlockPos pos,
            BlockState state,
            CarriageContraptionEntity entity,
            Carriage carriage,
            Level level,
            Supplier<CompoundTag> read,
            Consumer<CompoundTag> write) {
        var layout = (DeviceContainer) state.getBlock();
        var root = read.get();
        if (isConsole(layout)) {
            if (found.containsKey(new SlotKey(carriageId, pos, -1))) return;
            var id = root.getUUID("DeviceId");
            if (!seenIds.add(id)) {
                id = UUID.randomUUID();
                root = root.copy();
                root.putUUID("DeviceId", id);
                write.accept(root);
                seenIds.add(id);
            }
            found.put(
                    new SlotKey(carriageId, pos, -1),
                    new Mounted(
                            id,
                            carriageId,
                            pos,
                            state,
                            root,
                            entity,
                            -1,
                            null,
                            "",
                            carriage,
                            level,
                            read,
                            write));
        }
        var inventory = layout.inventory();
        inventory.read(deviceRoot(root, layout), level.registryAccess());
        boolean reissued = false;
        for (var item : inventory.entries()) {
            if (found.containsKey(new SlotKey(carriageId, pos, item.slot()))) continue;
            var vehicleType = item.type();
            if (cn.kycraft.lattice.create.registration.train.TrainDeviceReg.find(vehicleType)
                    == null) continue;
            var id = item.id();
            var data = item.data();
            if (!seenIds.add(id)) {
                id = inventory.reissueId(item.slot());
                seenIds.add(id);
                reissued = true;
            }
            found.put(
                    new SlotKey(carriageId, pos, item.slot()),
                    new Mounted(
                            id,
                            carriageId,
                            pos,
                            state,
                            data,
                            entity,
                            item.slot(),
                            vehicleType,
                            inventory.title(item.slot()),
                            carriage,
                            level,
                            read,
                            write));
        }
        if (reissued) {
            inventory.write(deviceRoot(root, layout), level.registryAccess());
            write.accept(root);
        }
    }
}
