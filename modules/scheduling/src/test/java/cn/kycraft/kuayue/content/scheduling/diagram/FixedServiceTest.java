package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainPlannerTest.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

class FixedServiceTest {
    private static final LocalDate BASE = LocalDate.of(2026, 12, 31);
    private static final Fixed DAILY = new Fixed(1, 0, Map.of());
    private static final Fixed ALTERNATE = new Fixed(2, 0, Map.of());

    private static Result plan(Request... trains) {
        return TrainPlanner.plan("test", line(), new Job(BASE.toString(), RULES, List.of(trains)));
    }

    @Test
    void indefiniteServiceRetainsPhaseAndExceptionsBeyondTheFirstMonth() {
        var repeat = ALTERNATE.toggle(0, 32, 3).toggle(0, 33, 3);
        var r = plan(train("K1", 0, THROUGH).withFixed(repeat));
        assertEquals(16, r.runs().size());
        assertEquals(1, r.departures(0, BASE.plusDays(30)).size());
        assertTrue(r.departures(0, BASE.plusDays(31)).isEmpty());
        assertTrue(r.departures(0, BASE.plusDays(32)).isEmpty());
        assertEquals(1, r.departures(0, BASE.plusDays(33)).size());
        assertEquals(1, r.departures(0, BASE.plusDays(34)).size());
        assertTrue(r.departures(0, BASE.plusDays(35)).isEmpty());
        var far = BASE.plusDays(100000);
        assertEquals(far, r.firstDate(r.departures(0, far).getFirst()));
        assertTrue(r.departures(0, far.plusDays(1)).isEmpty());
        assertTrue(r.departures(0, BASE.minusDays(1)).isEmpty());
        assertEquals(ALTERNATE, repeat.toggle(0, 32, 3).toggle(0, 33, 3));
    }

    @Test
    void weekdaysFollowCivilDateAndStartDate() {
        var friSun = new Fixed(7, (1 << 4) | (1 << 6), Map.of());
        var r = plan(train("K2", DAY_SECONDS * 2, THROUGH).withFixed(friSun));
        assertTrue(r.departures(0, LocalDate.of(2027, 1, 1)).isEmpty());
        assertEquals(1, r.departures(0, LocalDate.of(2027, 1, 3)).size());
        assertEquals(1, r.departures(0, LocalDate.of(2028, 3, 3)).size());
        assertTrue(r.departures(0, LocalDate.of(2028, 3, 4)).isEmpty());
    }

    @Test
    void lastNightsTrainStillOccupiesTheLineAndBoardsAtTheIntermediateStop() {
        var stops =
                List.of(
                        THROUGH.getFirst(),
                        new Stop(1, 0, 20, new Standard(40, 0, 0)),
                        THROUGH.getLast());
        var r =
                plan(
                        train("K3", DAY_SECONDS - 50 * 72, stops).withFixed(DAILY),
                        train("K4", 0, THROUGH).withFixed(DAILY));
        var boundary = BASE.plusDays(31);
        var night = r.departures(1, boundary).getFirst();
        assertEquals(boundary.minusDays(1), r.firstDate(night));
        assertEquals(30, night.entry().day());
        assertEquals(720, night.calls().get(1).departure());
        var morning =
                r.departures(0, boundary).stream()
                        .filter(t -> t.number().equals("K4"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(0, morning.calls().getFirst().departure());
        assertTrue(
                r.forDate(boundary).conflicts().stream()
                        .anyMatch(
                                c ->
                                        c.kind() == Conflict.Kind.DEPARTURE
                                                && c.first().entry().day() == 30
                                                && c.second().entry().day() == 31));
        assertEquals(31, morning.entry().day());
    }

    @Test
    void crossPageConflictVisibleFromBothPagesWithoutMovingEitherTrain() {
        var late = train("K5", DAY_SECONDS - 10 * 72, THROUGH).withFixed(DAILY);
        var r = plan(late, train("K6", 0, THROUGH).withFixed(DAILY));
        var last = r.runs().get(30);
        assertEquals(30, last.entry().day());
        var day = BASE.plusDays(31);
        assertEquals(day.minusDays(1), r.firstDate(last));
        assertEquals(2, r.departures(0, day).size());
        assertEquals(0, r.departures(0, day).getFirst().calls().getFirst().departure());
        for (var page : List.of(r, r.forDate(day)))
            assertEquals(
                    1,
                    page.conflicts().stream()
                            .filter(
                                    c ->
                                            c.kind() == Conflict.Kind.DEPARTURE
                                                    && c.first().call() == 0
                                                    && c.first().entry().day() == 30
                                                    && c.second().entry().day() == 31)
                            .count());
    }

    @Test
    void plannedExceptionsPreventDuplicateDeparturesButOnlyOnThatDate() {
        var day = train("K7", DAY_SECONDS * 3, THROUGH);
        var regular = train("K7", 0, THROUGH).withFixed(DAILY);
        assertThrows(IllegalArgumentException.class, () -> plan(day, regular));
        assertEquals(31, plan(day, regular.withFixed(DAILY.toggle(0, 3, 3))).runs().size());
    }

    @Test
    void cancellingAnAddedDayDoesNotEnableItAgainOrAffectAnotherPlanWithTheSameNumber() {
        var extra = train("K71", 0, THROUGH).withFixed(new Fixed(3, 0, Map.of(1, true)));
        var separate = train("K71", DAY_SECONDS * 2, THROUGH);
        var original = plan(extra, separate);
        var stopped =
                original.job().suspend(original.departures(0, BASE.plusDays(1)).getFirst().entry());
        assertTrue(stopped.trains().getFirst().fixed().exceptions().isEmpty());
        assertEquals(List.of(separate), stopped.deletePlan(0).trains());
        var after = TrainPlanner.planForEdit(original.routes(), stopped);
        assertTrue(after.departures(0, BASE.plusDays(1)).isEmpty());
        assertEquals(
                original.departures(0, BASE.plusDays(2)), after.departures(0, BASE.plusDays(2)));
    }
}
