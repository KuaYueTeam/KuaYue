package cn.kycraft.kuayue.overhead_line.pantograph.contact;

/**
 * Electrical state of one contact wire as reported by a {@link ContactWireSource} or an
 * {@link EnergizedStateSource}.
 *
 * <p>The overhead-line module has no runtime electrification data today: the
 * {@code power_network} package is an unused skeleton and stored connections contain no live
 * state. {@link #UNAVAILABLE} therefore means "electrical data is unavailable", not
 * "de-energized". Mechanical contact is always independent of this value.</p>
 */
public enum ElectricalState {
    /** A live source reports that the wire is energized. */
    ENERGIZED,
    /** A live source reports that the wire is de-energized. */
    DEENERGIZED,
    /** No electrification data is available for the wire. */
    UNAVAILABLE;

    public boolean isAvailable() {
        return this != UNAVAILABLE;
    }

    public boolean isEnergized() {
        return this == ENERGIZED;
    }
}
