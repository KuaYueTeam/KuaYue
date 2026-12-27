package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.kuayue.overhead_line.block.decorating.OverheadPillarBlock;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelLayer;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustments;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.lattice.rendering.models.mc.backend.UmlPreviewSource;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.LatticeModelPipelines;
import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.simibubi.create.AllSpecialTextures;
import net.createmod.catnip.outliner.AABBOutline;
import net.createmod.catnip.render.SuperRenderTypeBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Private IK instance; never changes the shared asset or an installed wire. */
public final class OverheadSupportPreviewSource implements MinecraftModelSource {
    private static final Logger LOGGER = LoggerFactory.getLogger(OverheadSupportPreviewSource.class);
    // UML, IK and Create outlines all use blocks: 0.15 blocks = 2.4 Blockbench pixels.
    public static final float GOAL_SIZE = .15f;
    static final ResourceLocation PILLAR_ID = ResourceLocation.fromNamespaceAndPath(
            "kuayue", "overhead_square_pillar_concrete_punching");
    /** Canonical SOUTH-facing world blocks at +Z from the support; other headings turn around its origin. */
    static final ModelBounds PILLAR_BOUNDS = new ModelBounds(-.5, 0, .5, .5, 2, 1.5);
    private final OverheadSupportType type;
    private final int stateYaw;
    private final int armFilter;
    private final ArmLayer[] arms;
    private final List<PillarLayer> pillarLayers;
    private final ModelBounds pillarBounds;
    private final Map<ResourceLocation, UmlPreviewSource> pillarSources = new LinkedHashMap<>();
    private volatile boolean renderPillars = true;
    public OverheadSupportPreviewSource() { this(OverheadSupportType.A1); }
    public OverheadSupportPreviewSource(OverheadSupportType type) {
        this(type, null, -1);
    }
    public OverheadSupportPreviewSource(OverheadSupportType type, BlockState state) {
        this(type, state, -1);
    }
    /** For composite C/C2 previews: render only one hanger arm while keeping the shared framing. */
    public OverheadSupportPreviewSource(OverheadSupportType type, BlockState state, int armFilter) {
        this.type = type;
        if (type.isComposite() && (armFilter < -1 || armFilter >= type.armCount()))
            throw new IllegalArgumentException("Unknown preview hanger " + armFilter);
        this.armFilter = type.isComposite() ? armFilter : -1;
        // The standalone demo uses SOUTH; a placed support must use its actual block heading.
        this.stateYaw = state == null ? 90 : ((ModelledOverheadSupportBlock) state.getBlock()).modelYaw(state);
        armCountCheck(type);
        arms = new ArmLayer[type.armCount()];
        for (int index = 0; index < arms.length; index++) {
            var arm = type.arm(index);
            arms[index] = new ArmLayer(type, index, arm.rigType(), arm.lateralOffset(), stateYaw);
        }
        pillarLayers = pillarLayers(stateYaw);
        pillarBounds = pillarBoundsOf(pillarLayers);
        for (var layer : pillarLayers) {
            pillarSources.computeIfAbsent(layer.model(), model -> new UmlPreviewSource(() -> {
                var publication = LatticeModelPipelines.publishedSource(new McModelAssemblies.Reference(model, null));
                return publication == null ? null : publication.pipeline().getModel(publication.key());
            }));
        }
    }

    private static void armCountCheck(OverheadSupportType type) {
        if (type.armCount() < 1 || type.armCount() > 2)
            throw new IllegalStateException("Unsupported arm count for " + type);
    }

    /** The canonical SOUTH-facing reference layout. */
    static List<PillarLayer> pillarLayers() {
        return pillarLayers(90);
    }

    /** The real pillar states and layers used as fixed reference blocks beside the support heading. */
    static List<PillarLayer> pillarLayers(int stateYaw) {
        var block = BuiltInRegistries.BLOCK.get(PILLAR_ID);
        if (!(block instanceof OverheadPillarBlock pillar)) {
            throw new IllegalStateException("Missing overhead pillar block " + PILLAR_ID);
        }
        Direction facing = pillarFacing(stateYaw);
        // Both fixed references render only the plain middle column model, without the bottom base.
        BlockState lower = pillar.defaultBlockState()
                .setValue(OverheadPillarBlock.FACING, facing)
                .setValue(OverheadPillarBlock.VERTICAL_TYPE, OverheadPillarBlock.VerticalType.MIDDLE);
        BlockState upper = pillar.defaultBlockState()
                .setValue(OverheadPillarBlock.FACING, facing)
                .setValue(OverheadPillarBlock.VERTICAL_TYPE, OverheadPillarBlock.VerticalType.MIDDLE);
        var result = new ArrayList<PillarLayer>();
        int layerIndex = 0;
        for (var stacked : List.of(
                new StackedPillar("overhead-pillar-bottom", lower, pillarTranslation(stateYaw, 0)),
                new StackedPillar("overhead-pillar-top", upper, pillarTranslation(stateYaw, 1)))) {
            for (var layer : OverheadModelLayer.forState(stacked.state(), OverheadModelPose.Adjustment.IDENTITY)) {
                result.add(new PillarLayer(stacked.id() + "-" + layerIndex, stacked.state(), layerIndex,
                        layer.model(), new Matrix4f(stacked.translation()).mul(layer.transform())));
                layerIndex++;
            }
        }
        return List.copyOf(result);
    }

    /** Block facing whose model turn (FACING.toYRot() + 90) matches the pillar reference heading. */
    static Direction pillarFacing(int stateYaw) {
        // Pillar FACING.EAST model yaw is 0; the reference turns with the support by 90 - stateYaw.
        return Direction.fromYRot(stateYaw - 180);
    }

    /** Rotates the canonical +Z neighbour cell around the support origin by the same turn as the support model. */
    private static Matrix4f pillarTranslation(int stateYaw, int layerY) {
        var center = OverheadModelLayer.rotateY(new Matrix4f(), 90 - stateYaw)
                .transformPosition(new Vector3f(0, 0, 1));
        return new Matrix4f().translation(center.x - .5f, layerY, center.z - .5f);
    }

    static ModelBounds pillarBoundsOf(List<PillarLayer> layers) {
        ModelBounds result = null;
        for (var layer : layers) {
            var placed = new ModelBounds(0, 0, 0, 1, 1, 1).transform(layer.root());
            result = result == null ? placed : result.union(placed);
        }
        if (result == null) throw new IllegalStateException("Missing concrete pillar layers");
        return result;
    }

    static ModelBounds pillarBoundsFor(int stateYaw) {
        return pillarBoundsOf(pillarLayers(stateYaw));
    }

    List<PillarLayer> pillars() {
        return pillarLayers;
    }

    ModelBounds pillarBounds() {
        return pillarBounds;
    }

    static ModelBounds initialFraming(ModelBounds support, ModelBounds pillars) {
        // Freeze the initial envelope, with room for all root translations and Y rotations.
        double radius = Math.max(Math.hypot(support.minX(), support.minZ()),
                Math.hypot(support.maxX(), support.maxZ())) + 1;
        return new ModelBounds(-radius, support.minY() - 1, -radius, radius, support.maxY() + 1, radius)
                .union(pillars);
    }

    private record StackedPillar(String id, BlockState state, Matrix4f translation) {}
    record PillarLayer(String id, BlockState state, int layer, ResourceLocation model, Matrix4f root) {
        PillarLayer {
            root = new Matrix4f(root);
        }

        @Override
        public Matrix4f root() {
            return new Matrix4f(root);
        }
    }
    private final AABBOutline messenger = glueBox();
    private final AABBOutline contact = glueBox();
    private ModelBounds framing;
    private boolean closed;

    private static final class ArmLayer {
        final int index;
        final OverheadSupportType rigType;
        final float lateralOffset;
        final UmlPreviewSource source;
        OverheadSupportAdjustment value = OverheadSupportAdjustment.ZERO;
        ModelInstance posedInstance;
        boolean dirty = true;
        boolean logged;

        ArmLayer(OverheadSupportType owner, int index, OverheadSupportType rigType, float lateralOffset, int stateYaw) {
            this.index = index;
            this.rigType = rigType;
            this.lateralOffset = lateralOffset;
            source = new UmlPreviewSource(() -> {
                var publication = LatticeModelPipelines.publishedSource(
                        new McModelAssemblies.Reference(rigType.model(), null));
                return publication == null ? null : publication.pipeline().getModel(publication.key());
            });
        }
    }

    public void setValues(float[] next) {
        if (next.length != 8) throw new IllegalArgumentException("Expected eight support controls");
        for (float value : next) if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite control");
        int target = type.isComposite() && armFilter >= 0 ? armFilter : 0;
        setArmValues(target, next);
    }

    /** Sets both hanger drafts; single-arm supports use arm 0 only. */
    public void setAdjustments(OverheadSupportAdjustments next) {
        if (next == null) throw new IllegalArgumentException("Missing support adjustments");
        setArmAdjustment(0, next.arm0());
        if (type.isComposite()) setArmAdjustment(1, next.arm1());
    }

    public void setArmValues(int arm, float[] next) {
        if (next.length != 8) throw new IllegalArgumentException("Expected eight support controls");
        for (float value : next) if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite control");
        if (arm < 0 || arm >= arms.length) throw new IllegalArgumentException("Unknown hanger " + arm);
        setArmAdjustment(arm, OverheadSupportAdjustment.of(next));
    }

    private void setArmAdjustment(int arm, OverheadSupportAdjustment next) {
        if (arm < 0 || arm >= arms.length) throw new IllegalArgumentException("Unknown hanger " + arm);
        var layer = arms[arm];
        if (!layer.value.equals(next)) {
            layer.value = next;
            layer.dirty = true;
        }
    }

    /** For composite previews, controls whether the fixed reference pillars belong to this frame. */
    public void setRenderPillars(boolean value) {
        renderPillars = value;
    }

    /** Standalone SOUTH-facing placement; actual edits use the target block's heading below. */
    static Matrix4f placement(float[] values) { return placement(90, values); }
    static Matrix4f placement(int stateYaw, float[] values) {
        // Reuse the world's T(center) * Ry(-stateYaw + editYaw) * T(offsetXYZ + baseX) * S, removing
        // only its block center. Offsets and the base X preset stay in the model's local frame.
        return new Matrix4f().translation(-.5f, 0, -.5f)
                .mul(OverheadSupportPose.placement(stateYaw, OverheadSupportAdjustment.of(values)));
    }
    static void pose(ModelInstance instance, OverheadSupportType type, float[] values) { OverheadSupportPose.pose(instance, type, OverheadSupportAdjustment.of(values)); }
    static Vector3f goalPosition(ModelInstance instance, String name) { return OverheadSupportPose.goalPosition(instance, name); }

    /** The same root used by the snapshot, exposed without requiring a GPU render. */
    Matrix4f previewPlacement() { return armPlacement(type.isComposite() && armFilter >= 0 ? armFilter : 0); }

    /** Model-local placement of one hanger arm including its fixed lateral mount offset. */
    Matrix4f armPlacement(int arm) {
        var layer = arms[arm];
        return new Matrix4f().translation(-.5f, 0, -.5f)
                .mul(OverheadSupportPose.placement(stateYaw, layer.value, layer.lateralOffset));
    }

    /** Keep the former initial model view while aligning the preview axes to the placed block. */
    float initialYaw(float canonicalYaw) {
        return canonicalYaw + (float) Math.toRadians(stateYaw - 90);
    }

    private static ModelBounds meshBounds(OverheadSupportType rigType) {
        var model = OverheadSupportPose.geometry(rigType);
        ModelBounds bounds = null;
        for (var vertex : model.getVertices()) {
            var point = vertex.getPosition();
            var single = new ModelBounds(point.x, point.y, point.z, point.x, point.y, point.z);
            bounds = bounds == null ? single : bounds.union(single);
        }
        return bounds == null ? new ModelBounds(-.5, 0, -.5, .5, 1, .5) : bounds;
    }

    @Override
    public Snapshot snapshot(LayerLayout layout, float partialTick) {
        if (closed) return null;
        var supportParts = new ArrayList<Part>();
        var armFrames = new ArrayList<ArmFrame>();
        ModelBounds mesh = null;
        for (var arm : arms) {
            if (type.isComposite() && armFilter >= 0 && arm.index != armFilter) continue;
            var instance = arm.source.prepareInstance();
            if (instance == null) return null;
            if (arm.dirty || arm.posedInstance != instance) {
                OverheadSupportPose.pose(instance, arm.rigType, arm.value);
                arm.posedInstance = instance;
                arm.dirty = false;
                if (!arm.logged) {
                    arm.logged = true;
                    LOGGER.info("Overhead support demo IK evaluated: model={}, chains={}, {}={}, {}={}, results={}",
                            arm.rigType.model(), instance.getSkeletonInstance().ikResults().size(),
                            arm.rigType.primaryGoal(), goalPosition(instance, arm.rigType.primaryGoal()),
                            arm.rigType.secondaryGoal(), goalPosition(instance, arm.rigType.secondaryGoal()),
                            instance.getSkeletonInstance().ikResults());
                }
                OverheadSupportPose.freeze(instance);
            }
            var frame = arm.source.snapshot(layout, partialTick);
            if (frame == null) return null;
            if (!type.isComposite()) mesh = frame.bounds();
            armFrames.add(new ArmFrame(arm, frame));
        }
        if (type.isComposite()) {
            for (var arm : arms) {
                var armMesh = meshBounds(arm.rigType);
                mesh = mesh == null ? armMesh : mesh.union(armMesh);
            }
        }
        if (mesh == null) return null;
        var pillarParts = new ArrayList<Part>();
        var pillarBounds = this.pillarBounds;
        if (renderPillars) {
            var pillarFrames = new LinkedHashMap<ResourceLocation, Snapshot>();
            for (var pillar : pillarLayers) {
                var pillarFrame = pillarFrames.get(pillar.model());
                if (pillarFrame == null) {
                    var pillarSource = pillarSources.get(pillar.model());
                    if (pillarSource == null) return null;
                    pillarFrame = pillarSource.snapshot(layout, partialTick);
                    if (pillarFrame == null) return null;
                    pillarFrames.put(pillar.model(), pillarFrame);
                }
                var localBounds = pillarFrame.bounds().transform(pillar.root());
                if (!type.isComposite()) pillarBounds = pillarBounds.union(localBounds);
                var pillarRoot = pillar.root();
                var renderFrame = pillarFrame;
                pillarParts.add(new Part(pillar.id(), pillar.layer(), localBounds, context -> {
                    context.pose().pushPose();
                    try {
                        context.pose().mulPose(pillarRoot);
                        renderFrame.render(context);
                    } finally {
                        context.pose().popPose();
                    }
                }));
            }
        }
        if (framing == null) framing = initialFraming(mesh, pillarBounds);
        var parts = new ArrayList<Part>(pillarParts.size() + armFrames.size());
        parts.addAll(pillarParts);
        for (var entry : armFrames) {
            var arm = entry.arm();
            var frame = entry.frame();
            var root = armPlacement(arm.index);
            String id = "overhead-support-" + type.name() + (type.isComposite() ? "-arm" + arm.index : "");
            parts.add(new Part(id, arm.index, framing, context -> {
                context.pose().pushPose();
                try {
                    context.pose().mulPose(root);
                    frame.render(context);
                    // Actual evaluated group origins; the same root and camera apply to both boxes.
                    renderGoal(messenger, goalPosition(arm.posedInstance, arm.rigType.primaryGoal()), context);
                    renderGoal(contact, goalPosition(arm.posedInstance, arm.rigType.secondaryGoal()), context);
                } finally {
                    context.pose().popPose();
                }
            }));
        }
        return new Snapshot(framing, parts);
    }

    private record ArmFrame(ArmLayer arm, Snapshot frame) {}

    private static AABBOutline glueBox() {
        var outline = new ExactGlueOutline();
        outline.getParams().colored(0x68C586).withFaceTextures(AllSpecialTextures.GLUE, AllSpecialTextures.GLUE)
                .disableLineNormals().disableCull().lineWidth(1 / 64f);
        return outline;
    }

    private static void renderGoal(AABBOutline outline, Vector3f point, Context context) {
        double half = GOAL_SIZE / 2;
        outline.setBounds(new AABB(point.x - half, point.y - half, point.z - half,
                point.x + half, point.y + half, point.z + half));
        outline.render(context.pose(), new LocalOutlineBuffers(context.buffers()), Vec3.ZERO, context.partialTick());
    }

    /** Native Create AABB faces/edges, without the world selection's extra 1/128 block inflation. */
    private static final class ExactGlueOutline extends AABBOutline {
        private ExactGlueOutline() { super(new AABB(0, 0, 0, GOAL_SIZE, GOAL_SIZE, GOAL_SIZE)); }

        @Override
        public void render(com.mojang.blaze3d.vertex.PoseStack pose, SuperRenderTypeBuffer buffers, Vec3 camera, float pt) {
            params.loadColor(colorTemp);
            minPosTemp1.set((float) bb.minX, (float) bb.minY, (float) bb.minZ);
            maxPosTemp1.set((float) bb.maxX, (float) bb.maxY, (float) bb.maxZ);
            renderBoxFaces(pose, buffers, false, null, minPosTemp1, maxPosTemp1, colorTemp,
                    net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
            renderBoxEdges(pose, buffers.getBuffer(net.createmod.catnip.render.PonderRenderTypes.outlineSolid()),
                    minPosTemp1, maxPosTemp1, params.getLineWidth(), colorTemp,
                    net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, true);
        }
    }

    /** The preview's buffers reroute native render types to its FBO and preserve transparent alpha. */
    private record LocalOutlineBuffers(MultiBufferSource target) implements SuperRenderTypeBuffer {
        @Override public VertexConsumer getEarlyBuffer(RenderType type) { return target.getBuffer(type); }
        @Override public VertexConsumer getBuffer(RenderType type) { return target.getBuffer(type); }
        @Override public VertexConsumer getLateBuffer(RenderType type) { return target.getBuffer(type); }
        @Override public void draw() {} // GuiModelPreview owns the end-of-frame flush.
        @Override public void draw(RenderType type) {}
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            for (var arm : arms) arm.source.close();
        } finally {
            try {
                for (var pillarSource : pillarSources.values()) pillarSource.close();
            } finally {
                pillarSources.clear();
                for (var arm : arms) arm.posedInstance = null;
                framing = null;
            }
        }
    }
}
