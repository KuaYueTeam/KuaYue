package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.interlocking.survey.PaperNetwork.Visit;

import java.util.*;

/** Follows the measured, directed sides of station boundaries, using only papers in one atlas. */
final class IntervalInference {
    private record Port(String gate, boolean positive) {}

    private record SheetMap(StationSheet sheet, SurveyRails map) {}

    private record Section(
            StationSheet sheet, Port from, Port to, List<Leg> path) {}

    private record Journey(Visit from, Visit to, List<Section> sections) {}

    private final Map<StationSheet, SurveyRails> maps;
    private final Map<String, Point> gates = new HashMap<>();
    private final Map<String, Set<UUID>> stations = new HashMap<>();
    private final Map<String, List<SheetMap>> sections = new HashMap<>();
    private final Map<Port, List<Visit>> arrivals = new HashMap<>();
    private final Map<Port, List<Section>> departures = new HashMap<>();

    IntervalInference(Map<StationSheet, SurveyRails> maps, Map<Visit, List<Leg>> paths) {
        this.maps = Map.copyOf(maps);
        for (var entry : maps.entrySet()) {
            var sheet = entry.getKey();
            var chart = new SheetMap(sheet, entry.getValue());
            for (var gate : chart.map.boundaries()) {
                var key = gate.key();
                gates.putIfAbsent(key, gate);
                if (sheet.isStation() && chart.map.entryAt(gate))
                    stations.computeIfAbsent(key, k -> new HashSet<>()).add(sheet.id());
                else if (!sheet.isStation()) {
                    var group = sections.computeIfAbsent(key, k -> new ArrayList<>());
                    if (!group.contains(chart)) group.add(chart);
                }
            }
        }
        paths.forEach(
                (visit, path) -> {
                    if (visit.source().isStation()) {
                        var start = endpoint(visit, true, path.getFirst());
                        if (start != null)
                            arrivals.computeIfAbsent(start, k -> new ArrayList<>()).add(visit);
                    }
                });
    }

    private Port endpoint(Visit visit, boolean start, Leg leg) {
        var pin = start ? visit.state().start() : visit.state().end();
        if (pin == null || pin.point == null) return null;
        var id = pin.point.key();
        var gate = gates.get(id);
        if (gate == null || !PaperNetwork.matches(pin, gate) || !leg.contains(pin.point))
            return null;
        boolean positive = leg.to() > leg.from();
        if (!maps.get(visit.source()).entryFaces(pin.point, start == positive)) return null;
        return new Port(id, positive);
    }

    private List<Section> departures(Port from) {
        var result = new ArrayList<Section>();
        for (var chart : sections.getOrDefault(from.gate, List.of())) {
            var start = pin(from, chart.map);
            var visited = new HashSet<String>();
            for (var gate : chart.map.boundaries()) {
                if (gate.key().equals(from.gate)
                        || !visited.add(gate.key())) continue;
                for (var path : chart.map.paths(start, gate,
                        l -> l.edge().equals(start.edge()) && (l.to() > l.from()) == from.positive,
                        l -> l.edge().equals(gate.edge()))) {
                    double length = StationSheet.length(path);
                    if (chart.map.boundaries().stream().flatMap(p -> offsets(path, p).stream())
                            .anyMatch(at -> at > EPS && at < length - EPS)) continue;
                    var last = path.getLast();
                    var to = new Port(gate.key(), last.to() > last.from());
                    if (result.stream().noneMatch(s -> s.to.equals(to)
                            && SurveyRails.samePath(maps.get(s.sheet), s.path, chart.map, path)))
                        result.add(new Section(chart.sheet, from, to, path));
                }
            }
        }
        return result;
    }

    private Journey infer(PaperNetwork network, Visit origin, Port start) {
        if (start == null) return null;
        var found = new ArrayList<Journey>();
        follow(origin, start, new HashSet<>(), new ArrayList<>(), found);
        if (found.size() == 1) return found.getFirst();
        if (!found.isEmpty())
            network.addConflict(origin.name() + "：进站机外方区间存在多条可行径路，无法自动推导",
                    origin.source(), found.getFirst().to.source(), found.getLast().to.source());
        return null;
    }

    // A longer alternative is still a real divergence. Never choose by distance.
    private void follow(Visit origin, Port port, Set<Port> seen, List<Section> chain,
            List<Journey> found) {
        if (found.size() > 1 || !seen.add(port)) return;
        if (!chain.isEmpty() && stations.containsKey(port.gate)) {
            for (var visit : arrivals.getOrDefault(port, List.of())) {
                if (!PaperNetwork.sameLine(origin, visit)) continue;
                int pass = origin.state().service.pass();
                for (var declaration : origin.state().declarations)
                    if (declaration.station.equals(visit.source().document.station)
                            && PaperNetwork.matches(declaration.local, origin.state().end()))
                        pass = declaration.remotePass;
                if (visit.state().service.pass() == pass)
                    found.add(new Journey(origin, visit, List.copyOf(chain)));
            }
        } else {
            for (var section : departures.computeIfAbsent(port, this::departures)) {
                chain.add(section);
                follow(origin, section.to, seen, chain, found);
                chain.removeLast();
                if (found.size() > 1) break;
            }
        }
        seen.remove(port);
    }

    private static boolean sameService(Visit a, Visit b) {
        return a.state().service.equals(b.state().service)
                && (!a.state().service.singleTrack() && a.state().automatic() || a.state().sign() == 0
                        || b.state().sign() == 0 || a.state().sign() == b.state().sign());
    }

    private boolean joinsStations(Visit manual, Journey journey) {
        var start = manual.state().start();
        var end = manual.state().end();
        if (start == null || end == null || start.point == null || end.point == null) return false;
        var a = stations.getOrDefault(start.point.key(), Set.of());
        var b = stations.getOrDefault(end.point.key(), Set.of());
        var from = journey.from.source().id();
        var to = journey.to.source().id();
        return a.contains(from) && b.contains(to) || a.contains(to) && b.contains(from);
    }

    private boolean matches(Located pin, Port port) {
        return PaperNetwork.matches(pin, gates.get(port.gate));
    }

    private Point pin(Port port, SurveyRails map) {
        return map.boundaries().stream()
                .filter(p -> p.key().equals(port.gate))
                .findFirst()
                .orElseThrow();
    }

    void apply(PaperNetwork network, Map<Visit, List<Leg>> paths) {
        var manual =
                network.visits.stream()
                        .filter(v -> !v.source().isStation() && v.state().adopted != null)
                        .toList();
        var origins =
                network.visits.stream()
                        .filter(v -> v.source().isStation() && paths.containsKey(v))
                        .toList();
        var journeys = new ArrayList<Journey>();
        for (var origin : origins) {
            var journey = infer(network, origin, endpoint(origin, false, paths.get(origin).getLast()));
            if (journey != null) journeys.add(journey);
        }
        var annotations =
                network.visits.stream()
                        .filter(v -> !v.source().isStation() && v.state().adopted == null)
                        .toList();
        var consumedAnnotations = new HashSet<Visit>();
        var inactive = new HashSet<Visit>();
        for (var journey : journeys) {
            var origin = journey.from;
            var missing = new ArrayList<>(journey.sections);
            var matched = new ArrayList<Visit>();
            boolean blocked = false;
            for (var v : manual) {
                if (!sameService(v, origin)) continue;
                var section =
                        journey.sections.stream()
                                .filter(
                                        s ->
                                                matches(v.state().start(), s.from)
                                                        && matches(v.state().end(), s.to))
                                .findFirst();
                if (section.isEmpty() && !joinsStations(v, journey)) {
                    // A merged chart may contain independent intervals for the same service.
                    if (journey.sections.stream().noneMatch(s -> s.sheet == v.source())
                            || journeys.stream()
                                    .anyMatch(
                                            j ->
                                                    j != journey
                                                            && sameService(j.from, origin)
                                                            && j.sections.stream()
                                                                    .anyMatch(
                                                                            s ->
                                                                                    s.sheet
                                                                                            == v
                                                                                                    .source())))
                        continue;
                }
                if (v.state().pending()) {
                    blocked = true;
                    continue;
                }
                if (section.isPresent()
                        && SurveyRails.samePath(
                                maps.get(v.source()),
                                pathOf(v.state()),
                                maps.get(section.get().sheet),
                                section.get().path)) {
                    matched.add(v);
                    missing.remove(section.get());
                    continue;
                }
                blocked = true;
                network.disputed.add(v);
                network.addConflict(
                        network.lines.get(origin.state().service.line())
                                + " "
                                + (origin.state().title())
                                + " · "
                                + origin.source().name()
                                + " → "
                                + journey.to.source().name()
                                + "：区间图 #"
                                + PaperNetwork.shortId(v.source().id())
                                + " 手动正线与自动推导的"
                                + (section.isEmpty() ? "进站机端点或方向不符" : "中间径路不符"),
                        v.source(),
                        origin.source(),
                        journey.to.source());
            }
            if (blocked) {
                inactive.addAll(matched);
                continue;
            }
            for (var part : missing) {
                var section =
                        new RouteSection(
                                pin(part.from, maps.get(part.sheet)),
                                pin(part.to, maps.get(part.sheet)));
                var candidates =
                        annotations.stream()
                                .filter(v -> v.source() == part.sheet && sameService(v, origin))
                                .toList();
                var r =
                        RouteAnnotations.forSection(
                                candidates, origin.state().service, section, part.path);
                // Keep a fixed source list throughout inference: traversal order cannot steal
                // marks.
                for (var candidate : candidates)
                    if (candidate.state().section == null
                            || RouteSection.of(candidate.state())
                                    .map(section::matches)
                                    .orElse(false)) consumedAnnotations.add(candidate);
                r.projectedSign = origin.state().sign();
                r.adopted = new RoutePlan();
                r.adopted.start = new Waypoint(pin(part.from, maps.get(part.sheet)));
                r.adopted.end = new Waypoint(pin(part.to, maps.get(part.sheet)));
                r.adopted.path = List.copyOf(part.path);
                String identity =
                        part.sheet.id()
                                + "/"
                                + r.service.line()
                                + "/"
                                + r.sign()
                                + "/"
                                + r.service.pass()
                                + "/"
                                + part.from.gate
                                + "/"
                                + part.to.gate;
                if (r.id == null)
                    r.id =
                            UUID.nameUUIDFromBytes(
                                    identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var visit = Visit.inSnapshot(part.sheet, r);
                if (paths.putIfAbsent(visit, part.path) == null) network.visits.add(visit);
                matched.add(visit);
            }
            for (var visit : matched)
                if (PaperNetwork.matches(visit.state().end(), journey.to.state().start()))
                    network.arrivals.computeIfAbsent(visit, k -> new HashSet<>()).add(journey.to);
        }
        network.visits.removeIf(
                v -> annotations.stream().anyMatch(a -> a == v) && consumedAnnotations.contains(v));
        network.disputed.forEach(paths::remove);
        inactive.forEach(paths::remove);
    }
}
