package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

/**
 * Motion parameters from the contract's {@code motion} object.
 *
 * @param activeRaiseSpeed  block/tick, active raise towards the top stop
 * @param activeLowerSpeed  block/tick, active lower towards the bottom stop
 * @param contactFollowSpeed block/tick, normal wire following while in contact
 * @param maxVerticalSpeed  block/tick, absolute vertical speed limit
 * @param acceleration      block/tick^2, acceleration/deceleration magnitude
 */
public record PantographMotion(
        double activeRaiseSpeed,
        double activeLowerSpeed,
        double contactFollowSpeed,
        double maxVerticalSpeed,
        double acceleration) {

    public PantographMotion {
        requirePositive(activeRaiseSpeed, "activeRaiseSpeed");
        requirePositive(activeLowerSpeed, "activeLowerSpeed");
        requirePositive(contactFollowSpeed, "contactFollowSpeed");
        requirePositive(maxVerticalSpeed, "maxVerticalSpeed");
        requirePositive(acceleration, "acceleration");
        double fastestControlled = Math.max(activeRaiseSpeed, Math.max(activeLowerSpeed, contactFollowSpeed));
        if (maxVerticalSpeed < fastestControlled) {
            throw new IllegalArgumentException(
                    "maxVerticalSpeed must be >= activeRaiseSpeed, activeLowerSpeed and contactFollowSpeed");
        }
    }

    private static void requirePositive(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and > 0, got " + value);
        }
    }
}
