package cn.kycraft.kuayue.driving;

/** Screen-only thresholds. The warning and magnifier never issue control commands. */
public record LkjWarning(int color, boolean magnify, int margin, int warningRange) {
    static final int GRAY = 0xff484848, YELLOW = 0xff707030;
    static final LkjWarning NONE = new LkjWarning(0, false, 0, 0);

    public static LkjWarning at(LkjRouteView route, LkjCurve.Point head, int actual,
            boolean special, long tick) {
        if (!route.bound() || !route.positioned() || route.shunting() || actual < 0 || head == null
                || (route.operatingState() != LkjRouteView.OperatingState.AUTHORIZED
                        && route.operatingState() != LkjRouteView.OperatingState.UNAUTHORIZED))
            return NONE;
        double red = head.allowedSpeedKph();
        int range = special ? 3 : 5;
        if (!LkjSpeedRestriction.platform(head) || actual < red - range)
            return new LkjWarning(GRAY, false, 0, 0);
        boolean blink = actual >= red - 2;
        return new LkjWarning(blink && Math.floorMod(tick, 20) >= 10 ? 0 : YELLOW,
                true, (int) Math.floor(red) - actual, range);
    }
}
