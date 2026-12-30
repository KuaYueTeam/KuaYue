package cn.kycraft.kuayue.driving;

import java.util.List;

/** Visible cells from the approved screenshots, driven only by existing host state. */
public final class LkjStatusIndicators {
    public enum Palette {
        DARK(0xff000000, 0xff202020),
        GREEN_BLUE(0xff57ff57, 0xff0000a8),
        RED_YELLOW(0xffff5757, 0xffffff57),
        YELLOW_BLUE(0xffffff57, 0xff0000a8);
        public final int background, text;

        Palette(int background, int text) {
            this.background = background;
            this.text = text;
        }
    }

    public record Cell(String text, Palette palette) {}

    private static final int[] ROWS_640 = {
        64, 87, 110, 133, 156, 179, 202, 225, 248, 271, 294, 317, 340, 377, 414, 437, 460
    };

    public static int referenceTop(int index) {
        return ROWS_640[index];
    }

    public static int top(int index) {
        return (int) Math.round(ROWS_640[index] * 1.25);
    }

    public static int height(int index) {
        return top(index + 1) - top(index);
    }

    private LkjStatusIndicators() {}

    public static List<Cell> cells(LkjRouteView route, LkjSettings settings) {
        return cells(route, settings, false);
    }

    public static List<Cell> cells(LkjRouteView route, LkjSettings settings, boolean card) {
        return cells(route, settings, card, false);
    }

    public static List<Cell> cells(
            LkjRouteView route, LkjSettings settings, boolean card, boolean unlocked) {
        return cells(route, settings, card, unlocked, false);
    }

    public static List<Cell> cells(
            LkjRouteView route, LkjSettings settings, boolean card, boolean unlocked,
            boolean departureReady) {
        var operating = route.operatingState();
        boolean bound = route.bound();
        var brakes = bound ? route.brakes() : LkjBrakeLights.OFF;
        boolean authorized = operating == LkjRouteView.OperatingState.AUTHORIZED;
        boolean configured = bound && settings.invalidField().isEmpty();
        String category =
                (settings.get(LkjSettings.Field.CATEGORY).equals("1") ? "货" : "客")
                        + (settings.get(LkjSettings.Field.DUTY).equals("1") ? "补" : "本");
        return List.of(
                cell("故障", !bound || route.status().equals(LkjMonitorHost.Status.FAULT.name())
                        || route.status().equals(LkjMonitorHost.Status.INPUT_UNAVAILABLE.name()), Palette.RED_YELLOW),
                cell("降级", operating == LkjRouteView.OperatingState.DEGRADED, Palette.YELLOW_BLUE),
                cell("紧急", brakes.emergency(), Palette.RED_YELLOW),
                cell("常用", brakes.service(), Palette.RED_YELLOW),
                cell("卸载", brakes.unload(), Palette.YELLOW_BLUE),
                cell("解锁", unlocked, Palette.GREEN_BLUE),
                cell("开车", bound && departureReady, Palette.GREEN_BLUE),
                cell("调车", operating == LkjRouteView.OperatingState.SHUNTING, Palette.GREEN_BLUE),
                cell(
                        authorized ? "有权" : "无权",
                        bound,
                        authorized ? Palette.GREEN_BLUE : Palette.RED_YELLOW),
                cell(configured ? category : "货本", configured, Palette.GREEN_BLUE),
                cell("IC卡", card, Palette.GREEN_BLUE),
                dark("A机"), // No redundant A/B-host switching; independent hosts are not A/B.
                // Manufacturer TYX-II V1.2 figures 2-7/2-9/2-11: input permission lights
                // the red/yellow cell; its retained effective number is a separate value.
                cell("支线\n" + String.format(java.util.Locale.ROOT, "%03d", route.branch()),
                        bound && route.positioned() && route.branchInputAllowed(), Palette.RED_YELLOW),
                cell("侧线\n" + String.format(java.util.Locale.ROOT, "%02d", route.siding()),
                        bound && route.positioned() && route.sidingInputAllowed(), Palette.RED_YELLOW),
                dark("出段"),
                dark("诊断"));
    }

    private static Cell dark(String label) {
        return new Cell(label, Palette.DARK);
    }

    private static Cell cell(String label, boolean active, Palette palette) {
        return new Cell(label, active ? palette : Palette.DARK);
    }
}
