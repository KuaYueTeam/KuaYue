package cn.kycraft.kuayue.driving.card;

import static cn.kycraft.kuayue.driving.card.IckglPaint.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.survey.NoticeSurvey;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import net.minecraft.client.gui.screens.Screen;

import java.util.*;

/** Read-only view of a surveyed line. The horizontal axis is travelled metres, never km labels. */
final class NoticeChart {
    static final int WIDTH = 896;
    private static final int LEFT = 28, BOTTOM = 239, HEIGHT = 300;
    private static final int GREEN = 0xff00755b, INK = 0xff14325a, RED = 0xffb83023;
    private final IckglLayout ui;
    private final NoticeSurvey.Chart chart;
    private final LkjData.Route route;
    private final int row;
    private final Axis axis;
    private final List<Mark> marks = new ArrayList<>();
    private SurveyPlan plan;
    private double mouseY;
    private double first = Double.NaN, cursor = Double.NaN;
    private String hint = "", start = "", error = "";
    private double mousePixel = Double.NaN, firstMetre, cursorMetre;
    private boolean free;
    private final String[] ticks = new String[8];

    private record Mark(double at, String label, boolean station, boolean seam) {}

    static final class Axis {
        private final double length;
        private final boolean reverse;
        private final NavigableMap<Double, String> anchors = new TreeMap<>();
        private double left, span;

        Axis(LkjData.Route route, boolean backwards) {
            length = span = route.length();
            reverse = (route.direction() == LkjData.Direction.REVERSE) != backwards;
            anchor(0, "端点");
            anchor(length, "端点");
            for (var curve : route.curves()) {
                anchor(curve.from(), "曲线起点");
                anchor(curve.to(), "曲线终点");
            }
            for (var m : route.mileage()) if (m.from() > 0) anchor(m.from(), "标定点");
            for (var s : route.signals()) anchor(s.at(), s.number());
        }

        void anchor(double at, String name) {
            anchors.put(at, name);
        }

        int x(double at) {
            return (int) Math.round(((reverse ? length - at : at) - left) * WIDTH / span);
        }

        double position(double pixel, boolean snap) {
            double travel = left + Math.clamp(pixel, 0, WIDTH) * span / WIDTH;
            double at = Math.clamp(reverse ? length - travel : travel, 0, length);
            return snap ? snap(at, WIDTH / span) : at;
        }

        double snap(double at, double pixelsPerMetre) {
            double lower = anchors.floorKey(at), upper = anchors.ceilingKey(at);
            double closest = at - lower <= upper - at ? lower : upper;
            if (Math.abs(closest - at) * pixelsPerMetre <= 9 && visible(closest)) return closest;
            return at;
        }

        boolean visible(double at) {
            return x(at) >= 0 && x(at) <= WIDTH;
        }

        void zoom(double pixel, double factor) {
            double next = Math.clamp(span * factor, Math.min(32, length), length);
            left = Math.clamp(left + pixel / WIDTH * (span - next), 0, length - next);
            span = next;
        }

        void pan(double fraction) {
            left = Math.clamp(left + span * fraction, 0, length - span);
        }
    }

    NoticeChart(IckglLayout ui, NoticeSurvey.Chart chart, int row) {
        this.ui = ui;
        this.chart = chart;
        this.route = chart.route();
        this.row = row;
        axis = new Axis(route, row >= 0 && ui.session.notices().get(row).reverse());
        var names = new HashMap<UUID, String>();
        chart.stations().forEach(s -> names.put(s.id(), s.name()));
        for (var s : route.stations()) {
            String name = names.getOrDefault(s.stationId(), "站中心");
            marks.add(new Mark(s.at(), name, true, false));
            axis.anchor(s.at(), name);
        }
        for (var signal : route.signals())
            marks.add(new Mark(signal.at(), signal.number(), false, false));
        for (var m : route.mileage())
            if (m.from() > 0) {
                double previous = route.kilometre(Math.nextDown(m.from()));
                if (Double.isFinite(previous) && Math.abs(previous - m.kilometreAtFrom()) > 1e-7) {
                    String type = (previous - m.kilometreAtFrom()) * m.sign() > 0 ? "长链" : "短链";
                    String chain =
                            String.format(
                                    Locale.ROOT,
                                    "%s  K%.3f → K%.3f",
                                    type,
                                    axis.reverse ? m.kilometreAtFrom() : previous,
                                    axis.reverse ? previous : m.kilometreAtFrom());
                    marks.add(new Mark(m.from(), chain, false, true));
                    axis.anchor(m.from(), type);
                }
            }
        marks.sort(Comparator.comparingDouble(m -> axis.reverse ? -m.at() : m.at()));
        updateTicks();
    }

    private void updateTicks() {
        clearCursor();
        plan = new SurveyPlan(chart, axis.position(0, false), axis.position(WIDTH, false));
        for (int i = 0; i < ticks.length; i++) {
            double at = axis.position(WIDTH * i / (ticks.length - 1), false);
            try {
                ticks[i] = "K" + IckglNotice.Point.at(route, at).display();
            } catch (IllegalArgumentException unlabelled) {
                ticks[i] = "";
            }
        }
    }

    void open() {
        var panel = ui.startModal(976, 461);
        ui.paint(
                panel,
                p -> {
                    p.title("测绘图选点 — " + ui.session.kind.label, 976, 461);
                    String dir = route.lineDirection() == LkjData.LineDirection.DOWN ? "下行" : "上行";
                    p.fit(
                            route.lineName() + "   " + dir + "   " + route.name(),
                            14,
                            42,
                            510,
                            BLACK);
                    p.text("起点", 17, 382, BLACK);
                    p.text(start.isEmpty() ? "待选" : start, 64, 382, GREEN);
                    p.text(firstChosen() ? "终点" : "光标", 258, 382, BLACK);
                    p.fit(hint, 302, 382, 336, INK);
                    if (firstChosen() && Double.isFinite(cursor))
                        p.text(
                                "距离  " + Math.round(Math.abs(firstMetre - cursorMetre)) + " m",
                                660,
                                382,
                                BLACK);
                    p.fit(
                            !error.isEmpty()
                                    ? error
                                    : (firstChosen() ? "单击选择终点并填入揭示" : "在蓝线或标尺上选择起点")
                                            + "    滚轮缩放    按住 Shift 取消吸附",
                            14,
                            424,
                            650,
                            error.isEmpty() ? BLACK : RED);
                });
        var plot = new UIElement();
        plot.setId("notice_profile");
        IckglLayout.at(panel, plot, 12, 68, 952, HEIGHT);
        ui.paint(plot, this::draw);
        plot.addEventListener(
                UIEvents.MOUSE_MOVE,
                e ->
                        hover(
                                plot.getLocalMouse(e.x, e.y).x - plot.getPositionX(),
                                plot.getLocalMouse(e.x, e.y).y - plot.getPositionY()));
        plot.addEventListener(UIEvents.MOUSE_LEAVE, e -> clearCursor());
        plot.addEventListener(
                UIEvents.TICK,
                e -> {
                    if (Double.isFinite(mousePixel) && free != Screen.hasShiftDown())
                        hover(mousePixel, mouseY);
                });
        plot.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    var v = plot.getLocalMouse(e.x, e.y);
                    double x = v.x - plot.getPositionX(), y = v.y - plot.getPositionY();
                    hover(x, y);
                    double focus = Double.isFinite(cursor) ? axis.x(cursor) : x - LEFT;
                    axis.zoom(Math.clamp(focus, 0, WIDTH), e.deltaY > 0 ? .5 : 2);
                    updateTicks();
                    hover(x, y);
                    e.stopPropagation();
                });
        plot.addEventListener(
                UIEvents.CLICK,
                e -> {
                    e.stopPropagation();
                    if (e.button != 0) return;
                    var v = plot.getLocalMouse(e.x, e.y);
                    hover(v.x - plot.getPositionX(), v.y - plot.getPositionY());
                    if (!Double.isFinite(cursor) || !error.isEmpty()) return;
                    if (!firstChosen()) {
                        first = cursor;
                        firstMetre = cursorMetre;
                        start = label(IckglNotice.Point.at(route, first));
                    } else {
                        try {
                            ui.session.applyRange(row, chart, first, cursor);
                            ui.dismissModal();
                        } catch (IllegalArgumentException failure) {
                            error = failure.getMessage();
                        }
                    }
                });
        String[] tools = {"前移", "放大", "缩小", "后移", "全线"};
        Runnable[] actions = {
            () -> axis.pan(-.6),
            () -> axis.zoom(WIDTH / 2, .5),
            () -> axis.zoom(WIDTH / 2, 2),
            () -> axis.pan(.6),
            () -> axis.zoom(0, Double.POSITIVE_INFINITY)
        };
        for (int i = 0; i < tools.length; i++) {
            Runnable action = actions[i];
            ui.button(
                    panel,
                    "map_tool_" + i,
                    tools[i],
                    548 + i * 84,
                    35,
                    78,
                    25,
                    true,
                    () -> {
                        action.run();
                        updateTicks();
                    });
        }
        ui.button(
                panel,
                "map_reset",
                "重选起点",
                737,
                414,
                108,
                30,
                true,
                () -> {
                    first = Double.NaN;
                    start = error = "";
                });
        ui.button(panel, "map_cancel", "取消", 858, 414, 100, 30, true, ui::dismissModal);
    }

    private boolean firstChosen() {
        return Double.isFinite(first);
    }

    private String label(IckglNotice.Point point) {
        return "K"
                + point.kilometre().toPlainString()
                + (point.longChain() ? "  长链 " + point.sequence() : "");
    }

    private void clearCursor() {
        cursor = mousePixel = Double.NaN;
        hint = "";
    }

    private void hover(double x, double y) {
        error = "";
        mousePixel = x;
        mouseY = y;
        free = Screen.hasShiftDown();
        if (y >= 216) cursor = axis.position(x - LEFT, !free);
        else {
            cursor = plan.nearest(x, y);
            if (!Double.isFinite(cursor)) {
                clearCursor();
                return;
            }
            if (!free) cursor = axis.snap(cursor, plan.pixelScale());
        }
        try {
            String anchor = free ? null : axis.anchors.get(cursor);
            var point = IckglNotice.Point.at(route, cursor);
            // Resolve the rounded label just as the card reader will, including at a seam.
            cursorMetre = point.resolve(route).orElseThrow();
            hint = label(point) + (anchor == null ? "" : "    吸附 " + anchor);
        } catch (IllegalArgumentException failure) {
            clearCursor();
            error = failure.getMessage();
        }
    }

    private int x(double metres) {
        return LEFT + axis.x(metres);
    }

    private void stroke(
            IckglPaint p, SurveyPlan.Pixel a, SurveyPlan.Pixel b, int color, int width) {
        double dx = b.x() - a.x(), dy = b.y() - a.y();
        var pose = p.g.pose();
        pose.pushPose();
        pose.translate(a.x(), a.y(), 0);
        pose.mulPose(com.mojang.math.Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        p.fill(0, -width / 2, (int) Math.ceil(Math.hypot(dx, dy)), width, color);
        pose.popPose();
    }

    private void draw(IckglPaint p) {
        p.field(0, 0, 952, HEIGHT);
        for (var s : plan.context) stroke(p, s.a(), s.b(), 0xffa1aaba, 2);
        boolean range = firstChosen() && Double.isFinite(cursor);
        for (var s : plan.path) {
            stroke(p, s.a(), s.b(), 0xff1753ac, 3);
            if (range) {
                double lo = Math.max(s.from(), Math.min(first, cursor)),
                        hi = Math.min(s.to(), Math.max(first, cursor));
                if (hi > lo) stroke(p, plan.at(lo), plan.at(hi), GREEN, 5);
            }
        }
        p.line(2, 215, 948, GRID);
        if (range) {
            int a = Math.clamp(x(first), LEFT, LEFT + WIDTH), b = x(cursor);
            p.fill(Math.min(a, b), 220, Math.abs(a - b), 19, 0xffc0ecdc);
        }
        p.line(LEFT, BOTTOM, WIDTH, INK);
        for (int j = 0; j < ticks.length; j++) {
            int pixel = WIDTH * j / (ticks.length - 1);
            int x = LEFT + pixel;

            p.fill(x, BOTTOM, 1, 6, INK);
            p.center(ticks[j], Math.clamp(x - 48, 2, 854), 250, 96, INK);
        }
        var labels = new ArrayList<int[]>();
        int chainEnd = 0;
        for (var m : marks) {
            if (!axis.visible(m.at)) continue;
            var v = plan.at(m.at);
            int x = (int) Math.round(v.x()), y = (int) Math.round(v.y());
            int tick = x(m.at), color = m.seam ? RED : m.station ? INK : GREEN;
            p.fill(tick, 231, 1, 9, color);
            if (m.seam) {
                for (int j = -15; j < 17; j += 6) p.fill(x, y + j, 2, 3, RED);
                int l = Math.clamp(tick - 112, 2, 726);
                if (l > chainEnd) {
                    p.center(m.label, l, 275, 224, RED);
                    chainEnd = l + 224;
                }
                continue;
            }
            int labelY = m.station ? y - 35 : y + 17;
            int w = Math.min(110, Math.round(p.width(m.label)) + 8);
            int left = Math.clamp(x - w / 2, 4, 948 - w);
            p.fill(x, m.station ? y - 17 : y, 1, 17, color);
            p.fill(x - 3, m.station ? y - 18 : y + 11, 7, 6, color);
            if (labels.stream()
                    .noneMatch(
                            z -> Math.abs(z[2] - labelY) < 16 && left < z[1] && left + w > z[0])) {
                p.fill(left, labelY - 1, w, 16, WHITE);
                p.center(m.label, left, labelY, w, color);
                labels.add(new int[] {left, left + w, labelY});
            }
        }
        if (firstChosen() && axis.visible(first)) marker(p, first, GREEN);
        if (Double.isFinite(cursor)) marker(p, cursor, RED);
    }

    private void marker(IckglPaint p, double at, int color) {
        int x = x(at);
        var point = plan.at(at);
        int px = (int) Math.round(point.x()), py = (int) Math.round(point.y());
        p.fill(px - 1, py - 16, 3, 33, color);
        p.box(px - 5, py - 5, 11, 11, color);
        p.fill(x, 219, 2, BOTTOM - 215, color);
        for (int j = 0; j < 5; j++) p.line(x - j, BOTTOM + 3 + j, j * 2 + 1, color);
    }
}
