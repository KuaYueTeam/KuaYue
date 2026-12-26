package cn.kycraft.kuayue.overhead_line.pantograph.mechanics;

/**
 * Mechanical state of the pantograph controller. The raise/lower command,
 * mechanical contact and electrical energization are tracked independently of
 * this state; the state only describes the dominant mechanical phase.
 */
public enum PantographMechanicalState {
    /** Lowered command, at the mechanical minimum height. */
    LOWERED,
    /** Raised command, no mechanical contact yet, actively rising. */
    RAISING,
    /** Mechanically in contact with the contact wire. */
    CONTACT,
    /** Raised command, no contact: free climb, at the top stop, or chasing a lost wire. */
    FREE,
    /** Lowered command, descending towards the mechanical minimum. */
    LOWERING
}
