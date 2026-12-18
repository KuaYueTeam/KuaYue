package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.Point;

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

    boolean matches(RouteSection other) {
        return !pending
                && !other.pending
                && PaperNetwork.matches(start, other.start)
                && PaperNetwork.matches(end, other.end);
    }
}
