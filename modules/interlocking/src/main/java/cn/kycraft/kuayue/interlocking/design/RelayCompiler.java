package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.RelayPlan.*;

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

    RelayCompiler(InterlockingProject p) {
        project = p;
        TerminalPorts.validate(p, true);
        panels = List.copyOf(p.edits.panels.values());
        for (var d : p.plan.devices.values())
            if ((d.kind() == Kind.TRACK
                            || d.kind() == Kind.POINTS
                            || d.kind() == Kind.SIGNAL
                            || d.kind() == Kind.TERMINAL)
                    && !p.plan.external.contains(d.id())) terminals.add(d.id());
        for (var k : p.pages()) {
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
        // Bus contacts and supplies are part of the same plant as the vertical logic.
        p.bus.network
                .sources()
                .forEach(
                        s -> {
                            var g = p.bus.board(s.owner()).circuits.get(s.circuit()).logic;
                            supply.put(s, build(s.owner(), g, s.node(), true, new HashMap<>()));
                        });
        compileExternalBindings();
        publishApproaches();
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
        arrange();
        expressions.clear();
        reads.clear();
    }

    /** The office owning the approach track publishes its measured occupancy at the cut. */
    private void publishApproaches() {
        var p = project;
        var dimensions = new HashMap<String, String>();
        for (var sheet : p.sheets) dimensions.put(sheet.id().toString(), sheet.dimension());
        var published = new HashSet<ChannelKey>();
        for (var entry : p.plan.signals.entrySet()) {
            if (!entry.getValue().entry()) continue;
            var site = p.plan.sites.get(entry.getKey());
            if (site == null) continue;
            for (var leg : p.bus.topology.legs(site).values()) {
                var span = p.plan.spans.get(leg.span());
                if (p.plan.areaKinds.get(span.area()) != AreaKind.INTERVAL
                        || !terminals.contains(span.track())) continue;
                var dim = dimensions.get(span.area());
                var channel =
                        ChannelKey.approach(
                                dim == null || dim.isBlank() ? "minecraft:overworld" : dim,
                                entry.getValue().point().key());
                if (!published.add(channel)) continue;
                var page = new Page(span.track(), "占用");
                reads.merge(page, 1, Integer::sum);
                pendingWrites.add(
                        new PendingWrite(
                                page, channel, span.track(), span.track(), Expr.read(page)));
            }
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
        var fNameSlot = new HashMap<String, ZoneSlot>();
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
                fNameSlot.put(z.name(), slot);
                for (var pt : z.points()) deviceSlot.putIfAbsent(pt, slot);
                for (var sig : z.signals()) deviceSlot.putIfAbsent(sig, slot);
                for (var trk : z.tracks()) deviceSlot.putIfAbsent(trk, slot);
            }
        }

        var slots = new HashMap<String, ZoneSlot>();
        for (String owner : owners) {
            if (code(owner).equals("F") && fNameSlot.containsKey(project.name(owner))) {
                slots.put(owner, fNameSlot.get(project.name(owner)));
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
}
