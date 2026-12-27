package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.Point;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

/** Directed physical boundaries, retained independently of adopted geometry. */
record RouteSection(Point start, Point end, boolean pending) {
    RouteSection(Point start, Point end) {
        this(start, end, false);
    }

    static Optional<RouteSection> of(SurveyDocument.Route route) {
        if (route.adopted == null)
            return Optional.ofNullable(route.section).filter(s -> !s.pending);
        var start = route.start();
        var end = route.end();
        if (start == null
                || end == null
                || start.point == null
                || end.point == null
                || start.pending
                || end.pending) return Optional.empty();
        return Optional.of(new RouteSection(start.point, end.point));
    }

    /** Match the server's point-selection rule. Ambiguous sections have no drawable automatic path. */
    List<SurveyRails.Leg> inferredPath(SurveyRails map) {
        if (pending || start == null || end == null) return List.of();
        var result = map.shortest(List.of(start, end), Collections.nCopies(2, null), l -> true, l -> true, true);
        return result.unique() ? result.legs() : List.of();
    }

    boolean matches(RouteSection other) {
        return !pending
                && !other.pending
                && PaperNetwork.matches(start, other.start)
                && PaperNetwork.matches(end, other.end);
    }
}
