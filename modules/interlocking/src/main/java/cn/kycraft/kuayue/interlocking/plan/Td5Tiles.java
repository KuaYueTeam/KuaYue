package cn.kycraft.kuayue.interlocking.plan;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.EPS;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import static cn.kycraft.kuayue.interlocking.plan.Td5Planner.*;

import java.util.*;

/** Straight and diagonal tiles meet at half-edge contacts. Track cuts never restart the grid. */
final class Td5Tiles {
    private final Td5Planner p;
    private final Map<String, List<Link>> adj = new LinkedHashMap<>();
    private final Map<Pin, Integer> outlets = new IdentityHashMap<>();
    private final Set<Pin> straight = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<String> crossings = new HashSet<>();
    private final Map<String, Integer> moved = new HashMap<>();
    // Five exits need two contacts on each side of the straight strip. This offset
    // only changes the tiles, never the measured node or its electrical limits.
    private final Set<Pin> inset = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Segment> used = new HashSet<>();

    record Link(Pin a, Pin b, String edge) {
        int rise() {
            return b.row() - a.row();
        }

        double slope() {
            return rise() / Math.abs(b.u() - a.u());
        }
    }

    record Segment(XY a, XY b) {}

    Td5Tiles(Td5Planner p) {
        this.p = p;
    }

    boolean tip(Pin a) {
        return p.degree(a.node()) == 3 || outlets.getOrDefault(a, -1) == 0;
    }

    int margin(Pin a) {
        if (inset.contains(a)) return 2;
        return outlets.getOrDefault(a, p.degree(a.node()) == 4 || straight.contains(a) ? 1 : 0);
    }

    private void index() {
        adj.clear();
        for (var r : p.runs)
            for (var l :
                    List.of(
                            new Link(r.a(), r.b(), r.parts().getFirst().rail().edge()),
                            new Link(r.b(), r.a(), r.parts().getLast().rail().edge())))
                if (l.a.node() != null)
                    adj.computeIfAbsent(l.a.node(), k -> new ArrayList<>()).add(l);
    }

    private List<Link> side(String node, int sign) {
        return adj.get(node).stream()
                .filter(l -> (l.b.u() - l.a.u()) * sign > 0)
                .sorted(Comparator.comparingDouble(Link::slope))
                .toList();
    }

    private void shift(Map<String, Double> moves) {
        if (moves.isEmpty()) return;
        var old = List.copyOf(p.rows);
        var all = new TreeSet<>(p.rows);
        all.addAll(moves.values());
        p.rows.clear();
        p.rows.addAll(all);
        java.util.function.Function<Pin, Pin> change =
                a ->
                        new Pin(
                                a.u(),
                                a.node(),
                                a.head(),
                                p.rows.indexOf(moves.getOrDefault(a.node(), old.get(a.row()))));
        p.runs.replaceAll(r -> new Run(change.apply(r.a()), change.apply(r.b()), r.parts()));
        index();
    }

    void arrange() {
        index();
        var moves = new HashMap<String, Double>();
        for (var f : p.forks) {
            String k = f.node();
            var left = side(k, -1);
            var right = side(k, 1);
            if (left.size() + right.size() != p.degree(k))
                throw new Limit(f.name() + " 号岔有垂直岔臂，无法拼接");
            if (left.isEmpty() || right.isEmpty())
                throw new Limit(f.name() + " 号岔全部岔臂朝同一侧，缺少对侧引入线");
            if (p.marked.containsKey(k))
                throw new Limit(p.marked.get(k).label() + " 与 " + f.name() + " 号岔共用岔尖，缺少独立信号单元");
            if (left.size() != 2 || right.size() != 2) continue;
            int a = Math.min(left.getFirst().b.row(), left.getLast().b.row()),
                    b = Math.max(left.getFirst().b.row(), left.getLast().b.row());
            int c = Math.min(right.getFirst().b.row(), right.getLast().b.row()),
                    d = Math.max(right.getFirst().b.row(), right.getLast().b.row());
            if (a == b || c == d) throw new Limit(f.name() + " 号交叉的同侧岔臂重合");
            int here = left.getFirst().a.row();
            if (a < here && here < d || c < here && here < b) continue;
            var options = new ArrayList<Double>();
            for (int i = 0; i < p.rows.size(); i++)
                if (a < i && i < d || c < i && i < b) options.add(p.rows.get(i));
            if (options.isEmpty()) {
                if (a < d) options.add((p.rows.get(a) + p.rows.get(d)) / 2);
                if (c < b) options.add((p.rows.get(c) + p.rows.get(b)) / 2);
            }
            moves.put(
                    k,
                    options.stream()
                            .min(Comparator.comparingDouble(x -> Math.abs(x - p.rows.get(here))))
                            .orElseThrow(() -> new Limit(f.name() + " 号交叉缺少中间行")));
        }
        shift(moves);
        moves.clear();
        var split = new HashSet<String>();
        for (var f : p.forks) {
            var l = side(f.node(), -1);
            var r = side(f.node(), 1);
            var arms = l.size() > r.size() ? l : r;
            if (arms.size() + 1 != p.degree(f.node())) continue;
            int here = arms.getFirst().a.row();
            var levels = arms.stream().map(z -> z.b.row()).sorted().distinct().toList();
            if (levels.size() == arms.size()) {
                int row;
                if (arms.size() >= 4) {
                    var measured = p.map.forks.get(f.node());
                    String normal = measured.exits().get(measured.normal());
                    row =
                            arms.stream()
                                    .filter(a -> normal.equals(a.edge()))
                                    .findFirst()
                                    .orElseThrow(() -> new Limit(f.name() + " 号岔缺少测绘定位股"))
                                    .b
                                    .row();
                } else
                    row =
                            arms.size() == 3
                                    ? levels.get(1)
                                    : Math.clamp(here, levels.getFirst(), levels.getLast());
                moves.put(f.node(), p.rows.get(row));
            } else if (arms.size() == 3 && levels.size() == 2) {
                if (arms.getFirst().slope() == arms.get(1).slope()
                        || arms.getLast().slope() == arms.get(1).slope()
                        || arms.getFirst().b.row() >= arms.getLast().b.row())
                    throw new Limit(f.name() + " 号三向岔无法区分出口");
                split.add(f.node());
                moves.put(
                        f.node(),
                        (p.rows.get(levels.getFirst()) + p.rows.get(levels.getLast())) / 2);
            }
        }
        shift(moves);
        for (var f : p.forks) {
            if (p.degree(f.node()) >= 5) {
                var left = side(f.node(), -1);
                var right = side(f.node(), 1);
                var arms = left.size() > right.size() ? left : right;
                if (arms.size() + 1 != p.degree(f.node())
                        || arms.stream().filter(a -> a.rise() == 0).count() != 1)
                    throw new Limit(f.name() + " 号多向岔需要一条引入线和一条定位股");
                straight.add((left.size() == 1 ? left : right).getFirst().a());
                // Only the side with two branches needs a second departure point.
                for (int sign : new int[] {-1, 1}) {
                    var branches =
                            arms.stream()
                                    .filter(a -> sign * a.rise() > 0)
                                    .sorted(Comparator.comparingDouble(a -> Math.abs(a.slope())))
                                    .toList();
                    if (branches.isEmpty() || branches.size() > 2)
                        throw new Limit(f.name() + " 号多向岔定位股两侧各需一至两个出口");
                    if (branches.size() == 2) inset.add(branches.getFirst().a());
                }
                continue;
            }
            if (p.degree(f.node()) != 4) continue;
            var l = side(f.node(), -1);
            var r = side(f.node(), 1);
            if (l.size() == 2 && r.size() == 2) {
                var a = l.getFirst();
                var b = l.getLast();
                var c = r.getFirst();
                var d = r.getLast();
                boolean down = a.rise() < 0 && d.rise() > 0, up = b.rise() > 0 && c.rise() < 0;
                if (!down && !up) throw new Limit(f.name() + " 号交叉没有可用的贯通斜线");
                boolean first =
                        up
                                && (!down
                                        || Math.abs(a.slope()) + Math.abs(d.slope())
                                                <= Math.abs(b.slope()) + Math.abs(c.slope()));
                straight.add((first ? a : b).a);
                straight.add((first ? d : c).a);
            } else {
                straight.add((l.size() == 1 ? l : r).getFirst().a);
                if (split.contains(f.node())) {
                    var arms = l.size() == 3 ? l : r;
                    for (int i = 0; i < 3; i++) outlets.put(arms.get(i).a, i == 1 ? 1 : 0);
                }
            }
        }
        var positions = new HashMap<XY, String>();
        adj.forEach(
                (id, links) -> {
                    var a = links.getFirst().a;
                    var prev = positions.put(new XY(a.u(), a.row()), id);
                    if (prev != null) {
                        crossings.add(id);
                        crossings.add(prev);
                    }
                });
    }

    private boolean movable(Pin a) {
        if (p.degree(a.node()) == 3) return true;
        if (a.head() != null || p.degree(a.node()) != 2) return false;
        var pair = adj.get(a.node());
        return (pair.getFirst().b.u() > a.u()) == (pair.getLast().b.u() > a.u());
    }

    private void tighten() {
        record Key(double a, double b, int y) {}
        var units = new LinkedHashMap<Key, Set<String>>();
        for (var r : p.runs) {
            var a = r.a();
            var b = r.b();
            if (a.u() > b.u()) {
                var c = a;
                a = b;
                b = c;
            }
            if (!movable(a)
                    || !movable(b)
                    || Math.abs(a.row() - b.row()) != 1
                    || p.col(b.u()) - p.col(a.u()) <= 1) continue;
            var ends =
                    units.computeIfAbsent(
                            new Key(a.u(), b.u(), Math.min(a.row(), b.row())),
                            k -> new LinkedHashSet<>());
            ends.add(a.node());
            ends.add(b.node());
        }
        outer:
        for (var e : units.entrySet()) {
            var k = e.getKey();
            var ends = e.getValue();
            int x = p.columns.get(k.a), z = p.columns.get(k.b), lo = x, hi = z - 1;
            for (var node : ends)
                for (var l : adj.get(node)) {
                    if (l.a.head() != null || moved.containsKey(node)) continue outer;
                    if (ends.contains(l.b.node())) continue;
                    if (l.rise() != 0) continue outer;
                    int clearance = l.b.head() != null ? 2 : 1;
                    int near =
                            moved.getOrDefault(l.b.node(), p.columns.get(l.b.u()))
                                    - (l.a.u() == k.b ? 1 : 0);
                    if (l.b.u() > l.a.u()) hi = Math.min(hi, near - clearance);
                    else lo = Math.max(lo, near + clearance);
                }
            if (lo > hi) continue;
            int left = Math.clamp((x + z - 1) / 2, lo, hi);
            for (var node : ends)
                moved.put(node, left + (adj.get(node).getFirst().a.u() == k.b ? 1 : 0));
        }
    }

    private int lead(Pin a) {
        if (outlets.getOrDefault(a, 0) == 1) return -1;
        if (straight.contains(a)) return 1;
        return crossings.contains(a.node()) || p.degree(a.node()) >= 3 ? 0 : -1;
    }

    void route() {
        tighten();
        for (var run : p.runs) {
            var a = run.a();
            var b = run.b();
            int x = moved.getOrDefault(a.node(), p.columns.get(a.u())),
                    z = moved.getOrDefault(b.node(), p.columns.get(b.u()));
            int sign = Integer.signum(z - x);
            if (inset.contains(a)) x += sign * 2;
            if (inset.contains(b)) z -= sign * 2;
            int y = a.row(),
                    w = b.row(),
                    dx = Math.abs(z - x),
                    dy = Math.abs(w - y),
                    sx = Integer.signum(z - x),
                    sy = Integer.signum(w - y);
            var corners = new ArrayList<XY>();
            corners.add(p.cell(x, y));
            if (dx != 0 && dy != 0) {
                int spare = dx - dy, l = lead(a), r = lead(b);
                if (spare < Math.max(0, l) + Math.max(0, r))
                    throw new Limit("接点 " + a.node() + " 至 " + b.node() + " 斜向单元列数不足");
                if (l >= 0 && r >= 0 && l + r != spare) {
                    if (dy < 2) throw new Limit("接点 " + a.node() + " 与 " + b.node() + " 相邻岔尖格位冲突");
                    int m = dy / 2;
                    corners.add(p.cell(x + sx * l, y));
                    corners.add(p.cell(x + sx * (l + m), y + sy * m));
                    corners.add(p.cell(z - sx * (r + dy - m), y + sy * m));
                    corners.add(p.cell(z - sx * r, w));
                } else {
                    if (l < 0) {
                        l = r >= 0 ? spare - r : x < z ? spare / 2 : spare - spare / 2;
                        if (r < 0)
                            l =
                                    Math.max(
                                            p.feet.getOrDefault(new Foot(a.u(), y, sx), 0),
                                            Math.min(
                                                    l,
                                                    spare
                                                            - p.feet.getOrDefault(
                                                                    new Foot(b.u(), w, -sx), 0)));
                    }
                    corners.add(p.cell(x + sx * l, y));
                    corners.add(p.cell(x + sx * (l + dy), w));
                }
            }
            corners.add(p.cell(z, w));
            if (dx + dy == 0) throw new Limit("轨段两个端点重合 " + a.node());
            var path = new TreeMap<Double, XY>();
            path.put(0d, corners.getFirst());
            for (int i = 1; i < corners.size(); i++) {
                var start = corners.get(i - 1);
                var end = corners.get(i);
                int count =
                        (int) Math.max(Math.abs(end.x() - start.x()), Math.abs(end.y() - start.y()))
                                * (start.y() != end.y() ? 2 : 1);
                var last = start;
                for (int j = 1; j <= count; j++) {
                    var q = start.mix(end, (double) j / count);
                    if (!used.add(new Segment(last, q)) || !used.add(new Segment(q, last)))
                        throw new Limit("接点 " + a.node() + " 附近两条独立轨道光带重叠");
                    path.put(
                            dx == 0
                                    ? Math.abs(q.y() - corners.getFirst().y()) / dy
                                    : Math.abs(q.x() - x) / dx,
                            q);
                    last = q;
                }
            }
            double total =
                    run.parts().stream().mapToDouble(q -> Math.abs(q.stop() - q.start())).sum();
            double offset = 0, measured = 0;
            for (var part : run.parts()) {
                measured += Math.abs(part.stop() - part.start()) / total;
                double next = part == run.parts().getLast() ? 1 : measured;
                var rail = part.rail();
                if (part != run.parts().getLast()
                        && dy == 0
                        && !moved.containsKey(a.node())
                        && !moved.containsKey(b.node())) {
                    String node = part.stop() > part.start() ? rail.b() : rail.a();
                    double cut = (p.col(p.u(p.vertices.get(node))) - x) / (z - x);
                    if (cut > offset + EPS && cut < 1 - EPS) next = cut;
                }
                if (next <= offset) throw new Limit("测绘切点顺序冲突 " + rail.edge());
                var out = p.paths.computeIfAbsent(rail, k -> new TreeMap<>());
                out.put(part.start(), at(path, offset));
                for (var e : path.subMap(offset, false, next, false).entrySet()) {
                    double t = (e.getKey() - offset) / (next - offset);
                    out.put(part.start() + t * (part.stop() - part.start()), e.getValue());
                }
                out.put(part.stop(), at(path, next));
                offset = next;
            }
        }
    }

    static XY at(NavigableMap<Double, XY> path, double t) {
        var a = path.floorEntry(t);
        var b = path.ceilingEntry(t);
        if (a == null || b == null) throw new Limit("光带测绘范围不连续");
        if (a.getKey().equals(b.getKey())) return a.getValue();
        return a.getValue().mix(b.getValue(), (t - a.getKey()) / (b.getKey() - a.getKey()));
    }
}
