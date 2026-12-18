package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;

import java.util.List;

/** Route transitions own the entire draft and never mutate adopted choices accidentally. */
final class RouteEdits {
    private RouteEdits() {}

    static RouteDraft working(Route route) {
        if (route.draft == null) {
            route.draft = new RouteDraft();
            if (route.adopted != null) route.adopted.copyTo(route.draft);
        }
        return route.draft;
    }

    static boolean removeVia(Route route, SurveyRails.Point point) {
        var source = route.draft != null ? route.draft : route.adopted;
        if (source == null) return false;
        for (int i = source.via.size() - 1; i >= 0; i--)
            if (PaperNetwork.matches(source.via.get(i).point, point)) {
                var draft = working(route);
                draft.via.remove(i);
                draft.preview = List.of();
                return true;
            }
        return false;
    }

    static void adopt(Route route) {
        if (route.draft == null || route.draft.preview.isEmpty())
            throw new IllegalStateException("No route preview");
        var plan = new RoutePlan();
        route.draft.copyTo(plan);
        plan.path = List.copyOf(route.draft.preview);
        route.adopted = plan;
        route.section = null;
        route.draft = null;
    }

    static void cancelPreview(Route route) {
        route.draft = null;
    }

    static void replace(Route route, Route source) {
        route.draft = null;
        route.adopted = source.adopted == null ? null : source.adopted.copy();
        route.section = source.section;
        route.decreasing = source.decreasing;
    }

    static void automatic(Route route) {
        RouteSection.of(route).ifPresent(s -> route.section = s);
        route.draft = null;
        route.adopted = null;
    }

    static void invalidate(Route route) {
        route.draft = null;
        if (route.adopted != null) route.adopted.pending = true;
    }
}
