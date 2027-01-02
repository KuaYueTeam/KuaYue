package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.*;
import static org.junit.jupiter.api.Assertions.*;

class OverheadLineSyncTest {
    @Test
    void sameBlockCannotConnectDifferentAnchors() {
        var data = new OverheadLineSavedData();
        assertEquals(SAME_SUPPORT, data.add(link(0, 0, 0, 1, OVERHEAD_LINE_WIRE), 8, 8));
        assertEquals(0, data.connections(Level.OVERWORLD).count());
        assertFalse(data.isDirty());
    }

    @Test
    void eightConnectionsSurviveNbtRoundTripAndRemovalFreesCapacity() {
        var data = new OverheadLineSavedData();
        for (int i = 1; i <= 8; i++) {
            assertEquals(ADDED, data.add(link(0, i % 2, i, 0,
                    i % 2 == 0 ? OVERHEAD_LINE_WIRE : ELECTRONIC_WIRE), 8, 8));
        }
        assertTrue(data.isDirty());
        var restored = OverheadLineSavedData.load(data.save(new CompoundTag(), null), null);
        assertFalse(restored.isDirty());
        assertEquals(data.connections(Level.OVERWORLD).toList(), restored.connections(Level.OVERWORLD).toList());

        // Capacity is counted per wire kind: 4 overhead-line and 4 electronic wires occupy
        // independent buckets at pos(0), so a ninth overhead-line wire still fits.
        var ninth = link(0, 1, 9, 0, OVERHEAD_LINE_WIRE);
        assertEquals(ADDED, restored.add(ninth, 8, 8));
        assertTrue(restored.isDirty());
        for (int i = 0; i < 3; i++) {
            assertEquals(ADDED, restored.add(link(0, 1, 10 + i, 0, OVERHEAD_LINE_WIRE), 8, 8));
        }
        var overflow = link(0, 1, 20, 0, OVERHEAD_LINE_WIRE);
        assertEquals(FROM_FULL, restored.add(overflow, 8, 8));
        // The full overhead-line bucket at pos(0) does not block electronic wires there.
        var electronic = link(0, 1, 21, 0, ELECTRONIC_WIRE);
        assertEquals(ADDED, restored.add(electronic, 8, 8));
        assertTrue(restored.isDirty());

        var duplicate = link(1, 0, 0, 1, ELECTRONIC_WIRE);
        assertEquals(DUPLICATE, restored.add(duplicate, 8, 8));
        // Removing an electronic wire frees an electronic slot only; overhead-line stays full.
        assertEquals(List.of(duplicate), restored.removeAt(Level.OVERWORLD, pos(1)));
        assertEquals(FROM_FULL, restored.add(overflow, 8, 8));
        // Removing an overhead-line wire frees an overhead-line slot, so the overflow fits again.
        assertEquals(1, restored.removeAt(Level.OVERWORLD, pos(10)).size());
        assertEquals(ADDED, restored.add(overflow, 8, 8));
        assertTrue(restored.isDirty());
    }

    @Test
    void checksDestinationAndAllowsZeroCapacity() {
        var data = new OverheadLineSavedData();
        assertEquals(ADDED, data.add(link(0, 0, 2, 0, OVERHEAD_LINE_WIRE), 8, 1));
        // The destination slot counts overhead-line wires only, so another one exceeds toMax=1.
        var secondOverhead = link(1, 0, 2, 1, OVERHEAD_LINE_WIRE);
        assertEquals(TO_FULL, data.add(secondOverhead, 8, 1));
        // An electronic wire has its own bucket at pos(2) and still fits.
        var electronic = link(1, 0, 2, 1, ELECTRONIC_WIRE);
        assertEquals(ADDED, data.add(electronic, 8, 1));
        // Zero capacity blocks the endpoint that has no room; BOTH_FULL needs both ends blocked.
        var zeroCapacity = link(3, 0, 4, 0, OVERHEAD_LINE_WIRE);
        assertEquals(TO_FULL, data.add(zeroCapacity, 8, 0));
        assertEquals(FROM_FULL, data.add(zeroCapacity, 0, 8));
        assertEquals(BOTH_FULL, data.add(zeroCapacity, 0, 0));
        var blocked = link(2, 0, 3, 0, ELECTRONIC_WIRE);
        assertEquals(BOTH_FULL, data.add(blocked, 1, 0));
        assertEquals(2, data.connections(Level.OVERWORLD).count());
    }

    @Test
    void unknownSchemaIsPreservedAndDisablesEdits() {
        var tag = new CompoundTag();
        tag.putInt("schema_version", 99);
        tag.putString("future_field", "keep me");
        var data = OverheadLineSavedData.load(tag, null);
        assertEquals(STORAGE_UNAVAILABLE, data.add(link(0, 0, 1, 0, ELECTRONIC_WIRE), 8, 8));
        assertFalse(data.isDirty());
        assertEquals(tag, data.save(new CompoundTag(), null));
    }

    @Test
    void clientSnapshotReplacesOldRecordsAndRemovalApplies() {
        var oldLink = link(0, 0, 1, 0, OVERHEAD_LINE_WIRE);
        var current = link(2, 0, 3, 0, ELECTRONIC_WIRE);
        try {
            OverheadLineSync.upsertClient(oldLink);
            OverheadLineSync.applyBatch(new OverheadLineBatch(OverheadLineBatch.Action.RESET, List.of()));
            OverheadLineSync.applyBatch(new OverheadLineBatch(OverheadLineBatch.Action.APPEND, List.of(current)));
            assertEquals(java.util.Set.of(current), OverheadLineSync.clientConnections());
            OverheadLineSync.applyBatch(new OverheadLineBatch(OverheadLineBatch.Action.REMOVE, List.of(current)));
            assertTrue(OverheadLineSync.clientConnections().isEmpty());
        } finally {
            OverheadLineSync.clearClient();
        }
    }

    private static OverheadLineConnection link(int x1, int i1, int x2, int i2, OverheadLineWireKind kind) {
        return new OverheadLineConnection(new OverheadLineEndpoint(Level.OVERWORLD, pos(x1), "bone" + i1, null),
                new OverheadLineEndpoint(Level.OVERWORLD, pos(x2), "bone" + i2, null), kind, kind.primaryMaterial(), false,
                new cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation(22, 0, List.of()));
    }

    private static BlockPos pos(int x) {
        return new BlockPos(x, 64, 0);
    }
}
