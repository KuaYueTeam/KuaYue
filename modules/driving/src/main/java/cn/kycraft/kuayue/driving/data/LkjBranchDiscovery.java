package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjBranches.EPSILON;

import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan.Turn;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.Leg;

import java.util.*;

/** Compare the actual directed traversals adopted by the operators, never the latest library. */
final class LkjBranchDiscovery {
    private LkjBranchDiscovery() {}

    private record Anchor(Route route, Signal signal, LkjSurveyData.Path path) {}
    private enum Relation { NONE, SPLIT, CONTINUES }
    record Review(Project project, List<Turn> turns) {}

    static List<Turn> find(Project project, Set<UUID> changed, boolean created) {
        return review(project, changed, created).turns();
    }

    /** On creation check old paths towards new ones. An update checks both directions. */
    static Review review(Project project, Set<UUID> changed, boolean created) {
        var signals = new LinkedHashMap<UUID, List<Anchor>>();
        var main = new ArrayList<Route>();
        for (var journey : project.journeys()) {
            if (journey.reverse()) continue;
            for (var direction : LineDirection.values()) {
                var route = project.route(journey.routeId(direction)).orElse(null);
                if (route == null) continue;
                var path = project.survey().path(route.id()).orElse(null);
                if (path == null) continue;
                main.add(route);
                for (var signal : route.signals()) {
                    if (!anchor(route, signal)) continue;
                    signals.computeIfAbsent(signal.equipment(), k -> new ArrayList<>()).add(new Anchor(route, signal, path));
                }
            }
        }
        var result = new ArrayList<Turn>();
        for (var group : signals.values()) {
            if (group.size() < 2) continue;
            for (var from : group) {
                boolean sourceChanged = changed.contains(from.route.journeyId());
                if (created && sourceChanged) continue;
                var numbers = new HashSet<Integer>();
                var targets = new HashSet<UUID>();
                boolean automatic = false;
                for (var c : from.route.connections()) {
                    if (!from.signal.id().equals(c.switchSignalId())) continue;
                    automatic |= c.kind() == ChoiceKind.TRANSFER;
                    for (var choice : c.choices()) {
                        numbers.add(choice.number());
                        targets.add(choice.routeId());
                    }
                }
                var candidates = new LinkedHashMap<UUID, Relation>();
                for (var to : group) {
                    if (from.route.journeyId().equals(to.route.journeyId())
                            || (!sourceChanged && !changed.contains(to.route.journeyId()))
                            || !Objects.equals(from.signal.stationId(), to.signal.stationId())
                            || targets.contains(to.route.id())) continue;
                    var relation = relation(from, to);
                    if (relation != Relation.NONE) candidates.put(to.route.id(), relation);
                }
                if (!automatic) {
                    var continuation = candidates.entrySet().stream().filter(e -> e.getValue() == Relation.CONTINUES)
                            .map(Map.Entry::getKey).findFirst().orElse(null);
                    if (continuation != null) {
                        project = LkjBranchEdits.connect(project, from.route.id(), from.signal.id(), continuation, 0);
                        candidates.remove(continuation);
                    }
                }
                if (LkjBranches.previousSignal(from.route, from.signal) == null) continue;
                for (var target : candidates.keySet()) {
                    int number = 1;
                    while (!numbers.add(number)) number++;
                    result.add(new Turn(from.route.id(), from.signal.id(), target, number));
                }
            }
        }
        for (var from : main) {
            if (from.stations().stream().noneMatch(s -> s.stationId().equals(from.endStationId())
                    && Math.abs(s.at() - from.length()) <= EPSILON)) continue;
            boolean sourceChanged = changed.contains(from.journeyId());
            if (created && sourceChanged) continue;
            var owner = project.route(from.id()).orElseThrow();
            var terminal = owner.connections().stream().filter(c -> c.leaving() != null && c.kind() == ChoiceKind.TRANSFER)
                    .findFirst().orElse(null);
            var targets = new HashSet<UUID>();
            var numbers = new HashSet<Integer>();
            for (var connection : owner.connections()) if (LkjStationTransfer.ahead(connection))
                for (var choice : connection.choices()) {
                    targets.add(choice.routeId());
                    numbers.add(choice.number());
                }
            for (var to : main) {
                if (owner.connections().stream().anyMatch(c -> c.kind() == ChoiceKind.TRANSFER
                        && c.choices().stream().anyMatch(v -> v.routeId().equals(to.id())))) continue;
                if (from.journeyId().equals(to.journeyId()) || targets.contains(to.id())
                        || !sourceChanged && !changed.contains(to.journeyId())) continue;
                var exit = LkjStationTransfer.exit(project, owner, to);
                if (exit == null) continue;
                if (terminal == null) {
                    project = LkjBranchEdits.connect(project, owner.id(), exit.id(), to.id(), 0);
                    owner = project.route(owner.id()).orElseThrow();
                    terminal = owner.connections().getLast();
                } else if (exit.id().equals(terminal.switchSignalId()) && terminal.previousSignalId() != null) {
                    int number = 1;
                    while (!numbers.add(number)) number++;
                    result.add(new Turn(owner.id(), exit.id(), to.id(), number));
                }
            }
        }
        return new Review(project, List.copyOf(result));
    }

    private static boolean anchor(Route route, Signal signal) {
        return signal.sourceSignalId() != null && signal.direction() == route.direction()
                && signal.kind() != SignalKind.ENTRY && signal.at() > EPSILON;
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

    // Match physical metres rather than the number of legs in each survey. Only the last
    // shared signal before the split (or the terminating line's end) owns the decision.
    private static Relation relation(Anchor from, Anchor to) {
        var origin = from.path.pointAt(from.signal.at()).orElse(null);
        var destination = to.path.pointAt(to.signal.at()).orElse(null);
        if (origin == null || destination == null
                || origin.point().xyz().distanceTo(destination.point().xyz()) > EPSILON) return Relation.NONE;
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
                break;
            }
            double step = Math.min(left.length() - a, right.length() - b);
            shared += step;
            a += step;
            b += step;
            if (a >= left.length() - EPSILON) { i++; a = 0; }
            if (b >= right.length() - EPSILON) { j++; b = 0; }
        }
        if (j == second.size()) return Relation.NONE;
        for (var signal : from.route.signals()) {
            double offset = signal.at() - from.signal.at();
            if (!anchor(from.route, signal) || offset <= EPSILON || offset > shared + EPSILON) continue;
            if (to.route.signals().stream().anyMatch(s -> anchor(to.route, s)
                    && s.equipment().equals(signal.equipment())
                    && Math.abs(s.at() - to.signal.at() - offset) <= EPSILON)) return Relation.NONE;
        }
        if (i < first.size()) return Relation.SPLIT;
        // A short journey on the same line remains short.
        if (Objects.equals(from.route.lineId(), to.route.lineId())) return Relation.NONE;
        return Relation.CONTINUES;
    }
}
