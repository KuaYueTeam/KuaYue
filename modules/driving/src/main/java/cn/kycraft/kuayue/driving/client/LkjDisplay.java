package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.*;

import net.minecraft.client.gui.GuiGraphics;

import java.util.function.BiConsumer;

/** Uses 800×600 game drawing coordinates; approved reference figures are 640×480. */
public final class LkjDisplay {
    public static final float SCALE = 256f / 800;
    public static final int HEIGHT = 192;
    private static final int[] COL = {86, 272, 516},
            INPUT_X = {166, 353, 596},
            INPUT_W = {92, 157, 82};
    private static final String[] ACTION = {
        "4主速度", "3系  统", "2时  间", "1检  修", "0取  消", "确  定", "5双针表切换"
    };

    public record Box(int x, int y, int w, int h) {
        public boolean hit(float px, float py) {
            return inside(px, py, x, y, w, h);
        }
    }

    public static Box field(int i) {
        if (i == LkjSettings.Field.DIRECTION.ordinal() || i == LkjSession.DIRECTION_FOCUS)
            return new Box(INPUT_X[1], 294, INPUT_W[1], 26);
        int col = i < 8 ? 0 : i < 12 ? 1 : 2, row = i - (col == 0 ? 0 : col == 1 ? 8 : 12);
        return new Box(INPUT_X[col], 174 + row * 30, INPUT_W[col], 26);
    }

    public static Box settingButton(int i) {
        return i == 6
                ? new Box(100, 469, 143, 27)
                : new Box(new int[] {100, 191, 282, 373, 465, 556}[i], 434, 81, 27);
    }

    private static Box menuButton(boolean query, int i) {
        return query
                ? new Box(274 + i % 2 * 131, 263 + i / 2 * 34, 113, 27)
                : new Box(215 + i % 2 * 230, 267 + i / 2 * 34, 220, 27);
    }

    public static void draw(GuiGraphics g, LkjDisplayData.View v, LkjCurve.View curve) {
        draw(g,v,curve,false);
    }

    static void draw(GuiGraphics g, LkjDisplayData.View v, LkjCurve.View curve, boolean card) {
        g.pose().pushPose();
        g.pose().scale(SCALE, SCALE, 1);
        drawNative(g, v, curve, LkjCabSignal.NONE, card);
        g.pose().popPose();
    }

    public static void drawNative(GuiGraphics g, LkjDisplayData.View v, LkjCurve.View curve) {
        drawNative(g, v, curve, LkjCabSignal.NONE);
    }

    static void drawNative(
            GuiGraphics g, LkjDisplayData.View v, LkjCurve.View curve, LkjCabSignal signal) {
        drawNative(g,v,curve,signal,false);
    }

    private static void drawNative(GuiGraphics g, LkjDisplayData.View v, LkjCurve.View curve, LkjCabSignal signal, boolean card) {
        if (v.maintenance().active()) {
            LkjMaintenanceLayout.draw(g, v.maintenance());
            deviceFault(g, v);
            return;
        }
        main(g, v, curve, signal, card);
        g.pose().pushPose();
        g.pose().translate(0, 0, 10);
        if (v.panels().page() == LkjPanels.Page.NONE) {
            if (v.page() == LkjSession.Page.SETTINGS
                    && v.panels().notices().mode() != LkjNoticePanel.Mode.SENDING)
                settings(g, v, true);
            else if (v.page() == LkjSession.Page.QUERY || v.page() == LkjSession.Page.SPECIAL) {
                boolean query = v.page() == LkjSession.Page.QUERY;
                window(
                        g,
                        query ? "查询选择" : "非正常行车确认",
                        query ? 250 : 200,
                        225,
                        query ? 300 : 480,
                        query ? 225 : 160);
                var list = query ? LkjSession.QUERY : LkjSession.SPECIAL;
                for (int i = 0; i < list.length; i++) {
                    var b = menuButton(query, i);
                    button(g, list[i], b.x, b.y, b.w, b.h, v.focus() == i);
                }
            }
        } else if (v.panels().page() == LkjPanels.Page.SETTINGS_QUERY) settings(g, v, false);
        LkjPanelLayout.drawNative(g, v);
        deviceFault(g, v);
        g.pose().popPose();
    }

    private static void deviceFault(GuiGraphics g, LkjDisplayData.View v) {
        if (v.route().inputError().isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 20);
        fill(g, 288, 253, 188, 35, 0xffa80000);
        border(g, 288, 253, 188, 35, 0xffc8c8c8);
        centered(g, v.route().inputError(), 293, 260, 178, 20, 0xffffff57);
        g.pose().popPose();
    }

    private static void main(
            GuiGraphics g, LkjDisplayData.View v, LkjCurve.View curve, LkjCabSignal signal, boolean card) {
        fill(g, 0, 0, 800, 600, 0xff808080);
        border(g, 1, 1, 798, 598, WHITE);
        border(g, 2, 2, 796, 596, SHADOW);
        frame(g, 4, 4, 96, 65);
        fill(g, 70, 7, 28, 59, 0xff808080);
        for (int i = 0; i < 4; i++) {
            border(g, 70, 7 + i * 15, 29, 16, 0xffc8c8c8);
            text(g, new String[] {"LC", "SD3", "SD2", "SD1"}[i], 75, 9 + i * 15, 10, WHITE);
        }
        var level = net.minecraft.client.Minecraft.getInstance().level;
        long tick = level == null ? 0 : level.getGameTime();
        circle(g, 38, 39, 26, signal.face(tick));
        if (signal.hasTwo()) centered(g, "2", 12, 25, 52, 36, signal.digit(tick));
        frame(g, 122, 4, 96, 66);
        vertical(g, "速度", 102, 10, BLUE);
        readout(
                g,
                v.connected() && v.speed() >= 0 ? "" + v.speed() : "--",
                124,
                9,
                90,
                55,
                0xff00a800);
        frame(g, 243, 4, 96, 66);
        vertical(g, "限速", 220, 10, BLUE);
        var current = curve.points().isEmpty() ? null : curve.points().getFirst();
        readout(
                g,
                current == null ? "--" : "" + (int) Math.floor(current.allowedSpeedKph()),
                245,
                9,
                90,
                55,
                0xfffc0000);
        frame(g, 363, 4, 159, 66);
        vertical(g, "距离", 342, 10, BLUE);
        readout(
                g,
                !Double.isFinite(v.route().signalDistance())
                        ? "--"
                        : "" + (long) Math.floor(v.route().signalDistance()),
                365,
                9,
                152,
                55,
                0xfffcfc54);
        frame(g, 560, 4, 128, 27);
        frame(g, 560, 31, 128, 39);
        text(g, "信号", 524, 9, 20, BLUE);
        text(g, "里程", 524, 40, 20, BLUE);
        if (v.route().correction() != 0)
            fill(g, 562, 6, 124, 23, v.route().correction() > 0 ? 0xff008000 : 0xffa80000);
        fit(
                g,
                v.route().signalType() + " " + v.route().signalNumber(),
                563,
                8,
                122,
                20,
                0xffc8c8c8);
        fit(
                g,
                Double.isFinite(v.route().kilometre())
                        ? String.format(java.util.Locale.ROOT, "%.3f", v.route().kilometre())
                        : "--",
                563,
                38,
                120,
                28,
                0xfffcfc54);
        frame(g, 688, 4, 108, 66);
        var seconds = v.panels().notices().seconds();
        var clock = java.time.Instant.ofEpochSecond(seconds).atZone(LkjNotices.ZONE);
        fit(
                g,
                seconds == 0 ? "---- -- --" : clock.toLocalDate().toString(),
                692,
                10,
                100,
                18,
                0xffc8c8c8);
        fit(
                g,
                seconds == 0
                        ? "--:--:--"
                        : clock.toLocalTime()
                                .format(java.time.format.DateTimeFormatter.ISO_LOCAL_TIME),
                694,
                37,
                100,
                25,
                WHITE);
        frame(g, 43, 76, 707, 491);
        double plotMax = 100;
        for (var point : curve.points()) plotMax = Math.max(plotMax, point.allowedSpeedKph());
        plotMax = Math.ceil(plotMax / 100) * 100;
        for (int i = 0; i < 5; i++) {
            int y = 445 - (int) Math.round((4 - i) * 362d / 5);
            fit(g, "" + (int) (plotMax * (4 - i) / 5), 2, y - 13, 32, 20, BLACK);
            fill(g, 36, y, 7, 1, BLACK);
            fill(g, 45, y, 702, 1, 0xff202020);
        }
        for (int y = 120; y < 446; y += 37) fill(g, 38, y, 5, 1, BLACK);
        if (v.route().inputError().isEmpty()) curve(g, curve, plotMax);
        routeRows(g);
        LkjRouteLayers.draw(g, v.route());
        LkjTrainPosition.draw(g, v.route());
        var settings = v.parameters(false);
        var panels = v.panels();
        if (panels.confirmation().visible()) LkjParameterWindow.draw(g, settings, panels);
        if (v.page() == LkjSession.Page.MAIN && panels.page() == LkjPanels.Page.NONE)
            LkjNoticeLayout.tips(g, panels.notices(), settings);
        LkjStatusBadges.draw(
                g,
                LkjStatusIndicators.cells(
                        v.route(), settings, card, panels.notices().unlocked(),
                        panels.confirmation().visible()));
    }

    private static void curve(GuiGraphics g, LkjCurve.View curve, double maximumSpeedKph) {
        if (curve.status() != LkjCurve.Status.READY) {
            String status =
                    switch (curve.status()) {
                        case DISCONNECTED -> "未连接列车";
                        case VEHICLE_UNCONFIGURED -> "车型制动数据未配置";
                        case ROUTE_UNAVAILABLE -> "径路数据未接入";
                        case DATA_UNSUPPORTED -> "车型曲线参数不支持";
                        case CALCULATOR_UNAVAILABLE -> "曲线计算器不可用";
                        case CONFIGURATION_UNAVAILABLE -> "曲线配置未同步";
                        case GRADE_UNAVAILABLE -> "编制坡段数据缺失";
                        case GRADE_UNSUPPORTED -> "当前动力模式不支持坡道曲线";
                        default -> "";
                    };
            text(g, status, 202, 92, 18, WHITE);
            return;
        }
        int previousX = 0, previousY = 0;
        for (var point : curve.points()) {
            int x = LkjPlotAxis.x(point.distanceAheadMeters());
            int y = 445 - (int) Math.round(point.allowedSpeedKph() / maximumSpeedKph * 362);
            if (point.distanceAheadMeters() > 0) line(g, previousX, previousY, x, y, 0xfffc0000);
            previousX = x;
            previousY = y;
        }
    }

    private static void routeRows(GuiGraphics g) {
        // Original 640×480 band edges mapped once to this 800×600 display.
        fill(g, 45, 448, 702, 1, WHITE);
        fill(g, 45, 449, 702, 3, 0xff575757);
        fill(g, 45, 485, 702, 3, LkjEngineeringPlot.SEPARATOR);
        fill(g, 45, 531, 702, 3, LkjEngineeringPlot.SEPARATOR);
        fill(g, 45, 568, 702, 1, WHITE);
        String[] labels = {"纵断面", "曲线", "道桥隧"};
        int[] tops = {452, 488, 534}, bottoms = {485, 531, 568};
        // Keep one MC font size and a shared right edge inside the 43-pixel axis gutter.
        float size = Math.min(16, 39 / textWidth(labels[0], 1));
        for (int i = 0; i < labels.length; i++)
            text(
                    g,
                    labels[i],
                    41 - textWidth(labels[i], size),
                    (tops[i] + bottoms[i] - size) / 2,
                    size,
                    BLACK);
    }

    private static void frame(GuiGraphics g, int x, int y, int w, int h) {
        fill(g, x, y, w, h, BLACK);
        bevel(g, x, y, w, h, true);
    }

    private static void vertical(GuiGraphics g, String s, int x, int y, int color) {
        for (int i = 0; i < s.length(); i++) text(g, "" + s.charAt(i), x, y + i * 25, 20, color);
    }

    private static void readout(GuiGraphics g, String s, int x, int y, int w, int h, int color) {
        float size = h * Math.min(1, w / Math.max(1, textWidth(s, h)));
        text(g, s, x + w - textWidth(s, size), y, size, color);
    }

    static void circle(GuiGraphics g, int cx, int cy, int radius, int color) {
        for (int y = -radius; y <= radius; y++) {
            int dx = (int) Math.sqrt(radius * radius - y * y);
            fill(g, cx - dx, cy + y, dx * 2 + 1, 1, color);
        }
    }

    private static void settings(GuiGraphics g, LkjDisplayData.View v, boolean edit) {
        group(g, edit ? "参数设定" : "设定参数查询", 75, 112, 650, 402);
        var params = v.parameters(edit);
        for (var f : LkjSettings.Field.values()) {
            int i = f == LkjSettings.Field.DIRECTION ? LkjSession.DIRECTION_FOCUS : f.ordinal(),
                    col = i < 8 ? 0 : i < 12 || i == LkjSession.DIRECTION_FOCUS ? 1 : 2;
            var b = field(i);
            String name =
                    switch (f) {
                        case WEIGHT -> "总  重";
                        case CARS -> "辆  数";
                        case LENGTH -> "计  长";
                        case TRAIN_NUMBER -> "车次编号";
                        default -> f.label;
                    };
            fit(g, name, COL[col], b.y + 2, INPUT_X[col] - COL[col] - 2, 20, BLACK);
            String value =
                    edit && v.focus() == i && f == LkjSettings.Field.LENGTH
                            ? params.get(f)
                            : choiceLabel(f, params.display(f));
            int width = b.w - (f.choices.isEmpty() ? 0 : 21);
            input(g, value, b.x, b.y, width, b.h, edit && v.focus() == i && f.choices.isEmpty());
            if (edit && v.focus() == i && !f.choices.isEmpty()) {
                fill(g, b.x + 2, b.y + 2, width - 4, b.h - 4, BLUE);
                fit(g, value, b.x + 3, b.y + 3, width - 6, 20, WHITE);
            }
            if (!f.choices.isEmpty()) arrow(g, b.x + b.w - 21, b.y, 21, b.h);
        }
        for (int i = 0; i < ACTION.length; i++) {
            var b = settingButton(i);
            if (edit) button(g, ACTION[i], b.x, b.y, b.w, b.h, v.focus() == 19 + i);
        }
        if (!edit) {
            var b = settingButton(5);
            button(g, "0 返回", b.x, b.y, b.w, b.h, true);
        }
        if (edit && v.invalid()) text(g, "参数输入有误", 275, 474, 20, SELECT);
        if (edit && v.selecting() && LkjSession.fieldIndex(v.focus()) >= 0) {
            var f = LkjSettings.Field.values()[LkjSession.fieldIndex(v.focus())];
            var choices = params.choices(f);
            var b = field(v.focus());
            int selected = Integer.parseInt(params.get(f)), top = 0;
            g.pose().pushPose();
            g.pose().translate(0, 0, 5);
            fill(g, b.x, b.y + b.h, b.w, choices.size() * 24, INPUT);
            border(g, b.x, b.y + b.h, b.w, choices.size() * 24, BLACK);
            for (int i = top; i < choices.size(); i++) {
                int y = b.y + b.h + (i - top) * 24;
                if (i == selected) fill(g, b.x + 1, y, b.w - 2, 24, BLUE);
                fit(
                        g,
                        choiceLabel(f, choices.get(i)),
                        b.x + 3,
                        y + 2,
                        b.w - 6,
                        20,
                        i == selected ? WHITE : BLACK);
            }
            g.pose().popPose();
        }
    }

    static String choiceLabel(LkjSettings.Field field, String value) {
        if (field != LkjSettings.Field.SPEED_CLASS) return value;
        return value.startsWith("货车")
                ? "货车(" + value.substring(2) + "km/h)"
                : value.replace(":", "(") + "km/h)";
    }

    static void arrow(GuiGraphics g, int x, int y, int w, int h) {
        fill(g, x, y, w, h, GRAY);
        bevel(g, x, y, w, h, false);
        for (int row = 0; row < 8; row++)
            fill(g, x + 3 + row, y + 6 + row, Math.max(1, w - 6 - row * 2), 1, BLUE);
    }

    public static void click(
            float x, float y, LkjDisplayData.View v, BiConsumer<String, Integer> send) {
        x /= SCALE;
        y /= SCALE;
        if (v.maintenance().active()) {
            LkjMaintenanceLayout.click(x, y, v.maintenance(), send);
            return;
        }
        if (v.panels().page() != LkjPanels.Page.NONE
                || v.panels().notices().mode() != LkjNoticePanel.Mode.NONE) {
            LkjPanelLayout.clickNative(x, y, v, send);
            return;
        }
        if (v.page() == LkjSession.Page.SETTINGS) {
            if (v.selecting() && LkjSession.fieldIndex(v.focus()) >= 0) {
                var f = LkjSettings.Field.values()[LkjSession.fieldIndex(v.focus())];
                var choices = v.parameters(true).choices(f);
                var b = field(v.focus());
                int top = 0;
                for (int i = top; i < choices.size(); i++)
                    if (inside(x, y, b.x, b.y + b.h + (i - top) * 24, b.w, 24)) {
                        send.accept("choice", i);
                        return;
                    }
            }
            if (field(LkjSession.DIRECTION_FOCUS).hit(x, y)) {
                send.accept("activate", LkjSession.DIRECTION_FOCUS);
                return;
            }
            for (int i = 0; i < 19; i++)
                if (field(i).hit(x, y)) {
                    send.accept(
                            LkjSettings.Field.values()[i].choices.isEmpty() ? "focus" : "activate",
                            i);
                    return;
                }
            for (int i = 0; i < 7; i++)
                if (settingButton(i).hit(x, y)) {
                    send.accept("activate", i + 19);
                    return;
                }
        } else if (v.page() == LkjSession.Page.QUERY || v.page() == LkjSession.Page.SPECIAL) {
            boolean query = v.page() == LkjSession.Page.QUERY;
            for (int i = 0; i < (query ? 10 : 6); i++)
                if (menuButton(query, i).hit(x, y)) {
                    send.accept("activate", i);
                    return;
                }
        }
    }
}
