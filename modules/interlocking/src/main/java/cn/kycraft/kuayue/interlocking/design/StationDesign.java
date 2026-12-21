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
            String side,
            String line,
            String name,
            String service,
            Use use,
            String interval,
            String neighbor,
            String neighborGate,
            String issue) {}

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
        public String area = "";
        public Map<String, Route> routes;
        public final Map<String, Profile> profiles = new LinkedHashMap<>();
        public final Map<String, Use> uses = new LinkedHashMap<>();
        public final Map<String, String> lines = new LinkedHashMap<>(),
                names = new LinkedHashMap<>();
        public final Set<String> singles = new LinkedHashSet<>(),
                safetyTracks = new LinkedHashSet<>();
        public final Map<String, StationDiff.Fact> baseline = new LinkedHashMap<>();

        public Data copy() {
            var d = new Data();
            d.area = area;
            if (routes != null) {
                d.routes = new LinkedHashMap<>();
                routes.forEach((k, v) -> d.routes.put(k, v.copy()));
            }
            d.profiles.putAll(profiles);
            d.uses.putAll(uses);
            d.lines.putAll(lines);
            d.names.putAll(names);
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
                if (sheet.stationId() == null)
                    intervalRoutes.put(sheet.id().toString(), new ArrayList<>(sheet.routes()));
            for (var part : SavedIntervalRoutes.parts(p.sheets))
                if (part.document().stationId() == null)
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
            if (s.stationId() != null) areas.put(id, s.name());
        }
        if (initialize && !areas.containsKey(data.area))
            data.area = areas.keySet().stream().findFirst().orElse("");
        for (String area : areas.keySet()) discover(sheets.get(area));
        flanks = new StationFlanks(p, initialize);
        if (initialize && data.routes == null) {
            data.routes = new LinkedHashMap<>();
            for (var w : p.plan.ways.values())
                if (!w.block() && allowed(w)) data.routes.put(w.id(), flanks.suggest(w));
            data.baseline.putAll(StationDiff.facts(p, this));
        }
    }

    private void discover(SurveyDocument sheet) {
        String area = sheet.id().toString();
        var at = new LinkedHashMap<String, Set<Service>>();
        var sides = new HashMap<String, String>();
        StationCoordinates axis;
        try {
            axis = new StationCoordinates(sheet, p.plan, p.edits.names, p.edits.paired);
        } catch (IllegalArgumentException ex) {
            axis = null;
        }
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
            sides.put(
                    id,
                    axis == null
                            ? gate.number()
                            : axis.u(gate.point().xyz()) > axis.center() ? "东端" : "西端");
        }
        for (var e : at.entrySet()) {
            String id = e.getKey(), side = sides.get(id);
            var lines = e.getValue().stream().map(Service::line).distinct().toList();
            String line = lines.size() == 1 ? lines.getFirst().toString() : "";
            String name =
                    sheet.lines().stream()
                            .filter(l -> l.id().toString().equals(line))
                            .map(SurveyDocument.Line::name)
                            .findFirst()
                            .orElse("");
            var s = e.getValue().size() == 1 ? e.getValue().iterator().next() : null;
            Use use = Use.UNKNOWN;
            if (s != null) use = s.incoming ? Use.IN : Use.OUT;
            else if (!line.isEmpty()
                    && e.getValue().stream().map(Service::incoming).distinct().count() == 2)
                use = Use.BOTH;
            var intervals = intervals(id);
            var neighbors = new LinkedHashSet<RemoteEnd>();
            for (var interval : intervals)
                follow(interval, id, !p.plan.signals.get(id).forward(), area, neighbors, new HashSet<>());
            String problem =
                    intervals.size() > 1 || neighbors.size() > 1
                            ? "区间衔接不唯一"
                            : lines.size() > 1 ? "多条正线共用站口" : "";
            if (intervals.size() == 1 && !line.isEmpty()) {
                var interval = sheets.get(intervals.getFirst());
                if (!interval.lines().isEmpty()
                        && interval.lines().stream()
                                .noneMatch(l -> l.id().toString().equals(line))) {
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
                            side,
                            line,
                            name,
                            s == null ? "" : s.up ? "上行" : "下行",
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
                .filter(a -> sheets.get(a).stationId() == null)
                .toList();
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
            for (String next : e.getValue()) {
                if (next.equals(home) || next.equals(interval)) continue;
                var sheet = sheets.get(next);
                var point = p.plan.boundaryPoint(e.getKey(), next);
                if (point == null || sheet.map().rails.stream().noneMatch(rail ->
                        rail.edge().equals(point.edge()) && Math.abs(
                            (last.to() > last.from() ? rail.lo() : rail.hi()) - point.at()) < SurveyRails.EPS)) continue;
                var gate = p.plan.signals.get(e.getKey());
                if (sheet.stationId() != null) {
                    if (gate != null && gate.entry())
                        neighbors.add(new RemoteEnd(next, e.getKey()));
                } else if (gate == null || gate.division()) {
                    follow(next, e.getKey(), last.to() > last.from(), home, neighbors, seen);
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
        return data.lines.getOrDefault(id, e.line.isBlank() ? id : e.line);
    }

    public String title(String id) {
        var e = ends.get(id);
        return data.names.getOrDefault(
                line(id), e.name.isBlank() ? p.plan.signals.get(id).number() + " 方向" : e.name);
    }

    public List<String> peers(String id) {
        var e = ends.get(id);
        return ends.keySet().stream()
                .filter(
                        k ->
                                ends.get(k).area.equals(e.area)
                                        && ends.get(k).side.equals(e.side)
                                        && line(id).equals(line(k)))
                .toList();
    }

    public Use use(String id) {
        return data.uses.getOrDefault(id, ends.get(id).use);
    }

    public Profile profile(String gate) {
        if (data.profiles.containsKey(gate)) return data.profiles.get(gate);
        var values =
                peers(gate).stream()
                        .map(data.profiles::get)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList();
        return values.size() == 1 ? values.getFirst() : Profile.EMPTY;
    }

    public void configure(String id, Profile profile) {
        for (String peer : peers(id)) data.profiles.put(peer, profile);
    }

    public String problem(String id) {
        var e = ends.get(id);
        if (!e.issue.isEmpty() && (!data.lines.containsKey(id) || e.issue.startsWith("区间")))
            return e.issue;
        if (profile(id).block == Block.UNKNOWN) return "请选择闭塞制式";
        if (use(id) == Use.UNKNOWN) return "请指定本站接发方向";
        if (peers(id).stream().anyMatch(k -> !profile(k).equals(profile(id))))
            return "同线站端的制式或反向条件冲突";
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
