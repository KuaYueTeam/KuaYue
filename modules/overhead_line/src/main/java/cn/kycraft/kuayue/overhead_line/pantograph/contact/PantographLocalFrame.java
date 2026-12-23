package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * World-to-local frame of one pantograph installation.
 *
 * <p>The local axes follow the contract: {@code +X} is lateral, {@code +Y} is up (lift) and
 * {@code +Z} is longitudinal. {@code origin} is the installation position ("安装位置"); local
 * coordinates are relative to it. The three supplied world-space axes may come from any rigid
 * rotation (yaw, ramp pitch and roll), so slopes and cambered vehicles work without special
 * cases. Axis vectors are orthonormalised with the supplied forward and right directions as the
 * primary directions; the up direction is derived as {@code forward x right} to keep a
 * right-handed frame.</p>
 *
 * <p>All methods are pure and allocation-only; no Minecraft level or client state is involved.</p>
 */
public final class PantographLocalFrame {
    private static final double NORMAL_EPSILON = 1.0e-9;

    private final Vec3 origin;
    private final Vec3 right;
    private final Vec3 up;
    private final Vec3 forward;

    private PantographLocalFrame(Vec3 origin, Vec3 right, Vec3 up, Vec3 forward) {
        this.origin = origin;
        this.right = right;
        this.up = up;
        this.forward = forward;
    }

    /**
     * Builds a frame from an installation position and three world-space axis directions.
     *
     * @param origin  installation position in world coordinates
     * @param right   approximate world direction of local {@code +X} (lateral)
     * @param up      approximate world direction of local {@code +Y} (lift); its side is verified
     *                against {@code forward x right}
     * @param forward approximate world direction of local {@code +Z} (longitudinal)
     * @throws IllegalArgumentException if a vector is not finite, is zero-length, or the axes are
     *                                  degenerate or left-handed
     */
    public static PantographLocalFrame of(Vec3 origin, Vec3 right, Vec3 up, Vec3 forward) {
        requireFinite(origin, "origin");
        requireFinite(right, "right");
        requireFinite(up, "up");
        requireFinite(forward, "forward");

        Vec3 forwardUnit = normalize(forward, "forward");
        Vec3 projectedRight = right.subtract(forwardUnit.scale(right.dot(forwardUnit)));
        Vec3 rightUnit = normalize(projectedRight, "right");
        Vec3 upUnit = forwardUnit.cross(rightUnit);
        if (upUnit.lengthSqr() < NORMAL_EPSILON * NORMAL_EPSILON) {
            throw new IllegalArgumentException("forward and right are parallel");
        }
        upUnit = upUnit.normalize();
        if (upUnit.dot(up) <= 0.0) {
            throw new IllegalArgumentException(
                    "axes must be right-handed: up must point to the same side as forward x right");
        }
        return new PantographLocalFrame(origin, rightUnit, upUnit, forwardUnit);
    }

    /** Installation position (local origin) in world coordinates. */
    public Vec3 origin() {
        return origin;
    }

    /** Unit world direction of local {@code +X} (lateral). */
    public Vec3 right() {
        return right;
    }

    /** Unit world direction of local {@code +Y} (lift). */
    public Vec3 up() {
        return up;
    }

    /** Unit world direction of local {@code +Z} (longitudinal). */
    public Vec3 forward() {
        return forward;
    }

    /** Converts a world position into local coordinates relative to the installation position. */
    public Vec3 toLocal(Vec3 world) {
        Objects.requireNonNull(world, "world");
        Vec3 offset = world.subtract(origin);
        return new Vec3(offset.dot(right), offset.dot(up), offset.dot(forward));
    }

    /** Converts local coordinates relative to the installation position into a world position. */
    public Vec3 toWorld(Vec3 local) {
        Objects.requireNonNull(local, "local");
        return origin
                .add(right.scale(local.x))
                .add(up.scale(local.y))
                .add(forward.scale(local.z));
    }

    /**
     * Returns a frame with the same orientation but a different local origin.
     *
     * <p>Used by the query to evaluate a sample point along the swept head path without changing
     * the world orientation of the pantograph.</p>
     */
    public PantographLocalFrame withOrigin(Vec3 newOrigin) {
        requireFinite(newOrigin, "origin");
        return new PantographLocalFrame(newOrigin, right, up, forward);
    }

    private static Vec3 normalize(Vec3 vector, String name) {
        double lengthSqr = vector.lengthSqr();
        if (!(lengthSqr > NORMAL_EPSILON * NORMAL_EPSILON)) {
            throw new IllegalArgumentException(name + " has zero length");
        }
        return vector.scale(1.0 / Math.sqrt(lengthSqr));
    }

    private static void requireFinite(@Nullable Vec3 vector, String name) {
        if (vector == null) {
            throw new NullPointerException(name + " must not be null");
        }
        if (!Double.isFinite(vector.x) || !Double.isFinite(vector.y) || !Double.isFinite(vector.z)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
