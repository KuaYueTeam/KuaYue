package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Short-lived event met while sweeping the bow head from its previous position to its current
 * one. Transient events never change the current {@link ContactQueryResult.Kind}; they only add
 * detail about wires or gaps that were passed between the two ticks.
 *
 * @param kind     event kind
 * @param wireRef  reference of the wire or its insulating runner, {@code null} for a gap
 * @param position world-space bow-head position at which the event was observed
 */
public record TransientEvent(Kind kind, @Nullable String wireRef, Vec3 position) {
    public TransientEvent {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(position, "position");
    }

    public enum Kind {
        /**
         * The bow swept past a valid contact wire that is neither the wire at the start of the
         * sweep nor the wire at the current position (for example a short span crossed at speed).
         */
        WIRE_PASSED,
        /**
         * The bow crossed a stretch with no usable contact wire while there was a wire before and
         * after it (for example a broken span or a gap between two spans).
         */
        GAP_CROSSED,
        /** The sliding plate crossed an insulating runner between ticks. */
        INSULATOR_PASSED
    }
}
