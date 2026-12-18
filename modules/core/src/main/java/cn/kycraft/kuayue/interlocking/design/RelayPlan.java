package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.survey.Td5Layout;

import java.util.*;

/** Immutable for the life of one print run. All addresses refer to instances, not templates. */
public final class RelayPlan {
    public enum Type {
        NORMAL,
        DELAY,
        HOLD
    }

    public record Socket(
            int index,
            Page page,
            String label,
            Type type,
            int rack,
            int layer,
            int hole,
            int copy) {
        String address() {
            return rackNumber(rack) + "-" + layer + "-" + hole;
        }
    }

    // A contact group has one common terminal. Independent branches cannot share it.
    // Game specification, not a catalogue number.
    static final int CONTACTS = 16;
    // Two blocks share each row. Each socket is a bit in both rack bitmaps.
    static final int HOLES = 10, PER_BLOCK = HOLES / 2, LAYERS = 10;

    record Expr(Op op, Page ref, List<Expr> parts, int group) {
        Expr(Op op, List<Expr> parts) {
            this(op, null, List.copyOf(parts), 0);
        }

        static Expr read(Page ref) {
            return new Expr(Op.READ, ref, List.of(), 0);
        }

        static final Expr OPEN = new Expr(Op.FALSE, List.of()),
                LIVE = new Expr(Op.TRUE, List.of()),
                UNKNOWN = new Expr(Op.READ, List.of());

        Expr inverse() {
            return switch (op) {
                case TRUE -> OPEN;
                case FALSE -> LIVE;
                case NOT -> parts.getFirst();
                case AND, OR ->
                        join(
                                op == Op.AND ? Op.OR : Op.AND,
                                parts.stream().map(Expr::inverse).toList());
                default -> new Expr(Op.NOT, List.of(this));
            };
        }

        static Expr join(Op op, List<Expr> parts) {
            var unique = new LinkedHashSet<Expr>();
            for (var part : parts) {
                if (part == (op == Op.AND ? OPEN : LIVE)) return part;
                if (part == (op == Op.AND ? LIVE : OPEN)) continue;
                if (part.op == op) unique.addAll(part.parts);
                else unique.add(part);
            }
            if (unique.isEmpty()) return parts.isEmpty() ? UNKNOWN : op == Op.AND ? LIVE : OPEN;
            if (unique.size() == 1) return unique.iterator().next();
            // Factoring distributes over the three-valued AND/OR lattice. Never collapse A | !A.
            if (op == Op.OR) {
                var counts = new LinkedHashMap<Expr, Integer>();
                for (var branch : unique)
                    if (branch.op == Op.AND)
                        for (var factor : branch.parts) counts.merge(factor, 1, Integer::sum);
                for (var entry : counts.entrySet())
                    if (entry.getValue() > 1) {
                        var rest = new ArrayList<Expr>();
                        var terms = new ArrayList<Expr>();
                        for (var branch : unique) {
                            if (branch.op == Op.AND && branch.parts.contains(entry.getKey())) {
                                var row = new ArrayList<>(branch.parts);
                                row.remove(entry.getKey());
                                terms.add(join(Op.AND, row));
                            } else rest.add(branch);
                        }
                        rest.add(join(Op.AND, List.of(entry.getKey(), join(Op.OR, terms))));
                        return join(Op.OR, rest);
                    }
            }
            return new Expr(op, List.copyOf(unique));
        }
    }

    record Winding(Page page, Node out, List<Expr> rows) {}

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

    public RelayPlan(InterlockingProject p) {
        project = p;
        panels = List.copyOf(p.edits.panels.values());
        for (var d : p.plan.devices.values())
            if ((d.kind() == Kind.TRACK || d.kind() == Kind.POINTS || d.kind() == Kind.SIGNAL)
                    && !p.plan.external.contains(d.id())) terminals.add(d.id());
        for (var k : p.pages()) {
            var m = p.definition(k);
            if (m.device()
                    || m.state() && !p.combinations.origin(k).equals("默认")
                    || m.type() == Op.RESULT && m.id().matches("[0-9]*[A-Z]+J[F0-9]*")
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
        boolean coil = m.state() || m.type() == Op.RESULT && m.id().matches("[0-9]*[A-Z]+J[F0-9]*");
        if (m.state()) coils.put(k, new Winding(k, out, List.of()));
        if (!visiting.add(k))
            throw new IllegalArgumentException("循环引用 " + p.name(k.owner()) + " · " + m.id());
        var memo = new HashMap<Integer, Expr>();
        var lines = new ArrayList<Expr>();
        for (int i : out.sources)
            lines.add(
                    i == 0 && m.state()
                            ? Expr.OPEN
                            : build(p.combinations.scope(k), g, i, false, memo));
        if (coil) coils.put(k, new Winding(k, out, List.copyOf(lines)));
        else if (m.type() == Op.RESULT) expressions.put(k, lines.getFirst());
        else if (m.device()) outputs.put(k, new Winding(k, out, List.copyOf(lines)));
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
                                                cn.kycraft.kuayue.interlocking.survey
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
        if (e.ref != null && expressions.containsKey(e.ref)) {
            if (reads.getOrDefault(e.ref, 0) <= 1
                    && !project.panelElements.containsKey(e.ref.owner()))
                return expand(expressions.get(e.ref));
            link(e.ref);
        }
        if (e.parts.isEmpty()) return e;
        var seq = e.parts.stream().map(this::expand).toList();
        return switch (e.op) {
            case AND, OR -> Expr.join(e.op, seq);
            case NOT -> seq.getFirst().inverse();
            default -> new Expr(e.op, seq);
        };
    }

    private void link(Page k) {
        if (!logic.containsKey(k)) logic.put(k, wire(k, expressions.get(k)));
    }

    private Winding wire(Winding w) {
        return new Winding(w.page, w.out, w.rows.stream().map(e -> wire(w.page, e)).toList());
    }

    private Expr wire(Page dst, Expr e) {
        return allocate(dst, expand(e));
    }

    private Expr allocate(Page dst, Expr e) {
        if (e.ref != null && coils.containsKey(e.ref)) {
            uses.computeIfAbsent(e.ref, k -> new LinkedHashSet<>()).add(dst);
            return new Expr(e.op, e.ref, e.parts, counts.merge(e.ref, 1, Integer::sum));
        }
        return e.parts.isEmpty()
                ? e
                : new Expr(e.op, e.parts.stream().map(t -> allocate(dst, t)).toList());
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

    private double x(String owner) {
        var d = project.objects.get(host(owner));
        if (d == null || d.point() == null) return 0;
        return d.point().x;
    }

    private void arrange() {
        var groups = new LinkedHashMap<String, List<Page>>();
        coils.keySet()
                .forEach(k -> groups.computeIfAbsent(k.owner(), i -> new ArrayList<>()).add(k));
        var order = new ArrayList<>(groups.keySet());
        var xs = order.stream().mapToDouble(this::x).summaryStatistics();
        double mid = (xs.getMin() + xs.getMax()) / 2;
        order.sort(
                Comparator.<String>comparingInt(s -> x(s) < mid ? 0 : 1)
                        .thenComparingInt(
                                s -> code(s).equals("F") ? 0 : code(s).equals("DY") ? 1 : 2)
                        .thenComparingDouble(this::x)
                        .thenComparing(project::name)
                        .thenComparing(s -> s));
        var space = new ArrayList<Integer>();
        int first = 0;
        boolean east = false;
        for (String owner : order) {
            if (!east && x(owner) >= mid) {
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
                var out = coils.get(page).out;
                Type type =
                        out.setDelayTicks > 0 || out.resetDelayTicks > 0
                                ? Type.DELAY
                                : out.op == Op.STATE ? Type.HOLD : Type.NORMAL;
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
