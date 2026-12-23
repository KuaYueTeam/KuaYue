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
    U2S(0xfffcfc00),
    LU(0xff00a800),
    UU(0xfffcfc00),
    UUS(0xfffcfc00),
    HU(0xfffcfc00),
    HB(0xfffcfc00),
    H(0xfffc0000),
    B(0xfffcfcfc);

    private static final java.util.Map<String, LkjCabSignal> CODES =
            java.util.Arrays.stream(values())
                    .collect(
                            java.util.stream.Collectors.toUnmodifiableMap(
                                    Enum::name, java.util.function.Function.identity()));

    public static LkjCabSignal decode(String code) {
        return code == null ? NONE : CODES.getOrDefault(code, NONE);
    }

    public boolean split() {
        return this == LU || this == UU || this == UUS || this == HU || this == HB;
    }

    public int lowerFace(long tick) {
        if (!lit(tick)) return NONE.color;
        return switch (this) {
            case LU -> U.color;
            case HU, HB -> H.color;
            default -> color;
        };
    }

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

    /** Schematic indication at the next signal, not an independent read of the outdoor head. */
    public int markerUpper(long tick) {
        return switch (this) {
            case LU -> L.color;
            case UU -> U.color;
            case UUS -> lit(tick) ? U.color : 0;
            case HB -> H.color;
            default -> 0;
        };
    }

    public int markerLower(long tick) {
        return switch (this) {
            case NONE, B -> 0;
            case H, HU -> H.color;
            case HB -> lit(tick) ? B.color : 0;
            case LU, UU, UUS -> U.color;
            case L, LS, U, US, U2, U2S -> lit(tick) ? color : 0;
        };
    }

    private boolean lit(long tick) {
        return this != NONE && (this != HB && !name().endsWith("S") || SignalFlash.lit(tick));
    }
}
