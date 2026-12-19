package cn.kycraft.kuayue.interlocking.signal.turnout;

import com.simibubi.create.content.trains.track.*;
import com.simibubi.create.foundation.model.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Straight tracks often have no block entity. Only remove the steel on the affected side when the
 * chunk is baked. Leave the ballast, ties and any unrelated geometry intact.
 */
final class TurnoutTrackModel extends BakedModelWrapper<BakedModel> {
    private static final ModelProperty<List<Cut>> CUTS = new ModelProperty<>();
    static final Map<BlockAndTintGetter, Map<BlockPos, List<Cut>>> tiles =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<TrackMaterial, Profile> profiles = new IdentityHashMap<>();

    private TurnoutTrackModel(BakedModel base) {
        super(base);
    }

    static void bake(ModelEvent.ModifyBakingResult event) {
        for (var material : TrackMaterial.ALL.values()) {
            for (var key : ModelSwapper.getAllBlockStateModelLocations(material.getBlock()))
                event.getModels()
                        .computeIfPresent(
                                key,
                                (k, base) ->
                                        base instanceof TurnoutTrackModel
                                                ? base
                                                : new TurnoutTrackModel(base));
        }
    }

    static void clear() {
        profiles.clear();
    }

    @Override
    public ModelData getModelData(
            BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
        var original = super.getModelData(level, pos, state, data);
        var mcLevel = Minecraft.getInstance().level;
        if (level == null
                || mcLevel == null
                || (level != mcLevel
                        && !(level instanceof net.minecraft.client.renderer.chunk.RenderChunkRegion)))
            return original;
        var byPos = tiles.get(mcLevel);
        var cuts = byPos == null ? null : byPos.get(pos);
        return cuts == null ? original : original.derive().with(CUTS, cuts).build();
    }

    @Override
    public List<BakedQuad> getQuads(
            BlockState state, Direction side, RandomSource rng, ModelData data, RenderType type) {
        var quads = super.getQuads(state, side, rng, data, type);
        var cuts = data.get(CUTS);
        if (cuts == null || quads.isEmpty()) return quads;
        var result = new ArrayList<BakedQuad>();
        outer:
        for (var quad : quads) {
            for (var cut : cuts) if (cut.steel(quad)) continue outer;
            result.add(quad);
        }
        return result;
    }

    record Cut(Vec3 lateral, Profile profile) {
        boolean steel(BakedQuad quad) {
            for (int i = 0; i < 4; i++) {
                var p = BakedQuadHelper.getXYZ(quad.getVertices(), i);
                double x = (p.x - .5) * lateral.x + (p.z - .5) * lateral.z;
                if (Math.abs(x - profile.half) > profile.width * .7) return false;
            }
            return true;
        }
    }

    static List<BakedQuad> quads(BakedModel model, BlockState state) {
        var rng = RandomSource.create(42);
        var result = new ArrayList<>(model.getQuads(state, null, rng, ModelData.EMPTY, null));
        for (var side : Direction.values())
            result.addAll(model.getQuads(state, side, rng, ModelData.EMPTY, null));
        return List.copyOf(result);
    }

    record Part(
            List<BakedQuad> quads,
            double center,
            double top,
            double start,
            double length,
            double width) {
        static Part of(BakedModel model) {
            var quads = TurnoutTrackModel.quads(model, null);
            if (quads.isEmpty()) return null;
            double x0 = Double.POSITIVE_INFINITY, x1 = -x0, z0 = x0, z1 = x1, top = x1;
            // The foot can be wider than the running surface. Matching two
            // feet would leave daylight between the two heads of the frog.
            double highest = Double.NEGATIVE_INFINITY;
            for (var q : quads) {
                double left = Double.POSITIVE_INFINITY, right = -left, height = 0;
                for (int i = 0; i < 4; i++) {
                    var p = BakedQuadHelper.getXYZ(q.getVertices(), i);
                    left = Math.min(left, p.x);
                    right = Math.max(right, p.x);
                    height += p.y;
                    z0 = Math.min(z0, p.z);
                    z1 = Math.max(z1, p.z);
                    top = Math.max(top, p.y);
                }
                if (q.getDirection() == Direction.UP && height > highest && right > left) {
                    highest = height;
                    x0 = left;
                    x1 = right;
                }
            }
            return x1 <= x0 || z1 <= z0
                    ? null
                    : new Part(quads, (x0 + x1) * .5, top, z0, z1 - z0, x1 - x0);
        }
    }

    record Profile(double half, double width, double top, Part left, Part right) {
        static Profile of(TrackMaterial material) {
            return profiles.computeIfAbsent(material, Profile::measure);
        }

        private static Profile measure(TrackMaterial material) {
            var state =
                    material.getBlock()
                            .defaultBlockState()
                            .setValue(TrackBlock.SHAPE, TrackShape.ZO);
            var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
            // Use the two running surfaces of the loaded straight model. A material ID
            // alone does not specify gauge, head width or the height above the sleeper.
            double[] top = {-1, -1}, center = new double[2], width = new double[2];
            for (var q : quads(model, state)) {
                double x0 = Double.POSITIVE_INFINITY, x1 = -x0, y0 = x0, y1 = x1, z0 = x0, z1 = x1;
                for (int i = 0; i < 4; i++) {
                    var p = BakedQuadHelper.getXYZ(q.getVertices(), i);
                    x0 = Math.min(x0, p.x);
                    x1 = Math.max(x1, p.x);
                    y0 = Math.min(y0, p.y);
                    y1 = Math.max(y1, p.y);
                    z0 = Math.min(z0, p.z);
                    z1 = Math.max(z1, p.z);
                }
                if (y1 - y0 > .002 || z1 - z0 < x1 - x0 || x1 - x0 < .01 || x0 <= .5 && x1 >= .5)
                    continue;
                int k = x1 < .5 ? 0 : 1;
                if (y1 <= top[k]) continue;
                center[k] = (x0 + x1) * .5;
                top[k] = y1;
                width[k] = x1 - x0;
            }
            var holder = material.getModelHolder();
            if (holder == null || center[1] <= center[0] || top[0] < 0 || top[1] < 0) return null;
            var a = Part.of(holder.leftSegment().get());
            var b = Part.of(holder.rightSegment().get());
            if (a == null || b == null) return null;
            return new Profile(
                    (center[1] - center[0]) / 2,
                    (width[0] + width[1]) / 2,
                    (top[0] + top[1]) / 2,
                    a,
                    b);
        }
    }
}
