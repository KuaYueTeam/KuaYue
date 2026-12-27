package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

class OperatingCalendarTest {
    @Test
    void intervalKeepsPhaseAcrossYearAndAllowsDatedExceptions() {
        var c = new OperatingCalendar(LocalDate.of(2026, 12, 30), List.of(1));
        c.fill(2);
        assertEquals(List.of(1, 3, 5, 7), c.dates());
        c.toggle(3);
        c.toggle(4);
        assertEquals(List.of(1, 4, 5, 7), c.dates());
        c.fill(1);
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7), c.dates());
    }

    @Test
    void fridayToMondayWithAnExceptionInLeapFebruary() {
        var d = LocalDate.of(2024, 2, 1);
        var c = new OperatingCalendar(d, List.of());
        for (int i : new int[] {4, 5, 6, 0}) c.weekday(i);
        assertEquals(
                List.of(1, 2, 3, 4, 8, 9, 10, 11, 15, 16, 17, 18, 22, 23, 24, 25, 29, 30),
                c.dates());
        c.toggle(28);
        assertTrue(c.dates().contains(28));
        c.weekday(4);
        assertFalse(c.dates().contains(29));
    }

    @Test
    void fixedSelectionAndOverridesSurviveReopen() {
        var d = LocalDate.of(2026, 12, 31);
        var c = new OperatingCalendar(d, List.of(1));
        c.permanent();
        c.fill(2);
        c.toggle(33);
        var other = new OperatingCalendar(d, c.dates(), c.fixed(), 31);
        assertTrue(other.active(31));
        assertFalse(other.active(33));
        assertTrue(other.active(35));
        other.toggle(33);
        assertTrue(other.active(33));
        other.weekday(0);
        assertTrue(other.active(32));
        assertFalse(other.active(33));
        other.permanent();
        assertNull(other.fixed());
        assertEquals(List.of(4, 11, 18, 25), other.dates());
    }

    @Test
    void extendingAWeekdaySelectionPreservesBothTheWeekdaysAndTheSkip() {
        var c = new OperatingCalendar(LocalDate.of(2026, 12, 21), List.of());
        c.weekday(4);
        c.weekday(6);
        c.toggle(11);
        c.permanent();
        assertFalse(c.active(11));
        assertTrue(c.active(32));
        assertFalse(c.active(33));
        assertTrue(c.active(34));
        c.fill(2);
        assertFalse(c.active(11));
    }

    @Test
    void editableIntervalsSurvivePageBoundaryAndStayDistinctFromWeekdaySchedules() {
        var start = LocalDate.of(2026, 12, 31);
        var c = new OperatingCalendar(start, List.of(1));
        c.permanent();
        for (String invalid : List.of("", "0", "-1", "2147483648")) {
            c.editInterval(invalid);
            assertThrows(IllegalArgumentException.class, c::dates);
        }
        c.editInterval("3");
        assertTrue(c.active(31));
        assertFalse(c.active(32));
        c.toggle(31);
        c.toggle(32);
        var later = new OperatingCalendar(start, c.dates(), c.fixed(), 31);
        assertEquals("3", later.intervalText());
        assertFalse(later.active(31));
        assertTrue(later.active(32));
        assertTrue(later.active(34));
        later.editInterval("7");
        assertEquals(0, later.fixed().weekdays());
        assertTrue(later.active(8));
        later.weekday(1);
        assertEquals(2, later.fixed().weekdays());
        assertFalse(later.active(8));
        later.editInterval("45");
        assertTrue(later.active(46));
        later.permanent();
        later.permanent();
        assertEquals(45, later.fixed().period());
        assertTrue(later.active(91));
    }

    @Test
    void datedSuspensionCanBeRestoredEvenWhenNoCurvesRemain() {
        var calendar =
                new OperatingCalendar(
                        LocalDate.of(2026, 12, 21), List.of(6), null, 0, java.util.Set.of(6));
        assertFalse(calendar.active(6));
        assertEquals(List.of(6), calendar.dates());
        calendar.toggle(6);
        assertTrue(calendar.active(6));
        assertTrue(calendar.suspendedDays().isEmpty());
        assertEquals(List.of(6), calendar.dates());
    }

    @org.junit.jupiter.api.Test
    void oneExtraDayBeforeAnchorDoesNotRebaseThePattern() {
        var calendar = new OperatingCalendar(java.time.LocalDate.of(2026, 12, 24), java.util.List.of(5),
                new cn.kycraft.kuayue.content.scheduling.diagram.Timetable.Fixed(3, 0, java.util.Map.of()), 0);
        calendar.toggle(4);
        assertTrue(calendar.active(4));
        assertTrue(calendar.active(5));
        assertFalse(calendar.active(7));
        assertTrue(calendar.active(8));
        calendar.toggle(4);
        assertFalse(calendar.active(4));
        assertTrue(calendar.active(8));
    }

    @Test
    void fixedScheduleExceptionsAndUnfinishedPeriodFollowTheDesktop() {
        var start = LocalDate.of(2026, 12, 26);
        var a = new OperatingCalendar(start, List.of(1, 4));
        a.permanent();
        a.fill(3);
        a.toggle(34);
        a.toggle(35);
        a.editInterval("");
        var tag = new net.minecraft.nbt.CompoundTag();
        a.presentation(tag, false);
        var b = new OperatingCalendar(start, List.of(0));
        b.presentation(tag, true);
        assertEquals(a.fixed(), b.fixed());
        assertEquals("", b.intervalText());
        for (int i = 0; i < 62; i++) assertEquals(a.active(i), b.active(i));
        b.fill(2);
        assertNotEquals(a.fixed(), b.fixed());
    }
}
