package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.lattice.content.line.LineSamples;
import org.jetbrains.annotations.Nullable;

/** Reproducible location and appearance of an icicle along the installed contact wire. */
public record IceRoot(double distance, long seed) {
    /**
     * Returns the root within this sample, or null in a gap. Short chunk visits average
     * one icicle per block instead of concentrating sixteen at a corner.
     */
    public static @Nullable IceRoot at(LineSamples.Part part, int slot) {
        var random = part.random(slot);
        if (random.nextDouble() >= part.distance(slot, 1) - part.distance(slot, 0)) return null;
        return new IceRoot(part.distance(slot, random.nextDouble(.1, .9)), random.nextLong());
    }
}
