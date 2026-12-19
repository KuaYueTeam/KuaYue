package cn.kycraft.kuayue.interlocking.signal.circuit;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.event.RailContactOwner;
import cn.kycraft.lattice.create.content.train.graph.RailwayData;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

class BogeyCircuitConnectorDeviceTest {
    private static final UUID TRAIN_ID = UUID.randomUUID();
    private static final UUID SEG_A = UUID.randomUUID();
    private static final UUID SEG_B = UUID.randomUUID();

    private static final class TestDevice extends BogeyCircuitConnectorDevice {
        private final boolean collect;
        private final Map<UUID, TrackCircuitSegment> table;

        TestDevice(boolean collect, Map<UUID, TrackCircuitSegment> table) {
            super(null);
            this.collect = collect;
            this.table = table;
        }

        @Override
        protected boolean shouldCollect() {
            return collect;
        }

        @Override
        protected Set<UUID> collectSegments() {
            return Set.of();
        }

        @Override
        protected void applyToCircuit(TrackCircuitSegment circuit) {
            circuit.occupy(RailContactOwner.create(TRAIN_ID));
        }

        @Override
        protected RailwayData railwayData() {
            return null;
        }

        @Override
        protected CustomTrackSegment resolveSegment(UUID segmentId) {
            return table.get(segmentId);
        }
    }

    @Test
    void tickAppliesSweptSegmentsToTrackCircuitsAndClearsNextEarlyTick() {
        var segA = new TrackCircuitSegment(SEG_A);
        var segB = new TrackCircuitSegment(SEG_B);
        var device = new TestDevice(true, Map.of(SEG_A, segA, SEG_B, segB));
        device.recordSweptSegment(SEG_A);
        device.recordSweptSegment(SEG_B);

        device.tick(null);
        assertEquals(Set.of(SEG_A, SEG_B), device.occupancy().segments());
        assertTrue(segA.hasOccupied());
        assertTrue(segB.hasOccupied());
        assertTrue(segA.getOwners().contains(RailContactOwner.create(TRAIN_ID)));

        segA.onEarlyGlobalTick();
        segB.onEarlyGlobalTick();
        device.earlyTick(null);
        device.tick(null);
        assertTrue(device.occupancy().isEmpty());
        assertFalse(segA.hasOccupied());
        assertFalse(segB.hasOccupied());
    }

    @Test
    void notifySignalCollectionLandsOccupancyOnTrackCircuit() {
        var segA = new TrackCircuitSegment(SEG_A);
        var device = new TestDevice(true, Map.of(SEG_A, segA));
        device.recordSweptSegment(SEG_A);
        device.notifySignalCollection();
        assertEquals(Set.of(SEG_A), device.occupancy().segments());
        assertTrue(segA.hasOccupied(), "notifySignalCollection must apply occupancy to segment");
    }

    @Test
    void derailedTrainDoesNotRecordOrApplySweptSegments() {
        var segA = new TrackCircuitSegment(SEG_A);
        var device = new TestDevice(false, Map.of(SEG_A, segA));
        device.recordSweptSegment(SEG_A);
        device.refreshAndApply();
        assertTrue(device.occupancy().isEmpty());
        assertFalse(segA.hasOccupied());
    }
}
