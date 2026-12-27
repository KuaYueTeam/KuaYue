package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainPlannerTest.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

class MultiDayTest {
    private static final LocalDate BASE = LocalDate.of(2026, 12, 31);

    private static Result plan(Request... trains) {
        return TrainPlanner.plan("test", line(), new Job(BASE.toString(), RULES, List.of(trains)));
    }

    @Test
    void stopOverMidnightBoardsOnDepartureDateEvenWhenOriginSkipsThatDay() {
        var calls =
                List.of(
                        THROUGH.getFirst(),
                        new Stop(1, 0, 20, new Standard(40, 0, 0)),
                        THROUGH.getLast());
        var request = train("K711", DAY_SECONDS - 50 * 72, calls).withDays(List.of(0, 2, 6));
        var r = plan(request);
        assertEquals(3, r.runs().size());
        var run = r.runs().getFirst();
        assertEquals(BASE, r.firstDate(run));
        assertEquals(DAY_SECONDS - 720, run.calls().get(1).arrival());
        assertEquals(DAY_SECONDS + 720, run.calls().get(1).departure());
        assertEquals(List.of(run), r.departures(1, BASE.plusDays(1)));
        assertTrue(r.departures(0, BASE.plusDays(1)).isEmpty());
        assertTrue(r.departures(1, BASE.plusDays(2)).isEmpty());
        assertEquals(List.of(r.runs().get(1)), r.departures(1, BASE.plusDays(3)));
        assertTrue(r.departures(1, BASE.plusDays(5)).isEmpty());
        assertTrue(r.departures(2, BASE.plusDays(1)).isEmpty());
        assertEquals(3, TrainDiagram.from(r).trains().size());
    }

    @Test
    void multipleDaysInFlightAndLastDepartureIsNotCutOff() {
        var calls =
                List.of(
                        THROUGH.getFirst(),
                        new Stop(1, 0, 30, new Standard(2460, 0, 0)),
                        THROUGH.getLast());
        var t = train("T1", 0, calls).withDays(List.of(0, 1, 30));
        var r = plan(t);
        assertEquals(3, r.runs().size());
        assertEquals(List.of(r.runs().getFirst()), r.departures(1, BASE.plusDays(2)));
        assertEquals(List.of(r.runs().get(1)), r.departures(1, BASE.plusDays(3)));
        assertEquals(List.of(r.runs().getLast()), r.departures(1, BASE.plusDays(32)));
        assertEquals(BASE.plusDays(30), r.firstDate(r.runs().getLast()));
    }

    @Test
    void datesBelongToEachRequestAndNoDoubleCountingOf24HourNotation() {
        var night = train("K711", DAY_SECONDS + 600, THROUGH);
        var morning = train("K711", 3600, THROUGH).withDays(List.of(0, 2));
        var r = plan(morning, night);
        assertEquals(3, r.runs().size());
        assertEquals(DAY_SECONDS + 600, r.runs().getLast().entry().requestedDeparture());
        assertEquals(night, r.request(r.runs().getLast()));
        assertTrue(r.departures(1, BASE).isEmpty());
        assertThrows(
                IllegalArgumentException.class, () -> plan(morning, night.withDays(List.of(2))));
        assertThrows(IllegalArgumentException.class, () -> night.withDays(List.of(0, 0)));
        assertThrows(IllegalArgumentException.class, () -> night.withDays(List.of(31)));
        assertThrows(IllegalArgumentException.class, () -> night.withDays(List.of(-1)));
    }

    @Test
    void precedingNightStillReservesItsSectionAndLaterDatesRemainIndependent() {
        var earlier = train("A", DAY_SECONDS - 10 * 72, THROUGH);
        var next = train("B", DAY_SECONDS, THROUGH).withDays(List.of(1, 2));
        var r = plan(next, earlier);
        assertEquals(DAY_SECONDS, r.runs().getFirst().calls().getFirst().departure());
        assertTrue(r.conflicts().stream().anyMatch(c -> c.kind() == Conflict.Kind.ARRIVAL));
        assertTrue(
                r.conflicts().stream()
                        .noneMatch(
                                c ->
                                        c.first().entry().day() == 2
                                                || c.second().entry().day() == 2));
        assertEquals("B", r.runs().getFirst().number());
        assertEquals("A", r.runs().getLast().number());
        assertEquals(List.of(r.runs().getFirst()), r.departures(0, BASE.plusDays(1)));
    }

    @Test
    void conflictCannotPushAServiceToTheNextDate() {
        var earlier = train("A", DAY_SECONDS - 10 * 72, THROUGH);
        var later = train("B", DAY_SECONDS - 72, THROUGH);
        var r = plan(earlier, later, train("B", DAY_SECONDS + 36000, THROUGH));
        assertFalse(r.conflicts().isEmpty());
        assertEquals(BASE, r.firstDate(r.runs().get(1)));
        assertEquals(BASE.plusDays(1), r.firstDate(r.runs().getLast()));
        assertEquals(DAY_SECONDS - 72, r.runs().get(1).calls().getFirst().departure());
    }
}
