package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPreMergeEvent;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler.ConsistScheduleState;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler.ScheduleSlot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CouplingOwnershipAndScheduleTest {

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

    @Test
    void preMergeEventRemainsCancellableWithoutOwnershipGating() {
        UUID locoId = UUID.randomUUID();
        UUID attachedId = UUID.randomUUID();
        TrainCouplerPreMergeEvent event = new TrainCouplerPreMergeEvent(
                locoId, attachedId, true, false, 3.5f
        );
        assertEquals(locoId, event.getLocoId());
        assertEquals(attachedId, event.getCarriageId());
        assertTrue(event.isLocoHead());
        assertFalse(event.isCarriageTail());
        assertEquals(3.5f, event.getSpacing(), 1e-6f);
        assertFalse(event.isCanceled());
        event.setCanceled(true);
        assertTrue(event.isCanceled());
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
}
