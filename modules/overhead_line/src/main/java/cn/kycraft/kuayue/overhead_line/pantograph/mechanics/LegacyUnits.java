package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

/**
 * Adapter for unit conversions used by the legacy NeoKuayue pantograph code.
 *
 * <p>The legacy implementation fed pixel lengths (one block = 16 pixels) into
 * its closed-chain solver, sampled pull-rod angles in degrees and converted
 * heights back to pixels in the movement behaviour. The modern contract uses
 * blocks and radians everywhere; these conversions exist only so that legacy
 * call sites or migration tests can adapt their inputs at the boundary. No
 * solver, codec or controller class calls them.</p>
 */
public final class LegacyUnits {
    public static final double PIXELS_PER_BLOCK = 16.0;

    private LegacyUnits() {
    }

    public static double pixelsToBlocks(double pixels) {
        return pixels / PIXELS_PER_BLOCK;
    }

    public static double blocksToPixels(double blocks) {
        return blocks * PIXELS_PER_BLOCK;
    }

    public static double degreesToRadians(double degrees) {
        return Math.toRadians(degrees);
    }

    public static double radiansToDegrees(double radians) {
        return Math.toDegrees(radians);
    }
}
