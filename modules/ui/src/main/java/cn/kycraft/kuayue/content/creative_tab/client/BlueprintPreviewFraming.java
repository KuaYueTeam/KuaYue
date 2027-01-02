package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Computes an initial preview zoom that fits a blueprint's rendered block bounds into the viewport
 * for a given yaw, pitch and aspect ratio. Shared by the creative tab previews and the blueprint
 * table home page.
 */
public final class BlueprintPreviewFraming {

    /** Zoom used when bounds are unavailable or cannot be framed. */
    static final float DEFAULT_ZOOM = 1.0f;

    /** Margin between the projected bounding box and the viewport edges. */
    private static final float FILL = 0.97f;

    private BlueprintPreviewFraming() {
    }

    /**
     * Computes the fit zoom from the assembled snapshot bounds of {@code source}. Do not pass a
     * source that has already been handed to a preview.
     *
     * @param source model source to frame
     * @param aspect viewport width divided by height
     * @param yaw    camera yaw in radians
     * @param pitch  camera pitch in radians
     * @return finite positive fit zoom, or {@link #DEFAULT_ZOOM} when no snapshot is available
     */
    public static float fitZoom(MinecraftModelSource source, float aspect, float yaw, float pitch) {
        MinecraftModelSource.Snapshot snapshot = source.snapshot(LayerLayout.ASSEMBLED, 0);
        return snapshot == null ? DEFAULT_ZOOM : fitZoom(snapshot.bounds(), aspect, yaw, pitch);
    }

    /**
     * Computes the zoom at which the projected {@code bounds} fill the viewport on the limiting axis.
     *
     * @param bounds model bounds in source-local coordinates
     * @param aspect viewport width divided by height
     * @param yaw    camera yaw in radians
     * @param pitch  camera pitch in radians
     * @return finite positive fit zoom, or {@link #DEFAULT_ZOOM} when the input is degenerate
     */
    public static float fitZoom(ModelBounds bounds, float aspect, float yaw, float pitch) {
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
