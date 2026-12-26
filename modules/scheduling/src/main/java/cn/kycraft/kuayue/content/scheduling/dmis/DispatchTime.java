package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.time.RailwayClock;

import java.time.*;
import java.time.format.*;
import java.util.Locale;

/** Date-bearing fields in the dispatcher and station desks. The year comes from the railway day. */
final class DispatchTime {
    private static final DateTimeFormatter INPUT =
            DateTimeFormatter.ofPattern("MM/dd HH:mm[:ss]", Locale.ROOT)
                    .withResolverStyle(ResolverStyle.STRICT);

    private DispatchTime() {}

    static LocalDateTime read(String input, LocalDate reference) {
        try {
            var fields = INPUT.parse(input.strip().replace('.', ':'));
            var day = MonthDay.from(fields);
            // A sheet straddling New Year can contain both 12/31 and 01/01. Never roll 02/29
            // onto 02/28 in a non-leap year.
            int year = reference.getYear();
            if (day.getMonthValue() - reference.getMonthValue() > 6) year--;
            else if (reference.getMonthValue() - day.getMonthValue() > 6) year++;
            if (day.isValidYear(year)) return day.atYear(year).atTime(LocalTime.from(fields));
        } catch (DateTimeException ignored) {
        }
        throw new IllegalArgumentException("请核对日期和时刻，格式为 MM/dd HH:mm 或 MM/dd HH:mm:ss");
    }

    static long report(String value, long now) {
        if (value.isBlank()) return 0;
        var day = RailwayClock.dateTime(now).toLocalDate();
        if (value.contains("/")) {
            return read(value, day).atZone(RailwayClock.ZONE).toInstant().toEpochMilli();
        }
        // Legacy keyboard shortcut, with no explicit date.
        try {
            var time = LocalTime.parse(value.strip().replace('.', ':'));
            long stamp = day.atTime(time).atZone(RailwayClock.ZONE).toInstant().toEpochMilli();
            return stamp > now + DispatchCentre.DAY_MILLIS / 2 ? stamp - DispatchCentre.DAY_MILLIS : stamp;
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("请核对报点时刻");
        }
    }

    static long departure(String value, long now, long arrival) {
        long departure = report(value, now);
        if (departure != 0 && departure < arrival) {
            if (!value.contains("/")) departure += DispatchCentre.DAY_MILLIS;
            if (departure < arrival) throw new IllegalArgumentException("出发时刻早于到达时刻");
        }
        return departure;
    }
}
