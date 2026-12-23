package cn.kycraft.kuayue.driving;

import java.util.ArrayList;
import java.util.List;

/** Speed plot in the same 800×600 coordinate system as the route and engineering layers. */
public record LkjSpeedPlot(int maximum, List<Line> control, List<Line> actual,
        LkjWarning warning, int headY) {
    public static final int TOP = 79, BOTTOM = 445;

    /** A platform covers [left, right). Vertical step edges and braking segments never fill. */
    public record Line(int left, int y, int right, int endY, boolean platform) {}

    public static LkjSpeedPlot project(LkjDisplayData.View view, LkjCurve.View curve, long tick) {
        var history = view.history();
        var runs = history.runs();
        double highest = Math.max(100, view.speed());
        for (var point : curve.points()) highest = Math.max(highest, point.allowedSpeedKph());
        for (var run : runs) highest = Math.max(highest, Math.max(run.actual(), run.control()));
        int maximum = (int) (Math.ceil(highest / 100) * 100);
        var control = new ArrayList<Line>();
        var actual = new ArrayList<Line>();
        int right = LkjPlotAxis.HEAD;
        LkjSpeedHistory.Run newer = null;
        for (int i = runs.size() - 1; i >= 0 && right > LkjPlotAxis.LEFT; i--) {
            var run = runs.get(i);
            int left = LkjPlotAxis.historyX(history.distance(), run.start());
            if (left >= right) continue;
            step(actual, left, right, run.actual(), newer == null ? -1 : newer.actual(), maximum, false);
            step(control, left, right, run.control(), newer == null ? -1 : newer.control(),
                    maximum, run.platform());
            right = left;
            newer = run;
        }
        LkjCurve.Point previous = null;
        for (var next : curve.points()) {
            if (previous != null) {
                boolean platform = previous.allowedSpeedKph() == next.allowedSpeedKph()
                        && LkjSpeedRestriction.platform(previous) && LkjSpeedRestriction.platform(next);
                control.add(new Line(LkjPlotAxis.x(previous.distanceAheadMeters()),
                        y(previous.allowedSpeedKph(), maximum), LkjPlotAxis.x(next.distanceAheadMeters()),
                        y(next.allowedSpeedKph(), maximum), platform));
            }
            previous = next;
        }
        var head = curve.points().isEmpty() ? null : curve.points().getFirst();
        var warning = LkjWarning.at(view.route(), head, view.speed(), history.specialLimit(), tick);
        return new LkjSpeedPlot(maximum, List.copyOf(control), List.copyOf(actual), warning,
                head == null ? BOTTOM : y(head.allowedSpeedKph(), maximum));
    }

    private static int y(double speed, int maximum) {
        return BOTTOM - (int) Math.round(speed / maximum * 362);
    }

    private static void step(List<Line> lines, int left, int right, int current, int newer,
            int maximum, boolean platform) {
        if (current < 0) return;
        int y = y(current, maximum);
        lines.add(new Line(left, y, right, y, platform));
        if (newer >= 0 && newer != current)
            lines.add(new Line(right, y, right, y(newer, maximum), false));
    }
}
