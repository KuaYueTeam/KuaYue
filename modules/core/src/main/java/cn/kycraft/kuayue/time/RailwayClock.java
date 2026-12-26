package cn.kycraft.kuayue.time;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** One calendar per save. One uninterrupted Minecraft day per 24,000 simulation ticks. */
public final class RailwayClock {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** Compact railway timestamps for screens that have no separate date column. */
    public static final DateTimeFormatter DISPLAY_MINUTE =
            DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.ROOT).withZone(ZONE);

    /** Railway timestamp retaining seconds, including when the seconds are zero. */
    public static final DateTimeFormatter DISPLAY_SECOND =
            DateTimeFormatter.ofPattern("MM/dd HH:mm:ss", Locale.ROOT).withZone(ZONE);

    static final int DAY_TICKS = 24_000;
    private static final int DAY_MILLIS = 86_400_000;
    private static final int MILLIS_PER_TICK = DAY_MILLIS / DAY_TICKS;

    /** Convert durations measured at normal game speed, never absolute timetable timestamps. */
    public static final int SECONDS_PER_SIM_SECOND = MILLIS_PER_TICK * 20 / 1000;

    // Strictly less than 30 real seconds at nominal 20 TPS (36 railway minutes).
    private static final long BACKWARD_LIMIT = 30_000L * SECONDS_PER_SIM_SECOND;

    private static volatile long stamp = Long.MIN_VALUE;

    private RailwayClock() {}

    /** MC time 0 is 06:00. Read daylight only on installation or explicit calibration. */
    static long initialTime(LocalDate date, long dayTime) {
        long midnight = date.atStartOfDay(ZONE).toInstant().toEpochMilli();
        return midnight
                + Math.floorMod(dayTime + DAY_TICKS / 4, (long) DAY_TICKS) * MILLIS_PER_TICK;
    }

    /** Align to the overworld clock face without importing its day count or the host date. */
    static long calibratedTime(long current, long dayTime) {
        long target = initialTime(dateTime(current).toLocalDate(), dayTime);
        // Compare across midnight too: at 00:05 a sky reading of 23:55 is ten minutes behind.
        long backward = Math.floorMod(current - target, (long) DAY_MILLIS);
        return backward < BACKWARD_LIMIT ? current - backward : current + (DAY_MILLIS - backward);
    }

    static long offset(long gameTick, long epochMillis) {
        return epochMillis - gameTick * MILLIS_PER_TICK;
    }

    static long at(long offset, long gameTick) {
        return offset + gameTick * MILLIS_PER_TICK;
    }

    static void publish(long millis) {
        stamp = millis;
    }

    /** Whether this world has supplied its own time reference. */
    public static boolean ready() {
        return stamp != Long.MIN_VALUE;
    }

    /**
     * Active world's railway clock in epoch milliseconds.
     * @throws IllegalStateException while {@link #ready()} is false
     */
    public static long millis() {
        long value = stamp;
        if (value == Long.MIN_VALUE) throw new IllegalStateException("铁路钟尚未初始化");
        return value;
    }

    /**
     * Railway date and time for an epoch millisecond value, independent of the client time zone.
     */
    public static LocalDateTime dateTime(long millis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZONE);
    }

    /** Compact time for a railway event. An unset (zero) event has no display value. */
    public static String displayMinute(long millis) {
        return millis == 0 ? "" : DISPLAY_MINUTE.format(Instant.ofEpochMilli(millis));
    }

    /** As {@link #displayMinute(long)}, retaining the seconds. */
    public static String displaySecond(long millis) {
        return millis == 0 ? "" : DISPLAY_SECOND.format(Instant.ofEpochMilli(millis));
    }

    /**
     * Active world's railway clock in local date and time (Asia/Shanghai).
     * @throws IllegalStateException while {@link #ready()} is false
     */
    public static LocalDateTime now() {
        return dateTime(millis());
    }

    /**
     * Active world's railway clock in local calendar date (Asia/Shanghai).
     * @throws IllegalStateException while {@link #ready()} is false
     */
    public static LocalDate date() {
        return now().toLocalDate();
    }

    /**
     * Active world's railway clock in local time of day (Asia/Shanghai).
     * @throws IllegalStateException while {@link #ready()} is false
     */
    public static LocalTime time() {
        return now().toLocalTime();
    }
}
