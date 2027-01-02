package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Result of one {@link ContactQuery}, distinguishing three states strictly:
 *
 * <ul>
 *   <li>{@link Kind#FOUND}: at least one valid contact wire crosses the bow head at its lateral
 *       extent. {@code targetHeight} is the wire's height in the installation frame (the
 *       block-local absolute Y of the contract), {@code contactPoint} is the world-space point on
 *       the wire, {@code wireRef} identifies the chosen (lowest) wire and {@code currentCollecting}
 *       tells whether the bow is mechanically in contact <em>and</em> the contact lies inside the
 *       effective sliding-plate zone.</li>
 *   <li>{@link Kind#ABSENT}: the query was answered and no valid contact wire crosses the bow
 *       head.</li>
 *   <li>{@link Kind#UNAVAILABLE}: the query could not be trusted ({@code unavailableReason} says
 *       why); the caller must not interpret this as "no wire".</li>
 * </ul>
 *
 * <p>Mechanical contact and {@code currentCollecting} are independent of the electrical state.
 * {@code electricalState} is {@link ElectricalState#UNAVAILABLE} when no electrification data
 * exists; it never turns a mechanical {@code FOUND} into {@code ABSENT}.</p>
 */
public record ContactQueryResult(
        Kind kind,
        double targetHeight,
        @Nullable String wireRef,
        @Nullable Vec3 contactPoint,
        boolean currentCollecting,
        ElectricalState electricalState,
        @Nullable UnavailableReason unavailableReason,
        List<TransientEvent> transientEvents) {

    /** Value of {@link #targetHeight} when the result is not {@link Kind#FOUND}. */
    public static final double NO_TARGET_HEIGHT = Double.NaN;

    public ContactQueryResult {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(electricalState, "electricalState");
        transientEvents = List.copyOf(Objects.requireNonNull(transientEvents, "transientEvents"));
        switch (kind) {
            case FOUND -> {
                if (!Double.isFinite(targetHeight)) {
                    throw new IllegalArgumentException("FOUND requires a finite target height");
                }
                if (wireRef == null || contactPoint == null) {
                    throw new IllegalArgumentException("FOUND requires wireRef and contactPoint");
                }
                if (unavailableReason != null) {
                    throw new IllegalArgumentException("FOUND must not carry an unavailable reason");
                }
            }
            case ABSENT -> {
                if (unavailableReason != null) {
                    throw new IllegalArgumentException("ABSENT must not carry an unavailable reason");
                }
                if (!Double.isNaN(targetHeight)) {
                    throw new IllegalArgumentException("ABSENT has no target height");
                }
                if (wireRef != null || contactPoint != null || currentCollecting) {
                    throw new IllegalArgumentException("ABSENT has no wire, contact point or contact");
                }
                if (electricalState != ElectricalState.UNAVAILABLE) {
                    throw new IllegalArgumentException("ABSENT has no electrical state");
                }
            }
            case UNAVAILABLE -> {
                if (unavailableReason == null) {
                    throw new IllegalArgumentException("UNAVAILABLE requires a reason");
                }
                if (!Double.isNaN(targetHeight) || wireRef != null || contactPoint != null || currentCollecting) {
                    throw new IllegalArgumentException("UNAVAILABLE must not report a wire, height or contact");
                }
                if (electricalState != ElectricalState.UNAVAILABLE) {
                    throw new IllegalArgumentException("UNAVAILABLE has no electrical state");
                }
            }
        }
    }

    public static ContactQueryResult found(double targetHeight, String wireRef, Vec3 contactPoint,
                                           boolean currentCollecting, ElectricalState electricalState,
                                           List<TransientEvent> transientEvents) {
        return new ContactQueryResult(Kind.FOUND, targetHeight, wireRef, contactPoint, currentCollecting,
                electricalState, null, transientEvents);
    }

    public static ContactQueryResult absent(List<TransientEvent> transientEvents) {
        return new ContactQueryResult(Kind.ABSENT, NO_TARGET_HEIGHT, null, null, false,
                ElectricalState.UNAVAILABLE, null, transientEvents);
    }

    public static ContactQueryResult unavailable(UnavailableReason reason, List<TransientEvent> transientEvents) {
        Objects.requireNonNull(reason, "reason");
        return new ContactQueryResult(Kind.UNAVAILABLE, NO_TARGET_HEIGHT, null, null, false,
                ElectricalState.UNAVAILABLE, reason, transientEvents);
    }

    public boolean isFound() {
        return kind == Kind.FOUND;
    }

    public boolean isAbsent() {
        return kind == Kind.ABSENT;
    }

    public boolean isUnavailable() {
        return kind == Kind.UNAVAILABLE;
    }

    /** {@code true} only when the wire is reported as energized; never inferred from contact. */
    public boolean isEnergized() {
        return electricalState == ElectricalState.ENERGIZED;
    }

    public enum Kind {
        FOUND, ABSENT, UNAVAILABLE
    }
}
