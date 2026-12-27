package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainPlannerTest.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.WorkWindow.Side.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.DiagramAtlas;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

class WorkWindowTest {
    private static final String DATE = "2026-12-21";
    private static final Standard RUN =
            new Standard(new Interval(100), new Interval(0), new Interval(0));

    private static Request request(int when, boolean up, int dwell) {
        return train(
                up ? "K2" : "K1",
                when,
                List.of(
                        new Stop(up ? 2 : 0, 0, 0),
                        new Stop(1, 0, new Interval(dwell), RUN),
                        new Stop(up ? 0 : 2, 0, new Interval(0), RUN)));
    }

    private static WorkWindow down(int start, int length) {
        return new WorkWindow(0, 1, DOWN, start, new Interval(length), 0, List.of(0), null);
    }

    private static Result plan(Request train, WorkWindow... windows) {
        return TrainPlanner.plan(
                "test", line(), new Job(DATE, RULES, List.of(train), List.of(windows)));
    }

    @Test
    void reservesTheWholeTripBetweenStationsAndAllowsExactBoundaryTimes() {
        var w = down(200, 200);
        assertTrue(plan(request(100, false, 0), w).conflicts().isEmpty());
        assertTrue(plan(request(400, false, 0), w).conflicts().isEmpty());
        var request = request(101, false, 0);
        var r = plan(request, w);
        assertEquals(plan(request).runs(), r.runs());
        var conflict = r.conflicts().getFirst();
        assertEquals(Conflict.Kind.WORK, conflict.kind());
        assertEquals(200, conflict.time());
        assertEquals(1, conflict.actual());
        assertEquals(101, r.runs().getFirst().calls().getFirst().departure());
    }

    @Test
    void identicalRailsNeverOverrideTheSelectedWindowDirection() throws Exception {
        var line = SurveyLines.read(DiagramAtlas.singleTrack()).getFirst();
        for (var side : WorkWindow.Side.values()) {
            var w = new WorkWindow(0, 2, side, 0, new Interval(300), 0, List.of(0), null);
            for (var t : List.of(request(0, false, 0), request(0, true, 0))) {
                var r =
                        TrainPlanner.plan(
                                "test", line, new Job(DATE, RULES, List.of(t), List.of(w)));
                var closures = TrainDiagram.from(r).closures();
                assertEquals(1, closures.size());
                assertEquals(side.label, closures.getFirst().direction());
                assertEquals(2, closures.getFirst().to());
                boolean applies = side == BOTH || t.up() == (side == UP);
                assertEquals(applies ? 2 : 0, r.conflicts().size());
                assertEquals(0, r.runs().getFirst().calls().getFirst().departure());
            }
        }
    }

    @Test
    void reportsEveryWindowWithoutAddingAStopOrChangingDwell() {
        var w = new WorkWindow(1, 2, BOTH, 130, new Interval(20), 0, List.of(0), null);
        var next = new WorkWindow(1, 2, DOWN, 180, new Interval(100), 0, List.of(0), null);
        for (int dwell : List.of(0, 10)) {
            var t = request(0, false, dwell);
            var r = plan(t, w, next);
            assertEquals(plan(t).runs(), r.runs());
            assertEquals(2, r.conflicts().size());
            assertEquals(20, r.conflicts().getFirst().actual());
            assertEquals(20 + dwell, r.conflicts().getLast().actual());
            assertEquals(100 + dwell, r.runs().getFirst().calls().get(1).departure());
        }
    }

    private static boolean hasWindow(Result r, LocalDate date) {
        var run = r.departures(0, date).getFirst();
        assertEquals(0, Math.floorMod(run.calls().getFirst().departure(), DAY_SECONDS));
        return r.forDate(date).conflicts().stream()
                .anyMatch(
                        c ->
                                c.kind() == Conflict.Kind.WORK
                                        && c.first().entry().equals(run.entry())
                                        && c.actual() == 60);
    }

    @Test
    void overnightWorkIncludesCalendarExceptionsAndThePreviousPage() {
        var repeat = new Fixed(7, 1 << 2, Map.of(38, true, 44, false));
        var w = new WorkWindow(0, 2, BOTH, DAY_SECONDS - 60, new Interval(120), 0, List.of(0), repeat);
        var train = request(0, false, 0).withFixed(new Fixed(1, 0, Map.of()));
        var r = plan(train, w);
        var base = LocalDate.parse(DATE);
        var page = r.forDate(base.plusDays(31));
        var graph = TrainDiagram.from(page);
        var overnight = graph.closures().getFirst();
        assertEquals(-60, overnight.start());
        assertEquals(60, overnight.end());
        assertEquals(2, overnight.to());
        for (int day : List.of(31, 38, 39, 45, 52, 59)) {
            assertEquals(day != 45, hasWindow(r, base.plusDays(day)));
        }
        assertFalse(hasWindow(r, base));
    }

    @Test
    void specificWorkOnLaterPageDoesNotRepeatOrChangeTheFirstPage() {
        var w = new WorkWindow(0, 1, BOTH, DAY_SECONDS - 10, new Interval(30), 31, List.of(1), null);
        var r = plan(request(0, false, 0).withFixed(new Fixed(1, 0, Map.of())), w);
        assertTrue(TrainDiagram.from(r).closures().isEmpty());
        for (int day : List.of(2, 32, 33, 34, 64)) {
            var run = r.departures(0, LocalDate.parse(DATE).plusDays(day)).getFirst();
            assertEquals(
                    day == 33,
                    r.forDate(LocalDate.parse(DATE).plusDays(day)).conflicts().stream()
                            .anyMatch(
                                    c ->
                                            c.first().entry().equals(run.entry())
                                                    && c.actual() == 20));
        }
    }

    @Test
    void checkedBeforeSchedulingEvenWithAnEmptyDiagram() {
        assertThrows(IllegalArgumentException.class, () -> down(DAY_SECONDS, 1));
        assertThrows(IllegalArgumentException.class, () -> down(0, 0));
        assertThrows(IllegalArgumentException.class, () -> down(0, DAY_SECONDS + 1));
        var invalid = new WorkWindow(0, 3, BOTH, 0, new Interval(1), 0, List.of(0), null);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TrainPlanner.plan(
                                "test", line(), new Job(DATE, RULES, List.of(), List.of(invalid))));
        var full =
                new WorkWindow(
                        0, 1, DOWN, 0, new Interval(DAY_SECONDS), 0, List.of(0), new Fixed(1, 0, Map.of()));
        var blocked = plan(request(0, false, 0), full);
        assertEquals(1, blocked.conflicts().size());
        assertEquals(0, blocked.runs().getFirst().calls().getFirst().departure());
    }
}
