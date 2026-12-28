package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.*;
import static org.junit.jupiter.api.Assertions.*;

class WireConnectionRulesTest {
    private static final BlockPos P1 = new BlockPos(0, 64, 0);
    private static final BlockPos P2 = new BlockPos(10, 64, 0);
    private static final String BONE = OverheadLineAnchors.MESSENGER_BONE;

    private static OverheadLineEndpoint endpoint(BlockPos pos) {
        return new OverheadLineEndpoint(Level.OVERWORLD, pos, BONE, null);
    }

    private static OverheadLineConnection link(BlockPos from, BlockPos to) {
        return new OverheadLineConnection(endpoint(from), endpoint(to), OverheadLineWireKind.OVERHEAD_LINE_WIRE,
                OverheadLineMaterial.MESSENGER, false, 0.016,
                new WireSpanSimulation.Installation(10, 0, List.of()));
    }

    @Test
    void indexMatchesOccupancyRulesAndIgnoresEndpointDimensions() {
        var existing = List.of(link(P1, P2));
        var index = new WireConnectionRules.Index(existing);
        assertTrue(WireConnectionRules.isAnchorOccupied(index, endpoint(P1), OverheadLineWireKind.OVERHEAD_LINE_WIRE));
        assertEquals(1, WireConnectionRules.countTouching(index, P1, OverheadLineWireKind.OVERHEAD_LINE_WIRE));
        assertEquals(1, index.size());
        assertTrue(index.touches(P1));
        assertTrue(index.touches(P2));
        assertFalse(index.touches(new BlockPos(5, 64, 0)));

        // Stored records use OVERWORLD placeholders while a client preview may hold another
        // dimension; occupancy and duplicate checks still treat them as the same physical span.
        var otherDimension = new OverheadLineEndpoint(Level.NETHER, P1, BONE, null);
        var otherTo = new OverheadLineEndpoint(Level.NETHER, P2, BONE, null);
        var duplicate = new OverheadLineConnection(otherDimension, otherTo, OverheadLineWireKind.OVERHEAD_LINE_WIRE,
                OverheadLineMaterial.MESSENGER, false, 0.016, new WireSpanSimulation.Installation(10, 0, List.of()));
        assertTrue(WireConnectionRules.isAnchorOccupied(index, otherDimension, OverheadLineWireKind.OVERHEAD_LINE_WIRE));
        assertEquals(DUPLICATE, WireConnectionRules.checkAdd(index, duplicate, 8, 8, false, false));
        assertEquals(ADDED, WireConnectionRules.checkAdd(index, link(P1, new BlockPos(20, 64, 0)), 8, 8,
                false, false));
        assertEquals(FROM_FULL, WireConnectionRules.checkAdd(index, link(P1, new BlockPos(20, 64, 0)), 1, 8,
                false, false));
        assertFalse(WireConnectionRules.canAcceptAnchor(index, endpoint(P1), OverheadLineWireKind.OVERHEAD_LINE_WIRE,
                1, false));
        assertTrue(WireConnectionRules.canAcceptAnchor(index, endpoint(P1), OverheadLineWireKind.OVERHEAD_LINE_WIRE,
                2, false));
    }

    @Test
    void savedDataIndexFollowsAddAndRemove() {
        var data = new OverheadLineSavedData();
        var a = endpoint(P1);
        assertFalse(data.isAnchorOccupied(a, OverheadLineWireKind.OVERHEAD_LINE_WIRE));
        assertFalse(data.hasConnectionsAt(P1));
        assertEquals(ADDED, data.add(link(P1, P2), 8, 8));
        assertTrue(data.isAnchorOccupied(a, OverheadLineWireKind.OVERHEAD_LINE_WIRE));
        assertTrue(data.hasConnectionsAt(P1));
        assertTrue(data.hasConnectionsAt(P2));
        assertEquals(DUPLICATE, data.add(link(P1, P2), 8, 8));
        assertEquals(1, data.removeAt(Level.OVERWORLD, P2).size());
        assertFalse(data.isAnchorOccupied(a, OverheadLineWireKind.OVERHEAD_LINE_WIRE));
        assertFalse(data.hasConnectionsAt(P1));
    }

    @Test
    void clientIndexCacheIsReusedUntilTheConnectionSetChanges() {
        var first = link(P1, P2);
        var replacement = new OverheadLineConnection(first.from(), first.to(), first.kind(), first.material(),
                false, first.wireDia(), new WireSpanSimulation.Installation(12, 0, List.of()));
        OverheadLineSync.clearClient();
        try {
            OverheadLineSync.upsertClient(first);
            long revision = OverheadLineSync.clientRevision();
            var index = OverheadLineSync.clientIndex();
            assertSame(index, OverheadLineSync.clientIndex(), "unchanged revision reuses the cached index");
            assertTrue(index.touches(P1));

            OverheadLineSync.updateClient(first, replacement);
            assertEquals(revision + 1, OverheadLineSync.clientRevision());
            var updated = OverheadLineSync.clientIndex();
            assertNotSame(index, updated, "replacement invalidates the cached index");
            assertTrue(updated.touches(P1));

            var beforeRemove = OverheadLineSync.clientIndex();
            OverheadLineSync.removeClient(replacement);
            assertNotSame(beforeRemove, OverheadLineSync.clientIndex());
            assertFalse(OverheadLineSync.clientIndex().touches(P1));

            OverheadLineSync.upsertClient(first);
            var beforeClear = OverheadLineSync.clientIndex();
            OverheadLineSync.clearClient();
            assertNotSame(beforeClear, OverheadLineSync.clientIndex());
            assertTrue(OverheadLineSync.clientIndex().isEmpty());
        } finally {
            OverheadLineSync.clearClient();
        }
    }
}
