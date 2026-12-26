package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

/**
 * Immutable, persistable mechanical state of a {@link PantographController}.
 *
 * <p>The snapshot contains every mutable field that influences later ticks, so
 * a controller restored from it continues exactly like the original. Listeners
 * are intentionally not part of the snapshot: they belong to the live runtime,
 * not to the mechanical state saved in NBT.</p>
 *
 * <p>A snapshot may be constructed from untrusted or legacy data. Out-of-range
 * finite bow-head heights ({@code previousHeight}, {@code currentHeight},
 * {@code targetHeight}) and velocities are clamped by
 * {@link PantographController#restore}; non-finite state values and a
 * {@code null} mechanical state are rejected by falling back to a fresh
 * {@link PantographMechanicalState#LOWERED} controller. The known wire height
 * in {@code contactHeight} is preserved rather than clamped, because a wire
 * may legitimately lie outside the mechanical travel range. {@code contactHeight}
 * uses {@code NaN} as the normal "no known wire" marker; an infinite value is
 * invalid.</p>
 *
 * @param previousHeight     bow-head height before the previous tick
 * @param currentHeight      current bow-head height
 * @param targetHeight       height the current motion is aiming for
 * @param verticalVelocity   bow-head vertical velocity, blocks/tick
 * @param contactHeight      known contact-wire height, or NaN when unknown
 * @param raisedCommand      last raise/lower command
 * @param mechanicalState    dominant mechanical phase
 * @param inContact          mechanical contact flag
 * @param energized          electrical energization flag
 * @param unavailableTicks   consecutive unavailable-query ticks while raised
 * @param offlineChasing     whether a lost wire is currently being chased
 * @param tickCounter        monotonic controller tick counter
 */
public record PantographControllerSnapshot(
        double previousHeight,
        double currentHeight,
        double targetHeight,
        double verticalVelocity,
        double contactHeight,
        boolean raisedCommand,
        PantographMechanicalState mechanicalState,
        boolean inContact,
        boolean energized,
        int unavailableTicks,
        boolean offlineChasing,
        long tickCounter) {
    /** A wire belongs to a world location, never to the saved mechanical assembly. */
    public PantographControllerSnapshot detached() {
        var phase = mechanicalState == PantographMechanicalState.CONTACT
                ? (raisedCommand ? PantographMechanicalState.RAISING : PantographMechanicalState.LOWERING)
                : mechanicalState;
        return new PantographControllerSnapshot(previousHeight, currentHeight, targetHeight, verticalVelocity,
                Double.NaN, raisedCommand, phase, false, false, 0, false, tickCounter);
    }
}
