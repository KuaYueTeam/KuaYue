package cn.kycraft.kuayue.interlocking.signal.circuit;

import org.junit.jupiter.api.Test;
import cn.kycraft.lattice.create.content.train.event.RailContactOwner;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 区段本体：多列车共用同一区段、每 tick 清空（清空是幂等的）。
 */
class TrackCircuitSegmentTest {

    private static final UUID TRAIN_A = UUID.randomUUID();
    private static final UUID TRAIN_B = UUID.randomUUID();

    @Test
    void abnormalInputDropsRelayWithoutInventingAnOwnerOrRestoringOldCodes() {
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        segment.codes(Map.of("上行", "L"));
        assertFalse(segment.hasOccupied());
        segment.markAbnormal();
        assertTrue(segment.hasOccupied());
        assertTrue(segment.isAbnormal());
        assertTrue(segment.getOwners().isEmpty());
        assertTrue(segment.codes().isEmpty());
        segment.occupy(RailContactOwner.create(TRAIN_A));
        segment.codes(Map.of("下行", "U"));
        assertTrue(segment.hasOccupied());
        assertTrue(segment.isAbnormal());
        assertEquals(1, segment.getOwners().size());
        segment.onEarlyGlobalTick();
        assertFalse(segment.isAbnormal());
        assertFalse(segment.hasOccupied());
        assertTrue(segment.codes().isEmpty());
    }

    @Test
    void severalTrainsCanOccupyOneSegment() {
        TrackCircuitSegment segment = new TrackCircuitSegment(UUID.randomUUID());

        segment.occupy(RailContactOwner.create(TRAIN_A));
        segment.occupy(RailContactOwner.create(TRAIN_B));
        segment.occupy(RailContactOwner.create(TRAIN_A));

        assertTrue(segment.hasOccupied());
        assertEquals(2, segment.getOwners().size());
        assertTrue(segment.getOwners().contains(RailContactOwner.create(TRAIN_A)));
        assertTrue(segment.getOwners().contains(RailContactOwner.create(TRAIN_B)));
    }

    @Test
    void globalTickClearIsIdempotent() {
        TrackCircuitSegment segment = new TrackCircuitSegment(UUID.randomUUID());
        segment.occupy(RailContactOwner.create(TRAIN_A));
        assertTrue(segment.hasOccupied());

        segment.onEarlyGlobalTick();
        segment.onEarlyGlobalTick();

        assertFalse(segment.hasOccupied());
        assertTrue(segment.getOwners().isEmpty());
    }

    @Test
    void equalUuidsFromDifferentBackendsRemainDistinctAndSnapshotsAreStable() {
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        segment.occupy(RailContactOwner.create(TRAIN_A));
        segment.occupy(RailContactOwner.simurail(TRAIN_A));
        var previous = segment.getOwners();
        assertEquals(2, previous.size());
        segment.onEarlyGlobalTick();
        assertEquals(2, previous.size());
        assertTrue(segment.getOwners().isEmpty());
    }
}
