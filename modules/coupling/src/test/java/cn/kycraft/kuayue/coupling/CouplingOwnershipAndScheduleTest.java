package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.TrainConsistOperations;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPreMergeEvent;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.AimedCarriageHit;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.PlayerContext;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.TrainSnapshot;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler.ConsistScheduleState;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler.ScheduleSlot;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CouplingOwnershipAndScheduleTest {

    private static final UUID OWNER_A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID OWNER_B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID PLAYER_C = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    private record MockSchedule(String name, boolean auto, boolean paused, int currentEntry) {}

    @BeforeAll
    static void init() {
        AllConductorTypes.init();
        CouplingDeviceSystem.register();
    }

    @AfterEach
    void cleanUp() {
        ScheduleHandler.get().clearRuntimeState();
        TrainExtensionSystem.getInstance().clearRuntimeState();
    }

    // -------------------------------------------------------------------------
    // A12-001: Cross-owner merge authorization and per-carriage ownership
    // -------------------------------------------------------------------------

    @Test
    void ownerCompatibilityAllowsOnlyMatchingOwnersOrBothUnowned() {
        assertTrue(TrainConsistOperations.haveCompatibleOwners(OWNER_A, null, OWNER_A, null));
        assertTrue(TrainConsistOperations.haveCompatibleOwners(null, null, null, null));
        assertFalse(TrainConsistOperations.haveCompatibleOwners(OWNER_A, null, OWNER_B, null));
        assertFalse(TrainConsistOperations.haveCompatibleOwners(OWNER_A, null, null, null));
        assertFalse(TrainConsistOperations.haveCompatibleOwners(null, null, OWNER_A, null));

        // A mixed-owner train (already containing B's carriage) is not compatible with A alone
        UUID trainId = UUID.randomUUID();
        CouplingDeviceSystem mixed = new CouplingDeviceSystem(null);
        CarriageAdditionalData c0 = makeCarriageData(trainId, 0);
        c0.recordOwner(OWNER_A);
        CarriageAdditionalData c1 = makeCarriageData(trainId, 1);
        c1.recordOwner(OWNER_B);
        mixed.replaceCarriages(List.of(c0, c1));

        assertFalse(TrainConsistOperations.haveCompatibleOwners(OWNER_A, mixed, OWNER_A, null));
    }

    @Test
    void preMergeEventExposesOwnershipAndRequiresExplicitCrossOwnerApproval() {
        TrainCouplerPreMergeEvent event = new TrainCouplerPreMergeEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                false,
                false,
                3.0f,
                OWNER_A,
                OWNER_B,
                false
        );
        assertEquals(OWNER_A, event.getLocoOwnerId());
        assertEquals(OWNER_B, event.getCarriageOwnerId());
        assertFalse(event.areOwnersCompatible());
        assertFalse(event.isCrossOwnerApproved());

        event.approveCrossOwnerMerge();
        assertTrue(event.isCrossOwnerApproved());

        event.setCrossOwnerApproved(false);
        assertFalse(event.isCrossOwnerApproved());
    }

    @Test
    void consentedCrossOwnerMergePreservesPerCarriageOwnersAcrossReversalPersistenceAndDivide() {
        UUID locoId = UUID.randomUUID();
        UUID attachedId = UUID.randomUUID();
        UUID splitTrainId = UUID.randomUUID();

        CouplingDeviceSystem locoDevice = new CouplingDeviceSystem(null);
        locoDevice.replaceCarriages(List.of(makeCarriageData(locoId, 0)));

        CouplingDeviceSystem attachedDevice = new CouplingDeviceSystem(null);
        attachedDevice.replaceCarriages(List.of(
                makeCarriageData(attachedId, 0),
                makeCarriageData(attachedId, 1)
        ));

        // Consented head-to-head reversed merge: attached [B0, B1] reversed -> [B1, B0] prepended to [A0]
        assertTrue(TrainConsistOperations.mergeCouplingDevices(
                locoId, locoDevice, OWNER_A, attachedDevice, OWNER_B, true, true, null
        ));
        assertEquals(3, locoDevice.getCarriages().size());
        assertEquals(OWNER_B, locoDevice.getCarriages().get(0).getOwnerId());
        assertEquals(OWNER_B, locoDevice.getCarriages().get(1).getOwnerId());
        assertEquals(OWNER_A, locoDevice.getCarriages().get(2).getOwnerId());
        assertTrue(locoDevice.getCarriages().stream().allMatch(CarriageAdditionalData::hasRecordedOwner));

        // NBT save/reload preserves recorded per-carriage owners
        CompoundTag saved = new CompoundTag();
        locoDevice.write(saved);
        CouplingDeviceSystem reloaded = new CouplingDeviceSystem(null);
        reloaded.read(saved);
        assertEquals(OWNER_B, reloaded.getCarriages().get(0).getOwnerId());
        assertEquals(OWNER_B, reloaded.getCarriages().get(1).getOwnerId());
        assertEquals(OWNER_A, reloaded.getCarriages().get(2).getOwnerId());

        // Divide at index 1 separates [B1, B0] and [A0] and restores original owners
        CouplingDeviceSystem splitDevice = new CouplingDeviceSystem(null);
        assertTrue(TrainConsistOperations.divideCouplingDevices(
                locoId, splitTrainId, reloaded, splitDevice, 1, false
        ));
        assertEquals(OWNER_B, TrainConsistOperations.resolveConsistOwner(reloaded, OWNER_A));
        assertEquals(OWNER_A, TrainConsistOperations.resolveConsistOwner(splitDevice, OWNER_A));
    }

    @Test
    void consentedUnownedAndOwnedMergeNeverWidensTrainOwnerToUnownedAndRestoresBothOnSplit() {
        UUID unownedId = UUID.randomUUID();
        UUID ownedId = UUID.randomUUID();
        UUID splitId = UUID.randomUUID();

        CouplingDeviceSystem unownedDevice = new CouplingDeviceSystem(null);
        unownedDevice.replaceCarriages(List.of(makeCarriageData(unownedId, 0)));

        CouplingDeviceSystem ownedDevice = new CouplingDeviceSystem(null);
        ownedDevice.replaceCarriages(List.of(makeCarriageData(ownedId, 0)));

        assertTrue(TrainConsistOperations.mergeCouplingDevices(
                unownedId, unownedDevice, null, ownedDevice, OWNER_A, false, false, null
        ));
        assertTrue(unownedDevice.getCarriages().get(0).hasRecordedOwner());
        assertNull(unownedDevice.getCarriages().get(0).getOwnerId());
        assertTrue(unownedDevice.getCarriages().get(1).hasRecordedOwner());
        assertEquals(OWNER_A, unownedDevice.getCarriages().get(1).getOwnerId());

        // Merged train owner must not stay null while containing OWNER_A's carriage
        assertEquals(OWNER_A, TrainConsistOperations.resolveConsistOwner(unownedDevice, null));

        // After splitting back, carriage 0 returns to unowned (null) and carriage 1 returns to OWNER_A
        CouplingDeviceSystem splitDevice = new CouplingDeviceSystem(null);
        assertTrue(TrainConsistOperations.divideCouplingDevices(
                unownedId, splitId, unownedDevice, splitDevice, 0, false
        ));
        assertNull(TrainConsistOperations.resolveConsistOwner(unownedDevice, OWNER_A));
        assertEquals(OWNER_A, TrainConsistOperations.resolveConsistOwner(splitDevice, OWNER_A));
    }

    @Test
    void perCarriageAndJointPermissionsProtectMixedOwnerConsist() {
        UUID trainId = UUID.randomUUID();
        // Consist: [0: B, 1: B, 2: A, 3: unowned, 4: unowned]
        TrainSnapshot mixed = new TrainSnapshot(
                trainId,
                OWNER_A,
                false,
                5,
                List.of(
                        Optional.of(OWNER_B),
                        Optional.of(OWNER_B),
                        Optional.of(OWNER_A),
                        Optional.empty(),
                        Optional.empty()
                )
        );

        PlayerContext playerA = player(OWNER_A, false);
        PlayerContext playerB = player(OWNER_B, false);
        PlayerContext playerC = player(PLAYER_C, false);
        PlayerContext operator = player(PLAYER_C, true);

        // Carriage height/port permissions follow each carriage's original owner
        AimedCarriageHit car0 = aimedTrailing(trainId, 0);
        AimedCarriageHit car2 = aimedTrailing(trainId, 2);
        AimedCarriageHit car3 = aimedTrailing(trainId, 3);

        assertNull(CouplingInteractionValidator.validateHeightUpdate(playerA, car0, mixed, trainId, 0, 0.2f));
        assertNotNull(CouplingInteractionValidator.validateHeightUpdate(playerB, car0, mixed, trainId, 0, 0.2f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(playerC, car0, mixed, trainId, 0, 0.2f));
        assertNotNull(CouplingInteractionValidator.validateHeightUpdate(operator, car0, mixed, trainId, 0, 0.2f));

        assertNotNull(CouplingInteractionValidator.validateHeightUpdate(playerA, car2, mixed, trainId, 2, 0.2f));
        assertNull(CouplingInteractionValidator.validateHeightUpdate(playerB, car2, mixed, trainId, 2, 0.2f));
        assertNotNull(CouplingInteractionValidator.validateHeightUpdate(playerC, car3, mixed, trainId, 3, 0.2f));

        // Internal joint 0 (B | B): only B or operator
        assertNull(CouplingInteractionValidator.validateDivideRequest(playerA, aimedTrailing(trainId, 0), mixed, trainId, 0));
        assertNotNull(CouplingInteractionValidator.validateDivideRequest(playerB, aimedTrailing(trainId, 0), mixed, trainId, 0));
        assertNull(CouplingInteractionValidator.validateDivideRequest(playerC, aimedTrailing(trainId, 0), mixed, trainId, 0));

        // Cross-owner joint 1 (B | A): either A or B (or operator), never third-party C
        assertNotNull(CouplingInteractionValidator.validateDivideRequest(playerA, aimedTrailing(trainId, 1), mixed, trainId, 1));
        assertNotNull(CouplingInteractionValidator.validateDivideRequest(playerB, aimedTrailing(trainId, 1), mixed, trainId, 1));
        assertNull(CouplingInteractionValidator.validateDivideRequest(playerC, aimedTrailing(trainId, 1), mixed, trainId, 1));
        assertNotNull(CouplingInteractionValidator.validateDivideRequest(operator, aimedTrailing(trainId, 1), mixed, trainId, 1));

        // Owned-unowned joint 2 (A | unowned): A or operator, never third-party C
        assertNotNull(CouplingInteractionValidator.validateDivideRequest(playerA, aimedTrailing(trainId, 2), mixed, trainId, 2));
        assertNull(CouplingInteractionValidator.validateDivideRequest(playerC, aimedTrailing(trainId, 2), mixed, trainId, 2));

        // Unowned-unowned joint 3 (unowned | unowned): any builder
        assertNotNull(CouplingInteractionValidator.validateDivideRequest(playerC, aimedTrailing(trainId, 3), mixed, trainId, 3));
    }

    // -------------------------------------------------------------------------
    // A12-002: Dual-schedule suspension, reversal, chaining, and UUID tracking
    // -------------------------------------------------------------------------

    @Test
    void mergeStatesSuspendsSecondaryScheduleAndRestoresItOnDivide() {
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();
        MockSchedule sA = new MockSchedule("Mainline", false, false, 1);
        MockSchedule sB = new MockSchedule("BranchAuto", true, true, 2);

        ConsistScheduleState<MockSchedule> loco = new ConsistScheduleState<>(
                new ScheduleSlot<>(0, carA, sA), List.of()
        );
        ConsistScheduleState<MockSchedule> attached = new ConsistScheduleState<>(
                new ScheduleSlot<>(0, carB, sB), List.of()
        );
        List<UUID> mergedIds = List.of(carA, carB);

        ConsistScheduleState<MockSchedule> merged = ScheduleHandler.mergeStates(
                loco, attached, false, false, 1, 1, mergedIds::get
        );
        assertEquals(new ScheduleSlot<>(0, carA, sA), merged.active());
        assertEquals(List.of(new ScheduleSlot<>(1, carB, sB)), merged.suspended());

        var divided = ScheduleHandler.divideStates(merged, 0, List.of(carA), List.of(carB));
        assertEquals(new ScheduleSlot<>(0, carA, sA), divided.getFirst().active());
        assertTrue(divided.getFirst().suspended().isEmpty());
        assertEquals(new ScheduleSlot<>(0, carB, sB), divided.getSecond().active());
        assertTrue(divided.getSecond().suspended().isEmpty());
    }

    @Test
    void reversedHeadToHeadMergeMapsSuspendedScheduleAndPromotesOnKeptHalf() {
        UUID carA0 = UUID.randomUUID();
        UUID carB0 = UUID.randomUUID();
        UUID carB1 = UUID.randomUUID();
        MockSchedule sA = new MockSchedule("North", false, false, 0);
        MockSchedule sB = new MockSchedule("South", false, true, 1);

        ConsistScheduleState<MockSchedule> loco = new ConsistScheduleState<>(
                new ScheduleSlot<>(0, carA0, sA), List.of()
        );
        ConsistScheduleState<MockSchedule> attached = new ConsistScheduleState<>(
                new ScheduleSlot<>(0, carB0, sB), List.of()
        );
        // Reversed head-to-head layout: [B1, B0, A0]
        List<UUID> mergedIds = List.of(carB1, carB0, carA0);

        ConsistScheduleState<MockSchedule> merged = ScheduleHandler.mergeStates(
                loco, attached, true, true, 1, 2, mergedIds::get
        );
        assertEquals(new ScheduleSlot<>(2, carA0, sA), merged.active());
        assertEquals(List.of(new ScheduleSlot<>(1, carB0, sB)), merged.suspended());

        // Divide at index 1 -> kept=[B1, B0], split=[A0]
        var divided = ScheduleHandler.divideStates(merged, 1, List.of(carB1, carB0), List.of(carA0));
        assertEquals(new ScheduleSlot<>(1, carB0, sB), divided.getFirst().active());
        assertTrue(divided.getFirst().suspended().isEmpty());
        assertEquals(new ScheduleSlot<>(0, carA0, sA), divided.getSecond().active());
        assertTrue(divided.getSecond().suspended().isEmpty());
    }

    @Test
    void chainedThreeWayMergePreservesAllThreeSchedulesAcrossSequentialDivides() {
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();
        UUID carC = UUID.randomUUID();
        MockSchedule sA = new MockSchedule("A", false, false, 0);
        MockSchedule sB = new MockSchedule("B", false, true, 1);
        MockSchedule sC = new MockSchedule("C", true, false, 2);

        ConsistScheduleState<MockSchedule> stateA = new ConsistScheduleState<>(new ScheduleSlot<>(0, carA, sA), List.of());
        ConsistScheduleState<MockSchedule> stateB = new ConsistScheduleState<>(new ScheduleSlot<>(0, carB, sB), List.of());
        ConsistScheduleState<MockSchedule> stateC = new ConsistScheduleState<>(new ScheduleSlot<>(0, carC, sC), List.of());

        List<UUID> abIds = List.of(carA, carB);
        ConsistScheduleState<MockSchedule> ab = ScheduleHandler.mergeStates(
                stateA, stateB, false, false, 1, 1, abIds::get
        );
        List<UUID> abcIds = List.of(carA, carB, carC);
        ConsistScheduleState<MockSchedule> abc = ScheduleHandler.mergeStates(
                ab, stateC, false, false, 2, 1, abcIds::get
        );
        assertEquals(2, abc.suspended().size());

        // Split off C
        var div1 = ScheduleHandler.divideStates(abc, 1, List.of(carA, carB), List.of(carC));
        assertEquals(new ScheduleSlot<>(0, carA, sA), div1.getFirst().active());
        assertEquals(List.of(new ScheduleSlot<>(1, carB, sB)), div1.getFirst().suspended());
        assertEquals(new ScheduleSlot<>(0, carC, sC), div1.getSecond().active());

        // Split A and B
        var div2 = ScheduleHandler.divideStates(div1.getFirst(), 0, List.of(carA), List.of(carB));
        assertEquals(new ScheduleSlot<>(0, carA, sA), div2.getFirst().active());
        assertTrue(div2.getFirst().suspended().isEmpty());
        assertEquals(new ScheduleSlot<>(0, carB, sB), div2.getSecond().active());
        assertTrue(div2.getSecond().suspended().isEmpty());
    }

    @Test
    void divideStillPromotesSuspendedScheduleWhenActiveScheduleWasRemovedAndTracksByCarriageUuid() {
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();
        MockSchedule sB = new MockSchedule("B", true, false, 3);

        // Active schedule removed while coupled, and carriage order shifted externally (carB now at index 0)
        ConsistScheduleState<MockSchedule> state = new ConsistScheduleState<>(
                null,
                List.of(new ScheduleSlot<>(1, carB, sB))
        );

        // UUID lookup locates carB in kept half even though its old index was 1 (> splitIndex 0)
        var divided = ScheduleHandler.divideStates(state, 0, List.of(carB), List.of(carA));
        assertEquals(new ScheduleSlot<>(0, carB, sB), divided.getFirst().active());
        assertNull(divided.getSecond().active());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static CarriageAdditionalData makeCarriageData(UUID trainId, int carriageIndex) {
        Conductable head = makeConductor(trainId, carriageIndex, true);
        Conductable tail = makeConductor(trainId, carriageIndex, false);
        return new CarriageAdditionalData(10, 2, BlockPos.ZERO, Pair.of(head, tail));
    }

    private static Conductable makeConductor(UUID trainId, int carriageIndex, boolean leading) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, carriageIndex, leading).toTag());
        return new Conductor(AllConductorTypes.JAN, null, tag);
    }

    private static PlayerContext player(UUID id, boolean op) {
        return new PlayerContext(id, true, false, true, op, true, Level.OVERWORLD, 5.5);
    }

    private static AimedCarriageHit aimedTrailing(UUID trainId, int carriageIndex) {
        return new AimedCarriageHit(
                trainId, carriageIndex, Level.OVERWORLD, 2.0, new BlockPos(0, 0, 2), Direction.SOUTH
        );
    }
}
