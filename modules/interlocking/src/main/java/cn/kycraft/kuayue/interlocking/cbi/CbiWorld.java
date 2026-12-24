package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.FieldControl;
import cn.kycraft.kuayue.interlocking.design.RelayExchange;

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

    public static CbiWorld get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(new Factory<>(CbiWorld::new, CbiWorld::load), DATA_NAME);
    }

    public static CbiWorld load(CompoundTag tag, HolderLookup.Provider registry) {
        var world = new CbiWorld();
        var positions = new HashMap<UUID, BlockPos>();
        var invalid = new HashSet<UUID>();
        var ids = new HashMap<BlockPos, UUID>();
        for (var el : tag.getList("Blocks", Tag.TAG_COMPOUND)) {
            var bt = (CompoundTag) el;
            var pos = BlockPos.of(bt.getLong("Pos"));
            var id = bt.getUUID("Plant");
            if (positions.putIfAbsent(id, pos) != null) invalid.add(id);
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
        for (var el : records) {
            try {
                var plant = CbiPlant.load((CompoundTag) el);
                var pos = positions.get(plant.id);
                if (pos == null || invalid.contains(plant.id))
                    throw new IllegalArgumentException("CBI 装机编号或机位不唯一 " + plant.id);
                world.machines.put(pos, plant);
            } catch (RuntimeException ex) {
                org.slf4j.LoggerFactory.getLogger(CbiWorld.class).error("Failed to load CBI plant", ex);
            }
        }
        return world;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        var list = new ListTag();
        var bindings = new ListTag();
        machines.forEach((pos, plant) -> {
            list.add(plant.save());
            var bt = new CompoundTag();
            bt.putLong("Pos", pos.asLong());
            bt.putUUID("Plant", plant.id);
            bindings.add(bt);
        });
        tag.put("Plants", list);
        tag.put("Blocks", bindings);
        return tag;
    }

    public static void markRescan(ServerLevel level) {
        if (level != null) for (var plant : get(level).machines.values()) plant.field.rescan = true;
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
            network.check(next).ifPresent(key -> {
                throw new IllegalStateException("现场输出冲突 " + CbiField.label(plan, key));
            });
            network.replace(previous == null ? null : previous.field.control, next);
            plant.commissioned = true;
            // No operator command before the first actual sample.
        }
        if (previous != null) shutdown(previous);
        machines.put(pos.immutable(), plant);
        setDirty();
        return plant;
    }

    private static void shutdown(CbiPlant plant) {
        plant.setFieldConnected(false);
        plant.field.shutdown(plant.engine);
    }

    public void removeAt(BlockPos pos) {
        var plant = machines.remove(pos);
        if (plant != null) {
            shutdown(plant);
            setDirty();
        }
    }

    /** Commission once. Loss of a loaded frame or host never authorizes another machine to take over. */
    public void scan(ServerLevel level, long now, FieldControl.Scan scan) {
        machines.forEach((pos, plant) -> {
            boolean connected = level.hasChunkAt(pos)
                    && level.getBlockEntity(pos) instanceof CbiEquipment.CbiInterlockingBlockEntity host
                    && host.hasActiveFrame(level);
            plant.setFieldConnected(connected);
            var field = plant.field;
            if (!plant.commissioned) {
                // Failed automatic connections require deliberate reinstallation, even after a reload.
                if (!connected || field.conflict().isPresent()) return;
            } else if (!field.rescan && !(now % 200 == 0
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
