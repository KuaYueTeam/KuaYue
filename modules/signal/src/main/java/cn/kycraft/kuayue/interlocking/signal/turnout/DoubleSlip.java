package cn.kycraft.kuayue.interlocking.signal.turnout;

import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.track.TrackBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/** Create represents the two ends of one track block by two forks joined by a short straight. */
final class DoubleSlip {
    private DoubleSlip() {}

    static boolean shortStem(SwitchGeometry fan) {
        return fan.site().getLocation().distanceToSqr(fan.stem().getLocation()) <= 2.01;
    }

    static BlockPos center(SwitchGeometry fan) {
        return BlockPos.containing(fan.site().getLocation().lerp(fan.stem().getLocation(), .5));
    }

    static boolean matches(Level level, TrackGraph graph, SwitchGeometry fan) {
        if (fan.count() != 1 || !shortStem(fan)) return false;
        var pos = center(fan);
        return level.hasChunkAt(pos)
                && level.getBlockEntity(pos) instanceof TrackBlockEntity host
                && host.getConnections().size() == 4
                && matchesEnd(graph, host, fan.site(), fan.stem())
                && matchesEnd(graph, host, fan.stem(), fan.site());
    }

    // Compare endpoints, not curve object identity. The graph and BE reload independently.
    private static boolean matchesEnd(TrackGraph graph, TrackBlockEntity host,
            TrackNodeLocation toe, TrackNodeLocation stem) {
        var node = graph.locateNode(toe);
        var other = graph.locateNode(stem);
        if (node == null || other == null) return false;
        var edges = graph.getConnectionsFrom(node);
        var in = graph.getConnectionsFrom(other).get(node);
        if (edges.size() != 3 || in == null || in.isTurn() || in.isInterDimensional()) return false;
        for (var edge : edges.values()) {
            if (edge.node2 == other) continue;
            if (!edge.isTurn() || !in.canTravelTo(edge)) return false;
            var curve = edge.getTurn();
            if (!host.getBlockPos().equals(curve.bePositions.getFirst())) return false;
            var actual = host.getConnections().get(curve.bePositions.getSecond());
            if (actual == null || !actual.starts.getFirst().closerThan(toe.getLocation(), .25)
                    || !actual.starts.getSecond().closerThan(edge.node2.getLocation().getLocation(), .25))
                return false;
        }
        return true;
    }

    static LogicalTurnout.Drive switchDrive(TrackGraph graph, SwitchGeometry fan) {
        var group = LogicalTurnout.at(graph, fan.site());
        return group == null ? null : group.rootDrive();
    }

    static Set<BlockPos> positions(Level level, TrackGraph graph, SwitchGeometry fan, int slot) {
        boolean slip = matches(level, graph, fan);
        var drive = slip ? switchDrive(graph, fan) : null;
        if (drive != null) {
            if (drive.active()) return Set.of();
            var axis = fan.axis();
            var side = new Vec3(-axis.z, 0, axis.x).scale(2.4);
            var center = center(fan).getBottomCenter();
            // A diagonal has its nearest clear central sleepers at ±(2,2), just
            // outside the ordinary placement strip. Round in the track plane.
            return Set.of(BlockPos.containing(center.add(side)), BlockPos.containing(center.subtract(side)));
        }
        var sites = new TurnoutPlacement(graph, fan).positions(slot);
        if (slip) {
            var axis = fan.axis();
            var center = center(fan).getBottomCenter();
            sites.removeIf(pos -> pos.getBottomCenter().subtract(center).dot(axis) < .01);
        }
        return sites;
    }
}
