package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Paper snapshot and derived objects are replaced together. Only author edits are overlaid. */
public final class InterlockingProject {
    public record Group(Kind kind, String name, Set<String> members) {}

    public record Page(String owner, String member) {
        public String id() {
            return owner + "/" + member;
        }

        public static Page parse(String id) {
            int split = id.indexOf('/');
            return new Page(id.substring(0, split), id.substring(split + 1));
        }
    }

    public record Member(
            String key,
            String id,
            String name,
            Op type,
            boolean hidden,
            @org.jetbrains.annotations.Nullable RelayKind relay) {
        public Member(String key, String id, String name, Op type, boolean hidden) {
            this(key, id, name, type, hidden, null);
        }

        public boolean state() {
            return type == Op.STATE;
        }

        public boolean device() {
            return key.equals("output");
        }

        public RelayKind relayKind(Node out) {
            return relayKind("", out);
        }

        public RelayKind relayKind(String templateCode, Node out) {
            if (relay != null) return relay;
            if (type == Op.STATE) {
                if ("2DQJ".equals(id) || "@2DQJ".equals(key)) return RelayKind.LATCH_COIL;
                if (out != null && (out.setDelayTicks > 0 || out.resetDelayTicks > 0))
                    return RelayKind.DELAY_COIL;
                return RelayKind.NEUTRAL_COIL;
            }
            if (type == Op.RESULT) {
                if ("F".equals(templateCode) && "YZSJ".equals(id)) return RelayKind.VIRTUAL;
                if ("DX".equals(templateCode)
                        && ("LXJ".equals(id) || "DJ".equals(id) || "1DJ".equals(id)))
                    return RelayKind.VIRTUAL;
                if (("DD".equals(templateCode) || "SDF".equals(templateCode)) && "SJ".equals(id))
                    return RelayKind.VIRTUAL;
                if ("Q".equals(templateCode) && "FDGJF".equals(id)) return RelayKind.VIRTUAL;
                if (("SDZ1".equals(templateCode) || "SDZ2".equals(templateCode))
                        && ("DCJContact".equals(id) || "FCJContact".equals(id)))
                    return RelayKind.NEUTRAL_COIL;
                if (id.matches("[0-9]*[A-Z]+J[F0-9]*")) return RelayKind.NEUTRAL_COIL;
            }
            return RelayKind.VIRTUAL;
        }
    }

    private final Map<String, Map<String, Member>> definitions = new LinkedHashMap<>();
    private final Map<Page, LogicGraph> defaults = new ConcurrentHashMap<>();

    public record ExternalBinding(
            ChannelKey channel,
            boolean publish,
            boolean subscribe,
            boolean requireLinked,
            String terminalDevice) {
        public ExternalBinding {
            Objects.requireNonNull(channel, "channel");
            terminalDevice = terminalDevice == null ? "" : terminalDevice;
            var local = channel.local();
            if (local != null
                    && (!local.terminalId().toString().equals(terminalDevice)
                            || !requireLinked
                            || publish != (local.direction() == ChannelKey.Direction.TX)
                            || subscribe != (!publish && local.port() != ChannelKey.Port.AXLE)))
                throw new IllegalArgumentException("本端端子方向或接线不符");
        }

        public ExternalBinding(
                ChannelKey channel, boolean publish, boolean subscribe, boolean requireLinked) {
            this(channel, publish, subscribe, requireLinked, "");
        }
    }

    public static final class Edits {
        // An indoor-only print uses the same B1/B2 circuits but no station outputs.
        boolean blockCabinet;
        final DiagramData diagram = new DiagramData();
        // Generated devices without an outdoor host (e.g. zone power) still belong to one sheet.
        final Map<String, String> generatedAreas = new LinkedHashMap<>();
        final Map<String, Edits> parked = new LinkedHashMap<>();
        public CombinationTemplate draft;
        public final Map<String, Td5Layout> panels = new LinkedHashMap<>();
        public final Map<String, CbiScreenLayout> cbiScreens = new LinkedHashMap<>();
        public final Map<String, StationBus> buses = new LinkedHashMap<>();
        public final Map<String, CircuitBoard> boards = new LinkedHashMap<>();
        public final Map<String, String> paired = new LinkedHashMap<>();
        public final Set<String> detachedOutputs = new LinkedHashSet<>();
        public final Map<String, CombinationTemplate> templates = new LinkedHashMap<>();
        public final Map<String, CombinationTemplate.Instance> instances = new LinkedHashMap<>();
        public final Map<String, CombinationTemplate.DigitalPort> inputs = new LinkedHashMap<>();
        public final Map<String, ExternalBinding> externalBindings = new LinkedHashMap<>();
        public final Map<String, String> names = new LinkedHashMap<>();
        public final Map<String, Integer> frog = new LinkedHashMap<>();
        public final Map<String, Group> groups = new LinkedHashMap<>();
        public final Map<String, Member> definitions = new LinkedHashMap<>();
        // Attribute page key -> boundary signal UUID. Names and user-facing IDs may change.
        public final Map<String, String> directionOutlets = new LinkedHashMap<>();
        public final Map<String, String> departureOutlets = new LinkedHashMap<>();
        public final Set<String> removed = new LinkedHashSet<>();
        public final Map<String, String> folders = new LinkedHashMap<>(),
                placement = new LinkedHashMap<>(),
                ids = new LinkedHashMap<>();
        public final Map<String, String> basic = new LinkedHashMap<>();
        public final StationDesign.Data station = new StationDesign.Data();
        public final Set<String> enemies = new LinkedHashSet<>();
        public final Map<String, String> outputs = new LinkedHashMap<>();
        public final Map<String, LogicGraph> graphs = new LinkedHashMap<>();

        public Edits copy() {
            var e = new Edits();
            e.blockCabinet = blockCabinet;
            diagram.copyTo(e.diagram);
            e.generatedAreas.putAll(generatedAreas);
            parked.forEach((id, draft) -> e.parked.put(id, draft.copy()));
            e.draft = draft == null ? null : draft.copy();
            panels.forEach((k, v) -> e.panels.put(k, v.copy()));
            cbiScreens.forEach((k, v) -> e.cbiScreens.put(k, v.copy()));
            buses.forEach((k, v) -> e.buses.put(k, v.copy()));
            boards.forEach((k, v) -> e.boards.put(k, v.copy()));
            e.paired.putAll(paired);
            e.detachedOutputs.addAll(detachedOutputs);
            templates.forEach((k, v) -> e.templates.put(k, v.copy()));
            instances.forEach(
                    (k, v) ->
                            e.instances.put(
                                    k,
                                    new CombinationTemplate.Instance(
                                            v.template(), new LinkedHashMap<>(v.children()))));
            e.inputs.putAll(inputs);
            e.externalBindings.putAll(externalBindings);
            e.names.putAll(names);
            e.frog.putAll(frog);
            groups.forEach(
                    (k, v) ->
                            e.groups.put(
                                    k,
                                    new Group(v.kind(), v.name(), new LinkedHashSet<>(v.members()))));
            e.definitions.putAll(definitions);
            e.directionOutlets.putAll(directionOutlets);
            e.departureOutlets.putAll(departureOutlets);
            e.removed.addAll(removed);
            e.folders.putAll(folders);
            e.placement.putAll(placement);
            e.ids.putAll(ids);
            e.basic.putAll(basic);
            var copiedStation = station.copy();
            e.station.managedAreas.addAll(copiedStation.managedAreas);
            e.station.routes = copiedStation.routes;
            e.station.profiles.putAll(copiedStation.profiles);
            e.station.lines.putAll(copiedStation.lines);
            e.station.names.putAll(copiedStation.names);
            e.station.singles.addAll(copiedStation.singles);
            e.station.safetyTracks.addAll(copiedStation.safetyTracks);
            e.station.baseline.putAll(copiedStation.baseline);
            e.enemies.addAll(enemies);
            e.outputs.putAll(outputs);
            graphs.forEach((k, v) -> e.graphs.put(k, v.copy()));
            return e;
        }
    }

    public final CombinationModel combinations;
    public final BusModel bus;
    public StationDesign station;
    public final Set<String> enabledRoutes = new LinkedHashSet<>();
    public List<SurveyDocument> sheets;
    final List<SurveyDocument> available;
    public InterlockingPlan plan;
    public final Edits edits;
    public final Map<String, String> sectionOf = new LinkedHashMap<>();
    private final Map<String, Group> automatic = new LinkedHashMap<>();
    public final Map<String, Td5Layout.Element> panelElements = new LinkedHashMap<>();
    public final Map<String, String> buttons = new LinkedHashMap<>();
    public final Map<String, String> partWays = new LinkedHashMap<>();
    public final Map<String, String> partTracks = new LinkedHashMap<>();
    public final Map<String, Device> objects = new LinkedHashMap<>();

    public InterlockingProject(List<SurveyDocument> papers, Edits edits) {
        available = SurveyDocument.localDrawings(papers);
        var managed =
                edits.draft == null ? resolveManaged(available, edits.station) : Set.<UUID>of();
        this.sheets =
                edits.draft == null
                        ? SurveyDocument.localDrawings(rawSelected(papers, managed))
                        : available;
        this.edits = edits;
        edits.graphs.forEach((path, graph) -> {
            graph.checkNodeTypes();
            var page = Page.parse(path);
            if (page.member().startsWith("#")) InputCircuit.check(page, graph);
        });
        plan =
                edits.draft == null
                        ? InterlockingPlan.build(sheets, managed)
                        : new InterlockingPlan();
        combinations = new CombinationModel(this);
        bus = new BusModel(this);
        normalize();
        for (var e : edits.graphs.entrySet()) {
            Page page = Page.parse(e.getKey());
            Member m = definition(page);
            if (m != null
                    && (!e.getValue().validOutput(m.type, page.owner, page.member)
                            || m.type == Op.OUTPUT
                                    && !Objects.equals(
                                            edits.outputs.get(page.owner),
                                            e.getValue().output().outputType)))
                throw new IllegalArgumentException("成员输出不匹配 " + m.name);
        }
    }

    private final Map<String, DepartureDisplay> departures = new ConcurrentHashMap<>();

    DepartureDisplay departure(String id) {
        var cached = departures.get(id);
        if (cached != null) return cached;
        var computed = DepartureDisplay.resolve(this, id);
        var existing = departures.putIfAbsent(id, computed);
        return existing != null ? existing : computed;
    }

    private final Map<String, ObjectSchema> schemas = new ConcurrentHashMap<>();

    /** Explicit source normalization at document creation and transaction commit. */
    public void normalize() {
        rebuild(true);
        edits.basic
                .entrySet()
                .removeIf(
                        e ->
                                plan.ways.containsKey(e.getValue())
                                        && !edits.station.routes.containsKey(e.getValue()));
        for (var route :
                enabledRoutes.stream()
                        .sorted(
                                Comparator.comparingInt((String r) -> mainLineRank(plan.ways.get(r)))
                                        .thenComparingInt(r -> reverseCount(plan.ways.get(r)))
                                        .thenComparingDouble(r -> plan.ways.get(r).length())
                                        .thenComparing(r -> r))
                        .toList())
            edits.basic.putIfAbsent(endpoints(route), route);
        rebuild();
        PanelLayout.normalize(this);
        edits.diagram.graphOrigins().keySet().retainAll(edits.graphs.keySet());
        edits.diagram.externalOrigins().keySet().retainAll(edits.externalBindings.keySet());
    }

    private List<SurveyDocument> selected(Set<UUID> managed) {
        return rawSelected(available, managed);
    }

    private static List<SurveyDocument> rawSelected(
            List<SurveyDocument> source, Set<UUID> managed) {
        var result = new ArrayList<SurveyDocument>();
        for (var id : managed)
            for (var s : source)
                if (Objects.equals(id, s.id())) {
                    result.add(s);
                    break;
                }
        return List.copyOf(result);
    }

    private void updateScope() {
        if (edits.draft != null || edits.station.managedAreas.isEmpty()) return;
        var ids = new LinkedHashSet<>(edits.station.managedAreas);
        if (ids.size() != edits.station.managedAreas.size())
            throw new IllegalArgumentException("重复管辖图幅");
        var next = selected(ids);
        if (next.size() != ids.size()) throw new IllegalArgumentException("管辖图幅未导入");
        if (next.equals(sheets)) return;
        var old = plan;
        var replacement = InterlockingPlan.build(next, ids);
        var added = new LinkedHashSet<>(replacement.managedAreas);
        added.removeAll(old.managedAreas);
        if (edits.station.routes != null) {
            DesignScope.keepNumbers(this, replacement);
            for (String area : old.managedAreas)
                if (!replacement.managedAreas.contains(area)) DesignScope.park(this, area);
            added.removeIf(area -> DesignScope.restore(edits, area));
        }
        plan = replacement;
        bus.topology = new BusTopology(plan);
        sheets = next;
        if (edits.station.routes == null || added.isEmpty()) return;
        var expanded = new StationDesign(this, true);
        for (var w : plan.ways.values())
            if (!w.block() && added.contains(w.area()) && expanded.allowed(w))
                edits.station.routes.putIfAbsent(w.id(), expanded.flanks.suggest(w));
        StationDiff.facts(this, expanded).forEach((key,fact) -> {
            var device = plan.devices.get(fact.id());
            if (device != null && added.contains(device.area()))
                edits.station.baseline.putIfAbsent(key, fact);
        });
    }

    private static Set<UUID> resolveManaged(
            List<SurveyDocument> sheets, StationDesign.Data station) {
        var valid = new LinkedHashSet<UUID>();
        for (var s : sheets) if (s.id() != null) valid.add(s.id());
        if (!station.managedAreas.isEmpty()) {
            var chosen = new LinkedHashSet<UUID>();
            for (var id : station.managedAreas) if (valid.contains(id)) chosen.add(id);
            if (!chosen.isEmpty()) return chosen;
        }
        // Derive default managed sheet without touching stationId: first sheet with an inward entry signal.
        for (var s : sheets) {
            if (s.id() == null || s.map() == null || s.map().rails.isEmpty()) continue;
            var probe = InterlockingPlan.build(List.of(s), Set.of(s.id()));
            if (probe.areaKinds.get(s.id().toString()) == InterlockingPlan.AreaKind.STATION)
                return Set.of(s.id());
        }
        return valid.isEmpty() ? Set.of() : Set.of(valid.iterator().next());
    }

    /** The short artificial-release circuit is only for a confirmed ordinary side departure. */
    public boolean shortDepartureRelease(Way way) {
        if (way.block() || !station.ends.containsKey(way.to())
                || station.ends.containsKey(way.from()) || mainLineRank(way, true) == 0) return false;
        // A missing survey cannot establish that this is a side track.
        if (sheets.stream().filter(s -> way.area().equals(String.valueOf(s.id())))
                .flatMap(s -> s.routes().stream()).noneMatch(r ->
                        !r.pending() && !r.editing() && !r.automatic() && !r.path().isEmpty()))
            return false;
        for (var id : way.points().keySet()) {
            var f = station.flanks.forks.get(id);
            if (f == null) return false;
            var straight = StationFlanks.straight(f.toe(), List.of(f.normal(), f.reverse()));
            if (!way.spans().contains(straight.span())) {
                int number = edits.frog.getOrDefault(id, 0);
                if (number <= 0 || number >= 18) return false;
            }
        }
        return true;
    }

    private int mainLineRank(Way way) {
        return mainLineRank(way, false);
    }

    int mainLineRank(Way way, boolean surveyedOnly) {
        if (way == null || way.spans().isEmpty()) return 1;
        var doc =
                sheets.stream()
                        .filter(s -> s.id() != null && s.id().toString().equals(way.area()))
                        .findFirst()
                        .orElse(null);
        if (doc == null) return 1;
        // A departure begins beyond the stock. Check its stock even when no stock span
        // appears in the itinerary. Arrivals may end part way along a multi-span stock.
        var exit = plan.signals.get(station.ends.containsKey(way.from()) ? way.to() : way.from());
        var stocks = doc.stocks().stream()
                .filter(s -> !s.pending() && exit != null && exit.exit()
                        && s.path().stream().anyMatch(leg -> leg.contains(exit.point())))
                .toList();
        for (var r : doc.routes()) {
            if (r.pending() || r.editing() || r.path().isEmpty() || (surveyedOnly && r.automatic()))
                continue;
            if (!stocks.isEmpty() && stocks.stream().noneMatch(s -> SurveyRails.overlaps(r.path(), s.path())))
                continue;
            boolean allCovered = true;
            for (var spanId : way.spans()) {
                if (!stocks.isEmpty() && plan.stockSpan(spanId)) continue;
                var range = plan.spanRange(spanId);
                if (range == null) {
                    allCovered = false;
                    break;
                }
                double sLo = Math.min(range.start(), range.stop());
                double sHi = Math.max(range.start(), range.stop());
                boolean hit =
                        r.path().stream()
                                .anyMatch(
                                        leg ->
                                                leg.edge().equals(range.rail().edge())
                                                        && Math.min(leg.from(), leg.to())
                                                                <= sLo + SurveyRails.EPS
                                                        && Math.max(leg.from(), leg.to())
                                                                >= sHi - SurveyRails.EPS);
                if (!hit) {
                    allCovered = false;
                    break;
                }
            }
            if (allCovered) return 0;
        }
        return 1;
    }

    private int reverseCount(Way way) {
        if (way == null) return Integer.MAX_VALUE;
        int n = 0;
        for (var e : way.points().entrySet())
            if (!e.getValue().equals(normal(e.getKey()))) n++;
        return n;
    }

    public void rebuild() {
        rebuild(false);
    }

    private void rebuild(boolean initialize) {
        updateScope();
        schemas.clear();
        departures.clear();
        objects.clear();
        objects.putAll(plan.devices);
        station = new StationDesign(this, initialize);
        enabledRoutes.clear();
        for (var route : plan.of(Kind.ROUTE))
            if (edits.station.routes.containsKey(route)) enabledRoutes.add(route);
            else objects.remove(route);
        automatic.clear();
        buttons.clear();
        partWays.clear();
        partTracks.clear();
        for (var w : plan.ways.values()) {
            if (w.block() || !enabledRoutes.contains(w.id())) continue;
            var btn = key("button/" + w.id());
            buttons.put(btn, w.id());
            objects.put(
                    btn,
                    new Device(
                            btn,
                            Kind.BUTTON,
                            w.area(),
                            name(w.id()) + " 按钮",
                            objects.get(w.from()).point()));
            group("from/" + w.from(), Kind.ROUTES, w.area(), name(w.from()) + " 始发").add(w.id());
            group("to/" + w.to(), Kind.ROUTES, w.area(), "至 " + name(w.to())).add(w.id());
            boolean reverse = false, known = true, large = true;
            for (var entry : w.points().entrySet()) {
                boolean normal = normal(entry.getKey()).equals(entry.getValue());
                if (!normal) {
                    reverse = true;
                    int number = edits.frog.getOrDefault(entry.getKey(), 0);
                    known &= number > 0;
                    large &= number >= 18;
                }
                group(
                                "arm/" + w.from() + "/" + entry.getKey() + "/" + normal,
                                Kind.ROUTES,
                                w.area(),
                                name(w.from())
                                        + " 经 "
                                        + name(entry.getKey())
                                        + (normal ? " 定" : " 反"))
                        .add(w.id());
            }
            group(
                            "direction/" + w.from() + "/" + reverse,
                            Kind.ROUTES,
                            w.area(),
                            name(w.from()) + (reverse ? " 侧向" : " 直向"))
                    .add(w.id());
            if (reverse && known)
                group(
                                "frog/" + w.from() + "/" + large,
                                Kind.ROUTES,
                                w.area(),
                                name(w.from()) + (large ? " 侧向均≥18号" : " 侧向含＜18号"))
                        .add(w.id());
            for (var id : w.tracks()) {
                String part = key("part/" + w.id() + "/" + id);
                partWays.put(part, w.id());
                partTracks.put(part, id);
                objects.put(
                        part,
                        new Device(
                                part,
                                Kind.TRACK,
                                w.area(),
                                name(w.id()) + " · " + name(id),
                                objects.get(id).point()));
            }
            for (var c : enabledRoutes)
                if (plan.ways.containsKey(c) && edits.enemies.contains(pair(c, w.id())))
                    group("conflicts/" + w.id(), Kind.ROUTES, w.area(), name(w.id()) + " 整条敌对")
                            .add(c);
        }
        edits.groups.forEach((id, g) -> objects.put(id, new Device(id, g.kind, "", g.name, null)));
        sectionOf.clear();
        for (var entry : edits.groups.entrySet()) {
            if (entry.getValue().kind != Kind.SIGNAL_SECTION) continue;
            for (var track : entry.getValue().members) {
                if (sectionOf.putIfAbsent(track, entry.getKey()) != null)
                    throw new IllegalArgumentException("绝缘区段重复归属 " + name(track));
                if (objects.containsKey(track)
                        && (objects.get(track).kind() != Kind.TRACK
                                || partWays.containsKey(track)
                                || plan.external.contains(track)))
                    throw new IllegalArgumentException("请选择本地绝缘区段");
            }
        }
        edits.buses.forEach((id, b) -> objects.put(id, new Device(id, Kind.BUS, "", b.name, null)));
        panelElements.clear();
        for (var panel : edits.panels.values()) {
            if (!plan.devices.containsKey(panel.area())) continue;
            panel.elements()
                    .forEach(
                            (id, element) -> {
                                if (panelElements.putIfAbsent(id, element) != null
                                        || objects.containsKey(id))
                                    throw new IllegalArgumentException(
                                            "盘面对象标识重复 " + element.name());
                                objects.put(
                                        id,
                                        new Device(
                                                id,
                                                element.role() == Td5Layout.Role.BUTTON
                                                        ? Kind.BUTTON
                                                        : Kind.INDICATOR,
                                                panel.area(),
                                                element.name(),
                                                null));
                            });
        }
        combinations.prepare(initialize);
        definitions.clear();
        defaults.clear();
        for (var d : objects.values()) {
            if (plan.external.contains(d.id())) continue;
            var panel = panelElements.get(d.id());
            if (panel != null) {
                if (panel.role() == Td5Layout.Role.BAND) {
                    builtin(d, "红光", Op.RESULT);
                    builtin(d, "白光", Op.RESULT);
                } else builtin(d, "点亮", Op.RESULT);
                builtin(d, "闪光", Op.RESULT);
                if (panel.role() == Td5Layout.Role.BUTTON) builtin(d, "鸣铃", Op.RESULT);
                continue;
            }
            switch (d.kind()) {
                case AREA -> {
                    builtin(d, "全站封锁", Op.STATE);
                    builtin(d, "允许办理", Op.RESULT);
                }
                case SIGNAL -> {
                    builtin(d, "output", Op.LAMP);
                    var gate = plan.signals.get(d.id());
                    if (gate != null && gate.entry() && gate.terminal() != null)
                        builtin(d, LinePorts.DIR_FEEDBACK, Op.RESULT);
                }
                case POINTS -> {
                    builtin(d, "output", Op.POINTS);
                    builtin(d, "定位表示及锁闭", Op.RESULT);
                    builtin(d, "反位表示及锁闭", Op.RESULT);
                }
                case TRACK, SIGNAL_SECTION -> {
                    if (partWays.containsKey(d.id())) {
                        for (String key : List.of("曾驶入", "曾出清", "异常")) builtin(d, key, Op.STATE);
                        builtin(d, "正常释放", Op.RESULT);
                    } else {
                        if (d.kind() == Kind.TRACK && edits.draft == null) {
                            builtin(d, "上拍未占用", Op.STATE);
                            builtin(d, "上拍占用", Op.STATE);
                        }
                        if (!sectionOf.containsKey(d.id())) builtin(d, "output", Op.CODE);
                        for (String code : DesignTemplates.CODES)
                            builtin(d, code + "码条件", Op.RESULT);
                    }
                }
                case ROUTE -> {
                    for (String key : List.of("分配条件", "保持条件", "开放条件")) builtin(d, key, Op.RESULT);
                    builtin(d, "请求", Op.STATE);
                }
                case BUTTON -> {
                    if (buttons.containsKey(d.id())) builtin(d, "已松开", Op.STATE);
                }
                case BLOCK, STOCK, TRACKS -> builtin(d, "全部空闲", Op.RESULT);
                case ROUTES -> builtin(d, "任一开放", Op.RESULT);
                default -> {}
            }
        }
        edits.outputs.forEach(
                (owner, type) -> {
                    OutputTypes.require(type);
                    if (!objects.containsKey(owner) || plan.external.contains(owner))
                        throw new IllegalArgumentException(OutputTypes.message("owner", owner));
                    builtin(objects.get(owner), "output", Op.OUTPUT);
                });
        combinations.resolve();
        edits.definitions.forEach(
                (id, m) -> {
                    var page = Page.parse(id);
                    if (!objects.containsKey(page.owner) || plan.external.contains(page.owner))
                        return;
                    if (!combinations.canEdit(page)) return;
                    if (!m.key.startsWith("@") && definition(page) == null) return;
                    var previous = definition(page);
                    if (!m.key.equals(page.member)
                            || (previous == null
                                    && (!m.key.startsWith("@")
                                            || m.type != Op.STATE && m.type != Op.RESULT))
                            || previous != null && previous.type != m.type
                            || m.device() && (m.hidden || !m.id.equals("output"))
                            || !m.device() && m.id.equals("output"))
                        throw new IllegalArgumentException("成员定义无效 " + id);
                    definitions
                            .computeIfAbsent(page.owner, k -> new LinkedHashMap<>())
                            .put(m.key, m);
                });
        combinations.resolvePorts();
        combinations.refreshReaders(initialize);
        bus.rebuild(initialize);
    }

    void install(Page page, Member m) {
        if (!page.member.equals(m.key) || m.device() && (m.hidden || !m.id.equals("output")))
            throw new IllegalArgumentException("成员定义无效");
        var previous = definition(page);
        if (previous != null && previous.type != m.type)
            throw new IllegalArgumentException("成员类型不符 " + m.name);
        definitions.computeIfAbsent(page.owner, k -> new LinkedHashMap<>()).put(m.key, m);
    }

    private void builtin(Device d, String k, Op type) {
        if (!k.equals("output") && edits.removed.contains(new Page(d.id(), k).id())) return;
        definitions
                .computeIfAbsent(d.id(), a -> new LinkedHashMap<>())
                .put(
                        k,
                        new Member(
                                k,
                                k,
                                k.equals("output")
                                        ? type == Op.OUTPUT
                                                ? net.minecraft.network.chat.Component.translatable(
                                                                type.title)
                                                        .getString()
                                                : type.title
                                        : k,
                                type,
                                false));
    }

    public Collection<Member> fields(String owner) {
        return definitions.getOrDefault(owner, Map.of()).values();
    }

    public Member definition(Page page) {
        return definitions.getOrDefault(page.owner, Map.of()).get(page.member);
    }

    public String portName(String owner, String key) {
        if (key.startsWith("missing:")) return "缺少 " + key.substring(8);
        if (CircuitBoard.isTap(key)) return bus.taps(owner).getOrDefault(key, "失效取电点");
        var input = combinations.inputs.get(new Page(owner, key).id());
        if (input != null) return input.name();
        var m = definition(new Page(owner, key));
        return m == null ? key.startsWith("@") ? "失效成员" : key : m.name;
    }

    public String identifier(String owner) {
        if (edits.draft != null) {
            if (owner.equals(CombinationTemplate.SELF)) return edits.draft.id;
            var r = edits.draft.roles.get(owner);
            if (r != null) return r.id();
        }
        return edits.ids.getOrDefault(owner, owner.substring(0, Math.min(8, owner.length())));
    }

    public Page create(String owner, String id, String name, boolean state) {
        var page = new Page(owner, "@" + UUID.randomUUID());
        define(page, new Member(page.member, id, name, state ? Op.STATE : Op.RESULT, false));
        return page;
    }

    Page generatedField(String owner, String id, String name, boolean state) {
        var page = new Page(owner, "@" + key("6502/" + owner + "/" + id));
        define(page, new Member(page.member, id, name, state ? Op.STATE : Op.RESULT, false));
        return page;
    }

    public void change(Page page, String id, String name, boolean hidden) {
        Member m = definition(page);
        if (m == null || m.device() && (hidden || !id.equals("output")))
            throw new IllegalArgumentException("设备输出不可隐藏或改 ID");
        define(page, new Member(m.key, id, name, m.type, hidden, m.relay));
    }

    private void define(Page page, Member m) {
        if (edits.draft != null && !page.owner.equals(CombinationTemplate.SELF))
            throw new IllegalArgumentException("角色仅允许覆盖 output 图");
        if (!combinations.canEdit(page)
                || combinations.pins(page.owner).values().stream()
                        .anyMatch(i -> i.id().equals(m.id())))
            throw new IllegalArgumentException("成员已接管或 ID 重复");
        if (!objects.containsKey(page.owner)
                || plan.external.contains(page.owner)
                || m.name.isBlank()
                || m.id.isBlank()
                || !m.device() && m.id.equals("output")
                || fields(page.owner).stream()
                        .anyMatch(a -> !a.key.equals(m.key) && a.id.equals(m.id)))
            throw new IllegalArgumentException("请填写名称和唯一 ID");
        edits.definitions.put(page.id(), m);
        refreshSchema(page.owner);
        definitions.computeIfAbsent(page.owner, k -> new LinkedHashMap<>()).put(m.key, m);
    }

    public void delete(Page page) {
        if (!combinations.canEdit(page)) throw new IllegalArgumentException("请在模板中编辑");
        if (page.member.equals("output")) throw new IllegalArgumentException("设备输出不可删除");
        edits.definitions.remove(page.id());
        edits.directionOutlets.remove(page.id());
        edits.departureOutlets.remove(page.id());
        edits.graphs.remove(page.id());
        if (!page.member.startsWith("@")) edits.removed.add(page.id());
        rebuild();
    }

    public String folder(String name) {
        String id = UUID.randomUUID().toString();
        edits.folders.put(id, name);
        return id;
    }

    public void removeFolder(String folder) {
        edits.folders.remove(folder);
        edits.placement.values().removeIf(folder::equals);
    }

    private Set<String> group(String seed, Kind kind, String area, String title) {
        String id = key(seed);
        objects.putIfAbsent(id, new Device(id, kind, area, title, null));
        return automatic.computeIfAbsent(id, k -> new Group(kind, title, new LinkedHashSet<>()))
                .members;
    }

    public String name(String id) {
        Device item = objects.get(id);
        return edits.names.getOrDefault(
                id,
                item == null ? "失效 " + id.substring(0, Math.min(6, id.length())) : item.title());
    }

    public int provedExit(String site, java.util.function.BiPredicate<String, String> on) {
        var fork = plan.measured.get(site);
        if (fork == null || fork.exits().isEmpty()) return -1;
        var drives = plan.drives(site);
        if (drives.size() != fork.exits().size() - 1) return -1;
        int exit = 0;
        for (int i = 0; i < drives.size(); i++) {
            String d = drives.get(i);
            boolean n = on.test(d, "定位表示"), r = on.test(d, "反位表示");
            if (n == r || !on.test(d, "反馈有效") || on.test(d, "失表示") || on.test(d, "转换中")) return -1;
            boolean towardRight = (i < fork.normal()) != r;
            if (towardRight) {
                if (exit != i) return -1;
                exit++;
            }
        }
        return exit;
    }

    public String bladeName(String drive, String arm) {
        var fork = plan.measured.get(plan.sites.get(drive));
        int slot = plan.machineSlots.get(drive);
        boolean right = (slot < fork.normal()) == arm.equals(plan.arms.get(drive).getFirst());
        return "通向" + fork.outlet(right ? slot + 1 : slot);
    }

    /** Derived normal arm of forks without survey data; rebuilt with the station topology. */
    final Map<String, String> straightNormal = new HashMap<>();

    public String normal(String id) {
        var arms = plan.arms.get(id);
        return straightNormal.getOrDefault(id, arms.isEmpty() ? "" : arms.getFirst());
    }

    public String describe(String id) {
        Device d = objects.get(id);
        if (d == null) return name(id);
        String prefix = plan.external.contains(id) ? "外部 · " : "";
        return prefix
                + name(id)
                + (d.area().isEmpty() || d.area().equals(id) ? "" : "  /  " + name(d.area()));
    }

    public void addRoute(String route) {
        station.add(route);
        rebuild();
    }

    public void deleteRoute(String route) {
        if (!enabledRoutes.contains(route)) throw new IllegalArgumentException("请选择站内进路");
        station.delete(route);
        rebuild();
    }

    private String endpoints(String route) {
        var w = plan.ways.get(route);
        return w.from() + "/" + w.to();
    }

    public boolean basic(String route) {
        return route.equals(edits.basic.get(endpoints(route)));
    }

    public void makeBasic(String route) {
        if (!enabledRoutes.contains(route)) throw new IllegalArgumentException("进路未编入");
        edits.basic.put(endpoints(route), route);
    }

    public String addGroup(Kind kind, String name) {
        if (kind != Kind.ROUTES
                && kind != Kind.SIGNAL_SECTION
                && kind != Kind.TRACKS
                && kind != Kind.BUTTON
                && kind != Kind.COMBINATION) throw new IllegalArgumentException();
        if (name.isBlank()) throw new IllegalArgumentException("请输入名称");
        String id = UUID.randomUUID().toString();
        edits.groups.put(id, new Group(kind, name, new LinkedHashSet<>()));
        rebuild();
        return id;
    }

    public List<String> codeRecipients(String id) {
        if (objects.get(id).kind() == Kind.SIGNAL_SECTION)
            return members(id).stream().filter(plan.devices::containsKey).toList();
        return sectionOf.containsKey(id) ? List.of() : List.of(id);
    }

    public void addTracks(String section, Collection<String> tracks) {
        var group = edits.groups.get(section);
        if (group == null || group.kind != Kind.SIGNAL_SECTION)
            throw new IllegalArgumentException("请选择信号区段");
        for (String id : tracks) {
            if (!eligible(section).contains(id) || plan.external.contains(id))
                throw new IllegalArgumentException("请拖入本地绝缘区段");
            String owner = sectionOf.get(id);
            if (owner != null && !owner.equals(section))
                throw new IllegalArgumentException(name(id) + " 已属于 " + name(owner));
            if (!combinations.canEdit(new Page(id, "output")))
                throw new IllegalArgumentException(name(id) + " 已由组合控制发码");
        }
        group.members.addAll(tracks);
        rebuild();
    }

    public void member(String group, String member) {
        if (edits.groups.containsKey(group)
                && edits.groups.get(group).kind == Kind.SIGNAL_SECTION) {
            if (edits.groups.get(group).members.remove(member)) rebuild();
            else addTracks(group, List.of(member));
            return;
        }
        var g = edits.groups.get(group);
        if (g == null
                || (g.kind != Kind.ROUTES && g.kind != Kind.TRACKS)
                || !eligible(group).contains(member)) throw new IllegalArgumentException("成员类型不符");
        if (!g.members.remove(member)) g.members.add(member);
    }

    public List<String> eligible(String group) {
        return objects.get(group).kind() == Kind.ROUTES
                ? plan.of(Kind.ROUTE).stream().filter(enabledRoutes::contains).toList()
                : plan.of(Kind.TRACK);
    }

    public List<String> members(String id) {
        var g = edits.groups.getOrDefault(id, automatic.get(id));
        return g == null ? plan.members.getOrDefault(id, List.of()) : List.copyOf(g.members);
    }

    public List<String> ranges(String id) {
        if (partWays.containsKey(id))
            return List.of("本段", "紧前一段", "紧后一段", "此前全部经由段", "此后全部经由段", "全部经由段", "仍持有的区段");
        if (plan.ways.containsKey(id))
            return plan.ways.get(id).block()
                    ? List.of("本闭塞分区", "前方分区", "后方分区")
                    : List.of("全部经由段", "仍持有的区段");
        return List.of();
    }

    public List<String> scope(String id, String range) {
        if (range.isEmpty()) return members(id);
        if (!ranges(id).contains(range)) return List.of();
        String route = partWays.getOrDefault(id, id);
        var tracks = plan.ways.get(route).tracks();
        int i = tracks.indexOf(partTracks.getOrDefault(id, ""));
        return switch (range) {
            case "本段" -> List.of(tracks.get(i));
            case "紧前一段" -> i > 0 ? List.of(tracks.get(i - 1)) : List.of();
            case "紧后一段" -> i + 1 < tracks.size() ? List.of(tracks.get(i + 1)) : List.of();
            case "此前全部经由段" -> tracks.subList(0, i);
            case "此后全部经由段" -> tracks.subList(i + 1, tracks.size());
            case "前方分区", "后方分区" -> {
                var next =
                        plan.next(id, range.equals("前方分区")).stream()
                                .filter(t -> plan.ways.get(t).block())
                                .toList();
                yield next.size() == 1 ? members(next.getFirst()) : List.of();
            }
            default -> tracks;
        };
    }

    public boolean grouped(Node node) {
        return grouped(node, node.port);
    }

    public boolean grouped(Node node, String port) {
        var d = objects.get(node.target);
        return !node.range.isEmpty()
                || d != null
                        && switch (d.kind()) {
                            case ROUTES, TRACKS, BLOCK, STOCK ->
                                    definition(new Page(node.target, port)) == null;
                            default -> false;
                        };
    }

    public List<String> readPorts(String target, String range) {
        if (range.isEmpty()) return ports(target);
        return trackPorts();
    }

    private List<String> trackPorts() {
        return List.of("空闲", "占用", "接收有效", "锁闭", "解锁", "保护", "有效");
    }

    public Set<String> spanIds(String id) {
        var ids = new LinkedHashSet<String>();
        var w = plan.ways.get(id);
        if (w != null) {
            ids.addAll(w.spans());
            return ids;
        }
        Set<String> tracks = new HashSet<>(members(id));
        tracks.add(partTracks.getOrDefault(id, id));
        for (String m : members(id))
            if (plan.ways.containsKey(m)) ids.addAll(plan.ways.get(m).spans());
        for (var s : plan.spans.values())
            if (tracks.contains(s.track()) || id.equals(s.area())) ids.add(s.id());
        return ids;
    }

    public static String pair(String a, String b) {
        return a.compareTo(b) < 0 ? a + "/" + b : b + "/" + a;
    }

    public void enemy(String a, String b) {
        if (a.equals(b)) throw new IllegalArgumentException("不能与自身敌对");
        var p = pair(a, b);
        if (!edits.enemies.remove(p)) edits.enemies.add(p);
        rebuild();
    }

    public Map<String, List<String>> conflicts(String id) {
        return conflicts(id, station.data.routes.get(id));
    }

    public Map<String, List<String>> conflicts(String id, StationDesign.Route design) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        var a = plan.ways.get(id);
        if (a == null) return out;
        var required = station.required(a, design);
        for (var b : plan.ways.values()) {
            if (b.block() || b.id().equals(id) || !enabledRoutes.contains(b.id())) continue;
            var why = new ArrayList<String>();
            if (a.from().equals(b.from())) why.add("共用始端 " + name(a.from()));
            for (var t : a.tracks()) if (b.tracks().contains(t)) why.add("共用 " + name(t));
            for (var p : a.points().keySet())
                if (b.points().containsKey(p))
                    why.add(
                            name(p)
                                    + (a.points().get(p).equals(b.points().get(p))
                                            ? " 共用"
                                            : " 位置相反"));
            station.required(b)
                    .forEach(
                            (point, reverse) -> {
                                if (required.containsKey(point)
                                        && !required.get(point).equals(reverse)
                                        && !(a.points().containsKey(point)
                                                && b.points().containsKey(point)))
                                    why.add(name(point) + " 防护或联动岔位相反");
                            });
            if (edits.enemies.contains(pair(id, b.id()))) why.add("手工整条敌对");
            if (!why.isEmpty()) out.put(b.id(), why);
        }
        return out;
    }

    // Derived from the current test sample. These pins have no independent test switch.
    static String observedPort(String port) {
        return switch (port) {
            case "按下已知" -> "按下";
            case "占用已知" -> RailwayPorts.RX_VALID;
            default -> null;
        };
    }

    // 异常时占用接点也闭合，只有接收有效才能证明分路状态已知。
    static boolean inputKnown(String source, LogicGraph.Value value) {
        if (RailwayPorts.RX_VALID.equals(source)) return value == LogicGraph.Value.ON;
        return value != null && value != LogicGraph.Value.UNKNOWN;
    }

    boolean derivedInput(String id, String port) {
        var device = objects.get(id);
        return RouteIndicator.feedbackIndex(port) >= 0
                || observedPort(port) != null
                || device != null && device.kind() == Kind.SIGNAL_SECTION;
    }

    public List<String> inputs(String id) {
        if (!objects.containsKey(id)) return List.of();
        var list =
                new ArrayList<>(
                        switch (objects.get(id).kind()) {
                            case AREA -> List.of("允许发车", "允许接车", "方向", "上行", "下行", "接近", "离去");
                            case SIGNAL -> List.of("开放", "关闭", "允许", "有效", "主灯丝断丝");
                            case POINTS ->
                                    List.of(
                                            "定位表示", "反位表示", "失表示", "静止", "转换中", "定位请求", "反位请求",
                                            "未指定", "锁闭请求", "锁闭表示", "解锁表示", "锁闭未知", "操纵受限", "反馈有效",
                                            "单锁");
                            case TRACK, SIGNAL_SECTION, JOINT, TRACKS, STOCK, BLOCK -> trackPorts();
                            case ROUTE, ROUTES ->
                                    List.of(
                                            "请求",
                                            "分配",
                                            "保持",
                                            "开放",
                                            "持锁",
                                            "封锁",
                                            "正常驶入",
                                            "异常",
                                            "已交还",
                                            "次架开放",
                                            "接续全部直向",
                                            "接续侧向均≥18号");
                            case BUTTON -> List.of("按下", "按下已知");
                            case AXLE_COUNTER -> List.of("计轴正常", "计轴空闲", "计轴占用");
                            case TERMINAL, BUS, COMBINATION, INDICATOR -> List.<String>of();
                        });
        if (partWays.containsKey(id)) list.addAll(List.of("持有", "已交还"));
        else if (objects.get(id).kind() == Kind.TRACK) list.add("占用已知");
        if (objects.get(id).kind() == Kind.SIGNAL) {
            list.addAll(ObjectSchema.ASPECTS);
            var gate = plan.signals.get(id);
            if (plan.external.contains(id) && gate != null && gate.entry())
                list.add(LinePorts.DIR_FEEDBACK);
            list.addAll(lamps(id));
            int fitted = RouteIndicator.mounted(departure(id).directions());
            for (int i = 0; i < RouteIndicator.LENSES; i++)
                if ((fitted & 1 << i) != 0) list.add(RouteIndicator.feedback(i));
        }
        if (objects.get(id).kind() == Kind.ROUTE) list.remove("请求");
        return list;
    }

    public List<String> ports(String id) {
        return visiblePorts(id, id, "");
    }

    public List<String> visiblePorts(String owner, String id, String range) {
        if (!range.isEmpty()) return trackPorts();
        return List.copyOf(schema(id).readable(owner.equals(id)).fields().keySet());
    }

    public ObjectSchema schema(String id) {
        var cached = schemas.get(id);
        if (cached != null) return cached;
        var computed = RailwayPorts.describe(this, id);
        var existing = schemas.putIfAbsent(id, computed);
        return existing != null ? existing : computed;
    }

    void refreshSchema(String id) {
        schemas.remove(id);
        departures.remove(id);
    }

    public boolean readable(String owner, String target, String port) {
        if (!objects.containsKey(target)) return false;
        var field = schema(target).members().get(port);
        return field != null
                && field.readable(owner.equals(target))
                && field.type() == GraphType.Scalar.BOOL;
    }

    public LogicGraph graph(Page page) {
        var manual = combinations.graph(page);
        if (manual != null) return manual;
        if (combinations.inputs.containsKey(page.id())) {
            var g = new LogicGraph();
            g.add(Op.RESULT, page.owner(), page.member(), 220, 40);
            return g;
        }
        var cached = defaults.get(page);
        if (cached != null) return cached;
        var computed = DesignTemplates.make(this, page);
        var existing = defaults.putIfAbsent(page, computed);
        return existing != null ? existing : computed;
    }

    public record Reference(Page page, int node, String title) {}

    public List<Page> pages() {
        var list = new ArrayList<Page>();
        definitions.forEach(
                (owner, fields) -> {
                    if (objects.containsKey(owner))
                        for (String key : fields.keySet()) {
                            var page = new Page(owner, key);
                            if (!combinations.placeholder(page)) list.add(page);
                        }
                });
        return list;
    }

    public List<Reference> references(String target, String key) {
        var result = new ArrayList<Reference>();
        if (edits.draft != null && key == null && edits.draft.roles.containsKey(target)) {
            for (var ref : RoleUsage.inspect(edits.draft, edits.graphs, target).references) {
                boolean circuit = CircuitBoard.isTap(ref.page());
                var page =
                        circuit
                                ? new Page(CombinationTemplate.SELF, ref.page())
                                : Page.parse(ref.page());
                var m = definition(page);
                if (!circuit && m == null) continue;
                String name = circuit ? ref.page().substring(1) : m.name();
                String row = ref.row() == 0 ? "" : " 第" + ref.row() + "行";
                result.add(
                        new Reference(
                                page,
                                ref.node(),
                                name + row + " · " + ref.action() + " " + ref.field()));
            }
            return result;
        }
        if (key != null) {
            var page = new Page(target, key);
            var input = combinations.connected(page);
            if (input != null) result.add(new Reference(
                    page, input.output().id, name(target) + " · " + portName(target, key)));
        }
        for (var page : pages()) {
            var g = graph(page);
            var used = g.connections();
            for (var n : g.nodes) {
                if (n.op != Op.READ || !target.equals(n.target)) continue;
                var reads = n.reads(used);
                if (reads.isEmpty() || key != null && (!n.range.isEmpty() || !reads.contains(key)))
                    continue;
                result.add(
                        new Reference(
                                page, n.id, name(page.owner) + " · " + definition(page).name));
            }
        }
        bus.boards.forEach(
                (owner, b) ->
                        b.circuits.forEach(
                                (id, c) -> {
                                    var used = c.connections();
                                    for (var n : c.logic.nodes)
                                        if (n.op == Op.READ
                                                && bus.target(owner, n.target).equals(target)
                                                && n.reads(used).stream()
                                                        .anyMatch(
                                                                s ->
                                                                        key == null
                                                                                || combinations
                                                                                        .mapped(
                                                                                                owner,
                                                                                                n.target,
                                                                                                s)
                                                                                        .equals(
                                                                                                key)))
                                            result.add(
                                                    new Reference(
                                                            new Page(owner, "%" + id),
                                                            n.id,
                                                            name(owner) + " · " + id));
                                }));
        return result;
    }

    public List<String> check() {
        var errors = new ArrayList<>(plan.warnings);
        errors.addAll(combinations.missing);
        errors.addAll(bus.issues);
        try {
            TerminalPorts.validate(this, TerminalPorts.Stage.CHECK);
        } catch (IllegalArgumentException invalid) {
            errors.add(invalid.getMessage());
        }
        for (var g : edits.groups.entrySet())
            if (g.getValue().kind == Kind.ROUTES
                    || g.getValue().kind == Kind.TRACKS
                    || g.getValue().kind == Kind.SIGNAL_SECTION) {
                if (g.getValue().members.isEmpty()) errors.add("空组 " + name(g.getKey()));
                for (var id : g.getValue().members)
                    if (!eligible(g.getKey()).contains(id))
                        errors.add(name(g.getKey()) + " 成员失效 " + name(id));
            }
        for (var e : station.ends.values()) {
            if (!station.manages(e.area())) continue;
            var axleIssue = station.axleProblem(e.gate());
            if (!axleIssue.isEmpty()) errors.add(axleIssue);
        }
        for (var issue : Station6502.blockProblems(this)) errors.add(issue.getMessage());
        for (String id : enabledRoutes) {
            var w = plan.ways.get(id);
            var route = station.data.routes.get(id);
            var circuit = station.circuitProblem(w);
            if (!circuit.isEmpty()) errors.add(name(id) + " · " + circuit);
            var departure = station.departureProblem(w);
            if (!departure.isEmpty()) errors.add(name(id) + " · " + departure);
            var conflict = station.pairConflict(w);
            if (!conflict.isEmpty()) errors.add(name(id) + " · " + conflict);
            if (!station.allowed(w)) errors.add(name(id) + " · 站端未允许反向运行");
            for (var k : route.guards().keySet())
                if (!plan.arms.containsKey(k) || w.points().containsKey(k))
                    errors.add(name(id) + " · 防护道岔失效 " + name(k));
            for (var k : route.followers().keySet())
                if (!plan.arms.containsKey(k)
                        || w.points().containsKey(k)
                        || route.guards().containsKey(k))
                    errors.add(name(id) + " · 带动道岔失效 " + name(k));
        }
        for (var p : edits.enemies)
            for (var id : p.split("/"))
                if (!plan.ways.containsKey(id) || !enabledRoutes.contains(id))
                    errors.add("整条敌对失效 " + name(id));
        for (var key : edits.graphs.keySet())
            if (definition(Page.parse(key)) == null
                    && !(Page.parse(key).member.equals("output")
                            && sectionOf.containsKey(Page.parse(key).owner)))
                errors.add("图的对象已失效 " + key);
        for (var page : pages()) {
            var g = graph(page);
            var label = name(page.owner) + " · " + definition(page).name;
            for (String error : g.errors()) errors.add(label + " " + error);
            var connected = g.connections();
            for (var n : g.nodes) {
                String prefix = label + " #" + n.id + " ";
                if (n.op == Op.READ)
                    for (String state : n.reads(connected)) {
                        if (!visiblePorts(combinations.scope(page), n.target, n.range)
                                .contains(state))
                            errors.add(
                                    prefix
                                            + "缺少或隐藏 "
                                            + name(n.target)
                                            + " · "
                                            + portName(n.target, state));
                        if (grouped(n, state)) {
                            var members = scope(n.target, n.range);
                            if (members.isEmpty()) errors.add(prefix + "成员范围为空或不唯一");
                            for (String member : members)
                                if (!readable(page.owner, member, state)
                                        || n.also.stream()
                                                .anyMatch(a -> !readable(page.owner, member, a)))
                                    errors.add(prefix + "缺少成员状态 " + name(member) + " · " + state);
                        }
                    }
                if (n.op == Op.LAMP || n.op == Op.CODE) {
                    var device = schema(page.owner);
                    for (int i = 0; i < n.rows.size(); i++) {
                        var r = n.rows.get(i);
                        if (n.op == Op.LAMP && !validLamp(page.owner, r.code()))
                            errors.add(prefix + "第 " + (i + 1) + " 行灯位不存在或重复 " + r.code());
                        if (n.op == Op.CODE && !device.commands().accepts(r.band(), r.code()))
                            errors.add(prefix + "第 " + (i + 1) + " 行发码无效 " + r.code());
                    }
                }

            }
        }
        errors.addAll(new DesignTrial().cycles(this));
        return errors;
    }

    public List<String> lamps(String signal) {
        if (edits.draft != null) return combinations.sampleLamps(signal);
        var g = plan.signals.get(signal);
        return g == null ? List.of() : ObjectSchema.lamps(g.configuration());
    }

    public boolean validLamp(String signal, String text) {
        return schema(signal).resolveLamps(text).isPresent();
    }

    public List<String> diff(InterlockingProject replacement) {
        var lines = new ArrayList<String>();
        for (var id : objects.keySet()) {
            if (!replacement.objects.containsKey(id)) lines.add("移除 " + describe(id));
            else if (!members(id).equals(replacement.members(id))
                    || !name(id).equals(replacement.name(id))
                    || !Objects.equals(plan.signals.get(id), replacement.plan.signals.get(id))
                    || !Objects.equals(plan.ways.get(id), replacement.plan.ways.get(id))
                    || !Objects.equals(plan.joints(id), replacement.plan.joints(id))
                    || !Objects.equals(plan.arms.get(id), replacement.plan.arms.get(id))
                    || plan.external.contains(id) != replacement.plan.external.contains(id))
                lines.add("变更 " + describe(id));
        }
        for (var id : replacement.objects.keySet())
            if (!objects.containsKey(id)) lines.add("新增 " + replacement.describe(id));
        var previous = new HashSet<>(check());
        for (String issue : replacement.check())
            if (!previous.contains(issue)) lines.add("待处理 " + issue);
        return lines;
    }
}
