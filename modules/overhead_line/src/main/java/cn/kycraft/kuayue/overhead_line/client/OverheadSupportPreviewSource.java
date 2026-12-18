package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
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
    private final UmlPreviewSource source;
    public OverheadSupportPreviewSource() { this(OverheadSupportType.A1); }
    public OverheadSupportPreviewSource(OverheadSupportType type) {
        this.type = type;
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

    /** Model +X is forward, +Z right, +Y up. Zero heading points +Z.
     * Positive yaw is right handed about +Y (+Z turns toward +X).
     * Solve local anchors first, then place the whole model once: T * Ry(yaw - 90°). */
    static Matrix4f placement(float[] values) { return OverheadSupportPose.placement(OverheadSupportAdjustment.of(values)); }
    static void pose(ModelInstance instance, float[] values) { OverheadSupportPose.pose(instance, OverheadSupportAdjustment.of(values)); }
    static Vector3f goalPosition(ModelInstance instance, String name) { return OverheadSupportPose.goalPosition(instance, name); }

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
            // Freeze the initial envelope, with room for all root translations and Y rotations.
            var b = frame.bounds();
            double radius = Math.max(Math.hypot(b.minX(), b.minZ()), Math.hypot(b.maxX(), b.maxZ())) + 1;
            framing = new ModelBounds(-radius, b.minY() - 1, -radius, radius, b.maxY() + 1, radius);
        }
        var root = placement(values);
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
        source.close();
        posedInstance = null;
        framing = null;
    }
}
