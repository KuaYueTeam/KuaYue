package cn.kycraft.kuayue.driving;

import java.util.List;
import java.util.OptionalDouble;

/** Sparse signed deceleration segments in metres ahead of this snapshot's train origin.
 * Prefix work is c*distance (m²/s²). Gaps are unknown, never flat. Queries use two binary
 * searches, not a scan for every display sample. Endpoints use exact shared compiled boundaries.
 */
public final class LkjGradeProfile {
    public static final int MAX_SEGMENTS = 128;
    public record Segment(double startMeters, double endMeters, double decelerationMps2) {
        public Segment {
            LkjCurve.nonnegative(startMeters);
            LkjCurve.finite(endMeters);
            LkjCurve.finite(decelerationMps2);
            if (endMeters <= startMeters) throw new IllegalArgumentException("grade segment length");
        }
    }
    private final List<Segment> segments;
    private final double[] work;
    private final int[] groups;

    public LkjGradeProfile(List<Segment> segments) {
        this(segments, MAX_SEGMENTS);
    }

    // A compiled route may exceed the sparse wire format. Its exact work is still needed
    // both for the head and for the sampled envelope.
    static LkjGradeProfile compiled(List<Segment> segments) {
        return new LkjGradeProfile(segments, Integer.MAX_VALUE);
    }

    private LkjGradeProfile(List<Segment> segments, int bound) {
        this.segments = List.copyOf(segments);
        if (segments.size() > bound) throw new IllegalArgumentException("too many grade segments");
        work = new double[segments.size() + 1];
        groups = new int[segments.size()];
        for (int i = 0; i < segments.size(); i++) {
            var segment = segments.get(i);
            if (i > 0) {
                double end = segments.get(i - 1).endMeters();
                if (segment.startMeters() < end) throw new IllegalArgumentException("overlapping grade segments");
                groups[i] = groups[i - 1] + (segment.startMeters() == end ? 0 : 1);
            }
            work[i + 1] = work[i] + (segment.endMeters() - segment.startMeters()) * segment.decelerationMps2();
            LkjCurve.finite(work[i + 1]);
        }
    }

    public List<Segment> segments() { return segments; }

    public OptionalDouble work(double start, double end) {
        LkjCurve.nonnegative(start);
        LkjCurve.nonnegative(end);
        if (end <= start) return OptionalDouble.of(0); // Already at/past the target: no interval.
        int first = locate(start, true), last = locate(end, false);
        if (first < 0 || last < first || start >= segments.get(first).endMeters()
                || end > segments.get(last).endMeters() || groups[first] != groups[last])
            return OptionalDouble.empty();
        double a = work[first] + (start - segments.get(first).startMeters()) * segments.get(first).decelerationMps2();
        double b = work[last] + (end - segments.get(last).startMeters()) * segments.get(last).decelerationMps2();
        return OptionalDouble.of(b - a);
    }

    public OptionalDouble average(double start, double end) {
        var integral = work(start, end);
        return integral.isEmpty() ? integral : OptionalDouble.of(end <= start ? 0 : integral.getAsDouble() / (end - start));
    }

    private int locate(double value, boolean includeBoundary) {
        int low = 0, high = segments.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            double start = segments.get(mid).startMeters();
            if (start < value || includeBoundary && start == value) low = mid + 1;
            else high = mid;
        }
        return low - 1;
    }

    @Override public boolean equals(Object other) {
        return other instanceof LkjGradeProfile profile && segments.equals(profile.segments);
    }
    @Override public int hashCode() { return segments.hashCode(); }
}
