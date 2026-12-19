package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.interlocking.signal.SignalFlash;

/** A cab indication is independent of the lens numbers on a ground installation. */
public enum LkjCabSignal {
    NONE(0xff202020),
    L(0xff00a800),
    LS(0xff00a800),
    U(0xfffcfc00),
    US(0xfffcfc00),
    U2(0xfffcfc00),
    U2S(0xfffcfc00);

    private final int color;

    LkjCabSignal(int color) {
        this.color = color;
    }

    public int face(long tick) {
        return lit(tick) ? color : NONE.color;
    }

    public boolean hasTwo() {
        return this == U2 || this == U2S;
    }

    public int digit(long tick) {
        return hasTwo() && lit(tick) ? 0xff0000fc : 0xff000000;
    }

    private boolean lit(long tick) {
        return this != NONE && (!name().endsWith("S") || SignalFlash.lit(tick));
    }
}
