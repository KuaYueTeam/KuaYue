package cn.kycraft.kuayue.overhead_line.pantograph.power;

import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import org.jetbrains.annotations.Nullable;

/**
 * Read-only view of an external electrical supply (the overhead-line grid). The pantograph never
 * invents a capacity: when no source is connected, or the source returns {@code null} for this
 * pantograph, the power state is unavailable and every electrical value is zero.
 *
 * <p>In this version no grid integration exists, so the only production source is {@link #NONE}.</p>
 */
public interface PowerSource {
    /** A source that is not connected at all. */
    PowerSource NONE = new PowerSource() {
        @Override
        public @Nullable PowerCapacity capacityFor(PantographIdentity identity) {
            return null;
        }

        @Override
        public boolean isConnected() {
            return false;
        }
    };

    /**
     * Capacity available to one pantograph.
     *
     * @return the capacity, or {@code null} when this pantograph has no supply
     */
    @Nullable
    PowerCapacity capacityFor(PantographIdentity identity);

    /** Whether the source itself is connected. */
    default boolean isConnected() {
        return true;
    }
}
