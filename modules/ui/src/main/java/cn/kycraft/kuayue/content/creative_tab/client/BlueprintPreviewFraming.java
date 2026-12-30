package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Computes an initial zoom that fits the rendered block bounds of a blueprint into a preview viewport.
 *
 * <p>Lattice's {@code ModelPreviewCamera} frames every preview around the bounding sphere of the
 * model bounds, so a long train leaves large empty margins at zoom {@code 1}. This class uses the
 * same camera formula together with the bounds of the actual rendered (non-air) blocks, projects
 * the eight bounding box corners through the default yaw/pitch rotation, and solves for the zoom
 * at which the projected box fills the viewport on its limiting axis.</p>
 */
final class BlueprintPreviewFraming {

    /** Zoom used while bounds are unavailable or cannot be framed. */
    static final float DEFAULT_ZOOM = 1.0f;

    /** Small margin kept between the projected bounding box and the viewport edges. */
    private static final float FILL = 0.97f;

    private BlueprintPreviewFraming() {
    }

    /**
     * Samples the source in its assembled layout and computes the fit zoom from its rendered bounds.
     * The source is not modified and must not have been handed to a preview yet.
     *
     * @param source model source to frame
     * @param aspect viewport width divided by height
     * @param yaw    camera yaw in radians
     * @param pitch  camera pitch in radians
     * @return a finite positive fit zoom, or {@link #DEFAULT_ZOOM} when no snapshot is available
     */
    static float fitZoom(MinecraftModelSource source, float aspect, float yaw, float pitch) {
        MinecraftModelSource.Snapshot snapshot = source.snapshot(LayerLayout.ASSEMBLED, 0);
        return snapshot == null ? DEFAULT_ZOOM : fitZoom(snapshot.bounds(), aspect, yaw, pitch);
    }

    /**
     * Computes the zoom that makes the projected bounds fill the viewport, mirroring the
     * half-extent and radius formula of Lattice's {@code ModelPreviewCamera.frame}.
     *
     * @param bounds model bounds in source-local coordinates
     * @param aspect viewport width divided by height
     * @param yaw    camera yaw in radians
     * @param pitch  camera pitch in radians
     * @return a finite positive fit zoom, or {@link #DEFAULT_ZOOM} when the input is degenerate
     */
    static float fitZoom(ModelBounds bounds, float aspect, float yaw, float pitch) {
        if (!(aspect > 0) || !Float.isFinite(aspect)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            return DEFAULT_ZOOM;
        }
        Vector3f min = bounds.minimum();
        Vector3f max = bounds.maximum();
        Vector3f center = new Vector3f(min).add(max).mul(.5f);
        float radius = Math.max(.001f, new Vector3f(max).sub(min).length() * .5f);
        // Same half-extents ModelPreviewCamera.frame uses at zoom = 1.
        float baseHalfHeight = radius * 1.1f * Math.max(1f, 1f / aspect);
        float baseHalfWidth = baseHalfHeight * aspect;
        if (!(baseHalfHeight > 0) || !(baseHalfWidth > 0)
                || !Float.isFinite(baseHalfHeight) || !Float.isFinite(baseHalfWidth)) {
            return DEFAULT_ZOOM;
        }
        // Same rotation order as ModelPreviewCamera: view = Rx(pitch) * Ry(yaw) * (point - center).
        Matrix4f rotation = new Matrix4f().rotateX(pitch).rotateY(yaw);
        float maxAbsX = 0;
        float maxAbsY = 0;
        Vector3f corner = new Vector3f();
        for (int i = 0; i < 8; i++) {
            corner.set((i & 1) == 0 ? min.x : max.x,
                    (i & 2) == 0 ? min.y : max.y,
                    (i & 4) == 0 ? min.z : max.z).sub(center);
            rotation.transformPosition(corner);
            maxAbsX = Math.max(maxAbsX, Math.abs(corner.x));
            maxAbsY = Math.max(maxAbsY, Math.abs(corner.y));
        }
        float limit = Math.max(maxAbsX / baseHalfWidth, maxAbsY / baseHalfHeight);
        if (!(limit > 0) || !Float.isFinite(limit)) {
            return DEFAULT_ZOOM;
        }
        float zoom = FILL / limit;
        return Float.isFinite(zoom) && zoom > 0 ? zoom : DEFAULT_ZOOM;
    }
}
