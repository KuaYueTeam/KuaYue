package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.HangerRig;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelLayer;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.lattice.rendering.models.mc.backend.UmlPreviewSource;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.LatticeModelPipelines;
import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Owns preview instances only; the published assets and the placed block are borrowed. */
public final class HangerPreviewSource implements MinecraftModelSource {
    private final Map<ResourceLocation, ModelEntry> models = new LinkedHashMap<>();
    private BlockState state;
    private OverheadModelPose.Adjustment baseAdjustment;
    private HangerAdjustment adjustment;
    private ModelBounds framingBounds;
    private boolean closed;

    public HangerPreviewSource(BlockState state, OverheadModelPose.Adjustment baseAdjustment,
                               HangerAdjustment adjustment) {
        setDraft(state, baseAdjustment, adjustment);
    }

    public void setDraft(BlockState state, OverheadModelPose.Adjustment baseAdjustment,
                         HangerAdjustment adjustment) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(baseAdjustment, "baseAdjustment");
        Objects.requireNonNull(adjustment, "adjustment");
        if (!state.equals(this.state) || !baseAdjustment.equals(this.baseAdjustment)) framingBounds = null;
        this.state = state;
        this.baseAdjustment = baseAdjustment;
        this.adjustment = adjustment;
    }

    private OverheadModelPose.Adjustment withLift(float lift) {
        return new OverheadModelPose.Adjustment(baseAdjustment.translation().add(0, lift, 0),
                baseAdjustment.yawDegrees(), baseAdjustment.scale());
    }

    @Override
    public Snapshot snapshot(LayerLayout layout, float partialTick) {
        if (closed) return null;
        var layers = OverheadModelLayer.forState(state, withLift(adjustment.lift()));
        var wanted = layers.stream().map(OverheadModelLayer::model).collect(Collectors.toSet());
        var iterator = models.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!wanted.contains(entry.getKey())) {
                entry.getValue().source.close();
                iterator.remove();
                framingBounds = null;
            }
        }

        var frames = new LinkedHashMap<ResourceLocation, Snapshot>();
        for (var layer : layers) {
            var entry = models.computeIfAbsent(layer.model(), ModelEntry::new);
            // snapshot resolves reloads and lazily creates the private instance. instance() before
            // this call may legitimately be null, including the first resource-publication frames.
            var frame = entry.source.snapshot(layout, partialTick);
            var instance = entry.source.instance();
            if (frame == null || instance == null) return null;
            if (entry.boundsInstance != instance || !frame.bounds().equals(entry.originalBounds)) {
                entry.boundsInstance = instance;
                entry.originalBounds = frame.bounds();
                framingBounds = null;
            }
            var rig = HangerRig.forModel(layer.model());
            if (entry.posedInstance != instance || !adjustment.equals(entry.appliedAdjustment) || entry.rig != rig) {
                var skeleton = instance.getSkeletonInstance();
                skeleton.resetAll();
                skeleton.resetRoot();
                if (rig != null) {
                    rig.transforms(adjustment).forEach((name, matrix) ->
                            skeleton.transform(name, new Transform().set(new Matrix4f(matrix))));
                }
                instance.update();
                entry.posedInstance = instance;
                entry.appliedAdjustment = adjustment;
                entry.rig = rig;
            }
            frames.put(layer.model(), frame);
        }
        if (frames.isEmpty()) return null;
        if (framingBounds == null) framingBounds = editingBounds(frames);

        var parts = new ArrayList<Part>();
        int index = 0;
        for (var layer : layers) {
            var frame = frames.get(layer.model());
            var instance = models.get(layer.model()).source.instance();
            var root = layer.transform();
            var rig = HangerRig.forModel(layer.model());
            var bounds = (rig == null ? deformedBounds(frame.bounds(), instance)
                    : modelBounds(rig.bounds(adjustment))).transform(root);
            parts.add(new Part("hanger-" + index++, 0, bounds, context -> {
                context.pose().pushPose();
                try {
                    // Block-local root only: adding a world position/floating origin here would
                    // double-translate the preview and lose the camera's local framing.
                    context.pose().mulPose(root);
                    frame.render(context);
                } finally {
                    context.pose().popPose();
                }
            }));
        }
        return new Snapshot(framingBounds, parts);
    }

    private static ModelBounds deformedBounds(ModelBounds original, ModelInstance instance) {
        ModelBounds result = original;
        var skeleton = instance.getSkeletonInstance();
        for (var entry : skeleton.getAbsoluteTransforms().entrySet()) {
            var binding = skeleton.getSkeleton().getBoneTransforms().get(entry.getKey());
            if (binding == null) continue;
            var skin = new Matrix4f(entry.getValue().transform()).mul(binding.getSecond().transform());
            result = result.union(original.transform(skin));
        }
        return result;
    }

    /** Keep one camera envelope for the complete editable range, including both lift endpoints. */
    private ModelBounds editingBounds(Map<ResourceLocation, Snapshot> frames) {
        ModelBounds result = null;
        float[] lengths = {HangerAdjustment.MIN_LENGTH, .75f, 1f, 1.25f, 1.5f, 1.75f,
                HangerAdjustment.MAX_LENGTH};
        for (float lift : new float[]{HangerAdjustment.MIN_LIFT, HangerAdjustment.MAX_LIFT}) {
            for (var layer : OverheadModelLayer.forState(state, withLift(lift))) {
                var frame = frames.get(layer.model());
                if (frame == null) continue;
                var rig = HangerRig.forModel(layer.model());
                var local = rig == null ? frame.bounds() : modelBounds(rig.bounds());
                if (rig != null) {
                    // Use the per-part envelopes supplied by the same articulation as the
                    // renderer. Applying every bone to the whole mesh would overframe it.
                    for (float length : lengths) {
                        for (int angle = (int) HangerAdjustment.MIN_ANGLE;
                             angle <= HangerAdjustment.MAX_ANGLE; angle += 5) {
                            var sample = new HangerAdjustment(length, 0, angle);
                            local = local.union(modelBounds(rig.bounds(sample)));
                        }
                    }
                }
                var placed = local.transform(layer.transform());
                result = result == null ? placed : result.union(placed);
            }
        }
        if (result == null) return new ModelBounds(-1, -1, -1, 1, 1, 1);
        // Leave a margin for the continuous angle between the samples and the model's thickness.
        // This envelope is cached across length/lift/Z changes, so growing a hanger stays visible.
        double diagonal = result.maximum().distance(result.minimum());
        double margin = Math.max(.1, diagonal * .05);
        return new ModelBounds(result.minX() - margin, result.minY() - margin, result.minZ() - margin,
                result.maxX() + margin, result.maxY() + margin, result.maxZ() + margin);
    }

    private static ModelBounds modelBounds(AABB bounds) {
        return new ModelBounds(bounds.minX, bounds.minY, bounds.minZ, bounds.maxX, bounds.maxY, bounds.maxZ);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            for (var entry : models.values()) entry.source.close();
        } finally {
            models.clear();
            framingBounds = null;
        }
    }

    private static final class ModelEntry {
        private final UmlPreviewSource source;
        private ModelInstance posedInstance;
        private ModelInstance boundsInstance;
        private HangerAdjustment appliedAdjustment;
        private ModelBounds originalBounds;
        private HangerRig rig;

        private ModelEntry(ResourceLocation model) {
            source = new UmlPreviewSource(() -> {
                var published = LatticeModelPipelines.publishedSource(new McModelAssemblies.Reference(model, null));
                return published == null ? null : published.pipeline().getModel(published.key());
            });
        }
    }
}
