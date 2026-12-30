package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import java.time.LocalDate;
import java.util.*;

/** Check shared service numbers across the entire calendar, without expanding a repeating book. */
final class ServiceCalendar {
    private ServiceCalendar() {}

    static void validate(Job job) {
        var owners = new HashMap<String, List<Integer>>();
        for (int i = 0; i < job.trains().size(); i++) {
            var train = job.trains().get(i);
            for (var number : new LinkedHashSet<>(train.numbers())) {
                var earlier = owners.computeIfAbsent(number, key -> new ArrayList<>());
                for (int j : earlier) {
                    long day = commonDay(job.trains().get(j), train, job.weekday());
                    if (day != Long.MAX_VALUE)
                        throw new IllegalArgumentException(number + " 在 " + LocalDate.parse(job.date()).plusDays(day)
                                + " 重复开行（第 " + (j + 1) + "、" + (i + 1) + " 份计划）");
                }
                earlier.add(i);
            }
        }
    }

    private static long commonDay(Request a, Request b, int weekday) {
        long first = Long.MAX_VALUE;
        for (var t : List.of(a, b)) {
            var dates = t.fixed() == null ? t.days() : t.fixed().exceptions().keySet();
            for (int d : dates)
                if (a.runsOn(d, weekday) && b.runsOn(d, weekday)) first = Math.min(first, d);
        }
        if (a.fixed() == null || b.fixed() == null) return first;
        long lower = Math.max(a.days().getFirst(), b.days().getFirst());
        long p = a.fixed().period(), q = b.fixed().period();
        // Each weekday pattern is at most seven arithmetic progressions. Solve for the
        // first common departure, then skip only explicitly cancelled occurrences.
        long x = p, y = q, u = 1, v = 0;
        while (y != 0) {
            long k = x / y;
            long r = x % y;
            x = y;
            y = r;
            long next = u - k * v;
            u = v;
            v = next;
        }
        long cycle = p * (q / x);
        for (int left : phases(a, weekday)) for (int right : phases(b, weekday)) {
            long diff = right - (long) left;
            if (diff % x != 0) continue;
            long d = left + p * Math.floorMod(diff / x * u, q / x);
            if (d < lower) d += Math.ceilDiv(lower - d, cycle) * cycle;
            while (d <= Integer.MAX_VALUE && d < first && (!a.runsOn((int)d, weekday) || !b.runsOn((int)d, weekday)))
                d += cycle;
            if (d <= Integer.MAX_VALUE) first = Math.min(d, first);
        }
        return first;
    }

    private static List<Integer> phases(Request request, int weekday) {
        if (request.fixed().weekdays() == 0) return request.days();
        var days = new ArrayList<Integer>();
        for (int d = 0; d < 7; d++)
            if ((request.fixed().weekdays() & (1 << ((weekday + d) % 7))) != 0) days.add(d);
        return days;
    }
}
