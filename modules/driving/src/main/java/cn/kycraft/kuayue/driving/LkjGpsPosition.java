package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import cn.kycraft.kuayue.driving.data.LkjGpsData;
import cn.kycraft.kuayue.driving.survey.LkjLineMap.Vertex;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents.CabReference;

import java.util.*;

/** Transient map matching for one host. No live rail or field equipment references enter LKJ. */
final class LkjGpsPosition {
    static final long INTERVAL = 120 * 20L;
    // The survey represents curves by chords of at most one metre. Allow for their lateral error.
    private static final double TOLERANCE = .25;
    private static final double EPS = 1e-6;

    record Match(double at, double previous, String warning) {
        boolean crosses(double mark) {
            return previous < mark && at >= mark;
        }
    }

    private record Sample(long tick, UUID receiver, CabReference cab, LkjRuntime runtime,
                          long revision, double at, double speed, LkjRuntime.Alternative alternative) {}
    private Sample previous;
    private LkjRuntime.Alternative warned;
    private LkjRuntime owner;
    private long revision;
    private int decision;
    private List<LkjRuntime.Alternative> alternatives;

    void reset() {
        previous = null;
        warned = null;
        owner = null;
        alternatives = null;
    }

    /** Match two adjacent observations on the same reference and the same selected path. */
    Match sample(long tick, UUID receiver, CabReference cab, GpsReceiver.Fix fix, double speed,
                 LkjRuntime runtime, LkjGpsData gps) {
        double centre = runtime.positioned() ? runtime.position() : runtime.departureAt();
        var signals = runtime.signals();
        int next = 0;
        while (next < signals.size() && signals.get(next).at() <= centre) next++;
        var pieces = runtime.pieces();
        // Include the adjacent sections: the wheel estimate may be on the other side of a signal.
        double low = next < 2 ? 0 : signals.get(next - 2).at();
        double high = next + 1 >= signals.size() ? pieces.getLast().end() : signals.get(next + 1).at();
        var found = new Projection(fix);
        for (var piece : pieces) found.visit(gps, piece, low, high);
        LkjRuntime.Alternative alternative = null;
        if (!found.matched() && !found.ambiguous && runtime.positioned()) {
            for (var option : alternatives(runtime, pieces, centre)) {
                var candidate = new Projection(fix);
                candidate.visit(gps, option.piece(), low, high);
                if (candidate.ambiguous || (candidate.matched() && alternative != null)) {
                    previous = null;
                    return null;
                }
                if (!candidate.matched()) continue;
                alternative = option;
                found = candidate;
            }
        }
        if (!found.matched()) {
            previous = null;
            return null;
        }
        var before = previous;
        previous = new Sample(tick, receiver, cab, runtime, runtime.pathRevision(), found.at, speed, alternative);
        if (before == null || before.tick + 1 != tick || !receiver.equals(before.receiver)
                || !cab.equals(before.cab) || runtime != before.runtime || before.revision != previous.revision
                || !Objects.equals(before.alternative, alternative)) return null;
        double movement = found.at - before.at;
        if (speed <= 0 || movement <= 0 || Math.abs(movement -
                LkjRuntime.displacement(before.tick, before.speed, tick, speed)) > TOLERANCE) return null;
        if (alternative != null && alternative.equals(warned)) return null;
        warned = alternative;
        String warning = alternative == null ? ""
                : alternative.kind() == ChoiceKind.SIDING ? "请核对接车股道" : "请核对支线号";
        return new Match(found.at, before.at, warning);
    }

    /** Only alternatives at the last traversed decision can explain an unexpected divergence. */
    private List<LkjRuntime.Alternative> alternatives(
            LkjRuntime runtime, List<LkjRuntime.Piece> pieces, double centre) {
        for (int i = pieces.size() - 2; i >= 0; i--) {
            if (pieces.get(i).end() > centre) continue;
            if (owner != runtime || revision != runtime.pathRevision() || decision != i) {
                owner = runtime;
                revision = runtime.pathRevision();
                decision = i;
                alternatives = runtime.alternatives(i);
            }
            return alternatives;
        }
        return List.of();
    }

    static boolean interval(LkjRuntime runtime, Match match) {
        for (var signal : runtime.signals()) {
            if (signal.kind() == SignalKind.ENTRY && match.crosses(signal.at())) return true;
            if (signal.at() > match.at())
                return signal.kind() == SignalKind.ENTRY || signal.kind() == SignalKind.BLOCK;
        }
        return false;
    }

    private static final class Projection {
        private final GpsReceiver.Fix fix;
        private double at = Double.NaN;
        private boolean ambiguous;

        Projection(GpsReceiver.Fix fix) {
            this.fix = fix;
        }

        boolean matched() {
            return !ambiguous && Double.isFinite(at);
        }

        void visit(LkjGpsData data, LkjRuntime.Piece piece, double low, double high) {
            var path = data.paths().get(piece.routeId());
            if (path == null || !path.dimension().equals(fix.dimension()) || ambiguous) return;
            double begin = Math.max(piece.start(), low), end = Math.min(piece.end(), high);
            if (begin >= end) return;
            var points = path.points();
            double first = Math.min(piece.local(begin), piece.local(end));
            double last = Math.max(piece.local(begin), piece.local(end));
            for (int i = firstSegment(points, first); i < points.size(); i++) {
                var a = points.get(i - 1);
                if (a.at() > last) break;
                var b = points.get(i);
                var vector = b.point().subtract(a.point());
                double length = vector.lengthSqr();
                if (length <= EPS * EPS) continue;
                double t = fix.point().subtract(a.point()).dot(vector) / length;
                if (t < -EPS || t > 1 + EPS) continue;
                if (fix.point().distanceToSqr(a.point().lerp(b.point(), t)) > TOLERANCE * TOLERANCE) continue;
                double axis = piece.axis(a.at() + t * (b.at() - a.at()));
                if (axis < begin - EPS || axis > end + EPS) continue;
                if (Double.isFinite(at) && Math.abs(axis - at) > TOLERANCE) {
                    ambiguous = true;
                    return;
                }
                at = Math.clamp(axis, begin, end);
            }
        }

        private static int firstSegment(List<Vertex> points, double from) {
            int low = 1, high = points.size() - 1;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (points.get(mid).at() < from) low = mid + 1;
                else high = mid;
            }
            return low;
        }
    }
}
