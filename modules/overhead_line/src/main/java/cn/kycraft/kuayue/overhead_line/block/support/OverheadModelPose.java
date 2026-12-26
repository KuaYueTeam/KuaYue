package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Objects;

/** The root transform shared by the placed model, its bounds and world-space wire endpoints. */
public record OverheadModelPose(int yawDegrees, Vec3 modelOffset, Adjustment adjustment) {
    /** Transform model-space blocks into coordinates relative to the block's lower corner. */
    public Matrix4f localTransform() {
        Vec3 center = OverheadLineAnchorTransform.PIVOT;
        Vec3 translation = adjustment.translation();
        Vec3 scale = adjustment.scale();
        // The registry's historical offset axes are (x, -z, y). Y yaw in the renderer is -modelYaw.
        return OverheadModelLayer.rotateY(new Matrix4f()
                .translation((float) center.x, (float) center.y, (float) center.z),
                        -((double) yawDegrees + adjustment.yawDegrees()))
                .translate((float) (modelOffset.x + translation.x), (float) (modelOffset.z + translation.y),
                        (float) (-modelOffset.y + translation.z))
                .scale((float) scale.x, (float) scale.y, (float) scale.z)
                .translate((float) -center.x, (float) -center.y, (float) -center.z);
    }

    public Vec3 toWorld(BlockPos pos, Vec3 modelPoint) {
        Vector3f local = localTransform().transformPosition(
                (float) modelPoint.x, (float) modelPoint.y, (float) modelPoint.z, new Vector3f());
        return Vec3.atLowerCornerOf(pos).add(local.x, local.y, local.z);
    }

    /** Smallest block-local cuboid enclosing model bounds after the same transform as the renderer. */
    public AABB transformBounds(AABB modelBounds) {
        Matrix4f transform = localTransform();
        Vector3f corner = new Vector3f();
        double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        for (int i = 0; i < 8; i++) {
            transform.transformPosition((float) ((i & 1) == 0 ? modelBounds.minX : modelBounds.maxX),
                    (float) ((i & 2) == 0 ? modelBounds.minY : modelBounds.maxY),
                    (float) ((i & 4) == 0 ? modelBounds.minZ : modelBounds.maxZ), corner);
            minX = Math.min(minX, corner.x); maxX = Math.max(maxX, corner.x);
            minY = Math.min(minY, corner.y); maxY = Math.max(maxY, corner.y);
            minZ = Math.min(minZ, corner.z); maxZ = Math.max(maxZ, corner.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Translation and scale use native model axes. Yaw uses the registry's sign convention. */
    public record Adjustment(Vec3 translation, float yawDegrees, Vec3 scale) {
        public static final Adjustment IDENTITY = new Adjustment(Vec3.ZERO, 0, new Vec3(1, 1, 1));
        private static final double MAX_TRANSLATION = 64;
        private static final double MAX_SCALE = 64;

        public Adjustment {
            Objects.requireNonNull(translation, "translation");
            Objects.requireNonNull(scale, "scale");
            if (!inRange(translation, -MAX_TRANSLATION, MAX_TRANSLATION)
                    || !inRange(scale, 1 / MAX_SCALE, MAX_SCALE) || !Float.isFinite(yawDegrees)) {
                throw new IllegalArgumentException("Invalid overhead model translation, yaw or scale");
            }
            yawDegrees = Mth.wrapDegrees(yawDegrees);
        }

        private static boolean inRange(Vec3 value, double min, double max) {
            return value.x >= min && value.x <= max && value.y >= min && value.y <= max
                    && value.z >= min && value.z <= max;
        }
    }
}
