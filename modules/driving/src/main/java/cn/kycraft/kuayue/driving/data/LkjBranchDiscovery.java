package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjBranches.EPSILON;

import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan.Turn;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.Leg;

import java.util.*;

/** Compare the actual directed traversals adopted by the operators, never the latest library. */
final class LkjBranchDiscovery {
    private LkjBranchDiscovery() {}

    private record Exit(Route route, Signal signal, LkjSurveyData.Path path) {}

    /** On creation check old paths towards the new ones. Updating either end can discover the link again. */
    static List<Turn> find(Project project, Set<UUID> changed, boolean created) {
        var exits = new LinkedHashMap<UUID, List<Exit>>();
        for (var journey : project.journeys()) {
            if (journey.reverse()) continue;
            for (var direction : LineDirection.values()) {
                var route = project.route(journey.routeId(direction)).orElse(null);
                if (route == null) continue;
                var path = project.survey().path(route.id()).orElse(null);
                if (path == null) continue;
                for (var signal : LkjBranches.exits(route, null)) {
                    if (signal.stationId() == null || signal.at() >= route.length() - EPSILON) continue;
                    exits.computeIfAbsent(signal.equipment(), k -> new ArrayList<>()).add(new Exit(route, signal, path));
                }
            }
        }
        var result = new ArrayList<Turn>();
        for (var group : exits.values()) {
            if (group.size() < 2) continue;
            for (var from : group) {
                boolean sourceChanged = changed.contains(from.route.journeyId());
                if ((created && sourceChanged) || LkjBranches.previousSignal(from.route, from.signal) == null) continue;
                var numbers = new HashSet<Integer>();
                var targets = new HashSet<UUID>();
                for (var c : from.route.connections())
                    if (from.signal.id().equals(c.switchSignalId()))
                        for (var choice : c.choices()) {
                            numbers.add(choice.number());
                            targets.add(choice.routeId());
                        }
                for (var to : group) {
                    if (from.route.journeyId().equals(to.route.journeyId())
                            || (!sourceChanged && !changed.contains(to.route.journeyId()))
                            || !from.signal.stationId().equals(to.signal.stationId())
                            || targets.contains(to.route.id()) || !diverges(from, to)) continue;
                    int number = 1;
                    while (!numbers.add(number)) number++;
                    targets.add(to.route.id());
                    result.add(new Turn(from.route.id(), from.signal.id(), to.route.id(), number));
                }
            }
        }
        return List.copyOf(result);
    }

    private static List<Leg> tail(LkjSurveyData.Path path, double skip) {
        var legs = new ArrayList<Leg>();
        for (var section : path.sections()) {
            for (var leg : section.legs()) {
                if (skip >= leg.length() - EPSILON) {
                    skip = Math.max(0, skip - leg.length());
                    continue;
                }
                legs.add(skip == 0 ? leg : new Leg(leg.edge(),
                        leg.from() + Math.copySign(skip, leg.to() - leg.from()), leg.to()));
                skip = 0;
            }
        }
        return legs;
    }

    // A shorter journey, a different split of the same rail and an earlier shared exit are not branches.
    private static boolean diverges(Exit from, Exit to) {
        var origin = from.path.pointAt(from.signal.at()).orElse(null);
        var destination = to.path.pointAt(to.signal.at()).orElse(null);
        if (origin == null || destination == null
                || origin.point().xyz().distanceTo(destination.point().xyz()) > EPSILON) return false;
        var first = tail(from.path, from.signal.at());
        var second = tail(to.path, to.signal.at());
        int i = 0, j = 0;
        double a = 0, b = 0, shared = 0;
        while (i < first.size() && j < second.size()) {
            var left = first.get(i);
            var right = second.get(j);
            double dl = Math.signum(left.to() - left.from());
            double dr = Math.signum(right.to() - right.from());
            if (!left.edge().equals(right.edge()) || dl != dr
                    || Math.abs(left.from() + dl * a - right.from() - dr * b) > EPSILON) {
                for (var exit : LkjBranches.exits(from.route, null)) {
                    double offset = exit.at() - from.signal.at();
                    if (offset > EPSILON && offset <= shared + EPSILON
                            && to.route.signals().stream().anyMatch(s -> s.equipment().equals(exit.equipment())
                            && Math.abs(s.at() - to.signal.at() - offset) <= EPSILON)) return false;
                }
                return true;
            }
            double step = Math.min(left.length() - a, right.length() - b);
            shared += step;
            a += step;
            b += step;
            if (a >= left.length() - EPSILON) { i++; a = 0; }
            if (b >= right.length() - EPSILON) { j++; b = 0; }
        }
        return false;
    }
}
