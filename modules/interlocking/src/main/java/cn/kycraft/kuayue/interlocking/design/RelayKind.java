package cn.kycraft.kuayue.interlocking.design;

/**
 * Physical relay armature classification for rack allocation and fail-safe power loss behavior.
 *
 * <p>{@link #VIRTUAL} represents combinational/wire aliases that do not occupy physical relay sockets.
 * {@link #NEUTRAL_COIL} and {@link #DELAY_COIL} are gravity-drop relays that fall back to safe {@code OFF}
 * on coil power loss or upstream disconnect. Only {@link #LATCH_COIL} (2DQJ) retains magnetic polarity.
 */
public enum RelayKind {
    VIRTUAL,
    NEUTRAL_COIL,
    DELAY_COIL,
    LATCH_COIL;

    public boolean physical() {
        return this != VIRTUAL;
    }
}
