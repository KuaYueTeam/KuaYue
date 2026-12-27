package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import com.electronwill.nightconfig.core.CommentedConfig;
import cn.kycraft.kuayue.driving.data.LkjData;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

class LkjSpeedHistoryTest {
    private static LkjCurve.Point limit(int kph) {
        return new LkjCurve.Point(0, kph, LkjCurve.Source.LINE, "line", 0);
    }

    @Test
    void signalPassageAndMileageBreakUseActualForwardMotionOnce() {
        var runtime = LkjRuntimeTest.runtime(460, Double.NaN, true);
        var history = new LkjSpeedHistory();
        runtime.start(0, 20);
        var old = runtime.snapshot();
        assertEquals(40, old.nextSignal().at() - old.position());
        assertTrue(runtime.choose(LkjData.ChoiceKind.BRANCH, 7).accepted());
        for (int i = 1; i <= 93; i++) {
            runtime.speed(i, 20);
            history.sample(i, 20, runtime, true, limit(i <= 40 ? 80 : 90), false);
        }
        assertTrue(runtime.snapshot().kilometre() > 81);
        assertEquals(53, runtime.position() - old.nextSignal().at());
        assertEquals(93, history.view().distance());
        assertEquals(List.of(new LkjSpeedHistory.Run(0, 72, 80, true),
                new LkjSpeedHistory.Run(40, 72, 90, true)), history.view().runs());
        runtime.speed(94, -20);
        runtime.speed(95, -20);
        history.sample(95, -20, runtime, true, limit(50), false);
        assertEquals(552, runtime.position());
        assertEquals(93, history.view().distance());
        runtime.speed(96, 20);
        runtime.speed(97, 20);
        history.sample(97, 20, runtime, true, limit(40), false);
        assertEquals(94, history.view().distance());
        assertEquals(40, history.view().runs().getLast().control());
        assertEquals(80, history.view().runs().getFirst().control());
    }

    @Test
    void positionCorrectionAndRouteReselectionAreNotTravel() {
        var runtime = LkjCombinedSelectionTest.runtime(false, true, 490);
        var history = new LkjSpeedHistory();
        assertTrue(runtime.choose(LkjData.ChoiceKind.SIDING, 3).accepted());
        assertTrue(runtime.joint(UUID.randomUUID(), 0, 1).accepted());
        history.sample(0, 0, runtime, true, limit(80), false);
        assertEquals(505, runtime.position());
        assertEquals(LkjSpeedHistory.EMPTY, history.view());
        runtime.speed(1, 20);
        history.sample(1, 20, runtime, true, limit(90), false);
        assertEquals(.5, history.view().distance());
        runtime.speed(2, -20);
        history.sample(2, -20, runtime, true, limit(40), false);
        assertEquals(.5, history.view().distance());
        assertEquals(90, history.view().runs().getFirst().control());
    }

    @Test
    void degradedTravelUsesBothDirectionsAndSkipsMissingSamples() {
        var history = new LkjSpeedHistory();
        history.sample(0, 20, null, false, null, false);
        assertTrue(history.view().runs().isEmpty());
        for (int i = 1; i <= 100; i++) history.sample(i, 20, null, false, null, false);
        assertEquals(100, history.view().distance());
        for (int i = 101; i <= 201; i++) history.sample(i, -20, null, false, null, false);
        assertEquals(200, history.view().distance());
        history.sample(800, 0, null, false, null, false);
        assertEquals(200, history.view().distance());
        assertEquals(List.of(new LkjSpeedHistory.Run(0, 72, -1, false)), history.view().runs());
    }

    @Test
    void subPixelTravelIsCarriedAcrossChangesAndReprojectsAtANewScale() {
        var config = CommentedConfig.inMemory();
        config.set("previewDistanceMeters", 5610D);
        LkjConfigTest.load(config);
        try {
            var history = new LkjSpeedHistory();
            history.advance(93, 50, limit(90), false);
            assertEquals(9, LkjPlotAxis.HEAD - LkjPlotAxis.historyX(history.view().distance(), 0));
            history.advance(6, 55, limit(90), false);
            assertEquals(9, LkjPlotAxis.HEAD - LkjPlotAxis.historyX(history.view().distance(), 0));
            history.advance(1, 60, limit(90), false);
            assertEquals(10, LkjPlotAxis.HEAD - LkjPlotAxis.historyX(history.view().distance(), 0));
            config.set("previewDistanceMeters", 2805D);
            LkjConfig.SPEC.afterReload();
            assertEquals(20, LkjPlotAxis.HEAD - LkjPlotAxis.historyX(history.view().distance(), 0));
        } finally {
            LkjConfig.SPEC.acceptConfig(null);
        }
    }

    @Test
    void hostCollectsBeforeAnyoneOpensTheDisplayAndResetsOnNewDeparture() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(20);
        for (int i = 0; i < 50; i++) rig.cycle(20);
        var history = rig.host.memory().history.view();
        assertEquals(50, history.distance());
        assertEquals(72, history.runs().getLast().actual());
        assertEquals(100, history.runs().getLast().control());
        var first = new ArrayList<LkjSpeedHistory.View>();
        var second = new ArrayList<LkjSpeedHistory.View>();
        rig.displayA.subscribe(LkjHostEvents.HISTORY, rig.host.id(), m -> first.add(m.payload().view()));
        rig.displayB.subscribe(LkjHostEvents.HISTORY, rig.host.id(), m -> second.add(m.payload().view()));
        rig.security.dispatch(rig.location, rig.tick);
        assertEquals(history, first.getLast());
        assertEquals(first, second);
        rig.cycle(20);
        assertEquals(51, first.getLast().distance());
        assertEquals(first, second);
        var restored = new LkjMonitorHost(rig.host.id(), rig.host.save());
        assertEquals(first.getLast(), restored.memory().history.view());
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(20);
        assertFalse(rig.results.getLast().accepted());
        assertEquals(52, first.getLast().distance());
        rig.cycle(0);
        rig.request(rig.displayA, LkjHostEvents.Action.ENTER_SHUNTING, List.of(), 0);
        rig.cycle(0);
        rig.request(rig.displayA, LkjHostEvents.Action.EXIT_SHUNTING, List.of(), 0);
        rig.cycle(0);
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted());
        assertEquals(LkjSpeedHistory.EMPTY, first.getLast());
        assertEquals(first, second);
    }
}
