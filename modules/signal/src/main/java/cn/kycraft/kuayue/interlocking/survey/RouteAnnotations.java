package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;
import java.util.function.*;

/** Resolves annotation ownership from physical sections without consuming source routes. */
final class RouteAnnotations {
    private RouteAnnotations() {}

    static Route forSection(
            List<PaperNetwork.Visit> candidates,
            RouteService service,
            RouteSection section,
            List<Leg> path) {
        var matching =
                candidates.stream()
                        .filter(
                                v ->
                                        v.state().section == null
                                                || RouteSection.of(v.state())
                                                        .map(section::matches)
                                                        .orElse(false))
                        .sorted(Comparator.comparing(v -> v.state().id))
                        .toList();
        var bound = matching.stream().filter(v -> v.state().section != null).toList();
        var result = bound.size() == 1 ? bound.getFirst().state().copy() : new Route(service);
        if (bound.size() != 1)
            result.id = null; // The inferred section receives a deterministic identity.
        if (bound.size() != 1 && matching.size() == 1)
            result.decreasing = matching.getFirst().state().decreasing;
        result.mileage.clear();
        result.centres.clear();
        result.references.clear();
        result.declarations.clear();
        for (var visit : matching) {
            var route = visit.state();
            Predicate<Located> applies =
                    p ->
                            route.section != null
                                    || p != null
                                            && p.point != null
                                            && !offsets(path, p.point).isEmpty();
            collect(result.mileage, route.mileage, applies, MileageMark::copy);
            collect(result.centres, route.centres, applies, Located::copy);
            collect(result.references, route.references, applies, MileageReference::copy);
            collect(
                    result.declarations,
                    route.declarations,
                    d -> applies.test(d.local),
                    Declaration::copy);
        }
        result.section = section;
        return result;
    }

    private static <T> void collect(
            List<T> dest, List<T> source, Predicate<? super T> applies, Function<T, T> copy) {
        for (var value : source)
            if (applies.test(value) && !dest.contains(value)) dest.add(copy.apply(value));
    }
}
