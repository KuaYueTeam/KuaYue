package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.kuayue.overhead_line.block.decorating.OverheadPillarBlock;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelLayer;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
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
    private final UmlPreviewSource source;
    private final List<PillarLayer> pillarLayers;
    private final ModelBounds pillarBounds;
    private final Map<ResourceLocation, UmlPreviewSource> pillarSources = new LinkedHashMap<>();
    public OverheadSupportPreviewSource() { this(OverheadSupportType.A1); }
    public OverheadSupportPreviewSource(OverheadSupportType type) {
        this(type, null);
    }
    public OverheadSupportPreviewSource(OverheadSupportType type, BlockState state) {
        this.type = type;
        // The standalone demo uses SOUTH; a placed support must use its actual block heading.
        this.stateYaw = state == null ? 90 : ((ModelledOverheadSupportBlock) state.getBlock()).modelYaw(state);
        source = new UmlPreviewSource(() -> {
            var publication = LatticeModelPipelines.publishedSource(new McModelAssemblies.Reference(type.model(), null));
            return publication == null ? null : publication.pipeline().getModel(publication.key());
        });
        pillarLayers = pillarLayers(stateYaw);
        pillarBounds = pillarBoundsOf(pillarLayers);
        for (var layer : pillarLayers) {
            pillarSources.computeIfAbsent(layer.model(), model -> new UmlPreviewSource(() -> {
                var publication = LatticeModelPipelines.publishedSource(new McModelAssemblies.Reference(model, null));
                return publication == null ? null : publication.pipeline().getModel(publication.key());
            }));
        }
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
    private final float[] values = new float[8];
    private ModelInstance posedInstance;
    private ModelBounds framing;
    private boolean dirty = true;
    private boolean logged;
    private boolean closed;

    public void setValues(float[] next) {
        if (next.length != values.length) throw new IllegalArgumentException("Expected eight support controls");
        for (float value : next) if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite control");
        for (int i = 0; i < 4; i++) if (values[i] != next[i]) dirty = true;
        System.arraycopy(next, 0, values, 0, values.length);
    }

    /** Standalone SOUTH-facing placement; actual edits use the target block's heading below. */
    static Matrix4f placement(float[] values) { return placement(90, values); }
    private static Matrix4f placement(int stateYaw, float[] values) {
        // Reuse the world's T(offsetXYZ) * Ry(-stateYaw + editYaw), removing only its block center.
        // Offsets remain in world XYZ and are never rotated or swapped separately from the model.
        return new Matrix4f().translation(-.5f, 0, -.5f)
                .mul(OverheadSupportPose.placement(stateYaw, OverheadSupportAdjustment.of(values)));
    }
    static void pose(ModelInstance instance, OverheadSupportType type, float[] values) { OverheadSupportPose.pose(instance, type, OverheadSupportAdjustment.of(values)); }
    static Vector3f goalPosition(ModelInstance instance, String name) { return OverheadSupportPose.goalPosition(instance, name); }

    /** The same root used by the snapshot, exposed without requiring a GPU render. */
    Matrix4f previewPlacement() { return placement(stateYaw, values); }

    /** Keep the former initial model view while aligning the preview axes to the placed block. */
    float initialYaw(float canonicalYaw) {
        return canonicalYaw + (float) Math.toRadians(stateYaw - 90);
    }

    @Override
    public Snapshot snapshot(LayerLayout layout, float partialTick) {
        if (closed) return null;
        var instance = source.prepareInstance();
        if (instance == null) return null;
        if (dirty || posedInstance != instance) {
            pose(instance, type, values);
            posedInstance = instance;
            dirty = false;
            if (!logged) {
                logged = true;
                LOGGER.info("Overhead support demo IK evaluated: model={}, chains={}, {}={}, {}={}, results={}",
                        type.model(), instance.getSkeletonInstance().ikResults().size(), type.primaryGoal(),
                        goalPosition(instance, type.primaryGoal()), type.secondaryGoal(),
                        goalPosition(instance, type.secondaryGoal()), instance.getSkeletonInstance().ikResults());
            }
            OverheadSupportPose.freeze(instance);
        }
        var frame = source.snapshot(layout, partialTick);
        if (frame == null) return null;
        var root = previewPlacement();
        var pillarFrames = new LinkedHashMap<ResourceLocation, Snapshot>();
        var pillarBounds = this.pillarBounds;
        var parts = new ArrayList<Part>();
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
            pillarBounds = pillarBounds.union(localBounds);
            var pillarRoot = pillar.root();
            var renderFrame = pillarFrame;
            parts.add(new Part(pillar.id(), pillar.layer(), localBounds, context -> {
                context.pose().pushPose();
                try {
                    context.pose().mulPose(pillarRoot);
                    renderFrame.render(context);
                } finally {
                    context.pose().popPose();
                }
            }));
        }
        if (framing == null) framing = initialFraming(frame.bounds(), pillarBounds);
        parts.add(new Part("overhead-support-" + type.name(), 0, framing, context -> {
            context.pose().pushPose();
            try {
                context.pose().mulPose(root);
                frame.render(context);
                // Actual evaluated group origins; the same root and camera apply to both boxes.
                renderGoal(messenger, goalPosition(instance, type.primaryGoal()), context);
                renderGoal(contact, goalPosition(instance, type.secondaryGoal()), context);
            } finally {
                context.pose().popPose();
            }
        }));
        return new Snapshot(framing, parts);
    }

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
            source.close();
        } finally {
            try {
                for (var pillarSource : pillarSources.values()) pillarSource.close();
            } finally {
                pillarSources.clear();
                posedInstance = null;
                framing = null;
            }
        }
    }
}
