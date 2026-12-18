package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** Candidate index only; exact direction, overlap and pass checks still belong to the network. */
final class RouteAdjacency {
    private record Key(UUID line, boolean boundary, String address) {}

    private final Map<PaperNetwork.Visit, Set<Key>> keys = new HashMap<>();
    private final Map<Key, Set<PaperNetwork.Visit>> members = new HashMap<>();

    RouteAdjacency(Map<PaperNetwork.Visit, List<Leg>> paths) {
        paths.forEach(
                (visit, path) -> {
                    var line = visit.state().service.line();
                    var addresses = new HashSet<Key>();
                    for (var leg : path) addresses.add(new Key(line, false, leg.edge()));
                    for (var point : Arrays.asList(visit.state().start(), visit.state().end())) {
                        if (point != null && point.point != null)
                            addresses.add(new Key(line, true, point.point.key()));
                    }
                    keys.put(visit, addresses);
                    for (var key : addresses)
                        members.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(visit);
                });
    }

    Set<PaperNetwork.Visit> candidates(PaperNetwork.Visit visit) {
        var result = new LinkedHashSet<PaperNetwork.Visit>();
        for (var key : keys.getOrDefault(visit, Set.of())) result.addAll(members.get(key));
        return result;
    }
}
