package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.RelayPlan.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.AreaKind;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.SwitchZones;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import java.util.*;

/** Immutable for the life of one print run. All addresses refer to instances, not templates. */
final class RelayCompiler {
    final InterlockingProject project;
    final Map<Page, Winding> coils = new LinkedHashMap<>(), outputs = new LinkedHashMap<>();
    final Map<Page, Expr> logic = new LinkedHashMap<>();
    final Map<CircuitNetwork.Source, Expr> supply = new LinkedHashMap<>();
    final Map<Page, ExternalRead> externalReads = new LinkedHashMap<>();
    final List<ExternalWrite> externalWrites = new ArrayList<>();
    final List<AxleBinding> axleBindings = new ArrayList<>();
    final List<StandardPorts.PortBindingDescriptor> portBindings = new ArrayList<>();
    StationTelemetry.StandardIndications indications = StationTelemetry.StandardIndications.EMPTY;
    final Map<Page, Integer> counts = new LinkedHashMap<>();
    final Map<Page, Set<Page>> uses = new LinkedHashMap<>();
    final Map<Page, List<Socket>> sockets = new LinkedHashMap<>();
    final Map<String, List<Socket>> modules = new LinkedHashMap<>();
    final List<Socket> list = new ArrayList<>();
    final List<String> terminals = new ArrayList<>();
    final Map<String, DepartureDisplay> departures = new LinkedHashMap<>();
    final Map<String, List<Page>> indicators = new LinkedHashMap<>();
    final Map<String, Integer> rackOf = new HashMap<>();
    final List<Td5Layout> panels;
    final Map<Integer, List<Socket>> rackSockets = new HashMap<>();
    private record PendingWrite(
            Page page,
            ChannelKey channel,
            String sourceOwner,
            String terminalDevice,
            Expr expr) {}

    private final List<PendingWrite> pendingWrites = new ArrayList<>();
    private final Map<Page, Expr> expressions = new LinkedHashMap<>();
    private final Set<Page> deferred = new LinkedHashSet<>();
    private final Set<Page> visiting = new LinkedHashSet<>();
    private final Map<Page, Integer> reads = new HashMap<>();
    int racks;

    static int rackNumber(int rack) {
        int row = rack / 4;
        return (row + 1) * 10 + (row % 2 == 0 ? 1 + rack % 4 : 4 - rack % 4);
    }

    static String size(Td5Layout p) {
        return "需要至少 " + PanelSurface.width(p) + "x" + PanelSurface.height(p) + " 大小的控制盘";
    }

    List<LinePorts.Link> lineLinks = List.of();

    RelayCompiler(InterlockingProject p) {
        project = p;
        if (!p.edits.blockCabinet) {
            for (var route : p.enabledRoutes) {
                var issue = p.station.circuitProblem(p.plan.ways.get(route));
                if (!issue.isEmpty()) throw new IllegalArgumentException(p.name(route) + " · " + issue);
            }
        }
        TerminalPorts.validate(p, TerminalPorts.Stage.COMPILE);
        panels = List.copyOf(p.edits.panels.values());
        for (var d : p.plan.devices.values())
            if ((d.kind() == Kind.TRACK
                            || d.kind() == Kind.POINTS
                            || d.kind() == Kind.SIGNAL
                            || d.kind() == Kind.TERMINAL)
                    && !p.plan.external.contains(d.id())
                    && (!p.edits.blockCabinet || d.kind() == Kind.TERMINAL
                            && p.station.ends.values().stream().anyMatch(end ->
                                    p.station.profile(end.gate()).outside()
                                    && p.station.terminal(end.gate()) != null
                                    && p.station.terminal(end.gate()).id().toString().equals(d.id()))))
                terminals.add(d.id());
        for (var k : p.pages()) {
            if (p.edits.blockCabinet && !p.edits.instances.containsKey(k.owner())) continue;
            var m = p.definition(k);
            var out = p.graph(k).output();
            var kind = m.relayKind(p.combinations.templateCode(k.owner()), out);
            if (m.device()
                    || m.state() && !p.combinations.origin(k).equals("默认")
                    || m.type() == Op.RESULT && kind.physical()
                    || p.panelElements.containsKey(k.owner()) && p.edits.graphs.containsKey(k.id()))
                compile(k);
        }
        compileIndicators();
        compileStandardIndications();
        // Bus contacts and supplies are part of the same plant as the vertical logic.
        p.bus.network
                .sources()
                .forEach(
                        s -> {
                            var g = p.bus.board(s.owner()).circuits.get(s.circuit()).logic;
                            supply.put(s, build(s.owner(), g, s.node(), true, new HashMap<>()));
                        });
        compileExternalBindings();
        if (!p.edits.blockCabinet) publishLinePorts();
        compileAxleBindings();
        while (!deferred.isEmpty()) {
            var k = deferred.iterator().next();
            deferred.remove(k);
            compile(k);
        }
        coils.replaceAll((k, w) -> wire(w));
        outputs.replaceAll((k, w) -> wire(w));
        supply.replaceAll(
                (s, e) -> wire(new Page(s.owner(), "%" + s.circuit() + " #" + s.node()), e));
        for (var pw : pendingWrites)
            externalWrites.add(
                    new ExternalWrite(
                            pw.channel(),
                            pw.sourceOwner(),
                            pw.terminalDevice(),
                            wire(pw.page(), pw.expr())));
        pendingWrites.clear();
        for (var k : new ArrayList<>(expressions.keySet()))
            if (p.panelElements.containsKey(k.owner())) link(k);
        for (var display : departures.values())
            for (var page : display.exits().keySet()) if (expressions.containsKey(page)) link(page);
        for (var page : indicationPages(indications))
            if (expressions.containsKey(page)) link(page);
        arrange();
        compilePortBindings();
        expressions.clear();
        reads.clear();
    }

    /** Publish interval occupancy and station entry repeater ports on entry terminal anchors. */
    private void publishLinePorts() {
        var owned = new LinkedHashSet<>(terminals);
        var wiring = LinePorts.wiring(project, owned);
        lineLinks = wiring.links();
        for (var lw : wiring.writes()) {
            if (project.definition(lw.page()) != null) compile(lw.page());
            reads.merge(lw.page(), 1, Integer::sum);
            pendingWrites.add(
                    new PendingWrite(
                            lw.page(),
                            lw.channel(),
                            lw.sourceOwner(),
                            lw.terminalDevice(),
                            Expr.read(lw.page())));
        }
        for (var entry : LinePorts.repeaterReads(project, owned).entrySet()) {
            var page = entry.getKey();
            var ch = entry.getValue();
            externalReads.putIfAbsent(
                    page, new ExternalRead(page, ch, false, false, true));
        }
    }

    private void compileExternalBindings() {
        var p = project;
        for (var entry : p.edits.externalBindings.entrySet()) {
            String pageId = entry.getKey();
            var binding = entry.getValue();
            var k = Page.parse(pageId);
            var pin = p.combinations.inputs.get(pageId);
            if (pin == null)
                throw new IllegalArgumentException("跨工程绑定必须对应已存在的输入口: " + pageId);
            if (!binding.terminalDevice().isEmpty()
                    && !p.objects.containsKey(binding.terminalDevice()))
                throw new IllegalArgumentException(
                        "跨工程绑定引用了不存在的现场设备: " + binding.terminalDevice());
            if (binding.subscribe()) {
                externalReads.putIfAbsent(
                        k,
                        new ExternalRead(
                                k,
                                binding.channel(),
                                pin.all(),
                                pin.initial(),
                                binding.requireLinked()));
            }
            if (binding.publish()) {
                for (var driver : p.combinations.drivers.getOrDefault(k, List.of())) {
                    var g = p.graph(driver);
                    var out = g.output();
                    int idx = out.bindings.indexOf(k.member());
                    if (idx >= 0 && out.sources.get(idx) != 0) {
                        var expr =
                                build(driver.owner(), g, out.sources.get(idx), false, new HashMap<>());
                        pendingWrites.add(
                                new PendingWrite(
                                        k,
                                        binding.channel(),
                                        driver.owner(),
                                        binding.terminalDevice(),
                                        expr));
                    }
                }
            }
        }
    }

    private void compileAxleBindings() {
        var p = project;
        for (var e : p.station.ends.values()) {
            if (!p.station.manages(e.area()) || !p.station.profile(e.gate()).axle()) continue;
            var terminal = p.station.terminal(e.gate());
            if (terminal == null || terminal.head() == null)
                throw new IllegalArgumentException("缺本站计轴接线");
            int before = axleBindings.size();
            for (var entry : p.edits.externalBindings.entrySet()) {
                var channel = entry.getValue().channel();
                if (channel.local() == null
                        || channel.local().port() != ChannelKey.Port.AXLE
                        || !channel.local().terminalId().equals(terminal.id())) continue;
                var page = Page.parse(entry.getKey());
                if (!page.member().equals("#axleHealthy")) continue;
                var owner = page.owner();
                axleBindings.add(
                        new AxleBinding(
                                channel,
                                terminal.id().toString(),
                                terminal.intoPositive(),
                                page,
                                new Page(owner, "#axleClear"),
                                new Page(owner, "#axleOccupied"),
                                terminal.head().id(),
                                new Page(owner, "@RST_CMD")));
            }
            if (axleBindings.size() != before + 1) throw new IllegalArgumentException("计轴柜缺失或重复");
        }
    }

    private void compileIndicators() {
        for (String s : terminals) {
            if (!project.plan.signals.containsKey(s)) continue;
            var display = project.departure(s);
            if (display == DepartureDisplay.EMPTY) continue;
            display.check(project, s);
            display.exits().keySet().forEach(this::compile);
            departures.put(s, display);
            if (!display.indicated().isEmpty()) indicators.put(s, display.indicated());
        }
    }

    private void compile(Page k) {
        if (coils.containsKey(k) || outputs.containsKey(k) || expressions.containsKey(k)) return;
        var p = project;
        var m = p.definition(k);
        if (m == null || p.combinations.placeholder(k)) return;
        var g = p.graph(k);
        var out = g.output();
        var kind = m.relayKind(p.combinations.templateCode(k.owner()), out);
        boolean coil = m.state() || m.type() == Op.RESULT && kind.physical();
        if (m.state()) coils.put(k, new Winding(k, Output.copy(out, kind), List.of()));
        if (!visiting.add(k))
            throw new IllegalArgumentException("循环引用 " + p.name(k.owner()) + " · " + m.id());
        var memo = new HashMap<Integer, Expr>();
        var lines = new ArrayList<Expr>();
        for (int i : out.sources)
            lines.add(
                    i == 0 && m.state()
                            ? Expr.OPEN
                            : build(p.combinations.scope(k), g, i, false, memo));
        if (coil) coils.put(k, new Winding(k, Output.copy(out, kind), List.copyOf(lines)));
        else if (m.type() == Op.RESULT) expressions.put(k, lines.getFirst());
        else if (m.device()) outputs.put(k, new Winding(k, Output.copy(out, kind), List.copyOf(lines)));
        visiting.remove(k);
    }

    private Expr build(String owner, LogicGraph g, int id, boolean bus, Map<Integer, Expr> memo) {
        if (id == 0) return Expr.UNKNOWN;
        if (memo.containsKey(id)) return memo.get(id);
        var n = g.get(id);
        if (n == null) return Expr.UNKNOWN;
        memo.put(id, Expr.UNKNOWN);
        var in = n.sources.stream().map(i -> build(owner, g, i, bus, memo)).toList();
        Expr expr =
                switch (n.op) {
                    case TRUE -> Expr.LIVE;
                    case FALSE -> Expr.OPEN;
                    case NOT -> in.getFirst().inverse();
                    case XOR -> exclusive(in);
                    case AND, OR -> Expr.join(n.op, in);
                    case READ -> {
                        var port =
                                bus
                                        ? project.combinations.mapped(owner, n.target, n.state(id))
                                        : n.state(id);
                        var target = bus ? project.bus.target(owner, n.target) : n.target;
                        if (!project.objects.containsKey(target)) yield Expr.UNKNOWN;
                        if (!project.grouped(n, port)) yield read(owner, target, port);
                        var members = new ArrayList<Expr>();
                        var held = new ArrayList<Expr>();
                        boolean all =
                                n.combine.equals("全部") || n.combine.isEmpty() && port.equals("空闲");
                        for (String member : project.scope(target, n.range)) {
                            var terms = new ArrayList<Expr>();
                            terms.add(read(owner, member, port));
                            for (String also : n.also) terms.add(read(owner, member, also));
                            var test = Expr.join(Op.AND, terms);
                            if (n.range.equals("仍持有的区段")) {
                                String way = project.partWays.getOrDefault(target, target);
                                var hold =
                                        read(
                                                owner,
                                                cn.kycraft.kuayue.interlocking.plan
                                                        .InterlockingPlan.key(
                                                        "part/" + way + "/" + member),
                                                "持有");
                                held.add(hold);
                                test =
                                        Expr.join(
                                                all ? Op.OR : Op.AND,
                                                List.of(all ? hold.inverse() : hold, test));
                            }
                            members.add(test);
                        }
                        if (!held.isEmpty()) {
                            // An empty group proves neither "all" nor "any".
                            var any = Expr.join(Op.OR, held);
                            members.add(
                                    all
                                            ? Expr.join(Op.OR, List.of(any, Expr.UNKNOWN))
                                            : Expr.join(
                                                    Op.AND, List.of(any.inverse(), Expr.UNKNOWN)));
                        }
                        yield Expr.join(all ? Op.AND : Op.OR, members);
                    }
                    default -> in.isEmpty() ? Expr.UNKNOWN : in.getFirst();
                };
        memo.put(id, expr);
        return expr;
    }

    // Balanced expansion keeps an n-input XOR quadratic, rather than repeatedly doubling the
    // prefix.
    private static Expr exclusive(List<Expr> values) {
        if (values.isEmpty()) return Expr.UNKNOWN;
        if (values.size() == 1) return values.getFirst();
        int mid = values.size() / 2;
        var a = exclusive(values.subList(0, mid));
        var b = exclusive(values.subList(mid, values.size()));
        return Expr.join(
                Op.OR,
                List.of(
                        Expr.join(Op.AND, List.of(a, b.inverse())),
                        Expr.join(Op.AND, List.of(a.inverse(), b))));
    }

    private Expr read(String owner, String target, String port) {
        var p = project;
        if (!p.readable(owner, target, port)) return Expr.UNKNOWN;
        Page k = new Page(target, port);
        reads.merge(k, 1, Integer::sum);
        var pin = p.combinations.inputs.get(k.id());
        var ext = p.edits.externalBindings.get(k.id());
        if (pin != null
                && ext != null
                && ext.channel().local() != null
                && ext.channel().local().port() == ChannelKey.Port.AXLE) return Expr.read(k);
        if (pin != null && ext != null && ext.subscribe()) {
            externalReads.putIfAbsent(
                    k,
                    new ExternalRead(
                            k, ext.channel(), pin.all(), pin.initial(), ext.requireLinked()));
            return Expr.read(k);
        }
        if (pin != null && !expressions.containsKey(k)) {
            if (!visiting.add(k))
                throw new IllegalArgumentException("输入循环 " + p.name(target) + " · " + pin.name());
            var terms = new ArrayList<Expr>();
            for (var driver : p.combinations.drivers.getOrDefault(k, List.of())) {
                var g = p.graph(driver);
                var out = g.output();
                int idx = out.bindings.indexOf(port);
                if (idx >= 0 && out.sources.get(idx) != 0)
                    terms.add(
                            build(driver.owner(), g, out.sources.get(idx), false, new HashMap<>()));
            }
            expressions.put(
                    k,
                    terms.isEmpty()
                            ? pin.initial() ? Expr.LIVE : Expr.OPEN
                            : Expr.join(pin.all() ? Op.AND : Op.OR, terms));
            visiting.remove(k);
        } else if (pin == null && p.definition(k) != null) {
            if (p.definition(k).state()) deferred.add(k);
            else compile(k);
        } else if (pin == null && p.objects.get(target).kind() == Kind.SIGNAL_SECTION) {
            var group =
                    p.members(target).stream()
                            .map(track -> Expr.read(new Page(track, port)))
                            .toList();
            return Expr.join(
                    Set.of("空闲", "有效", "接收有效", "解锁").contains(port) ? Op.AND : Op.OR, group);
        }
        return Expr.read(k);
    }

    private Expr expand(Expr e) {
        if (e.ref() != null && expressions.containsKey(e.ref())) {
            if (reads.getOrDefault(e.ref(), 0) <= 1
                    && !project.panelElements.containsKey(e.ref().owner()))
                return expand(expressions.get(e.ref()));
            link(e.ref());
        }
        if (e.parts().isEmpty()) return e;
        var seq = e.parts().stream().map(this::expand).toList();
        return switch (e.op()) {
            case AND, OR -> Expr.join(e.op(), seq);
            case NOT -> seq.getFirst().inverse();
            default -> new Expr(e.op(), seq);
        };
    }

    private void link(Page k) {
        if (!logic.containsKey(k)) logic.put(k, wire(k, expressions.get(k)));
    }

    private Winding wire(Winding w) {
        return new Winding(
                w.page(), w.out(), w.rows().stream().map(e -> wire(w.page(), e)).toList());
    }

    private Expr wire(Page dst, Expr e) {
        return allocate(dst, expand(e));
    }

    private Expr allocate(Page dst, Expr e) {
        if (e.ref() != null && coils.containsKey(e.ref())) {
            uses.computeIfAbsent(e.ref(), k -> new LinkedHashSet<>()).add(dst);
            return new Expr(e.op(), e.ref(), e.parts(), counts.merge(e.ref(), 1, Integer::sum));
        }
        return e.parts().isEmpty()
                ? e
                : new Expr(e.op(), e.parts().stream().map(t -> allocate(dst, t)).toList());
    }

    String title(Page page) {
        var m = project.definition(page);
        if (m != null) return m.id();
        if (page.member().startsWith("%") && page.member().contains(" #"))
            return page.member().substring(1);
        return project.portName(page.owner(), page.member());
    }

    String code(String owner) {
        var instance = project.combinations.instances.get(owner);
        return instance == null
                ? project.name(owner)
                : project.edits.templates.get(instance.template()).name.split(" ")[0];
    }

    String host(String owner) {
        String target = project.combinations.master(owner);
        for (var b : project.edits.buses.values())
            if (b.children.containsKey(owner)) return b.children.get(owner).host;
        return target.isEmpty() ? owner : target;
    }

    private record ZoneSlot(int area, int zone) implements Comparable<ZoneSlot> {
        @Override
        public int compareTo(ZoneSlot other) {
            int c = Integer.compare(area, other.area);
            return c != 0 ? c : Integer.compare(zone, other.zone);
        }
    }

    private Map<String, ZoneSlot> resolveZones(Collection<String> owners) {
        var areaOrder = new LinkedHashMap<String, Integer>();
        for (var id : project.station.data.managedAreas)
            areaOrder.putIfAbsent(id.toString(), areaOrder.size());
        for (var s : project.sheets)
            if (s.id() != null) areaOrder.putIfAbsent(s.id().toString(), areaOrder.size());

        var deviceSlot = new HashMap<String, ZoneSlot>();
        var fSlot = new HashMap<String, ZoneSlot>();
        boolean multiStation = project.station.managedStationAreas().size() > 1;
        for (var e : areaOrder.entrySet()) {
            String areaId = e.getKey();
            int areaIdx = e.getValue();
            if (project.plan.areaKinds.get(areaId) != AreaKind.STATION) continue;
            String prefix =
                    multiStation && project.plan.devices.containsKey(areaId)
                            ? project.name(areaId)
                            : "";
            var zones = SwitchZones.decompose(project.plan, areaId, prefix, null);
            for (var z : zones) {
                var slot = new ZoneSlot(areaIdx, z.index());
                fSlot.put(InterlockingPlan.key(z.id() + "/F"), slot);
                for (var pt : z.points()) deviceSlot.putIfAbsent(pt, slot);
                for (var sig : z.signals()) deviceSlot.putIfAbsent(sig, slot);
                for (var trk : z.tracks()) deviceSlot.putIfAbsent(trk, slot);
            }
        }

        var slots = new HashMap<String, ZoneSlot>();
        for (String owner : owners) {
            if (code(owner).equals("F") && fSlot.containsKey(owner)) {
                slots.put(owner, fSlot.get(owner));
                continue;
            }
            String h = host(owner);
            if (deviceSlot.containsKey(h)) {
                slots.put(owner, deviceSlot.get(h));
                continue;
            }
            var dev = project.objects.get(h);
            if (dev != null && areaOrder.containsKey(dev.area()))
                slots.put(owner, new ZoneSlot(areaOrder.get(dev.area()), 0));
        }

        for (int pass = 0; pass < 6; pass++) {
            boolean progress = false;
            for (var e : project.combinations.instances.entrySet()) {
                String owner = e.getKey();
                var inst = e.getValue();
                if (slots.containsKey(owner)) {
                    var s = slots.get(owner);
                    for (var link : inst.children().values())
                        if (link.bound() && !slots.containsKey(link.target())) {
                            slots.put(link.target(), s);
                            progress = true;
                        }
                } else {
                    for (var link : inst.children().values())
                        if (link.bound() && slots.containsKey(link.target())) {
                            slots.put(owner, slots.get(link.target()));
                            progress = true;
                            break;
                        }
                }
            }
            if (!progress) break;
        }
        return slots;
    }

    private void arrange() {
        var groups = new LinkedHashMap<String, List<Page>>();
        coils.keySet()
                .forEach(k -> groups.computeIfAbsent(k.owner(), i -> new ArrayList<>()).add(k));
        var order = new ArrayList<>(groups.keySet());
        var zones = resolveZones(order);
        var fallback = new ZoneSlot(0, 0);
        order.sort(
                Comparator.<String, ZoneSlot>comparing(s -> zones.getOrDefault(s, fallback))
                        .thenComparingInt(
                                s -> {
                                    var name = project.combinations.templateCode(s);
                                    if (name.equals("F")) return 0;
                                    if (name.equals("DY")) return 1;
                                    return name.startsWith("64D_")
                                                    || name.startsWith("64F_")
                                                    || name.equals("JZ")
                                            ? 2
                                            : 3;
                                })
                        .thenComparing(project::name)
                        .thenComparing(s -> s));
        var space = new ArrayList<Integer>();
        int first = 0;
        ZoneSlot currentSlot = null;
        for (String owner : order) {
            var slot = zones.getOrDefault(owner, fallback);
            if (!slot.equals(currentSlot)) {
                first = space.size();
                currentSlot = slot;
            }
            var group = groups.get(owner);
            int size = group.stream().mapToInt(this::copies).sum();
            int rows = Math.ceilDiv(size, HOLES);
            if (rows > LAYERS) throw new IllegalArgumentException(project.name(owner) + " 超过一整架容量");
            int rack = first;
            boolean top = Set.of("F", "DY").contains(code(owner));
            while (rack < space.size()
                    && (space.get(rack) < rows || top && space.get(rack) != LAYERS)) rack++;
            if (rack == space.size()) space.add(LAYERS);
            rackOf.put(owner, rack);
            int layer = space.get(rack);
            space.set(rack, layer - rows);
            int n = 0;
            for (Page page : group) {
                var out = coils.get(page).out();
                Type type =
                        out.setDelayTicks() > 0 || out.resetDelayTicks() > 0
                                ? Type.DELAY
                                : out.op() == Op.STATE ? Type.HOLD : Type.NORMAL;
                for (int c = 0; c < copies(page); c++) {
                    var s =
                            new Socket(
                                    list.size(),
                                    page,
                                    title(page) + (c == 0 ? "" : "F" + c),
                                    c == 0 ? type : Type.NORMAL,
                                    rack,
                                    layer - n / HOLES,
                                    n % HOLES + 1,
                                    c);
                    list.add(s);
                    rackSockets.computeIfAbsent(rack, k -> new ArrayList<>()).add(s);
                    modules.computeIfAbsent(owner, k -> new ArrayList<>()).add(s);
                    sockets.computeIfAbsent(page, k -> new ArrayList<>()).add(s);
                    n++;
                }
            }
        }
        racks = Math.max(1, space.size());
    }

    // A bank of repeats consumes one group on its predecessor for each further bank.
    private int copies(Page k) {
        return Math.max(1, (counts.getOrDefault(k, 0) + CONTACTS - 3) / (CONTACTS - 1));
    }

    static int bank(int group, int banks) {
        return Math.min(banks - 1, Math.max(0, group - 1) / (CONTACTS - 1));
    }

    private String childTarget(String owner, String roleId) {
        var inst = project.combinations.instances.get(owner);
        if (inst == null) return null;
        var tpl = project.edits.templates.get(inst.template());
        if (tpl == null) return null;
        for (var e : tpl.roles.entrySet()) {
            if (roleId.equals(e.getValue().id())) {
                var link = inst.children().get(e.getKey());
                return link != null && link.bound() ? link.target() : null;
            }
        }
        return null;
    }

    private Page definedPage(String owner, String member) {
        if (owner == null || member == null) return null;
        var page = new Page(owner, member);
        return project.definition(page) != null ? page : null;
    }

    private Set<String> pairedForkGroup(String forkId) {
        var group = new TreeSet<String>();
        group.add(forkId);
        String peer = project.edits.paired.get(forkId);
        if (peer != null && !peer.isEmpty()) group.add(peer);
        for (var e : project.edits.paired.entrySet()) {
            if (forkId.equals(e.getValue())) group.add(e.getKey());
        }
        return StandardPorts.sortedSet(group);
    }

    private List<SwitchZones.SwitchZone> allManagedZones() {
        var result = new ArrayList<SwitchZones.SwitchZone>();
        var areaOrder = new LinkedHashSet<String>();
        for (var id : project.station.data.managedAreas) areaOrder.add(id.toString());
        for (var s : project.sheets) if (s.id() != null) areaOrder.add(s.id().toString());
        boolean multiStation = project.station.managedStationAreas().size() > 1;
        for (String areaId : areaOrder) {
            if (project.plan.areaKinds.get(areaId) != AreaKind.STATION) continue;
            String prefix =
                    multiStation && project.plan.devices.containsKey(areaId)
                            ? project.name(areaId)
                            : "";
            result.addAll(SwitchZones.decompose(project.plan, areaId, prefix, null));
        }
        return result;
    }

    static List<Page> indicationPages(StationTelemetry.StandardIndications ind) {
        if (ind == null || ind.isEmpty()) return List.of();
        var pages = new LinkedHashSet<Page>();
        for (var s : ind.signals()) {
            pages.addAll(s.lampFeedbackPages().values());
            if (s.validPage() != null) pages.add(s.validPage());
            if (s.openPage() != null) pages.add(s.openPage());
        }
        for (var sec : ind.sections()) {
            if (sec.occupiedPage() != null) pages.add(sec.occupiedPage());
            if (sec.validPage() != null) pages.add(sec.validPage());
            if (sec.lockedPage() != null) pages.add(sec.lockedPage());
            if (sec.unlockingPage() != null) pages.add(sec.unlockingPage());
        }
        for (var pt : ind.points()) {
            if (pt.normalPage() != null) pages.add(pt.normalPage());
            if (pt.reversePage() != null) pages.add(pt.reversePage());
            if (pt.validPage() != null) pages.add(pt.validPage());
            if (pt.singleLockedPage() != null) pages.add(pt.singleLockedPage());
            if (pt.sectionLockedPage() != null) pages.add(pt.sectionLockedPage());
        }
        for (var b : ind.blocks()) {
            pages.addAll(b.lampPages().values());
            if (b.bellPage() != null) pages.add(b.bellPage());
            if (b.axleHealthyPage() != null) pages.add(b.axleHealthyPage());
            if (b.axleClearPage() != null) pages.add(b.axleClearPage());
            if (b.axleOccupiedPage() != null) pages.add(b.axleOccupiedPage());
        }
        for (var z : ind.zones()) {
            if (z.yzsjPage() != null) pages.add(z.yzsjPage());
            if (z.alarmPage() != null) pages.add(z.alarmPage());
            if (z.timer3mPage() != null) pages.add(z.timer3mPage());
            if (z.timer30sPage() != null) pages.add(z.timer30sPage());
        }
        return List.copyOf(pages);
    }

    /**
     * Exports standard telemetry declarations directly from compiled combination instances and
     * object schemas, completely independent of whether any TD5 drawing exists.
     */
    private void compileStandardIndications() {
        var p = project;
        var qByTrack = new LinkedHashMap<String, String>();
        var driveByFork = new LinkedHashMap<String, String>();
        var fByHost = new LinkedHashMap<String, String>();
        var blockPrimaryByGate = new LinkedHashMap<String, String>();
        var axleUnitByGate = new LinkedHashMap<String, String>();

        for (var owner : p.combinations.instances.keySet()) {
            String tpl = p.combinations.templateCode(owner);
            switch (tpl) {
                case "Q" -> {
                    String host = childTarget(owner, "host");
                    if (host != null) qByTrack.putIfAbsent(host, owner);
                }
                case "DD", "SDF" -> {
                    String host = childTarget(owner, "host");
                    if (host != null) driveByFork.putIfAbsent(host, owner);
                }
                case "F" -> {
                    String h = host(owner);
                    if (h != null) fByHost.putIfAbsent(h, owner);
                }
                default -> {}
            }
        }
        var gateByTerminal = new HashMap<UUID, String>();
        for (var end : p.station.ends.values()) {
            var row = p.station.terminal(end.gate());
            if (row != null && p.station.manages(end.area()))
                gateByTerminal.put(row.id(), end.gate());
        }
        for (var entry : p.edits.externalBindings.entrySet()) {
            var ch = entry.getValue().channel();
            if (ch.local() == null) continue;
            String gateId = gateByTerminal.get(ch.local().terminalId());
            if (gateId == null) continue;
            String owner = Page.parse(entry.getKey()).owner();
            String tpl = p.combinations.templateCode(owner);
            if (tpl.equals("JZ")) axleUnitByGate.putIfAbsent(gateId, owner);
            else if (tpl.startsWith("64D_B1") || tpl.startsWith("64F_"))
                blockPrimaryByGate.putIfAbsent(gateId, owner);
        }

        // Signals
        var signals = new ArrayList<StationTelemetry.SignalIndication>();
        for (var e : p.plan.signals.entrySet()) {
            String sigId = e.getKey();
            if (p.plan.external.contains(sigId)) continue;
            var dev = p.plan.devices.get(sigId);
            if (dev == null) continue;
            var schema = p.schema(sigId);
            var lampPages = new LinkedHashMap<String, Page>();
            for (String lens : schema.lamps()) lampPages.put(lens, new Page(sigId, lens));
            for (String aspect : ObjectSchema.ASPECTS)
                if (schema.members().containsKey(aspect))
                    lampPages.put(aspect, new Page(sigId, aspect));
            if (schema.members().containsKey("关闭"))
                lampPages.put("关闭", new Page(sigId, "关闭"));
            Page validPage = schema.members().containsKey("有效") ? new Page(sigId, "有效") : null;
            Page openPage = schema.members().containsKey("开放") ? new Page(sigId, "开放") : null;
            signals.add(
                    new StationTelemetry.SignalIndication(
                            dev.area(), sigId, p.name(sigId), lampPages, validPage, openPage));
        }

        // Sections (TRACK)
        var sections = new ArrayList<StationTelemetry.SectionIndication>();
        for (var dev : p.plan.devices.values()) {
            if (dev.kind() != Kind.TRACK || p.plan.external.contains(dev.id())) continue;
            String trackId = dev.id();
            var schema = p.schema(trackId);
            Page occupiedPage =
                    schema.members().containsKey("占用") ? new Page(trackId, "占用") : null;
            Page validPage =
                    schema.members().containsKey("接收有效")
                            ? new Page(trackId, "接收有效")
                            : schema.members().containsKey("有效") ? new Page(trackId, "有效") : null;
            String q = qByTrack.get(trackId);
            Page lockedPage = definedPage(q, "@SJ");
            Page unlockingPage = definedPage(q, "@QJJ");
            sections.add(
                    new StationTelemetry.SectionIndication(
                            dev.area(),
                            trackId,
                            p.name(trackId),
                            occupiedPage,
                            validPage,
                            lockedPage,
                            unlockingPage));
        }

        // Points (per single fork, preserving groupForks)
        var points = new ArrayList<StationTelemetry.PointIndication>();
        for (var dev : p.plan.devices.values()) {
            if (dev.kind() != Kind.POINTS || p.plan.external.contains(dev.id())) continue;
            String forkId = dev.id();
            var schema = p.schema(forkId);
            var groupForks = pairedForkGroup(forkId);
            Page normalPage =
                    schema.members().containsKey("定位表示") ? new Page(forkId, "定位表示") : null;
            Page reversePage =
                    schema.members().containsKey("反位表示") ? new Page(forkId, "反位表示") : null;
            Page validPage =
                    schema.members().containsKey("反馈有效") ? new Page(forkId, "反馈有效") : null;
            String drive = driveByFork.get(forkId);
            Page singleLockedPage =
                    schema.members().containsKey("单锁")
                            ? new Page(forkId, "单锁")
                            : definedPage(drive, "@lock");
            Page sectionLockedPage = definedPage(drive, "@SJ");
            points.add(
                    new StationTelemetry.PointIndication(
                            dev.area(),
                            forkId,
                            p.name(forkId),
                            groupForks,
                            normalPage,
                            reversePage,
                            validPage,
                            singleLockedPage,
                            sectionLockedPage));
        }

        // Blocks (station entry gates)
        var blocks = new ArrayList<StationTelemetry.BlockIndication>();
        var gateIds = new LinkedHashSet<String>();
        for (var end : p.station.ends.values())
            if (p.station.manages(end.area())) gateIds.add(end.gate());
        gateIds.addAll(blockPrimaryByGate.keySet());
        gateIds.addAll(axleUnitByGate.keySet());
        for (String gateId : gateIds) {
            var dev = p.plan.devices.get(gateId);
            if (dev == null) continue;
            String primary = blockPrimaryByGate.get(gateId);
            String axle = axleUnitByGate.get(gateId);
            var lampPages = new LinkedHashMap<String, Page>();
            if (p.station.profile(gateId).directionCircuit()) {
                var source = "block/" + gateId;
                for (var key : List.of("FQD", "JQD", "JQD_R", "FZD")) {
                    var element = Td5Layout.elementId(dev.area(), source, key);
                    if (p.panelElements.containsKey(element))
                        lampPages.put(key, new Page(element, "点亮"));
                }
            }
            if (primary != null) {
                for (String key :
                        List.of(
                                "JBD_R",
                                "JBD_Y",
                                "JBD_G",
                                "FBD_R",
                                "FBD_Y",
                                "FBD_G",
                                "JGD",
                                "KTXZ",
                                "FSBJ_FB")) {
                    Page pg = definedPage(primary, "@" + key);
                    if (pg != null) lampPages.put(key, pg);
                }
                if (p.edits.blockCabinet) {
                    lampPages.put("KTJ", new Page(primary, "@KTJ"));
                    lampPages.put("XZJ", new Page(childTarget(primary, "B2"), "@XZJ"));
                    lampPages.put("PERMIT", new Page(primary, "@permit"));
                }
                Page ready = definedPage(primary, "@ready");
                if (ready != null) lampPages.put("OPEN", ready);
                Page occ = definedPage(primary, "@occupied");
                if (occ != null) lampPages.put("LOCKED", occ);
            }
            Page bellPage = definedPage(primary, "@bell");
            Page axleHealthy = null, axleClear = null, axleOccupied = null;
            if (axle != null) {
                var h = new Page(axle, "#axleHealthy");
                var c = new Page(axle, "#axleClear");
                var o = new Page(axle, "#axleOccupied");
                if (p.combinations.inputs.containsKey(h.id())) axleHealthy = h;
                if (p.combinations.inputs.containsKey(c.id())) axleClear = c;
                if (p.combinations.inputs.containsKey(o.id())) axleOccupied = o;
            }
            if (!lampPages.isEmpty()
                    || bellPage != null
                    || axleHealthy != null
                    || axleClear != null
                    || axleOccupied != null) {
                blocks.add(
                        new StationTelemetry.BlockIndication(
                                dev.area(),
                                gateId,
                                p.name(gateId),
                                lampPages,
                                bellPage,
                                axleHealthy,
                                axleClear,
                                axleOccupied));
            }
        }

        // Zones / throats
        var zones = new ArrayList<StationTelemetry.ZoneIndication>();
        for (var zone : allManagedZones()) {
            String f = InterlockingPlan.key(zone.id() + "/F");
            if (!p.combinations.instances.containsKey(f)) f = null;
            if (f == null)
                for (String pt : zone.points()) {
                    f = fByHost.get(pt);
                    if (f != null) break;
                }
            String dy = f != null ? childTarget(f, "power") : null;
            Page yzsjPage = definedPage(f, "@YZSJ");
            Page alarmPage = definedPage(f, "@conflict");
            if (alarmPage == null) alarmPage = definedPage(dy, "@powerBell");
            Page timer3mPage = definedPage(dy, "@1RJJ");
            if (timer3mPage == null) timer3mPage = definedPage(dy, "@1XCJ");
            Page timer30sPage = definedPage(dy, "@2RJJ");
            if (timer30sPage == null) timer30sPage = definedPage(dy, "@2XCJ");
            zones.add(
                    new StationTelemetry.ZoneIndication(
                            zone.area(),
                            zone.points(),
                            zone.id(), zone.signals(), zone.tracks(),
                            zone.name(),
                            yzsjPage,
                            alarmPage,
                            timer3mPage,
                            timer30sPage));
        }

        if (p.edits.blockCabinet) {
            signals.clear();
            sections.clear();
            points.clear();
            zones.clear();
        }
        indications =
                new StationTelemetry.StandardIndications(
                        signals, sections, points, blocks, zones);
        for (var page : indicationPages(indications)) {
            if (p.definition(page) != null) compile(page);
        }
    }

    private void collectButtonRacks(
            String owner, Expr expr, Map<String, Set<Integer>> buttonRacks) {
        if (expr == null) return;
        if (expr.ref() != null
                && "按下".equals(expr.ref().member())
                && project.panelElements.containsKey(expr.ref().owner())) {
            Integer rack = rackOf.get(owner);
            if (rack != null)
                buttonRacks
                        .computeIfAbsent(expr.ref().owner(), k -> new TreeSet<>())
                        .add(rack);
        }
        for (var part : expr.parts()) collectButtonRacks(owner, part, buttonRacks);
    }

    private void compilePortBindings() {
        var p = project;
        if (p.panelElements.isEmpty()) return;
        var buttonRacks = new HashMap<String, Set<Integer>>();
        coils.forEach(
                (k, w) -> {
                    for (var row : w.rows()) collectButtonRacks(k.owner(), row, buttonRacks);
                });
        outputs.forEach(
                (k, w) -> {
                    for (var row : w.rows()) collectButtonRacks(k.owner(), row, buttonRacks);
                });
        logic.forEach((k, e) -> collectButtonRacks(k.owner(), e, buttonRacks));
        supply.forEach((s, e) -> collectButtonRacks(s.owner(), e, buttonRacks));
        for (var write : externalWrites) collectButtonRacks(write.sourceOwner(), write.expr(), buttonRacks);

        var seenKeys = new HashSet<String>();
        var zonesByArea = new LinkedHashMap<String, List<SwitchZones.SwitchZone>>();
        for (var z : allManagedZones())
            zonesByArea.computeIfAbsent(z.area(), k -> new ArrayList<>()).add(z);

        for (var panel : panels) {
            String area = panel.area();
            // Signals
            for (var sigId : p.plan.signals.keySet()) {
                if (p.plan.external.contains(sigId)) continue;
                var dev = p.plan.devices.get(sigId);
                if (dev == null || !area.equals(dev.area())) continue;
                for (var role :
                        List.of(
                                StandardPorts.Role.LA,
                                StandardPorts.Role.DA,
                                StandardPorts.Role.YA)) {
                    String key = Td5Layout.elementId(area, sigId, role.name());
                    var el = p.panelElements.get(key);
                    if (el != null && el.role() == Td5Layout.Role.BUTTON && seenKeys.add(key)) {
                        var port = new StandardPorts.SignalPort(area, sigId, role);
                        portBindings.add(
                                new StandardPorts.PortBindingDescriptor(
                                        key,
                                        port,
                                        Set.of(),
                                        el.maintained(),
                                        false,
                                        List.copyOf(buttonRacks.getOrDefault(key, Set.of()))));
                    }
                }
            }
            // Points
            for (var dev : p.plan.devices.values()) {
                if (dev.kind() != Kind.POINTS
                        || p.plan.external.contains(dev.id())
                        || !area.equals(dev.area())) continue;
                String forkId = dev.id();
                var groupForks = pairedForkGroup(forkId);
                for (var entry :
                        List.of(
                                Map.entry("CA", StandardPorts.Role.CA),
                                Map.entry("lock", StandardPorts.Role.SINGLE_LOCK))) {
                    String key = Td5Layout.elementId(area, forkId, entry.getKey());
                    var el = p.panelElements.get(key);
                    if (el != null && el.role() == Td5Layout.Role.BUTTON && seenKeys.add(key)) {
                        var role = entry.getValue();
                        var port = new StandardPorts.PointPort(area, forkId, role);
                        portBindings.add(
                                new StandardPorts.PortBindingDescriptor(
                                        key,
                                        port,
                                        groupForks,
                                        el.maintained() || role.maintained(),
                                        false,
                                        List.copyOf(buttonRacks.getOrDefault(key, Set.of()))));
                    }
                }
            }
            // Track sections (SGA)
            for (var dev : p.plan.devices.values()) {
                if (dev.kind() != Kind.TRACK
                        || p.plan.external.contains(dev.id())
                        || !area.equals(dev.area())) continue;
                String trackId = dev.id();
                String key = Td5Layout.elementId(area, trackId, "SGA");
                var el = p.panelElements.get(key);
                if (el != null && el.role() == Td5Layout.Role.BUTTON && seenKeys.add(key)) {
                    var port = new StandardPorts.SectionPort(area, trackId, StandardPorts.Role.SGA);
                    portBindings.add(
                            new StandardPorts.PortBindingDescriptor(
                                    key,
                                    port,
                                    Set.of(),
                                    el.maintained(),
                                    true,
                                    List.copyOf(buttonRacks.getOrDefault(key, Set.of()))));
                }
            }
            // Station entry blocks
            for (var end : p.station.ends.values()) {
                if (!area.equals(end.area()) || !p.station.manages(end.area())) continue;
                String gateId = end.gate();
                String source = "block/" + gateId;
                for (var role :
                        List.of(
                                StandardPorts.Role.BSA,
                                StandardPorts.Role.FUA,
                                StandardPorts.Role.SGA,
                                StandardPorts.Role.FLA,
                                StandardPorts.Role.YGFA,
                                StandardPorts.Role.ZFZA,
                                StandardPorts.Role.JFA,
                                StandardPorts.Role.FFA,
                                StandardPorts.Role.YGA)) {
                    String key = Td5Layout.elementId(area, source, role.name());
                    var el = p.panelElements.get(key);
                    if (el != null && el.role() == Td5Layout.Role.BUTTON && seenKeys.add(key)) {
                        var port = new StandardPorts.BlockPort(area, gateId, role);
                        portBindings.add(
                                new StandardPorts.PortBindingDescriptor(
                                        key,
                                        port,
                                        Set.of(),
                                        el.maintained(),
                                        StandardPorts.PortBindingDescriptor.isSealConfirmPort(port),
                                        List.copyOf(buttonRacks.getOrDefault(key, Set.of()))));
                    }
                }
            }
            // Zones / throats
            for (var zone : zonesByArea.getOrDefault(area, List.of())) {
                String zPrefix = zone.id() + " ";
                for (var role :
                        List.of(
                                StandardPorts.Role.ZRA,
                                StandardPorts.Role.ZQA,
                                StandardPorts.Role.ZDA,
                                StandardPorts.Role.ZFA,
                                StandardPorts.Role.YZSA,
                                StandardPorts.Role.GDA,
                                StandardPorts.Role.ZFDA,
                                StandardPorts.Role.JCA,
                                StandardPorts.Role.DSA,
                                StandardPorts.Role.TCA,
                                StandardPorts.Role.TGA)) {
                    String key = Td5Layout.elementId(area, area, zPrefix + role.name());
                    var el = p.panelElements.get(key);
                    if (el != null && el.role() == Td5Layout.Role.BUTTON && seenKeys.add(key)) {
                        var port = new StandardPorts.ZonePort(area, zone.points(), role, zone.id());
                        portBindings.add(
                                new StandardPorts.PortBindingDescriptor(
                                        key,
                                        port,
                                        zone.points(),
                                        el.maintained() || role.maintained(),
                                        false,
                                        List.copyOf(buttonRacks.getOrDefault(key, Set.of()))));
                    }
                }
            }
        }
    }
}
