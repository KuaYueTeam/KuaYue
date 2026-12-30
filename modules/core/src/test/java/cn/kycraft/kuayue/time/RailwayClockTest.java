package cn.kycraft.kuayue.time;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.*;

@org.junit.jupiter.api.parallel.ResourceLock("railway-clock")
class RailwayClockTest {
    private final long original = RailwayClock.ready() ? RailwayClock.millis() : Long.MIN_VALUE;

    @org.junit.jupiter.api.AfterEach
    void restore() {
        RailwayTimeSync.resetClient();
        RailwayClock.publish(original);
    }

    @Test
    void initialPhaseIsTheOverworldClock() {
        var date = LocalDate.of(2026, 12, 31);
        long midnight = date.atStartOfDay(RailwayClock.ZONE).toInstant().toEpochMilli();
        assertEquals(midnight + 6 * 3_600_000, RailwayClock.initialTime(date, 0));
        assertEquals(
                midnight + 12 * 3_600_000, RailwayClock.initialTime(date, 24_000 * 47 + 6_000));
        assertEquals(midnight, RailwayClock.initialTime(date, 18_000));
    }

    @Test
    void midnightAndReload() {
        var start = LocalDateTime.of(2026, 12, 31, 23, 59, 59);
        long epoch = start.atZone(RailwayClock.ZONE).toInstant().toEpochMilli();
        long tick = 12_345_678;
        long saved = RailwayClock.offset(tick, epoch);
        try {
            RailwayClock.publish(RailwayClock.at(saved, tick));
            assertEquals(start, RailwayClock.now());
            RailwayClock.publish(RailwayClock.at(saved, tick + 1));
            assertEquals(LocalDateTime.of(2027, 1, 1, 0, 0, 2, 600_000_000), RailwayClock.now());
            assertEquals(epoch + 72_000, RailwayClock.at(saved, tick + 20));
            assertEquals(72, RailwayClock.SECONDS_PER_SIM_SECOND);
            assertEquals(epoch + 86_400_000L, RailwayClock.at(saved, tick + 24_000));
        } finally {
            RailwayClock.publish(original);
        }
    }

    @Test
    void calibrateUsesRailwayDateAndAdvancesPastMidnight() {
        var date = LocalDate.of(2026, 12, 31);
        long before = RailwayClock.initialTime(date, 17_500);
        long sky = 43L * 24_000 + 18_500;
        long adjusted = RailwayClock.calibratedTime(before, sky);
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 30), RailwayClock.dateTime(adjusted));
        assertEquals(3_600_000L, adjusted - before);
        assertEquals(adjusted, RailwayClock.calibratedTime(adjusted, sky));
    }

    @Test
    void rewindThresholdUsesRealSecondsAndIsExclusive() {
        var date = LocalDate.of(2026, 12, 31);
        long noon = RailwayClock.initialTime(date, 6000);
        assertEquals(noon, RailwayClock.calibratedTime(noon, 6000));
        assertEquals(noon + 3600, RailwayClock.calibratedTime(noon, 6001));
        assertEquals(noon - 599 * 3600, RailwayClock.calibratedTime(noon, 5401));
        assertEquals(noon + (24000 - 600) * 3600, RailwayClock.calibratedTime(noon, 5400));
        assertEquals(noon + (24000 - 601) * 3600, RailwayClock.calibratedTime(noon, 5399));
    }

    @Test
    void smallCorrectionAcrossMidnightCanReturnToPreviousRailwayDay() {
        var date = LocalDate.of(2027, 1, 1);
        long before = RailwayClock.initialTime(date, 18_250);
        long after = RailwayClock.calibratedTime(before, 17_750);
        assertEquals(LocalDateTime.of(2026, 12, 31, 23, 45), RailwayClock.dateTime(after));
        assertEquals(-30 * 60 * 1000L, after - before);
        assertEquals(before + (24000 - 600) * 3600, RailwayClock.calibratedTime(before, 17_650));
    }

    @Test
    void rebasedClockStaysAlignedAtEveryPhaseAfterReload() {
        var date = LocalDate.of(2026, 12, 31);
        long tick = 1_000_000;
        long before = RailwayClock.initialTime(date, 23_875);
        for (long sky = 0; sky < RailwayClock.DAY_TICKS; sky++) {
            long after = RailwayClock.calibratedTime(before, sky);
            assertTrue(after - before > -2_160_000L && after - before <= 86_400_000 - 2_160_000L);
            long saved = RailwayClock.offset(tick, after);
            long later = RailwayClock.at(saved, tick + 32000);
            assertEquals(after + 32000 * 3600L, later);
            assertEquals(later, RailwayClock.calibratedTime(later, sky + 32000));
        }
    }

    @Test
    void remoteClientAdvancesLocallyAndResetsOnLogout() {
        long epoch =
                LocalDateTime.of(2026, 12, 31, 10, 0, 0)
                        .atZone(RailwayClock.ZONE)
                        .toInstant()
                        .toEpochMilli();
        long tick = 500;
        try {
            RailwayTimeSync.applyRemoteStamp(epoch, tick);
            RailwayTimeSync.advanceClient(tick);
            assertEquals(epoch, RailwayClock.millis());
            RailwayTimeSync.advanceClient(tick + 20);
            assertEquals(epoch + 72_000L, RailwayClock.millis());
            RailwayTimeSync.resetClient();
            // After logout, only the next world can provide a new timestamp.
            RailwayTimeSync.advanceClient(tick + 100);
            assertFalse(RailwayClock.ready());
            assertThrows(IllegalStateException.class, RailwayClock::millis);
        } finally {
            RailwayTimeSync.resetClient();
        }
    }

    @Test
    void firstRemoteTickDoesNotRollBackAcrossMidnight() {
        long epoch = RailwayClock.initialTime(LocalDate.of(2026, 12, 24), 18000) + 5000;
        RailwayTimeSync.applyRemoteStamp(epoch, 981);
        RailwayTimeSync.advanceClient(981);
        assertEquals(epoch, RailwayClock.millis());
        RailwayTimeSync.advanceClient(982);
        assertEquals(epoch + 3600, RailwayClock.millis());
        RailwayTimeSync.applyRemoteStamp(epoch - 1000, 10);
        RailwayTimeSync.advanceClient(10);
        assertEquals(epoch - 1000, RailwayClock.millis());
    }
}
