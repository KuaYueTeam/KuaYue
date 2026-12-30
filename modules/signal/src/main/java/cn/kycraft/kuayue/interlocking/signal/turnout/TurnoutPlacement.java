package cn.kycraft.kuayue.interlocking.signal.turnout;

import cn.kycraft.lattice.create.registration.track.TrackMaterialMetadataIndex;

import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Machine positions along the outside of the two stock rails, measured from the toe. */
final class TurnoutPlacement {
    private static final double STEP = .25;
    private static final double EPS = 1e-6;
    private final Vec3 toe, axis, side;
    private final List<Arm> arms;

    TurnoutPlacement(TrackGraph graph, SwitchGeometry fan) {
        toe = fan.site().getLocation();
        axis = fan.axis();
        side = new Vec3(-axis.z, 0, axis.x);
        var edges = graph.getConnectionsFrom(graph.locateNode(fan.site()));
        var exits = fan.exits().stream().map(exit -> edges.get(graph.locateNode(exit))).toList();
        double curveLength = exits.stream().filter(TrackEdge::isTurn)
                .mapToDouble(TrackEdge::getLength).max().orElse(0);
        arms = exits.stream().map(edge -> new Arm(graph, edge, curveLength)).toList();
    }

    // Create can split one straight stock rail into several graph edges (e.g. at
    // chunk boundaries). Follow its tangent, but never fan out or scan beyond the switch.
    private Vec3 straightEnd(TrackGraph graph, TrackEdge edge, double curveLength) {
        var end = edge.node2.getLocation().getLocation();
        var forward = end.subtract(toe).normalize();
        while (end.distanceToSqr(toe) < curveLength * curveLength) {
            TrackEdge next = null;
            for (var out : graph.getConnectionsFrom(edge.node2).values()) {
                if (out.isTurn() || out.isInterDimensional()
                        || out.getTrackMaterial() != edge.getTrackMaterial()) continue;
                var delta = out.node2.getLocation().getLocation().subtract(end);
                if (delta.normalize().dot(forward) < 1 - EPS) continue;
                next = out;
                break;
            }
            if (next == null) break;
            edge = next;
            end = edge.node2.getLocation().getLocation();
        }
        return end;
    }

    // Sample in track space, then compare the rails on a common transverse cut. Equal
    // curve parameters (or equal distances travelled) need not be at the same cut.
    private final class Arm {
        final NavigableMap<Double, Double> offsets = new TreeMap<>();
        final double outside;

        Arm(TrackGraph graph, TrackEdge edge, double curveLength) {
            var material = edge.getTrackMaterial();
            // The dedicated server has no baked model. Use Create's offset and 4 px
            // head, or Lattice's registered offset and the KuaYue 1.168 px head.
            double half = TrackMaterialMetadataIndex.get(material)
                    .map(meta -> meta.railOffset().apply(side).length())
                    .orElse(.965);
            outside = half + (material.id.getNamespace().equals("kuayue") ? 1.168 : 4) / 32;
            offsets.put(0d, 0d);
            if (!edge.isTurn()) {
                var delta = straightEnd(graph, edge, curveLength).subtract(toe);
                if (delta.dot(axis) > EPS) offsets.put(delta.dot(axis), delta.dot(side));
                return;
            }
            int n = (int) Math.ceil(edge.getLength() / STEP);
            for (int i = 1; i <= n; i++) {
                var delta = edge.getPosition(graph, (double) i / n).subtract(toe);
                double u = delta.dot(axis);
                if (u <= offsets.lastKey() + EPS) break;
                offsets.put(u, delta.dot(side));
            }
        }

        Cut at(double u) {
            if (u < 0 || offsets.size() < 2) return new Cut(0, 1, outside);
            var b = offsets.higherEntry(u);
            if (b == null) b = offsets.lastEntry();
            var a = offsets.lowerEntry(b.getKey());
            double slope = (b.getValue() - a.getValue()) / (b.getKey() - a.getKey());
            double scale = Math.hypot(1, slope);
            return new Cut(a.getValue() + (u - a.getKey()) * slope, scale, outside * scale);
        }
    }

    private record Cut(double center, double scale, double outside) {}

    // Equivalent to the fork of BladeJoints.Frog. The inner rails of this particular
    // pair have passed through one another and are a full head width apart.
    double fork(int slot) {
        var left = arms.get(slot);
        var right = arms.get(slot + 1);
        double end = Math.min(left.offsets.lastKey(), right.offsets.lastKey());
        double previous = -(left.outside + right.outside);
        for (double u = 0; u < end; ) {
            double next = Math.min(end, u + STEP);
            var a = left.at(next);
            var b = right.at(next);
            double gap = b.center - a.center - a.outside - b.outside;
            if (gap >= 0) return Mth.lerp(-previous / (gap - previous), u, next);
            previous = gap;
            u = next;
        }
        return end;
    }

    Set<BlockPos> positions(int slot) {
        double last = fork(slot) - 1;
        var positions = new LinkedHashSet<BlockPos>();
        for (int sign : new int[] {-1, 1}) {
            var arm = sign < 0 ? arms.getFirst() : arms.getLast();
            // Rasterise just the two strips. A long diagonal switch should not require
            // a quadratic search, or a second, smaller search window in the renderer.
            for (double u = -1; u <= last + STEP; u += STEP) {
                var cut = arm.at(u);
                var near = BlockPos.containing(toe.add(axis.scale(u))
                        .add(side.scale(cut.center + sign * 2.2 * cut.scale)));
                for (var pos : BlockPos.betweenClosed(near.offset(-1, 0, -1), near.offset(1, 0, 1))) {
                    var delta = pos.getCenter().subtract(toe);
                    double along = delta.dot(axis);
                    if (along < -1 - EPS || along > last + EPS || Math.abs(along - u) > STEP) continue;
                    var local = arm.at(along);
                    double distance = sign * (delta.dot(side) - local.center) / local.scale;
                    if (distance >= 1.6 - EPS && distance <= 2.8 + EPS) positions.add(pos.immutable());
                }
            }
        }
        return positions;
    }
}
