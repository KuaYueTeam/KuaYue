package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutTrackModel.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.trains.track.*;

import dev.engine_room.flywheel.lib.visualization.VisualizationHelper;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.*;

/** Client-only leases. A second turnout may use the opposite end of the same curve. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class TurnoutRails {
    private static final Map<LogicalTurnoutBlockEntity, BladeModel> machines =
            new IdentityHashMap<>();
    private static final Map<BlockPos, List<Cut>> installed = new HashMap<>();
    private static final Map<BezierConnection, List<Curve>> hidden = new IdentityHashMap<>();
    private static Level world;
    private static BladeModel preview;

    private TurnoutRails() {}

    record Curve(BezierConnection primary, boolean forward, boolean first, int count) {}

    record Tile(BlockPos pos, Cut cut) {}

    @SubscribeEvent
    public static void visibility(TurnoutTrackEvent event) {
        var owner = event.machine;
        var level = owner.getLevel();
        if (level != Minecraft.getInstance().level) return;
        if (world != level) {
            clear();
            world = level;
        }
        var old = machines.get(owner);
        if (event.hide && !owner.isRemoved()) {
            if (old != null && old.matches(event.track, owner.selection)) return;
            var next = BladeModel.build(event.track, owner.selection);
            if (next != null) machines.put(owner, next);
            else if (machines.remove(owner) == null) return;
        } else if (machines.remove(owner) == null) return;
        apply(level);
    }

    static BladeModel get(LogicalTurnoutBlockEntity owner) {
        return machines.get(owner);
    }

    static BladeModel preview(TurnoutItem.Selection s) {
        var level = Minecraft.getInstance().level;
        var pos = BlockPos.containing(s.site().getLocation().subtract(s.axis().scale(.4)));
        if (level == null || !(level.getBlockEntity(pos) instanceof TrackBlockEntity track))
            return null;
        if (preview == null || !preview.matches(track, s)) preview = BladeModel.build(track, s);
        return preview;
    }

    private static void apply(Level level) {
        var next = new HashMap<BlockPos, List<Cut>>();
        Map<BezierConnection, List<Curve>> curves = new IdentityHashMap<>();
        for (var model : machines.values()) {
            for (var tile : model.tiles)
                next.computeIfAbsent(tile.pos, k -> new ArrayList<>()).add(tile.cut);
            for (var cut : model.curves)
                curves.computeIfAbsent(cut.primary, k -> new ArrayList<>()).add(cut);
        }
        var dirty = new HashSet<>(installed.keySet());
        dirty.addAll(next.keySet());
        var levelTiles = tiles.computeIfAbsent(level, ignored -> new java.util.concurrent.ConcurrentHashMap<>());
        for (var pos : dirty) {
            var cuts = next.get(pos);
            if (Objects.equals(cuts, installed.get(pos))) continue;
            if (cuts == null) levelTiles.remove(pos);
            else levelTiles.put(pos, List.copyOf(cuts));
            if (level.hasChunkAt(pos)) {
                var state = level.getBlockState(pos);
                level.sendBlockUpdated(pos, state, state, 8);
            }
        }
        installed.clear();
        installed.putAll(next);
        var changed = Collections.newSetFromMap(new IdentityHashMap<BezierConnection, Boolean>());
        changed.addAll(hidden.keySet());
        changed.addAll(curves.keySet());
        for (var bc : changed) {
            var cuts = curves.get(bc);
            if (Objects.equals(cuts, hidden.get(bc))) continue;
            setVisible(bc, cuts);
            var pos = bc.bePositions.getFirst();
            if (level.hasChunkAt(pos)
                    && level.getBlockEntity(pos) instanceof TrackBlockEntity track) {
                track.requestModelDataUpdate();
                VisualizationHelper.queueUpdate(track);
            }
        }
        hidden.clear();
        hidden.putAll(curves);
    }

    static void setVisible(BezierConnection bc, List<Curve> cuts) {
        // Never mutate Create's cached poses. Both renderers see the same private copy.
        var visible = cuts == null ? null : bc.clone().getBakedSegments();
        if (cuts != null) {
            var empty = new PoseStack().last();
            empty.pose().scaling(0);
            for (var cut : cuts)
                for (int i = 1; i <= cut.count; i++)
                    visible.railTransforms[cut.forward ? i : visible.length - i].set(
                            cut.first, empty);
        }
        ((TurnoutCurve) (Object) bc).kuayue$setVisibleRails(visible);
    }

    static void reload() {
        var level = world;
        machines.clear();
        if (level != null && level == Minecraft.getInstance().level) apply(level);
        clear();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof net.minecraft.world.level.BlockAndTintGetter getter) {
            tiles.remove(getter);
        }
        if (event.getLevel() == world) clear();
    }

    private static void clear() {
        for (var bc : hidden.keySet()) ((TurnoutCurve) (Object) bc).kuayue$setVisibleRails(null);
        var previousWorld = world;
        world = null;
        hidden.clear();
        installed.clear();
        if (previousWorld != null) tiles.remove(previousWorld);
        machines.clear();
        preview = null;
        TurnoutTrackModel.clear();
    }
}
