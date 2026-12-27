package cn.kycraft.kuayue.interlocking.signal;

/** Display cadence in game ticks. A flashing command may use elapsed ticks for a lit first half. */
public final class SignalFlash {
    private static final int HALF_PERIOD_TICKS = 10;

    /** 黄闪黄 uses the first yellow circuit. The second yellow is steady. */
    public static boolean pulses(String aspect, String lens) {
        return "UUS".equals(aspect) && ("U1".equals(lens) || "U".equals(lens));
    }

    public static boolean lit(long gameTick) {
        return Math.floorMod(gameTick, 2 * HALF_PERIOD_TICKS) < HALF_PERIOD_TICKS;
    }

    private SignalFlash() {}
}
