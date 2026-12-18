package cn.kycraft.kuayue.driving;

import java.util.*;

/** Geometry observed in the approved route-strip images; values remain installed game data. */
public final class LkjEngineeringPlot {
    public static final int INK = 0xffffffb7, RADIUS = 0xff57ff57, SEPARATOR = 0xff5757ff;
    public static final int GRADE_TOP = 453, GRADE_BOTTOM = 483, GRADE_CENTER = 468;
    public static final int CURVE_TOP = 489, CURVE_BOTTOM = 529, CURVE_CENTER = 509;

    public record Line(int x1, int y1, int x2, int y2) {}

    /** The pole is at the supplied turnout position, independently of the symbol's width. */
    public record Turnout(int x, boolean entry) {}

    public record Label(String text, int x, int y, int width, boolean rotated) {}

    public record Drawing(List<Line> lines, List<Label> labels) {
        public Drawing {
            lines = List.copyOf(lines);
            labels = List.copyOf(labels);
        }
    }

    private LkjEngineeringPlot() {}

    public static List<Turnout> turnouts(LkjRouteView route) {
        if (!route.positioned()) return List.of();
        return route.features().stream()
                .filter(feature -> feature.kind() == LkjRouteView.Kind.TURNOUT_ENTRY
                        || feature.kind() == LkjRouteView.Kind.TURNOUT_EXIT)
                .filter(feature -> Double.isFinite(feature.from()))
                .map(feature -> new Turnout(LkjPlotAxis.x(feature.from()),
                        feature.kind() == LkjRouteView.Kind.TURNOUT_ENTRY))
                .filter(marker -> marker.x() >= LkjPlotAxis.LEFT && marker.x() <= LkjPlotAxis.RIGHT)
                .toList();
    }

    public static Drawing project(LkjRouteView route) {
        var lines = new ArrayList<Line>();
        var labels = new ArrayList<Label>();
        if (!route.positioned()) return new Drawing(lines, labels);
        var curves =
                route.features().stream()
                        .filter(
                                f ->
                                        f.kind() == LkjRouteView.Kind.CURVE_LEFT
                                                || f.kind() == LkjRouteView.Kind.CURVE_RIGHT)
                        .sorted(Comparator.comparingDouble(LkjRouteView.Feature::from))
                        .toList();
        for (var f : drawingFeatures(route.features())) {
            int a = LkjPlotAxis.x(f.from()), b = LkjPlotAxis.x(f.to());
            if (b < LkjPlotAxis.LEFT || a > LkjPlotAxis.RIGHT) continue;
            switch (f.kind()) {
                case GRADE -> {
                    // Grade endpoints describe visible geometry, not individual scan samples.
                    line(lines, a, GRADE_TOP, a, GRADE_BOTTOM);
                    line(lines, b, GRADE_TOP, b, GRADE_BOTTOM);
                    int y1 =
                            f.value() > 0 ? GRADE_BOTTOM : f.value() < 0 ? GRADE_TOP : GRADE_CENTER;
                    int y2 =
                            f.value() > 0 ? GRADE_TOP : f.value() < 0 ? GRADE_BOTTOM : GRADE_CENTER;
                    line(lines, a, y1, b, y2);
                    if (f.value() != 0)
                        label(labels, number(Math.abs(f.value())), a, b, GRADE_TOP, false);
                    // Only loaded route coverage supplies the flat curve reference. Gaps stay
                    // blank.
                    int cursor = a;
                    for (var curve : curves) {
                        int ca = LkjPlotAxis.x(curve.from()), cb = LkjPlotAxis.x(curve.to());
                        if (cb <= cursor || ca >= b) continue;
                        if (ca > cursor)
                            line(lines, cursor, CURVE_CENTER, Math.min(ca, b), CURVE_CENTER);
                        cursor = Math.max(cursor, cb);
                        if (cursor >= b) break;
                    }
                    if (cursor < b) line(lines, cursor, CURVE_CENTER, b, CURVE_CENTER);
                }
                case CURVE_LEFT, CURVE_RIGHT -> {
                    // Existing game convention: left above, right below, after runtime reversal.
                    int y = f.kind() == LkjRouteView.Kind.CURVE_RIGHT ? CURVE_BOTTOM : CURVE_TOP;
                    line(lines, a, CURVE_CENTER, a, y);
                    line(lines, a, y, b, y);
                    line(lines, b, y, b, CURVE_CENTER);
                    label(labels, number(f.value()), a, b, (CURVE_TOP + CURVE_BOTTOM) / 2, true);
                }
                case BRIDGE, TUNNEL -> {
                    // A small visible bracket is a symbol, never an inferred physical minimum.
                    b = Math.max(a + 2, b);
                    int y = f.kind() == LkjRouteView.Kind.BRIDGE ? 554 : 548;
                    int end = f.kind() == LkjRouteView.Kind.BRIDGE ? 565 : 538;
                    line(lines, a, y, b, y);
                    line(lines, a, y, a, end);
                    line(lines, b, y, b, end);
                    // The sample tunnel number's meaning is unconfirmed: do not invent one.
                }
                case CROSSING -> {
                    line(lines, a - 2, 544, a - 2, 558);
                    line(lines, a + 2, 544, a + 2, 558);
                    line(lines, a - 2, 544, a - 8, 538);
                    line(lines, a + 2, 544, a + 8, 538);
                    line(lines, a - 2, 558, a - 8, 564);
                    line(lines, a + 2, 558, a + 8, 564);
                }
                default -> {}
            }
        }
        return new Drawing(lines, labels);
    }

    /** Coalesce grade geometry only for drawing, before rounding or viewport clipping. */
    private static List<LkjRouteView.Feature> drawingFeatures(List<LkjRouteView.Feature> features) {
        var grades =
                features.stream()
                        .filter(f -> f.kind() == LkjRouteView.Kind.GRADE)
                        .sorted(Comparator.comparingDouble(LkjRouteView.Feature::from))
                        .toList();
        var result = new ArrayList<LkjRouteView.Feature>();
        LkjRouteView.Feature pending = null;
        for (var grade : grades) {
            if (pending != null
                    && knownGrade(pending)
                    && knownGrade(grade)
                    && pending.to() == grade.from()
                    && pending.value() == grade.value()
                    && Objects.equals(pending.label(), grade.label())) {
                pending =
                        new LkjRouteView.Feature(
                                pending.kind(),
                                pending.from(),
                                grade.to(),
                                pending.value(),
                                pending.label());
            } else {
                if (pending != null) result.add(pending);
                pending = grade;
            }
        }
        if (pending != null) result.add(pending);
        // Radius changes and other feature boundaries retain their independent geometry.
        features.stream().filter(f -> f.kind() != LkjRouteView.Kind.GRADE).forEach(result::add);
        return result;
    }

    private static boolean knownGrade(LkjRouteView.Feature grade) {
        return Double.isFinite(grade.from())
                && Double.isFinite(grade.to())
                && Double.isFinite(grade.value())
                && grade.from() < grade.to();
    }

    private static void label(
            List<Label> result, String text, int a, int b, int y, boolean rotated) {
        int start = Math.max(LkjPlotAxis.LEFT, a), end = Math.min(LkjPlotAxis.RIGHT, b);
        if (end - start < 10) return;
        result.add(new Label(text, (start + end) / 2, y, end - start - 2, rotated));
    }

    private static String number(double value) {
        return value == Math.rint(value)
                ? Long.toString((long) value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    /** Clip the original ramp; clipping must not stretch a slope to fill the viewport. */
    private static void line(List<Line> result, int x1, int y1, int x2, int y2) {
        if (x2 < x1) {
            int x = x1;
            x1 = x2;
            x2 = x;
            int y = y1;
            y1 = y2;
            y2 = y;
        }
        if (x2 < LkjPlotAxis.LEFT || x1 > LkjPlotAxis.RIGHT) return;
        int a = Math.max(LkjPlotAxis.LEFT, x1), b = Math.min(LkjPlotAxis.RIGHT, x2);
        if (x1 == x2) {
            result.add(new Line(a, y1, b, y2));
            return;
        }
        double slope = (double) (y2 - y1) / (x2 - x1);
        result.add(
                new Line(
                        a,
                        (int) Math.round(y1 + (a - x1) * slope),
                        b,
                        (int) Math.round(y1 + (b - x1) * slope)));
    }
}
