package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.RelayEquipment.*;
import static cn.kycraft.kuayue.interlocking.design.RelayPlant.*;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

final class RelayWorld extends SavedData {
    static final int MAX_UNPLACED_PLANTS = 64;
    final Map<UUID, RelayPlant> plants = new LinkedHashMap<>();
    // Paper may be inside an unloaded printer, chest or offline inventory. Limit live simulations,
    // never the lifetime of a printed drawing. Inactive entries keep their normal save format.
    private final Map<UUID, CompoundTag> archived = new LinkedHashMap<>();
    private final List<CompoundTag> rejected = new ArrayList<>();

    private final OutsideLines outsideLines = new OutsideLines();

    static void markRescan(ServerLevel level) {
        if (level == null) return;
        cn.kycraft.kuayue.interlocking.signal.line.TerminalLines.get(level).invalidatePaths();
        for (var plant : get(level).plants.values()) plant.field.rescan = true;
    }

    RelayPlant resolve(UUID id) {
        var plant = plants.get(id);
        if (plant != null || !archived.containsKey(id)) return plant;
        plant = RelayPlant.load(archived.get(id));
        archived.remove(id);
        plants.put(id, plant);
        return plant;
    }

    RelayPlant existing(String dimension, String hash) {
        for (var p : plants.values())
            if (dimension.equals(p.dimension) && hash.equals(p.contentHash)) return p;
        for (var entry : archived.entrySet()) {
            var tag = entry.getValue();
            if (dimension.equals(tag.getString("Dimension")) && hash.equals(tag.getString("ContentHash")))
                return resolve(entry.getKey());
        }
        return null;
    }

    void archiveUnplaced() {
        int unplaced = 0;
        for (var p : plants.values()) if (p.units.isEmpty()) unplaced++;
        var it = plants.entrySet().iterator();
        while (it.hasNext() && unplaced > MAX_UNPLACED_PLANTS) {
            var entry = it.next();
            if (entry.getValue().units.isEmpty()) {
                archived.put(entry.getKey(), entry.getValue().save());
                it.remove();
                unplaced--;
            }
        }
    }

    static RelayWorld get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(
                        new Factory<>(RelayWorld::new, RelayWorld::load), "kuayue_relay_plants");
    }

    static RelayWorld load(CompoundTag tag, HolderLookup.Provider registry) {
        var world = new RelayWorld();
        for (var entry : tag.getList("Plants", Tag.TAG_COMPOUND)) {
            var record = (CompoundTag) entry;
            try {
                var plant = RelayPlant.load(record);
                if (world.plants.putIfAbsent(plant.id, plant) != null)
                    throw new IllegalArgumentException("Duplicate relay installation " + plant.id);
            } catch (RuntimeException failure) {
                world.rejected.add(record.copy());
                org.slf4j.LoggerFactory.getLogger(RelayWorld.class)
                        .error(
                                "Cannot load relay installation '{}'. Keeping its original data"
                                    + " without activating it.",
                                record.getString("Name"),
                                failure);
            }
        }
        world.archiveUnplaced();
        return world;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        var records = new ListTag();
        plants.values().forEach(plant -> records.add(plant.save()));
        archived.values().forEach(record -> records.add(record.copy()));
        rejected.forEach(record -> records.add(record.copy()));
        tag.put("Plants", records);
        return tag;
    }

    static void tick(ServerTickEvent.Post event) {
        for (var level : event.getServer().getAllLevels()) {
            var world = get(level);
            long now = level.getGameTime();
            if (now % 200 == 0) world.archiveUnplaced();
            RelayField.Index index = null;
            var active = new ArrayList<RelayPlant>();
            for (var p : world.plants.values()) {
                if (p.units.isEmpty()) continue;
                if (!p.bindings.isEmpty()
                        && (p.field.rescan || (!p.field.missing.isEmpty() && now % 200 == 0))) {
                    if (index == null) index = new RelayField.Index(p.dimension);
                    p.field.rebind(index);
                }
                p.prepare(now);
                active.add(p);
            }
            // Phase 1 & 2: collect all online writes and publish aggregated values before stepping.
            world.outsideLines.transfer(level, active, now);
            // Phase 3: step every active plant against the same cross-project snapshot.
            for (var p : active) {
                boolean wasDirty = p.isSaveDirty();
                if (p.finishTick(now)) {
                    if (p.isSaveDirty() || !wasDirty && p.field.lightChanged) world.setDirty();
                    for (var e : p.tiles.entrySet())
                        if (p.redraw(e.getValue())
                                && level.hasChunkAt(e.getKey())
                                && level.getBlockEntity(e.getKey()) instanceof RelayTile tile)
                            tile.apply(p, e.getValue());
                    if (!p.rackChanges.isEmpty())
                        for (var u : p.units.values()) {
                            if (u.kind() != Kind.RACK) continue;
                            var change = p.rackChanges.get(u.number());
                            if (change != null) RelayRackSync.send(level, u, change);
                        }
                } else if (p.field.lightChanged) world.setDirty();
                if (p.bellDue(now)) {
                    for (var unit : p.units.values()) {
                        if (unit.kind() != Kind.DESK) continue;
                        var panel = p.plan.panels.get(unit.number());
                        if (Collections.disjoint(panel.elements().keySet(), p.sim.ringing))
                            continue;
                        level.playSound(
                                null,
                                unit.origin(),
                                net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL.value(),
                                net.minecraft.sounds.SoundSource.BLOCKS,
                                .65f,
                                1.6f);
                    }
                }
            }
        }
    }

    RelayPlant at(BlockPos pos) {
        for (var plant : plants.values()) if (plant.tiles.containsKey(pos)) return plant;
        return null;
    }

    void breakAt(ServerLevel level, BlockPos pos) {
        var p = at(pos);
        if (p == null) return;
        var u = p.tiles.get(pos);
        for (var s : p.remove(u))
            Block.popResource(level, pos, new ItemStack(relays.get(s.type())));
        for (int x = 0; x < u.width(); x++)
            for (int y = 0; y < u.height(); y++) {
                var here = u.at(x, y);
                if (!here.equals(pos)
                        && level.hasChunkAt(here)
                        && level.getBlockEntity(here) instanceof RelayTile tile)
                    tile.apply(null, null);
            }
        setDirty();
    }

    static void use(ServerPlayer sp, BlockPos pos, Vec3 hit, ItemStack stack) {
        var level = sp.serverLevel();
        var world = get(level);
        try {
            var message = world.click(sp, pos, hit, stack);
            world.setDirty();
            tell(sp, message);
        } catch (IllegalArgumentException invalid) {
            tell(sp, invalid.getMessage());
        }
    }

    private String click(ServerPlayer sp, BlockPos pos, Vec3 hit, ItemStack stack) {
        var level = sp.serverLevel();
        var state = level.getBlockState(pos);
        var block = (Cabinet) state.getBlock();
        var p = at(pos);
        if (stack.is(indoor) || stack.is(desk)) {
            var plant = resolve(read(stack, "Station"));
            if (plant == null) throw new IllegalArgumentException("当前世界没有这份图纸");
            if (stack.is(desk) != (block.kind == Kind.DESK))
                throw new IllegalArgumentException(
                        block.kind == Kind.DESK ? "请使用控制盘图纸" : "请使用室内继电设备图纸");
            if (p != null) return p.tiles.get(pos).label() + " 已安装";
            int n = plant.next(block.kind);
            var panel = block.kind == Kind.DESK ? plant.plan.panels.get(n) : null;
            int w = panel == null ? 2 : PanelSurface.width(panel),
                    h = panel == null ? 3 : PanelSurface.height(panel);
            var front = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            var right = front.getCounterClockWise();
            var rows = block.kind.rows;
            // Fit the smallest rectangle containing the clicked tile. Extra board cells stay blank.
            for (int j = 0; j < h; j++)
                search:
                for (int i = 0; i < w; i++) {
                    var origin = pos.relative(right, -i).relative(rows, -j);
                    for (int x = 0; x < w; x++)
                        for (int y = 0; y < h; y++) {
                            var here = origin.relative(right, x).relative(rows, y);
                            if (!level.hasChunkAt(here)
                                    || level.getBlockState(here) != state
                                    || at(here) != null) continue search;
                        }
                    return plant.install(block.kind, origin, front, w, h).label() + " 已安装";
                }
            throw new IllegalArgumentException(
                    panel == null ? "请拼成朝向相同的 2x3 柜体" : RelayPlan.size(panel));
        }
        if (p == null)
            throw new IllegalArgumentException(
                    block.kind == Kind.DESK ? "请先安装控制盘图纸" : "请先安装室内继电设备图纸");
        var unit = p.tiles.get(pos);
        if (stack.is(wire)) {
            var first = read(stack, "First");
            if (first == null) {
                CustomData.update(
                        DataComponents.CUSTOM_DATA, stack, t -> t.putUUID("First", unit.id()));
                return "线束已接 " + unit.label();
            }
            CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> t.remove("First"));
            if (first.equals(unit.id())) return "已取消";
            var start = p.units.get(first);
            if (start == null) throw new IllegalArgumentException("请连接同一份图纸的设备");
            boolean cut = sp.isShiftKeyDown();
            boolean changed = p.link(start, unit, cut);
            return start.label()
                    + " ↔ "
                    + unit.label()
                    + (cut ? (changed ? " 已拆除" : " 没有连接") : (changed ? " 已连接" : " 已有连接"));
        }
        if (unit.kind() == Kind.RACK) {
            if (sp.isShiftKeyDown()) {
                var s = p.take(unit, hit);
                give(sp, new ItemStack(relays.get(s.type())));
                return "取出 " + s.label() + " · " + s.address();
            }
            for (var entry : relays.entrySet())
                if (stack.is(entry.getValue())) {
                    var s = p.insert(unit, entry.getKey());
                    if (!sp.isCreative()) stack.shrink(1);
                    return s.label() + " · " + s.address();
                }
            return unit.label()
                    + " · "
                    + p.plan.list.stream()
                            .filter(
                                    s ->
                                            s.rack() == unit.number()
                                                    && !p.sim.installed.get(s.index()))
                            .count()
                    + " 个空孔";
        }
        if (unit.kind() == Kind.DESK)
            return stack.isEmpty()
                    ? p.press(unit, hit, level.getGameTime(), sp.isShiftKeyDown())
                    : "";
        RelayMenu.open(sp, p.id, "frame", unit.id());
        return p.field.missing.isEmpty() ? "" : RelayField.LOST;
    }
}
