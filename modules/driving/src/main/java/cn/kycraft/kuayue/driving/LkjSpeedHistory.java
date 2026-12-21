package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.List;

/** Host-owned distance trace. Runs start at an absolute distance on this trip, in metres. */
public final class LkjSpeedHistory {
    static final int MAX_RUNS = 1024;
    public static final View EMPTY = new View(0, List.of(), false);

    /** An absent control speed (-1) leaves a gap in the red trace only. */
    public record Run(double start, int actual, int control, boolean platform) {
        public Run {
            LkjCurve.nonnegative(start);
            if (actual < 0 || control < -1 || control > LkjCurve.MAX_SPEED_KPH)
                throw new IllegalArgumentException("history speeds");
        }
    }

    public record View(double distance, List<Run> runs, boolean specialLimit) {
        public View {
            LkjCurve.nonnegative(distance);
            runs = List.copyOf(runs);
            if (runs.size() > MAX_RUNS || !runs.isEmpty() && runs.getLast().start >= distance)
                throw new IllegalArgumentException("history window");
        }
    }

    private View view = EMPTY;
    private long previousTick = Long.MIN_VALUE;
    private double previousSpeed;

    public View view() {
        return view;
    }

    void reset() {
        view = EMPTY;
        suspend();
    }

    void suspend() {
        previousTick = Long.MIN_VALUE;
    }

    void sample(long tick, double speed, LkjRuntime runtime, boolean normal, LkjCurve.Point point,
            boolean special) {
        // A host without route files still has adjacent speed samples in degraded operation.
        double travel = runtime == null
                ? LkjRuntime.displacement(previousTick, previousSpeed, tick, speed)
                : runtime.lastDisplacement();
        previousTick = tick;
        previousSpeed = speed;
        // Forward motion already includes both the old signal's remainder and the new
        // section's travelled part. A reversal moves the route but never rewinds this trace.
        advance(normal ? Math.max(0, travel) : Math.abs(travel),
                (int) Math.floor(Math.abs(speed) * 3.6), point, special);
    }

    void advance(double metres, int actual, LkjCurve.Point point, boolean special) {
        double end = view.distance + metres;
        if (!Double.isFinite(end) || end <= view.distance) {
            if (special != view.specialLimit) view = new View(view.distance, view.runs, special);
            return;
        }
        int control = point == null ? -1 : (int) Math.floor(point.allowedSpeedKph());
        boolean platform = LkjSpeedRestriction.platform(point);
        var runs = view.runs;
        var last = runs.isEmpty() ? null : runs.getLast();
        boolean append = last == null || last.actual != actual || last.control != control
                || last.platform != platform;
        double window = LkjPlotAxis.behindMeters();
        int first = 0;
        while (first + 1 < runs.size() && runs.get(first + 1).start <= end - window) first++;
        if (metres >= window) first = runs.size();
        if (append || first > 0) {
            var next = new ArrayList<>(runs.subList(first, runs.size()));
            if (append || next.isEmpty()) {
                double start = view.distance;
                // Bound even rapidly alternating samples while retaining the entire window.
                // Carry sub-interval travel into the next run, never round each tick to pixels.
                if (!next.isEmpty() && start - last.start < window / (MAX_RUNS - 1))
                    start = next.removeLast().start;
                if (next.size() >= MAX_RUNS) next.removeFirst();
                next.add(new Run(start, actual, control, platform));
            }
            runs = next;
        }
        view = new View(end, runs, special);
    }

    void save(CompoundTag tag) {
        if (view.runs.isEmpty()) return;
        var starts = new long[view.runs.size()];
        var values = new int[2 * starts.length];
        for (int i = 0; i < starts.length; i++) {
            var r = view.runs.get(i);
            starts[i] = Double.doubleToLongBits(r.start);
            values[2 * i] = r.actual;
            values[2 * i + 1] = r.platform ? r.control + 1 : -r.control - 1;
        }
        tag.putDouble("HistoryDistance", view.distance);
        tag.putLongArray("HistoryStarts", starts);
        tag.putIntArray("HistorySpeeds", values);
    }

    void restore(CompoundTag tag) {
        var starts = tag.getLongArray("HistoryStarts");
        var values = tag.getIntArray("HistorySpeeds");
        if (starts.length == 0 || starts.length > MAX_RUNS || values.length != 2 * starts.length)
            return;
        try {
            var runs = new ArrayList<Run>();
            for (int i = 0; i < starts.length; i++) {
                double start = Double.longBitsToDouble(starts[i]);
                if (!runs.isEmpty() && start <= runs.getLast().start) return;
                int value = values[2 * i + 1];
                runs.add(new Run(start, values[2 * i], Math.abs(value) - 1, value > 0));
            }
            view = new View(tag.getDouble("HistoryDistance"), runs, false);
        } catch (IllegalArgumentException invalid) {
            // A corrupt display trace cannot interfere with restoring the position or controls.
            reset();
        }
    }
}
