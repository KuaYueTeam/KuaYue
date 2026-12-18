package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjRouteProjectionTest {
    @Test
    void signalStationBoundaryNeutralAndEngineeringStripsShareCorrectedAxis() {
        UUID host = UUID.randomUUID(), display = UUID.randomUUID(), signal = UUID.randomUUID();
        var sig = new LkjRuntime.SignalView(signal, "S12", LkjData.SignalKind.BLOCK, 1500, 42.5);
        var marks =
                List.of(
                        new LkjRuntime.Mark(
                                "station", UUID.randomUUID(), "本站", 1300, 1300, null, false),
                        new LkjRuntime.Mark(
                                "boundary", UUID.randomUUID(), "站界", 1100, 1100, null, false),
                        new LkjRuntime.Mark(
                                "neutral_marker", UUID.randomUUID(), "分相", 1400, 1400, null, true),
                        new LkjRuntime.Mark(
                                "grade", UUID.randomUUID(), "坡度", 900, 1600, -8d, false),
                        new LkjRuntime.Mark(
                                "bridge", UUID.randomUUID(), "桥", 1200, 1250, null, false));
        var runtime =
                new LkjRuntime.Snapshot(
                        true,
                        1000,
                        0,
                        42,
                        sig,
                        0,
                        0,
                        List.of(),
                        List.of(sig),
                        marks,
                        300,
                        List.of());
        var state =
                new LkjHostEvents.State(
                        host,
                        display,
                        false,
                        true,
                        true,
                        1,
                        0,
                        LkjMonitorHost.Status.MONITORING,
                        runtime);
        var view = LkjRouteProjection.of(state, display);
        assertEquals(300, view.trainLengthMeters());
        assertEquals(
                view.trainLengthMeters(),
                LkjRouteProjection.of(state, UUID.randomUUID()).trainLengthMeters());
        assertEquals(500, view.signalDistance());
        assertTrue(view.authority());
        assertEquals(6, view.features().size());
        assertTrue(
                view.features().stream()
                        .anyMatch(f -> f.kind() == LkjRouteView.Kind.BOUNDARY && f.from() == 100));
        assertTrue(
                view.features().stream()
                        .anyMatch(f -> f.kind() == LkjRouteView.Kind.STATION && f.from() == 300));
        assertTrue(
                view.features().stream()
                        .anyMatch(
                                f ->
                                        f.kind() == LkjRouteView.Kind.NEUTRAL_MARKER
                                                && f.label().contains("范围未编制")));
        var shifted =
                new LkjRuntime.Snapshot(
                        true,
                        1025,
                        25,
                        42.025,
                        sig,
                        0,
                        0,
                        List.of(),
                        List.of(sig),
                        marks,
                        300,
                        List.of());
        var after =
                LkjRouteProjection.of(
                        new LkjHostEvents.State(
                                host,
                                display,
                                false,
                                true,
                                true,
                                1,
                                0,
                                LkjMonitorHost.Status.MONITORING,
                                shifted),
                        display);
        for (int i = 0; i < view.features().size(); i++)
            assertEquals(view.features().get(i).from() - 25, after.features().get(i).from());
        assertFalse(LkjRouteProjection.of(state, UUID.randomUUID()).authority());
        assertEquals(LkjPlotAxis.train(view), LkjPlotAxis.train(after));
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            var corrected = after.withCorrection(1);
            corrected.write(buffer);
            assertEquals(corrected, LkjRouteView.read(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void initializedLengthSharesAxisAndUnpositionedViewsNeverInventPosition() {
        var view = view(true, 300);
        var span = LkjPlotAxis.train(view).orElseThrow();
        assertEquals(LkjPlotAxis.x(0), span.head());
        assertEquals(LkjPlotAxis.x(-300), span.bodyStart());
        assertTrue(span.tailVisible());
        assertEquals(84, span.head() - span.bodyStart());
        var longTrain = LkjPlotAxis.train(view(true, 1200)).orElseThrow();
        assertEquals(LkjPlotAxis.LEFT, longTrain.bodyStart());
        assertFalse(longTrain.tailVisible());
        assertEquals(LkjPlotAxis.HEAD, longTrain.head());
        assertTrue(LkjPlotAxis.train(view(false, 300)).isEmpty());
        assertTrue(LkjPlotAxis.train(view(true, Double.NaN)).isEmpty());
        assertTrue(LkjPlotAxis.train(view(true, 0)).isEmpty());
        assertTrue(LkjPlotAxis.train(LkjRouteView.empty()).isEmpty());
    }

    @Test
    void displayUsesPreparedRecordsWithoutRecomputingRadiusOrMergingManualRows() {
        var records = List.of(curve("左曲线", 0, 400, 100), curve("左曲线", 400, 500, 300));
        var original = curveView(0, true, records);
        assertEquals(List.of(100d, 300d), original.features().stream()
                .map(LkjRouteView.Feature::value).toList());
        double origin = 410 + LkjPlotAxis.behindMeters();
        var shifted = curveView(origin, true, records);
        assertEquals(1, shifted.features().size());
        assertEquals(300, shifted.features().getFirst().value());
        assertEquals(400 - origin, shifted.features().getFirst().from());
        assertEquals(500 - origin, shifted.features().getFirst().to());
        assertTrue(curveView(origin, false, records).features().isEmpty());
    }

    private static LkjRuntime.Mark curve(String name, double from, double to, double radius) {
        return new LkjRuntime.Mark("curve", UUID.randomUUID(), name, from, to, radius, false);
    }

    private static LkjRouteView curveView(double origin, boolean positioned, List<LkjRuntime.Mark> samples) {
        var host = UUID.randomUUID();
        var display = UUID.randomUUID();
        var snapshot = new LkjRuntime.Snapshot(positioned, origin, 0, 42, null, 0, 0,
                List.of(), List.of(), List.of(), 300, List.of());
        var state = new LkjHostEvents.State(host, display, false, true, true,
                1, 0, LkjMonitorHost.Status.MONITORING, snapshot);
        return LkjRouteProjection.of(state, display, new LkjHostEvents.Layers(host, List.of(), samples));
    }

    private static LkjRouteView view(boolean positioned, double length) {
        var runtime =
                new LkjRuntime.Snapshot(
                        positioned,
                        1000,
                        0,
                        42,
                        null,
                        0,
                        0,
                        List.of(),
                        List.of(),
                        List.of(),
                        length,
                        List.of());
        return LkjRouteProjection.of(
                new LkjHostEvents.State(
                        UUID.randomUUID(),
                        null,
                        false,
                        true,
                        true,
                        1,
                        -1,
                        LkjMonitorHost.Status.MONITORING,
                        runtime),
                UUID.randomUUID());
    }
}
