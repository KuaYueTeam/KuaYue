package cn.kycraft.kuayue.interlocking.survey;

import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Read-only view split at actual device positions. Vertices of crossing but disconnected rails stay
 * distinct.
 */
public final class RailPlanGraph {
    public static final class Vertex {
        public final Vec3 position;
        public final List<Arc> arcs = new ArrayList<>();
        public final List<TrackEdgePoint> devices = new ArrayList<>();

        private Vertex(Vec3 position) {
            this.position = position;
        }
    }

    public record Arc(Vertex from, Vertex to, TrackEdge edge, double start, double end) {
        public double length() {
            return end - start;
        }

        public Vec3 position(double fraction) {
            return edge.getPosition(null, (start + length() * fraction) / edge.getLength());
        }
    }

    private final Map<TrackGraphLocation, Vertex> locations = new IdentityHashMap<>();

    private final TrackGraph graph;
    private final TrackGraphLocation seed;
    private final java.util.function.Predicate<TrackEdgePoint> include;
    private final Map<TrackNode, Vertex> nodes = new IdentityHashMap<>();
    private final Map<Vertex, TrackNode> pending = new IdentityHashMap<>();
    private final Set<TrackEdge> seen = Collections.newSetFromMap(new IdentityHashMap<>());

    RailPlanGraph(TrackGraphLocation seed, java.util.function.Predicate<TrackEdgePoint> include) {
        graph = seed.graph;
        this.seed = seed;
        this.include = include;
        var from = graph.locateNode(seed.edge.getFirst());
        var to = graph.locateNode(seed.edge.getSecond());
        if (from != null && to != null) connect(graph.getConnectionsFrom(from).get(to));
    }

    private Vertex node(TrackNode n) {
        return nodes.computeIfAbsent(
                n,
                key -> {
                    var v = new Vertex(key.getLocation().getLocation());
                    pending.put(v, key);
                    return v;
                });
    }

    // Only materialise nodes reached by the survey walk, including devices at the exact node.
    void expand(Vertex vertex) {
        var n = pending.remove(vertex);
        if (n != null) for (var edge : graph.getConnectionsFrom(n).values()) connect(edge);
    }

    private void connect(TrackEdge incoming) {
        if (incoming == null || incoming.isInterDimensional() || !seen.add(incoming)) return;
        var other = graph.getConnectionsFrom(incoming.node2).get(incoming.node1);
        if (other == null) return;
        seen.add(other);
        boolean forward = RailRef.positive(incoming);
        TrackEdge edge = forward ? incoming : other;
        TrackEdge reverse = forward ? other : incoming;
        NavigableMap<Double, Vertex> cuts = new TreeMap<>();
        cuts.put(0d, node(edge.node1));
        cuts.put(edge.getLength(), node(edge.node2));
        for (var point : edge.getEdgeData().getPoints()) {
            if (!include.test(point)) continue;
            Vertex v = cut(cuts, edge, point.getLocationOn(edge));
            v.devices.add(point);
        }
        if (seed.edge.getFirst().equals(incoming.node1.getLocation())
                && seed.edge.getSecond().equals(incoming.node2.getLocation()))
            locations.put(
                    seed,
                    cut(cuts, edge, forward ? seed.position : edge.getLength() - seed.position));
        Map.Entry<Double, Vertex> previous = null;
        for (var next : cuts.entrySet()) {
            if (previous != null) {
                var a =
                        new Arc(
                                previous.getValue(),
                                next.getValue(),
                                edge,
                                previous.getKey(),
                                next.getKey());
                var b =
                        new Arc(
                                a.to,
                                a.from,
                                reverse,
                                edge.getLength() - a.end,
                                edge.getLength() - a.start);
                a.from.arcs.add(a);
                b.from.arcs.add(b);
            }
            previous = next;
        }
    }

    private static Vertex cut(NavigableMap<Double, Vertex> cuts, TrackEdge edge, double distance) {
        var near = cuts.ceilingEntry(distance - 1e-7);
        if (near != null && near.getKey() <= distance + 1e-7) return near.getValue();
        return cuts.computeIfAbsent(
                distance, s -> new Vertex(edge.getPosition(null, s / edge.getLength())));
    }

    public Vertex at(TrackGraphLocation loc) {
        return locations.get(loc);
    }
}
