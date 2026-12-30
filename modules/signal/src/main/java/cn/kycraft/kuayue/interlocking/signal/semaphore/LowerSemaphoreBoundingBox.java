package cn.kycraft.kuayue.interlocking.signal.semaphore;

import net.minecraft.world.phys.AABB;

/**
 * Collision box of a lower semaphore, derived automatically from its display state.
 *
 * <p>The box covers the base, the pole(s) and every mounted head as one axis-aligned box in
 * model-local blocks (the assembly origin sits at the base's ground centre). The yaw is baked in:
 * the footprint is rotated around the origin exactly like {@code SemaphoreModel} renders it
 * ({@code rotateY(-yaw)}, Minecraft convention: 0 = facing +Z).</p>
 *
 * <p>Only the {@link LowerSemaphoreDisplayModel} contributes: the control boxes live in the
 * sibling {@link CtrlboxDisplayModel} and are not part of this box.</p>
 */
public final class LowerSemaphoreBoundingBox {

    /** Footprint and height constants of the shipped models, in Blockbench pixels (16 px = 1 block). */
    /** Base half-width: the single base spans x = -5.5..5.5, the wide base x = -8..8. */
    private static final float HALF_W_SINGLE_PX = 5.5f;
    private static final float HALF_W_DUAL_PX = 8f;
    /** Front face of a head (z = -10.08333) to the base's back face (z = +4). */
    private static final float Z_MIN_PX = -10.08333f;
    private static final float Z_MAX_PX = 4f;
    /** Same layout constants as {@code SemaphoreModel}: first head bottom and the 7 px pitch. */
    private static final float FIRST_LIGHT_Y_PX = 12.5f;
    private static final float LIGHT_PITCH_PX = 7f;

    private final AABB box;

    private LowerSemaphoreBoundingBox(AABB box) {
        this.box = box;
    }

    /** Builds the collision box for one display state; yaw is already applied. */
    public static LowerSemaphoreBoundingBox of(LowerSemaphoreDisplayModel display) {
        float halfW = (display.isDual() ? HALF_W_DUAL_PX : HALF_W_SINGLE_PX) / 16f;
        float minZ = Z_MIN_PX / 16f, maxZ = Z_MAX_PX / 16f;
        // The pole tops out at 12.5 + yOffset + 7 * count px; a count of zero keeps the unstretched pole.
        int count = Math.max(1, Math.max(display.getLeftCount(), display.getRightCount()));
        float height = (FIRST_LIGHT_Y_PX + display.getYOffset() + LIGHT_PITCH_PX * count) / 16f;
        float minX = -halfW;
        if (display instanceof SignalInstallationDisplay d) {
            int pitch = (int) LIGHT_PITCH_PX;
            int span = Math.max(d.fullHeight(true, pitch), d.fullHeight(false, pitch));
            height = (FIRST_LIGHT_Y_PX + d.getYOffset() + span + (d.lowPost() ? 0 : .5f)) / 16f;
            if (d.sideMounted()) minX = -11f / 16f;
        }
        return new LowerSemaphoreBoundingBox(box(minX, halfW, minZ, maxZ, height, display.getYaw()));
    }

    /** Rotates the four footprint corners around the assembly origin and bounds them again. */
    private static AABB box(float left, float right, float minZ, float maxZ, float height, int yawDegrees) {
        double yaw = Math.toRadians(-yawDegrees);
        double cos = Math.cos(yaw), sin = Math.sin(yaw);
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double rotatedMinZ = Double.POSITIVE_INFINITY, rotatedMaxZ = Double.NEGATIVE_INFINITY;
        for (double x : new double[]{left, right}) {
            for (double z : new double[]{minZ, maxZ}) {
                double rotatedX = x * cos - z * sin;
                double rotatedZ = x * sin + z * cos;
                minX = Math.min(minX, rotatedX);
                maxX = Math.max(maxX, rotatedX);
                rotatedMinZ = Math.min(rotatedMinZ, rotatedZ);
                rotatedMaxZ = Math.max(rotatedMaxZ, rotatedZ);
            }
        }
        return new AABB(minX, 0d, rotatedMinZ, maxX, height, rotatedMaxZ);
    }

    /** The computed collision box in model-local blocks. */
    public AABB box() {
        return box;
    }
}
