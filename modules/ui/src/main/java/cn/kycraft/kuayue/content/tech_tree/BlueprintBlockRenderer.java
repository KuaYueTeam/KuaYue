package cn.kycraft.kuayue.content.tech_tree;

import lib.kasuga.scene.SceneModels;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import lib.kasuga.rendering.models.mc.scene.BlockDimensions;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;


/**
 * Shows a blueprint on each blueprint table through Kasuga's world model scene.
 *
 * <p>Kasuga's {@code SceneModels} is a world-space display: it registers a render pipeline phase, allocates
 * the preview buffers, subtracts the camera position and hands the source a context it can actually draw
 * with. Drawing a source directly with the caller's buffer source produces no geometry at all.</p>
 *
 * <p>One scene per table, because a scene owns the model source it is given and closes it on
 * {@code close()}. A single shared scene made hiding one table destroy the models on every other table, and
 * made a re-show mount an already-closed source.</p>
 */
final class BlueprintBlockRenderer {

    /** World size of the fitted model's longest axis, in blocks. */
    private static final double FIT_EXTENT = 0.4;

    /**
     * Extra lift above the block origin.
     *
     * <p>The drawn table top of the model is above the collision box, so anchoring at y+1.01 leaves the
     * structure sunk into the table; this raises it onto the visible surface.</p>
     */
    static final float TOP_LIFT = 0.16f;

    private static final double DEGREES_PER_PIXEL = 2d;

    private SceneModels scene;
    private SceneModels.Entry model;
    private AABB modelBounds;
    private Vec3 anchor;
    private float baseYaw;
    private float dragYaw;
    private float scale;
    private Matrix4f modelToWorld;

    /**
     * Mounts the blueprint on one table.
     *
     * <p>Decodes a fresh source every time: the previous one was closed together with its scene, and a
     * closed source draws nothing.</p>
     */
    void bind(BlockPos table, ResourceLocation blueprint, float yaw, Vec3 anchor) {
        close();
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        var source = BlueprintPreview.freshSource(blueprint);
        if (source == null) {
            TechTreeSystem.LOGGER.warn("No model to mount on table {}", table);
            return;
        }
        var dimensions = source.dimensions().orElse(null);
        if (dimensions == null || dimensions.longestAxis() <= 0) {
            source.close();
            return;
        }

        SceneModels opened = null;
        boolean adopted = false;
        try {
            opened = SceneModels.open(level);
            var entry = opened.add(source, Vec3.ZERO);
            adopted = true;
            int minX = source.geometryElements().stream().mapToInt(element -> element.x()).min().orElse(0);
            int minY = source.geometryElements().stream().mapToInt(element -> element.y()).min().orElse(0);
            int minZ = source.geometryElements().stream().mapToInt(element -> element.z()).min().orElse(0);
            modelBounds = new AABB(minX, minY, minZ,
                    minX + dimensions.length(), minY + dimensions.height(), minZ + dimensions.width());
            this.anchor = anchor;
            baseYaw = dimensions.width() > dimensions.length() ? yaw + 90f : yaw;
            scale = (float) (FIT_EXTENT / dimensions.longestAxis());
            model = entry;
            updateTransform();
            entry.visible(true);
            scene = opened;
        } catch (RuntimeException failure) {
            if (opened != null) opened.close();
            if (!adopted) source.close();
            model = null;
            modelToWorld = null;
            TechTreeSystem.LOGGER.warn("Blueprint {} could not be mounted on table {}", blueprint, table, failure);
        }
    }

    /** Removes the model and releases its source. */
    void close() {
        if (scene != null) scene.close();
        scene = null;
        model = null;
        modelToWorld = null;
        dragYaw = 0;
    }

    boolean hit(Vec3 eye, Vec3 boardPoint) {
        if (modelToWorld == null) return false;
        Matrix4f inverse = new Matrix4f(modelToWorld).invert();
        Vec3 start = localPoint(inverse, eye);
        Vec3 end = localPoint(inverse, boardPoint);
        return modelBounds.contains(start) || modelBounds.clip(start, end).isPresent();
    }

    private static Vec3 localPoint(Matrix4f inverse, Vec3 point) {
        Vector3f local = inverse.transformPosition((float) point.x, (float) point.y, (float) point.z, new Vector3f());
        return new Vec3(local.x, local.y, local.z);
    }

    boolean rotate(double dragX) {
        if (model == null) return false;
        dragYaw = (float) ((dragYaw + dragX * DEGREES_PER_PIXEL) % 360);
        updateTransform();
        return true;
    }

    private void updateTransform() {
        Vec3 center = modelBounds.getCenter();
        modelToWorld = new Matrix4f()
                .translate((float) anchor.x, (float) anchor.y, (float) anchor.z)
                .rotateY((float) Math.toRadians(baseYaw + dragYaw))
                .scale(scale)
                .translate((float) -center.x, (float) -modelBounds.minY, (float) -center.z);
        model.transform(modelToWorld);
    }
}
