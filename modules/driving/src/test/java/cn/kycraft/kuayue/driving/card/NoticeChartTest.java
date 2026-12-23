package cn.kycraft.kuayue.driving.card;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.data.LkjData.Mileage;
import cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient;
import cn.kycraft.kuayue.driving.survey.NoticeSurvey;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

class NoticeChartTest {
    private static LkjData.Route route(LkjData.Direction dir, Mileage... mileage) {
        double length = mileage[mileage.length - 1].to();
        return new LkjData.Route(
                UUID.randomUUID(),
                12,
                "清河线",
                length,
                dir,
                UUID.randomUUID(),
                UUID.randomUUID(),
                List.of(mileage),
                List.of(),
                List.of(new LkjData.SpeedLimit(0, length, 120)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }

    @Test
    void calibrationBelongsToNewLabelAndDoesNotInventARepeatAtTheOldEnd() {
        var route =
                route(
                        LkjData.Direction.FORWARD,
                        new Mileage(0, 4000, 10, 1),
                        new Mileage(4000, 8000, 13, 1));
        assertEquals(List.of(3000d, 4000d), route.positionsAt(13));
        assertEquals(List.of(5000d), route.positionsAt(14));
        assertEquals("A", IckglNotice.Point.at(route, 4000).sequence());
        assertFalse(IckglNotice.Point.at(route, 5000).longChain());
        assertEquals(List.of(8000d), route.positionsAt(17));
        assertTrue(new IckglNotice.Point(new BigDecimal("14"), true, "").resolve(route).isEmpty());
    }

    @Test
    void decreasingMileageReverseTravelAndMultipleRepeatsKeepSurveyOrder() {
        var route =
                route(
                        LkjData.Direction.REVERSE,
                        new Mileage(0, 2000, 10, -1),
                        new Mileage(2000, 4000, 10, -1),
                        new Mileage(4000, 6000, 10, -1));
        assertEquals("B", IckglNotice.Point.at(route, 5250).sequence());
        assertEquals(
                3250,
                new IckglNotice.Point(new BigDecimal("8.750"), true, "")
                        .resolve(route)
                        .orElseThrow());
        assertEquals(
                5250,
                new IckglNotice.Point(new BigDecimal("8.750"), true, "2")
                        .resolve(route)
                        .orElseThrow());
        for (int m = 0; m <= 6000; m += 125)
            assertEquals(m, IckglNotice.Point.at(route, m).resolve(route).orElseThrow());
        var axis = new NoticeChart.Axis(route, false);
        assertEquals(6000, axis.position(0, true));
        assertEquals(0, axis.position(NoticeChart.WIDTH, true));
        assertEquals(0, new NoticeChart.Axis(route, true).position(0, true));
    }

    @Test
    void shortChainJumpsWithoutAddingFictitiousLength() {
        var route =
                route(
                        LkjData.Direction.FORWARD,
                        new Mileage(0, 2000, 10, 1),
                        new Mileage(2000, 4000, 13, 1));
        assertTrue(route.positionsAt(12.25).isEmpty());
        var notice = new IckglSession().notices().getFirst().withRange(route, 1500, 2500);
        assertEquals(new BigDecimal("1.000"), notice.length());
        assertEquals(new BigDecimal("13.500"), notice.end().kilometre());
        assertFalse(notice.end().longChain());
    }

    @Test
    void snapWithinNinePixelsAndZoomAroundPointerWithoutDrift() {
        var route =
                route(
                        LkjData.Direction.FORWARD,
                        new Mileage(0, 4000, 10, 1),
                        new Mileage(4000, 8000, 13, 1));
        var axis = new NoticeChart.Axis(route, false);
        double x = axis.x(4000) + 8;
        double free = axis.position(x, false);
        assertEquals(4000, axis.position(x, true));
        assertNotEquals(4000, free);
        assertNotEquals(4000, axis.position(x + 2, true));
        axis.zoom(x, .25);
        assertEquals(free, axis.position(x, false), 1e-6);
        axis.pan(-10);
        assertEquals(0, axis.position(0, true));
        axis.zoom(0, Double.POSITIVE_INFINITY);
        assertEquals(8000, axis.position(NoticeChart.WIDTH, true));
    }

    @Test
    void twoClicksCreateOneCompleteRowAndEditsPreserveCommandMetadata() {
        var route =
                route(
                        LkjData.Direction.FORWARD,
                        new Mileage(0, 4000, 10, 1),
                        new Mileage(4000, 8000, 13, 1));
        var chart = new NoticeSurvey.Chart(route, List.of(), List.of(), List.of());
        var session = new IckglSession(new LkjWorkspaceClient(ignored -> fail()));
        assertThrows(IllegalArgumentException.class, () -> session.applyRange(-1, chart, 10, 10));
        assertTrue(session.notices().isEmpty());
        session.applyRange(-1, chart, 3500, 4500);
        var n = session.notices().getFirst();
        assertEquals(n.start().kilometre(), n.end().kilometre());
        assertFalse(n.start().longChain());
        assertTrue(n.end().longChain());
        assertEquals("A", n.end().sequence());
        assertEquals("13.500", n.start().display());
        assertEquals("13.500[A]", n.end().display());
        assertEquals(new BigDecimal("1.000"), n.length());
        assertEquals(0, n.line());
        assertEquals(IckglNotice.Direction.BOTH, n.direction());
        session.edit(0, 1, "732");
        session.edit(0, 2, "上行");
        assertEquals(n, IckglNotice.decode(n.encode()));
        session.edit(0, 16, "75");
        session.applyRange(0, chart, 4500, 4650);
        assertEquals(1, session.notices().size());
        var edited = session.notices().getFirst();
        assertEquals(732, edited.line());
        assertEquals(IckglNotice.Direction.UP, edited.direction());
        assertEquals(75, edited.passengerSpeed());
        assertEquals(n.begins(), edited.begins());
        assertEquals(n.command(), edited.command());
        assertEquals("A", edited.start().sequence());
    }

    @Test
    void fractionalSeamsRoundToAnExistingMetreOnTheCorrectSide() {
        var r =
                route(
                        LkjData.Direction.FORWARD,
                        new Mileage(0, 500.75, 8, 1),
                        new Mileage(500.75, 1500, 8.1001, 1));
        var before = IckglNotice.Point.at(r, 500.70);
        var after = IckglNotice.Point.at(r, 500.75);
        assertEquals("8.500", before.display());
        assertEquals("8.101[A]", after.display());
        assertTrue(before.resolve(r).orElseThrow() < 500.75);
        assertTrue(after.resolve(r).orElseThrow() >= 500.75);
    }

    @Test
    void adjacentCalibrationsWithTheSameLabelDoNotCreateARepeat() {
        var r =
                route(
                        LkjData.Direction.REVERSE,
                        new Mileage(0, 500, 8, 1),
                        new Mileage(500, 1000, 8.5, 1));
        assertEquals(List.of(500d), r.positionsAt(8.5));
        assertEquals("8.500", IckglNotice.Point.at(r, 500).display());
    }

    @Test
    void planUsesSurveyedLengthsAndAllowsLooseClicksAroundTheSelectedTrack() {
        var route = route(LkjData.Direction.FORWARD, new Mileage(0, 160, 10, 1));
        var chart =
                new NoticeSurvey.Chart(
                        route,
                        List.of(),
                        List.of(
                                new NoticeSurvey.Point(0, 0, 0),
                                new NoticeSurvey.Point(80, 70, 10),
                                new NoticeSurvey.Point(160, 140, 0)),
                        List.of());
        var plan = new SurveyPlan(chart, 0, 160);
        var point = plan.at(40);
        assertEquals(40, plan.nearest(point.x(), point.y()), 1e-8);
        assertEquals(40, plan.nearest(point.x(), point.y() + 10), 1);
        assertTrue(Double.isNaN(plan.nearest(point.x(), point.y() + 50)));
        var reverse = new SurveyPlan(chart, 130, 40);
        assertTrue(reverse.at(130).x() < reverse.at(40).x());
        assertEquals(80, reverse.nearest(reverse.at(80).x(), reverse.at(80).y()), 1e-6);
    }
}
