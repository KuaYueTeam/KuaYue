package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

/**
 * Mechanism link lengths in blocks and the small-arm base angle in radians.
 *
 * <p>This is the runtime form of the contract's {@code linkLengths} object. The
 * unit conversion from the legacy pixel/degree values lives only in
 * {@link LegacyUnits}; all values in this record are already blocks/radians.</p>
 */
public record LinkLengths(
        double baselineLength,
        double largeArmLength,
        double pullRodLength,
        double connectingRodLength,
        double smallArmLength,
        double smallArmBaseAngle) {

    public LinkLengths {
        requirePositive(baselineLength, "baselineLength");
        requirePositive(largeArmLength, "largeArmLength");
        requirePositive(pullRodLength, "pullRodLength");
        requirePositive(connectingRodLength, "connectingRodLength");
        requirePositive(smallArmLength, "smallArmLength");
        if (!Double.isFinite(smallArmBaseAngle) || smallArmBaseAngle <= 0.0 || smallArmBaseAngle >= Math.PI) {
            throw new IllegalArgumentException(
                    "smallArmBaseAngle must be finite and in (0, pi), got " + smallArmBaseAngle);
        }
    }

    private static void requirePositive(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException("invalid length " + name + ": must be finite and > 0, got " + value);
        }
    }
}
