package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

/**
 * State-change notification emitted by {@link PantographController} after a
 * tick. The server/sync layer can forward these events without diffing the
 * controller snapshot itself.
 *
 * @param type          kind of change
 * @param previousState mechanical state before the tick
 * @param newState      mechanical state after the tick
 * @param previousHeight bow-head height before the tick (block-local Y)
 * @param currentHeight  bow-head height after the tick (block-local Y)
 * @param inContact      mechanical contact flag after the tick
 * @param energized      electrical energized flag after the tick
 * @param contactHeight  known contact-wire height after the tick, or NaN
 * @param tick           monotonic tick counter of the controller
 */
public record PantographEvent(
        Type type,
        PantographMechanicalState previousState,
        PantographMechanicalState newState,
        double previousHeight,
        double currentHeight,
        boolean inContact,
        boolean energized,
        double contactHeight,
        long tick) {

    public enum Type {
        CONTACT_ESTABLISHED,
        CONTACT_LOST,
        STATE_CHANGED,
        ENERGY_CHANGED
    }
}
