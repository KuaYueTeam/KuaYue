package cn.kycraft.kuayue.overhead_line.pantograph.power;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import org.jetbrains.annotations.Nullable;

/**
 * Extension point for how a pantograph obtains its supply capacity from a {@link PowerSource}.
 *
 * <p>{@link #SINGLE_CAR} is the default: each pantograph asks the source for its own capacity
 * (single-car supply). A cross-car supply model can install another resolver that returns a
 * pooled or grouped capacity for an identity; nothing else in the pantograph changes. Multi-gauges
 * and multiple pantographs sharing one car are handled by {@link PowerSharing}.</p>
 */
@FunctionalInterface
public interface PowerSupplyResolver {
    /** Default single-car supply: one identity, one capacity lookup on the source. */
    PowerSupplyResolver SINGLE_CAR = (identity, source) -> {
        if (source == null || !source.isConnected()) {
            return null;
        }
        return source.capacityFor(identity);
    };

    /**
     * Resolves the capacity for one pantograph.
     *
     * @param identity pantograph identity
     * @param source   supply source, may be {@code null} or {@link PowerSource#NONE}
     * @return the capacity, or {@code null} when unavailable
     */
    @Nullable
    PowerCapacity resolve(PantographIdentity identity, @Nullable PowerSource source);
}
