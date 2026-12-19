package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.RelayPlan.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.StationCoordinates;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import java.util.*;

/** Immutable for the life of one print run. All addresses refer to instances, not templates. */
final class RelayCompiler {
    final InterlockingProject project;
    final Map<Page, Winding> coils = new LinkedHashMap<>(), outputs = new LinkedHashMap<>();
    final Map<Page, Expr> logic = new LinkedHashMap<>();
    final Map<CircuitNetwork.Source, Expr> supply = new LinkedHashMap<>();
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
        panels = List.copyOf(p.edits.panels.values());
        for (var d : p.plan.devices.values())
            if ((d.kind() == Kind.TRACK || d.kind() == Kind.POINTS || d.kind() == Kind.SIGNAL)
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
        while (!deferred.isEmpty()) {
            var k = deferred.iterator().next();
            deferred.remove(k);
            compile(k);
        }
        coils.replaceAll((k, w) -> wire(w));
        outputs.replaceAll((k, w) -> wire(w));
        supply.replaceAll(
                (s, e) -> wire(new Page(s.owner(), "%" + s.circuit() + " #" + s.node()), e));
        for (var k : new ArrayList<>(expressions.keySet()))
            if (p.panelElements.containsKey(k.owner())) link(k);
        for (var display : departures.values())
            for (var page : display.exits().keySet()) if (expressions.containsKey(page)) link(page);
        arrange();
        expressions.clear();
        reads.clear();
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

    private StationCoordinates axisOrNull() {
        if (project.edits.draft != null || project.sheets.isEmpty()) return null;
        try {
            var sheet =
                    project.sheets.stream()
                            .filter(
                                    d ->
                                            d.stationId() != null
                                                    && d.id()
                                                            .toString()
                                                            .equals(project.station.data.area))
                            .findFirst()
                            .orElse(project.sheets.getFirst());
            if (sheet.map() == null || sheet.stocks().isEmpty()) return null;
            return new StationCoordinates(
                    sheet, project.plan, project.edits.names, project.edits.paired);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private double coord(String owner, StationCoordinates axis) {
        var d = project.objects.get(host(owner));
        if (d == null || d.point() == null) return Double.NaN;
        return axis != null ? axis.u(d.point()) : d.point().x;
    }

    private Map<String, Integer> resolveThroats(Collection<String> owners, StationCoordinates axis) {
        var sides = new HashMap<String, Integer>();
        var coords = new HashMap<String, Double>();
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (String owner : owners) {
            double c = coord(owner, axis);
            if (!Double.isNaN(c)) {
                coords.put(owner, c);
                min = Math.min(min, c);
                max = Math.max(max, c);
            }
            String n = project.name(owner);
            if (n.contains("西咽喉")) sides.put(owner, 0);
            else if (n.contains("东咽喉")) sides.put(owner, 1);
        }
        double center =
                axis != null
                        ? axis.center()
                        : Double.isFinite(min) && Double.isFinite(max) ? (min + max) / 2.0 : 0.0;
        for (var e : coords.entrySet())
            sides.putIfAbsent(e.getKey(), e.getValue() < center ? 0 : 1);
        for (int pass = 0; pass < 4; pass++) {
            boolean progress = false;
            for (var e : project.combinations.instances.entrySet()) {
                String owner = e.getKey();
                var inst = e.getValue();
                if (sides.containsKey(owner)) {
                    int s = sides.get(owner);
                    for (var link : inst.children().values())
                        if (link.bound() && !sides.containsKey(link.target())) {
                            sides.put(link.target(), s);
                            progress = true;
                        }
                } else {
                    for (var link : inst.children().values())
                        if (link.bound() && sides.containsKey(link.target())) {
                            sides.put(owner, sides.get(link.target()));
                            progress = true;
                            break;
                        }
                }
            }
            if (!progress) break;
        }
        return sides;
    }

    private void arrange() {
        var groups = new LinkedHashMap<String, List<Page>>();
        coils.keySet()
                .forEach(k -> groups.computeIfAbsent(k.owner(), i -> new ArrayList<>()).add(k));
        var order = new ArrayList<>(groups.keySet());
        var axis = axisOrNull();
        var throats = resolveThroats(order, axis);
        order.sort(
                Comparator.<String>comparingInt(s -> throats.getOrDefault(s, 0))
                        .thenComparingInt(
                                s -> code(s).equals("F") ? 0 : code(s).equals("DY") ? 1 : 2)
                        .thenComparingDouble(
                                s -> {
                                    double c = coord(s, axis);
                                    return Double.isNaN(c) ? 0.0 : c;
                                })
                        .thenComparing(project::name)
                        .thenComparing(s -> s));
        var space = new ArrayList<Integer>();
        int first = 0;
        boolean east = false;
        for (String owner : order) {
            if (!east && throats.getOrDefault(owner, 0) == 1) {
                first = space.size();
                east = true;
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
