package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.interlocking.design.FieldControl;
import cn.kycraft.kuayue.interlocking.design.RelayExchange;

import cn.kycraft.kuayue.interlocking.design.WireIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.function.Function;

/** One installed CBI machine per physical host. A copied block-entity tag cannot address another host. */
public final class CbiWorld extends SavedData {
    private static final String DATA_NAME = "kuayue_cbi_plants";
    private final Map<BlockPos, CbiPlant> machines = new LinkedHashMap<>();

    // An unreadable installation (for example, a different plan version) still occupies
    // its physical host. Keep both original tags outside the running machine set.
    private record Unavailable(CompoundTag plant, CompoundTag binding, String reason) {}

    private final Map<BlockPos, Unavailable> unavailable = new LinkedHashMap<>();

    Optional<String> loadFailure(BlockPos pos) {
        return Optional.ofNullable(unavailable.get(pos)).map(Unavailable::reason);
    }

    public static CbiWorld get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(new Factory<>(CbiWorld::new, CbiWorld::load), DATA_NAME);
    }

    public static CbiWorld load(CompoundTag tag, HolderLookup.Provider registry) {
        RailwayNbt.check(tag);
        var world = new CbiWorld();
        var bindings = new HashMap<UUID, CompoundTag>();
        var invalid = new HashSet<UUID>();
        var ids = new HashMap<BlockPos, UUID>();
        for (var el : tag.getList("Blocks", Tag.TAG_COMPOUND)) {
            var bt = (CompoundTag) el;
            var pos = BlockPos.of(bt.getLong("Pos"));
            var id = bt.getUUID("Plant");
            if (bindings.putIfAbsent(id, bt) != null) invalid.add(id);
            var previous = ids.putIfAbsent(pos, id);
            if (previous != null) {
                invalid.add(previous);
                invalid.add(id);
            }
        }
        var records = tag.getList("Plants", Tag.TAG_COMPOUND);
        var seen = new HashSet<UUID>();
        for (var el : records) {
            var rec = (CompoundTag) el;
            if (rec.hasUUID("Id") && !seen.add(rec.getUUID("Id"))) invalid.add(rec.getUUID("Id"));
        }
        var logger = org.slf4j.LoggerFactory.getLogger(CbiWorld.class);
        for (var el : records) {
            var rec = (CompoundTag) el;
            var id = rec.hasUUID("Id") ? rec.getUUID("Id") : null;
            var binding = bindings.get(id);
            if (binding == null || invalid.contains(id)) {
                logger.error("CBI 装机编号或机位不唯一 {}", id);
                continue;
            }
            var pos = BlockPos.of(binding.getLong("Pos"));
            try {
                world.machines.put(pos, CbiPlant.load(rec));
            } catch (RuntimeException ex) {
                String reason = Objects.toString(ex.getMessage(), ex.getClass().getSimpleName());
                world.unavailable.put(pos, new Unavailable(rec.copy(), binding.copy(), reason));
                logger.error("CBI 联锁机 {} 位于 {}，装机读取失败，原记录已保留", id, pos, ex);
            }
        }
        return world;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        RailwayNbt.stamp(tag);
        var list = new ListTag();
        var bindings = new ListTag();
        machines.forEach((pos, plant) -> {
            list.add(plant.save());
            var bt = new CompoundTag();
            bt.putLong("Pos", pos.asLong());
            bt.putUUID("Plant", plant.id);
            bindings.add(bt);
        });
        for (var failed : unavailable.values()) {
            list.add(failed.plant().copy());
            bindings.add(failed.binding().copy());
        }
        tag.put("Plants", list);
        tag.put("Blocks", bindings);
        return tag;
    }

    public static void markRescan(ServerLevel level) {
        if (level != null) for (var plant : get(level).machines.values()) plant.field.rescan = true;
    }

    /** Live local distribution frames, recomputed on the server for each block exchange. */
    public Map<CbiPlant, Set<BlockPos>> cabinetFrames(ServerLevel level) {
        var frames = new LinkedHashMap<CbiPlant, Set<BlockPos>>();
        machines.forEach((pos, plant) -> {
            if (plant.hostOnline()) frames.put(plant, WireIndex.frames(level, pos));
        });
        return frames;
    }

    public CbiPlant plantAt(BlockPos pos) {
        return machines.get(pos);
    }

    /** Read the real host contacts, including adjacent frames. Never accept a supplied list of frames. */
    public CbiPlant install(ServerLevel level, BlockPos pos, CbiPlan plan) {
        if (get(level) != this || !level.hasChunkAt(pos)
                || !(level.getBlockEntity(pos) instanceof CbiEquipment.CbiInterlockingBlockEntity host))
            throw new IllegalStateException("找不到本站联锁机");
        var scan = FieldControl.refresh(level, level.getGameTime());
        return install(pos, level.dimension().location().toString(), plan, FieldControl.get(level),
                host.hasActiveFrame(level) ? field -> field.proposal(plan, scan.index()) : null);
    }

    CbiPlant install(BlockPos pos, String dimension, CbiPlan plan, FieldControl network,
                     Function<CbiField, FieldControl.Proposal> wiring) {
        var errors = plan.validate();
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("，", errors));
        if (!dimension.equals(plan.dimension())) throw new IllegalArgumentException("CBI 计划维度不匹配");
        var previous = machines.get(pos);
        if (previous != null && (!previous.engine.activeRoutes().isEmpty()
                || previous.engine.latchedControls().containsValue(true)))
            throw new IllegalStateException("联锁机仍有进路或保持锁闭，无法更换计划");
        var plant = new CbiPlant(previous == null ? UUID.randomUUID() : previous.id, dimension, plan);
        if (wiring != null) {
            var next = wiring.apply(plant.field);
            network.replace(previous == null ? null : previous.field.control, next);
            plant.commissioned = true;
            // No operator command before the first actual sample.
        }
        if (previous != null) shutdown(previous);
        machines.put(pos.immutable(), plant);
        unavailable.remove(pos);
        setDirty();
        return plant;
    }

    private static void shutdown(CbiPlant plant) {
        plant.setFieldConnected(false);
        plant.field.shutdown(plant.engine);
    }

    public void removeAt(BlockPos pos) {
        var plant = machines.remove(pos);
        if (plant != null) shutdown(plant);
        if (unavailable.remove(pos) != null || plant != null) setDirty();
    }

    /** A missing contact withdraws only this machine. Sleeping chunks retain their wiring. */
    public void scan(ServerLevel level, long now, FieldControl.Scan scan) {
        machines.forEach((pos, plant) -> {
            boolean connected = !WireIndex.frames(level, pos).isEmpty();
            plant.setFieldConnected(connected);
            var field = plant.field;
            if (!connected) {
                if (field.control.granted()) {
                    field.shutdown(plant.engine);
                    field.rescan = true;
                }
                return;
            }
            if (!plant.commissioned) {
                if (field.conflict().isPresent()) return;
            } else if (!field.rescan && !(FieldControl.retry(now, plant.id)
                    && (!field.missing().isEmpty() || field.conflict().isPresent()))) return;
            var next = field.proposal(plant.plan, scan.index());
            scan.add(next, plant.commissioned, () -> {
                if (!plant.commissioned) {
                    plant.commissioned = field.control.granted();
                    setDirty();
                }
            });
        });
    }

    /** Standalone CBI simulation using the same level field circuit as the joint tick. */
    public static void tickLevel(ServerLevel level, long now) {
        FieldControl.refresh(level, now);
        var active = prepareLevel(level, now);
        if (active.isEmpty()) return;
        RelayExchange.transfer(active);
        finishLevel(level, active, now);
    }

    public static List<CbiPlant> prepareLevel(ServerLevel level, long now) {
        var active = List.copyOf(get(level).machines.values());
        for (var plant : active) plant.prepare(now);
        return active;
    }

    public static void finishLevel(ServerLevel level, List<CbiPlant> active, long now) {
        if (active.isEmpty()) return;
        var world = get(level);
        boolean dirty = false;
        for (var plant : active) {
            plant.finishTick(now);
            if (plant.isSaveDirty()) dirty = true;
        }
        if (dirty) world.setDirty();
    }
}
