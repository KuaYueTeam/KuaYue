package cn.kycraft.kuayue.content.scheduling.dmis;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.time.RailwayClock;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

class DispatchTimeTest {
    @Test
    void displayUsesRailwayZoneAndKeepsSecondsAndMissingEvents() {
        long midnight = Instant.parse("2026-12-31T16:00:00Z").toEpochMilli();
        assertEquals("12/31 23:59", RailwayClock.displayMinute(midnight - 1));
        assertEquals("01/01 00:00:00", RailwayClock.displaySecond(midnight));
        assertEquals("", RailwayClock.displayMinute(0));
        assertEquals("", RailwayClock.displaySecond(0));
    }

    @Test
    void planKeepsCarriedAndNextDayCallsDistinctWhenEdited() {
        var plan = new DispatchPlan();
        plan.date = "2026-12-31";
        assertEquals("12/31 00:10", plan.moment(10));
        assertEquals("01/01 00:10", plan.moment(1450));
        assertEquals(1450, plan.parseMoment("01/01 00:10", 0));
        assertEquals(10, plan.parseMoment("12/31 00:10", 1430));
        assertEquals(1450, plan.parseMoment("00:10", 1430));
        assertEquals(1110, plan.parseMoment("18.30", 0));
        assertThrows(IllegalArgumentException.class, () -> plan.parseMoment("01/01 00:10:37", 0));
        plan.date = "2027-01-01";
        assertEquals("12/31 23:55", plan.moment(-5));
        assertEquals(-5, plan.parseMoment(plan.moment(-5), 10));
    }

    @Test
    void stationUsesExplicitDayAndOnlyRollsOverUndatedShortcuts() {
        long now = Instant.parse("2026-12-31T16:03:00Z").toEpochMilli();
        long arrival = DispatchTime.report("12/31 23:56:38", now);
        assertEquals("12/31 23:56:38", RailwayClock.displaySecond(arrival));
        assertEquals(arrival, DispatchTime.report("23:56:38", now));
        assertEquals(now, DispatchTime.departure("01/01 00:03", now, arrival));
        assertEquals(now, DispatchTime.departure("00.03", now, arrival));
        assertEquals(0, DispatchTime.departure("", now, arrival));
        assertThrows(
                IllegalArgumentException.class,
                () -> DispatchTime.departure("12/31 00:03", now, arrival));
        long noon = now + 12 * 3_600_000L;
        assertEquals(now + DispatchCentre.DAY_MILLIS, DispatchTime.departure("00:03", noon, noon));
    }

    @Test
    void invalidDatesNeverDefaultToAnotherDay() {
        var leap = LocalDate.of(2028, 2, 28);
        assertEquals(leap.plusDays(1).atTime(23, 59), DispatchTime.read("02/29 23:59", leap));
        assertThrows(
                IllegalArgumentException.class,
                () -> DispatchTime.read("02/29 03:00", leap.minusYears(1)));
        assertThrows(IllegalArgumentException.class, () -> DispatchTime.read("04/31 03:00", leap));
        assertThrows(IllegalArgumentException.class, () -> DispatchTime.read("02/29 24:00", leap));
    }
}
