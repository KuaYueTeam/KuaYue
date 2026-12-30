package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.time.RailwayClock.SECONDS_PER_SIM_SECOND;

import java.util.*;

/** Derive running times only from the train's own inputs. Checks never change the diagram. */
public final class TrainPlanner {
    private TrainPlanner() {}

    public static Result plan(String source, Line line, Job job) {
        return plan(List.of(new Route(source, line)), job);
    }

    public static Result plan(List<Route> routes, Job job) {
        return planWindow(routes, job, 0);
    }

    /**
     * Verify hand-entered running times on edit and write, even for inactive service days. Existing
     * worksheets can still be opened for correction without changing their times.
     */
    public static Result planForEdit(List<Route> routes, Job job) {
        ServiceCalendar.validate(job);
        var planned = plan(routes, job);
        for (var train : job.trains()) {
            for (int i = 1; i < train.stops().size(); i++) {
                var stop = train.stops().get(i);
                if (stop.standard() == null) continue;
                var section = SectionSpeed.of(routes, job.rules(), train, i - 1);
                int time = stop.standard().through().railwaySeconds();
                check(
                        time >= section.seconds(section.limit()),
                        section.label() + " 纯运行时分过短，均速不得超过 " + section.limit() + " km/h");
            }
        }
        return planned;
    }

    static Result planWindow(List<Route> routes, Job job, int window) {
        validate(routes, job);
        var runs =
                project(
                        routes,
                        job,
                        window,
                        Math.max(0, window - CALENDAR_DAYS),
                        window + CALENDAR_DAYS);
        return new Result(
                routes,
                job,
                runs.stream().filter(r -> r.calls().getLast().arrival() >= 0).toList(),
                SECONDS_PER_SIM_SECOND,
                window);
    }

    static List<Run> project(List<Route> routes, Job job, int window, int from, int until) {
        var runs = new ArrayList<Run>();
        var running = new HashMap<Integer, int[]>();
        for (var entry : job.entries(window, from, until)) {
            var train = job.trains().get(entry.requestIndex());
            var times =
                    running.computeIfAbsent(
                            entry.requestIndex(),
                            k -> runningSeconds(routes, train, job.rules()::speed));
            runs.add(run(train, entry, times));
        }
        return runs;
    }

    static Run run(Request train, Entry entry, int[] times) {
        int time = entry.requestedDeparture();
        var calls = new ArrayList<Call>(times.length);
        for (int i = 0; i < times.length; i++) {
            var stop = train.stops().get(i);
            int arrival = time + times[i];
            time = arrival + stop.dwell().railwaySeconds();
            check(
                    time - entry.requestedDeparture() < CALENDAR_DAYS * DAY_SECONDS,
                    train.number() + " 单趟达到 31 日，请检查运行时分和停时");
            calls.add(new Call(stop.row(), stop.track(), arrival, time, times[i]));
        }
        return new Run(train.number(), calls, entry);
    }

    static int[] runningSeconds(Line line, Request train, double speed) {
        return runningSeconds(List.of(new Route("", line)), train, i -> speed);
    }

    /**
     * Adjacent limits share one through speed at the junction. Keep the original acceleration and
     * braking envelopes, including the approach to a lower limit on the next line.
     */
    static int[] runningSeconds(
            List<Route> routes, Request train, java.util.function.IntToDoubleFunction speed) {
        var stops = train.stops();
        int n = stops.size();
        var stock = train.stock();
        double a = stock.acceleration(), b = stock.braking();
        double[] v = new double[n], d = new double[n], limit = new double[n];
        int[] seconds = new int[n];
        if (!train.origin()) v[0] = stock.speed() / 3.6;
        for (int i = 1; i < n; i++) {
            var leg = train.legs().get(i - 1);
            d[i] = leg.metres(routes.get(leg.route()).line());
            limit[i] = Math.min(stock.speed(), speed.applyAsDouble(leg.route())) / 3.6;
            v[i - 1] = Math.min(v[i - 1], limit[i]);
            if (!train.stopped(i))
                v[i] = Math.min(limit[i], Math.sqrt(v[i - 1] * v[i - 1] + 2 * a * d[i]));
        }
        for (int i = n - 1; i > 0; i--) {
            double w = v[i];
            double u = v[i - 1] = Math.min(v[i - 1], Math.sqrt(w * w + 2 * b * d[i]));
            double peak =
                    Math.min(
                            limit[i],
                            Math.sqrt((2 * a * b * d[i] + b * u * u + a * w * w) / (a + b)));
            var standard = stops.get(i).standard();
            if (standard != null) {
                seconds[i] = standard.running(train.stopped(i - 1), train.stopped(i));
                check(seconds[i] <= Interval.MAX, "区间运行时分超出范围");
            } else {
                double cruise =
                        Math.max(
                                0,
                                d[i]
                                        - (peak * peak - u * u) / (2 * a)
                                        - (peak * peak - w * w) / (2 * b));
                double time = (peak - u) / a + cruise / peak + (peak - w) / b;
                check(time > 0 && time <= 86400, "区间距离或运行时分超出范围");
                seconds[i] = Math.max(1, (int) Math.ceil(time * SECONDS_PER_SIM_SECOND - 1e-8));
            }
        }
        return seconds;
    }
}
