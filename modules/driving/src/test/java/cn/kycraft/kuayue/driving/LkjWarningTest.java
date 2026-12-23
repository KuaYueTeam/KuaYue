package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.LkjRouteView.OperatingState.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.card.DutyCard;
import cn.kycraft.kuayue.driving.data.LkjData;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

class LkjWarningTest {
    private static LkjRouteView route(LkjRouteView.OperatingState operatingState) {
        return new LkjRouteView(true, operatingState == AUTHORIZED, operatingState == SHUNTING, true,
                "MONITORING", "", "", 10, 1000, 0, 3, List.of(), 0, 80, operatingState);
    }

    private static final LkjCurve.Point FIXED = new LkjCurve.Point(0, 80, LkjCurve.Source.LINE, "line", 0);

    private static LkjWarning warning(int speed, long tick, boolean special) {
        return LkjWarning.at(route(AUTHORIZED), FIXED, speed, special, tick);
    }

    @Test
    void warningsSwitchAtTheHeadOnlyAndRulerRemainsDuringTheDarkHalfCycle() {
        assertEquals(LkjWarning.GRAY, warning(74, 0, false).color());
        assertFalse(warning(74, 0, false).magnify());
        assertEquals(LkjWarning.YELLOW, warning(75, 15, false).color());
        assertEquals(5, warning(75, 15, false).margin());
        assertEquals(3, warning(77, 15, false).margin());
        for (int i = 0; i < 40; i++) {
            var atCutoff = warning(78, i, false);
            assertEquals(i % 20 < 10 ? LkjWarning.YELLOW : 0, atCutoff.color());
            assertTrue(atCutoff.magnify());
            assertEquals(2, atCutoff.margin());
        }
        assertTrue(warning(81, 0, false).margin() <= 0);
        assertFalse(warning(65, 0, false).magnify());
        assertFalse(warning(76, 0, true).magnify());
        assertEquals(3, warning(77, 0, true).warningRange());
        assertEquals(0, warning(78, 15, true).color());
        assertEquals(warning(75, 0, false), LkjWarning.at(route(UNAUTHORIZED), FIXED, 75, false, 0));
        for (var mode : List.of(DEGRADED, SHUNTING, UNBOUND))
            assertEquals(LkjWarning.NONE, LkjWarning.at(route(mode), FIXED, 80, false, 0));
        assertEquals(LkjWarning.NONE, LkjWarning.at(route(AUTHORIZED), FIXED, -1, false, 0));
        for (var point : List.of(new LkjCurve.Point(0, 80, LkjCurve.Source.TARGET, "stop", 120),
                new LkjCurve.Point(0, 0, LkjCurve.Source.TARGET, "stop", 0)))
            assertFalse(LkjWarning.at(route(AUTHORIZED), point, 80, false, 0).magnify());
    }

    @Test
    void platformBandsStaySeparateFromBrakingStepsAndGaps() {
        var history = new LkjSpeedHistory();
        history.advance(80, 30, FIXED, false);
        history.advance(40, 45, null, false);
        history.advance(70, 45, new LkjCurve.Point(0, 90, LkjCurve.Source.LINE, "line", 0), false);
        var source = LkjDisplayData.View.of(new LkjState(), new LkjSession(), true, 75);
        var view = new LkjDisplayData.View(source.dashboard(), source.curve(), route(AUTHORIZED),
                source.maintenance(), history.view());
        var curve = LkjCurve.calculate(LkjCurveTest.vehicle(1),
                new LkjCurve.Route(0, 80, List.of(new LkjCurve.Target("ahead", 1000, 40, true)),
                        LkjVehicleData.BrakeMode.SERVICE, LkjCurveTest.CONTEXT));
        var plot = LkjSpeedPlot.project(view, curve, 0);
        assertEquals(LkjWarning.YELLOW, plot.warning().color());
        var past = plot.control().stream().filter(line -> line.left() < LkjPlotAxis.HEAD).toList();
        assertEquals(2, past.size());
        assertTrue(past.getLast().right() < past.getFirst().left());
        assertTrue(plot.actual().stream().anyMatch(l -> l.left() == l.right() && l.y() != l.endY()));
        assertTrue(plot.control().stream().anyMatch(l -> l.y() != l.endY()));
        assertTrue(plot.control().stream().filter(LkjSpeedPlot.Line::platform)
                .allMatch(l -> l.left() < l.right() && l.y() == l.endY()));
        assertTrue(plot.control().getLast().platform());
        assertNotEquals(plot.headY(), plot.control().getLast().y());
        for (var line : plot.control()) {
            assertTrue(line.left() >= LkjPlotAxis.LEFT && line.right() <= LkjPlotAxis.RIGHT);
            assertTrue(line.y() >= LkjSpeedPlot.TOP && line.y() <= LkjSpeedPlot.BOTTOM);
        }
        assertTrue(LkjSpeedPlot.project(source, curve, 0).actual().isEmpty());
    }

    @Test
    void specialGeometryMustMatchTheBindingIntervalAndPath() {
        UUID id = UUID.randomUUID(), station = UUID.randomUUID();
        var curve = new LkjData.Curve(UUID.randomUUID(), 100, 200, 400, true);
        var broad = new LkjData.Curve(UUID.randomUUID(), 300, 400, 401, false);
        var stock = new LkjData.Track(UUID.randomUUID(), UUID.randomUUID(), station, 3,
                "side", false, null, null, null, 500., 600., null, null, null, 450., 650., id);
        var route = new LkjData.Route(id, 1, "path", 1000, LkjData.Direction.FORWARD,
                station, station, List.of(), List.of(),
                List.of(new LkjData.SpeedLimit(100, 200, 80), new LkjData.SpeedLimit(300, 400, 80),
                        new LkjData.SpeedLimit(500, 600, 80), new LkjData.SpeedLimit(600, 900, 80)),
                List.of(), List.of(new LkjData.StationPoint(station, 150, 150)),
                List.of(), List.of(), List.of(curve, broad), List.of(), List.of(), List.of(),
                id, LkjData.LineDirection.DOWN, id, "path", List.of(stock));
        var data = new LkjData.LoadedData(UUID.randomUUID(),
                List.of(new LkjData.Station(station, 1, "S")), List.of(route));
        var runtime = new LkjRuntime(data);
        assertTrue(runtime.configure(1, 1, 10).accepted());
        assertTrue(runtime.start(0, 20).accepted());
        var notices = new LkjNotices(null);
        assertTrue(LkjSpeedRestriction.special(FIXED, runtime, notices));
        for (int tick = 1; tick <= 200; tick++) runtime.speed(tick, 20);
        assertFalse(LkjSpeedRestriction.special(FIXED, runtime, notices));
        for (int tick = 201; tick <= 400; tick++) runtime.speed(tick, 20);
        assertTrue(LkjSpeedRestriction.special(FIXED, runtime, notices));
        for (int tick = 401; tick <= 500; tick++) runtime.speed(tick, 20);
        assertFalse(LkjSpeedRestriction.special(FIXED, runtime, notices));
        assertFalse(LkjSpeedRestriction.specificRestriction(data, route, new LkjData.SpeedLimit(0, 1000, 80)));
        assertFalse(LkjSpeedRestriction.special(new LkjCurve.Point(0, 70, LkjCurve.Source.TARGET,
                "cab/side/exit", 50), runtime, notices));
        assertTrue(LkjSpeedRestriction.special(new LkjCurve.Point(0, 40, LkjCurve.Source.TARGET,
                "cab/side/exit", 0), runtime, notices));
    }

    @Test
    void temporaryNoticeMustBeActiveOccupiedAndBinding() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var runtime = rig.host.runtime();
        var r = runtime.data().routes().getFirst();
        var order = new DutyCard.Entry(r.lineId(), r.lineName(), LkjDutyTest.limit(11, "1.200", "1.300", 80));
        var duty = new DutyCard.Duty("36001", "000123", "1", 1, 1, LkjData.LineDirection.DOWN,
                true, false, "800", "12", "100");
        var notices = new LkjNotices(new DutyCard(UUID.randomUUID(), duty, List.of(order)));
        var time = LocalDateTime.of(2026, 3, 5, 12, 0);
        runtime.start(0, 20);
        runtime.notices(notices, true, time);
        assertFalse(LkjSpeedRestriction.special(FIXED, runtime, notices));
        for (int tick = 1; tick <= 120; tick++) runtime.speed(tick, 20);
        assertTrue(LkjSpeedRestriction.special(FIXED, runtime, notices));
        assertFalse(LkjSpeedRestriction.special(new LkjCurve.Point(0, 70, LkjCurve.Source.LINE, "line", 0),
                runtime, notices));
        assertTrue(notices.release(new LkjNotices.Release(notices.card().id(), List.of(0), "12", false)).accepted());
        runtime.notices(notices, true, time);
        assertFalse(LkjSpeedRestriction.special(FIXED, runtime, notices));
    }
}
