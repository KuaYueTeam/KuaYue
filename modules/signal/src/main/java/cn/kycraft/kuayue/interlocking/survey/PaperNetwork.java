package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Rebuilt from the contents of one atlas. No query here can touch the world or write a sheet. */
public final class PaperNetwork {
    public static final class Visit {
        private final StationSheet sheet;
        private final Route route;
        private final UUID sheetId, routeId;

        public Visit(StationSheet sheet, Route route) {
            this(sheet, route, true);
        }

        // Only for the atlas builder's privately owned sheet snapshots.
        static Visit inSnapshot(StationSheet sheet, Route route) {
            return new Visit(sheet, route, false);
        }

        private Visit(StationSheet sheet, Route route, boolean copySheet) {
            this.sheet = copySheet ? new StationSheet(sheet.document) : sheet;
            this.route = route.copy();
            sheetId = this.sheet.id();
            routeId = route.id;
        }

        public StationSheet sheet() {
            return new StationSheet(sheet.document);
        }

        public Route route() {
            return route.copy();
        }

        StationSheet source() {
            return sheet;
        }

        Route state() {
            return route;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Visit v
                    && sheetId.equals(v.sheetId)
                    && routeId.equals(v.routeId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(sheetId, routeId);
        }

        String name() {
            return sheet.name()
                    + " · "
                    + route.title()
                    + " #"
                    + (route.service.pass() + 1);
        }
    }

    public record Connection(Visit from, Visit to, List<Visit> sections, boolean measured) {
        public Connection {
            sections = List.copyOf(sections);
        }
    }

    record VisitId(UUID sheet, UUID route) {}

    private final Map<VisitId, Visit> visitIndex = new HashMap<>();
    private final Map<UUID, List<Visit>> visitsBySheet = new HashMap<>();

    final Map<UUID, String> lines = new LinkedHashMap<>();
    final List<String> conflicts = new ArrayList<>();
    final List<Connection> links = new ArrayList<>();
    final List<Visit> visits = new ArrayList<>();

    public Map<UUID, String> lines() {
        return Collections.unmodifiableMap(lines);
    }

    public List<String> conflicts() {
        return Collections.unmodifiableList(conflicts);
    }

    public List<Connection> links() {
        return Collections.unmodifiableList(links);
    }

    public List<Visit> visits() {
        return Collections.unmodifiableList(visits);
    }

    final Map<Visit, Set<Visit>> arrivals = new HashMap<>();
    final Set<Visit> disputed = new HashSet<>();
    boolean missingMileage;
    final Set<String> gaps = new LinkedHashSet<>();
    private final Set<String> joinedBoundaries;
    private final Map<String, Set<UUID>> missingAtBoundary = new HashMap<>();

    boolean openBoundary(String cut, UUID line) {
        var missing = missingAtBoundary.get(cut);
        return !joinedBoundaries.contains(cut)
                || missing != null && (line == null || missing.contains(line));
    }

    final Map<UUID, Set<String>> sheetErrors = new HashMap<>(), sheetGaps = new HashMap<>();
    private final Map<StationSheet, UUID> archives = new IdentityHashMap<>();

    List<Route> routes(StationSheet sheet) {
        if (sheet.document.id == null) return List.of();
        var id = sheet.id();
        return visitsBySheet.getOrDefault(id, List.of()).stream().map(Visit::route).toList();
    }

    boolean disputed(StationSheet sheet, Route route) {
        return disputed.stream()
                .anyMatch(v -> v.sheet.id().equals(sheet.id()) && v.route.equals(route));
    }

    final Map<UUID, StationSheet> uncalibrated = new LinkedHashMap<>();
    private final Map<UUID, StationSheet> unique = new HashMap<>();
    private final Map<Visit, Set<Visit>> predecessors = new HashMap<>();
    private final Map<Visit, Set<Visit>> successors = new HashMap<>();

    public PaperNetwork(Collection<ItemStack> contents) {
        var indexed = new ArrayList<StationSheet>();
        var invalid = new HashSet<StationSheet>();
        var sheetIds = new HashMap<String, StationSheet>();
        var stationIds = new HashMap<String, StationSheet>();
        var stationCodes = new HashMap<String, StationSheet>();
        for (var item : contents) {
            if (!SurveyPaper.isSheet(item)) continue;
            var archiveId = PaperArchive.id(item);
            if (archiveId != null && PaperArchive.get(item) == null) {
                String error = "图纸档案无法读取 · " + archiveId;
                if (!conflicts.contains(error)) conflicts.add(error);
                sheetErrors.computeIfAbsent(archiveId, k -> new LinkedHashSet<>()).add(error);
                continue;
            }
            var s = StationSheet.of(item);
            if (s.document.id == null) continue;
            indexed.add(s);
            archives.put(s, PaperArchive.id(item));
            checkIdentity(sheetIds, s.id().toString(), s, "图幅 ID", invalid);
            if (s.isStation()) {
                checkIdentity(stationIds, s.document.station.toString(), s, "车站 ID", invalid);
                if (!s.code().isEmpty()) checkIdentity(stationCodes, s.code(), s, "车站码", invalid);
            }
            for (var line : s.document.lines) lines.put(line.id(), line.name());
        }
        var kept =
                indexed.stream()
                        .filter(s -> !invalid.contains(s))
                        .sorted(Comparator.comparing(StationSheet::id))
                        .toList();
        var oriented = RouteMileage.orientAll(kept.stream().map(s -> s.document).toList());
        for (int i = 0; i < kept.size(); i++) {
            var raw = kept.get(i);
            var orientedDoc = oriented.documents().get(i);
            for (var route : orientedDoc.routes) {
                var problem = oriented.routeProblems().get(route.id);
                if (problem != null) {
                    var msg = raw.name() + "：" + problem;
                    if (!conflicts.contains(msg)) conflicts.add(msg);
                    sheetErrors
                            .computeIfAbsent(archives.get(raw), k -> new LinkedHashSet<>())
                            .add(msg);
                }
            }
            var sheet = new StationSheet(RouteMileage.projectDirected(orientedDoc, oriented));
            archives.put(sheet, archives.get(raw));
            unique.put(sheet.id(), sheet);
            sheet.document.routes.forEach(r -> visits.add(Visit.inSnapshot(sheet, r)));
        }
        var paths = new HashMap<Visit, List<Leg>>();
        for (var v : visits) {
            var path = pathOf(v.route);
            if (!path.isEmpty()) paths.put(v, path);
        }
        var maps = new LinkedHashMap<StationSheet, SurveyRails>();
        for (var sheet : unique.values()) maps.put(sheet, sheet.map());
        new IntervalInference(maps, paths).apply(this, paths);
        for (var visit : visits) {
            visitIndex.put(new VisitId(visit.sheetId, visit.routeId), visit);
            visitsBySheet.computeIfAbsent(visit.sheetId, k -> new ArrayList<>()).add(visit);
        }
        var neighbours = new HashMap<Visit, Set<Visit>>();
        // Mileage presence belongs to each line in a physically connected part of the
        // survey. Distinct directions still retain independent mileage calculations.
        for (var sheet : unique.values()) {
            var map = maps.get(sheet);
            var parts = map.components();
            record LinePart(UUID line, int component) {}
            var first = new HashMap<LinePart, Visit>();
            for (var member : visitsBySheet.getOrDefault(sheet.id(), List.of())) {
                if (!paths.containsKey(member)) continue;
                var leg = paths.get(member).getFirst();
                var midpoint = map.pointAt(leg.edge(), (leg.from() + leg.to()) / 2);
                if (midpoint == null) continue;
                var part =
                        new LinePart(
                                member.route.service.line(), parts.get(map.rail(midpoint).a()));
                var previous = first.putIfAbsent(part, member);
                if (previous != null) {
                    neighbours.computeIfAbsent(previous, k -> new HashSet<>()).add(member);
                    neighbours.computeIfAbsent(member, k -> new HashSet<>()).add(previous);
                }
            }
        }
        // Cross-line links do not carry calibration, pass numbers or mileage dependencies.
        for (var group : visitsBySheet.values())
            for (var from : group)
                for (var to : group)
                    if (SurveyMainlines.meetsAtCentre(from.sheet.document, from.route, to.route))
                        links.add(new Connection(from, to, List.of(), true));
        var adjacency = new RouteAdjacency(paths);
        for (var v : paths.keySet())
            for (var w : adjacency.candidates(v)) {
                if (v.sheet == w.sheet || !v.route.service.line().equals(w.route.service.line()))
                    continue;
                var a = paths.get(v);
                var b = paths.get(w);
                boolean connects = joins(v, w, a, b);
                if (connects || touches(v, w, a, b)) {
                    neighbours.computeIfAbsent(v, k -> new LinkedHashSet<>()).add(w);
                    neighbours.computeIfAbsent(w, k -> new LinkedHashSet<>()).add(v);
                }
                if (connects
                        && sameLine(v, w)
                        && (w.sheet.isStation() && arrivals.containsKey(v)
                                ? arrivals.get(v).contains(w)
                                : v.route.service.pass() == w.route.service.pass())) {
                    successors.computeIfAbsent(v, k -> new LinkedHashSet<>()).add(w);
                    predecessors.computeIfAbsent(w, k -> new LinkedHashSet<>()).add(v);
                }
            }
        var seen = new HashSet<Visit>();
        for (var v : visits) {
            if (v.sheet.isStation() && paths.containsKey(v)) trace(v);
            if (!paths.containsKey(v) || !seen.add(v)) continue;
            var component = new ArrayList<Visit>();
            component.add(v);
            boolean calibrated = false;
            for (int i = 0; i < component.size(); i++) {
                var member = component.get(i);
                calibrated |= !PaperMileage.calibration(member.route, paths.get(member)).isEmpty();
                for (var next : neighbours.getOrDefault(member, Set.of()))
                    if (seen.add(next)) component.add(next);
            }
            missingMileage |= !calibrated;
            if (!calibrated)
                for (var member : component) {
                    var sheet = member.sheet;
                    sheetErrors
                            .computeIfAbsent(archives.get(sheet), k -> new LinkedHashSet<>())
                            .add(lines.get(member.route.service.line()) + "：本连通段未标定公里标");
                    if (sheet.isStation()) uncalibrated.put(sheet.document.station, sheet);
                }
        }
        var declared = new ArrayList<>(visits);
        var intervalEnds = new HashSet<String>();
        if (!invalid.isEmpty()) {
            for (var sheet : invalid) {
                maps.put(sheet, sheet.map());
                for (var r : sheet.document.routes) declared.add(Visit.inSnapshot(sheet, r));
            }
            for (var sheet : indexed)
                if (!sheet.isStation()) {
                    var map = maps.get(sheet);
                    for (var p : map.boundaries()) intervalEnds.add(p.key());
                }
        }
        joinedBoundaries = SurveyRails.joinedBoundaries(maps.values());
        for (var v : declared) inspect(v, declared, invalid, intervalEnds);
    }

    private void checkIdentity(
            Map<String, StationSheet> known,
            String key,
            StationSheet s,
            String label,
            Set<StationSheet> invalid) {
        var previous = known.putIfAbsent(key, s);
        if (previous == null) return;
        invalid.add(previous);
        invalid.add(s);
        addConflict(label + " 冲突 " + key + " · " + previous.name() + " / " + s.name(), previous, s);
    }

    private static boolean joins(Visit v, Visit w, List<Leg> a, List<Leg> b) {
        if (matches(v.route.end(), w.route.start())
                && (a.getLast().to() > a.getLast().from())
                        == (b.getFirst().to() > b.getFirst().from())) return true;
        double common = overlap(a, b);
        return common > EPS && common < StationSheet.length(b) - EPS;
    }

    private static boolean touches(Visit v, Visit w, List<Leg> a, List<Leg> b) {
        // Opposing journeys can meet tail-to-tail or head-to-head at the same cut.
        return matches(v.route.start(), w.route.start())
                        && (a.getFirst().to() > a.getFirst().from())
                                != (b.getFirst().to() > b.getFirst().from())
                || matches(v.route.end(), w.route.end())
                        && (a.getLast().to() > a.getLast().from())
                                != (b.getLast().to() > b.getLast().from());
    }

    private void trace(Visit origin) {
        var parts = new ArrayList<Visit>();
        var seen = new HashSet<Visit>();
        seen.add(origin);
        var head = origin;
        while (true) {
            var next = successors.getOrDefault(head, Set.of());
            if (next.isEmpty()) return;
            if (next.size() > 1) {
                addConflict(head.name() + "：同一径路有多个接续", head.sheet, origin.sheet);
                return;
            }
            head = next.iterator().next();
            if (head.sheet.isStation()) {
                links.add(new Connection(origin, head, List.copyOf(parts), true));
                return;
            }
            if (!seen.add(head)) return;
            parts.add(head);
        }
    }

    static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }

    static boolean sameLine(Visit a, Visit b) {
        return a.route.service.line().equals(b.route.service.line())
                && a.route.sign() == b.route.sign();
    }

    private void inspect(
            Visit v, List<Visit> declared, Set<StationSheet> invalid, Set<String> intervalEnds) {
        for (var d : v.route.declarations) {
            var dest =
                    declared.stream()
                            .filter(
                                    w ->
                                            w.sheet.isStation()
                                                    && w.sheet.document.station.equals(d.station)
                                                    && sameLine(v, w)
                                                    && w.route.service.pass() == d.remotePass)
                            .findFirst();
            if (dest.isEmpty()) {
                markUnjoined(v, d.local);
                addGap(v.name() + "：对站图或对应径路尚未收入", v.sheet);
                continue;
            }
            var other = dest.get();
            // Excluded copies can still report a genuinely missing interval at their boundary.
            if (invalid.contains(v.sheet) || invalid.contains(other.sheet)) {
                if (!matches(d.local, d.remote) && !intervalEnds.contains(d.local.point.key())) {
                    var reason =
                            v.sheet.name()
                                    + " ↔ "
                                    + other.sheet.name()
                                    + " · "
                                    + lines.get(v.route.service.line())
                                    + " "
                                    + v.route.title()
                                    + "：区间待测";
                    addGap(reason, v.sheet, other.sheet);
                }
                continue;
            }
            String pair = v.sheet.name() + " ↔ " + other.sheet.name();
            var back =
                    other.route.declarations.stream()
                            .filter(b -> matches(b.local, d.remote))
                            .toList();
            if (back.isEmpty()) {
                markUnjoined(v, d.local);
                markUnjoined(other, d.remote);
                addGap(pair + "：对端接续尚未登记", v.sheet, other.sheet);
                continue;
            }
            if (back.size() != 1
                    || back.getFirst().remotePass != v.route.service.pass()
                    || !back.getFirst().station.equals(v.sheet.document.station)
                    || !matches(back.getFirst().remote, d.local)) {
                addConflict(pair + "：两端登记的去向或断面不符", v.sheet, other.sheet);
                continue;
            }
            if (!matches(v.route.end(), d.local)) continue;
            if (!matches(other.route.start(), d.remote)) {
                addConflict(pair + "：接入方向不符", v.sheet, other.sheet);
                continue;
            }
            var measured = links.stream().filter(c -> c.from.equals(v) && c.measured).toList();
            if (measured.isEmpty()) {
                links.add(new Connection(v, other, List.of(), false));
                markUnjoined(v, d.local);
                markUnjoined(other, d.remote);
                addGap(
                        pair
                                + " · "
                                + lines.get(v.route.service.line())
                                + " "
                                + v.route.title()
                                + "：区间待测",
                        v.sheet,
                        other.sheet);
            } else if (measured.stream().noneMatch(c -> c.to.equals(other)))
                addConflict(pair + "：声明与实测径路不符", v.sheet, other.sheet);
        }
    }

    private void markUnjoined(Visit visit, Located pin) {
        if (matches(pin, visit.route.end()) && !successors.containsKey(visit)
                || matches(pin, visit.route.start()) && !predecessors.containsKey(visit))
            missingAtBoundary
                    .computeIfAbsent(pin.point.key(), k -> new HashSet<>())
                    .add(visit.route.service.line());
    }

    void addConflict(String reason, StationSheet... involved) {
        if (!conflicts.contains(reason)) conflicts.add(reason);
        for (var s : involved)
            sheetErrors.computeIfAbsent(archives.get(s), k -> new LinkedHashSet<>()).add(reason);
    }

    private void addGap(String reason, StationSheet... involved) {
        gaps.add(reason);
        for (var s : involved)
            sheetGaps.computeIfAbsent(archives.get(s), k -> new LinkedHashSet<>()).add(reason);
    }

    public static boolean matches(Point a, Point b) {
        return a != null && b != null && a.key().equals(b.key());
    }

    static boolean matches(Located a, Located b) {
        return a != null && b != null && matches(a.point, b.point);
    }

    static boolean matches(Located a, Point b) {
        return a != null && matches(a.point, b);
    }

    static boolean matches(Point a, Located b) {
        return b != null && matches(a, b.point);
    }

    static double overlap(List<Leg> left, List<Leg> right) {
        if (right.isEmpty() || left.isEmpty()) return 0;
        var first = right.getFirst();
        for (int i = 0; i < left.size(); i++) {
            var l = left.get(i);
            if (!SurveyRails.sameDirection(l, first)
                    || first.from() < Math.min(l.from(), l.to()) - EPS
                    || first.from() > Math.max(l.from(), l.to()) + EPS) continue;
            double x = first.from(), y = x, total = 0;
            int a = i, b = 0;
            while (a < left.size() && b < right.size()) {
                var p = left.get(a);
                var q = right.get(b);
                if (!SurveyRails.sameDirection(p, q) || Math.abs(x - y) > EPS) break;
                double sign = Math.signum(p.to() - p.from());
                double step = Math.min(Math.abs(p.to() - x), Math.abs(q.to() - y));
                total += step;
                x += step * sign;
                y += step * sign;
                if (Math.abs(p.to() - x) < EPS && ++a < left.size()) x = left.get(a).from();
                if (Math.abs(q.to() - y) < EPS && ++b < right.size()) y = right.get(b).from();
            }
            if (a == left.size()) return total;
        }
        return 0;
    }

    PaperMileage mileage(VisitId id) {
        var visit = visitIndex.get(id);
        if (visit == null) throw new IllegalArgumentException("Unknown route: " + id);
        return mileage(visit);
    }

    /** Follow uniquely declared predecessors up to the first repeated visit (closed loop). */
    PaperMileage mileage(Visit selected) {
        var result = directMileage(selected);
        selected.sheet.attachReferences(
                result,
                selected.route,
                routes(selected.sheet),
                r -> directMileage(Visit.inSnapshot(selected.sheet, r)));
        return result;
    }

    private PaperMileage directMileage(Visit selected) {
        var canonical = visitIndex.get(new VisitId(selected.sheetId, selected.routeId));
        if (canonical == null || !canonical.route.equals(selected.route)) canonical = selected;
        var parts = new ArrayList<Visit>();
        parts.add(canonical);
        var seen = new HashSet<Visit>();
        seen.add(canonical);
        while (true) {
            var incoming = predecessors.getOrDefault(parts.getFirst(), Set.of());
            if (incoming.size() != 1) break;
            var prior = incoming.iterator().next();
            if (!seen.add(prior)) break;
            parts.addFirst(prior);
        }
        var marks = new ArrayList<PaperMileage.Calibration>();
        double d = 0, origin = 0;
        List<Leg> previousPath = List.of();
        for (var part : parts) {
            var currentPath = StationSheet.pathOf(part.route);
            var axis = PaperMileage.Axis.of(currentPath);
            d -= axis.position(overlap(previousPath, currentPath));
            previousPath = currentPath;
            if (part.equals(canonical)) origin = d;
            int direction = part.route.sign();
            // A new part inherits the reading at its entry, not the predecessor's slope.
            PaperMileage.Calibration prior = null;
            for (var mark : marks)
                if (mark.distance() <= d + EPS
                        && (prior == null || mark.distance() >= prior.distance())) prior = mark;
            if (prior != null) {
                long entry =
                        prior.mm() + prior.direction() * Math.round((d - prior.distance()) * 1000);
                marks.add(new PaperMileage.Calibration(d, entry, direction));
            }
            for (var m : PaperMileage.calibration(part.route, currentPath))
                marks.add(
                        new PaperMileage.Calibration(
                                d + axis.position(m.distance()), m.mm(), direction));
            d += axis.position(axis.length());
        }
        final double shift = origin;
        return new PaperMileage(
                marks.stream()
                        .map(
                                m ->
                                        new PaperMileage.Calibration(
                                                m.distance() - shift, m.mm(), m.direction()))
                        .toList(),
                selected.route.sign(),
                PaperMileage.Axis.of(StationSheet.pathOf(selected.route)));
    }
}
