package cn.kycraft.kuayue.interlocking.signal;

/** Viewed by the driver. The direction number and the number of white lenses differ. */
public final class RouteIndicator {
    private static final int LEFT = 1,
            CENTRE = 2,
            RIGHT = 4,
            LOWER_LEFT = 8,
            LOWER_CENTRE = 16,
            LOWER_RIGHT = 32;
    private static final int[][] PATTERNS = {
        {},
        {CENTRE},
        {LEFT, RIGHT},
        {LEFT, CENTRE, RIGHT},
        {LEFT | CENTRE, LEFT | LOWER_CENTRE, RIGHT | LOWER_CENTRE, RIGHT | CENTRE},
        {
            LEFT | CENTRE,
            LEFT | LOWER_CENTRE,
            CENTRE | LOWER_CENTRE,
            RIGHT | LOWER_CENTRE,
            RIGHT | CENTRE
        },
        {
            LEFT | LOWER_LEFT,
            LEFT | CENTRE,
            LEFT | LOWER_CENTRE,
            RIGHT | LOWER_CENTRE,
            RIGHT | CENTRE,
            RIGHT | LOWER_RIGHT
        },
        {
            LEFT | LOWER_LEFT,
            LEFT | CENTRE,
            LEFT | LOWER_CENTRE,
            CENTRE | LOWER_CENTRE,
            RIGHT | LOWER_CENTRE,
            RIGHT | CENTRE,
            RIGHT | LOWER_RIGHT
        }
    };

    public static final int MAX_DIRECTIONS = PATTERNS.length - 1;
    public static final int LENSES = 6;
    private static final String[] IDS = {"@IL", "@IC", "@IR", "@IDL", "@IDC", "@IDR"};

    private static final String[] NAMES = {"左", "中", "右", "左下", "中下", "右下"};
    private static final String PREFIX = "进路表示·";

    public static String name(int i) {
        return NAMES[i];
    }

    public static String feedback(int i) {
        return PREFIX + name(i);
    }

    public static int directions(int configured, int automatic) {
        return configured == SignalConfiguration.AUTO ? automatic : Math.max(0, configured);
    }

    public static int feedbackIndex(String port) {
        if (port.startsWith(PREFIX))
            for (int i = 0; i < LENSES; i++) if (feedback(i).equals(port)) return i;
        return -1;
    }

    private RouteIndicator() {}

    public static int fitted(java.util.Map<String, Integer> levels) {
        int fitted = 0;
        for (int i = 0; i < LENSES; i++) if (levels.containsKey(lens(i))) fitted |= 1 << i;
        return fitted;
    }

    public static String lens(int i) {
        return IDS[i];
    }

    /**
     * One bit per selected outlet. Two simultaneous selections must never synthesize a third
     * aspect.
     */
    public static int lit(int directions, int selected) {
        if (directions < 1 || directions > MAX_DIRECTIONS || Integer.bitCount(selected) != 1)
            return 0;
        int index = Integer.numberOfTrailingZeros(selected);
        return index < directions ? PATTERNS[directions][index] : 0;
    }

    public static int mounted(int directions) {
        // Malformed drafts can still be opened and corrected before compilation.
        if (directions < 1 || directions > MAX_DIRECTIONS) return 0;
        int result = 0;
        for (int aspect : PATTERNS[directions]) result |= aspect;
        return result;
    }
}
