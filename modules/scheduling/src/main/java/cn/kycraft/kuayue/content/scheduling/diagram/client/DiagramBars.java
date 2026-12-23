package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.client.DeskPaint.*;

import java.util.function.DoubleConsumer;

/** View navigation never changes timetable data or the active point. */
final class DiagramBars {
    static final int SIZE = 17;
    private final DiagramView graph;
    private Drag drag;

    DiagramBars(DiagramView graph) {
        this.graph = graph;
    }

    private record Drag(boolean vertical, int start, int travel, DoubleConsumer update) {
        void move(int x, int y) {
            update.accept(Math.clamp(((vertical ? y : x) - start) / (double) travel, 0, 1));
        }
    }

    boolean dragging() {
        return drag != null;
    }

    void release() {
        drag = null;
    }

    void move(DeskPaint p) {
        if (drag != null) drag.move(p.mx, p.my);
    }

    void draw(DeskPaint p, int x, int y, int width, int height) {
        int bottom = y + height + 1;
        int right = x + width + 1;
        int length = 190;
        slider(p, x, bottom, length, false);
        slider(p, right, y, length, true);
        int offset = length + 6;
        bar(
                p,
                x + offset,
                bottom,
                width - offset,
                false,
                graph.timeFraction(),
                graph.panOffset(),
                graph::panTo);
        bar(
                p,
                right,
                y + offset,
                height - offset,
                true,
                graph.heightFraction(),
                graph.scrollOffset(),
                graph::scrollTo);
    }

    private void slider(DeskPaint p, int x, int y, int length, boolean vertical) {
        Runnable increase =
                vertical ? () -> graph.zoomStations(1.25) : () -> graph.zoomSelection(1.25);
        Runnable decrease = vertical ? () -> graph.zoomStations(.8) : () -> graph.zoomSelection(.8);
        p.button(vertical ? "+" : "−", x, y, SIZE, SIZE, vertical ? increase : decrease);
        int end = length - SIZE;
        p.button(
                vertical ? "−" : "+",
                vertical ? x : x + end,
                vertical ? y + end : y,
                SIZE,
                SIZE,
                vertical ? decrease : increase);

        int inset = SIZE + 5;
        int start = (vertical ? y : x) + inset;
        int track = length - 2 * inset;
        int travel = track - 12;
        double level = vertical ? 1 - graph.stationZoomLevel() : graph.zoomLevel();
        int thumb = start + (int) Math.round(level * travel);
        if (vertical) {
            p.well(x + 6, start, 5, track, GRAY);
            p.bevel(x, thumb, SIZE, 12, false);
        } else {
            p.well(start, y + 6, track, 5, GRAY);
            p.bevel(thumb, y, 12, SIZE, false);
        }
        p.hit(
                vertical ? x : start,
                vertical ? start : y,
                vertical ? SIZE : track,
                vertical ? track : SIZE,
                () -> {
                    int mouse = vertical ? p.my : p.mx;
                    int offset = mouse >= thumb && mouse < thumb + 12 ? mouse - thumb : 6;
                    var zoom = vertical ? graph.stationZoomFromCurrent() : graph.zoomFromCurrent();
                    drag =
                            new Drag(
                                    vertical,
                                    start + offset,
                                    travel,
                                    v -> zoom.accept(vertical ? 1 - v : v));
                    move(p);
                });
    }

    private void bar(
            DeskPaint p,
            int x,
            int y,
            int size,
            boolean vertical,
            double fraction,
            double offset,
            DoubleConsumer update) {
        int track = size - 2 * SIZE;
        int length =
                Math.clamp(
                        (int) Math.round(track * fraction), SIZE, fraction < 1 ? track - 1 : track);
        int travel = track - length;
        int pos = (int) Math.round(travel * offset);
        int w = vertical ? SIZE : size, h = vertical ? size : SIZE;
        p.fill(x, y, w, h, 0xffeeede7);
        for (int end = 0; end < 2; end++) {
            int bx = x + (vertical ? 0 : end * (size - SIZE));
            int by = y + (vertical ? end * (size - SIZE) : 0);
            int sign = end == 0 ? -1 : 1;
            Runnable step = vertical ? () -> graph.scroll(sign * 42) : () -> graph.pan(sign * 64);
            p.button("", bx, by, SIZE, SIZE, travel == 0 ? null : step);
            p.arrow(bx + 8, by + 8, (vertical ? 0 : 2) + end, travel == 0 ? GRAY : BLACK);
        }
        if (travel == 0) return;
        int start = (vertical ? y : x) + SIZE;
        int bx = vertical ? x : x + SIZE, by = vertical ? y + SIZE : y;
        p.bevel(
                vertical ? bx : bx + pos,
                vertical ? by + pos : by,
                vertical ? SIZE : length,
                vertical ? length : SIZE,
                false);
        p.hit(
                bx,
                by,
                vertical ? SIZE : track,
                vertical ? track : SIZE,
                () -> {
                    int mouse = (vertical ? p.my : p.mx) - start;
                    if (mouse < pos || mouse >= pos + length) {
                        int dir = mouse < pos ? -1 : 1;
                        if (vertical) graph.scroll(dir * (size - 70));
                        else graph.pan(dir * (size - 40));
                    } else drag = new Drag(vertical, start + mouse - pos, travel, update);
                });
    }
}
