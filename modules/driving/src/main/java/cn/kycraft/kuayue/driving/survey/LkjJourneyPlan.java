package cn.kycraft.kuayue.driving.survey;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import cn.kycraft.kuayue.driving.data.LkjSurveyRefresh.Conflict;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport.Candidate;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport.ImportOption;
import cn.kycraft.kuayue.interlocking.survey.SurveyOverview;
import cn.kycraft.kuayue.interlocking.survey.SurveySnapshots;

import java.util.*;

/** Transient choices for one workspace operation. Never part of the project or train data. */
public record LkjJourneyPlan(SurveyOverview map, Map<UUID, List<UUID>> visits,
        Map<UUID, Pair> adopted, List<Proposal> proposals, List<Turn> turns, UUID focus, List<Conflict> conflicts,
        Map<UUID, List<LkjLineMap.Vertex>> lines) {
    public static final LkjJourneyPlan EMPTY = review(List.of(), List.of(), null);

    /** IDs of the two selected survey options, independent of assigned journey numbers. */
    public record Pair(UUID up, UUID down) {}
    /** A complete pair and both descriptions as presented for confirmation. */
    public record Proposal(Pair pair, String up, String down, boolean checked) {}
    /** A proposed connection from an existing route at an identified shared signal. */
    public record Turn(UUID owner, UUID exit, UUID target, int number) {}
    /** The same resolved paths provide both the options and the selectable map. */
    public record Network(List<ImportOption> options, LkjJourneyPlan plan) {}

    public LkjJourneyPlan {
        visits = Map.copyOf(visits);
        adopted = Map.copyOf(adopted);
        proposals = List.copyOf(proposals);
        turns = List.copyOf(turns);
        conflicts = List.copyOf(conflicts);
        lines = Map.copyOf(lines);
    }

    /** Network, complete journey proposals and turn proposals do not carry device decisions. */
    public LkjJourneyPlan(SurveyOverview map, Map<UUID, List<UUID>> visits, Map<UUID, Pair> adopted,
            List<Proposal> proposals, List<Turn> turns, UUID focus) {
        this(map, visits, adopted, proposals, turns, focus, List.of(), Map.of());
    }

    /** The candidate project remains server-side until this review has been resolved. */
    public static LkjJourneyPlan reviewSignals(List<Conflict> conflicts) {
        return new LkjJourneyPlan(SurveyOverview.EMPTY, Map.of(), Map.of(), List.of(), List.of(), null, conflicts, Map.of());
    }

    /** The map is only sent while selecting paths. Confirmation dialogs need just the proposed rows. */
    public static LkjJourneyPlan review(List<Proposal> proposals, List<Turn> turns, UUID focus) {
        return new LkjJourneyPlan(SurveyOverview.EMPTY, Map.of(), Map.of(), proposals, turns, focus);
    }

    private static Map<UUID, Pair> adopted(Project project) {
        var pairs = new HashMap<UUID, Pair>();
        for (var journey : project.journeys()) {
            if (journey.reverse()) continue;
            var up = project.survey().path(journey.upRouteId());
            var down = project.survey().path(journey.downRouteId());
            if (up.isPresent() && down.isPresent())
                pairs.put(journey.id(), new Pair(up.get().optionId(), down.get().optionId()));
        }
        return pairs;
    }

    /** Short journeys remain selectable here even if both paths have longer extensions. */
    public static Network network(Project project) {
        return network(project, null);
    }

    /** Include comparison strokes only for the selected pair, keyed by its entry route IDs. */
    public static Network network(Project project, UUID selected) {
        var docs = project.survey().documents();
        var parts = SurveySnapshots.resolved(docs);
        var choices = LkjSurveyImport.routes(parts);
        var visits = new LinkedHashMap<UUID, List<UUID>>();
        for (var choice : choices)
            visits.put(choice.option().id(), choice.parts().stream().map(p -> p.source().id()).toList());
        var map = SurveyOverview.of(docs, parts);
        var pairs = adopted(project);
        var normal = project.journey(selected).map(j -> j.reverse() ? j.reverseOf() : j.id())
                .filter(pairs::containsKey).orElse(null);
        if (normal != null) {
            var strokes = new ArrayList<>(map.strokes());
            var journey = project.journey(normal).orElseThrow();
            for (var direction : LineDirection.values()) {
                var route = journey.routeId(direction);
                for (var section : project.survey().path(route).orElseThrow().sections()) {
                    var doc = section.drawing().document();
                    strokes.addAll(SurveyOverview.path(null, route, doc.map(), section.legs()));
                }
            }
            map = new SurveyOverview(map.stations(), strokes);
        }
        var plan = new LkjJourneyPlan(map, visits, pairs, List.of(), List.of(), normal);
        return new Network(choices.stream().map(Candidate::option).toList(), plan);
    }

    private record Endpoints(UUID start, UUID end) {}
    private record RoundTrip(Candidate up, Candidate down) {
        Pair pair() { return new Pair(up.option().id(), down.option().id()); }

        boolean extendsBoth(RoundTrip shorter) {
            return up.parts().size() > shorter.up.parts().size()
                    && down.parts().size() > shorter.down.parts().size()
                    && Collections.indexOfSubList(up.parts(), shorter.up.parts()) >= 0
                    && Collections.indexOfSubList(down.parts(), shorter.down.parts()) >= 0;
        }
    }

    /** Only propose maximal round trips. Retain ambiguous alternatives for explicit selection. */
    public static List<Proposal> complete(Project project) {
        var paths = LkjSurveyImport.routes(SurveySnapshots.resolved(project.survey().documents()));
        var ups = new LinkedHashMap<Endpoints, List<Candidate>>();
        var downs = new LinkedHashMap<Endpoints, List<Candidate>>();
        for (var path : paths) {
            var o = path.option();
            boolean up = o.direction() == LineDirection.UP;
            var ends = up ? new Endpoints(o.startStationId(), o.endStationId())
                    : new Endpoints(o.endStationId(), o.startStationId());
            (up ? ups : downs).computeIfAbsent(ends, k -> new ArrayList<>()).add(path);
        }
        var pairs = new ArrayList<RoundTrip>();
        for (var group : ups.entrySet()) {
            var returns = downs.getOrDefault(group.getKey(), List.of());
            for (var up : group.getValue()) {
                for (var down : returns) {
                    if (!up.option().lineId().equals(down.option().lineId())
                            && (returns.stream().anyMatch(r -> r.option().lineId().equals(up.option().lineId()))
                            || group.getValue().stream().anyMatch(r -> r.option().lineId().equals(down.option().lineId()))))
                        continue;
                    pairs.add(new RoundTrip(up, down));
                    if (pairs.size() > 1024) throw new IllegalArgumentException("交路组合过多，请在路网图上选择经由");
                }
            }
        }
        var full = pairs.stream().filter(p -> pairs.stream().noneMatch(q -> q.extendsBoth(p))).toList();
        var saved = new HashSet<>(adopted(project).values());
        var proposals = new ArrayList<Proposal>();
        for (var trip : full) {
            if (saved.contains(trip.pair())) continue;
            var up = trip.up.option();
            var down = trip.down.option();
            boolean unique = full.stream().noneMatch(other -> other != trip
                    && up.startStationId().equals(other.up.option().startStationId())
                    && up.endStationId().equals(other.up.option().endStationId())
                    && (up.lineId().equals(other.up.option().lineId())
                    || down.lineId().equals(other.down.option().lineId())));
            proposals.add(new Proposal(trip.pair(), up.lineName() + "  " + up.pathName(),
                    down.lineName() + "  " + down.pathName(), unique));
        }
        return List.copyOf(proposals);
    }

    /** Resolve the reviewed drawings once and publish only after all selected pairs are built. */
    public static Project append(Project project, List<Proposal> selected) {
        var paths = LkjSurveyImport.routes(SurveySnapshots.resolved(project.survey().documents()));
        var existing = new HashSet<>(adopted(project).values());
        for (var row : selected) {
            if (!existing.add(row.pair())) throw new IllegalArgumentException("已建立相同交路");
            project = LkjSurveyImport.importPair(project, row.pair().up(), row.pair().down(), "", null, paths);
        }
        return project;
    }
}
