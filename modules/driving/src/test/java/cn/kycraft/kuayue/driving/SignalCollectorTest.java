package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.security.JointTransition;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

class SignalCollectorTest {
    @Test
    void onlyBoardsForTheActualVehicleCanVote() {
        var create = new SignalCollector(UUID.randomUUID(), MonitorEquipmentBlock.Kind.CREATE);
        var lattice = new SignalCollector(UUID.randomUUID(), MonitorEquipmentBlock.Kind.LATTICE);
        var aero = new SignalCollector(UUID.randomUUID(), MonitorEquipmentBlock.Kind.LOCONAUTICS);
        var simu = new SignalCollector(UUID.randomUUID(), MonitorEquipmentBlock.Kind.SIMURAIL);
        assertEquals(create.redundancyGroup(), lattice.redundancyGroup());
        assertFalse(create.redundancyGroup().isEmpty());
        for (var board : java.util.List.of(create, lattice, aero, simu)) {
            assertEquals(board == create || board == lattice, board.supports(MonitorEquipmentBlock.Kind.CREATE));
            assertEquals(board == aero, board.supports(MonitorEquipmentBlock.Kind.LOCONAUTICS));
            assertEquals(board == simu, board.supports(MonitorEquipmentBlock.Kind.SIMURAIL));
        }
    }

    @Test
    void signedCreateUnitsAreNotReusedForExternalBackendSources() {
        for (var kind : MonitorEquipmentBlock.Kind.values()) {
            if (kind == MonitorEquipmentBlock.Kind.HOST || kind == MonitorEquipmentBlock.Kind.GPS) {
                assertThrows(IllegalArgumentException.class, () -> new SignalCollector(UUID.randomUUID(), kind));
                continue;
            }
            var collector = new SignalCollector(UUID.randomUUID(), kind);
            collector.updateExistingSpeed(-.5);
            var input = collector.sample();
            if (kind == MonitorEquipmentBlock.Kind.CREATE
                    || kind == MonitorEquipmentBlock.Kind.LATTICE)
                assertEquals(-36, input.speedKph().orElseThrow());
            else assertTrue(input.speedKph().isEmpty());
            assertTrue(input.distanceMeters().isEmpty());
            assertTrue(input.runningMode().isEmpty());
            assertTrue(input.locomotiveSignal().isEmpty());
            assertTrue(input.insulatedJoint().isEmpty());
        }
    }

    @Test
    void signalLevelsAreExplicitAndAnOfflineCycleClearsEveryReading() {
        var collector = new SignalCollector(UUID.randomUUID(), MonitorEquipmentBlock.Kind.CREATE);
        collector.setIndication(OptionalInt.of(7), Optional.of(false));
        collector.updateExistingSpeed(1);
        assertEquals(7, collector.sample().locomotiveSignal().orElseThrow());
        assertFalse(collector.sample().insulatedJoint().orElseThrow());
        collector.offline();
        assertTrue(collector.sample().speedKph().isEmpty());
        collector.updateExistingSpeed(1);
        assertTrue(collector.sample().locomotiveSignal().isEmpty());
        assertTrue(collector.sample().insulatedJoint().isEmpty());
        collector.updateExistingSpeed(Double.NaN);
        assertTrue(collector.sample().speedKph().isEmpty());
    }

    @Test
    void physicalIdentityDependsOnCarriageAndPositionNotTrainOrConsistIndex() {
        UUID carriage = UUID.randomUUID();
        var local = new BlockPos(1, 2, 3);
        var id = MountedCabDevices.identity(carriage, local);
        assertEquals(id, MountedCabDevices.identity(carriage, new BlockPos(1, 2, 3)));
        assertNotEquals(id, MountedCabDevices.identity(UUID.randomUUID(), local));
        assertNotEquals(id, MountedCabDevices.identity(carriage, local.above()));
    }

    @Test
    void multipleExplicitJointEdgesKeepTheirOrderAndAreConsumedOnce() {
        var collector = new SignalCollector(UUID.randomUUID(), MonitorEquipmentBlock.Kind.CREATE);
        collector.setIndication(OptionalInt.empty(), Optional.of(false));
        assertTrue(
                collector.sample().messages().isEmpty()); // First known level establishes baseline.
        collector.setIndication(OptionalInt.empty(), Optional.of(true));
        collector.setIndication(OptionalInt.empty(), Optional.of(false));
        collector.setIndication(OptionalInt.empty(), Optional.of(true));
        var events = collector.sample().messages();
        assertEquals(3, events.size());
        assertEquals(new JointTransition(1, false, true), events.get(0));
        assertEquals(new JointTransition(2, true, false), events.get(1));
        assertEquals(new JointTransition(3, false, true), events.get(2));
        assertTrue(collector.sample().messages().isEmpty());
        collector.setIndication(OptionalInt.empty(), Optional.empty());
        collector.setIndication(OptionalInt.empty(), Optional.of(false));
        assertTrue(collector.sample().messages().isEmpty()); // Recovery is not a passage.
        collector.offline();
        collector.setIndication(OptionalInt.empty(), Optional.of(true));
        assertTrue(collector.sample().messages().isEmpty());
    }

    @Test
    void reconnectingDiscardsHistoricalEdgesAndKeepsTheCurrentBaseline() {
        var collector = new SignalCollector(UUID.randomUUID(), MonitorEquipmentBlock.Kind.CREATE);
        collector.setIndication(OptionalInt.empty(), Optional.of(false));
        collector.setIndication(OptionalInt.empty(), Optional.of(true));
        collector.resetTransientInput();
        assertTrue(collector.sample().messages().isEmpty());
        assertTrue(collector.sample().insulatedJoint().orElseThrow());
        collector.setIndication(OptionalInt.empty(), Optional.of(false));
        assertEquals(new JointTransition(2, true, false), collector.sample().messages().getFirst());
    }
}
