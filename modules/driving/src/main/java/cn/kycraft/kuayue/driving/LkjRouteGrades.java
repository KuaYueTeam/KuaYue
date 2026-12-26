package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Compiled route data, supplied upstream. Coordinates are along-route metres on one fixed axis;
 * positive grade is rise/horizontal-run permille in that axis's positive direction. No survey or
 * inference from the train's current real rail slope takes place here. Sparse compiled grades are
 * completed with zero only inside an explicitly loaded piece; outside that coverage stays unknown.
 */
public record LkjRouteGrades(List<Segment> segments) {
    public record Segment(double startMeters, double endMeters, double uphillGradePermille) {
        public Segment {
            LkjCurve.finite(startMeters);
            LkjCurve.finite(endMeters);
            LkjCurve.finite(uphillGradePermille);
            if (endMeters <= startMeters) throw new IllegalArgumentException("route grade length");
        }
    }

    public LkjRouteGrades {
        segments = List.copyOf(segments);
        for (int i = 1; i < segments.size(); i++)
            if (segments.get(i).startMeters() < segments.get(i - 1).endMeters())
                throw new IllegalArgumentException("unordered/overlapping route grades");
    }

    /** Fill omitted (flat) portions of one valid compiled piece, never beyond its bounds. */
    public static LkjRouteGrades covered(double start, double end, List<Segment> specified) {
        LkjCurve.finite(start);
        LkjCurve.finite(end);
        if (end < start) throw new IllegalArgumentException("route grade coverage");
        var ordered = new ArrayList<>(specified);
        ordered.sort(Comparator.comparingDouble(Segment::startMeters));
        var result = new ArrayList<Segment>();
        double cursor = start;
        for (var segment : ordered) {
            if (segment.startMeters() < cursor || segment.endMeters() > end)
                throw new IllegalArgumentException("grade outside/overlapping compiled piece");
            if (segment.startMeters() > cursor)
                result.add(new Segment(cursor, segment.startMeters(), 0));
            result.add(segment);
            cursor = segment.endMeters();
        }
        if (cursor < end) result.add(new Segment(cursor, end, 0));
        return new LkjRouteGrades(result);
    }

    LkjGradeProfile aheadComplete(double origin, int direction, double distance, TrainGradeModel model) {
        return LkjGradeProfile.compiled(aheadMerged(origin, direction, distance, model));
    }

    public LkjGradeProfile ahead(
            double origin, int direction, double distance, TrainGradeModel model) {
        var merged = aheadMerged(origin, direction, distance, model);
        return new LkjGradeProfile(merged);
    }

    /**
     * Runtime-safe variant of {@link #ahead}: preserves conservative worst-case deceleration by
     * folding excess tail segments when more than {@link LkjGradeProfile#MAX_SEGMENTS} distinct
     * slopes lie ahead.
     */
    public LkjGradeProfile aheadBounded(
            double origin, int direction, double distance, TrainGradeModel model) {
        var merged = aheadMerged(origin, direction, distance, model);
        if (merged.size() > LkjGradeProfile.MAX_SEGMENTS) {
            int keep = LkjGradeProfile.MAX_SEGMENTS - 1;
            double tailStart = merged.get(keep).startMeters();
            double tailEnd = merged.get(keep).endMeters();
            double worstDecel = merged.get(keep).decelerationMps2();
            for (int i = keep + 1; i < merged.size(); i++) {
                // Never bridge an unmapped gap between tail segments.
                if (merged.get(i).startMeters() > tailEnd) break;
                tailEnd = merged.get(i).endMeters();
                worstDecel = Math.min(worstDecel, merged.get(i).decelerationMps2());
            }
            var capped = new ArrayList<>(merged.subList(0, keep));
            capped.add(new LkjGradeProfile.Segment(tailStart, tailEnd, worstDecel));
            return new LkjGradeProfile(capped);
        }
        return new LkjGradeProfile(merged);
    }

    private List<LkjGradeProfile.Segment> aheadMerged(
            double origin, int direction, double distance, TrainGradeModel model) {
        if (direction != 1 && direction != -1)
            throw new IllegalArgumentException("route direction");
        LkjCurve.finite(origin);
        LkjCurve.nonnegative(distance);
        var result = new ArrayList<LkjGradeProfile.Segment>();
        double finish = origin + direction * distance;
        LkjCurve.finite(finish);
        double lower = Math.min(origin, finish), upper = Math.max(origin, finish);
        // First segment ending after the window start; no scan of the already-passed route.
        int low = 0, high = segments.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (segments.get(mid).endMeters() <= lower) low = mid + 1;
            else high = mid;
        }
        for (int i = low; i < segments.size() && segments.get(i).startMeters() < upper; i++) {
            var segment = segments.get(i);
            double a = direction * (segment.startMeters() - origin),
                    b = direction * (segment.endMeters() - origin);
            double start = Math.max(0, Math.min(a, b)), end = Math.min(distance, Math.max(a, b));
            if (end > start)
                result.add(
                        new LkjGradeProfile.Segment(
                                start,
                                end,
                                model.contribution(direction * segment.uphillGradePermille())));
        }
        result.sort(Comparator.comparingDouble(LkjGradeProfile.Segment::startMeters));
        var merged = new ArrayList<LkjGradeProfile.Segment>();
        for (var segment : result) {
            if (!merged.isEmpty()) {
                var previous = merged.getLast();
                if (previous.endMeters() == segment.startMeters()
                        && previous.decelerationMps2() == segment.decelerationMps2()) {
                    merged.set(
                            merged.size() - 1,
                            new LkjGradeProfile.Segment(
                                    previous.startMeters(),
                                    segment.endMeters(),
                                    previous.decelerationMps2()));
                    continue;
                }
            }
            merged.add(segment);
        }
        return merged;
    }
}
