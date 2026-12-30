package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.TrainDiagram.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.client.DeskPaint.*;

import cn.kycraft.kuayue.content.scheduling.diagram.TrainDiagram;
import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.client.gui.GuiGraphics;

import java.time.LocalDate;
import java.util.*;

/**
 * Reusable DMIS-style time / space plot. Rows, calls and the clock cursor are supplied by the host.
 */
public final class DiagramView {
    private static final int GRID = 0xff68b881;
    private final DeskPaint p = new DeskPaint();
    private final Set<Integer> expanded = new HashSet<>();
    private final List<Caption> captions = new ArrayList<>();
    private TrainDiagram data;
    private LocalDate firstDay;
    private int[] rows;
    private Axis axis, whole;
    private double stationZoom = 1;
    private StationAxis.Anchor stationAnchor;
    private Series preview;
    private boolean followSelection;
    private int width, height, scroll, maxScroll, selected = -1;
    private static final int LEFT = 107, TOP = 25, BOTTOM = 23;

    private record Caption(int left, int top, int right, int bottom) {
        boolean overlaps(Caption b) {
            return right >= b.left && left <= b.right && bottom >= b.top && top <= b.bottom;
        }
    }

    public void set(TrainDiagram data) {
        set(data, null);
    }

    public void set(TrainDiagram data, LocalDate firstDay) {
        preview = null;
        this.firstDay = firstDay;
        this.data = data;
        rows = new int[data.rows().size()];
        expanded.clear();
        resetStations();
        axis = whole = null;
    }

    void replaceTimes(TrainDiagram data, int selection) {
        this.data = data;
        boolean fitted = axis == null || axis.equals(whole);
        whole = overview();
        if (fitted || axis.pixelsPerSecond() < whole.pixelsPerSecond()) axis = whole;
        else panTo(panOffset());
        preview = null;
        selected = selection;
    }

    Endpoint handle(int x, int y) {
        if (x < LEFT
                || x >= width
                || y < TOP
                || y >= height
                || axis == null
                || selected < 0
                || selected >= data.trains().size()) return null;
        return TrainDiagram.endpoint(data.trains().get(selected), axis, x, y, this::at);
    }

    int delta(int dx) {
        return (int) Math.round(dx / axis.pixelsPerSecond());
    }

    /** Only replace the selected train while dragging. Keep the original time scale and rows. */
    void preview(Series train) {
        preview = train;
    }

    Series selection() {
        return data.trains().get(selected);
    }

    void mark(Endpoint end, String text) {
        var calls = (preview == null ? selection() : preview).calls();
        var a = calls.get(end.leg()).outgoing();
        var b = calls.get(end.leg() + 1);
        int x = axis.x(end.arrival() ? b.arrival() : a.departure());
        int y = at(end.arrival() ? b : a);
        if (x < LEFT || x >= width || y < TOP || y >= height) return;
        p.clip(LEFT, TOP, width - LEFT, height - TOP);
        // A through point can be approached from either side. Mark the chosen diagonal as well.
        int dx = axis.x(end.arrival() ? a.departure() : b.arrival()) - x;
        int dy = at(end.arrival() ? a : b) - y;
        double length = Math.max(1, Math.hypot(dx, dy));
        p.line(
                x,
                y,
                x + (int) Math.round(dx * 14 / length),
                y + (int) Math.round(dy * 14 / length),
                NAVY,
                3);
        p.fill(x - 4, y - 4, 9, 9, NAVY);
        p.fill(x - 2, y - 2, 5, 5, WHITE);
        if (!text.isEmpty()) {
            int w = p.width(text) + 12;
            int left = Math.clamp(dx > 0 ? x - w - 12 : x + 12, LEFT + 2, width - w - 2);
            int top = Math.clamp(dy > 0 ? y - 30 : y + 9, TOP + 2, height - 25);
            p.fill(left, top, w, 22, 0xffffffe1);
            p.box(left, top, w, 22, BLACK);
            p.center(text, left, top, w, 22, BLACK);
        }
        p.unclip();
    }

    private Axis overview() {
        int from = Integer.MAX_VALUE, to = 0;
        for (var series : data.trains()) {
            from = Math.min(from, series.calls().getFirst().arrival());
            to = Math.max(to, series.calls().getLast().departure());
        }
        for (var window : data.closures()) {
            from = Math.min(from, window.start());
            to = Math.max(to, window.end());
        }
        if (from == Integer.MAX_VALUE) from = 0;
        int span = Math.max(600, to - from);
        return new Axis(LEFT, from - span / 7, Math.min(3.99, (width - LEFT - 8) / (span * 1.3)));
    }

    public void fit() {
        axis = whole = overview();
        resetStations();
    }

    private void resetStations() {
        stationZoom = 1;
        stationAnchor = null;
        scroll = 0;
    }

    double stationZoomLevel() {
        return Math.log(stationZoom) / Math.log(StationAxis.MAX_ZOOM);
    }

    private StationAxis.Anchor anchorAt(int y) {
        return StationAxis.anchor(data.rows(), expanded, rows, Math.clamp(y, TOP, height));
    }

    java.util.function.DoubleConsumer stationZoomFromCurrent() {
        var anchor = anchorAt((TOP + height) / 2);
        return level -> {
            stationAnchor = anchor;
            stationZoom = Math.pow(StationAxis.MAX_ZOOM, level);
        };
    }

    void zoomStations(double factor) {
        zoomStations((TOP + height) / 2, factor);
    }

    void zoomStations(int y, double factor) {
        stationAnchor = anchorAt(y);
        stationZoom = Math.clamp(stationZoom * factor, 1, StationAxis.MAX_ZOOM);
    }

    private int panRange() {
        return Math.max(
                0, whole.timeAt(width) - whole.origin() - (axis.timeAt(width) - axis.origin()));
    }

    double timeFraction() {
        return Math.min(1, whole.pixelsPerSecond() / axis.pixelsPerSecond());
    }

    double panOffset() {
        return Math.clamp(
                (axis.origin() - whole.origin()) / (double) Math.max(1, panRange()), 0, 1);
    }

    void panTo(double fraction) {
        axis =
                new Axis(
                        LEFT,
                        whole.origin() + (int) Math.round(fraction * panRange()),
                        axis.pixelsPerSecond());
    }

    double heightFraction() {
        return (height - TOP) / (double) (height - TOP + maxScroll);
    }

    double scrollOffset() {
        return scroll / (double) Math.max(1, maxScroll);
    }

    void scrollTo(double fraction) {
        scroll = (int) Math.round(fraction * maxScroll);
    }

    boolean ready() { return whole != null && axis != null; }

    void presentation(net.minecraft.nbt.CompoundTag v, boolean restore) {
        if (!ready()) return;
        if (!restore) {
            v.putDouble("zoom", zoomLevel());
            v.putDouble("stations", stationZoomLevel());
            v.putDouble("pan", panOffset());
            v.putDouble("scroll", scrollOffset());
        } else {
            zoomFromCurrent().accept(Math.clamp(v.getDouble("zoom"), 0, 1));
            stationZoomFromCurrent().accept(Math.clamp(v.getDouble("stations"), 0, 1));
            panTo(Math.clamp(v.getDouble("pan"), 0, 1));
            scrollTo(Math.clamp(v.getDouble("scroll"), 0, 1));
        }
    }

    double zoomLevel() {
        return Math.clamp(
                Math.log(axis.pixelsPerSecond() / whole.pixelsPerSecond())
                        / Math.log(4 / whole.pixelsPerSecond()),
                0,
                1);
    }

    private int focusX() {
        int middle = (LEFT + width) / 2;
        if (selected < 0 || selected >= data.trains().size()) return middle;
        var calls = selection().calls();
        int a = axis.x(calls.getFirst().departure()), b = axis.x(calls.getLast().arrival());
        if (a >= width || b < LEFT) return middle;
        return (Math.max(LEFT, a) + Math.min(width, b)) / 2;
    }

    java.util.function.DoubleConsumer zoomFromCurrent() {
        var original = axis;
        int anchor = focusX();
        return value ->
                zoomFocused(
                        original,
                        anchor,
                        whole.pixelsPerSecond() * Math.pow(4 / whole.pixelsPerSecond(), value));
    }

    void zoomSelection(double factor) {
        zoomFocused(axis, focusX(), Math.min(4, axis.pixelsPerSecond() * factor));
    }

    private void zoomFocused(Axis original, int anchor, double scale) {
        zoomAt(original, anchor, scale);
        if (scale > original.pixelsPerSecond()) {
            double share = 1 - original.pixelsPerSecond() / scale;
            pan((int) Math.round((anchor - (LEFT + width) / 2) * share));
        }
    }

    private void zoomAt(Axis original, int x, double scale) {
        if (scale <= whole.pixelsPerSecond()) {
            axis = whole;
            return;
        }
        axis = original.zoom(x, scale / original.pixelsPerSecond());
        panTo(panOffset());
    }

    public void zoom(int x, double factor) {
        zoomAt(axis, Math.clamp(x, LEFT, width), axis.pixelsPerSecond() * factor);
    }

    public void pan(int px) {
        axis = new Axis(LEFT, axis.timeAt(LEFT + px), axis.pixelsPerSecond());
        panTo(panOffset());
    }

    public void scroll(int dy) {
        scroll = Math.clamp(scroll + dy, 0, maxScroll);
    }

    public void select(int index) {
        selected = index;
        followSelection = index >= 0;
        if (axis == null || index < 0 || index >= data.trains().size()) return;
        var calls = data.trains().get(index).calls();
        int start = calls.getFirst().arrival();
        if (axis.x(start) >= width || axis.x(calls.getLast().departure()) < LEFT) {
            pan(axis.x(start) - LEFT - 45);
        }
    }

    void reveal(int train, int call) {
        if (axis == null) return;
        var point = data.trains().get(train).calls().get(call).outgoing();
        int x = axis.x(point.departure());
        if (x < LEFT || x >= width) pan(x - (width + LEFT) / 2);
        int y = at(point);
        if (y < TOP || y >= height) scroll(y - (height + TOP) / 2);
    }

    private int at(Point call) {
        return rows[call.row()]
                + (expanded.contains(call.row()) ? (call.track() + 1) * StationAxis.TRACK : 0);
    }

    /** Local panel coordinates. The diagonal is selectable along its entire length. */
    public int click(int x, int y) {
        if (y < TOP || y >= height) return -1;
        if (x < LEFT) {
            for (int i = 0; i < rows.length; i++)
                if (Math.abs(y - rows[i]) < 13) {
                    if (!expanded.add(i)) expanded.remove(i);
                    break;
                }
            return -1;
        }
        int hit = -1;
        double best = 7;
        for (int i = 0; i < data.trains().size(); i++) {
            Point prev = null;
            for (var call : data.trains().get(i).calls()) {
                int a = axis.x(call.arrival()), b = axis.x(call.departure()), v = at(call);
                var out = call.outgoing();
                double d = distance(x, y, a, v, b, v);
                if (out != call) d = Math.min(d, distance(x, y, a, at(out), b, at(out)));
                if (prev != null)
                    d = Math.min(d, distance(x, y, axis.x(prev.departure()), at(prev), a, v));
                if (d < best) {
                    hit = i;
                    best = d;
                }
                prev = out;
            }
        }
        return hit;
    }

    public void draw(GuiGraphics g, int x, int y, int w, int h, int now) {
        boolean resized = width != w;
        width = w;
        height = h - BOTTOM;
        if (resized && axis != null) {
            if (axis.equals(whole)) axis = whole = overview();
            else whole = overview();
        }
        if (axis == null) fit();
        p.begin(g);
        p.translate(x, y);
        p.fill(0, 0, w, h, WHITE);
        p.fill(0, 0, w, TOP, 0xffedf3ef);
        p.center("铁路时刻", 0, 0, LEFT, TOP, BLACK);
        p.fill(0, height, w, BOTTOM, 0xffedf3ef);
        p.center("现实 mm:ss", 0, height, LEFT, BOTTOM, TEAL);
        p.clip(LEFT, 0, w - LEFT, h);
        grid();
        if (now >= axis.origin() && now <= axis.timeAt(w)) {
            int tx = axis.x(now);
            p.fill(tx, TOP, 1, height - TOP, 0xffff9220);
            p.fill(tx - 3, TOP, 7, 4, 0xffd46c00);
        }
        p.unclip();
        p.clip(0, TOP, w, height - TOP);
        stationLines();
        p.unclip();
        p.clip(LEFT, TOP, w - LEFT, height - TOP);
        for (var window : data.closures()) drawWindow(window);
        captions.clear();
        if (selected >= 0 && selected < data.trains().size())
            plot(preview == null ? selection() : preview, true);
        for (int i = 0; i < data.trains().size(); i++)
            if (i != selected) plot(data.trains().get(i), false);
        p.unclip();
        p.box(0, 0, w, h, GRAY);
    }

    /** Call after draw, using panel-local pixels and the same expanded station rows. */
    public Reading inspect(int x, int y) {
        if (x < LEFT || x >= width || y < 0 || y >= height + BOTTOM) return null;
        var reading =
                y < TOP || y >= height
                        ? new Reading(axis.timeAt(x), "")
                        : data.read(axis, x, y, this::at, selected);
        if (reading.label().isEmpty()) {
            var window = closureAt(x, y);
            if (window != null) {
                reading =
                        new Reading(
                                reading.second(),
                                window.direction()
                                        + "施工天窗  "
                                        + data.rows().get(window.from()).name()
                                        + "—"
                                        + data.rows().get(window.to()).name()
                                        + "  "
                                        + timestamp(window.start(), true)
                                        + "—"
                                        + timestamp(window.end(), true)
                                        + "   ");
            }
        }
        int tx = axis.x(reading.second());
        if (tx >= LEFT && tx < width) {
            for (int v = TOP; v < height - 3; v += 6) p.fill(tx, v, 1, 3, 0x80505050);
        }
        return reading;
    }

    Closure closureAt(int x, int y) {
        if (x < LEFT || y < TOP || y >= height) return null;
        for (var w : data.closures()) {
            int a = axis.x(w.start());
            if (x >= a
                    && x < Math.max(a + 1, axis.x(w.end()))
                    && y >= rows[w.from()]
                    && y < rows[w.to()]) return w;
        }
        return null;
    }

    private void drawWindow(Closure w) {
        int start = axis.x(w.start()), end = Math.max(start + 1, axis.x(w.end()));
        int x0 = Math.max(LEFT, start), x1 = Math.min(width, end);
        int y0 = Math.max(TOP, rows[w.from()]), y1 = Math.min(height, rows[w.to()]);
        if (x1 <= x0 || y1 <= y0) return;
        int border = 0xff995123;
        p.fill(x0, y0, x1 - x0, y1 - y0, 0x36ea9627);
        if (x1 - x0 >= 7) {
            // Bound the hatch work to the viewport even at the maximum zoom.
            int step = 12;
            int first = x0 + y0 + Math.floorMod(start + rows[w.from()] - x0 - y0, step);
            for (int k = first; k < x1 + y1; k += step) {
                int a = Math.max(x0, k - y1 + 1), b = Math.min(x1 - 1, k - y0);
                if (b >= a) p.line(a, k - a, b, k - b, 0xffdbac75);
            }
        }
        p.box(start, rows[w.from()], end - start, rows[w.to()] - rows[w.from()], border);
        String label = w.direction() + "施工天窗";
        if (x1 - x0 < p.width(label) + 10) label = w.direction();
        int width = p.width(label) + 6;
        if (x1 - x0 >= width + 3 && y1 - y0 > 24) {
            int x = (x0 + x1 - width) / 2, y = (y0 + y1 - 18) / 2;
            p.fill(x, y, width, 18, 0xfffff6df);
            p.center(label, x, y, width, 18, border);
        }
    }

    private String timestamp(int second, boolean seconds) {
        return timestamp(firstDay, second, seconds);
    }

    static String timestamp(LocalDate firstDay, int second, boolean seconds) {
        if (firstDay == null) return clock(second, seconds);
        return (seconds ? RailwayClock.DISPLAY_SECOND : RailwayClock.DISPLAY_MINUTE)
                .format(firstDay.atStartOfDay().plusSeconds(second));
    }

    private void grid() {
        // At multi-day zoom use 3/6/12-hour divisions. Hourly lines would be a few pixels apart.
        double pps = axis.pixelsPerSecond();
        int step = 86400;
        for (int seconds : new int[] {60, 600, 3600, 10800, 21600, 43200}) {
            if (seconds * pps >= 12) {
                step = seconds;
                break;
            }
        }
        int label = 864000;
        for (int interval :
                new int[] {
                    60, 120, 300, 600, 1800, 3600, 7200, 14400, 21600, 43200, 86400, 172800, 259200,
                    432000, 604800
                }) {
            if (interval % step == 0 && interval * pps >= 94) {
                label = interval;
                break;
            }
        }
        for (int t = Math.floorDiv(axis.origin(), step) * step;
                t <= axis.timeAt(width);
                t += step) {
            int x = axis.x(t);
            if (t % 86400 == 0) p.fill(x, TOP, 2, height - TOP, TEAL);
            else if (t % 3600 == 0)
                p.fill(x, TOP, step > 3600 ? 1 : 2, height - TOP, step > 3600 ? 0xffc4e0d0 : GRID);
            else if (t % 1800 == 0) {
                for (int y = TOP; y < height; y += 8) p.fill(x, y, 1, 4, GRID);
            } else p.fill(x, TOP, 1, height - TOP, t % 600 == 0 ? GRID : 0xffd6e8da);
            if (t % label == 0 && x >= LEFT + 46 && x <= width - 46) {
                String text = timestamp(t, false);
                p.center(text, x - 46, 0, 92, TOP, t % 86400 == 0 ? RED : BLACK);
                p.center(RailwayPace.elapsed(t), x - 40, height, 80, BOTTOM, TEAL);
            }
        }
    }

    private void stationLines() {
        maxScroll = StationAxis.layout(data.rows(), expanded, rows, TOP, height, stationZoom);
        if (stationAnchor != null) {
            scroll = stationAnchor.scroll(rows);
            stationAnchor = null;
        }
        if (followSelection && selected >= 0 && selected < data.trains().size()) {
            var calls = data.trains().get(selected).calls();
            int a = at(calls.getFirst()), b = at(calls.getLast());
            if (Math.min(a, b) >= height + scroll || Math.max(a, b) < TOP + scroll)
                scroll = Math.min(a, b) - TOP - StationAxis.MARGIN;
        }
        followSelection = false;
        scroll(0);
        for (int i = 0; i < rows.length; i++) {
            int y = rows[i] -= scroll;
            var station = data.rows().get(i);
            if (!station.heading().isEmpty()) {
                if (i > 0) {
                    int middle = y - StationAxis.LINE_GAP / 2;
                    p.fill(1, middle - 16, width - 2, 32, WHITE);
                    p.fill(LEFT, middle - 16, width - LEFT, 1, 0xffb0c9ba);
                    p.fill(LEFT, middle + 15, width - LEFT, 1, 0xffb0c9ba);
                }
                p.text(station.heading(), 4, y - 35, TEAL, LEFT - 7);
            }
            p.text(expanded.contains(i) ? "−" : "+", 5, y - 7, TEAL);
            p.text(station.name(), 21, y - 12, BLACK, 80);
            p.small(
                    String.format(Locale.ROOT, "%.3f km", station.metres() / 1000),
                    21,
                    y + 4,
                    GRAY);
            p.fill(LEFT, y, width - LEFT, 1, GRID);
            if (expanded.contains(i)) {
                for (var track : station.tracks()) {
                    y += StationAxis.TRACK;
                    p.text(track, 80, y - 6, TEAL, 25);
                    p.dash(LEFT, y, width - LEFT, GRID);
                }
                p.fill(LEFT, y + StationAxis.TRACK, width - LEFT, 1, GRID);
            }
        }
    }

    private void caption(String text, int a, int y, int dir, int color, boolean incoming) {
        if (a < LEFT || a >= width) return;
        int w = Math.min(p.width(text), 150);
        int x = Math.clamp(incoming ? a - w : a - w / 2, LEFT + 2, width - w - 2);
        int top = dir > 0 ? y - 32 : y + 18;
        if (incoming) top -= dir * 7;
        if (top < TOP || top + 13 > height) return;
        var candidate = new Caption(x - 3, top - 1, x + w + 3, top + 13);
        if (captions.stream().anyMatch(candidate::overlaps)) return;
        captions.add(candidate);
        p.fill(x - 1, top - 1, w + 2, 14, 0xeaffffff);
        p.text(text, x, top, color, w);
    }

    // 列车运行整理符号，见《铁路行车组织》图 9-12。时间向右，站序随行别翻转。
    private void beginLine(int x, int y, int dir, int color, boolean origin, String text) {
        if (x < LEFT - 30 || x >= width + 30) return;
        int outer = y - dir * 15;
        p.line(x, y, x, outer, color);
        if (origin) {
            int half = Math.clamp(p.width(text) / 2, 10, 24);
            p.line(x - half, outer, x + half, outer, color);
        } else {
            p.line(x - 24, outer, x, outer, color);
            p.line(x - 34, outer - dir * 8, x - 24, outer, color);
        }
        caption(text, x, y, dir, color, !origin);
    }

    private void endLine(int x, int y, int dir, int color, boolean terminal) {
        if (x < LEFT - 30 || x >= width + 10) return;
        if (terminal) {
            int base = y + dir * 9;
            p.line(x, y, x, base, color);
            p.line(x - 6, base, x + 6, base, color);
            p.line(x - 6, base, x, base + dir * 8, color);
            p.line(x + 6, base, x, base + dir * 8, color);
        } else {
            int end = y + dir * 16;
            p.line(x, y, x, end, color);
            p.line(x, end, x + 26, end, color);
            p.line(x + 14, end + dir * 7, x + 26, end, color);
        }
    }

    private int ink(Series train, boolean selected, boolean actual) {
        if (selected) return BLUE;
        return train.passenger() ? (actual ? RED : 0xffce007c) : (actual ? BLACK : 0xff505050);
    }

    private void plot(Series train, boolean active) {
        var calls = train.calls();
        if (axis.x(calls.getLast().departure()) < LEFT - 100
                || axis.x(calls.getFirst().arrival()) > width + 100) return;
        int dir = calls.getFirst().row() < calls.getLast().row() ? 1 : -1;
        Point prev = null;
        for (int i = 0; i < calls.size(); i++) {
            var c = calls.get(i);
            var out = c.outgoing();
            int a = axis.x(c.arrival()), b = axis.x(c.departure()), y = at(c), outY = at(out);
            int inDir = dir;
            if (i + 1 < calls.size()) dir = out.row() < calls.get(i + 1).row() ? 1 : -1;
            int color = ink(train, active, c.arrived());
            if (prev != null) {
                boolean actual = prev.departed() && c.arrived();
                p.line(
                        axis.x(prev.departure()),
                        at(prev),
                        a,
                        y,
                        ink(train, active, actual),
                        active || actual ? 2 : 1);
            }
            if (b > a)
                p.line(a, y, b, y, ink(train, active, c.arrived() && c.departed()), active ? 2 : 1);
            boolean transfer = out.row() != c.row();
            if (c.exit() != null) {
                if (outY != y && b > a) p.line(a, outY, b, outY, color, active ? 2 : 1);
                if (transfer) {
                    endLine(a, y, inDir, color, false);
                    beginLine(b, outY, dir, color, false, c.exit().caption());
                } else {
                    caption(c.exit().caption(), b, outY, dir, color, false);
                }
            }
            if (i == 0) beginLine(a, y, dir, color, train.origin(), train.number());
            if (i == calls.size() - 1) endLine(a, y, inDir, color, train.terminal());
            if (!active && axis.pixelsPerSecond() * 86400 < 160) {
                prev = out;
                continue;
            }
            // Obtuse angles. Through times are written on the departure side only.
            if (i > 0 && (transfer || i == calls.size() - 1 || c.arrival() != c.departure()))
                p.small(
                        timestamp(c.arrival(), false),
                        a + (i == calls.size() - 1 && train.terminal() ? 9 : 4),
                        y + (inDir == 1 ? -12 : 3),
                        color);
            if (i < calls.size() - 1) {
                String depart = timestamp(c.departure(), false);
                p.small(
                        depart,
                        b - Math.round(p.width(depart) * .8f) - 4,
                        outY + (dir == 1 ? 3 : -12),
                        color);
            }
            if (active) {
                p.fill(a - 2, y - 2, 5, 5, BLUE);
                p.fill(b - 2, outY - 2, 5, 5, BLUE);
            }
            prev = out;
        }
    }
}
