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
        private boolean collect;
        private RailContactOwner physical;
        private Set<UUID> points = Set.of();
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
        protected RailContactOwner physicalOwner() {
            return physical;
        }

        @Override
        protected Set<UUID> collectSegments() {
            return points;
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
    void missedAndIncompleteReadingsHoldOnlyTheLastShuntedSectionUntilACompleteScan() {
        var a = new TrackCircuitSegment(SEG_A);
        var b = new TrackCircuitSegment(SEG_B);
        var device = new TestDevice(true, Map.of(SEG_A, a, SEG_B, b));
        device.points = Set.of(SEG_A);
        device.tick(null);
        device.checkSample(0);
        assertTrue(a.hasOccupied());
        assertFalse(a.isAbnormal());

        a.onEarlyGlobalTick();
        device.checkSample(1); // train.tick never called the device
        assertTrue(a.hasOccupied());
        assertTrue(a.isAbnormal());
        assertTrue(a.getOwners().isEmpty());
        assertFalse(b.hasOccupied());

        a.onEarlyGlobalTick();
        device.points = null; // no usable wheel location
        device.tick(null);
        device.checkSample(2);
        assertTrue(a.isAbnormal());
        assertTrue(a.hasOccupied());
        a.onEarlyGlobalTick();
        device.points = Set.of();
        device.tick(null);
        device.checkSample(3);
        assertFalse(a.isAbnormal());
        assertFalse(a.hasOccupied());
    }

    @Test
    void physicalTakeoverDoesNotTreatAbsenceOfShadowSamplesAsFaults() {
        var a = new TrackCircuitSegment(SEG_A);
        var device = new TestDevice(true, Map.of(SEG_A, a));
        device.points = Set.of(SEG_A);
        device.tick(null);
        a.onEarlyGlobalTick();
        device.collect = false;
        device.physical = RailContactOwner.create(TRAIN_ID);
        device.checkSample(1);
        assertFalse(a.hasOccupied());
    }

    @Test
    void committedPhysicalSweepSurvivesEarlyResetAndMergesOnceWithCurrentContacts() {
        var a = new TrackCircuitSegment(SEG_A);
        var b = new TrackCircuitSegment(SEG_B);
        var device = new TestDevice(false, Map.of(SEG_A, a, SEG_B, b));
        device.physical = RailContactOwner.create(TRAIN_ID);
        device.recordSweptSegment(SEG_A);
        device.recordSweptSegment(SEG_B);
        a.onEarlyGlobalTick();
        b.onEarlyGlobalTick();
        device.earlyTick(null);
        device.tick(null);
        device.recordSweptSegment(SEG_A);
        b.occupy(device.physical);
        a.publishChange(null);
        b.publishChange(null);
        assertEquals(Set.of(device.physical), a.getOwners());
        assertEquals(Set.of(device.physical), b.getOwners());
        assertTrue(device.occupancy().isEmpty());
        a.onEarlyGlobalTick();
        b.onEarlyGlobalTick();
        a.publishChange(null);
        b.publishChange(null);
        assertFalse(a.hasOccupied());
        assertFalse(b.hasOccupied());
    }

    @Test
    void debugComparesSnapshotsEvenForEqualHashesAndReleasesWhenDisabled() {
        var device = new TestDevice(true, Map.of());
        var left = Set.of(new UUID(0, 1));
        var right = Set.of(new UUID(0, 1L << 32));
        assertEquals(left.hashCode(), right.hashCode());
        assertTrue(device.changedForDebug(true));
        assertFalse(device.changedForDebug(true));
        device.occupancy().reseed(left);
        assertTrue(device.changedForDebug(true));
        device.occupancy().reseed(right);
        assertTrue(device.changedForDebug(true));
        assertFalse(device.changedForDebug(true));
        assertFalse(device.changedForDebug(false));
        assertTrue(device.changedForDebug(true));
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
