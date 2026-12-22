package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Way;

import java.util.*;

/** Authoring records live in Edits. The survey remains usable even without a neighbouring sheet. */
public final class StationDesign {
    public enum Block {
        UNKNOWN("未指定闭塞制式"),
        SEMI("半自动闭塞"),
        STATION("自动站间闭塞"),
        THREE("三显示自动闭塞"),
        FOUR("四显示自动闭塞");
        public final String title;

        Block(String title) {
            this.title = title;
        }

        public boolean automatic() {
            return this == THREE || this == FOUR;
        }
    }

    public enum Use {
        UNKNOWN("未定行别"),
        BOTH("单线双向"),
        IN("正向接车"),
        OUT("正向发车");
        public final String title;

        Use(String title) {
            this.title = title;
        }
    }

    public record Profile(Block block, boolean reverse, boolean minor) {
        public static final Profile EMPTY = new Profile(Block.UNKNOWN, false, false);
    }

    public record End(
            String gate,
            String area,
            String lineId,
            String lineName,
            UUID approvalId,
            String directionName,
            String receivingBand,
            String departingBand,
            Use use,
            String interval,
            String neighbor,
            String neighborGate,
            String issue) {}

    public record DirectionGroup(UUID key, String name, List<End> ends) {}

    private record RemoteEnd(String station, String gate) {}

    public record Route(Map<String, Boolean> guards, Map<String, Boolean> followers) {
        public Route() {
            this(new LinkedHashMap<>(), new LinkedHashMap<>());
        }

        public Route copy() {
            return new Route(new LinkedHashMap<>(guards), new LinkedHashMap<>(followers));
        }
    }

    public static final class Data {
        public final List<UUID> managedAreas = new ArrayList<>();
        public Map<String, Route> routes;
        public final Map<String, Profile> profiles = new LinkedHashMap<>();
        public final Map<String, Use> uses = new LinkedHashMap<>();
        public final Map<String, String> lines = new LinkedHashMap<>(),
                names = new LinkedHashMap<>(),
                axleCounters = new LinkedHashMap<>();
        public final Set<String> singles = new LinkedHashSet<>(),
                safetyTracks = new LinkedHashSet<>();
        public final Map<String, StationDiff.Fact> baseline = new LinkedHashMap<>();

        public Data copy() {
            var d = new Data();
            d.managedAreas.addAll(managedAreas);
            if (routes != null) {
                d.routes = new LinkedHashMap<>();
                routes.forEach((k, v) -> d.routes.put(k, v.copy()));
            }
            d.profiles.putAll(profiles);
            d.uses.putAll(uses);
            d.lines.putAll(lines);
            d.names.putAll(names);
            d.axleCounters.putAll(axleCounters);
            d.singles.addAll(singles);
            d.safetyTracks.addAll(safetyTracks);
            d.baseline.putAll(baseline);
            return d;
        }
    }

    public final Data data;
    public final Map<String, End> ends = new LinkedHashMap<>();
    public final Map<String, String> areas = new LinkedHashMap<>();
    public final Map<String, String> stockUse = new LinkedHashMap<>();
    private final Map<String, SurveyDocument> sheets = new LinkedHashMap<>();
    private final InterlockingProject p;
    public final StationFlanks flanks;
    private final Map<String, String> blockBands = new HashMap<>();

    private Map<String, List<SurveyDocument.Route>> intervalRoutes;

    /** Use the same saved path resolution as LKJ compilation, including interval-only sheets. */
    public String blockBand(Way way) {
        if (!way.block()) return "";
        if (intervalRoutes == null) {
            intervalRoutes = new HashMap<>();
            for (var sheet : sheets.values())
                if (p.plan.areaKinds.get(sheet.id().toString()) == InterlockingPlan.AreaKind.INTERVAL)
                    intervalRoutes.put(sheet.id().toString(), new ArrayList<>(sheet.routes()));
            for (var part : SavedIntervalRoutes.parts(p.sheets))
                if (p.plan.areaKinds.get(part.sheetId().toString())
                        == InterlockingPlan.AreaKind.INTERVAL)
                    intervalRoutes.get(part.sheetId().toString()).add(part.source());
        }
        return blockBands.computeIfAbsent(way.id(), k -> {
            var path = p.plan.blockPath(way.id());
            Set<RouteService> common = null;
            for (int i = 0; i < path.size(); i++) {
                var area = p.plan.spans.get(way.spans().get(i)).area();
                var leg = path.get(i);
                var services = new HashSet<RouteService>();
                for (var r : intervalRoutes.getOrDefault(area, List.of())) {
                    if (r.pending() || r.editing()) continue;
                    if (r.path().stream().anyMatch(l -> l.edge().equals(leg.edge())
                            && (l.to() > l.from()) == (leg.to() > leg.from())
                            && Math.max(l.from(), l.to()) > Math.min(leg.from(), leg.to()) + SurveyRails.EPS
                            && Math.min(l.from(), l.to()) < Math.max(leg.from(), leg.to()) - SurveyRails.EPS))
                        services.add(r.service());
                }
                if (common == null) common = services;
                else common.retainAll(services);
                if (common.isEmpty()) return "";
            }
            if (common == null || common.stream().map(RouteService::up).distinct().count() != 1) return "";
            return common.iterator().next().up() ? "上行" : "下行";
        });
    }

    private record Service(UUID line, boolean up, boolean incoming) {}

    public StationDesign(InterlockingProject p) {
        this(p, false);
    }

    StationDesign(InterlockingProject p, boolean initialize) {
        this.p = p;
        data = p.edits.station;
        if (!initialize && data.routes == null)
            throw new IllegalStateException("Station source must be initialized before derivation");
        for (var s : p.sheets) {
            String id = s.id().toString();
            sheets.put(id, s);
            if (p.plan.areaKinds.get(id) == InterlockingPlan.AreaKind.STATION)
                areas.put(id, s.name());
        }
        if (initialize) {
            var valid = new HashSet<UUID>();
            for (var s : p.sheets) if (s.id() != null) valid.add(s.id());
            data.managedAreas.removeIf(id -> !valid.contains(id));
            if (data.managedAreas.isEmpty()) {
                var first =
                        areas.keySet().stream()
                                .findFirst()
                                .or(() -> sheets.keySet().stream().findFirst());
                first.ifPresent(id -> data.managedAreas.add(UUID.fromString(id)));
            }
        }
        for (String area : areas.keySet()) discover(sheets.get(area));
        flanks = new StationFlanks(p, initialize);
        if (initialize && data.routes == null) {
            data.routes = new LinkedHashMap<>();
            for (var w : p.plan.ways.values())
                if (!w.block()
                        && p.plan.managedAreas.contains(w.area())
                        && allowed(w))
                    data.routes.put(w.id(), flanks.suggest(w));
            data.baseline.putAll(StationDiff.facts(p, this));
        }
    }

    public boolean manages(String area) {
        return data.managedAreas.stream().anyMatch(id -> id.toString().equals(area));
    }

    public List<String> managedStationAreas() {
        return data.managedAreas.stream()
                .map(UUID::toString)
                .filter(areas::containsKey)
                .toList();
    }

    public List<DirectionGroup> directionGroups() {
        var groups = new LinkedHashMap<String, List<End>>();
        var keys = new LinkedHashMap<String, UUID>();
        var names = new LinkedHashMap<String, String>();
        for (var e : ends.values()) {
            UUID key = directionKey(e);
            String bucket = e.area() + "/" + key;
            groups.computeIfAbsent(bucket, k -> new ArrayList<>()).add(e);
            keys.putIfAbsent(bucket, key);
            names.putIfAbsent(bucket, title(e.gate()));
        }
        var result = new ArrayList<DirectionGroup>(groups.size());
        groups.forEach(
                (bucket, list) ->
                        result.add(
                                new DirectionGroup(
                                        keys.get(bucket), names.get(bucket), List.copyOf(list))));
        return List.copyOf(result);
    }

    private UUID directionKey(End e) {
        if (data.lines.containsKey(e.gate())) return parseUuid(data.lines.get(e.gate()), e.gate());
        if (e.approvalId() != null) return e.approvalId();
        return parseUuid(line(e.gate()), e.gate());
    }

    private static UUID parseUuid(String value, String fallback) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return UUID.fromString(InterlockingPlan.key(fallback));
        }
    }

    private void discover(SurveyDocument sheet) {
        String area = sheet.id().toString();
        var at = new LinkedHashMap<String, Set<Service>>();
        var routes = sheet.routes();
        for (var stock : sheet.stocks()) {
            if (stock.pending() || stock.point() == null) continue;
            var services = new LinkedHashSet<String>();
            for (var r : routes) {
                if (r.pending()
                        || r.editing()
                        || r.automatic()
                        || r.path().stream().noneMatch(part -> part.contains(stock.point())))
                    continue;
                var line =
                        sheet.lines().stream()
                                .filter(l -> l.id().equals(r.service().line()))
                                .map(SurveyDocument.Line::name)
                                .findFirst()
                                .orElse("");
                services.add(line + (r.service().up() ? "上行" : "下行"));
            }
            stockUse.put(
                    InterlockingPlan.key(area + "/stock/" + stock.id()),
                    services.isEmpty() ? "未登记正线" : "正线 · " + String.join("、", services));
        }
        for (var entry : p.plan.boundaries.entrySet()) {
            String id = entry.getKey();
            var gate = p.plan.signals.get(id);
            if (!entry.getValue().contains(area) || gate == null || !gate.entry()) continue;
            var services = new LinkedHashSet<Service>();
            for (var r : routes) {
                if (r.pending()
                        || r.editing()
                        || r.automatic()
                        || r.path().isEmpty()
                        || r.startPoint() == null
                        || r.endPoint() == null) continue;
                var s = r.service();
                if (PaperNetwork.matches(gate.point(), r.startPoint()))
                    services.add(new Service(s.line(), s.up(), true));
                if (PaperNetwork.matches(gate.point(), r.endPoint()))
                    services.add(new Service(s.line(), s.up(), false));
            }
            at.put(id, services);
        }
        for (var e : at.entrySet()) {
            String id = e.getKey();
            var lines = e.getValue().stream().map(Service::line).distinct().toList();
            String lineId = lines.size() == 1 ? lines.getFirst().toString() : "";
            var lineObj =
                    sheet.lines().stream()
                            .filter(l -> l.id().toString().equals(lineId))
                            .findFirst()
                            .orElse(null);
            String lineName = lineObj == null ? "" : lineObj.name();
            UUID approvalId = lineObj == null ? null : lineObj.approvalId();
            String directionName = lineObj == null ? "" : lineObj.directionName();
            var s = e.getValue().size() == 1 ? e.getValue().iterator().next() : null;
            Use use = Use.UNKNOWN;
            if (s != null) use = s.incoming ? Use.IN : Use.OUT;
            else if (!lineId.isEmpty()
                    && e.getValue().stream().map(Service::incoming).distinct().count() == 2)
                use = Use.BOTH;
            var incomingBands =
                    e.getValue().stream()
                            .filter(Service::incoming)
                            .map(sv -> sv.up ? "上行" : "下行")
                            .distinct()
                            .toList();
            String receivingBand = "";
            if (incomingBands.size() == 1) {
                receivingBand = incomingBands.getFirst();
            } else if (incomingBands.isEmpty()) {
                var outgoingBands =
                        e.getValue().stream()
                                .filter(sv -> !sv.incoming)
                                .map(sv -> sv.up ? "下行" : "上行")
                                .distinct()
                                .toList();
                if (outgoingBands.size() == 1) receivingBand = outgoingBands.getFirst();
            }
            var outgoingBands =
                    e.getValue().stream()
                            .filter(sv -> !sv.incoming)
                            .map(sv -> sv.up ? "上行" : "下行")
                            .distinct()
                            .toList();
            String departingBand = outgoingBands.size() == 1 ? outgoingBands.getFirst() : "";
            var intervals = intervals(id);
            var neighbors = new LinkedHashSet<RemoteEnd>();
            for (var interval : intervals) {
                var entryPoint = p.plan.boundaryPoint(id, interval);
                var exitDir = p.plan.directions.get(id).scale(-1);
                boolean positive =
                        outgoingPositive(
                                sheets.get(interval).map(),
                                entryPoint,
                                p.plan.signals.get(id).point().edge(),
                                !p.plan.signals.get(id).forward(),
                                exitDir);
                follow(interval, id, positive, area, neighbors, new HashSet<>());
            }
            String problem =
                    intervals.size() > 1 || neighbors.size() > 1
                            ? "区间衔接不唯一"
                            : lines.size() > 1 ? "多条正线共用站口" : "";
            if (intervals.size() == 1 && !lineId.isEmpty()) {
                var interval = sheets.get(intervals.getFirst());
                if (!interval.lines().isEmpty()
                        && interval.lines().stream()
                                .noneMatch(l -> l.id().toString().equals(lineId))) {
                    problem = "区间线路与本站不一致 · " + interval.name();
                    neighbors.clear();
                }
            }
            var remote = neighbors.size() == 1 ? neighbors.iterator().next() : null;
            ends.put(
                    id,
                    new End(
                            id,
                            area,
                            lineId,
                            lineName,
                            approvalId,
                            directionName,
                            receivingBand,
                            departingBand,
                            use,
                            intervals.size() == 1 ? intervals.getFirst() : "",
                            remote == null ? "" : remote.station(),
                            remote == null ? "" : remote.gate(),
                            problem));
        }
    }

    private List<String> intervals(String gate) {
        return p.plan.boundaries.getOrDefault(gate, List.of()).stream()
                .distinct()
                .filter(a -> p.plan.areaKinds.get(a) == InterlockingPlan.AreaKind.INTERVAL)
                .toList();
    }

    private static net.minecraft.world.phys.Vec3 railDirection(
            SurveyRails.Rail rail, double at, boolean positive) {
        double other =
                positive ? Math.min(rail.hi(), at + 0.1) : Math.max(rail.lo(), at - 0.1);
        var delta = rail.xyz(other).subtract(rail.xyz(at));
        return delta.lengthSqr() > SurveyRails.EPS ? delta.normalize() : delta;
    }

    private static boolean outgoingPositive(
            SurveyRails map,
            SurveyRails.Point point,
            String fromEdge,
            boolean sameEdgePositive,
            net.minecraft.world.phys.Vec3 heading) {
        if (point == null || point.edge().equals(fromEdge)) return sameEdgePositive;
        Boolean match = findOutgoingPositive(map, point, fromEdge, sameEdgePositive, heading);
        return match != null ? match : sameEdgePositive;
    }

    private static Boolean findOutgoingPositive(
            SurveyRails map,
            SurveyRails.Point point,
            String fromEdge,
            boolean sameEdgePositive,
            net.minecraft.world.phys.Vec3 heading) {
        if (point == null) return null;
        if (point.edge().equals(fromEdge)) {
            boolean matches =
                    map.rails.stream()
                            .anyMatch(
                                    rail ->
                                            rail.edge().equals(point.edge())
                                                    && Math.abs(
                                                                    (sameEdgePositive
                                                                                    ? rail.lo()
                                                                                    : rail.hi())
                                                                            - point.at())
                                                            < SurveyRails.EPS);
            return matches ? sameEdgePositive : null;
        }
        if (heading.lengthSqr() <= SurveyRails.EPS) return null;
        Boolean best = null;
        double bestDot = 0;
        for (var rail : map.rails) {
            if (!rail.edge().equals(point.edge())) continue;
            for (boolean positive : List.of(true, false)) {
                double end = positive ? rail.lo() : rail.hi();
                if (Math.abs(end - point.at()) >= SurveyRails.EPS) continue;
                double dot = heading.dot(railDirection(rail, point.at(), positive));
                if (dot > bestDot) {
                    bestDot = dot;
                    best = positive;
                }
            }
        }
        return best;
    }

    private static net.minecraft.world.phys.Vec3 legDirection(
            SurveyRails map, SurveyRails.Leg leg) {
        double lo = Math.min(leg.from(), leg.to()), hi = Math.max(leg.from(), leg.to());
        for (var rail : map.rails) {
            if (!rail.edge().equals(leg.edge())
                    || lo < rail.lo() - SurveyRails.EPS
                    || hi > rail.hi() + SurveyRails.EPS) continue;
            boolean positive = leg.to() > leg.from();
            double prev =
                    positive
                            ? Math.max(lo, leg.to() - 0.1)
                            : Math.min(hi, leg.to() + 0.1);
            var delta = rail.xyz(leg.to()).subtract(rail.xyz(prev));
            return delta.lengthSqr() > SurveyRails.EPS ? delta.normalize() : delta;
        }
        return net.minecraft.world.phys.Vec3.ZERO;
    }

    private void follow(
            String interval,
            String incoming,
            boolean positive,
            String home,
            Set<RemoteEnd> neighbors,
            Set<String> seen) {
        if (!seen.add(interval + "/" + incoming + "/" + positive)) return;
        for (var e : p.plan.boundaries.entrySet()) {
            if (!e.getValue().contains(interval) || e.getKey().equals(incoming)) continue;
            // An interval sheet may contain parallel but disconnected lines.
            var a = p.plan.boundaryPoint(incoming, interval);
            var b = p.plan.boundaryPoint(e.getKey(), interval);
            var map = sheets.get(interval).map();
            var path = map.betweenBoundaries(a, b, positive);
            if (path.isEmpty()) continue;
            var last = path.getLast();
            boolean lastPositive = last.to() > last.from();
            var heading = legDirection(map, last);
            for (String next : e.getValue()) {
                if (next.equals(home) || next.equals(interval)) continue;
                var sheet = sheets.get(next);
                var point = p.plan.boundaryPoint(e.getKey(), next);
                Boolean nextPositive =
                        findOutgoingPositive(
                                sheet.map(), point, last.edge(), lastPositive, heading);
                if (nextPositive == null) continue;
                var gate = p.plan.signals.get(e.getKey());
                if (p.plan.areaKinds.get(next) == InterlockingPlan.AreaKind.STATION) {
                    if (gate != null && gate.entry())
                        neighbors.add(new RemoteEnd(next, e.getKey()));
                } else if (gate == null || gate.division()) {
                    follow(next, e.getKey(), nextPositive, home, neighbors, seen);
                }
            }
        }
    }

    /** Bind by surveyed section boundaries, including stocks split by an internal joint. */
    public List<String> stockSignals(String stock) {
        var tracks = p.plan.members.getOrDefault(stock, List.of());
        return p.plan.of(Kind.SIGNAL).stream()
                .filter(k -> p.plan.signals.get(k).kind() == SurveyRails.SignalKind.EXIT)
                .filter(
                        k ->
                                p.bus.topology.legs(p.plan.sites.get(k)).values().stream()
                                        .anyMatch(
                                                l ->
                                                        tracks.contains(
                                                                p.plan.spans
                                                                        .get(l.span())
                                                                        .track())))
                .toList();
    }

    // Departure paths start beyond the stock and need not list its track circuits.
    public List<Way> stockRoutes(String stock) {
        var signals = stockSignals(stock);
        var tracks = p.plan.members.getOrDefault(stock, List.of());
        return p.enabledRoutes.stream()
                .map(p.plan.ways::get)
                .filter(
                        w ->
                                signals.contains(w.from())
                                        || signals.contains(w.to())
                                        || !Collections.disjoint(tracks, w.tracks()))
                .toList();
    }

    public String line(String id) {
        var e = ends.get(id);
        return data.lines.getOrDefault(id, e.lineId.isBlank() ? id : e.lineId);
    }

    public String title(String id) {
        var e = ends.get(id);
        String fallback =
                !e.directionName.isBlank()
                        ? e.directionName
                        : !e.lineName.isBlank()
                                ? e.lineName
                                : p.plan.signals.get(id).number() + " 方向";
        return data.names.getOrDefault(line(id), fallback);
    }

    public List<String> peers(String id) {
        return List.of(id);
    }

    public Use use(String id) {
        return data.uses.getOrDefault(id, ends.get(id).use);
    }

    public Profile profile(String gate) {
        return data.profiles.getOrDefault(gate, Profile.EMPTY);
    }

    public void configure(String id, Profile profile) {
        data.profiles.put(id, profile);
    }

    public void configureGroup(DirectionGroup group, Profile profile) {
        for (var e : group.ends()) data.profiles.put(e.gate(), profile);
    }

    public List<String> axleCandidates(String gate) {
        var e = ends.get(gate);
        var signal = p.plan.signals.get(gate);
        if (e == null || signal == null) return List.of();
        var allowedAreas = new LinkedHashSet<String>();
        if (manages(e.area())) allowedAreas.add(e.area());
        if (!e.interval().isBlank() && manages(e.interval())) allowedAreas.add(e.interval());
        var walkedRails = new LinkedHashSet<SurveyRails.Rail>();
        var dir = p.plan.directions.get(gate);
        var outward = dir == null ? null : dir.scale(-1);
        for (var doc : p.sheets) {
            var map = doc.map();
            if (!allowedAreas.contains(doc.id().toString()) || map == null) continue;
            var start = map.rail(signal.point());
            if (start == null) continue;
            // Collect rails outward from the entry signal without crossing turnouts or other signals.
            var visited = new HashSet<String>();
            var queue = new ArrayDeque<SurveyRails.Rail>();
            var startVertex = start.vertex(signal.point().at());
            for (var r : map.rails) {
                boolean touches = r.a().equals(startVertex) || r.b().equals(startVertex)
                        || (r.edge().equals(signal.point().edge())
                                && signal.point().at() >= r.lo() - SurveyRails.EPS
                                && signal.point().at() <= r.hi() + SurveyRails.EPS);
                if (!touches) continue;
                var dVec = r.xyz(r.hi()).subtract(r.xyz(r.lo()));
                if (outward != null
                        && r.edge().equals(signal.point().edge())
                        && dVec.lengthSqr() > 1e-9) {
                    boolean incOutward = dVec.dot(outward) > 0;
                    if (incOutward && signal.point().at() >= r.hi() - SurveyRails.EPS) continue;
                    if (!incOutward && signal.point().at() <= r.lo() + SurveyRails.EPS) continue;
                }
                if (visited.add(r.edge() + "/" + r.lo() + "/" + r.hi())) {
                    walkedRails.add(r);
                    queue.add(r);
                }
            }
            while (!queue.isEmpty()) {
                var r = queue.removeFirst();
                for (var vertex : List.of(r.a(), r.b())) {
                    long deg =
                            map.rails.stream()
                                    .filter(x -> x.a().equals(vertex) || x.b().equals(vertex))
                                    .count();
                    if (deg != 2) continue;
                    boolean blockedBySignal =
                            map.gates.stream()
                                    .anyMatch(
                                            g ->
                                                    (g.entry() || g.exit())
                                                            && !g.point().key().equals(signal.point().key())
                                                            && (g.point().edge().equals(r.edge())
                                                                    && vertex.equals(
                                                                            r.vertex(
                                                                                    g.point()
                                                                                            .at()))));
                    if (blockedBySignal) continue;
                    for (var next : map.rails) {
                        if (next == r || !(next.a().equals(vertex) || next.b().equals(vertex)))
                            continue;
                        if (next.edge().equals(signal.point().edge())
                                && signal.point().at() >= next.lo() - SurveyRails.EPS
                                && signal.point().at() <= next.hi() + SurveyRails.EPS) continue;
                        if (outward != null) {
                            var mid = next.xyz((next.lo() + next.hi()) * 0.5);
                            if (mid.subtract(signal.point().xyz()).dot(outward) < -0.5) continue;
                        }
                        if (visited.add(next.edge() + "/" + next.lo() + "/" + next.hi())) {
                            walkedRails.add(next);
                            queue.add(next);
                        }
                    }
                }
            }
        }
        var candidates = new ArrayList<String>();
        for (var entry : p.plan.axlePoints.entrySet()) {
            String id = entry.getKey();
            var dev = p.plan.devices.get(id);
            if (dev == null || !allowedAreas.contains(dev.area())) continue;
            var pt = entry.getValue().point();
            boolean near = pt.xyz().distanceToSqr(signal.point().xyz()) <= 2.25;
            boolean onApproach =
                    walkedRails.stream()
                            .anyMatch(
                                    r -> {
                                        if (!r.edge().equals(pt.edge())
                                                || pt.at() < r.lo() - SurveyRails.EPS
                                                || pt.at() > r.hi() + SurveyRails.EPS)
                                            return false;
                                        if (outward != null && r.edge().equals(signal.point().edge()))
                                            return pt.xyz()
                                                            .subtract(signal.point().xyz())
                                                            .dot(outward)
                                                    >= -1.5;
                                        return true;
                                    });
            if (near || onApproach) candidates.add(id);
        }
        candidates.sort(
                Comparator.comparingDouble(
                                (String id) ->
                                        p.plan.devices
                                                .get(id)
                                                .point()
                                                .distanceToSqr(signal.point().xyz()))
                        .thenComparing(Comparator.naturalOrder()));
        return List.copyOf(candidates);
    }

    public String axleCounter(String gate) {
        var candidates = axleCandidates(gate);
        if (candidates.size() == 1) return candidates.getFirst();
        String chosen = data.axleCounters.getOrDefault(gate, "");
        return candidates.contains(chosen) ? chosen : "";
    }

    public boolean axleIntoIntervalPositive(String gate, String axleDeviceId) {
        var ap = p.plan.axlePoints.get(axleDeviceId);
        var tangent = p.plan.axleTangents.get(axleDeviceId);
        var dir = p.plan.directions.get(gate);
        if (ap == null || tangent == null || dir == null) return true;
        boolean increasingIsOutward = tangent.dot(dir.scale(-1)) > 0;
        return ap.forward() == increasingIsOutward;
    }

    public String axleProblem(String gate) {
        if (profile(gate).block() != Block.STATION) return "";
        var candidates = axleCandidates(gate);
        if (candidates.isEmpty()) return p.name(gate) + " 未检测到计轴器，请在现场安装后重新测绘";
        if (candidates.size() > 1 && axleCounter(gate).isEmpty())
            return p.name(gate) + " 存在多台计轴器，请在站场设计中选择";
        return "";
    }

    public String problem(String id) {
        var e = ends.get(id);
        if (!e.issue.isEmpty() && (!data.lines.containsKey(id) || e.issue.startsWith("区间")))
            return e.issue;
        if (profile(id).block == Block.UNKNOWN) return "请选择闭塞制式";
        if (use(id) == Use.UNKNOWN) return "请指定本站接发方向";
        var axle = axleProblem(id);
        if (!axle.isEmpty()) return axle;
        return "";
    }

    String blockedEnd(Way way) {
        if (way.block()) return "";
        if (ends.containsKey(way.from())
                && profile(way.from()).block != Block.UNKNOWN
                && use(way.from()) == Use.OUT
                && !profile(way.from()).reverse) return way.from();
        if (ends.containsKey(way.to())
                && profile(way.to()).block != Block.UNKNOWN
                && use(way.to()) == Use.IN
                && !profile(way.to()).reverse) return way.to();
        return "";
    }

    public boolean allowed(Way way) {
        return blockedEnd(way).isEmpty();
    }

    public void add(String id) {
        var w = p.plan.ways.get(id);
        if (w == null || w.block()) throw new IllegalArgumentException("请选择站内路径");
        if (!allowed(w)) throw new IllegalArgumentException("该方向未允许反向运行");
        data.routes.computeIfAbsent(id, k -> flanks.suggest(w));
    }

    public void delete(String id) {
        data.routes.remove(id);
        p.edits.groups.values().stream()
                .filter(g -> g.kind() == Kind.ROUTES)
                .forEach(g -> g.members().remove(id));
        p.edits.enemies.removeIf(pair -> pair.startsWith(id + "/") || pair.endsWith("/" + id));
        p.edits.basic.values().removeIf(id::equals);
    }

    public String pairConflict(Way way) {
        var required = required(way);
        for (var e : required.entrySet()) {
            var peer = p.edits.paired.get(e.getKey());
            if (peer != null && !e.getValue().equals(required.get(peer)))
                return p.name(e.getKey()) + " 与 " + p.name(peer) + " 双动要求相反";
        }
        return "";
    }

    public Map<String, Boolean> required(Way way) {
        return required(way, data.routes.get(way.id()));
    }

    public Map<String, Boolean> required(Way way, Route r) {
        Map<String, Boolean> map = new LinkedHashMap<>();
        way.points().forEach((k, v) -> map.put(k, !p.normal(k).equals(v)));

        if (r != null) {
            map.putAll(r.guards);
            map.putAll(r.followers);
        }
        for (var entry : List.copyOf(map.entrySet())) {
            String other = p.edits.paired.get(entry.getKey());
            if (other != null) map.putIfAbsent(other, entry.getValue());
        }
        return map;
    }
}
