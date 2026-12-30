package cn.kycraft.kuayue.interlocking.plan;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Project stations onto the stock axis. The constraints are in physical grid columns. */
final class Td5Planner {
    final SurveyDocument doc;
    final InterlockingPlan plan;
    final String area;
    final SurveyRails map;
    final Map<String, String> names, paired;
    final Map<String, BlockKind> blockModes;
    final List<SurveyDocument.Stock> stocks;
    final Map<String, Vec3> vertices = new LinkedHashMap<>();
    final Map<String, List<Rail>> edges = new LinkedHashMap<>(), adj = new LinkedHashMap<>();
    final Map<Rail, List<Head>> heads = new IdentityHashMap<>();
    final Map<String, Head> marked = new HashMap<>();
    final List<Head> signals = new ArrayList<>();
    final List<Fork> forks = new ArrayList<>();
    // Separate the one physical centre from the independently operated blade pairs.
    final List<Fork> controls = new ArrayList<>();
    final List<Run> runs = new ArrayList<>();
    final List<Double> rows = new ArrayList<>();
    final Set<Integer> precise = new HashSet<>();
    final Map<Foot, Integer> feet = new HashMap<>();
    final TreeMap<Double, Integer> columns = new TreeMap<>();
    final Map<Rail, NavigableMap<Double, XY>> paths = new IdentityHashMap<>();
    final Vec3 axis, origin;
    final double center;
    int width, height, blockRows;

    record Arm(Rail r, boolean fromA, String ref, double angle) {
        String in() {
            return r.edge() + (fromA ? "-" : "+");
        }

        String out() {
            return r.edge() + (fromA ? "+" : "-");
        }
    }

    record Fork(String node, String id, String name, List<Arm> arms, List<List<Integer>> to) {
        boolean selectable() {
            return to.stream().anyMatch(t -> t.size() > 1);
        }
    }

    record Head(Gate gate, String id, String label, Rail rail, double u, int sign) {
        boolean entry() {
            return gate.kind() == SignalKind.ENTRY;
        }

        boolean la() {
            return entry() || gate.kind() == SignalKind.EXIT;
        }

        boolean da() {
            var cfg = gate.configuration();
            return gate.kind() == SignalKind.SHUNT
                    || (gate.kind() == SignalKind.EXIT
                            && cfg != null
                            && cfg.columns().stream()
                                    .flatMap(c -> c.lamps().stream())
                                    .anyMatch(l -> l.code().startsWith("B")));
        }
    }

    record Foot(double u, int row, int side) {}

    record Pin(double u, String node, Head head, int row) {}

    record LegPart(Rail rail, double start, double stop) {}

    record Run(Pin a, Pin b, List<LegPart> parts) {}

    record Interval(double left, double right) {
        static Interval of(double a, double b) {
            return new Interval(Math.min(a, b), Math.max(a, b));
        }
    }

    record Rule(double from, int width) {}

    private final Map<Double, List<Rule>> rules = new HashMap<>();

    Td5Planner(
            SurveyDocument doc,
            InterlockingPlan plan,
            Map<String, String> names,
            Map<String, String> paired,
            Map<String, BlockKind> blockModes) {
        this.doc = doc;
        this.area = doc.id().toString();
        this.plan = plan;
        this.map = doc.map();
        this.names = names;
        this.paired = paired;
        this.blockModes = new LinkedHashMap<>();
        if (blockModes != null)
            blockModes.forEach(
                    (gate, mode) -> {
                        var dev = plan.devices.get(gate);
                        if (mode != null
                                && dev != null
                                && area.equals(dev.area())
                                && !plan.external.contains(gate))
                            this.blockModes.put(gate, mode);
                    });
        stocks = doc.stocks().stream().filter(s -> !s.pending()).toList();
        if (map.rails.isEmpty()) throw new Limit("图幅内没有测绘轨道");
        for (var r : map.rails) {
            if (r.shape().size() < 2
                    || !(r.hi() - r.lo() > EPS)
                    || !Double.isFinite(r.hi() - r.lo()))
                throw new Limit("轨道 " + r.edge() + " 的测绘范围无效");
            if (r.a().equals(r.b())) throw new Limit("轨道 " + r.edge() + " 的首尾在同一接点");
            put(r, r.a(), r.shape().getFirst());
            put(r, r.b(), r.shape().getLast());
            edges.computeIfAbsent(r.edge(), k -> new ArrayList<>()).add(r);
        }
        for (var list : edges.values()) {
            list.sort(Comparator.comparingDouble(Rail::lo));
            for (int i = 1; i < list.size(); i++)
                if (list.get(i - 1).hi() > list.get(i).lo() + EPS)
                    throw new Limit("轨道 " + list.get(i).edge() + " 的里程重叠");
        }
        Vec3 direction = Vec3.ZERO;
        for (var stock : stocks) {
            if (stock.point() == null) throw new Limit(stock.name() + " 股缺少定位");
            Vec3 t = stock.tangent() == null ? vector(rail(stock.point(), true)) : stock.tangent();
            t = new Vec3(t.x, 0, t.z).normalize();
            if (t.lengthSqr() < EPS) throw new Limit(stock.name() + " 股无法确定轴向");
            direction = direction.add(t.dot(direction) < 0 ? t.scale(-1) : t);
        }
        if (stocks.isEmpty()) {
            var t =
                    map.rails.stream()
                            .map(Td5Planner::vector)
                            .max(Comparator.comparingDouble(v -> v.x * v.x + v.z * v.z))
                            .orElseThrow();
            direction = new Vec3(t.x, 0, t.z);
        }
        if (direction.lengthSqr() < EPS) throw new Limit("测绘图无法确定站场轴向");
        axis = direction.normalize();
        origin =
                stocks.isEmpty()
                        ? map.rails.getFirst().shape().getFirst()
                        : stocks.getFirst().point().xyz();
        var anchors = new ArrayList<>(vertices.values());
        map.gates.forEach(g -> anchors.add(g.point().xyz()));
        map.insulators.forEach(j -> anchors.add(j.point().xyz()));
        record Bin(int x, double y) {}
        var occupied = new HashMap<Bin, Double>();
        for (var p : anchors) {
            double x = round(project(p));
            var bin = new Bin((int) Math.round(x), round(across(p)));
            var prev = occupied.putIfAbsent(bin, x);
            if (prev != null && prev != x) precise.add(bin.x);
        }
        center =
                (stocks.isEmpty()
                                ? vertices.values().stream()
                                : stocks.stream().map(s -> s.point().xyz()))
                        .mapToDouble(this::u)
                        .average()
                        .orElseThrow();
    }

    private void put(Rail rail, String node, Vec3 p) {
        var old = vertices.putIfAbsent(node, p);
        if (old != null && p.distanceTo(old) > 1e-4) throw new Limit("接点 " + node + " 有两组坐标");
        adj.computeIfAbsent(node, k -> new ArrayList<>()).add(rail);
    }

    static Vec3 vector(Rail r) {
        return r.shape().getLast().subtract(r.shape().getFirst());
    }

    double project(Vec3 p) {
        return p.subtract(origin).dot(axis);
    }

    double across(Vec3 p) {
        return (p.z - origin.z) * axis.x - (p.x - origin.x) * axis.z;
    }

    double round(double x) {
        return Math.rint(x * 10000) / 10000;
    }

    double u(Vec3 p) {
        double x = round(project(p));
        int q = (int) Math.round(x);
        return precise.contains(q) ? x : q;
    }

    double v(Vec3 p) {
        return Math.round(round(across(p)));
    }

    int degree(String node) {
        return node == null ? 0 : adj.get(node).size();
    }

    int row(Vec3 p) {
        return rows.indexOf(v(p));
    }

    Rail rail(Point p, boolean forward) {
        Rail found = null;
        for (var r : edges.getOrDefault(p.edge(), List.of()))
            if (r.lo() - EPS <= p.at() && r.hi() + EPS >= p.at()) {
                if (forward ? r.hi() > p.at() + EPS : r.lo() < p.at() - EPS) return r;
                found = r;
            }
        if (found == null) throw new Limit("定位点超出测绘范围 " + p.edge());
        return found;
    }

    private boolean bend(String node) {
        if (degree(node) != 2 || marked.containsKey(node)) return true;
        var links = adj.get(node);
        var a = away(links.getFirst(), node);
        var b = away(links.getLast(), node);
        return Math.abs(a.x * b.z - b.x * a.z) > .001 || a.x * b.x + a.z * b.z >= 0;
    }

    private Vec3 away(Rail rail, String node) {
        return vector(rail).scale(rail.a().equals(node) ? 1 : -1);
    }

    private void devices() {
        var ids = new HashMap<Gate, String>();
        plan.signals.forEach((id, gate) -> ids.put(gate, id));
        var labels = new HashSet<String>();
        var slots = new HashMap<Foot, String>();
        for (var g : map.gates) {
            var p = g.point();
            var r = rail(p, g.forward());
            double delta = u(r.shape().getLast()) - u(r.shape().getFirst());
            String name = g.number().isBlank() ? "#" + (signals.size() + 1) : g.number();
            if (delta == 0) throw new Limit("信号机 " + name + " 位于横向轨段，无法放置水平信号单元");
            if (!labels.add(name)) throw new Limit("信号机编号重复 " + name);
            int sign = (delta > 0 ? 1 : -1) * (g.forward() ? 1 : -1);
            var h = new Head(g, ids.getOrDefault(g, g.id().toString()), name, r, u(p.xyz()), sign);
            String other = slots.put(new Foot(h.u, (int) v(p.xyz()), sign), name);
            if (other != null) throw new Limit("信号机 " + other + " 和 " + name + " 同位同向");
            heads.computeIfAbsent(r, k -> new ArrayList<>()).add(h);
            if (Math.abs(p.at() - r.lo()) < EPS) marked.put(r.a(), h);
            if (Math.abs(p.at() - r.hi()) < EPS) marked.put(r.b(), h);
            signals.add(h);
        }
        labels.clear();
        for (var node : vertices.keySet()) {
            int n = degree(node);
            if (n < 3) continue;
            var measured = map.forks.get(node);
            if (n > 4
                    && !(n <= 6
                            && measured != null
                            && measured.exits().size() == n - 1
                            && measured.normal() >= 1
                            && measured.normal() < n - 2))
                throw new Limit("接点 " + node + " 共有 " + n + " 条岔臂，缺少可排布的道岔结构");
            if (map.turns.isEmpty()) throw new Limit("接点 " + node + " 缺少测绘走向，无法确定允许通路");
            String siteKey = plan.siteForNode(doc.dimension(), node);
            String id = key("points/" + siteKey);
            String label =
                    names.getOrDefault(
                                    id,
                                    plan.devices.containsKey(id)
                                            ? plan.devices.get(id).title()
                                            : String.valueOf(forks.size() + 1))
                            .replaceFirst("号岔$", "");
            var arms = new ArrayList<Arm>();
            var refs = new HashSet<String>();
            for (var r : adj.get(node)) {
                var t = away(r, node);
                boolean start = r.a().equals(node);
                var ref = r.edge() + (start ? "+" : "-");
                if (!refs.add(ref)) throw new Limit(label + " 号岔有重复的同向岔臂");
                arms.add(
                        new Arm(
                                r,
                                start,
                                ref,
                                Math.atan2(t.z * axis.x - t.x * axis.z, t.dot(axis))));
            }
            arms.sort(Comparator.comparingDouble(Arm::angle).thenComparing(Arm::ref));
            var to = new ArrayList<List<Integer>>();
            for (var a : arms) {
                var paths = new ArrayList<Integer>();
                for (int j = 0; j < n; j++) {
                    var b = arms.get(j);
                    if (a != b
                            && (a.in().equals(b.out())
                                    || map.turns.contains(a.in() + ">" + b.out()))) paths.add(j);
                }
                to.add(paths);
            }
            var fork = new Fork(node, id, label, arms, to);
            if (map.forks.containsKey(node)) {
                var labelsHere = new ArrayList<String>();
                var drives =
                        plan.machineSlots.keySet().stream()
                                .filter(d -> siteKey.equals(plan.sites.get(d)))
                                .sorted(Comparator.comparingInt(plan.machineSlots::get))
                                .toList();
                for (var d : drives) {
                    String title =
                            names.getOrDefault(d, plan.devices.get(d).title())
                                    .replaceFirst("号岔$", "");
                    if (!labels.add(title)) throw new Limit("道岔编号重复 " + title);
                    controls.add(new Fork(node, d, title, arms, to));
                    labelsHere.add(title);
                }
                fork =
                        new Fork(
                                node,
                                drives.isEmpty() ? id : drives.getFirst(),
                                String.join("/", labelsHere),
                                arms,
                                to);
            } else if (fork.selectable()) {
                if (!labels.add(label)) throw new Limit("道岔编号重复 " + label);
                controls.add(fork);
            }
            forks.add(fork);
        }
    }

    private Pin pin(String node, Head h) {
        var p = h != null ? h.gate.point().xyz() : vertices.get(node);
        return new Pin(u(p), node, h, row(p));
    }

    // A signal on a third, parallel track is independent of the diamond.
    // Only a shunting signal on one of its four actual links needs the special unit.
    private void checkScissors() {
        if (signals.stream().noneMatch(h -> h.gate.kind() == SignalKind.SHUNT)) return;
        record Ends(String from, String to) {}
        var links = new HashMap<Ends, List<Rail>>();
        for (var f : forks) {
            if (f.arms.size() != 3) continue;
            for (var arm : f.arms) {
                String at = f.node;
                var rail = arm.r;
                var chain = new ArrayList<Rail>();
                while (true) {
                    chain.add(rail);
                    at = rail.a().equals(at) ? rail.b() : rail.a();
                    if (degree(at) != 2) break;
                    var pair = adj.get(at);
                    rail = pair.getFirst() == rail ? pair.getLast() : pair.getFirst();
                }
                if (degree(at) == 3 && u(vertices.get(at)) > u(vertices.get(f.node)))
                    links.put(new Ends(f.node, at), chain);
            }
        }
        for (var h : signals) {
            if (h.gate.kind() != SignalKind.SHUNT) continue;
            for (var a : links.keySet()) {
                if (!links.get(a).contains(h.rail)) continue;
                for (var b : links.keySet())
                    if (!a.from.equals(b.from)
                            && !a.to.equals(b.to)
                            && links.containsKey(new Ends(a.from, b.to))
                            && links.containsKey(new Ends(b.from, a.to)))
                        throw new Limit("调车信号机 " + h.label + " 位于交叉渡线叉间，暂不支持叉间专用单元");
            }
        }
    }

    private void split() {
        var distinct = new TreeSet<Double>();
        for (var node : vertices.keySet()) if (bend(node)) distinct.add(v(vertices.get(node)));
        for (var h : signals) distinct.add(v(h.gate.point().xyz()));
        for (var s : stocks) distinct.add(v(s.point().xyz()));
        rows.addAll(distinct);
        var visited = Collections.newSetFromMap(new IdentityHashMap<Rail, Boolean>());
        for (var node : vertices.keySet()) {
            if (!bend(node)) continue;
            for (var first : adj.get(node)) {
                var r = first;
                String at = node;
                var start = pin(node, marked.get(node));
                var parts = new ArrayList<LegPart>();
                while (visited.add(r)) {
                    boolean forward = r.a().equals(at);
                    double last = forward ? r.lo() : r.hi(), end = forward ? r.hi() : r.lo();
                    var sorted = new ArrayList<>(heads.getOrDefault(r, List.of()));
                    sorted.sort(Comparator.comparingDouble(h -> h.gate.point().at()));
                    if (!forward) Collections.reverse(sorted);
                    for (var h : sorted) {
                        double cut = h.gate.point().at();
                        if (Math.abs(cut - last) < EPS || Math.abs(cut - end) < EPS) continue;
                        parts.add(new LegPart(r, last, cut));
                        var p = pin(null, h);
                        runs.add(new Run(start, p, parts));
                        start = p;
                        parts = new ArrayList<>();
                        last = cut;
                    }
                    parts.add(new LegPart(r, last, end));
                    at = forward ? r.b() : r.a();
                    if (bend(at)) {
                        runs.add(new Run(start, pin(at, marked.get(at)), parts));
                        break;
                    }
                    var links = adj.get(at);
                    r = links.getFirst() == r ? links.getLast() : links.getFirst();
                }
            }
        }
        if (visited.size() != map.rails.size()) throw new Limit("存在无法展开的闭合轨道");
        for (var r : map.rails) {
            boolean plus = false, minus = false;
            for (int i = 1; i < r.shape().size(); i++) {
                double d = project(r.shape().get(i)) - project(r.shape().get(i - 1));
                plus |= d > 1e-4;
                minus |= d < -1e-4;
            }
            if (plus && minus) throw new Limit("轨道 " + r.edge() + " 在同一测绘边内纵向折返");
        }
    }

    private void gap(double a, double b, int n) {
        if (a == b) throw new Limit("断面 " + a + " 里程投影重合，无法分列");
        rules.computeIfAbsent(Math.max(a, b), k -> new ArrayList<>())
                .add(new Rule(Math.min(a, b), n));
    }

    private void size(Td5Tiles tiles, int controls) {
        var tight = new HashMap<Interval, Integer>();
        for (var r : runs) {
            var a = r.a;
            var b = r.b;
            columns.put(a.u, 0);
            columns.put(b.u, 0);
            if (a.row != b.row && tiles.tip(a) && tiles.tip(b))
                tight.merge(Interval.of(a.u, b.u), Math.abs(a.row - b.row), Math::max);
        }
        if (columns.size() < 2) throw new Limit("站场轨道纵向完全重合");
        for (var g : signals)
            for (int s : new int[] {1, -1})
                feet.merge(
                        new Foot(g.u, row(g.gate.point().xyz()), s),
                        g.gate.kind() == SignalKind.EXIT && s != g.sign ? 2 : 1,
                        Math::max);
        for (var run : runs) {
            var a = run.a;
            var b = run.b;
            int dy = Math.abs(a.row - b.row);
            if (a.u == b.u && dy != 0) continue;
            int n = Math.max(1, dy);
            if (a.head != null && b.head != null)
                n =
                        a.head.gate.kind() == SignalKind.EXIT
                                        && b.head.gate.kind() == SignalKind.EXIT
                                ? 8
                                : 5;
            else if (a.head != null || b.head != null)
                n = (a.head != null ? a : b).head.entry() ? 4 : 2;
            else if (degree(a.node) >= 3 && degree(b.node) >= 3)
                n = tight.getOrDefault(Interval.of(a.u, b.u), 3);
            int l = tiles.margin(a), r = tiles.margin(b), s = a.u < b.u ? 1 : -1;
            if (l + r != 0) n = Math.max(n, 2);
            if (dy > 0) {
                n =
                        Math.max(
                                n,
                                dy
                                        + Math.max(l, feet.getOrDefault(new Foot(a.u, a.row, s), 0))
                                        + Math.max(
                                                r, feet.getOrDefault(new Foot(b.u, b.row, -s), 0)));
                for (var p : List.of(a, b)) {
                    if (degree(p.node) < 3) continue;
                    feet.forEach(
                            (f, w) -> {
                                if (f.u >= Math.min(a.u, b.u)
                                        && f.u <= Math.max(a.u, b.u)
                                        && f.side * (p.u - f.u) > 0
                                        && f.row >= Math.min(a.row, b.row)
                                        && f.row <= Math.max(a.row, b.row))
                                    gap(p.u, f.u, Math.abs(f.row - p.row) + w + 1);
                            });
                }
            }
            gap(a.u, b.u, n);
        }
        for (var st : stocks)
            if (st.pins().size() == 2) {
                double a = u(st.pins().getFirst().xyz()), b = u(st.pins().getLast().xyz());
                if (a != b && columns.containsKey(a) && columns.containsKey(b)) gap(a, b, 8);
            }
        Double prev = null;
        Interval belt = null;
        int x = 1;
        for (double u : columns.keySet()) {
            if (prev != null && !stocks.isEmpty()) {
                var candidate = new Interval(prev, u);
                if (tight.keySet().stream().noneMatch(c -> c.left <= candidate.left && u <= c.right)
                        && (belt == null
                                || Math.abs((u + prev) / 2 - center)
                                        < Math.abs((belt.left + belt.right) / 2 - center)))
                    belt = candidate;
            }
            x++;
            for (var rule : rules.getOrDefault(u, List.of()))
                x = Math.max(x, columns.get(rule.from) + rule.width);
            columns.put(u, x);
            prev = u;
        }
        width = ((Math.max(x + 2, controls) + 9) / 10) * 10;
        height = Math.max(15, 5 * ((rows.size() + 13) / 5));
        int spare = width - x - 2;
        for (var e : columns.entrySet())
            e.setValue(
                    e.getValue()
                            + (belt == null ? spare / 2 : e.getKey() >= belt.right ? spare : 0));
    }

    double col(double u) {
        if (columns.containsKey(u)) return columns.get(u);
        var a = columns.floorEntry(u);
        var b = columns.ceilingEntry(u);
        if (a == null || b == null) throw new Limit("断面超出站场范围 " + u);
        return a.getValue()
                + (b.getValue() - a.getValue()) * (u - a.getKey()) / (b.getKey() - a.getKey());
    }

    XY cell(double x, double row) {
        return new XY(x, (height - rows.size()) / 2 + 1.5 + row);
    }

    XY point(Rail rail, double at) {
        var path = paths.get(rail);
        if (path == null) throw new Limit("测绘轨道未落入盘面 " + rail.edge());
        var a = path.floorEntry(at);
        var b = path.ceilingEntry(at);
        if (a == null) return path.firstEntry().getValue();
        if (b == null || a.getKey().equals(b.getKey())) return a.getValue();
        return a.getValue().mix(b.getValue(), (at - a.getKey()) / (b.getKey() - a.getKey()));
    }

    Td5Layout generate(Map<String, List<Integer>> lettering) {
        devices();
        checkScissors();
        split();
        var tiles = new Td5Tiles(this);
        tiles.arrange();
        var draw = new Td5Elements(this, lettering);
        int blockSlots = blockModes.size();
        int minWidth = Math.max(draw.racks(), blockSlots * 8);
        size(tiles, minWidth);
        if (blockSlots > 0) {
            blockRows = 4;
            height += blockRows;
        }
        tiles.route();
        return draw.finish();
    }
}
