package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import java.util.*;

/** Read-only route queries and detached alternatives for downstream consumers. */
public final class SurveyRoutes {
    private SurveyRoutes() {}

    public static PaperMileage mileage(SurveyDocument document, SurveyDocument.Route route) {
        return new StationSheet(document).mileage(route);
    }

    public static Set<Double> mileageBreaks(SurveyDocument.Route route) {
        var result = new TreeSet<Double>();
        for (var mark : route.mileage)
            if (!mark.pending && mark.point != null) result.addAll(offsets(route.path(), mark.point));
        for (var reference : route.references)
            if (!reference.pending && reference.point != null) result.addAll(offsets(route.path(), reference.point));
        var ends = PaperMileage.Axis.of(route.path()).ends();
        for (int i = 0; i + 1 < ends.size(); i++) result.add(ends.get(i));
        return Collections.unmodifiableSet(result);
    }

    public static SurveyDocument withAlternative(SurveyDocument document, SurveyDocument.Route source,
            UUID id, List<Leg> path) {
        if (source.automatic() || source.pending()) throw new IllegalArgumentException("径路尚未确认");
        var copy = document.copy();
        var route = source.copy();
        route.id = id;
        route.adopted.path = List.copyOf(path);
        copy.routes.add(route);
        return copy;
    }

    public static List<List<Leg>> paths(SurveyRails map, SurveyDocument.Route route) {
        var first = route.path().getFirst();
        var last = route.path().getLast();
        return map.paths(route.startPoint(), route.endPoint(),
                leg -> heading(leg, first), leg -> heading(leg, last));
    }

    private static boolean heading(Leg a, Leg b) {
        return a.edge().equals(b.edge()) && Math.signum(a.to() - a.from()) == Math.signum(b.to() - b.from());
    }
}
