package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.RelayExchange;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

/** SavedData registry hosting active pure CBI interlocking machines for a server level. */
public final class CbiWorld extends SavedData {
    private static final String DATA_NAME = "kuayue_cbi_plants";

    final Map<UUID, CbiPlant> plants = new LinkedHashMap<>();
    final Map<BlockPos, UUID> blockToPlant = new HashMap<>();

    public static CbiWorld get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(new Factory<>(CbiWorld::new, CbiWorld::load), DATA_NAME);
    }

    public static CbiWorld load(CompoundTag tag, HolderLookup.Provider registry) {
        var world = new CbiWorld();
        for (var el : tag.getList("Plants", Tag.TAG_COMPOUND)) {
            var rec = (CompoundTag) el;
            try {
                var plant = CbiPlant.load(rec);
                world.plants.put(plant.id, plant);
            } catch (RuntimeException ex) {
                org.slf4j.LoggerFactory.getLogger(CbiWorld.class)
                        .error("Failed to load CBI plant {}", rec.getUUID("Id"), ex);
            }
        }
        var bindings = tag.getList("Blocks", Tag.TAG_COMPOUND);
        for (var el : bindings) {
            var bt = (CompoundTag) el;
            world.blockToPlant.put(BlockPos.of(bt.getLong("Pos")), bt.getUUID("Plant"));
        }
        return world;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        var list = new ListTag();
        for (var plant : plants.values()) list.add(plant.save());
        tag.put("Plants", list);

        var bindings = new ListTag();
        blockToPlant.forEach(
                (pos, id) -> {
                    var bt = new CompoundTag();
                    bt.putLong("Pos", pos.asLong());
                    bt.putUUID("Plant", id);
                    bindings.add(bt);
                });
        tag.put("Blocks", bindings);
        return tag;
    }

    public static void markRescan(ServerLevel level) {
        if (level == null) return;
        for (var plant : get(level).plants.values()) {
            plant.field.rescan = true;
        }
    }

    public CbiPlant plant(UUID id) {
        return id == null ? null : plants.get(id);
    }

    public CbiPlant plantAt(BlockPos pos) {
        UUID id = blockToPlant.get(pos);
        return id == null ? null : plants.get(id);
    }

    public CbiPlant install(BlockPos pos, String dimension, CbiPlan plan, Collection<BlockPos> frames) {
        UUID existing = blockToPlant.get(pos);
        var previous = existing == null ? null : plants.get(existing);
        if (previous != null && (!previous.engine.activeRoutes().isEmpty()
                || previous.engine.latchedControls().containsValue(true))) {
            throw new IllegalStateException("联锁机仍有进路或保持锁闭，无法更换计划");
        }
        if (previous != null) {
            previous.field.shutdown(previous.engine);
        }
        UUID id = existing != null ? existing : UUID.randomUUID();
        var plant = new CbiPlant(id, dimension, plan);
        plant.setLinkedFrames(frames);
        plants.put(id, plant);
        blockToPlant.put(pos.immutable(), id);
        setDirty();
        return plant;
    }

    public void removeAt(BlockPos pos) {
        UUID id = blockToPlant.remove(pos);
        if (id != null && !blockToPlant.containsValue(id)) {
            var plant = plants.get(id);
            if (plant != null) {
                plant.field.shutdown(plant.engine);
            }
            plants.remove(id);
        }
        setDirty();
    }

    /** Standalone 3-phase tick driver (joint in-world ticking is driven by {@code RelayWorld.tick}). */
    public static void tick(ServerTickEvent.Post event) {
        for (var level : event.getServer().getAllLevels()) {
            tickLevel(level, level.getGameTime());
        }
    }

    public static void tickLevel(ServerLevel level, long now) {
        var active = prepareLevel(level, now);
        if (active.isEmpty()) return;
        RelayExchange.transfer(active);
        finishLevel(level, active, now);
    }

    /** Phase 1: refresh Plan B frame connectivity, rebind field devices, and sample inputs. */
    public static List<CbiPlant> prepareLevel(ServerLevel level, long now) {
        var world = get(level);
        if (world.plants.isEmpty()) return List.of();
        CbiField.Index index = null;
        var hostByPlant = new HashMap<UUID, BlockPos>(world.blockToPlant.size());
        world.blockToPlant.forEach((pos, id) -> hostByPlant.putIfAbsent(id, pos));
        var active = new ArrayList<CbiPlant>(world.plants.size());
        for (var plant : world.plants.values()) {
            BlockPos hostPos = hostByPlant.get(plant.id);
            plant.setFieldConnected(
                    hostPos != null
                            && level.hasChunkAt(hostPos)
                            && level.getBlockEntity(hostPos)
                                    instanceof CbiEquipment.CbiInterlockingBlockEntity be
                            && be.hasActiveFrame(level));
            if (!plant.plan.fieldSites().isEmpty()
                    && (plant.field.rescan || (!plant.field.missing().isEmpty() && now % 200 == 0))) {
                if (index == null) index = new CbiField.Index(plant.dimension);
                plant.field.rebind(plant.plan.fieldSites(), index);
            }
            plant.prepare(now);
            active.add(plant);
        }
        return active;
    }

    /** Phase 3: step each prepared CBI plant and publish outputs against the shared snapshot. */
    public static void finishLevel(ServerLevel level, List<CbiPlant> active, long now) {
        if (active == null || active.isEmpty()) return;
        var world = get(level);
        boolean dirty = false;
        for (var plant : active) {
            plant.finishTick(now);
            if (plant.isSaveDirty()) dirty = true;
        }
        if (dirty) world.setDirty();
    }
}
