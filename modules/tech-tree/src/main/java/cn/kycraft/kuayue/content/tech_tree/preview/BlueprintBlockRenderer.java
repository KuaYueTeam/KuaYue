package cn.kycraft.kuayue.content.tech_tree.preview;

import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;

import cn.kycraft.lattice.scene.SceneModels;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Shows a blueprint on each blueprint table through Lattice's world model scene.
 *
 * <p>All vehicles share a unified world-space scale so small vehicles (e.g. JY290) stay
 * proportionally small while full-size locomotives keep their true relative size. Left-clicking
 * the model lifts it toward the camera for FPS-style inspection controlled via WASD + PgUp/PgDn
 * using quaternion orientation.</p>
 */
public final class BlueprintBlockRenderer {

    /** Unified world-space scale (1 schematic block = 0.025 world blocks). */
    private static final float UNIFIED_SCALE = 0.025f;
    /** Safety cap on the longest axis in world blocks so oversized structures stay on the table. */
    private static final double MAX_EXTENT = 0.72;

    /** Extra lift above the block origin. */
    public static final float TOP_LIFT = 0.16f;

    private static final double DEGREES_PER_PIXEL = 2d;

    /** Height above the table anchor where the model floats during level-camera inspection. */
    private static final double INSPECT_LIFT_Y = 0.55;
    private static final float INSPECT_SCALE_MULT = 1.65f;
    /** Angular speed in radians per second for WASD / PgUp / PgDn. */
    private static final float INSPECT_ROTATE_SPEED = 2.0f;
    private static final float INSPECT_BLEND_SPEED = 4.5f;

    private SceneModels scene;
    private SceneModels.Entry model;
    private AABB modelBounds;
    private Vec3 anchor;
    private float baseYaw;
    private float dragYaw;
    private float scale;
    private Matrix4f modelToWorld;

    /** FPS-style inspect state using pure quaternion orientation. */
    private boolean inspecting;
    private float inspectBlend;
    private final Quaternionf inspectRotation = new Quaternionf();
    private long lastTickNanos;

    public void bind(BlockPos table, ResourceLocation blueprint, float yaw, Vec3 anchor) {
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
            double longest = Math.max(1.0, dimensions.longestAxis());
            scale = (float) Math.min(UNIFIED_SCALE, MAX_EXTENT / longest);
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
    public void close() {
        if (scene != null) scene.close();
        scene = null;
        model = null;
        modelToWorld = null;
        dragYaw = 0;
        inspecting = false;
        inspectBlend = 0f;
        inspectRotation.identity();
        lastTickNanos = 0L;
    }

    public boolean isInspecting() {
        return inspecting && model != null;
    }

    public float inspectBlend() {
        return smoothStep(inspectBlend);
    }

    public Vec3 inspectFocusPoint() {
        return anchor == null ? Vec3.ZERO : anchor.add(0.0, INSPECT_LIFT_Y, 0.0);
    }

    public void setInspecting(boolean active) {
        if (model == null) {
            inspecting = false;
            return;
        }
        if (inspecting == active) return;
        inspecting = active;
        if (active) {
            inspectRotation.identity();
        }
        lastTickNanos = System.nanoTime();
        updateTransform();
    }

    public boolean hit(Vec3 eye, Vec3 boardPoint) {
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

    public boolean rotate(double dragX) {
        if (model == null || inspecting) return false;
        dragYaw = (float) ((dragYaw + dragX * DEGREES_PER_PIXEL) % 360);
        updateTransform();
        return true;
    }

    /**
     * Advances the FPS-style pick-up animation and applies WASD + PgUp/PgDn rotations
     * via quaternion multiplication (no Euler gimbal lock).
     */
    public void tickInspect(boolean pitchUp, boolean pitchDown, boolean yawLeft, boolean yawRight,
                     boolean rollLeft, boolean rollRight) {
        if (model == null) return;
        if (!inspecting && inspectBlend <= 0f) {
            lastTickNanos = 0L;
            return;
        }
        long now = System.nanoTime();
        float dt = lastTickNanos == 0L ? 0.016f : Math.min(0.05f, (now - lastTickNanos) * 1e-9f);
        lastTickNanos = now;

        float target = inspecting ? 1f : 0f;
        if (inspectBlend < target) {
            inspectBlend = Math.min(target, inspectBlend + INSPECT_BLEND_SPEED * dt);
        } else if (inspectBlend > target) {
            inspectBlend = Math.max(target, inspectBlend - INSPECT_BLEND_SPEED * dt);
        }

        if (inspecting) {
            float dPitch = ((pitchUp ? 1f : 0f) - (pitchDown ? 1f : 0f)) * INSPECT_ROTATE_SPEED * dt;
            float dYaw = ((yawRight ? 1f : 0f) - (yawLeft ? 1f : 0f)) * INSPECT_ROTATE_SPEED * dt;
            float dRoll = ((rollLeft ? 1f : 0f) - (rollRight ? 1f : 0f)) * INSPECT_ROTATE_SPEED * dt;
            if (dPitch != 0f || dYaw != 0f || dRoll != 0f) {
                Quaternionf delta = new Quaternionf().rotateY(dYaw).rotateX(dPitch).rotateZ(dRoll);
                inspectRotation.mul(delta).normalize();
            }
        } else if (inspectBlend <= 0f) {
            inspectRotation.identity();
        }
        updateTransform();
    }

    private void updateTransform() {
        Vec3 center = modelBounds.getCenter();
        float t = smoothStep(inspectBlend);

        Vec3 targetPos = t > 0f ? anchor.lerp(inspectFocusPoint(), t) : anchor;

        float currentScale = scale * (1f + (INSPECT_SCALE_MULT - 1f) * t);
        Quaternionf baseQ = new Quaternionf().rotateY((float) Math.toRadians(baseYaw + dragYaw));
        Quaternionf inspectQ = new Quaternionf().slerp(inspectRotation, t);
        Quaternionf finalQ = new Quaternionf(inspectQ).mul(baseQ).normalize();

        // On the table, pivot at the bottom center; when lifted for inspection, pivot at the 3D center.
        double pivotY = modelBounds.minY + (center.y - modelBounds.minY) * t;

        modelToWorld = new Matrix4f()
                .translate((float) targetPos.x, (float) targetPos.y, (float) targetPos.z)
                .rotate(finalQ)
                .scale(currentScale)
                .translate((float) -center.x, (float) -pivotY, (float) -center.z);
        model.transform(modelToWorld);
    }

    private static float smoothStep(float x) {
        float clamped = Math.max(0f, Math.min(1f, x));
        return clamped * clamped * (3f - 2f * clamped);
    }
}
