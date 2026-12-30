package cn.kycraft.kuayue.interlocking.survey;

import com.simibubi.create.content.trains.graph.*;

import net.createmod.catnip.data.Couple;
import net.minecraft.world.phys.Vec3;

public record RailRef(
        TrackNodeLocation from,
        TrackNodeLocation to,
        double metres,
        boolean straight,
        String curveShape) {
    // Create node locations have mutable dimension/height fields. Never share them with a drawing.
    public RailRef {
        from = copyLocation(from);
        to = copyLocation(to);
    }

    @Override
    public TrackNodeLocation from() {
        return copyLocation(from);
    }

    @Override
    public TrackNodeLocation to() {
        return copyLocation(to);
    }

    private static TrackNodeLocation copyLocation(TrackNodeLocation node) {
        var copy =
                new TrackNodeLocation(node.getX() / 2d, node.getY() / 2d, node.getZ() / 2d)
                        .in(node.dimension);
        copy.yOffsetPixels = node.yOffsetPixels;
        return copy;
    }

    public RailRef(TrackNodeLocation from, TrackNodeLocation to, double metres, boolean straight) {
        this(from, to, metres, straight, "");
    }

    public static RailRef of(TrackGraphLocation l) {
        return of(l.graph.getConnection(l.edge.map(l.graph::locateNode)), l.position);
    }

    static RailRef of(TrackEdge edge, double metres) {
        boolean forward = positive(edge);
        var curve = edge.getTurn();
        String shape =
                curve == null
                        ? ""
                        : fixed(curve.starts.get(forward))
                                + "/"
                                + fixed(curve.axes.get(forward))
                                + "/"
                                + fixed(curve.starts.get(!forward))
                                + "/"
                                + fixed(curve.axes.get(!forward))
                                + "/"
                                + Math.round(curve.getHandleLength() * 1_000_000);
        return new RailRef(
                (forward ? edge.node1 : edge.node2).getLocation(),
                (forward ? edge.node2 : edge.node1).getLocation(),
                forward ? metres : edge.getLength() - metres,
                !edge.isTurn(),
                shape);
    }

    static boolean positive(TrackEdge edge) {
        var delta =
                edge.node2
                        .getLocation()
                        .getLocation()
                        .subtract(edge.node1.getLocation().getLocation());
        return delta.x != 0 ? delta.x > 0 : delta.y != 0 ? delta.y > 0 : delta.z > 0;
    }

    RailRef at(double distance) {
        return new RailRef(from, to, distance, straight, curveShape);
    }

    Vec3 straightPosition() {
        return from.getLocation().add(direction().scale(metres));
    }

    /** Physical rail address, independent of the graph's current subdivision or device UUID. */
    String address() {
        String dimension = from.dimension.location().toString();
        if (straight)
            return dimension + "/straight/" + fixed(straightPosition()) + "/" + fixed(direction());
        return dimension
                + "/curve/"
                + fixed(from.getLocation())
                + "/"
                + fixed(to.getLocation())
                + "/"
                + curveShape
                + "/"
                + Math.round(metres * 1_000_000);
    }

    private static String fixed(Vec3 value) {
        return Math.round(value.x * 1_000_000)
                + ","
                + Math.round(value.y * 1_000_000)
                + ","
                + Math.round(value.z * 1_000_000);
    }

    public TrackGraphLocation resolve(TrackGraph graph) {
        return resolve(graph, true);
    }

    TrackGraphLocation resolve(TrackGraph graph, boolean allowSplit) {
        var a = graph.locateNode(from);
        var b = graph.locateNode(to);
        if (a != null && b != null && graph.getConnectionsFrom(a).containsKey(b))
            return location(graph, from, to, metres);
        if (!allowSplit || !straight) return null;
        for (var n : graph.getNodes()) {
            if (!n.dimension.equals(from.dimension)) continue;
            for (var edge : graph.getConnectionsFrom(graph.locateNode(n)).values()) {
                if (edge.isTurn() || edge.isInterDimensional()) continue;
                var axis =
                        edge.node2
                                .getLocation()
                                .getLocation()
                                .subtract(n.getLocation())
                                .normalize();
                if (axis.dot(direction()) < 1 - 1e-8) continue;
                double offset = along(n, edge.node2.getLocation());
                if (offset >= -1e-7 && offset <= edge.getLength() + 1e-7)
                    return location(
                            graph,
                            n,
                            edge.node2.getLocation(),
                            Math.clamp(offset, 0, edge.getLength()));
            }
        }
        return null;
    }

    private Vec3 direction() {
        return to.getLocation().subtract(from.getLocation()).normalize();
    }

    // A Create graph rebuild can subdivide an intact straight rail into different edge IDs.
    double along(TrackNodeLocation origin, TrackNodeLocation end) {
        if (!straight || !from.dimension.equals(origin.dimension)) return Double.NaN;
        var axis = end.getLocation().subtract(origin.getLocation()).normalize();
        if (Math.abs(direction().dot(axis)) < 1 - 1e-8) return Double.NaN;
        var delta =
                from.getLocation().add(direction().scale(metres)).subtract(origin.getLocation());
        var distance = delta.dot(axis);
        return delta.subtract(axis.scale(distance)).lengthSqr() < 1e-12 ? distance : Double.NaN;
    }

    private static TrackGraphLocation location(
            TrackGraph graph, TrackNodeLocation from, TrackNodeLocation to, double metres) {
        var loc = new TrackGraphLocation();
        loc.graph = graph;
        loc.edge = Couple.create(copyLocation(from), copyLocation(to));
        loc.position = metres;
        return loc;
    }
}
