package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.data.LkjData;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class LkjCombinedSelectionTest {
    static final UUID OLD = UUID.randomUUID(), MAIN = UUID.randomUUID(), BRANCH = UUID.randomUUID(),
            SIDING = UUID.randomUUID(), BOTH = UUID.randomUUID(), STATION = UUID.randomUUID(),
            A = UUID.randomUUID(), B = UUID.randomUUID(), N = UUID.randomUUID(),
            BC = UUID.randomUUID(), SC = UUID.randomUUID(), B1 = UUID.randomUUID(), B7 = UUID.randomUUID(),
            S1 = UUID.randomUUID(), S3 = UUID.randomUUID(), LATER = UUID.randomUUID();

    private static LkjData.Signal signal(UUID id, String name, double at) {
        return new LkjData.Signal(id, name, LkjData.SignalKind.BLOCK, LkjData.Direction.FORWARD, at, null);
    }

    private static LkjData.Route route(UUID id, int number, double alignment,
            List<LkjData.Signal> signals, List<LkjData.Connection> connections) {
        return new LkjData.Route(id, number, "route" + number, 1000, LkjData.Direction.FORWARD,
                STATION, STATION, List.of(new LkjData.Mileage(0, 1000, number, 1)),
                List.of(new LkjData.Grade(0, 1000, id.equals(OLD) ? 10 : -20)),
                id.equals(OLD) ? List.of(new LkjData.SpeedLimit(0, 450, 100),
                        new LkjData.SpeedLimit(450, 500, 35), new LkjData.SpeedLimit(500, 1000, 100))
                        : List.of(new LkjData.SpeedLimit(0, 1000, 100)),
                signals, List.of(new LkjData.StationPoint(STATION, 100, alignment)),
                List.of(), List.of(), List.of(), List.of(),
                List.of(new LkjData.Correction(UUID.randomUUID(), B, id.equals(OLD) ? 500 : 0,
                        LkjData.Direction.FORWARD, true)), connections);
    }

    static LkjRuntime runtime(boolean reversed, boolean allowBoth, double alignment) {
        var branch = new LkjData.Connection(BC, A, B, LkjData.ChoiceKind.BRANCH, B1, List.of(
                new LkjData.Choice(B1, 1, "main", MAIN, 0, LkjData.Direction.FORWARD),
                new LkjData.Choice(B7, 7, "branch", BRANCH, 0, LkjData.Direction.FORWARD)));
        var siding = new LkjData.Connection(SC, A, B, LkjData.ChoiceKind.SIDING, S1, List.of(
                new LkjData.Choice(S1, 1, "main", MAIN, 0, LkjData.Direction.FORWARD),
                new LkjData.Choice(S3, 3, "siding", SIDING, 0, LkjData.Direction.FORWARD)));
        var combinations = new ArrayList<>(List.of(
                new LkjData.CombinedChoice(B, B1, S1, MAIN, 0, LkjData.Direction.FORWARD),
                new LkjData.CombinedChoice(B, B7, S1, BRANCH, 0, LkjData.Direction.FORWARD),
                new LkjData.CombinedChoice(B, B1, S3, SIDING, 0, LkjData.Direction.FORWARD)));
        if (allowBoth) combinations.add(new LkjData.CombinedChoice(B, B7, S3, BOTH, 0, LkjData.Direction.FORWARD));
        var old = route(OLD, 1, alignment, List.of(signal(A, "A", 100), signal(B, "B", 500)),
                reversed ? List.of(siding, branch) : List.of(branch, siding)).withCombinations(combinations);
        var targets = new ArrayList<LkjData.Route>();
        targets.add(old);
        int number = 2;
        for (var id : List.of(MAIN, BRANCH, SIDING, BOTH)) {
            var later = new LkjData.Connection(LATER, B, N, LkjData.ChoiceKind.BRANCH, B7,
                    List.of(new LkjData.Choice(B7, 7, "continuation", id, 400, LkjData.Direction.FORWARD)));
            targets.add(route(id, number++, 0, List.of(signal(B, "B", 0), signal(N, "N", 400)), List.of(later)));
        }
        var runtime = new LkjRuntime(new LkjData.LoadedData(UUID.randomUUID(),
                List.of(new LkjData.Station(STATION, 1, "station")), targets));
        assertTrue(runtime.configure(1, 1, 100).accepted());
        assertTrue(runtime.start(0, 0).accepted());
        return runtime;
    }

    @Test
    void bothSelectionsDetermineTheTargetIndependentlyOfConnectionOrder() {
        for (boolean reversed : List.of(false, true)) {
            var runtime = runtime(reversed, true, 200);
            assertTrue(runtime.choose(LkjData.ChoiceKind.BRANCH, 7).accepted());
            assertEquals(BRANCH, runtime.pieces().get(1).routeId());
            assertTrue(runtime.choose(LkjData.ChoiceKind.SIDING, 3).accepted());
            assertEquals(BOTH, runtime.pieces().get(1).routeId());
            assertEquals(B7, runtime.choices().get(BC));
            assertEquals(S3, runtime.choices().get(SC));
            assertTrue(runtime.choose(LkjData.ChoiceKind.BRANCH, 1).accepted());
            assertEquals(SIDING, runtime.pieces().get(1).routeId());
            assertEquals(S3, runtime.choices().get(SC));
            assertTrue(runtime.choose(Map.of(BC, 7, SC, 1)).accepted());
            assertEquals(BRANCH, runtime.pieces().get(1).routeId());
        }
    }

    @Test
    void invalidNumberAndMissingCombinationNeverApplyAPartialSelection() {
        var runtime = runtime(false, false, 200);
        assertTrue(runtime.choose(LkjData.ChoiceKind.BRANCH, 7).accepted());
        var choices = runtime.choices();
        var pieces = runtime.pieces();
        assertFalse(runtime.choose(Map.of(SC, 3, BC, 99)).accepted());
        assertEquals(choices, runtime.choices());
        assertEquals(pieces, runtime.pieces());
        assertFalse(runtime.choose(Map.of(SC, 3, BC, 7)).accepted());
        assertEquals(choices, runtime.choices());
        assertEquals(pieces, runtime.pieces());
        assertTrue(runtime.choose(Map.of(SC, 3, BC, 1)).accepted(), "Both changes form one valid transition");
        assertEquals(SIDING, runtime.pieces().get(1).routeId());
    }

    @Test
    void combinationKeepsSpatialSplitNewBoundaryCorrectionAndOldTailRestriction() {
        var runtime = runtime(true, true, 490);
        assertTrue(runtime.choose(Map.of(SC, 3, BC, 7)).accepted());
        assertEquals(OLD, runtime.pieces().getFirst().routeId());
        assertEquals(500, runtime.pieces().getFirst().end());
        assertEquals(BOTH, runtime.pieces().get(1).routeId());
        assertEquals(490, runtime.position());
        assertEquals(0, runtime.distanceTravelled());
        assertTrue(runtime.joint(UUID.randomUUID(), 0, 1).accepted());
        assertEquals(500, runtime.position(), "New B record at target-local 0 owns the boundary correction");
        var before = runtime.pieces();
        runtime.speed(1, 20); // +0.5 m from the stationary sample
        for (int i = 2; i <= 100; i++) runtime.speed(i, 20);
        assertEquals(599.5, runtime.position());
        assertEquals(35, runtime.occupiedLimit());
        runtime.speed(101, 20);
        assertEquals(600.5, runtime.position());
        assertEquals(100, runtime.occupiedLimit());
        assertEquals(before, runtime.pieces(), "Crossing the split only advances position");
    }

    @Test
    void oldWindowRequestCannotSelectSameNumberAtTheNextConnection() {
        var runtime = runtime(false, true, 200);
        runtime.speed(1, 20);
        for (int i = 2; i <= 601; i++) runtime.speed(i, 20);
        assertEquals(800.5, runtime.position());
        assertTrue(runtime.permissions().stream().anyMatch(p -> p.connectionId().equals(LATER)));
        assertFalse(runtime.choose(Map.of(BC, 7)).accepted());
        assertTrue(runtime.choices().isEmpty());
        assertTrue(runtime.choose(Map.of(LATER, 7)).accepted());
    }

    @Test
    void sharedPanelCapturesWindowAndParsesBothFieldsBeforeSubmitting() {
        var runtime = runtime(false, true, 200);
        var panels = new LkjPanels();
        panels.openRoute(runtime.permissions());
        panels.key("3", 0);
        assertThrows(IllegalArgumentException.class, panels::routeSelection);
        assertTrue(runtime.choices().isEmpty());
        panels.key("down", 0);
        panels.key("7", 0);
        assertEquals(Map.of(SC, 3, BC, 7), panels.routeSelection());
    }
}
