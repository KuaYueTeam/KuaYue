package cn.kycraft.kuayue.interlocking.survey;

import java.util.*;

/** The map and route table must preview precisely the services that a batch would replace.
 * Selecting an existing stock for editing keeps the adopted path until wiring actually changes. */
record SurveyLinePreview(Map<RouteService, UUID> changes) {
    static final SurveyLinePreview EMPTY = new SurveyLinePreview(Map.of());

    static SurveyLinePreview of(SurveyDocument doc, UUID line, int pass, Map<RouteService.Direction, UUID> picks) {
        if (line == null || picks.isEmpty()) return EMPTY;
        var changes = new LinkedHashMap<RouteService, UUID>();
        picks.forEach((dir, stock) -> changes.put(new RouteService(line, dir, pass), stock));
        for (var r : doc.routes) {
            var stock = changes.get(r.service);
            if (stock != null && !r.pending() && !r.path().isEmpty()
                    && r.via().stream().anyMatch(v -> stock.equals(v.stock))) changes.remove(r.service);
        }
        return changes.isEmpty() ? EMPTY : new SurveyLinePreview(Collections.unmodifiableMap(changes));
    }

    boolean replaces(SurveyDocument.Route route) {
        return changes.containsKey(route.service);
    }
}
