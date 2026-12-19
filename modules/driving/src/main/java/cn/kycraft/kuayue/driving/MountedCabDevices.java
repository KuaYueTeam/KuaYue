package cn.kycraft.kuayue.driving;

import com.simibubi.create.content.trains.entity.*;

import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.*;

/** Carrier adapters expose read/write handles. Device semantics come from installed item types. */
public final class MountedCabDevices {
    private MountedCabDevices() {}

    public record Observation(
            List<Mounted> mounted, Set<UUID> carriages, Set<UUID> observedCarriages) {}

    public record Mounted(
            UUID id,
            UUID carriageId,
            BlockPos localPos,
            BlockState state,
            CompoundTag nbt,
            CarriageContraptionEntity entity,
            int slot,
            DeviceType type,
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
            var root = reader.get().copy();
            var layout = (DeviceContainer) state.getBlock();
            var inventory = layout.inventory();
            inventory.read(deviceRoot(root, layout), level.registryAccess());
            if (inventory.entries().stream()
                    .anyMatch(e -> e.id().equals(id) && e.data().equals(value))) return;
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

    private static CompoundTag deviceRoot(CompoundTag root, DeviceContainer layout) {
        if (!layout.controls()) return root;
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

    public static List<Mounted> scan(TrainDeviceManager manager, Level level) {
        return observe(manager, level).mounted();
    }

    private record SlotKey(UUID carriageId, BlockPos localPos, int slot) {}

    private record ContraptionScan(int blockCount, List<BlockPos> positions) {}

    private static int cacheTick = Integer.MIN_VALUE;
    private static final WeakHashMap<TrainDeviceManager, Observation> CACHE = new WeakHashMap<>();
    private static final WeakHashMap<CarriageContraptionEntity, ContraptionScan> CONTAINER_CACHE =
            new WeakHashMap<>();

    public static void invalidate(TrainDeviceManager manager) {
        if (manager != null) CACHE.remove(manager);
    }

    public static Observation observe(TrainDeviceManager manager, Level level) {
        if (manager == null || manager.getTrain() == null || !(level instanceof ServerLevel server))
            return new Observation(List.of(), Set.of(), Set.of());
        int tick = server.getServer().getTickCount();
        if (cacheTick != tick) {
            CACHE.clear();
            cacheTick = tick;
        }
        var cached = CACHE.get(manager);
        if (cached != null) return cached;
        var found = new LinkedHashMap<SlotKey, Mounted>();
        var seenIds = new HashSet<UUID>();
        var carriages = new HashSet<UUID>();
        var observed = new HashSet<UUID>();
        for (var carriage : manager.getTrain().carriages) {
            if (!(carriage instanceof CarriageIdentity identity)
                    || identity.lattice$carriageId() == null) continue;
            var carriageId = identity.lattice$carriageId();
            carriages.add(carriageId);
            carriage.forEachPresentEntity(
                    entity -> {
                        if (entity.isRemoved() || entity.getContraption() == null) return;
                        observed.add(carriageId);
                        var blocks = entity.getContraption().getBlocks();
                        var scan = CONTAINER_CACHE.get(entity);
                        if (scan == null || scan.blockCount() != blocks.size()) {
                            var positions = new ArrayList<BlockPos>();
                            for (var info : blocks.values())
                                if (info.state().getBlock() instanceof DeviceContainer)
                                    positions.add(info.pos().immutable());
                            scan = new ContraptionScan(blocks.size(), List.copyOf(positions));
                            CONTAINER_CACHE.put(entity, scan);
                        }
                        for (var pos : scan.positions()) {
                            var info = blocks.get(pos);
                            if (info == null || !(info.state().getBlock() instanceof DeviceContainer layout))
                                continue;
                            if (layout.controls()) identity(entity, pos);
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
                                        if (current != null
                                                && current.state().getBlock()
                                                        == info.state().getBlock())
                                            entity.getContraption()
                                                    .getBlocks()
                                                    .put(
                                                            pos,
                                                            new StructureBlockInfo(
                                                                    pos,
                                                                    current.state(),
                                                                    tag.copy()));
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
                    });
        }
        for (var carrier : cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.carriers(manager)) {
            var carriageId = carrier.location(BlockPos.ZERO).carriageId();
            carriages.add(carriageId);
            observed.add(carriageId);
            for (var be : carrier.blockEntities()) {
                if (!(be instanceof DeviceContainerEntity container)
                        || !(be.getBlockState().getBlock() instanceof DeviceContainer layout))
                    continue;
                // An external carrier takes runtime ownership from the stationary container.
                container.devices().closeRuntimes();
                var pos = be.getBlockPos().subtract(carrier.origin()).immutable();
                Supplier<CompoundTag> read =
                        () -> {
                            var root = new CompoundTag();
                            if (layout.controls()) {
                                root.putUUID("DeviceId", container.controlIdentity());
                                root.put("Cab", container.controlData());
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
                            if (layout.controls()) {
                                if (tag.hasUUID("DeviceId"))
                                    container.controlIdentity(tag.getUUID("DeviceId"));
                                container.controlData(tag.getCompound("Cab"));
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
        var result =
                new Observation(
                        List.copyOf(found.values()), Set.copyOf(carriages), Set.copyOf(observed));
        CACHE.put(manager, result);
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
        if (layout.controls()) {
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
                            carriage,
                            level,
                            read,
                            write));
        }
        var inventory = layout.inventory();
        inventory.read(deviceRoot(root, layout), level.registryAccess());
        boolean reissued = false;
        for (var item : inventory.entries()) {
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
                            item.type(),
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
