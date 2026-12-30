package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.line.InterstationTerminal;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;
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

/** Collects a detached railway snapshot from Create's live track graph. */
public final class CreateSurveyRails {
    private CreateSurveyRails() {}

    private static final double EPS = 1e-6;

    public static Point point(TrackGraphLocation location) {
        var edge = location.graph.getConnection(location.edge.map(location.graph::locateNode));
        return point(edge, location.position);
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

    static boolean cutsSurvey(TrackEdgePoint point) {
        return point instanceof StationEntry
                || point instanceof DivisionPoint
                || point instanceof PassingSignal passing && passing.managed();
    }

    public static SurveyRails capture(TrackGraphLocation seed) {
        var graph =
                new RailPlanGraph(
                        seed,
                        p -> p instanceof ConfiguredSignal || p instanceof SignalBoundary || p instanceof DivisionPoint);
        var start = graph.at(seed);
        if (start == null) throw new IllegalArgumentException("选点未接入轨道");
        var visited = new HashSet<RailPlanGraph.Vertex>();
        var arcs = new LinkedHashSet<RailPlanGraph.Arc>();
        var queue = new ArrayDeque<RailPlanGraph.Vertex>();
        queue.add(start);
        while (!queue.isEmpty()) {
            var v = queue.remove();
            if (!visited.add(v)) continue;
            graph.expand(v);
            if (v.devices.stream().anyMatch(CreateSurveyRails::cutsSurvey)) {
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
            if (arc.to().devices.stream().anyMatch(CreateSurveyRails::cutsSurvey))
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
        var divisions = new LinkedHashSet<Point>();
        var insulators = new LinkedHashMap<UUID, Insulator>();
        var axleCounters = new LinkedHashMap<UUID, AxlePoint>();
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
                    if (p instanceof DivisionPoint) {
                        double at = p.getLocationOn(e);
                        if (at >= a.start() - EPS && at <= a.end() + EPS) divisions.add(point(e, at));
                    }
                    if (p instanceof AxleCounter) {
                        double at = p.getLocationOn(e);
                        if (at >= a.start() - EPS && at <= a.end() + EPS)
                            axleCounters.putIfAbsent(
                                    p.id,
                                    new AxlePoint(
                                            point(e, at),
                                            p.isPrimary(e.node2) == positive(e),
                                            p.id));
                    }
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
        var vertexIds = new HashSet<String>();
        for (var r : rails.values()) {
            vertexIds.add(r.a());
            vertexIds.add(r.b());
        }
        var forks = new TreeMap<String, MeasuredFork>();
        var fitted = new HashMap<TrackNodeLocation, Integer>();
        for (var p : seed.graph.getPoints(LogicalTurnout.type()))
            if (p.site != null && seed.graph.locateNode(p.site) != null
                    && vertexIds.contains(node(seed.graph.locateNode(p.site))) && p.linked(seed.graph))
                fitted.put(p.site, p.fitted());
        for (var arc : arcs) {
            var n = arc.edge().node1;
            var id = node(n);
            if (!vertexIds.contains(id) || forks.containsKey(id) || seed.graph.getConnectionsFrom(n).size() < 3) continue;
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
                                Comparator.comparing((Gate g) -> g.point().key())
                                        .thenComparing(Gate::kind)
                                        .thenComparing(Gate::forward))
                        .toList(),
                insulators.values().stream()
                        .sorted(Comparator.comparing(i -> i.point().key()))
                        .toList(),
                turns,
                forks,
                List.copyOf(divisions),
                axleCounters.values().stream()
                        .sorted(Comparator.comparing(ap -> ap.point().key()))
                        .toList());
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
                            signal.number(),
                            signal instanceof PassingSignal passing
                                    ? signal.configuration().withDivision(passing.managed())
                                    : signal.configuration(),
                            signal instanceof StationEntry entry
                                    ? InterstationTerminal.measured(e, entry)
                                    : null));
        }
    }
}
