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

        public boolean automaticRequest() {
            return mode == BlockMode.AUTO_INTERSTATION;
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
            String interval,
            UUID terminalId,
            String issue) {}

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
            String problem = intervals.size() > 1 ? "区间衔接不唯一" : lines.size() > 1 ? "多条正线共用站口" : "";
            if (intervals.size() == 1 && !lineId.isEmpty()) {
                var interval = sheets.get(intervals.getFirst());
                if (!interval.lines().isEmpty()
                        && interval.lines().stream()
                                .noneMatch(l -> l.id().toString().equals(lineId))) {
                    problem = "区间线路与本站不一致 · " + interval.name();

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
                            intervals.size() == 1 ? intervals.getFirst() : "",
                            terminal == null ? null : terminal.id(),
                            problem));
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
                Profile.EMPTY.withUse(ends.containsKey(gate) ? ends.get(gate).use : Use.UNKNOWN));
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
        if (!a.outside()) return "";
        var t = terminal(gate);
        if (t == null) return p.name(gate) + " 缺站间外线端子，请在进站机安装后复测";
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
    public String problem(String id) {
        var e = ends.get(id);
        if (e == null) return "站口不存在";
        if (!e.issue.isEmpty() && (!data.lines.containsKey(id) || e.issue.startsWith("区间")))
            return e.issue;
        var why = profile(id).problem();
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
