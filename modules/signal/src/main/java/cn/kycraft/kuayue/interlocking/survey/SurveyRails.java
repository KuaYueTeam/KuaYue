package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulator;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntry;
import cn.kycraft.kuayue.interlocking.signal.passing.PassingSignal;
import cn.kycraft.kuayue.interlocking.signal.platform.StationExit;
import cn.kycraft.kuayue.interlocking.signal.shunt.ShuntSignal;
import cn.kycraft.kuayue.interlocking.signal.turnout.LogicalTurnout;
import cn.kycraft.kuayue.interlocking.signal.turnout.SwitchGeometry;

import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.SignalBoundary;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Predicate;

/**
 * Paper copy of one connected area, clipped at signal cross sections. All offsets are in metres.
 */
public final class SurveyRails {
    static final double EPS = 1e-6;

    public record Point(String edge, double at, Vec3 xyz, String address) {
        public Point(String edge, double at, Vec3 xyz) {
            this(edge, at, xyz, "");
        }

        public String key() {
            return address.isEmpty() ? cutId(edge, at) : address;
        }

        public static Point of(TrackGraphLocation loc) {
            var e = loc.graph.getConnection(loc.edge.map(loc.graph::locateNode));
            return point(e, loc.position);
        }
    }

    public record Rail(
            String edge,
            String a,
            String b,
            double lo,
            double hi,
            List<Vec3> shape,
            RailRef source) {
        public Rail {
            shape = List.copyOf(shape);
        }

        public Rail(String edge, String a, String b, double lo, double hi, List<Vec3> shape) {
            this(edge, a, b, lo, hi, shape, null);
        }

        Point point(double at) {
            return new Point(edge, at, xyz(at), source == null ? "" : source.at(at).address());
        }

        public Vec3 xyz(double at) {
            if (source != null && source.straight()) return source.at(at).straightPosition();
            double i = Math.clamp((at - lo) / (hi - lo), 0, 1) * (shape.size() - 1);
            int n = Math.min((int) i, shape.size() - 2);
            return shape.get(n).lerp(shape.get(n + 1), i - n);
        }

        String vertex(double at) {
            if (Math.abs(at - lo) < EPS) return a;
            if (Math.abs(at - hi) < EPS) return b;
            return cutId(edge, at);
        }
    }

    public enum SignalKind {
        ENTRY("进站"),
        EXIT("出站"),
        BLOCK("通过"),
        CHAIN("连锁"),
        SHUNT("调车");

        final String label;

        SignalKind(String label) {
            this.label = label;
        }
    }

    public record Gate(
            Point point,
            boolean forward,
            SignalKind kind,
            java.util.UUID id,
            String number,
            SignalConfiguration configuration) {
        public Gate(Point point, boolean forward, SignalKind kind, UUID id, String number) {
            this(point, forward, kind, id, number, null);
        }

        public Gate(Point point, boolean forward, SignalKind kind) {
            this(
                    point,
                    forward,
                    kind,
                    java.util.UUID.nameUUIDFromBytes(
                            (point.key() + ":" + forward + ":" + kind)
                                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    "");
        }

        public boolean entry() {
            return kind == SignalKind.ENTRY;
        }

        public boolean division() {
            return kind == SignalKind.BLOCK && configuration != null && configuration.division();
        }

        public boolean boundary() {
            return entry() || division();
        }

        public boolean exit() {
            return kind == SignalKind.EXIT;
        }
    }

    public record Leg(String edge, double from, double to) {
        public double length() {
            return Math.abs(to - from);
        }

        public boolean contains(Point p) {
            return edge.equals(p.edge)
                    && p.at >= Math.min(from, to) - EPS
                    && p.at <= Math.max(from, to) + EPS;
        }
    }

    /** A surveyed electrical joint, independent of any signal at the same cross section. */
    public record Insulator(Point point, UUID id) {}

    /** One site per physical junction. An empty fitted mask is a surveyed, bare fork. */
    public record MeasuredFork(String vertex, List<String> exits, int normal, int fitted) {
        public MeasuredFork {
            exits = List.copyOf(exits);
        }

        public boolean installed(int slot) {
            return (fitted & (1 << slot)) != 0;
        }

        public String outlet(int index) {
            if (index < 0) return "岔前";
            if (exits.size() == 2 && index != normal) return "曲股";
            return SwitchGeometry.branchLabel(index, exits.size(), normal);
        }

        public boolean reverse(int slot, String a, String b) {
            int index = Math.max(exits.indexOf(a), exits.indexOf(b));
            if (index < 0) throw new IllegalArgumentException("道岔轨道端与测绘不一致");
            return (index <= slot) != (normal <= slot);
        }
    }

    public final Map<String, MeasuredFork> forks;
    public final List<Rail> rails;
    public final List<Gate> gates;
    public final List<Insulator> insulators;
    final Set<String> turns;

    SurveyRails(List<Rail> rails, List<Gate> gates, Set<String> turns) {
        this(rails, gates, List.of(), turns);
    }

    SurveyRails(List<Rail> rails, List<Gate> gates, List<Insulator> insulators, Set<String> turns) {
        this(rails, gates, insulators, turns, Map.of());
    }

    public SurveyRails(
            List<Rail> rails,
            List<Gate> gates,
            List<Insulator> insulators,
            Set<String> turns,
            Map<String, MeasuredFork> forks) {
        this.forks = Map.copyOf(forks);
        this.rails = List.copyOf(rails);
        this.gates = List.copyOf(gates);
        this.insulators = List.copyOf(insulators);
        this.turns = Set.copyOf(turns);
    }

    static final SurveyRails EMPTY = new SurveyRails(List.of(), List.of(), Set.of());

    @Override
    public boolean equals(Object o) {
        return o instanceof SurveyRails map
                && rails.equals(map.rails)
                && gates.equals(map.gates)
                && insulators.equals(map.insulators)
                && forks.equals(map.forks)
                && turns.equals(map.turns);
    }

    @Override
    public int hashCode() {
        return Objects.hash(rails, gates, insulators, turns, forks);
    }

    private static String node(TrackNode n) {
        var p = n.getLocation();
        return p.dimension.location()
                + "/"
                + p.getX()
                + ","
                + p.getY()
                + ","
                + p.getZ()
                + ","
                + p.yOffsetPixels;
    }

    public static boolean positive(TrackEdge e) {
        return RailRef.positive(e);
    }

    private static String edge(TrackEdge e) {
        String a = node(e.node1), b = node(e.node2);
        return a.compareTo(b) < 0 ? a + "~" + b : b + "~" + a;
    }

    private static String cutId(String edge, double at) {
        return edge + "@" + Math.round(at * 1e6);
    }

    private static String vertex(TrackEdge e, double at) {
        if (at < EPS) return node(e.node1);
        if (e.getLength() - at < EPS) return node(e.node2);
        return cutId(edge(e), positive(e) ? at : e.getLength() - at);
    }

    public static Point point(TrackEdge e, double d) {
        var ref = RailRef.of(e, d);
        return new Point(
                edge(e),
                positive(e) ? d : e.getLength() - d,
                ref.straight() ? ref.straightPosition() : e.getPosition(null, d / e.getLength()),
                ref.address());
    }

    private static String oriented(TrackEdge e) {
        return edge(e) + (positive(e) ? "+" : "-");
    }

    boolean continues(Leg prior, Leg next) {
        return sameDirection(prior, next) || turns.contains(oriented(prior) + ">" + oriented(next));
    }

    private static String oriented(Leg l) {
        return l.edge + (l.to > l.from ? "+" : "-");
    }

    static boolean cutsSurvey(TrackEdgePoint point) {
        return point instanceof StationEntry
                || point instanceof PassingSignal passing && passing.configuration().division();
    }

    public static SurveyRails capture(TrackGraphLocation seed) {
        var cuts = List.of(seed);
        var graph =
                new RailPlanGraph(
                        seed.graph,
                        cuts,
                        p -> p instanceof ConfiguredSignal || p instanceof SignalBoundary);
        var start = graph.at(seed);
        if (start == null) throw new IllegalArgumentException("选点未接入轨道");
        var visited = new HashSet<RailPlanGraph.Vertex>();
        var arcs = new LinkedHashSet<RailPlanGraph.Arc>();
        var queue = new ArrayDeque<RailPlanGraph.Vertex>();
        queue.add(start);
        while (!queue.isEmpty()) {
            var v = queue.remove();
            if (!visited.add(v)) continue;
            if (v.devices.stream().anyMatch(SurveyRails::cutsSurvey)) {
                if (v == start) throw new IllegalArgumentException("请点测绘边界一侧的钢轨");
                continue;
            }
            for (var a : v.arcs) {
                arcs.add(a);
                queue.add(a.to());
            }
        }
        var approaches = new HashMap<RailPlanGraph.Vertex, Integer>();
        for (var arc : arcs)
            if (arc.to().devices.stream().anyMatch(SurveyRails::cutsSurvey))
                approaches.merge(arc.to(), 1, Integer::sum);
        for (var a : List.copyOf(arcs)) {
            var reverse =
                    a.to().arcs.stream()
                            .filter(b -> b.to() == a.from() && b.edge().node1 == a.edge().node2)
                            .findFirst();
            reverse.ifPresent(arcs::add);
        }
        var rails = new TreeMap<String, Rail>();
        var signals = new LinkedHashSet<Gate>();
        var insulators = new LinkedHashMap<UUID, Insulator>();
        var turns = new HashSet<String>();
        for (var a : arcs) {
            var e = a.edge();
            double lo = positive(e) ? a.start() : e.getLength() - a.end();
            double hi = lo + a.length();
            String key = cutId(edge(e), lo);
            if (!rails.containsKey(key) && a.length() > EPS) {
                int count = e.isTurn() ? Math.max(2, (int) Math.ceil(a.length())) : 1;
                var shape = new ArrayList<Vec3>();
                for (int i = 0; i <= count; i++)
                    shape.add(
                            a.position(positive(e) ? (double) i / count : 1 - (double) i / count));
                var x = vertex(e, a.start());
                var y = vertex(e, a.end());
                // Both sides can be reached via a crossover. Keep the cut closed on
                // this rail even though the paper legitimately contains both sides.
                if (approaches.getOrDefault(a.from(), 0) > 1) x += "!" + oriented(e);
                if (approaches.getOrDefault(a.to(), 0) > 1)
                    y += "!" + edge(e) + (positive(e) ? "-" : "+");
                rails.put(
                        key,
                        new Rail(
                                edge(e),
                                positive(e) ? x : y,
                                positive(e) ? y : x,
                                lo,
                                hi,
                                List.copyOf(shape),
                                RailRef.of(e, 0).at(0)));
            }
            for (var p : a.from().devices) addGate(signals, p, e);
            for (var p : a.to().devices) addGate(signals, p, e);
            // Joints are annotations, not new survey cuts: retain the existing station extent
            // and route geometry, including when a joint shares a signal's cross section.
            if (positive(e))
                for (var p : e.getEdgeData().getPoints()) {
                    if (!(p instanceof TrackInsulator)) continue;
                    double at = p.getLocationOn(e);
                    if (at >= a.start() - EPS && at <= a.end() + EPS)
                        insulators.putIfAbsent(p.id, new Insulator(point(e, at), p.id));
                }
            for (var next : a.to().arcs) {
                if (next.to() != a.from()
                        && next.edge() != e
                        && e.canTravelTo(next.edge())
                        && arcs.contains(next))
                    turns.add(oriented(e) + ">" + oriented(next.edge()));
            }
        }
        var forks = new TreeMap<String, MeasuredFork>();
        var fitted = new HashMap<TrackNodeLocation, Integer>();
        for (var p : seed.graph.getPoints(LogicalTurnout.type()))
            if (p.linked(seed.graph)) fitted.put(p.site, p.fitted());
        for (var arc : arcs) {
            var n = arc.edge().node1;
            var id = node(n);
            if (forks.containsKey(id) || seed.graph.getConnectionsFrom(n).size() < 3) continue;
            var shape = SwitchGeometry.find(seed.graph, n.getLocation());
            if (shape == null) {
                forks.put(id, new MeasuredFork(id, List.of(), 0, 0));
                continue;
            }
            var exits =
                    shape.exits().stream()
                            .map(
                                    k ->
                                            edge(
                                                    seed.graph
                                                            .getConnectionsFrom(n)
                                                            .get(seed.graph.locateNode(k))))
                            .toList();
            int mask = fitted.getOrDefault(shape.site(), 0);
            forks.put(id, new MeasuredFork(id, exits, shape.normal(), mask));
        }
        return new SurveyRails(
                List.copyOf(rails.values()),
                signals.stream()
                        .sorted(
                                Comparator.comparing((Gate g) -> g.point.key())
                                        .thenComparing(Gate::kind)
                                        .thenComparing(Gate::forward))
                        .toList(),
                insulators.values().stream()
                        .sorted(Comparator.comparing(i -> i.point().key()))
                        .toList(),
                turns,
                forks);
    }

    private static void addGate(Set<Gate> out, TrackEdgePoint p, TrackEdge e) {
        if (p instanceof ConfiguredSignal || p instanceof SignalBoundary) {
            if (!p.edgeLocation.either(n -> n.equals(e.node1.getLocation()))
                    || !p.edgeLocation.either(n -> n.equals(e.node2.getLocation()))) return;
            if (!positive(e)) return;
            if (p instanceof SignalBoundary boundary) {
                for (boolean primary : List.of(true, false)) {
                    if (boundary.blockEntities.get(primary).isEmpty()) continue;
                    var kind =
                            boundary.types.get(primary)
                                            == com.simibubi.create.content.trains.signal.SignalBlock
                                                    .SignalType.CROSS_SIGNAL
                                    ? SignalKind.CHAIN
                                    : SignalKind.BLOCK;
                    out.add(
                            new Gate(
                                    point(e, p.getLocationOn(e)),
                                    primary == p.isPrimary(e.node2),
                                    kind));
                }
                return;
            }
            var signal = (ConfiguredSignal) p;
            SignalKind kind =
                    switch (signal) {
                        case StationEntry entry -> SignalKind.ENTRY;
                        case StationExit exit -> SignalKind.EXIT;
                        case ShuntSignal shunt -> SignalKind.SHUNT;
                        default -> SignalKind.BLOCK;
                    };
            out.add(
                    new Gate(
                            point(e, p.getLocationOn(e)),
                            p.isPrimary(e.node2) == positive(e),
                            kind,
                            p.id,
                            signal instanceof PassingSignal passing ? passing.number() : "",
                            signal.configuration()));
        }
    }

    Rail rail(Point p) {
        return rails.stream()
                .filter(
                        r ->
                                r.edge.equals(p.edge)
                                        && p.at >= r.lo - EPS
                                        && p.at <= r.hi + EPS
                                        && (p.address.isEmpty()
                                                || r.point(p.at).key().equals(p.key()))
                                        && r.xyz(p.at).distanceTo(p.xyz) < 0.12)
                .findFirst()
                .orElse(null);
    }

    public Point pointAt(String edge, double at) {
        for (var r : rails)
            if (r.edge.equals(edge) && at >= r.lo - EPS && at <= r.hi + EPS) return r.point(at);
        return null;
    }

    /** Compare the saved physical route, allowing Create to subdivide its edges differently. */
    public static boolean samePath(SurveyRails a, List<Leg> left, SurveyRails b, List<Leg> right) {
        if (left.isEmpty() || right.isEmpty()) return left.isEmpty() && right.isEmpty();
        if (Math.abs(StationSheet.length(left) - StationSheet.length(right)) > EPS) return false;
        var distances = new TreeSet<Double>();
        for (var path : List.of(left, right)) {
            double at = 0;
            distances.add(at);
            for (var leg : path) {
                distances.add(at + leg.length() / 2);
                at += leg.length();
                distances.add(at);
            }
        }
        for (double distance : distances) {
            var x = a.along(left, distance);
            var y = b.along(right, distance);
            if (x == null || y == null || !x.key().equals(y.key())) return false;
        }
        return true;
    }

    private Point along(List<Leg> path, double distance) {
        for (var leg : path) {
            if (distance <= leg.length() + EPS)
                return pointAt(
                        leg.edge,
                        leg.from
                                + Math.copySign(
                                        Math.clamp(distance, 0, leg.length()), leg.to - leg.from));
            distance -= leg.length();
        }
        return null;
    }

    boolean boundaryAt(Point p) {
        return gates.stream().anyMatch(g -> g.boundary() && g.point.key().equals(p.key()));
    }

    boolean entryAt(Point p) {
        return gates.stream().anyMatch(g -> g.entry() && g.point.key().equals(p.key()));
    }

    /** A boundary is covered when surveyed rails reach its cut from both sides. */
    static Set<String> joinedBoundaries(Collection<SurveyRails> maps) {
        var before = new HashSet<String>();
        var after = new HashSet<String>();
        for (var map : maps) {
            var gatesByEdge = new HashMap<String, List<Point>>();
            for (var gate : map.gates)
                if (gate.boundary())
                    gatesByEdge
                            .computeIfAbsent(gate.point.edge, k -> new ArrayList<>())
                            .add(gate.point);
            for (var rail : map.rails) {
                var points = gatesByEdge.get(rail.edge);
                if (points == null) continue;
                for (var p : points) {
                    if (Math.abs(rail.hi - p.at) < EPS) before.add(p.key());
                    if (Math.abs(rail.lo - p.at) < EPS) after.add(p.key());
                }
            }
        }
        before.retainAll(after);
        return before;
    }

    private record Step(String from, String to, Leg leg) {}

    private Map<String, List<Step>> split(List<Point> pins) {
        var adj = new HashMap<String, List<Step>>();
        for (var rail : rails) {
            var cuts = new TreeSet<Double>();
            cuts.add(rail.lo);
            cuts.add(rail.hi);
            for (var p :
                    java.util.stream.Stream.concat(pins.stream(), gates.stream().map(Gate::point))
                            .toList())
                if (rail.edge.equals(p.edge) && p.at > rail.lo + EPS && p.at < rail.hi - EPS)
                    cuts.add(p.at);
            double prev = cuts.first();
            for (double next : cuts.tailSet(prev, false)) {
                String a = rail.vertex(prev), b = rail.vertex(next);
                adj.computeIfAbsent(a, k -> new ArrayList<>())
                        .add(new Step(a, b, new Leg(rail.edge, prev, next)));
                adj.computeIfAbsent(b, k -> new ArrayList<>())
                        .add(new Step(b, a, new Leg(rail.edge, next, prev)));
                prev = next;
            }
        }
        return adj;
    }

    private boolean permits(Step last, Step next) {
        return last == null
                || !last.from.equals(next.to)
                        && (oriented(last.leg).equals(oriented(next.leg))
                                || turns.contains(oriented(last.leg) + ">" + oriented(next.leg)));
    }

    /**
     * Search with the incoming rail and next mandatory point as state, including across turnouts.
     */
    public List<Leg> path(List<Point> pins) {
        return path(pins, l -> true, l -> true);
    }

    List<Leg> path(List<Point> pins, Predicate<Leg> firstLeg, Predicate<Leg> lastLeg) {
        return path(pins, Collections.nCopies(pins.size(), null), firstLeg, lastLeg);
    }

    List<Leg> path(
            List<Point> pins, List<Leg> headings, Predicate<Leg> firstLeg, Predicate<Leg> lastLeg) {
        return shortest(pins, headings, firstLeg, lastLeg, false).legs();
    }

    /**
     * Enumerate actual saved connections; unlike shortest(), this never picks a route by length.
     */
    List<List<Leg>> paths(Point start, Point end, Predicate<Leg> first, Predicate<Leg> last) {
        var a = rail(start);
        var b = rail(end);
        if (a == null || b == null) return List.of();
        var adjacency = split(List.of(start, end));
        var found = new ArrayList<List<Leg>>();
        enumerate(
                adjacency,
                a.vertex(start.at()),
                b.vertex(end.at()),
                null,
                first,
                last,
                new HashSet<>(),
                new ArrayList<>(),
                found);
        return List.copyOf(found);
    }

    private void enumerate(
            Map<String, List<Step>> adjacency,
            String here,
            String end,
            Step prior,
            Predicate<Leg> first,
            Predicate<Leg> last,
            Set<String> visited,
            List<Leg> path,
            List<List<Leg>> found) {
        if (here.equals(end) && !path.isEmpty()) {
            if (last.test(path.getLast())) found.add(List.copyOf(path));
            if (found.size() > 256) throw new IllegalArgumentException("已测路径过多，请明确经过股道");
            return;
        }
        if (!visited.add(here)) return;
        for (var step : adjacency.getOrDefault(here, List.of())) {
            if (!permits(prior, step) || prior == null && !first.test(step.leg())) continue;
            path.add(step.leg());
            enumerate(adjacency, step.to(), end, step, first, last, visited, path, found);
            path.removeLast();
        }
        visited.remove(here);
    }

    public List<Double> turnouts(List<Leg> path) {
        var adjacency = split(List.of());
        var result = new ArrayList<Double>();
        double at = 0;
        for (var leg : path) {
            var point = pointAt(leg.edge(), leg.to());
            at += leg.length();
            if (point != null
                    && adjacency.getOrDefault(rail(point).vertex(point.at()), List.of()).size() > 2)
                result.add(at);
        }
        return List.copyOf(result);
    }

    SurveyRails restrictedTo(List<Leg> path) {
        var clipped = new LinkedHashMap<String, Rail>();
        for (var leg : path) {
            double lo = Math.min(leg.from(), leg.to()), hi = Math.max(leg.from(), leg.to());
            for (var rail : rails) {
                if (!rail.edge().equals(leg.edge())) continue;
                double a = Math.max(lo, rail.lo()), b = Math.min(hi, rail.hi());
                if (b <= a + EPS) continue;
                clipped.put(
                        rail.edge() + "/" + a + "/" + b,
                        new Rail(
                                rail.edge(),
                                rail.vertex(a),
                                rail.vertex(b),
                                a,
                                b,
                                List.of(rail.xyz(a), rail.xyz(b)),
                                rail.source()));
            }
        }
        return new SurveyRails(
                List.copyOf(clipped.values()),
                gates,
                insulators.stream()
                        .filter(i -> path.stream().anyMatch(l -> l.contains(i.point())))
                        .toList(),
                turns);
    }

    record PathResult(List<Leg> legs, boolean unique) {}

    PathResult shortest(
            List<Point> pins,
            List<Leg> headings,
            Predicate<Leg> firstLeg,
            Predicate<Leg> lastLeg,
            boolean checkTies) {
        if (pins.size() < 2 || pins.stream().anyMatch(p -> rail(p) == null))
            return new PathResult(List.of(), false);
        var vertices =
                pins.stream()
                        .map(
                                p ->
                                        rails.stream()
                                                .filter(
                                                        r ->
                                                                r.edge.equals(p.edge)
                                                                        && p.at >= r.lo - EPS
                                                                        && p.at <= r.hi + EPS)
                                                .map(r -> r.vertex(p.at))
                                                .collect(java.util.stream.Collectors.toSet()))
                        .toList();
        var adj = split(pins);
        record State(String vertex, Step last, int index) {}
        record Visit(State state, double cost) {}
        var queue = new PriorityQueue<Visit>(Comparator.comparingDouble(Visit::cost));
        var previous = new HashMap<State, State>();
        var best = new HashMap<State, Double>();
        for (var v : vertices.getFirst()) {
            var first = new State(v, null, 1);
            queue.add(new Visit(first, 0));
            best.put(first, 0d);
        }
        var tied = new HashSet<State>();
        State end = null;
        double length = Double.POSITIVE_INFINITY;
        boolean unique = true;
        while (!queue.isEmpty()) {
            var visit = queue.remove();
            var state = visit.state;
            if (visit.cost > best.get(state)) continue;
            if (visit.cost > length + EPS) break;
            if (state.index == vertices.size()) {
                if (end != null) unique = false;
                else {
                    end = state;
                    length = visit.cost;
                    unique = !tied.contains(state);
                }
                if (!checkTies) break;
                continue;
            }
            for (var step : adj.getOrDefault(state.vertex, List.of())) {
                if (!permits(state.last, step) || state.last == null && !firstLeg.test(step.leg))
                    continue;
                int i = state.index;
                if (vertices.get(i).contains(step.to)
                        && (headings.get(i) == null || sameDirection(headings.get(i), step.leg))
                        && (i != vertices.size() - 1 || lastLeg.test(step.leg))) i++;
                var next = new State(step.to, step, i);
                double cost = visit.cost + step.leg.length();
                double known = best.getOrDefault(next, Double.POSITIVE_INFINITY);
                if (cost >= known - EPS) {
                    if (checkTies && Math.abs(cost - known) < EPS) tied.add(next);
                    continue;
                }
                if (checkTies) {
                    if (tied.contains(state)) tied.add(next);
                    else tied.remove(next);
                }
                best.put(next, cost);
                previous.put(next, state);
                queue.add(new Visit(next, cost));
            }
        }
        var result = new LinkedList<Leg>();
        for (var s = end; s != null && s.last != null; s = previous.get(s))
            result.addFirst(s.last.leg);
        return new PathResult(List.copyOf(result), end != null && unique);
    }

    /** Connected parts of a sheet can be distinct after assembling several surveys at a desk. */
    public Map<String, Integer> components() {
        var adjacent = new HashMap<String, List<String>>();
        for (var rail : rails) {
            adjacent.computeIfAbsent(rail.a, k -> new ArrayList<>()).add(rail.b);
            adjacent.computeIfAbsent(rail.b, k -> new ArrayList<>()).add(rail.a);
        }
        var result = new HashMap<String, Integer>();
        for (var start : adjacent.keySet()) {
            if (result.containsKey(start)) continue;
            int group = result.size();
            var pending = new ArrayDeque<String>();
            pending.add(start);
            result.put(start, group);
            while (!pending.isEmpty())
                for (var next : adjacent.get(pending.remove()))
                    if (result.putIfAbsent(next, group) == null) pending.add(next);
        }
        return result;
    }

    /** Sampling a different seed may split an unchanged physical edge into different pieces. */
    public static List<Leg> continuousLegs(List<Leg> path) {
        var result = new ArrayList<Leg>();
        for (var leg : path) {
            if (!result.isEmpty()
                    && sameDirection(result.getLast(), leg)
                    && Math.abs(result.getLast().to - leg.from) < EPS) {
                var previous = result.removeLast();
                result.add(new Leg(leg.edge, previous.from, leg.to));
            } else result.add(leg);
        }
        return result;
    }

    static boolean sameDirection(Leg a, Leg b) {
        return a.edge.equals(b.edge) && (a.to > a.from) == (b.to > b.from);
    }

    static List<Leg> reverse(List<Leg> path) {
        return path.reversed().stream().map(l -> new Leg(l.edge, l.to, l.from)).toList();
    }

    record Branch(boolean backwards, Point turnout, List<Leg> tail) {
        List<Leg> appendTo(List<Leg> path) {
            var result = new ArrayList<>(backwards ? reverse(path) : path);
            result.addAll(tail);
            return backwards ? reverse(result) : result;
        }
    }

    List<Branch> branches(List<Leg> path, boolean oneWay) {
        if (path.isEmpty()) return List.of();
        var choices = new ArrayList<Branch>();
        for (boolean backwards : oneWay ? List.of(false) : List.of(false, true)) {
            var last = (backwards ? reverse(path) : path).getLast();
            var tip = pointAt(last.edge, last.to);
            if (tip == null || atExit(tip.edge, tip.at)) continue;
            var adj = split(List.of(tip));
            for (var step : adj.getOrDefault(rail(tip).vertex(tip.at), List.of())) {
                if (!sameDirection(last, step.leg)
                        && !turns.contains(oriented(last) + ">" + oriented(step.leg))) continue;
                var tail = traceTrack(adj, step, new HashSet<>());
                choices.add(new Branch(backwards, tip, tail));
            }
        }
        return choices;
    }

    static Optional<Branch> pickBranch(List<Branch> choices, Point target) {
        var matches = choices.stream().filter(b -> !offsets(b.tail, target).isEmpty()).toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    List<Leg> extend(List<Leg> old, Point target, boolean oneWay) {
        if (rail(target) == null || !offsets(old, target).isEmpty()) return List.of();
        return pickBranch(branches(old, oneWay), target)
                .map(b -> b.appendTo(old))
                .orElse(List.of());
    }

    /** Complete the chosen side of a mainline only while each saved continuation is unique. */
    List<Leg> extendUnique(List<Leg> path) {
        if (path.isEmpty()) return path;
        var result = new ArrayList<>(path);
        var last = result.getLast();
        var tip = pointAt(last.edge, last.to);
        if (tip == null) return path;
        var adjacency = split(List.of(tip));
        while (!boundaryAt(tip)) {
            var prior = last;
            var choices =
                    adjacency.getOrDefault(rail(tip).vertex(tip.at), List.of()).stream()
                            .filter(s -> continues(prior, s.leg))
                            .filter(
                                    s ->
                                            result.stream()
                                                    .noneMatch(
                                                            l ->
                                                                    l.edge.equals(s.leg.edge)
                                                                            && Math.min(
                                                                                                    Math
                                                                                                            .max(
                                                                                                                    l.from,
                                                                                                                    l.to),
                                                                                                    Math
                                                                                                            .max(
                                                                                                                    s.leg.from,
                                                                                                                    s.leg.to))
                                                                                            - Math
                                                                                                    .max(
                                                                                                            Math
                                                                                                                    .min(
                                                                                                                            l.from,
                                                                                                                            l.to),
                                                                                                            Math
                                                                                                                    .min(
                                                                                                                            s.leg.from,
                                                                                                                            s.leg.to))
                                                                                    > EPS))
                            .toList();
            if (choices.size() != 1) break;
            last = choices.getFirst().leg;
            result.add(last);
            tip = pointAt(last.edge, last.to);
            if (tip == null) break;
        }
        return List.copyOf(result);
    }

    /**
     * Only restore a changed rail reference when position and tangent identify a single alignment.
     */
    Point rebind(Point old, Vec3 tangent) {
        if (rail(old) != null) return old;
        for (var gate : gates) if (gate.point.key().equals(old.key())) return gate.point;
        var candidates = new ArrayList<Point>();
        for (var r : rails)
            for (int i = 1; i < r.shape.size(); i++) {
                var a = r.shape.get(i - 1);
                var delta = r.shape.get(i).subtract(a);
                if (delta.lengthSqr() < EPS
                        || tangent.lengthSqr() > EPS
                                && Math.abs(delta.normalize().dot(tangent)) < 0.995) continue;
                double f = Math.clamp(old.xyz.subtract(a).dot(delta) / delta.lengthSqr(), 0, 1);
                var projected = a.add(delta.scale(f));
                if (projected.distanceToSqr(old.xyz) > .0004) continue;
                var p = r.point(r.lo + (r.hi - r.lo) * (i - 1 + f) / (r.shape.size() - 1));
                if (!old.address.isEmpty() && !p.key().equals(old.key())) continue;
                if (candidates.stream().noneMatch(x -> x.key().equals(p.key()))) candidates.add(p);
            }
        return candidates.size() == 1 ? candidates.getFirst() : null;
    }

    Vec3 tangent(Point p) {
        var r = rail(p);
        return r == null
                ? Vec3.ZERO
                : r.xyz(Math.min(r.hi, p.at + .1))
                        .subtract(r.xyz(Math.max(r.lo, p.at - .1)))
                        .normalize();
    }

    boolean atExit(String edge, double at) {
        return gates.stream()
                .anyMatch(
                        g ->
                                g.exit()
                                        && g.point.edge.equals(edge)
                                        && Math.abs(g.point.at - at) < EPS);
    }

    private List<Leg> traceTrack(Map<String, List<Step>> adj, Step first, Set<Leg> used) {
        var part = new ArrayList<Leg>();
        var step = first;
        while (used.add(step.leg)) {
            var leg = step.leg;
            used.add(new Leg(leg.edge, leg.to, leg.from));
            part.add(leg);
            if (atExit(leg.edge, leg.to)) break;
            // A missing exit signal must not let a trailing merge absorb the public throat.
            if (adj.getOrDefault(step.to, List.of()).size() > 2) break;
            var incoming = step;
            var choices = adj.get(step.to).stream().filter(s -> permits(incoming, s)).toList();
            if (choices.size() != 1) break;
            step = choices.getFirst();
        }
        return part;
    }

    /** Walk both ways from the stock rail. Only a facing choice calls for another pick. */
    List<Leg> track(Point pin) {
        var r = rail(pin);
        if (r == null || atExit(pin.edge, pin.at)) return List.of();
        var adj = split(List.of(pin));
        var starts = adj.get(r.vertex(pin.at));
        if (starts == null || starts.size() > 2) return List.of();
        var used = new HashSet<Leg>();
        var result = new ArrayList<Leg>();
        for (var start : starts) {
            var part = traceTrack(adj, start, used);
            if (result.isEmpty()) result.addAll(reverse(part));
            else result.addAll(part);
        }
        return result;
    }

    public static List<Double> offsets(List<Leg> route, Point p) {
        var out = new ArrayList<Double>();
        double d = 0;
        for (var l : route) {
            if (l.contains(p)) {
                double value = d + Math.abs(l.from - p.at);
                if (out.isEmpty() || Math.abs(value - out.getLast()) > EPS) out.add(value);
            }
            d += l.length();
        }
        return out;
    }
}
