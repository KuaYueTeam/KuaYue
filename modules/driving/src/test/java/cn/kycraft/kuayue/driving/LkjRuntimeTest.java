package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjRuntimeTest {
    private static final UUID STATION = UUID.randomUUID(),
            OLD = UUID.randomUUID(),
            NEW = UUID.randomUUID(),
            A = UUID.randomUUID(),
            B = UUID.randomUUID(),
            NEXT = UUID.randomUUID(),
            CONNECTION = UUID.randomUUID(),
            CHOICE = UUID.randomUUID();

    static LkjData.Route route(
            UUID id,
            int number,
            double alignment,
            List<LkjData.SpeedLimit> limits,
            List<LkjData.Correction> corrections,
            List<LkjData.Connection> connections) {
        var signals =
                id.equals(OLD)
                        ? List.of(
                                new LkjData.Signal(
                                        A,
                                        "A",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        100,
                                        null),
                                new LkjData.Signal(
                                        B,
                                        "B",
                                        LkjData.SignalKind.EXIT,
                                        LkjData.Direction.FORWARD,
                                        corrections.stream().filter(c -> c.signalId().equals(B))
                                                .mapToDouble(LkjData.Correction::at).findFirst().orElse(500),
                                        null))
                        : List.of(
                                new LkjData.Signal(
                                        NEXT,
                                        "N",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        1500,
                                        null));
        return new LkjData.Route(
                id,
                number,
                "route" + number,
                2000,
                LkjData.Direction.FORWARD,
                STATION,
                STATION,
                List.of(new LkjData.Mileage(0, 2000, id.equals(OLD) ? 1 : 80, 1)),
                List.of(new LkjData.Grade(0, 2000, 0)),
                limits,
                signals,
                List.of(new LkjData.StationPoint(STATION, alignment, alignment)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                corrections,
                connections);
    }

    static LkjRuntime runtime(double alignment, double correction, boolean branch) {
        var connections =
                branch
                        ? List.of(
                                new LkjData.Connection(
                                        CONNECTION,
                                        A,
                                        B,
                                        LkjData.ChoiceKind.BRANCH,
                                        CHOICE,
                                        List.of(
                                                new LkjData.Choice(
                                                        CHOICE,
                                                        7,
                                                        "branch",
                                                        NEW,
                                                        1200,
                                                        LkjData.Direction.FORWARD))))
                        : List.<LkjData.Connection>of();
        var corrections =
                Double.isFinite(correction)
                        ? List.of(
                                new LkjData.Correction(
                                        UUID.randomUUID(),
                                        B,
                                        correction,
                                        LkjData.Direction.FORWARD,
                                        true))
                        : List.<LkjData.Correction>of();
        var old =
                route(
                        OLD,
                        1,
                        alignment,
                        List.of(
                                new LkjData.SpeedLimit(0, 450, 100),
                                new LkjData.SpeedLimit(450, 500, 35),
                                new LkjData.SpeedLimit(500, 2000, 100)),
                        corrections,
                        connections);
        var newer =
                route(
                        NEW,
                        2,
                        1200,
                        List.of(new LkjData.SpeedLimit(0, 2000, 100)),
                        List.of(),
                        List.of());
        var runtime =
                new LkjRuntime(
                        new LkjData.LoadedData(
                                UUID.randomUUID(),
                                List.of(new LkjData.Station(STATION, 1, "station")),
                                List.of(old, newer)));
        assertTrue(runtime.configure(1, 1, 100).accepted());
        return runtime;
    }

    @Test
    void bottomMileageUsesSplicedRouteDataInsteadOfAddingDistanceToCurrentKilometre() {
        var runtime = runtime(200, Double.NaN, true);
        assertTrue(runtime.start(0, 0).accepted());
        assertEquals(1.2, runtime.kilometreAt(200), 1e-9);
        assertEquals(81.7, runtime.kilometreAt(1000), 1e-9);
        assertTrue(Double.isNaN(runtime.kilometreAt(1400)));
        var ticks = runtime.snapshot().mileageTicks();
        assertEquals(2, ticks.size());
        assertEquals(81.9, ticks.get(1).kilometre(), 1e-9);
        assertNotEquals(runtime.snapshot().kilometre() + 1, ticks.get(1).kilometre());
        runtime.missingInput();
        assertTrue(runtime.snapshot().mileageTicks().isEmpty());
    }

    @Test
    void signedAdjacentSamplesIntegrateAndGapsNeverAddMissingDistance() {
        var r = runtime(200, Double.NaN, false);
        assertTrue(r.start(0, 20).accepted());
        r.speed(1, 20);
        assertEquals(201, r.position());
        r.speed(2, -20);
        assertEquals(201, r.position());
        r.speed(3, -20);
        assertEquals(200, r.position());
        r.missingInput();
        r.speed(10, 20);
        assertFalse(r.positioned());
        assertEquals(200, r.position());
        assertTrue(r.start(10, 20).accepted());
        r.speed(11, 20);
        assertEquals(201, r.position());
    }

    @Test
    void delayedCorrectionAddsHistoricalErrorWithoutLosingTravelOrAdvancingTwice() {
        var r = runtime(190, 200, false);
        r.start(0, 200);
        for (int i = 1; i <= 10; i++) r.speed(i, 200);
        assertEquals(290, r.position());
        UUID event = UUID.randomUUID();
        assertTrue(r.joint(event, 0, 1).accepted());
        assertEquals(300, r.position());
        assertFalse(r.joint(event, 0, 1).accepted());
        assertEquals(300, r.position());
    }

    @Test
    void automaticAndManualInclusiveWindowsAreIndependentAndDirectional() {
        var automatic = runtime(150, 200, false);
        automatic.start(0, 0);
        assertTrue(automatic.joint(UUID.randomUUID(), 0, 1).accepted());
        assertEquals(200, automatic.position());
        var outside = runtime(149.99, 200, false);
        outside.start(0, 0);
        assertFalse(outside.joint(UUID.randomUUID(), 0, 1).accepted());
        var manual = runtime(200, 500, false);
        manual.start(0, 0);
        assertFalse(manual.manual(0, -1).accepted());
        assertTrue(manual.manual(0, 1).accepted());
        var configured = runtime(150, 200, false);
        configured.windows(10, 300);
        configured.start(0, 0);
        assertFalse(configured.joint(UUID.randomUUID(), 0, 1).accepted());
        assertTrue(configured.manual(0, 1).accepted());
    }

    @Test
    void branchUsesContinuousAxisAndOldLimitUntilWholeTrainPasses() {
        var r = runtime(490, Double.NaN, true);
        r.start(0, 400);
        assertEquals(1, r.permissions().size());
        assertTrue(r.choose(LkjData.ChoiceKind.BRANCH, 7).accepted());
        r.speed(1, 400);
        assertEquals(510, r.position());
        assertTrue(r.snapshot().kilometre() > 81);
        assertEquals(35, r.occupiedLimit());
        assertTrue(r.permissions().isEmpty());
        assertFalse(r.choose(LkjData.ChoiceKind.BRANCH, 7).accepted());
        for (int i = 2; i <= 5; i++) r.speed(i, 400);
        assertEquals(590, r.position());
        assertEquals(35, r.occupiedLimit());
        r.speed(6, 0);
        assertEquals(600, r.position());
        assertEquals(35, r.occupiedLimit());
        r.speed(7, 40);
        assertEquals(601, r.position());
        assertEquals(100, r.occupiedLimit());
    }

    @Test
    void coveredMiddleRestrictionAndRedLifecycleRemainIndependent() {
        var r = runtime(490, Double.NaN, false);
        r.start(0, 0);
        assertEquals(35, r.occupiedLimit());
        assertTrue(r.signal(B, true, true).accepted());
        assertTrue(
                r.targets().stream().anyMatch(t -> t.id().startsWith("red/") && t.speedKph() == 0));
        assertFalse(r.signal(B, false, false).accepted());
        assertTrue(r.targets().stream().anyMatch(t -> t.id().startsWith("red/")));
        assertTrue(r.signal(B, false, true).accepted());
        assertFalse(r.targets().stream().anyMatch(t -> t.id().startsWith("red/")));
        assertEquals(35, r.occupiedLimit());
    }

    @Test
    void manualWindowCannotSkipAnInterveningSignalPartition() {
        UUID far = UUID.randomUUID();
        var original =
                route(
                        OLD,
                        1,
                        150,
                        List.of(new LkjData.SpeedLimit(0, 2000, 100)),
                        List.of(
                                new LkjData.Correction(
                                        UUID.randomUUID(),
                                        far,
                                        300,
                                        LkjData.Direction.FORWARD,
                                        true)),
                        List.of());
        var r =
                new LkjData.Route(
                        original.id(),
                        1,
                        "partitions",
                        2000,
                        LkjData.Direction.FORWARD,
                        STATION,
                        STATION,
                        original.mileage(),
                        original.grades(),
                        original.limits(),
                        List.of(
                                new LkjData.Signal(
                                        A,
                                        "A",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        100,
                                        null),
                                new LkjData.Signal(
                                        B,
                                        "B",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        200,
                                        null),
                                new LkjData.Signal(
                                        far,
                                        "C",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        300,
                                        null)),
                        original.stations(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        original.corrections(),
                        List.of());
        var runtime =
                new LkjRuntime(
                        new LkjData.LoadedData(
                                UUID.randomUUID(),
                                List.of(new LkjData.Station(STATION, 1, "station")),
                                List.of(r)));
        runtime.configure(1, 1, 80);
        runtime.start(0, 0);
        assertFalse(runtime.manual(0, 1).accepted());
        assertEquals(150, runtime.position());
    }

    @Test
    void restoreOverwritesSelectionsAndKeepsPositionButNeverTickHistory() {
        var r = runtime(490, Double.NaN, true);
        r.start(0, 20);
        r.choose(LkjData.ChoiceKind.BRANCH, 7);
        r.signal(B, true, true);
        r.restore(OLD, STATION, 100, 490, 3, true, Map.of(), Set.of());
        assertTrue(r.choices().isEmpty());
        assertTrue(r.redSignals().isEmpty());
        assertFalse(r.joint(UUID.randomUUID(), 0, 1).accepted());
        r.speed(100, 20);
        assertEquals(490, r.position());
        r.speed(101, 20);
        assertEquals(491, r.position());
    }
}
