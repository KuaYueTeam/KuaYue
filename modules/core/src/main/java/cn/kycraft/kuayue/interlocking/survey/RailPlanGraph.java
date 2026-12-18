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

    RailPlanGraph(
            TrackGraph graph,
            Collection<TrackGraphLocation> selected,
            java.util.function.Predicate<TrackEdgePoint> include) {
        Map<TrackNode, Vertex> nodes = new IdentityHashMap<>();
        Set<TrackEdge> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (TrackNodeLocation nodeLocation : graph.getNodes()) {
            TrackNode node = graph.locateNode(nodeLocation);
            for (TrackEdge edge : graph.getConnectionsFrom(node).values()) {
                if (edge.isInterDimensional() || seen.contains(edge)) continue;
                TrackEdge reverse = graph.getConnectionsFrom(edge.node2).get(node);
                if (reverse == null) continue;
                seen.add(reverse);
                NavigableMap<Double, Vertex> cuts = new TreeMap<>();
                cuts.put(
                        0d,
                        nodes.computeIfAbsent(
                                node, n -> new Vertex(n.getLocation().getLocation())));
                cuts.put(
                        edge.getLength(),
                        nodes.computeIfAbsent(
                                edge.node2, n -> new Vertex(n.getLocation().getLocation())));
                for (var point : edge.getEdgeData().getPoints()) {
                    if (!include.test(point)) continue;
                    Vertex v = cut(cuts, edge, point.getLocationOn(edge));
                    v.devices.add(point);
                }
                for (var loc : selected) {
                    if (loc.graph != graph) continue;
                    if (loc.edge.getFirst().equals(nodeLocation)
                            && loc.edge.getSecond().equals(edge.node2.getLocation()))
                        locations.put(loc, cut(cuts, edge, loc.position));
                    else if (loc.edge.getSecond().equals(nodeLocation)
                            && loc.edge.getFirst().equals(edge.node2.getLocation()))
                        locations.put(loc, cut(cuts, edge, edge.getLength() - loc.position));
                }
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
