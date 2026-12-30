package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import java.util.*;

/**
 * All pointer positions are evaluated against the same original run, including moves back across a
 * station's entire dwell. The other end of the diagonal stays fixed.
 */
public final class SectionEdit {
    private final Result result;
    private final Run original;
    private final Request train;
    private final int leg;
    private final boolean arrival;
    private final SectionSpeed section;

    public SectionEdit(Result result, Run run, int leg, boolean arrival) {
        this.result = result;
        this.original = run;
        this.train = result.request(run);
        this.leg = leg;
        this.arrival = arrival;
        this.section = SectionSpeed.of(result.routes(), result.job().rules(), train, leg);
    }

    public SectionSpeed section() {
        return section;
    }

    public int duration() {
        return original.calls().get(leg + 1).running();
    }

    private int station() {
        return arrival ? leg + 1 : leg;
    }

    public record Change(Request train, Run run) {
        public Job apply(Job job) {
            var trains = new ArrayList<>(job.trains());
            trains.set(run.entry().requestIndex(), train);
            return job.withTrains(trains);
        }
    }

    public int throughSeconds() {
        return train.stops().get(leg + 1).throughSeconds(duration());
    }

    private boolean canAbsorb(boolean translate) {
        return !translate && station() > 0 && station() < train.stops().size() - 1;
    }

    private int additions(boolean stopsHere) {
        var standard = train.stops().get(leg + 1).standard();
        if (standard == null) return 0;
        return standard.additions(
                arrival ? train.stopped(leg) : stopsHere,
                arrival ? stopsHere : train.stopped(leg + 1));
    }

    private int dwell() {
        return train.stops().get(station()).dwell().railwaySeconds();
    }

    // The pointer specifies elapsed time. Subtract applicable supplements before changing pure
    // time.
    public Change drag(int delta, boolean translate) {
        if (delta == 0) return new Change(train, original);
        long wanted = duration() + (arrival ? (long) delta : -(long) delta);
        boolean absorb = canAbsorb(translate);
        int available = duration() + dwell();
        boolean stopping = absorb ? wanted < available : train.stopped(station());
        int extra = additions(stopping);
        int minimum = section.seconds(section.limit()) + extra;
        // A new stop cannot fit without exceeding the permitted speed.
        if (absorb && stopping && minimum >= available && dwell() == 0)
            return new Change(train, original);
        check(minimum <= Interval.MAX, section.label() + " 起停附加后区间用时超出范围");
        int seconds = Math.clamp(wanted, minimum, Interval.MAX);
        if (seconds == duration()) return new Change(train, original);
        return adjust(seconds - extra, absorb ? Math.max(0, available - seconds) : dwell());
    }

    // A numeric speed is just another way to enter the pure running time.
    public Change speed(double kmh, boolean translate) {
        int through = section.seconds(kmh);
        int nextDwell =
                canAbsorb(translate)
                        ? Math.max(0, duration() + dwell() - through - additions(true))
                        : dwell();
        return adjust(through, nextDwell);
    }

    private Change adjust(int through, int nextDwell) {
        var stops = new ArrayList<>(train.stops());
        stops.set(station(), stops.get(station()).withDwell(nextDwell));
        stops.set(leg + 1, stops.get(leg + 1).withThrough(through));
        var edited = revised(stops, 0);
        var times =
                TrainPlanner.runningSeconds(result.routes(), edited, result.job().rules()::speed);
        if ((nextDwell > 0) != (dwell() > 0)) {
            // Keep automatic estimates on untouched legs where a changed stop pattern
            // would retime them. Never overwrite a neighbouring hand-entered standard.
            for (int i = 1; i < times.length; i++) {
                int old = original.calls().get(i).running();
                if (i == leg + 1 || stops.get(i).standard() != null || old == times[i]) continue;
                stops.set(i, stops.get(i).withThrough(old));
                times[i] = old;
            }
        }
        int startShift = 0;
        if (!arrival) {
            startShift = dwell() - nextDwell;
            for (int i = 1; i <= leg + 1; i++)
                startShift += original.calls().get(i).running() - times[i];
        }
        edited = revised(stops, startShift);
        var entry = original.entry();
        var moved =
                new Entry(
                        entry.requestIndex(),
                        entry.requestedDeparture() + startShift,
                        entry.windowDay());
        return new Change(edited, TrainPlanner.run(edited, moved, times));
    }

    private Request revised(List<Stop> stops, int shift) {
        int departure = train.departure() + shift;
        int days = Math.floorDiv(departure, DAY_SECONDS) - train.days().getFirst();
        var dates = train.days();
        var fixed = train.fixed();
        var suspended = train.suspendedDays();
        if (days != 0) {
            check(
                    dates.getFirst() + days >= 0 && dates.getLast() + days < CALENDAR_DAYS,
                    "始发日超出本图日期范围");
            dates = dates.stream().map(d -> d + days).toList();
            if (!suspended.isEmpty()) {
                var shifted = new HashSet<Integer>();
                for (int d : suspended) shifted.add(d + days);
                suspended = shifted;
            }
            if (fixed != null) {
                int n = Math.floorMod(days, 7), mask = fixed.weekdays();
                var changes = new HashMap<Integer, Boolean>();
                fixed.exceptions()
                        .forEach(
                                (d, on) -> {
                                    if (d + days >= 0) changes.put(d + days, on);
                                });
                fixed =
                        new Fixed(
                                fixed.period(), ((mask << n) | (mask >>> (7 - n))) & 127, changes);
            }
        }
        return new Request(
                train.number(),
                train.passenger(),
                train.stock(),
                departure,
                stops,
                train.origin(),
                train.terminal(),
                dates,
                fixed,
                train.route(),
                train.legs(),
                suspended);
    }
}
