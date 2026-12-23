package cn.kycraft.kuayue.overhead_line.pantograph.block;

/**
 * Pure redstone edge detector for one pantograph: a rising edge (unpowered to powered) produces
 * exactly one toggle request. A sustained high signal never repeats, and losing the signal does
 * not touch the current raise command.
 */
public final class RedstoneEdgeDetector {
    private boolean powered;

    public RedstoneEdgeDetector() {
        this(false);
    }

    public RedstoneEdgeDetector(boolean powered) {
        this.powered = powered;
    }

    /**
     * Feeds one neighbour-power observation.
     *
     * @return {@code true} only when the signal changed from low to high
     */
    public boolean observe(boolean nowPowered) {
        boolean rising = nowPowered && !powered;
        powered = nowPowered;
        return rising;
    }

    public boolean isPowered() {
        return powered;
    }

    public void setPowered(boolean powered) {
        this.powered = powered;
    }
}
