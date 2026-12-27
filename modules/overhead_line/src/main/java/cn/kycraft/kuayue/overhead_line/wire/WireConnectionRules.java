package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.Objects;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.*;

/** Pure add-time rules shared by authoritative storage and the client placement preview. */
public final class WireConnectionRules {
    private WireConnectionRules() {}

    public static boolean isAnchorOccupied(Collection<OverheadLineConnection> connections,
                                           OverheadLineEndpoint endpoint, OverheadLineWireKind kind) {
        for (var link : connections) {
            if (link.kind() != kind) continue;
            if (sameAnchor(link.from(), endpoint) || sameAnchor(link.to(), endpoint)) return true;
        }
        return false;
    }

    public static int countTouching(Collection<OverheadLineConnection> connections, BlockPos pos,
                                    OverheadLineWireKind kind) {
        int count = 0;
        for (var link : connections) {
            if (link.kind() != kind) continue;
            if (link.from().blockPos().equals(pos) || link.to().blockPos().equals(pos)) count++;
        }
        return count;
    }

    /** Whether one support anchor can take a first/new span of this kind and capacity. */
    public static boolean canAcceptAnchor(Collection<OverheadLineConnection> connections,
                                          OverheadLineEndpoint endpoint, OverheadLineWireKind kind,
                                          int connectionMax, boolean exclusive) {
        if (countTouching(connections, endpoint.blockPos(), kind) >= connectionMax) return false;
        return kind != OverheadLineWireKind.ELECTRONIC_WIRE || !exclusive
                || !isAnchorOccupied(connections, endpoint, kind);
    }

    /**
     * Checks the same conditions as {@code OverheadLineSavedData.add} without mutating storage.
     * Returns {@link AddResult#ADDED} when the connection would be accepted.
     */
    public static AddResult checkAdd(Collection<OverheadLineConnection> existing, OverheadLineConnection link,
                                     int fromMax, int toMax, boolean fromExclusive, boolean toExclusive) {
        var stored = link.inDimension(Level.OVERWORLD);
        var from = stored.from().blockPos();
        var to = stored.to().blockPos();
        if (from.equals(to)) return SAME_SUPPORT;
        for (var current : existing) {
            var normalized = current.inDimension(Level.OVERWORLD);
            if (sameKey(normalized, stored)) return DUPLICATE;
        }
        int fromCount = 0;
        int toCount = 0;
        for (var current : existing) {
            if (current.kind() != stored.kind()) continue;
            if (touches(current, from)) fromCount++;
            if (touches(current, to)) toCount++;
        }
        boolean electronic = stored.kind() == OverheadLineWireKind.ELECTRONIC_WIRE;
        boolean fromFull = fromCount >= fromMax
                || (electronic && fromExclusive && isAnchorOccupied(existing, stored.from(), stored.kind()));
        boolean toFull = toCount >= toMax
                || (electronic && toExclusive && isAnchorOccupied(existing, stored.to(), stored.kind()));
        if (fromFull && toFull) return BOTH_FULL;
        if (fromFull) return FROM_FULL;
        if (toFull) return TO_FULL;
        return ADDED;
    }

    private static boolean touches(OverheadLineConnection link, BlockPos pos) {
        return link.from().blockPos().equals(pos) || link.to().blockPos().equals(pos);
    }

    private static boolean sameKey(OverheadLineConnection a, OverheadLineConnection b) {
        return a.kind() == b.kind()
                && a.from().inDimension(Level.OVERWORLD).equals(b.from().inDimension(Level.OVERWORLD))
                && a.to().inDimension(Level.OVERWORLD).equals(b.to().inDimension(Level.OVERWORLD));
    }

    private static boolean sameAnchor(OverheadLineEndpoint a, OverheadLineEndpoint b) {
        return a.blockPos().equals(b.blockPos()) && a.pointIndex() == b.pointIndex()
                && Objects.equals(OverheadLineAnchors.canonicalBone(a.bone()),
                        OverheadLineAnchors.canonicalBone(b.bone()))
                && Objects.equals(a.contactBone(), b.contactBone());
    }
}
