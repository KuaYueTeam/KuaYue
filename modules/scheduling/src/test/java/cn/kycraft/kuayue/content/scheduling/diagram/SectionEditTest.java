package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainPlannerTest.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class SectionEditTest {
    private static Result book(int dwell) {
        // 2 km, 72 km/h, a=b=1. Through time at 乙 is exactly 10:00.
        var stops =
                List.of(
                        THROUGH.getFirst(),
                        new Stop(1, 0, new Interval(dwell), null),
                        THROUGH.getLast());
        var x = train("K1", 36000 - 110 * 72, stops);
        return TrainPlanner.plan(
                "图",
                line(),
                new Job("2026-12-31", RULES, List.of(x, train("K2", x.departure() + 60, THROUGH))));
    }

    private static SectionEdit atMiddle(Result r, boolean arrival) {
        return new SectionEdit(r, r.runs().getFirst(), arrival ? 0 : 1, arrival);
    }

    private static List<Call> replay(Result r, SectionEdit.Change change) {
        var after = TrainPlanner.plan(r.routes(), change.apply(r.job()));
        assertEquals(r.runs().getLast(), after.runs().getLast());
        assertEquals(change.run(), after.runs().getFirst());
        return after.runs().getFirst().calls();
    }

    @Test
    void arrivalEarlierMakesTwoMinuteStopWithoutRetimingNextInterval() {
        var r = book(0);
        var a = r.runs().getFirst().calls();
        var edit = atMiddle(r, true);
        var b = replay(r, edit.drag(-120, false));
        assertEquals(a.getFirst(), b.getFirst());
        assertEquals(9 * 3600 + 58 * 60, b.get(1).arrival());
        assertEquals(10 * 3600, b.get(1).departure());
        assertEquals(a.getLast(), b.getLast());
        assertSame(r.runs().getFirst(), edit.drag(0, false).run());
        var c = replay(r, edit.drag(120, false));
        assertEquals(36120, c.get(1).arrival());
        assertEquals(36120, c.get(1).departure());
        assertEquals(a.getLast().arrival() + 120, c.getLast().arrival());
    }

    @Test
    void consumeOnlyAvailableDwellThenShiftSuffix() {
        var r = book(120);
        var a = r.runs().getFirst().calls();
        var edit = atMiddle(r, true);
        var b = replay(r, edit.drag(70, false));
        assertEquals(a.get(1).arrival() + 70, b.get(1).arrival());
        assertEquals(a.get(1).departure(), b.get(1).departure());
        assertEquals(a.getLast(), b.getLast());
        var c = replay(r, edit.drag(200, false));
        assertEquals(c.get(1).arrival(), c.get(1).departure());
        assertEquals(a.getLast().running(), c.getLast().running());
        assertEquals(a.getLast().arrival() + 80, c.getLast().arrival());
    }

    @Test
    void departureEditsPrefixAndAlwaysKeepsFarArrivalFixed() {
        var r = book(120);
        var a = r.runs().getFirst().calls();
        var edit = atMiddle(r, false);
        var b = replay(r, edit.drag(-200, false));
        assertEquals(a.getFirst().departure() - 80, b.getFirst().departure());
        assertEquals(a.get(1).departure() - 200, b.get(1).departure());
        assertEquals(a.get(1).running(), b.get(1).running());
        assertEquals(a.getLast().arrival(), b.getLast().arrival());
        var t = book(0);
        var c = replay(t, atMiddle(t, false).drag(120, false));
        assertEquals(36000, c.get(1).arrival());
        assertEquals(36120, c.get(1).departure());
        assertEquals(t.runs().getFirst().calls().getLast().arrival(), c.getLast().arrival());
    }

    @Test
    void controlMovesWithoutDwellAbsorptionOnEitherSide() {
        for (int dwell : new int[] {0, 120}) {
            var r = book(dwell);
            var a = r.runs().getFirst().calls();
            for (boolean arrival : new boolean[] {true, false}) {
                int dt = arrival ? -120 : 120;
                var b = replay(r, atMiddle(r, arrival).drag(dt, true));
                assertEquals(a.get(1).arrival() + dt, b.get(1).arrival());
                assertEquals(a.get(1).departure() + dt, b.get(1).departure());
                assertEquals(
                        a.getFirst().departure() + (arrival ? 0 : dt), b.getFirst().departure());
                assertEquals(a.getLast().arrival() + (arrival ? dt : 0), b.getLast().arrival());
            }
        }
    }

    @Test
    void clampAtStockOrRouteLimitAndRejectInvalidOrOverspeedEntry() {
        var r = book(0);
        var e = atMiddle(r, true);
        assertEquals(72, e.section().limit());
        for (double value : new double[] {0, -2, 72.001, Double.NaN, Double.POSITIVE_INFINITY})
            assertThrows(IllegalArgumentException.class, () -> e.speed(value, false));
        assertEquals(7200, replay(r, e.drag(-100000, false)).get(1).running());
        var manual = e.speed(60, false);
        assertEquals(120 * 72, replay(r, manual).get(1).running());
        var rules = new Rules(55, 60, 90, 15);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TrainPlanner.planForEdit(
                                r.routes(),
                                new Job(r.job().date(), rules, List.of(manual.train()))));
        var limited =
                TrainPlanner.plan(r.routes(), new Job(r.job().date(), rules, r.job().trains()));
        var low = atMiddle(limited, true);
        assertEquals(55, low.section().limit());
        var fastest = replay(limited, low.drag(-100000, false)).get(1);
        assertTrue(low.section().average(fastest.running()) <= 55);
        assertTrue(low.section().average(fastest.running() - 1) > 55);
    }

    @Test
    void crossMidnightShiftsServiceDayWeekdayAndExceptionsTogether() {
        var t =
                train("K1", DAY_SECONDS - 10, THROUGH)
                        .withFixed(new Fixed(7, 1 << 3, Map.of(7, false, 9, true)));
        var result = TrainPlanner.plan("图", line(), new Job("2026-12-31", RULES, List.of(t)));
        var run = result.runs().getFirst();
        var move = new SectionEdit(result, run, 0, false).drag(120, false);
        assertEquals(List.of(1), move.train().days());
        assertEquals(1 << 4, move.train().fixed().weekdays());
        assertEquals(Map.of(8, false, 10, true), move.train().fixed().exceptions());
        assertEquals(run.calls().get(1).arrival(), move.run().calls().get(1).arrival());
        assertEquals(
                move.run(),
                TrainPlanner.plan(result.routes(), move.apply(result.job())).runs().getFirst());
    }

    @Test
    void endpointUsesTravelOrderAndOutgoingCoordinate() {
        var calls =
                List.of(
                        new TrainDiagram.Point(0, 0, 0, 0, false, false),
                        new TrainDiagram.Point(
                                1, 0, 120, 120, false, false, new TrainDiagram.Exit(5, 0, "K2")),
                        new TrainDiagram.Point(4, 0, 240, 240, false, false),
                        new TrainDiagram.Point(3, 0, 360, 360, false, false));
        var series = new TrainDiagram.Series("K1", true, true, true, calls);
        var axis = new TrainDiagram.Axis(0, 0, .5);
        assertEquals(
                new TrainDiagram.Endpoint(1, false),
                TrainDiagram.endpoint(series, axis, 60, 500, p -> p.row() * 100));
        assertEquals(
                new TrainDiagram.Endpoint(0, true),
                TrainDiagram.endpoint(series, axis, 60, 100, p -> p.row() * 100));
        assertEquals(
                new TrainDiagram.Endpoint(1, true),
                TrainDiagram.endpoint(series, axis, 118, 404, p -> p.row() * 100));
        assertEquals(
                new TrainDiagram.Endpoint(2, false),
                TrainDiagram.endpoint(series, axis, 122, 396, p -> p.row() * 100));
        assertNull(TrainDiagram.endpoint(series, axis, 90, 450, p -> p.row() * 100));
    }

    private static Result manual(int dwell) {
        var calls =
                List.of(
                        THROUGH.getFirst(),
                        new Stop(1, 0, dwell, new Standard(150, 10, 20)),
                        new Stop(2, 0, 0, new Standard(180, 15, 30)));
        return TrainPlanner.plan(
                "图", line(), new Job("2026-12-31", RULES, List.of(train("K1", 10000, calls))));
    }

    @Test
    void changingAverageStillCountsBothSupplementsExactlyOnce() {
        var r = manual(5);
        var change = atMiddle(r, true).speed(60, false);
        assertEquals(new Standard(120, 10, 20), change.train().stops().get(1).standard());
        assertEquals(150 * 72, change.run().calls().get(1).running());
        assertEquals(35 * 72, change.train().stops().get(1).dwell().railwaySeconds());
        assertEquals(r.runs().getFirst().calls().getLast(), change.run().calls().getLast());
        assertEquals(
                change.run(),
                TrainPlanner.planForEdit(r.routes(), change.apply(r.job())).runs().getFirst());
        var clamped = atMiddle(r, true).drag(-100000, false);
        assertEquals(new Standard(100, 10, 20), clamped.train().stops().get(1).standard());
        assertEquals(130 * 72, clamped.run().calls().get(1).running());
    }

    @Test
    void stopPatternChangesKeepBothLegsStandardsAndTheFarEndpoint() {
        for (boolean arrival : new boolean[] {true, false}) {
            var r = manual(0);
            var before = r.runs().getFirst().calls();
            var move = atMiddle(r, arrival).drag(arrival ? -120 : 120, false);
            int untouched = arrival ? 2 : 1;
            assertEquals(
                    r.request(r.runs().getFirst()).stops().get(untouched).standard(),
                    move.train().stops().get(untouched).standard());
            assertEquals(
                    before.get(1).arrival() - (arrival ? 120 : 0),
                    move.run().calls().get(1).arrival());
            assertEquals(
                    before.get(1).departure() + (arrival ? 0 : 120),
                    move.run().calls().get(1).departure());
            assertEquals(
                    before.get(untouched).running() + (arrival ? 15 : 20) * 72,
                    move.run().calls().get(untouched).running());
            if (!arrival)
                assertEquals(before.getLast().arrival(), move.run().calls().getLast().arrival());
            var plan = TrainPlanner.planForEdit(r.routes(), move.apply(r.job()));
            assertEquals(move.run(), plan.runs().getFirst());
            var back = atMiddle(plan, arrival).drag(arrival ? 120 : -120, false);
            assertEquals(r.runs().getFirst(), back.run());
            assertEquals(r.job().trains().getFirst(), back.train());
        }
    }

    @Test
    void datedSuspensionsFollowDepartureAcrossMidnight() {
        var t = train("K1", DAY_SECONDS - 10, THROUGH).withDays(List.of(0, 3));
        var job = new Job("2026-12-31", RULES, List.of(t));
        var result = TrainPlanner.plan("图", line(), job.suspend(job.entries().getLast()));
        var move = new SectionEdit(result, result.runs().getFirst(), 0, false).drag(120, false);
        assertEquals(List.of(1, 4), move.train().days());
        assertEquals(Set.of(4), move.train().suspendedDays());
        assertEquals(
                List.of(move.run()),
                TrainPlanner.plan(result.routes(), move.apply(result.job())).runs());
    }
}
