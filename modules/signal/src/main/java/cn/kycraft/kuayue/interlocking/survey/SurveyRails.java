package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.turnout.SwitchGeometry;

import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Predicate;

/**
 * One drawing may hold several physically disconnected survey areas. All offsets are in metres.
 */
public final class SurveyRails {
    public static final double EPS = 1e-6;

    public record Point(String edge, double at, Vec3 xyz, String address) {
        public Point(String edge, double at, Vec3 xyz) {
            this(edge, at, xyz, "");
        }

        public String key() {
            return address.isEmpty() ? cutId(edge, at) : address;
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

        public String vertex(double at) {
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
            SignalConfiguration configuration,
            Terminal terminal) {
        public Gate {
            if (terminal != null && (kind != SignalKind.ENTRY || !terminal.gate().equals(id)))
                throw new IllegalArgumentException("端子不属于本站进站口");
        }

        public Gate(
                Point point,
                boolean forward,
                SignalKind kind,
                UUID id,
                String number,
                SignalConfiguration cfg) {
            this(point, forward, kind, id, number, cfg, null);
        }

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

        public String directionName() {
            return terminal == null ? "" : terminal.directionName();
        }

        public String withDirection(String label) {
            return directionName().isEmpty() ? label : label + " · " + directionName();
        }

        /** Local geometrical correspondence across two drawings. No equipment identity is encoded. */
        public UUID cutId() {
            // Surveyed rail references are stable across clipping. Synthetic drawings without a
            // rail reference may use different edge names on the two sides of the same endpoint.
            String at = point.address().isEmpty() ? point.xyz().toString() : point.address();
            return UUID.nameUUIDFromBytes(("cut/" + at + "/" + forward)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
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

        /** Whether the two legs share positive rail length in either direction. */
        public boolean overlaps(Leg other) {
            return edge.equals(other.edge)
                    && Math.min(Math.max(from, to), Math.max(other.from, other.to))
                            - Math.max(Math.min(from, to), Math.min(other.from, other.to)) > EPS;
        }

        public boolean contains(Point p) {
            return edge.equals(p.edge)
                    && p.at >= Math.min(from, to) - EPS
                    && p.at <= Math.max(from, to) + EPS;
        }
    }

    /** A surveyed electrical joint, independent of any signal at the same cross section. */
    public record Insulator(Point point, UUID id) {}

    /** A surveyed axle counter point, independent of survey cuts and track circuit joints. */
    public record AxlePoint(Point point, boolean forward, UUID id) {}

    /** Measured local attachment. Never includes the installed card, peer or live readings. */
    public record Terminal(UUID id, UUID gate, AxlePoint head, boolean intoPositive, String directionName) {
        public static final int NAME_LIMIT = 60;

        public Terminal(UUID id, UUID gate, AxlePoint head, boolean intoPositive) {
            this(id, gate, head, intoPositive, "");
        }

        public Terminal named(String name) {
            return new Terminal(id, gate, head, intoPositive, name);
        }

        /** A change to the painted legend does not change any electrical connection. */
        public boolean sameWiring(Terminal other) {
            return other != null && id.equals(other.id) && gate.equals(other.gate)
                    && Objects.equals(head, other.head) && intoPositive == other.intoPositive;
        }

        public Terminal {
            directionName = Objects.requireNonNullElse(directionName, "").strip();
            if (directionName.length() > NAME_LIMIT || directionName.chars().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("端子方向名称无效");
            Objects.requireNonNull(id);
            Objects.requireNonNull(gate);
            if (head == null && intoPositive
                    || id.equals(gate)
                    || head != null && (head.id().equals(id) || head.id().equals(gate)))
                throw new IllegalArgumentException("端子接线无效");
        }
    }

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
    public final List<AxlePoint> axleCounters;
    /** Survey-only cuts. Real signals remain in gates, even at a shared boundary. */
    public final List<Point> divisions;
    private final List<Point> boundaries;

    public List<Point> boundaries() {
        return boundaries;
    }
    public final Set<String> turns;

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
        this(rails, gates, insulators, turns, forks, List.of());
    }

    public SurveyRails(
            List<Rail> rails,
            List<Gate> gates,
            List<Insulator> insulators,
            Set<String> turns,
            Map<String, MeasuredFork> forks,
            List<Point> divisions) {
        this(rails, gates, insulators, turns, forks, divisions, List.of());
    }

    public SurveyRails(
            List<Rail> rails,
            List<Gate> gates,
            List<Insulator> insulators,
            Set<String> turns,
            Map<String, MeasuredFork> forks,
            List<Point> divisions,
            List<AxlePoint> axleCounters) {
        var cuts = new LinkedHashMap<String, Point>();
        for (var gate : gates) if (gate.boundary()) cuts.put(gate.point.key(), gate.point);
        this.divisions = divisions.stream().filter(p -> cuts.putIfAbsent(p.key(), p) == null).toList();
        this.boundaries = List.copyOf(cuts.values());
        this.forks = Map.copyOf(forks);
        this.rails = List.copyOf(rails);
        this.gates = List.copyOf(gates);
        this.insulators = List.copyOf(insulators);
        this.axleCounters = List.copyOf(axleCounters);
        this.turns = Set.copyOf(turns);
    }

    static final SurveyRails EMPTY = new SurveyRails(List.of(), List.of(), Set.of());

    @Override
    public boolean equals(Object o) {
        return o instanceof SurveyRails map
                && rails.equals(map.rails)
                && gates.equals(map.gates)
                && divisions.equals(map.divisions)
                && insulators.equals(map.insulators)
                && axleCounters.equals(map.axleCounters)
                && forks.equals(map.forks)
                && turns.equals(map.turns);
    }

    @Override
    public int hashCode() {
        return Objects.hash(rails, gates, insulators, axleCounters, turns, forks, divisions);
    }

    private static String cutId(String edge, double at) {
        return edge + "@" + Math.round(at * 1e6);
    }

    public boolean continues(Leg prior, Leg next) {
        return sameDirection(prior, next) || turns.contains(oriented(prior) + ">" + oriented(next));
    }

    private static String oriented(Leg l) {
        return l.edge + (l.to > l.from ? "+" : "-");
    }

    /** A station section is normal to its anchor's horizontal tangent, even on a grade. */
    List<Point> crossings(Point anchor, List<Leg> path) {
        if (rail(anchor) == null) return List.of();
        var normal = tangent(anchor).multiply(1, 0, 1).normalize();
        var hits = new LinkedHashMap<String, Point>();
        for (var leg : path) {
            for (var r : rails) {
                if (!r.edge.equals(leg.edge)) continue;
                double lo = Math.max(r.lo, Math.min(leg.from, leg.to));
                double hi = Math.min(r.hi, Math.max(leg.from, leg.to));
                if (hi - lo <= EPS) continue;
                double from = lo;
                for (int i = 1; i < r.shape.size() && from < hi; i++) {
                    double to = Math.min(hi, r.lo + (r.hi - r.lo) * i / (r.shape.size() - 1));
                    if (to <= from) continue;
                    double a = r.xyz(from).subtract(anchor.xyz).dot(normal);
                    double b = r.xyz(to).subtract(anchor.xyz).dot(normal);
                    if (Math.abs(a - b) > EPS && Math.min(a, b) <= EPS && Math.max(a, b) >= -EPS) {
                        var hit = r.point(from + (to - from) * Math.clamp(a / (a - b), 0, 1));
                        hits.putIfAbsent(hit.key(), hit);
                    }
                    from = to;
                }
            }
        }
        return List.copyOf(hits.values());
    }

    public Rail rail(Point p) {
        return matchingRails(p).findFirst().orElse(null);
    }

    private java.util.stream.Stream<Rail> matchingRails(Point p) {
        return rails.stream()
                .filter(
                        r ->
                                r.edge.equals(p.edge)
                                        && p.at >= r.lo - EPS
                                        && p.at <= r.hi + EPS
                                        && (p.address.isEmpty()
                                                || r.point(p.at).key().equals(p.key()))
                                        && r.xyz(p.at).distanceTo(p.xyz) < 0.12);
    }

    // At a survey cut two distinct ends may have the same address. Never join them.
    private Set<String> verticesAt(Point p) {
        var ends = new LinkedHashSet<String>();
        matchingRails(p).forEach(r -> ends.add(r.vertex(p.at)));
        return ends;
    }

    public Point pointAt(String edge, double at) {
        for (var r : rails)
            if (r.edge.equals(edge) && at >= r.lo - EPS && at <= r.hi + EPS) return r.point(at);
        return null;
    }

    /** Compare the saved physical route, allowing Create to subdivide its edges differently. */
    public static double length(List<Leg> path) {
        return path.stream().mapToDouble(Leg::length).sum();
    }

    public static boolean samePath(SurveyRails a, List<Leg> left, SurveyRails b, List<Leg> right) {
        if (left.isEmpty() || right.isEmpty()) return left.isEmpty() && right.isEmpty();
        if (Math.abs(length(left) - length(right)) > EPS) return false;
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

    /** Walk signed legs in order and return the measured point, or null beyond the path. */
    public Point along(List<Leg> path, double distance) {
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
        return p != null && boundaries.stream().anyMatch(q -> q.key().equals(p.key()));
    }

    /** The entry signal faces a train moving into the station. */
    boolean entryFaces(Point point, boolean positive) {
        return gates.stream().anyMatch(g -> g.entry() && g.forward == positive
                && PaperNetwork.matches(g.point, point));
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
            for (var point : map.boundaries)
                gatesByEdge.computeIfAbsent(point.edge, k -> new ArrayList<>()).add(point);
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

    /** Follow this side of a cut only, even when both ends came back on one drawing. */
    public List<Leg> betweenBoundaries(Point from, Point to, boolean positive) {
        var legs = path(List.of(from, to),
                first -> first.edge().equals(from.edge()) && (first.to() > first.from()) == positive,
                last -> last.edge().equals(to.edge()));
        if (legs.isEmpty()) return legs;
        double total = length(legs);
        for (var p : boundaries)
            for (double offset : offsets(legs, p))
                if (offset > EPS && offset < total - EPS) return List.of();
        return legs;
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
        var starts = verticesAt(start);
        var ends = verticesAt(end);
        if (starts.isEmpty() || ends.isEmpty()) return List.of();
        var adjacency = split(List.of(start, end));
        var found = new ArrayList<List<Leg>>();
        for (String from : starts)
            enumerate(adjacency, from, ends, null, first, last, new HashSet<>(), new ArrayList<>(), found);
        return List.copyOf(found);
    }

    private void enumerate(
            Map<String, List<Step>> adjacency,
            String here,
            Set<String> ends,
            Step prior,
            Predicate<Leg> first,
            Predicate<Leg> last,
            Set<String> visited,
            List<Leg> path,
            List<List<Leg>> found) {
        if (ends.contains(here) && !path.isEmpty()) {
            if (last.test(path.getLast())) found.add(List.copyOf(path));
            if (found.size() > 256) throw new IllegalArgumentException("已测路径过多，请明确经过股道");
            return;
        }
        if (!visited.add(here)) return;
        for (var step : adjacency.getOrDefault(here, List.of())) {
            if (!permits(prior, step) || prior == null && !first.test(step.leg())) continue;
            path.add(step.leg());
            enumerate(adjacency, step.to(), ends, step, first, last, visited, path, found);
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
                turns, forks,
                divisions.stream().filter(p -> path.stream().anyMatch(l -> l.contains(p))).toList(),
                axleCounters.stream()
                        .filter(a -> path.stream().anyMatch(l -> l.contains(a.point())))
                        .toList());
    }

    record PathResult(List<Leg> legs, boolean unique) {}

    PathResult shortest(
            List<Point> pins,
            List<Leg> headings,
            Predicate<Leg> firstLeg,
            Predicate<Leg> lastLeg,
            boolean checkTies) {
        var vertices = pins.stream().map(this::verticesAt).toList();
        if (vertices.size() < 2 || vertices.stream().anyMatch(Set::isEmpty))
            return new PathResult(List.of(), false);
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

    public static List<Leg> reverse(List<Leg> path) {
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

    /** Positive common rail length, independent of direction. Touching endpoints do not count. */
    public static boolean overlaps(List<Leg> left, List<Leg> right) {
        return right.stream().anyMatch(leg -> overlaps(left, leg));
    }

    static boolean overlaps(List<Leg> old, Leg next) {
        return old.stream().anyMatch(next::overlaps);
    }

    /** Outgoing arms at the pencil tip. The first step follows the entry signal into the station. */
    List<List<Leg>> arms(Point start, List<Leg> path) {
        var prev = path.isEmpty() ? null : path.getLast();
        var from = prev == null ? start : pointAt(prev.edge, prev.to);
        if (prev != null && boundaryAt(from)) return List.of();
        var rail = rail(from);
        if (rail == null) return List.of();
        var pins = new ArrayList<>(divisions);
        pins.add(start);
        var adj = split(pins);
        var result = new ArrayList<List<Leg>>();
        for (var step : adj.getOrDefault(rail.vertex(from.at), List.of())) {
            var leg = step.leg;
            if (prev == null) {
                if (!leg.edge.equals(start.edge)) continue;
                if (entryAt(start) && !entryFaces(start, leg.to > leg.from)) continue;
            } else if (!continues(prev, leg)) continue;
            if (overlaps(path, leg)) continue;
            var arm = new ArrayList<Leg>();
            var current = step;
            while (true) {
                arm.add(current.leg);
                if (boundaryAt(pointAt(current.leg.edge, current.leg.to))) break;
                var incoming = current;
                var next = adj.getOrDefault(current.to, List.of()).stream()
                        .filter(s -> permits(incoming, s) && !overlaps(arm, s.leg) && !overlaps(path, s.leg))
                        .toList();
                if (next.size() != 1) break;
                current = next.getFirst();
            }
            result.add(List.copyOf(arm));
        }
        return List.copyOf(result);
    }

    /** Walk out of both stock exits, stopping at the next choice or entry signal. */
    List<Branch> approaches(List<Leg> path) {
        if (path.isEmpty()) return List.of();
        var result = new ArrayList<Branch>();
        for (boolean backwards : List.of(false, true)) {
            var oriented = backwards ? reverse(path) : path;
            var last = oriented.getLast();
            var tip = pointAt(last.edge, last.to);
            if (tip == null || boundaryAt(tip)) continue;
            var adj = split(List.of(tip));
            for (var step : adj.getOrDefault(rail(tip).vertex(tip.at), List.of())) {
                if (!continues(last, step.leg) || overlaps(path, step.leg)) continue;
                var tail = extendUnique(List.of(step.leg));
                result.add(new Branch(backwards, tip, tail));
            }
        }
        return result;
    }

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
                            .filter(s -> !overlaps(result, s.leg))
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

    public Vec3 tangent(Point p) {
        var r = rail(p);
        return r == null
                ? Vec3.ZERO
                : r.xyz(Math.min(r.hi, p.at + .1))
                        .subtract(r.xyz(Math.max(r.lo, p.at - .1)))
                        .normalize();
    }

    /** Only the two exit signals delimit a completed station stock, independent of insulation. */
    public boolean betweenExits(List<Leg> path) {
        return !path.isEmpty()
                && atExit(path.getFirst().edge(), path.getFirst().from())
                && atExit(path.getLast().edge(), path.getLast().to());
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
