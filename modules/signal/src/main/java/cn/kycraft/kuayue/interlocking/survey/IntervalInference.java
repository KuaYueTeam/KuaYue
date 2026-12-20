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
            StationSheet sheet, Port from, Port to, PathResult path, double length) {}

    private record Journey(Visit from, Visit to, List<Section> sections) {}

    private final Map<StationSheet, SurveyRails> maps;
    private final Map<String, Gate> gates = new HashMap<>();
    private final Map<String, Set<UUID>> stations = new HashMap<>();
    private final Map<String, List<SheetMap>> sections = new HashMap<>();
    private final Map<Port, List<Visit>> arrivals = new HashMap<>();
    private final Map<Port, List<Section>> departures = new HashMap<>();

    IntervalInference(Map<StationSheet, SurveyRails> maps, Map<Visit, List<Leg>> paths) {
        this.maps = Map.copyOf(maps);
        for (var entry : maps.entrySet()) {
            var sheet = entry.getKey();
            var chart = new SheetMap(sheet, entry.getValue());
            for (var gate : chart.map.gates) {
                if (!gate.boundary()) continue;
                var key = gate.point().key();
                gates.putIfAbsent(key, gate);
                if (sheet.isStation() && gate.entry())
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
        if (gate == null || !PaperNetwork.matches(pin, gate.point()) || !leg.contains(pin.point))
            return null;
        return new Port(id, leg.to() > leg.from());
    }

    private List<Section> departures(Port from) {
        var result = new ArrayList<Section>();
        for (var chart : sections.getOrDefault(from.gate, List.of())) {
            var start = pin(from, chart.map);
            var visited = new HashSet<String>();
            for (var gate : chart.map.gates) {
                if (!gate.boundary()
                        || gate.point().key().equals(from.gate)
                        || !visited.add(gate.point().key())) continue;
                for (boolean positive : List.of(false, true)) {
                    var end = gate.point();
                    var path =
                            chart.map.shortest(
                                    List.of(start, end),
                                    Collections.nCopies(2, null),
                                    l ->
                                            l.edge().equals(start.edge())
                                                    && (l.to() > l.from()) == from.positive,
                                    l ->
                                            l.edge().equals(end.edge())
                                                    && (l.to() > l.from()) == positive,
                                    true);
                    if (!path.legs().isEmpty())
                        result.add(
                                new Section(
                                        chart.sheet,
                                        from,
                                        new Port(gate.point().key(), positive),
                                        path,
                                        StationSheet.length(path.legs())));
                }
            }
        }
        return result;
    }

    private Journey infer(Visit origin, Port start) {
        if (start == null) return null;
        record Step(Port port, double cost) {}
        var queue = new PriorityQueue<Step>(Comparator.comparingDouble(Step::cost));
        var distances = new HashMap<Port, Double>();
        var previous = new HashMap<Port, Section>();
        var tied = new HashSet<Port>();
        distances.put(start, 0d);
        queue.add(new Step(start, 0));
        Visit destination = null;
        Port end = null;
        while (!queue.isEmpty()) {
            var step = queue.remove();
            if (step.cost > distances.get(step.port)) continue;
            if (!step.port.equals(start) && stations.containsKey(step.port.gate)) {
                for (var visit : arrivals.getOrDefault(step.port, List.of())) {
                    if (!PaperNetwork.sameLine(origin, visit)) continue;
                    int pass = origin.state().service.pass();
                    for (var declaration : origin.state().declarations)
                        if (declaration.station.equals(visit.source().document.station)
                                && PaperNetwork.matches(declaration.local, origin.state().end()))
                            pass = declaration.remotePass;
                    if (visit.state().service.pass() != pass) continue;
                    if (destination != null) return null;
                    destination = visit;
                    end = step.port;
                }
                continue;
            }
            for (var section : departures.computeIfAbsent(step.port, this::departures)) {
                double cost = step.cost + section.length;
                double best = distances.getOrDefault(section.to, Double.POSITIVE_INFINITY);
                if (cost >= best - EPS) {
                    if (Math.abs(cost - best) < EPS) {
                        var other = previous.get(section.to);
                        if (tied.contains(step.port)
                                || !section.path.unique()
                                || other == null
                                || !other.from.equals(section.from)
                                || !SurveyRails.samePath(
                                        maps.get(other.sheet),
                                        other.path.legs(),
                                        maps.get(section.sheet),
                                        section.path.legs())) tied.add(section.to);
                        else if (section.sheet.id().compareTo(other.sheet.id()) < 0)
                            previous.put(section.to, section);
                    }
                    continue;
                }
                previous.put(section.to, section);
                distances.put(section.to, cost);
                if (!section.path.unique() || tied.contains(step.port)) tied.add(section.to);
                else tied.remove(section.to);
                queue.add(new Step(section.to, cost));
            }
        }
        if (end == null || tied.contains(end)) return null;
        var chain = new LinkedList<Section>();
        while (!end.equals(start)) {
            var section = previous.get(end);
            chain.addFirst(section);
            end = section.from;
        }
        return new Journey(origin, destination, chain);
    }

    private static boolean sameService(Visit a, Visit b) {
        return a.state().service.equals(b.state().service);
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
        return PaperNetwork.matches(pin, gates.get(port.gate).point());
    }

    private Point pin(Port port, SurveyRails map) {
        return map.gates.stream()
                .map(Gate::point)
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
            var journey = infer(origin, endpoint(origin, false, paths.get(origin).getLast()));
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
                                section.get().path.legs())) {
                    matched.add(v);
                    missing.remove(section.get());
                    continue;
                }
                blocked = true;
                network.disputed.add(v);
                network.addConflict(
                        network.lines.get(origin.state().service.line())
                                + " "
                                + (origin.state().service.up() ? "上行" : "下行")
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
                                candidates, origin.state().service, section, part.path.legs());
                // Keep a fixed source list throughout inference: traversal order cannot steal
                // marks.
                for (var candidate : candidates)
                    if (candidate.state().section == null
                            || RouteSection.of(candidate.state())
                                    .map(section::matches)
                                    .orElse(false)) consumedAnnotations.add(candidate);
                if (r.decreasing == null) r.decreasing = origin.state().decreasing;
                r.adopted = new RoutePlan();
                r.adopted.start = new Waypoint(pin(part.from, maps.get(part.sheet)));
                r.adopted.end = new Waypoint(pin(part.to, maps.get(part.sheet)));
                r.adopted.path = List.copyOf(part.path.legs());
                String identity =
                        part.sheet.id()
                                + "/"
                                + r.service.line()
                                + "/"
                                + r.service.up()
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
                if (paths.putIfAbsent(visit, part.path.legs()) == null) network.visits.add(visit);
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
