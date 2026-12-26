package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Way;

import java.util.*;

/** Authoring records live in Edits. The survey remains usable even without a neighbouring sheet. */
public final class StationDesign {
    public enum BlockEquipment {
        UNKNOWN("未指定制式"),
        D64("64D"),
        F64("64F"),
        AUTO_THREE("三显示自动闭塞"),
        AUTO_FOUR("四显示自动闭塞");
        public final String title;

        BlockEquipment(String title) {
            this.title = title;
        }

        public boolean automatic() {
            return this == AUTO_THREE || this == AUTO_FOUR;
        }
    }
    public enum Use {
        UNKNOWN("未定行别"),
        BOTH("双向"),
        IN("正向接车"),
        OUT("正向发车");
        public final String title;

        Use(String title) {
            this.title = title;
        }
    }

    public enum LineLayout {
        UNKNOWN("未选线数"),
        SINGLE("单线"),
        DOUBLE("复线");
        public final String title;

        LineLayout(String title) {
            this.title = title;
        }
    }

    public enum Detection {
        NONE("无独立检查"),
        AXLE_COUNTER("计轴"),
        TRACK_CIRCUIT("轨道电路");
        public final String title;

        Detection(String title) {
            this.title = title;
        }
    }

    public enum BlockMode {
        SEMI_AUTOMATIC("半自动"),
        SEMI_AUTO_RELEASE("人工办理、自动到达复原"),
        AUTO_INTERSTATION("自动站间闭塞"),
        AUTOMATIC("自动闭塞");
        public final String title;

        BlockMode(String title) {
            this.title = title;
        }
    }

    public record Profile(
            LineLayout layout,
            Use use,
            BlockEquipment equipment,
            Detection detection,
            BlockMode mode,
            boolean reverse,
            boolean minor) {
        public Profile {
            Objects.requireNonNull(layout);
            Objects.requireNonNull(use);
            Objects.requireNonNull(equipment);
            Objects.requireNonNull(detection);
            Objects.requireNonNull(mode);
        }

        public static final Profile EMPTY =
                new Profile(
                        LineLayout.UNKNOWN,
                        Use.UNKNOWN,
                        BlockEquipment.UNKNOWN,
                        Detection.NONE,
                        BlockMode.SEMI_AUTOMATIC,
                        false,
                        false);

        public boolean axle() {
            return detection == Detection.AXLE_COUNTER;
        }

        public boolean outside() {
            return equipment == BlockEquipment.D64 || equipment == BlockEquipment.F64;
        }

        /** A reversible automatic line needs a shared direction circuit. */
        public boolean directionCircuit() {
            return equipment.automatic() && (reverse || use == Use.BOTH);
        }

        /** The normal receiving end of a double track line must first allow reversal. */
        public boolean reverseDeparture() {
            return directionCircuit() && layout == LineLayout.DOUBLE && use == Use.IN;
        }

        public boolean automaticRequest() {
            return mode == BlockMode.AUTO_INTERSTATION;
        }

        public Profile withLayout(LineLayout v) {
            return new Profile(v, use, equipment, detection, mode, reverse, minor);
        }

        public Profile withUse(Use v) {
            return new Profile(layout, v, equipment, detection, mode, reverse, minor);
        }

        public String problem() {
            if (equipment == BlockEquipment.UNKNOWN) return "请选择闭塞制式";
            if (layout == LineLayout.UNKNOWN) return "请选择单线或复线";
            if (use == Use.UNKNOWN) return "请指定本站接发方向";
            if (equipment.automatic())
                return detection == Detection.TRACK_CIRCUIT && mode == BlockMode.AUTOMATIC
                        ? ""
                        : "自动闭塞需轨道电路和自动闭塞办理";
            if (detection == Detection.TRACK_CIRCUIT) return "64 系列请选无独立检查或计轴";
            if (equipment == BlockEquipment.F64) {
                if (layout != LineLayout.DOUBLE || use == Use.BOTH || reverse)
                    return "64F 仅支持复线正向分工";
                return mode == BlockMode.SEMI_AUTOMATIC ? "" : "64F 只支持人工办理，计轴仅监测";
            }
            if (layout == LineLayout.SINGLE && use != Use.BOTH) return "单线 64D 须按双向组织";
            if (!axle()) return mode == BlockMode.SEMI_AUTOMATIC ? "" : "自动复原须选计轴";
            return mode == BlockMode.SEMI_AUTO_RELEASE || automaticRequest()
                    ? ""
                    : "64D 计轴须选自动复原或自动站间";
        }

        public String components() {
            if (!problem().isEmpty()) return problem();
            return switch (equipment) {
                case D64 -> "B1、B2" + (axle() ? "、计轴柜与结合" : "") + (automaticRequest() ? "、B3" : "");
                case F64 -> (use == Use.OUT ? "FB 发车" : "JB 接车") + (axle() ? "、计轴仅监测" : "");
                default -> equipment.title + " · 轨道电路";
            };
        }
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
            LineLayout layout,
            String interval,
            UUID terminalId,
            String lineIssue,
            String intervalIssue,
            String directionIssue,
            String missingIssue) {
        public String issue() {
            if (!intervalIssue.isEmpty()) return intervalIssue;
            if (!lineIssue.isEmpty()) return lineIssue;
            if (!directionIssue.isEmpty()) return directionIssue;
            return missingIssue;
        }
    }

    public record DirectionGroup(UUID key, String name, List<End> ends) {}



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

        public final Map<String, String> lines = new LinkedHashMap<>(),
                names = new LinkedHashMap<>();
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
    private final RouteMileage.Oriented oriented;
    private final InterlockingProject p;
    public final StationFlanks flanks;
    private Map<String, String> blockBands;
    private Map<String, String> blockDirections;
    private Map<String, String> blockIssues;

    public String blockBand(Way way) {
        if (!way.block()) return "";
        ensureBlockBands();
        return blockBands.getOrDefault(way.id(), "");
    }

    public String blockDirection(Way way) {
        if (!way.block()) return "";
        ensureBlockBands();
        return blockDirections.getOrDefault(way.id(), "");
    }

    public String blockIssue(Way way) {
        if (!way.block()) return "";
        ensureBlockBands();
        return blockIssues.getOrDefault(way.id(), "");
    }

    public List<String> routeMileageConflicts() {
        var issues = new ArrayList<String>();
        for (var sheet : p.sheets) {
            String area = sheet.id().toString();
            if (!manages(area)) continue;
            // For intervals the actual chain consuming a mark reports its own problem.
            if (p.plan.areaKinds.get(area) == InterlockingPlan.AreaKind.INTERVAL) continue;
            for (var route : sheet.routes()) {
                if (route.pending() || route.editing()) continue;
                var res = oriented.result(sheet, route);
                if (res.conflict() && !res.problem().isEmpty()) {
                    String title = sheet.name() + " · " + route.service().direction().title;
                    issues.add(title + " · " + res.problem());
                }
            }
        }
        return issues;
    }

    private void ensureBlockBands() {
        if (blockBands != null) return;
        blockBands = new HashMap<>();
        blockDirections = new HashMap<>();
        blockIssues = new HashMap<>();
        record Edge(String area, String edge, boolean positive) {
            Edge(String area, SurveyRails.Leg leg) {
                this(area, leg.edge(), leg.to() > leg.from());
            }
        }
        record Reading(SurveyRails.Leg leg, String band) {
            boolean overlaps(SurveyRails.Leg other) {
                return Math.max(leg.from(), leg.to())
                                > Math.min(other.from(), other.to()) + SurveyRails.EPS
                        && Math.min(leg.from(), leg.to())
                                < Math.max(other.from(), other.to()) - SurveyRails.EPS;
            }
        }
        record IssueReading(SurveyRails.Leg leg, String issue) {
            boolean overlaps(SurveyRails.Leg other) {
                return Math.max(leg.from(), leg.to())
                                > Math.min(other.from(), other.to()) + SurveyRails.EPS
                        && Math.min(leg.from(), leg.to())
                                < Math.max(other.from(), other.to()) - SurveyRails.EPS;
            }
        }
        var readings = new HashMap<Edge, List<Reading>>();
        var dirReadings = new HashMap<Edge, List<Reading>>();
        var conflictsByEdge = new HashMap<Edge, List<IssueReading>>();
        var missingByEdge = new HashMap<Edge, List<IssueReading>>();
        sheets.forEach(
                (area, sheet) -> {
                    if (p.plan.areaKinds.get(area) != InterlockingPlan.AreaKind.INTERVAL) return;
                    for (var route : sheet.routes()) {
                        if (route.pending() || route.editing()) continue;
                        var res = oriented.result(sheet, route);
                        var dir = route.service().direction();
                        var path = !route.path().isEmpty() ? route.path() : res.path();
                        // A same-position contradiction can precede path resolution. Scope it to
                        // rails bearing those marks. Propagation then follows real block chains.
                        if (path.isEmpty()) {
                            var rails = new LinkedHashSet<SurveyRails.Leg>();
                            for (var mark : route.mileage()) {
                                if (mark.pending() || mark.point() == null) continue;
                                var rail = sheet.map().rail(mark.point());
                                if (rail != null) rails.add(new SurveyRails.Leg(rail.edge(), rail.lo(), rail.hi()));
                            }
                            if (rails.isEmpty()) continue;
                            var target = res.conflict() ? conflictsByEdge : missingByEdge;
                            var message = res.conflict() ? res.problem() : RouteMileage.MISSING_BOTH_BAND_MARKS;
                            for (var leg : rails)
                                for (boolean positive : List.of(false, true))
                                    target.computeIfAbsent(new Edge(area, leg.edge(), positive), k -> new ArrayList<>())
                                            .add(new IssueReading(leg, message));
                            continue;
                        }
                        if (dir == RouteService.Direction.BOTH) {
                            if (res.oriented() && !res.path().isEmpty()) {
                                String forwardBand =
                                        res.orientation() == RouteMileage.Orientation.INCREASING
                                                ? "下行"
                                                : "上行";
                                String reverseBand = forwardBand.equals("下行") ? "上行" : "下行";
                                for (var leg : res.path()) {
                                    var key = new Edge(area, leg);
                                    readings.computeIfAbsent(key, k -> new ArrayList<>())
                                            .add(new Reading(leg, forwardBand));
                                    dirReadings.computeIfAbsent(key, k -> new ArrayList<>())
                                            .add(new Reading(leg, forwardBand));
                                }
                                for (var leg : SurveyRails.reverse(res.path())) {
                                    var key = new Edge(area, leg);
                                    readings.computeIfAbsent(key, k -> new ArrayList<>())
                                            .add(new Reading(leg, reverseBand));
                                    dirReadings.computeIfAbsent(key, k -> new ArrayList<>())
                                            .add(new Reading(leg, reverseBand));
                                }
                            } else {
                                boolean hard = res.conflict();
                                String msg =
                                        hard ? res.problem() : RouteMileage.MISSING_BOTH_BAND_MARKS;
                                var target = hard ? conflictsByEdge : missingByEdge;
                                for (var leg : path)
                                    for (boolean pos : List.of(false, true))
                                        target.computeIfAbsent(new Edge(area, leg.edge(), pos), k -> new ArrayList<>())
                                                .add(new IssueReading(leg, msg));
                            }
                            continue;
                        }
                        if (res.conflict()) {
                            String msg = res.problem();
                            for (var leg : path)
                                for (boolean pos : List.of(false, true))
                                    conflictsByEdge.computeIfAbsent(new Edge(area, leg.edge(), pos), k -> new ArrayList<>())
                                            .add(new IssueReading(leg, msg));
                        }
                        // ZPW-2000A double-track carrier band follows the physical mainline
                        // in BOTH travel directions (including reverse running).
                        String band = dir.title;
                        for (var leg : path)
                            for (boolean pos : List.of(false, true))
                                readings.computeIfAbsent(
                                                new Edge(area, leg.edge(), pos),
                                                k -> new ArrayList<>())
                                        .add(new Reading(leg, band));
                        // Train running direction follows mileage when oriented (increasing = 下行),
                        // otherwise the route's declared heading.
                        String forwardDir =
                                res.oriented()
                                        ? (res.orientation() == RouteMileage.Orientation.INCREASING
                                                ? "下行"
                                                : "上行")
                                        : dir.title;
                        String reverseDir = forwardDir.equals("下行") ? "上行" : "下行";
                        for (var leg : path)
                            dirReadings.computeIfAbsent(new Edge(area, leg), k -> new ArrayList<>())
                                    .add(new Reading(leg, forwardDir));
                        for (var leg : SurveyRails.reverse(path))
                            dirReadings.computeIfAbsent(new Edge(area, leg), k -> new ArrayList<>())
                                    .add(new Reading(leg, reverseDir));
                    }
                });
        var blocks = p.plan.ways.values().stream().filter(Way::block).toList();
        var arriving = new HashMap<String, List<Way>>();
        var leaving = new HashMap<String, List<Way>>();
        for (var w : blocks) {
            arriving.computeIfAbsent(w.to(), k -> new ArrayList<>()).add(w);
            leaving.computeIfAbsent(w.from(), k -> new ArrayList<>()).add(w);
        }
        // Only a one-in, one-out passing signal continues a direction. Never cross
        // an entry into another station or bridge a fork by guessing a route.
        var adjacent = new HashMap<Way, List<Way>>();
        for (var signal : arriving.keySet()) {
            var in = arriving.get(signal);
            var out = leaving.getOrDefault(signal, List.of());
            if (p.plan.signals.get(signal).entry() || in.size() != 1 || out.size() != 1) continue;
            adjacent.computeIfAbsent(in.getFirst(), k -> new ArrayList<>()).add(out.getFirst());
            adjacent.computeIfAbsent(out.getFirst(), k -> new ArrayList<>()).add(in.getFirst());
        }
        for (var first : blocks) {
            if (blockBands.containsKey(first.id())) continue;
            var pending = new ArrayDeque<Way>();
            var chain = new HashSet<String>();
            var bands = new LinkedHashSet<String>();
            var directions = new LinkedHashSet<String>();
            var conflicts = new LinkedHashSet<String>();
            var missing = new LinkedHashSet<String>();
            pending.add(first);
            while (!pending.isEmpty()) {
                var w = pending.removeFirst();
                if (!chain.add(w.id())) continue;
                var start = ends.get(w.from());
                var end = ends.get(w.to());
                if (start != null) {
                    bands.add(start.departingBand());
                    if (start.layout() == LineLayout.SINGLE)
                        directions.add(start.departingBand());
                    if (!start.directionIssue().isEmpty()) conflicts.add(start.directionIssue());
                    if (start.departingBand().isEmpty() && !start.missingIssue().isEmpty())
                        missing.add(start.missingIssue());
                }
                if (end != null) {
                    bands.add(end.receivingBand());
                    if (end.layout() == LineLayout.SINGLE) directions.add(end.receivingBand());
                    if (!end.directionIssue().isEmpty()) conflicts.add(end.directionIssue());
                    if (end.receivingBand().isEmpty() && !end.missingIssue().isEmpty())
                        missing.add(end.missingIssue());
                }
                var path = p.plan.blockPath(w.id());
                for (int i = 0; i < path.size(); i++) {
                    var leg = path.get(i);
                    var area = p.plan.spans.get(w.spans().get(i)).area();
                    var edgeKey = new Edge(area, leg);
                    for (var reading : readings.getOrDefault(edgeKey, List.of()))
                        if (reading.overlaps(leg)) bands.add(reading.band());
                    for (var reading : dirReadings.getOrDefault(edgeKey, List.of()))
                        if (reading.overlaps(leg)) directions.add(reading.band());
                    for (var found : conflictsByEdge.getOrDefault(edgeKey, List.of()))
                        if (found.overlaps(leg)) conflicts.add(found.issue());
                    for (var found : missingByEdge.getOrDefault(edgeKey, List.of()))
                        if (found.overlaps(leg)) missing.add(found.issue());
                }
                pending.addAll(adjacent.getOrDefault(w, List.of()));
            }
            bands.remove("");
            directions.remove("");
            String band;
            String issue;
            if (!conflicts.isEmpty()) {
                band = "";
                issue = conflicts.iterator().next();
            } else if (bands.size() == 1) {
                band = bands.iterator().next();
                issue = "";
            } else if (bands.size() > 1) {
                band = "";
                issue = "区间正线发码方向冲突：" + String.join(" / ", new TreeSet<>(bands));
            } else {
                band = "";
                issue =
                        missing.isEmpty()
                                ? "无法唯一确定发码行别，请在测绘图上核对正线起终点和上行、下行"
                                : missing.iterator().next();
            }
            String runDir =
                    conflicts.isEmpty() && directions.size() == 1
                            ? directions.iterator().next()
                            : "";
            for (var id : chain) {
                blockBands.put(id, band);
                blockDirections.put(id, runDir);
                blockIssues.put(id, issue);
            }
        }
    }

    private record Service(
            UUID line,
            RouteService.Direction direction,
            boolean incoming,
            SurveyDocument.Route route) {}

    public StationDesign(InterlockingProject p) {
        this(p, false);
    }

    StationDesign(InterlockingProject p, boolean initialize) {
        this.p = p;
        data = p.edits.station;
        if (!initialize && data.routes == null)
            throw new IllegalStateException("Station source must be initialized before derivation");
        oriented = RouteMileage.orientAll(p.sheets);
        for (var s : oriented.documents()) {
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
            names.putIfAbsent(bucket, lineTitle(e.gate()));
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
                services.add(line + r.service().direction().title);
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
                    services.add(new Service(s.line(), s.direction(), true, r));
                if (PaperNetwork.matches(gate.point(), r.endPoint()))
                    services.add(new Service(s.line(), s.direction(), false, r));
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
            var dirs =
                    e.getValue().stream()
                            .map(Service::direction)
                            .distinct()
                            .toList();
            boolean hasBoth = dirs.contains(RouteService.Direction.BOTH);
            LineLayout layout = LineLayout.UNKNOWN;
            Use use = Use.UNKNOWN;
            String receivingBand = "";
            String departingBand = "";
            String directionIssue = "";
            String missingIssue = "";
            if (lines.size() == 1 && !e.getValue().isEmpty()) {
                if (hasBoth) {
                    layout = LineLayout.SINGLE;
                    use = Use.BOTH;
                    if (dirs.size() > 1) {
                        directionIssue = "站口混用单线与复线正线";
                    } else {
                        var recvBands = new LinkedHashSet<String>();
                        var deptBands = new LinkedHashSet<String>();
                        String conflictIssue = "";
                        String lackIssue = "";
                        for (var sv : e.getValue()) {
                            var res = oriented.result(sheet, sv.route);
                            if (res.conflict()) {
                                conflictIssue = res.problem();
                                continue;
                            }
                            if (!res.oriented()) {
                                lackIssue = RouteMileage.MISSING_BOTH_BAND_MARKS;
                                continue;
                            }
                            boolean atSmallKm =
                                    sv.incoming
                                            == (res.orientation()
                                                    == RouteMileage.Orientation.INCREASING);
                            recvBands.add(atSmallKm ? "下行" : "上行");
                            deptBands.add(atSmallKm ? "上行" : "下行");
                        }
                        if (!conflictIssue.isEmpty()) {
                            directionIssue = conflictIssue;
                        } else if (!lackIssue.isEmpty()) {
                            missingIssue = lackIssue;
                        } else if (recvBands.size() == 1 && deptBands.size() == 1) {
                            receivingBand = recvBands.iterator().next();
                            departingBand = deptBands.iterator().next();
                        } else {
                            directionIssue = "单线站口发码方向冲突";
                        }
                    }
                } else if (dirs.size() == 1) {
                    // ZPW-2000A double-track carrier band strictly follows the physical mainline,
                    // including reverse-running incoming and outgoing movements.
                    layout = LineLayout.DOUBLE;
                    long dirCount =
                            e.getValue().stream().map(Service::incoming).distinct().count();
                    use =
                            dirCount == 2
                                    ? Use.BOTH
                                    : e.getValue().iterator().next().incoming ? Use.IN : Use.OUT;
                    String conflictIssue = "";
                    for (var sv : e.getValue()) {
                        var res = oriented.result(sheet, sv.route);
                        if (res.conflict()) conflictIssue = res.problem();
                    }
                    if (!conflictIssue.isEmpty()) {
                        directionIssue = conflictIssue;
                    } else {
                        receivingBand = dirs.getFirst().title;
                        departingBand = dirs.getFirst().title;
                    }
                } else {
                    use = Use.BOTH;
                    directionIssue = "站口同时绑定上行与下行正线，请改用单线(上下行)正线";
                }
            }
            var intervals = intervals(id);
            String lineIssue = lines.size() > 1 ? "多条正线共用站口" : "";
            String intervalIssue = intervals.size() > 1 ? "区间衔接不唯一" : "";
            if (intervalIssue.isEmpty() && intervals.size() == 1 && !lineId.isEmpty()) {
                var interval = sheets.get(intervals.getFirst());
                if (!interval.lines().isEmpty()
                        && interval.lines().stream()
                                .noneMatch(l -> l.id().toString().equals(lineId))) {
                    intervalIssue = "区间线路与本站不一致 · " + interval.name();
                }
            }
            var terminal = p.plan.signals.get(id).terminal();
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
                            layout,
                            intervals.size() == 1 ? intervals.getFirst() : "",
                            terminal == null ? null : terminal.id(),
                            lineIssue,
                            intervalIssue,
                            directionIssue,
                            missingIssue));
        }
    }

    private List<String> intervals(String gate) {
        return p.plan.boundaries.getOrDefault(gate, List.of()).stream()
                .distinct()
                .filter(
                        a ->
                                manages(a)
                                        && p.plan.areaKinds.get(a)
                                                == InterlockingPlan.AreaKind.INTERVAL)
                .toList();
    }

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
        var name = p.plan.signals.get(id).directionName();
        return name.isEmpty() ? lineTitle(id) : name;
    }

    String lineTitle(String id) {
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
        return profile(id).use();
    }

    public Profile profile(String gate) {
        return data.profiles.getOrDefault(
                gate,
                ends.containsKey(gate)
                        ? Profile.EMPTY
                                .withLayout(ends.get(gate).layout)
                                .withUse(ends.get(gate).use)
                        : Profile.EMPTY);
    }

    public void configure(String id, Profile profile) {
        data.profiles.put(id, profile);
    }

    public void configureGroup(DirectionGroup group, Profile profile) {
        for (var e : group.ends()) data.profiles.put(e.gate(), profile);
    }

    public SurveyRails.Terminal terminal(String gate) {
        var signal = p.plan.signals.get(gate);
        return signal == null ? null : signal.terminal();
    }
    public String axleProblem(String gate) {
        var a = profile(gate);
        if (a.equipment() == BlockEquipment.UNKNOWN) return "";
        var t = terminal(gate);
        if (t == null) return p.name(gate) + " 缺站口外线端子，请在进站机安装后复测";
        if (a.axle() && t.head() == null) return p.name(gate) + " 端子排未接计轴头，请接线后复测";
        for (var end : ends.values()) {
            if (end.gate.equals(gate) || !manages(end.area)) continue;
            var v = terminal(end.gate);
            if (v == null) continue;
            if (v.id().equals(t.id())
                    || a.axle() && v.head() != null && v.head().id().equals(t.head().id()))
                return "站口端子或计轴点重复占用";
        }
        return "";
    }
    public String layoutConflict(End e) {
        return layoutConflict(e, profile(e.gate()));
    }

    String layoutConflict(End e, Profile a) {
        if (e.layout() == LineLayout.SINGLE && a.layout() == LineLayout.DOUBLE)
            return "设计线数（复线）与测绘正线（单线）不一致，请核对测绘或闭塞配置";
        if (e.layout() == LineLayout.DOUBLE && a.layout() == LineLayout.SINGLE)
            return "设计线数（单线）与测绘正线（复线）不一致，请核对测绘或闭塞配置";
        if (e.layout() == LineLayout.DOUBLE && a.equipment() == BlockEquipment.F64) {
            if (e.use() == Use.IN && a.use() == Use.OUT)
                return "设计行别（正向发车）与测绘正线（正向接车）不一致，请核对测绘或闭塞配置";
            if (e.use() == Use.OUT && a.use() == Use.IN)
                return "设计行别（正向接车）与测绘正线（正向发车）不一致，请核对测绘或闭塞配置";
        }
        return "";
    }

    public String problem(String id) {
        var e = ends.get(id);
        if (e == null) return "站口不存在";
        if (!e.intervalIssue.isEmpty()) return e.intervalIssue;
        if (!e.lineIssue.isEmpty() && !data.lines.containsKey(id)) return e.lineIssue;
        if (!e.directionIssue.isEmpty()) return e.directionIssue;
        if (!e.missingIssue.isEmpty()) return e.missingIssue;
        var a = profile(id);
        var why = a.problem();
        if (!why.isEmpty()) return why;
        why = layoutConflict(e, a);
        return why.isEmpty() ? axleProblem(id) : why;
    }

    String blockedEnd(Way way) {
        if (way.block()) return "";
        if (ends.containsKey(way.from())
                && profile(way.from()).equipment != BlockEquipment.UNKNOWN
                && use(way.from()) == Use.OUT
                && !profile(way.from()).reverse) return way.from();
        if (ends.containsKey(way.to())
                && profile(way.to()).equipment != BlockEquipment.UNKNOWN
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

    /** Identify a non-contiguous repeated occupation input, or return an empty diagnostic. */
    public String circuitProblem(Way way) {
        return InterlockingPlan.repeatedCircuit(way.tracks())
                .map(track -> "非连续重复经过轨道区段 " + p.name(track) + "，请检查绝缘节或移除此进路")
                .orElse("");
    }

    /** Only tracks actually traversed on the way to a station exit count here. */
    public String departureProblem(Way way) {
        if (way.block() || !ends.containsKey(way.to())
                || p.plan.signals.get(way.from()).kind() == SurveyRails.SignalKind.SHUNT) return "";
        for (String track : way.tracks())
            if (data.safetyTracks.contains(track)) return "发车进路经由安全线或避难线 " + p.name(track);
        return "";
    }

    public String pairConflict(Way way) {
        var required = required(way);
        var route = data.routes.get(way.id());
        for (String point : flanks.crossingGuards(way))
            if (Boolean.TRUE.equals(required.get(point))
                    || route != null && route.followers.containsKey(point))
                return p.name(point) + " 交叉渡线须防护在定位";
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

    /** Include every linked member whose position and lock are mandatory for opening. */
    public Map<String, Boolean> openingPoints(Way way, Route r) {
        return required(way, r == null ? null : new Route(r.guards(), Map.of()));
    }

    String roleConflict(Way way, Route route) {
        var protectedPoints = openingPoints(way, route);
        for (String id : route.followers().keySet()) {
            if (protectedPoints.containsKey(id))
                return p.name(id) + " 与经由、防护或其双动道岔重复带动";
        }
        return "";
    }

    public Map<String, Boolean> required(Way way, Route r) {
        Map<String, Boolean> map = new LinkedHashMap<>();
        way.points().forEach((k, v) -> map.put(k, !p.normal(k).equals(v)));

        for (String guard : flanks.crossingGuards(way)) map.put(guard, false);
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
