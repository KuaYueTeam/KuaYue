package cn.kycraft.kuayue.content.scheduling.diagram;

import java.util.*;
import java.util.function.ToIntFunction;

/**
 * The diagram has no station catalogue, service day cut-off or dependency on a planning engine. A
 * report is local to one event. A running segment is actual only after both ends report.
 */
public record TrainDiagram(List<Row> rows, List<Series> trains, List<Closure> closures) {
    public TrainDiagram(List<Row> rows, List<Series> trains) {
        this(rows, trains, List.of());
    }

    /** A closure in display rows. Index refers to the entry in the worksheet. */
    public record Closure(int index, int from, int to, int start, int end, String direction) {}

    public record Row(
            String name, double distance, List<String> tracks, double metres, String heading) {
        public Row(String name, double distance, List<String> tracks) {
            this(name, distance, tracks, distance, "");
        }
    }

    /**
     * A junction may appear on two different line panels. Keep a single call and two coordinates.
     */
    public record Exit(int row, int track, String caption) {}

    public record Point(
            int row,
            int track,
            int arrival,
            int departure,
            boolean arrived,
            boolean departed,
            Exit exit) {
        public Point(
                int row, int track, int arrival, int departure, boolean arrived, boolean departed) {
            this(row, track, arrival, departure, arrived, departed, null);
        }

        public Point outgoing() {
            return exit == null
                    ? this
                    : new Point(exit.row, exit.track, arrival, departure, arrived, departed);
        }
    }

    public record Series(
            String number,
            boolean passenger,
            boolean origin,
            boolean terminal,
            List<Point> calls) {}

    public record Axis(int left, int origin, double pixelsPerSecond) {
        public int x(int t) {
            return left + (int) Math.round((t - origin) * pixelsPerSecond);
        }

        public int timeAt(int x) {
            return origin + (int) Math.round((x - left) / pixelsPerSecond);
        }

        public Axis zoom(int at, double factor) {
            double next = Math.clamp(pixelsPerSecond * factor, .0001, 4);
            return new Axis(left, timeAt(at) - (int) Math.round((at - left) / next), next);
        }
    }

    /**
     * The same through point belongs to two diagonals. Favour the diagonal under the pointer, so
     * the two ends remain selectable even at one pixel per stop.
     */
    public record Endpoint(int leg, boolean arrival) {}

    public static Endpoint endpoint(
            Series train, Axis axis, int x, int y, ToIntFunction<Point> rowY) {
        Endpoint hit = null;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i + 1 < train.calls.size(); i++) {
            var a = train.calls.get(i).outgoing();
            var b = train.calls.get(i + 1);
            int ax = axis.x(a.departure), ay = rowY.applyAsInt(a);
            int bx = axis.x(b.arrival), by = rowY.applyAsInt(b);
            double start = Math.hypot(x - ax, y - ay), end = Math.hypot(x - bx, y - by);
            if (Math.min(start, end) > 10) continue;
            double score = distance(x, y, ax, ay, bx, by) + .25 * Math.min(start, end);
            if (score < best) {
                best = score;
                hit = new Endpoint(i, end < start);
            }
        }
        return hit;
    }

    public record Reading(int second, String label) {}

    /** At coarse zoom, even the exact pixel of a call can round to a different second. */
    public Reading read(Axis axis, int x, int y, ToIntFunction<Point> rowY, int selected) {
        int best = 7 * 7, winner = -1;
        int time = axis.timeAt(x);
        String label = "";
        for (int i = 0; i < trains.size(); i++) {
            var train = trains.get(i);
            String caption = train.number();
            for (int j = 0; j < train.calls.size(); j++) {
                Point c = train.calls.get(j);
                for (int end = 0; end < 2; end++) {
                    boolean arrival = end == 0;
                    if (!arrival && c.exit != null) caption = c.exit.caption;
                    if (arrival ? j == 0 : j == train.calls.size() - 1) continue;
                    Point mark = arrival ? c : c.outgoing();
                    int dy = rowY.applyAsInt(mark) - y;
                    if (Math.abs(dy) > 7) continue;
                    int instant = arrival ? c.arrival : c.departure;
                    int dx = Math.abs(axis.x(instant) - x);
                    if (dx > 7) continue;
                    int d = dx * dx + dy * dy;
                    if (d > best || d == best && i != selected && winner != -1 && winner != i)
                        continue;
                    best = d;
                    winner = i;
                    time = instant;
                    String event =
                            j == 0
                                    ? (train.origin ? "始发" : "接入")
                                    : j == train.calls.size() - 1
                                            ? (train.terminal ? "终到" : "交出")
                                            : c.arrival == c.departure
                                                    ? "通过"
                                                    : arrival ? "到达" : "出发";
                    label = caption + "  " + rows.get(mark.row).name + " " + event + "  ";
                }
            }
        }
        return new Reading(time, label);
    }

    public static TrainDiagram from(Timetable.Result result) {
        return DiagramProjection.plot(result);
    }

    public static String hhmm(int second) {
        int minutes = Math.floorMod(second, 86400) / 60;
        return Integer.toString(10000 + (minutes / 60) * 100 + minutes % 60).substring(1);
    }

    public static String clock(int t, boolean seconds) {
        int day = Math.floorDiv(t, 86400);
        t = Math.floorMod(t, 86400);
        return (day == 0 ? "" : (day > 0 ? "+" : "") + day + "日 ")
                + String.format(Locale.ROOT, "%02d:%02d", t / 3600, t / 60 % 60)
                + (seconds ? String.format(Locale.ROOT, ":%02d", t % 60) : "");
    }

    public static double distance(int x, int y, int a, int b, int c, int d) {
        double u = c - a, v = d - b;
        double t = Math.clamp(((x - a) * u + (y - b) * v) / Math.max(1, u * u + v * v), 0, 1);
        return Math.hypot(x - a - u * t, y - b - v * t);
    }
}
