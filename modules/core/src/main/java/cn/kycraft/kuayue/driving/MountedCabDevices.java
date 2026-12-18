package cn.kycraft.kuayue.driving;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import lib.kasuga.create.compat.createconsist.CarriageIdentity;
import lib.kasuga.create.content.train.device.TrainDeviceLocation;
import lib.kasuga.create.content.train.device.TrainDeviceManager;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** Loaded physical equipment, independent of player menus and train/consist indices. */
public final class MountedCabDevices {
    private MountedCabDevices() {}

    private static int cacheTick = Integer.MIN_VALUE;
    private static final WeakHashMap<TrainDeviceManager, Observation> CACHE = new WeakHashMap<>();

    /** A missing block is removed only when its carriage was actually inspected this tick. */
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
            MonitorEquipmentBlock.Kind kind,
            com.simibubi.create.content.trains.entity.Carriage carriage,
            Level level,
            java.util.function.Supplier<CompoundTag> reader,
            java.util.function.Consumer<CompoundTag> writer) {
        public Mounted(
                UUID id,
                UUID carriageId,
                BlockPos localPos,
                BlockState state,
                CompoundTag nbt,
                CarriageContraptionEntity entity,
                int slot,
                MonitorEquipmentBlock.Kind kind) {
            this(
                    id,
                    carriageId,
                    localPos,
                    state,
                    nbt,
                    entity,
                    slot,
                    kind,
                    entity == null ? null : entity.getCarriage(),
                    entity == null ? null : entity.level(),
                    null,
                    null);
        }

        public Mounted(
                UUID id,
                UUID carriageId,
                BlockPos localPos,
                BlockState state,
                CompoundTag nbt,
                CarriageContraptionEntity entity) {
            this(
                    id,
                    carriageId,
                    localPos,
                    state,
                    nbt,
                    entity,
                    -1,
                    state.getBlock() instanceof MonitorEquipmentBlock equipment
                            ? equipment.kind()
                            : null);
        }

        public TrainDeviceLocation location() {
            var carriage = carriage();
            return new TrainDeviceLocation(
                    carriage.train.id,
                    carriage.train.carriages.indexOf(carriage),
                    carriageId,
                    localPos);
        }

        /** Writes through to the moving block so its data travels with this carriage. */
        public void write(String key, CompoundTag value) {
            if (writer != null) {
                var tag = reader.get().copy();
                if (slot < 0) tag.put(key, value.copy());
                else {
                    var modules =
                            new java.util.ArrayList<>(EquipmentCabinetBlockEntity.decode(tag));
                    for (int i = 0; i < modules.size(); i++) {
                        var module = modules.get(i);
                        if (module.id().equals(id)) {
                            var data = module.data().copy();
                            data.put(key, value.copy());
                            modules.set(
                                    i,
                                    new IMultiSystemProvider.Module(id, kind, data, module.slot()));
                        }
                    }
                    EquipmentCabinetBlockEntity.encode(tag, modules);
                }
                writer.accept(tag);
                return;
            }
            var contraption = entity.getContraption();
            if (contraption == null) return;
            var info = contraption.getBlocks().get(localPos);
            if (info == null || info.state().getBlock() != state.getBlock()) return;
            if (slot >= 0) {
                var tag = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
                var modules = new java.util.ArrayList<>(EquipmentCabinetBlockEntity.decode(tag));
                for (int i = 0; i < modules.size(); i++) {
                    var module = modules.get(i);
                    if (!module.id().equals(id)) continue;
                    var data = module.data().copy();
                    data.put(key, value.copy());
                    modules.set(i, new IMultiSystemProvider.Module(id, kind, data, module.slot()));
                    EquipmentCabinetBlockEntity.encode(tag, modules);
                    contraption
                            .getBlocks()
                            .put(localPos, new StructureBlockInfo(localPos, info.state(), tag));
                    return;
                }
                return;
            }
            if (info.nbt() != null && value.equals(info.nbt().get(key))) return;
            var tag = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
            tag.put(key, value.copy());
            contraption
                    .getBlocks()
                    .put(localPos, new StructureBlockInfo(localPos, info.state(), tag));
        }
    }

    public static UUID identity(UUID carriageId, BlockPos localPos) {
        Objects.requireNonNull(carriageId);
        Objects.requireNonNull(localPos);
        return UUID.nameUUIDFromBytes(
                ("kuayue:mounted/" + carriageId + "/" + localPos.asLong())
                        .getBytes(StandardCharsets.UTF_8));
    }

    /** Missing stable carriage identity is unavailable; never substitute the train or index. */
    public static UUID identity(CarriageContraptionEntity entity, BlockPos localPos) {
        if (entity == null
                || !(entity.getCarriage() instanceof CarriageIdentity identity)
                || identity.kasuga$carriageId() == null) return null;
        var info =
                entity.getContraption() == null
                        ? null
                        : entity.getContraption().getBlocks().get(localPos);
        if (info == null) return null;
        var tag = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
        if (!tag.hasUUID("DeviceId")) {
            tag.putUUID("DeviceId", UUID.randomUUID());
            entity.getContraption()
                    .getBlocks()
                    .put(localPos, new StructureBlockInfo(localPos, info.state(), tag));
        }
        return tag.getUUID("DeviceId");
    }

    private static CompoundTag externalData(net.minecraft.world.level.block.entity.BlockEntity be) {
        var tag = new CompoundTag();
        if (be instanceof CabBlockEntity cab) {
            tag.putUUID("DeviceId", cab.deviceId);
            tag.put("Cab", CabPersistence.write(cab.state));
        } else if (be instanceof MonitorEquipmentBlockEntity equipment) {
            tag.putUUID("DeviceId", equipment.deviceId);
            tag.put(MonitorEquipmentBlockEntity.DATA, equipment.data());
        } else if (be instanceof EquipmentCabinetBlockEntity cabinet) tag = cabinet.moduleData();
        return tag;
    }

    private static void writeExternal(
            net.minecraft.world.level.block.entity.BlockEntity be, CompoundTag tag) {
        if (be instanceof CabBlockEntity cab)
            cab.state = CabPersistence.read(tag.getCompound("Cab"));
        else if (be instanceof MonitorEquipmentBlockEntity equipment)
            equipment.data(tag.getCompound(MonitorEquipmentBlockEntity.DATA));
        else if (be instanceof EquipmentCabinetBlockEntity cabinet) cabinet.restoreModules(tag);
        be.setChanged();
    }

    public static List<Mounted> scan(TrainDeviceManager manager, Level level) {
        return observe(manager, level).mounted();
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
        var found = new LinkedHashMap<UUID, Mounted>();
        var carriages = new HashSet<UUID>();
        var observed = new HashSet<UUID>();
        // Include both sides of a dimension transition. A stable device is returned only once.
        for (var carriage : manager.getTrain().carriages) {
            if (!(carriage instanceof CarriageIdentity identity)
                    || identity.kasuga$carriageId() == null) continue;
            UUID carriageId = identity.kasuga$carriageId();
            carriages.add(carriageId);
            carriage.forEachPresentEntity(
                    entity -> {
                        if (entity.isRemoved() || entity.getContraption() == null) return;
                        observed.add(carriageId);
                        for (var info : List.copyOf(entity.getContraption().getBlocks().values())) {
                            if (info.state().getBlock() instanceof EquipmentCabinetBlock) {
                                for (var module :
                                        EquipmentCabinetBlockEntity.decode(
                                                info.nbt() == null
                                                        ? new CompoundTag()
                                                        : info.nbt()))
                                    found.putIfAbsent(
                                            module.id(),
                                            new Mounted(
                                                    module.id(),
                                                    carriageId,
                                                    info.pos().immutable(),
                                                    info.state(),
                                                    module.data(),
                                                    entity,
                                                    module.slot(),
                                                    module.kind()));
                                continue;
                            }
                            if (!(info.state().getBlock() instanceof CabBlock)
                                    && !(info.state().getBlock() instanceof MonitorEquipmentBlock))
                                continue;
                            var pos = info.pos().immutable();
                            UUID id = identity(entity, pos);
                            found.putIfAbsent(
                                    id,
                                    new Mounted(
                                            id,
                                            carriageId,
                                            pos,
                                            info.state(),
                                            entity.getContraption().getBlocks().get(pos).nbt(),
                                            entity));
                        }
                    });
        }
        for (var carrier : lib.kasuga.create.compat.drive.ExternalTrainCarriers.carriers(manager)) {
            var location = carrier.location(BlockPos.ZERO);
            carriages.add(location.carriageId());
            observed.add(location.carriageId());
            for (var be : carrier.blockEntities()) {
                if (!(be instanceof CabBlockEntity)
                        && !(be instanceof MonitorEquipmentBlockEntity)
                        && !(be instanceof EquipmentCabinetBlockEntity)) continue;
                var pos = be.getBlockPos().subtract(carrier.origin()).immutable();
                java.util.function.Supplier<CompoundTag> reader = () -> externalData(be);
                java.util.function.Consumer<CompoundTag> writer = tag -> writeExternal(be, tag);
                if (be instanceof EquipmentCabinetBlockEntity cabinet) {
                    for (var module : cabinet.modules())
                        found.putIfAbsent(
                                module.id(),
                                new Mounted(
                                        module.id(),
                                        location.carriageId(),
                                        pos,
                                        be.getBlockState(),
                                        module.data(),
                                        null,
                                        module.slot(),
                                        module.kind(),
                                        carrier.carriage(),
                                        carrier.level(),
                                        reader,
                                        writer));
                } else {
                    var tag = reader.get();
                    UUID id = tag.getUUID("DeviceId");
                    var kind =
                            be.getBlockState().getBlock() instanceof MonitorEquipmentBlock equipment
                                    ? equipment.kind()
                                    : null;
                    found.putIfAbsent(
                            id,
                            new Mounted(
                                    id,
                                    location.carriageId(),
                                    pos,
                                    be.getBlockState(),
                                    tag,
                                    null,
                                    -1,
                                    kind,
                                    carrier.carriage(),
                                    carrier.level(),
                                    reader,
                                    writer));
                }
            }
        }
        var result =
                new Observation(
                        found.values().stream()
                                .sorted(Comparator.comparing(m -> m.id().toString()))
                                .toList(),
                        Set.copyOf(carriages),
                        Set.copyOf(observed));
        CACHE.put(manager, result);
        return result;
    }
}
