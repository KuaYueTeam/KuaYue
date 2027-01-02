package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.*;

/**
 * Pure add-time rules shared by authoritative storage and the client placement preview.
 * {@link Index} snapshots a connection set once per revision and indexes spans by support, so
 * per-frame placement hints and server occupancy queries do not copy or rescan the whole dimension.
 */
public final class WireConnectionRules {
    private WireConnectionRules() {}

    /** Immutable support index over one connection snapshot. */
    public static final class Index {
        private final List<OverheadLineConnection> all;
        private final Map<BlockPos, List<OverheadLineConnection>> bySupport;

        public Index(Collection<OverheadLineConnection> connections) {
            var copy = List.copyOf(connections);
            var grouped = new HashMap<BlockPos, List<OverheadLineConnection>>();
            for (var link : copy) {
                add(grouped, link.from().blockPos(), link);
                if (!link.to().blockPos().equals(link.from().blockPos()))
                    add(grouped, link.to().blockPos(), link);
            }
            var frozen = new HashMap<BlockPos, List<OverheadLineConnection>>(grouped.size());
            grouped.forEach((pos, list) -> frozen.put(pos, List.copyOf(list)));
            all = copy;
            bySupport = Map.copyOf(frozen);
        }

        private static void add(Map<BlockPos, List<OverheadLineConnection>> grouped, BlockPos pos,
                                OverheadLineConnection link) {
            grouped.computeIfAbsent(pos, ignored -> new ArrayList<>()).add(link);
        }

        public int size() { return all.size(); }
        public boolean isEmpty() { return all.isEmpty(); }
        public boolean touches(BlockPos pos) { return bySupport.containsKey(pos); }
        List<OverheadLineConnection> touching(BlockPos pos) {
            return bySupport.getOrDefault(pos, List.of());
        }
    }

    public static boolean isAnchorOccupied(Index existing, OverheadLineEndpoint endpoint,
                                           OverheadLineWireKind kind) {
        for (var link : existing.touching(endpoint.blockPos())) {
            if (link.kind() != kind && !(kind.usesElectronicSlots() && link.kind().usesElectronicSlots())) continue;
            if (sameAnchor(link.from(), endpoint) || sameAnchor(link.to(), endpoint)) return true;
        }
        return false;
    }

    public static boolean isAnchorOccupied(Collection<OverheadLineConnection> connections,
                                           OverheadLineEndpoint endpoint, OverheadLineWireKind kind) {
        for (var link : connections) {
            if (link.kind() != kind && !(kind.usesElectronicSlots() && link.kind().usesElectronicSlots())) continue;
            if (sameAnchor(link.from(), endpoint) || sameAnchor(link.to(), endpoint)) return true;
        }
        return false;
    }

    public static int countTouching(Index existing, BlockPos pos, OverheadLineWireKind kind) {
        int count = 0;
        for (var link : existing.touching(pos)) {
            if (link.kind() == kind) count++;
        }
        return count;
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
    public static boolean canAcceptAnchor(Index existing, OverheadLineEndpoint endpoint,
                                          OverheadLineWireKind kind, int connectionMax, boolean exclusive) {
        if (countTouching(existing, endpoint.blockPos(), kind) >= connectionMax) return false;
        return !kind.usesElectronicSlots() || !exclusive
                || !isAnchorOccupied(existing, endpoint, kind);
    }

    public static boolean canAcceptAnchor(Collection<OverheadLineConnection> connections,
                                          OverheadLineEndpoint endpoint, OverheadLineWireKind kind,
                                          int connectionMax, boolean exclusive) {
        if (countTouching(connections, endpoint.blockPos(), kind) >= connectionMax) return false;
        return !kind.usesElectronicSlots() || !exclusive
                || !isAnchorOccupied(connections, endpoint, kind);
    }

    /**
     * Checks the same conditions as {@code OverheadLineSavedData.add} without mutating storage.
     * Returns {@link AddResult#ADDED} when the connection would be accepted.
     */
    public static AddResult checkAdd(Index existing, OverheadLineConnection link,
                                     int fromMax, int toMax, boolean fromExclusive, boolean toExclusive) {
        var from = link.from().blockPos();
        var to = link.to().blockPos();
        if (from.equals(to)) return SAME_SUPPORT;
        for (var current : existing.touching(from)) {
            if (sameKey(current, link)) return DUPLICATE;
        }
        int fromCount = countTouching(existing, from, link.kind());
        int toCount = countTouching(existing, to, link.kind());
        boolean electronic = link.kind().usesElectronicSlots();
        boolean fromFull = fromCount >= fromMax
                || (electronic && fromExclusive && isAnchorOccupied(existing, link.from(), link.kind()));
        boolean toFull = toCount >= toMax
                || (electronic && toExclusive && isAnchorOccupied(existing, link.to(), link.kind()));
        if (fromFull && toFull) return BOTH_FULL;
        if (fromFull) return FROM_FULL;
        if (toFull) return TO_FULL;
        return ADDED;
    }

    public static AddResult checkAdd(Collection<OverheadLineConnection> existing, OverheadLineConnection link,
                                     int fromMax, int toMax, boolean fromExclusive, boolean toExclusive) {
        return checkAdd(new Index(existing), link, fromMax, toMax, fromExclusive, toExclusive);
    }

    private static boolean sameKey(OverheadLineConnection a, OverheadLineConnection b) {
        return a.kind() == b.kind() && sameEndpoint(a.from(), b.from()) && sameEndpoint(a.to(), b.to());
    }

    private static boolean sameEndpoint(OverheadLineEndpoint a, OverheadLineEndpoint b) {
        return a.blockPos().equals(b.blockPos()) && a.pointIndex() == b.pointIndex()
                && Objects.equals(OverheadLineAnchors.canonicalBone(a.bone()),
                        OverheadLineAnchors.canonicalBone(b.bone()))
                && Objects.equals(a.contactBone(), b.contactBone());
    }

    private static boolean sameAnchor(OverheadLineEndpoint a, OverheadLineEndpoint b) {
        return sameEndpoint(a, b);
    }
}
