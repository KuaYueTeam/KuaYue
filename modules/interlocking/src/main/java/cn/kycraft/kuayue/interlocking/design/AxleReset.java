package cn.kycraft.kuayue.interlocking.design;

/** Volatile relay timing for a single pair of counters. Never part of a saved baseline. */
final class AxleReset {
    static final int LEFT = 1, RIGHT = 2;
    private int held, pending;
    private long started, previous = Long.MIN_VALUE;
    private long inA, outA, inB, outB;

    void interrupt() {
        previous = Long.MIN_VALUE;
        pending = 0;
    }

    /** Both ends are sampled in a stable order, even when the plants change tick order. */
    boolean sample(long now, boolean dual, int buttons, boolean eligible,
                   long aIn, long aOut, long bIn, long bOut) {
        boolean continuous = previous == now - 1 && inA == aIn && outA == aOut
                && inB == bIn && outB == bOut;
        previous = now;
        inA = aIn;
        outA = aOut;
        inB = bIn;
        outB = bOut;
        int pressed = buttons & ~held;
        held = buttons;
        if (!continuous || !eligible) {
            pending = 0;
            return false;
        }
        if (!dual) return pressed != 0;
        if (now - started >= StandardPorts.AXLE_RESET_WINDOW_TICKS) pending = 0;
        if (pressed == 0) return false;
        if (pending == 0) started = now;
        pending |= pressed;
        if (pending != (LEFT | RIGHT)) return false;
        pending = 0;
        return true;
    }
}
