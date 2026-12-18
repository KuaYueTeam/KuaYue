package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/** Private IK instance; never changes the shared asset or an installed wire. */
public final class OverheadSupportPreviewSource implements MinecraftModelSource {
    private static final Logger LOGGER = LoggerFactory.getLogger(OverheadSupportPreviewSource.class);
    // UML, IK and Create outlines all use blocks: 0.15 blocks = 2.4 Blockbench pixels.
    public static final float GOAL_SIZE = .15f;
    private final OverheadSupportType type;
    private final int stateYaw;
    private final UmlPreviewSource source;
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
    static void pose(ModelInstance instance, float[] values) { OverheadSupportPose.pose(instance, OverheadSupportAdjustment.of(values)); }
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
            pose(instance, values);
            posedInstance = instance;
            dirty = false;
            if (!logged) {
                logged = true;
                LOGGER.info("Overhead support demo IK evaluated: model={}, chains={}, goal1={}, goal3={}, results={}",
                        type.model(), instance.getSkeletonInstance().ikResults().size(), goalPosition(instance, "goal1"),
                        goalPosition(instance, "goal3"), instance.getSkeletonInstance().ikResults());
            }
            OverheadSupportPose.freeze(instance);
        }
        var frame = source.snapshot(layout, partialTick);
        if (frame == null) return null;
        if (framing == null) {
            // Freeze the initial scaled envelope, with room for all root translations and Y rotations.
            framing = framingBounds(frame.bounds());
        }
        var root = previewPlacement();
        return new Snapshot(framing, List.of(new Part("overhead-support-" + type.name(), 0, framing, context -> {
            context.pose().pushPose();
            try {
                context.pose().mulPose(root);
                frame.render(context);
                // Actual evaluated group origins; the same root and camera apply to both boxes.
                renderGoal(messenger, goalPosition(instance, "goal1"), context);
                renderGoal(contact, goalPosition(instance, "goal3"), context);
            } finally {
                context.pose().popPose();
            }
        })));
    }

    /** Camera envelope covering the shared 1.3 model scale plus root translation/yaw margin. */
    static ModelBounds framingBounds(ModelBounds bounds) {
        float minX = Float.POSITIVE_INFINITY, minY = minX, minZ = minX;
        float maxX = Float.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        var scale = OverheadSupportPose.modelScale();
        for (int i = 0; i < 8; i++) {
            var p = scale.transformPosition(new Vector3f(
                    (float) ((i & 1) == 0 ? bounds.minX() : bounds.maxX()),
                    (float) ((i & 2) == 0 ? bounds.minY() : bounds.maxY()),
                    (float) ((i & 4) == 0 ? bounds.minZ() : bounds.maxZ())));
            minX = Math.min(minX, p.x); minY = Math.min(minY, p.y); minZ = Math.min(minZ, p.z);
            maxX = Math.max(maxX, p.x); maxY = Math.max(maxY, p.y); maxZ = Math.max(maxZ, p.z);
        }
        double maxAbsX = Math.max(Math.abs(minX), Math.abs(maxX));
        double maxAbsZ = Math.max(Math.abs(minZ), Math.abs(maxZ));
        double radius = Math.hypot(maxAbsX, maxAbsZ) + 1;
        return new ModelBounds(-radius, minY - 1, -radius, radius, maxY + 1, radius);
    }

    /** World-block side stays 0.15; local half length compensates for the shared root scale. */
    static float goalHalfLocal() {
        return GOAL_SIZE / 2f / OverheadSupportPose.MODEL_SCALE;
    }

    private static AABBOutline glueBox() {
        var outline = new ExactGlueOutline();
        outline.getParams().colored(0x68C586).withFaceTextures(AllSpecialTextures.GLUE, AllSpecialTextures.GLUE)
                .disableLineNormals().disableCull().lineWidth(1 / 64f);
        return outline;
    }

    private static void renderGoal(AABBOutline outline, Vector3f point, Context context) {
        double half = goalHalfLocal();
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
        source.close();
        posedInstance = null;
        framing = null;
    }
}
