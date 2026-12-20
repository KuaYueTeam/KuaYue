package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;

import org.junit.jupiter.api.Test;

import java.util.*;

/** Independent game-rule fixtures: one installed package, with a branch selected before B. */
class LkjCorrectionBoundaryTest {
    private static final UUID STATION = UUID.randomUUID(),
            OLD = UUID.randomUUID(),
            DEFAULT = UUID.randomUUID(),
            SELECTED = UUID.randomUUID(),
            A = UUID.randomUUID(),
            B = UUID.randomUUID(),
            NEXT = UUID.randomUUID(),
            CONNECTION = UUID.randomUUID(),
            DEFAULT_CHOICE = UUID.randomUUID(),
            SELECTED_CHOICE = UUID.randomUUID();

    private static LkjData.Signal signal(UUID id, double at, LkjData.Direction direction) {
        return new LkjData.Signal(id, id.toString(), LkjData.SignalKind.BLOCK, direction, at, null);
    }

    private static LkjData.Correction correction(
            UUID signal, double at, LkjData.Direction direction, boolean automatic) {
        return new LkjData.Correction(UUID.randomUUID(), signal, at, direction, automatic);
    }

    private static LkjData.Correction oldB(double at) {
        return correction(B, at, LkjData.Direction.FORWARD, true);
    }

    private static LkjData.Correction newB(double axis, LkjData.Direction direction) {
        return correction(B, 1200 + (axis - 500) * direction.sign(), direction, true);
    }

    private static LkjData.Route route(
            UUID id,
            int number,
            LkjData.Direction direction,
            double alignment,
            List<LkjData.Signal> signals,
            List<LkjData.Correction> corrections,
            List<LkjData.Connection> connections) {
        return new LkjData.Route(
                id,
                number,
                "game route " + number,
                2000,
                direction,
                STATION,
                STATION,
                List.of(new LkjData.Mileage(0, 2000, 0, 1)),
                List.of(),
                List.of(new LkjData.SpeedLimit(0, 2000, 100)),
                signals,
                List.of(new LkjData.StationPoint(STATION, alignment, alignment)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                corrections,
                connections);
    }

    private static LkjRuntime branch(
            LkjData.Direction targetDirection,
            List<LkjData.Correction> oldCorrections,
            List<LkjData.Correction> newCorrections) {
        var connection =
                new LkjData.Connection(
                        CONNECTION,
                        A,
                        B,
                        LkjData.ChoiceKind.BRANCH,
                        DEFAULT_CHOICE,
                        List.of(
                                new LkjData.Choice(
                                        DEFAULT_CHOICE, 0, "default", DEFAULT, 1200,
                                        LkjData.Direction.FORWARD),
                                new LkjData.Choice(
                                        SELECTED_CHOICE, 7, "selected", SELECTED, 1200,
                                        targetDirection)));
        var old =
                route(
                        OLD, 1, LkjData.Direction.FORWARD, 490,
                        List.of(
                                signal(A, 100, LkjData.Direction.FORWARD),
                                signal(B, 500, LkjData.Direction.FORWARD)),
                        oldCorrections, List.of(connection));
        var defaultRoute =
                route(
                        DEFAULT, 2, LkjData.Direction.FORWARD, 1200,
                        List.of(signal(B, 1200, LkjData.Direction.FORWARD)),
                        List.of(newB(520, LkjData.Direction.FORWARD)), List.of());
        var selected =
                route(
                        SELECTED, 3, targetDirection, 1200,
                        List.of(
                                signal(B, 1200, targetDirection),
                                signal(NEXT, 1200 + 300 * targetDirection.sign(), targetDirection)),
                        newCorrections, List.of());
        var runtime =
                new LkjRuntime(
                        new LkjData.LoadedData(
                                UUID.randomUUID(),
                                List.of(new LkjData.Station(STATION, 1, "station")),
                                List.of(old, defaultRoute, selected)));
        assertTrue(runtime.configure(1, 1, 100).accepted());
        assertTrue(runtime.start(0, 0).accepted());
        assertEquals(DEFAULT, runtime.pieces().get(1).routeId());
        assertTrue(runtime.choose(LkjData.ChoiceKind.BRANCH, 7).accepted());
        assertEquals(SELECTED, runtime.pieces().get(1).routeId());
        return runtime;
    }

    private static LkjRuntime.Result correct(LkjRuntime runtime, boolean automatic, long tick) {
        return automatic ? runtime.joint(UUID.randomUUID(), tick, 1) : runtime.manual(tick, 0);
    }

    @Test
    void selectedBoundaryRecordWorksBeforeAtAndAfterBInEitherTargetDirection() {
        for (var direction : LkjData.Direction.values())
            for (boolean automatic : new boolean[] {true, false})
                for (double historical : new double[] {490, 500, 510}) {
                    var runtime = branch(direction, List.of(oldB(500)), List.of(newB(500, direction)));
                    runtime.speed(1, (historical - 490) * 40);
                    assertEquals(historical, runtime.position());
                    assertTrue(correct(runtime, automatic, 1).accepted());
                    assertEquals(500, runtime.position());
                }
    }

    @Test
    void selectedBUsesItsOwnCalibrationEvenWhenOldAndNewCoordinatesDiffer() {
        for (var direction : LkjData.Direction.values())
            for (boolean automatic : new boolean[] {true, false})
                for (double oldAxis : new double[] {480, 500, 520})
                    for (double selectedAxis : new double[] {495, 500, 505}) {
                        var runtime =
                                branch(direction, List.of(oldB(oldAxis)),
                                        List.of(newB(selectedAxis, direction)));
                        assertTrue(correct(runtime, automatic, 0).accepted());
                        assertEquals(selectedAxis, runtime.position());
                    }
    }

    @Test
    void missingSelectedBDoesNotFallBackToOldB() {
        for (var direction : LkjData.Direction.values())
            for (boolean automatic : new boolean[] {true, false})
                for (double oldAxis : new double[] {480, 500}) {
                    var runtime = branch(direction, List.of(oldB(oldAxis)), List.of());
                    var result = correct(runtime, automatic, 0);
                    assertFalse(result.accepted());
                    assertEquals("校正条件不符", result.reason());
                    assertEquals(490, runtime.position());
                }
    }

    @Test
    void selectedBCanBeUsedWhenOldRouteHasNoCorrection() {
        for (var direction : LkjData.Direction.values())
            for (boolean automatic : new boolean[] {true, false}) {
                var runtime = branch(direction, List.of(), List.of(newB(505, direction)));
                assertTrue(correct(runtime, automatic, 0).accepted());
                assertEquals(505, runtime.position());
            }
    }

    @Test
    void automaticFlagAndRouteDirectionStillFilterTheSelectedRecordWithoutFallback() {
        for (var direction : LkjData.Direction.values()) {
            var manualOnly = correction(B, 1200, direction, false);
            var runtime = branch(direction, List.of(oldB(500)), List.of(manualOnly));
            assertFalse(correct(runtime, true, 0).accepted());
            assertEquals(490, runtime.position());
            assertTrue(correct(runtime, false, 0).accepted());
            assertEquals(500, runtime.position());
            var opposite =
                    direction == LkjData.Direction.FORWARD
                            ? LkjData.Direction.REVERSE : LkjData.Direction.FORWARD;
            for (boolean automatic : new boolean[] {true, false}) {
                var wrongDirection =
                        branch(direction, List.of(oldB(500)),
                                List.of(correction(B, 1200, opposite, true)));
                assertFalse(correct(wrongDirection, automatic, 0).accepted());
                assertEquals(490, wrongDirection.position());
            }
        }
    }

    @Test
    void selectedWindowAndManualDirectionRemainEffective() {
        for (var direction : LkjData.Direction.values()) {
            var runtime = branch(direction, List.of(oldB(500)), List.of(newB(550, direction)));
            assertFalse(correct(runtime, true, 0).accepted());
            runtime.windows(50, 30);
            assertFalse(correct(runtime, false, 0).accepted());
            assertEquals(490, runtime.position());
            runtime.windows(50, 300);
            assertFalse(runtime.manual(0, -1).accepted());
            assertTrue(runtime.manual(0, 1).accepted());
            assertEquals(550, runtime.position());
        }
    }

    @Test
    void unrelatedOldSegmentCorrectionKeepsItsOriginalEligibility() {
        for (boolean automatic : new boolean[] {true, false}) {
            var runtime =
                    branch(LkjData.Direction.FORWARD,
                            List.of(correction(A, 480, LkjData.Direction.FORWARD, true), oldB(500)),
                            List.of());
            assertTrue(correct(runtime, automatic, 0).accepted());
            assertEquals(480, runtime.position());
        }
    }

    @Test
    void genuinelyDifferentTargetsRemainAmbiguousAcrossTheSplice() {
        for (boolean automatic : new boolean[] {true, false}) {
            var runtime =
                    branch(LkjData.Direction.FORWARD,
                            List.of(correction(A, 480, LkjData.Direction.FORWARD, true), oldB(500)),
                            List.of(newB(505, LkjData.Direction.FORWARD)));
            assertEquals("校正目标不唯一", correct(runtime, automatic, 0).reason());
            assertEquals(490, runtime.position());
        }
    }

    @Test
    void distinctSelectedRecordsAreNotDeduplicatedByEqualError() {
        for (boolean automatic : new boolean[] {true, false}) {
            var runtime =
                    branch(LkjData.Direction.FORWARD, List.of(oldB(500)),
                            List.of(newB(500, LkjData.Direction.FORWARD),
                                    newB(500, LkjData.Direction.FORWARD)));
            assertEquals("校正目标不唯一", correct(runtime, automatic, 0).reason());
            assertEquals(490, runtime.position());
        }
    }

    @Test
    void singleRouteFinalEndpointRemainsCorrectable() {
        for (boolean automatic : new boolean[] {true, false}) {
            var route =
                    route(OLD, 1, LkjData.Direction.FORWARD, 1990,
                            List.of(signal(B, 2000, LkjData.Direction.FORWARD)),
                            List.of(oldB(2000)), List.of());
            var runtime =
                    new LkjRuntime(new LkjData.LoadedData(UUID.randomUUID(),
                            List.of(new LkjData.Station(STATION, 1, "station")), List.of(route)));
            assertTrue(runtime.configure(1, 1, 100).accepted());
            assertTrue(runtime.start(0, 0).accepted());
            assertTrue(correct(runtime, automatic, 0).accepted());
            assertEquals(2000, runtime.position());
        }
    }

    @Test
    void delayedBoundaryCorrectionPreservesTravelAfterTheEvent() {
        var runtime =
                branch(LkjData.Direction.REVERSE, List.of(oldB(480)),
                        List.of(newB(505, LkjData.Direction.REVERSE)));
        runtime.speed(1, 800);
        assertEquals(510, runtime.position());
        assertTrue(correct(runtime, true, 0).accepted());
        assertEquals(525, runtime.position());
        assertEquals(20, runtime.distanceTravelled());
    }
}
