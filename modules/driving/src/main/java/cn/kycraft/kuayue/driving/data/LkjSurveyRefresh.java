package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjData.SurveyField.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.EPS;

import java.util.*;

/** One immutable before/after pair. No route or drawing changes until every question is answered. */
public final class LkjSurveyRefresh {
    /** A null replacement denotes removal. Otherwise choose the surveyed or the operator's attributes. */
    public record Conflict(UUID id, String route, double at, SignalKind kind, String original, SignalKind newKind, String replacement) {}

    private final Project old, fresh;
    private final UUID normal;
    private final Map<UUID, Conflict> questions = new LinkedHashMap<>();
    private final Map<UUID, LkjSurveyPositions> positions = new HashMap<>();
    private final Map<UUID, Map<UUID, Signal>> matches = new HashMap<>();
    private final Map<UUID, Map<UUID, UUID>> aliases = new HashMap<>();

    /** Compare only the selected normal journey and its paired paths. */
    public LkjSurveyRefresh(Project old, Project fresh, UUID normal) {
        this.old = old;
        this.fresh = fresh;
        this.normal = normal;
        for (var next : fresh.routes()) {
            var route = old.route(next.id()).orElse(null);
            if (route == null || route == next) continue;
            var move = new LkjSurveyPositions(route, old.survey(), fresh.survey());
            positions.put(route.id(), move);
            match(route, next, move);
        }
    }

    /** Normal journey to select after the review. */
    public UUID normal() { return normal; }

    /** Only decisions for this exact ordered list can be submitted. */
    public List<Conflict> conflicts() { return List.copyOf(questions.values()); }

    private void match(Route route, Route next, LkjSurveyPositions move) {
        var matched = new LinkedHashMap<UUID, Signal>();
        var ids = new HashMap<UUID, UUID>();
        var current = new LinkedHashMap<UUID, Signal>();
        for (var signal : next.signals()) current.put(signal.sourceSignalId(), signal);
        var unmatched = new ArrayList<Signal>();
        for (var signal : route.signals()) {
            if (signal.sourceSignalId() == null) {
                unmatched.add(signal);
                continue;
            }
            var device = current.remove(signal.sourceSignalId());
            if (device != null) matched.put(device.id(), signal);
            else if (removed(route, signal)) ask(route, signal, null);
            else if (old.surveyEdits().contains(new SurveyEdit(route.id(), SIGNAL, signal.id())))
                throw new IllegalArgumentException("已编制的信号机 " + signal.number() + " 不在新径路上，请重新定位");
        }
        for (var manual : unmatched) {
            double at = move.at(manual.at());
            var same = current.values().stream().filter(s -> s.direction() == manual.direction()
                    && Math.abs(s.at() - at) < EPS).toList();
            if (same.isEmpty()) continue;
            if (same.size() > 1 || unmatched.stream().filter(s -> s.direction() == manual.direction()
                    && Math.abs(s.at() - manual.at()) < EPS).count() > 1)
                throw new IllegalArgumentException("信号机 " + manual.number() + " 同位置同朝向的记录不唯一，请核对");
            var device = same.getFirst();
            current.remove(device.sourceSignalId());
            matched.put(device.id(), manual);
            if (manual.kind() != device.kind() || !manual.number().equals(device.number())) ask(route, manual, device);
        }
        matched.forEach((device, record) -> ids.put(device, record.id()));
        matches.put(route.id(), matched);
        aliases.put(route.id(), ids);
    }

    // Leaving a station or choosing a different track is not evidence that a device was removed.
    private boolean removed(Route route, Signal signal) {
        var path = old.survey().path(route.id()).orElseThrow();
        var revised = fresh.survey().path(route.id()).orElseThrow().sections();
        var oldSheets = new HashSet<UUID>();
        for (var section : path.sections())
            if (section.drawing().geometry().gates.stream().anyMatch(g -> signal.sourceSignalId().equals(g.id())))
                oldSheets.add(section.drawing().id());
        boolean changed = false;
        for (var section : revised) {
            if (!oldSheets.contains(section.drawing().id())) continue;
            if (section.drawing().geometry().gates.stream().anyMatch(g -> signal.sourceSignalId().equals(g.id())))
                return false;
            changed = true;
        }
        return changed;
    }

    private void ask(Route route, Signal old, Signal device) {
        // A single dismantled device can occur in normal, reverse and siding paths under different record IDs.
        var key = old.equipment();
        questions.putIfAbsent(key, new Conflict(key, route.number() + " " + route.name(), old.at(),
                old.kind(), old.number(), device == null ? null : device.kind(), device == null ? null : device.number()));
    }

    private UUID record(UUID route, UUID id) {
        return id == null || route == null ? id : aliases.getOrDefault(route, Map.of()).getOrDefault(id, id);
    }

    /** True deletes a missing record or accepts surveyed attributes. False preserves manual data. */
    public Project apply(List<Boolean> answers) {
        if (answers.size() != questions.size()) throw new IllegalArgumentException("请先确认测绘设备变更");
        var accept = new HashMap<UUID, Boolean>();
        int index = 0;
        for (var id : questions.keySet()) accept.put(id, answers.get(index++));
        var edits = new LinkedHashSet<>(old.surveyEdits());
        var routes = new ArrayList<Route>();
        for (var next : fresh.routes()) {
            var move = positions.get(next.id());
            routes.add(move == null ? next : merge(old.route(next.id()).orElseThrow(), next, move, edits, accept));
        }
        var linked = new ArrayList<Route>();
        var byId = new HashMap<UUID, Route>();
        for (var route : routes) byId.put(route.id(), route);
        for (var route : routes) linked.add(relink(route, byId));
        var result = new Project(old.id(), old.name(), old.outputDirectory(), fresh.stations(), linked, fresh.journeys(),
                List.copyOf(edits), fresh.survey());
        LkjStationTransfer.compile(result);
        return result;
    }

    private List<Signal> signals(Route a, Route b, LkjSurveyPositions move, Set<SurveyEdit> edits,
            Map<UUID, Boolean> accept) {
        var result = new ArrayList<Signal>();
        var matched = matches.get(a.id());
        var used = new HashSet<UUID>();
        for (var device : b.signals()) {
            var previous = matched.get(device.id());
            if (previous == null) {
                if (!edits.contains(new SurveyEdit(a.id(), SIGNAL, device.sourceSignalId()))) result.add(device);
                continue;
            }
            used.add(previous.id());
            var changed = new SurveyEdit(a.id(), SIGNAL, previous.id());
            var moved = new SurveyEdit(a.id(), SIGNAL_POSITION, previous.id());
            if (previous.sourceSignalId() == null && accept.getOrDefault(previous.id(), true)) {
                edits.remove(changed);
                edits.remove(moved);
            }
            var values = edits.contains(changed) ? previous : device;
            double at = edits.contains(moved) ? move.at(previous.at()) : device.at();
            result.add(new Signal(previous.id(), values.number(), values.kind(), values.direction(), at,
                    values.stationId(), device.sourceSignalId(), previous.huAdvance()));
        }
        for (var previous : a.signals()) {
            if (used.contains(previous.id())) continue;
            if (previous.sourceSignalId() != null) {
                if (!accept.containsKey(previous.equipment())) continue;
                if (accept.get(previous.equipment())) {
                    edits.removeIf(e -> e.route().equals(a.id()) && previous.id().equals(e.recordId()));
                    continue;
                }
                edits.add(new SurveyEdit(a.id(), SIGNAL, previous.id()));
            }
            result.add(new Signal(previous.id(), previous.number(), previous.kind(), previous.direction(),
                    move.at(previous.at()), previous.stationId(), null, previous.huAdvance()));
        }
        return result;
    }

    private Route merge(Route a, Route b, LkjSurveyPositions move, Set<SurveyEdit> edits,
            Map<UUID, Boolean> accept) {
        var id = a.id();
        var ranges = old.surveyEdits().stream().filter(e -> e.route().equals(id) && e.from() != null).toList();
        edits.removeAll(ranges);
        for (var edit : ranges) edits.add(move.remap(edit));
        var signals = signals(a, b, move, edits, accept);
        var stations = LkjSurveyEdits.overlay(edits, id, STATION, a.stations(), b.stations(), StationPoint::stationId)
                .stream().map(s -> edits.contains(new SurveyEdit(id, STATION, s.stationId()))
                        ? new StationPoint(s.stationId(), move.at(s.at()), move.at(s.alignmentAt()), s.alignmentSignalId())
                        : new StationPoint(s.stationId(), s.at(), s.alignmentAt(), record(id, s.alignmentSignalId()))).toList();
        var tracks = LkjSurveyEdits.overlay(edits, id, TRACK, a.tracks(), b.tracks(), Track::id).stream()
                .map(t -> track(id, t, edits.contains(new SurveyEdit(id, TRACK, t.id())))).toList();
        var connections = LkjSurveyEdits.overlay(edits, id, CONNECTION, a.connections(), b.connections(), Connection::id);
        for (var c : a.connections())
            if (c.kind() != ChoiceKind.SIDING && !connections.contains(c)) connections.add(c);
        return new Route(id, a.number(), b.name(),
                edits.contains(new SurveyEdit(id, LENGTH, null)) ? a.length() : b.length(),
                edits.contains(new SurveyEdit(id, DIRECTION, null)) ? a.direction() : b.direction(),
                b.startStationId(), b.endStationId(),
                move.merge(a.mileage(), b.mileage(), ranges, MILEAGE, Mileage::from, Mileage::to,
                        (v, lo, hi, start, end) -> new Mileage(start, end,
                                v.kilometreAtFrom() + (lo - v.from()) * v.sign() / 1000, v.sign())),
                move.merge(a.grades(), b.grades(), ranges, GRADE, Grade::from, Grade::to,
                        (v, lo, hi, start, end) -> new Grade(start, end, v.perMille())),
                a.limits().stream().map(v -> new SpeedLimit(move.start(v.from(), v.to()), move.at(v.to()), v.kmh())).toList(),
                signals, stations,
                a.boundaries().stream().map(v -> new Boundary(v.id(), v.stationId(), v.direction(), move.at(v.at()))).toList(),
                a.neutralSections().stream().map(v -> new NeutralSection(v.id(), v.direction(), move.optional(v.from()),
                        move.optional(v.to()), v.markers().stream().map(move::at).toList())).toList(),
                move.merge(a.curves(), b.curves(), ranges, CURVE, Curve::from, Curve::to, LkjSurveyPositions::curve),
                a.facilities().stream().map(v -> v.kind() == FacilityKind.CROSSING
                        ? new Facility(v.id(), v.kind(), v.name(), move.at(v.from()), move.at(v.from()))
                        : new Facility(v.id(), v.kind(), v.name(), move.start(v.from(), v.to()), move.at(v.to()))).toList(),
                a.corrections().stream().map(v -> {
                    var before = required(a, v.signalId());
                    var after = signals.stream().filter(s -> s.id().equals(v.signalId())).findFirst();
                    double at = before.at() == v.at() && after.isPresent() ? after.get().at() : move.at(v.at());
                    return new Correction(v.id(), v.signalId(), at, v.direction(), v.automatic());
                }).toList(),
                connections, a.journeyId(), a.lineDirection(), b.lineId(), b.lineName(), tracks, a.combinations());
    }

    private Track track(UUID id, Track t, boolean manual) {
        var path = t.pathRouteId() == null ? id : t.pathRouteId();
        var move = positions.get(path);
        if (manual && move == null) throw new IllegalArgumentException("人工股道 " + t.name() + " 的径路已不存在");
        return new Track(t.id(), t.stockId(), t.stationId(), t.number(), t.name(), t.mainLine(),
                record(id, t.entrySignalId()), record(path, t.exitSignalId()), record(id, t.mainExitSignalId()),
                manual ? move.optional(t.entryTurnoutAt()) : t.entryTurnoutAt(),
                manual ? move.optional(t.exitTurnoutAt()) : t.exitTurnoutAt(),
                t.entryDistance(), t.exitDistance(), t.correctionDistance(),
                manual ? move.optional(t.from()) : t.from(), manual ? move.optional(t.to()) : t.to(), t.pathRouteId());
    }

    private Signal required(Route route, UUID id) {
        if (id == null) return null;
        if (route == null) throw new IllegalArgumentException("股道引用的径路已不存在，请重新选择股道");
        return route.signals().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow(() ->
                new IllegalArgumentException("交路 " + route.number() + " 仍引用已移除的信号机 " + id + "，请先处理关联记录"));
    }

    private double entry(UUID target, double at) {
        var move = positions.get(target);
        return move == null ? at : move.at(at);
    }

    private Route relink(Route route, Map<UUID, Route> routes) {
        var id = route.id();
        boolean changed = positions.containsKey(id);
        if (changed) {
            route.corrections().forEach(c -> required(route, c.signalId()));
            route.stations().forEach(s -> required(route, s.alignmentSignalId()));
            for (var t : route.tracks()) {
                required(route, t.entrySignalId());
                required(route, t.mainExitSignalId());
                required(t.pathRouteId() == null ? route : routes.get(t.pathRouteId()), t.exitSignalId());
            }
        }
        var connections = new ArrayList<Connection>();
        for (var c : route.connections()) {
            UUID previous = record(id, c.previousSignalId()), signal = record(id, c.switchSignalId());
            if (changed) {
                required(route, previous);
                if (!LkjStationTransfer.ahead(c)) required(route, signal);
            }
            var choices = new ArrayList<Choice>();
            for (var choice : c.choices()) {
                if (LkjStationTransfer.ahead(c) && choice.number() == 0 && id.equals(choice.routeId())) {
                    choices.add(choice);
                    continue;
                }
                if (!changed && !positions.containsKey(choice.routeId()) && routes.containsKey(choice.routeId())) {
                    choices.add(choice);
                    continue;
                }
                var target = routes.get(choice.routeId());
                if (target == null)
                    throw new IllegalArgumentException("交路 " + route.number() + " 转移引用的目标径路已不存在");
                UUID ref = record(target.id(), choice.targetSignalId());
                if (ref == null && !positions.containsKey(target.id())) {
                    choices.add(choice);
                    continue;
                }
                var point = required(target, ref);
                if (point != null && point.direction() != choice.direction())
                    throw new IllegalArgumentException("交路 " + route.number() + " 的目标信号机 " + point.number() + " 朝向已改变");
                double at = point == null ? entry(target.id(), choice.entryAt()) : point.at();
                String name = point != null && choice.number() > 0 && c.kind() == ChoiceKind.BRANCH
                        ? point.number() : choice.name();
                choices.add(new Choice(choice.id(), choice.number(), name, choice.routeId(), at, choice.direction(), ref));
            }
            connections.add(new Connection(c.id(), previous, signal, c.kind(), c.defaultChoiceId(), choices, c.leaving()));
        }
        var combinations = route.combinations().stream().map(c -> {
            var signal = record(id, c.switchSignalId());
            if (changed) required(route, signal);
            if (!routes.containsKey(c.routeId()))
                throw new IllegalArgumentException("交路 " + route.number() + " 的组合目标径路已不存在");
            return new CombinedChoice(signal, c.branchChoiceId(), c.sidingChoiceId(), c.routeId(),
                    entry(c.routeId(), c.entryAt()), c.direction());
        }).toList();
        if (combinations.equals(route.combinations()) && connections.equals(route.connections())) return route;
        return route.withConnections(connections).withCombinations(combinations);
    }
}
