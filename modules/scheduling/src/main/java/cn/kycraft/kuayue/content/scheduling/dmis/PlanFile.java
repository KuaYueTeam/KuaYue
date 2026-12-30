package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import static java.nio.charset.StandardCharsets.UTF_8;


import com.google.gson.Gson;

import java.util.*;

/** Centre sheet codec. This bound limits a complete assembled snapshot, not an individual packet. */
public final class PlanFile {
    public static final int MAX = 16 * 1024 * 1024;
    private static final Gson JSON = new Gson();

    private PlanFile() {}

    public static Train copy(Train t) {
        return JSON.fromJson(JSON.toJson(t), Train.class);
    }

    static boolean same(Train a, Train b) {
        return JSON.toJson(a).equals(JSON.toJson(b));
    }

    /** Reuse a timetable without claiming a previous service's identity or actual reports. */
    public static Train fresh(Train source) {
        return fresh(source, 0);
    }

    /** Daily templates are expressed relative to the original departure day. */
    public static Train template(Train source) {
        return fresh(source, Math.floorDiv(source.start().dep, 1440) * 1440);
    }

    private static Train fresh(Train source, int offset) {
        var t = copy(source);
        t.runKey = "";
        t.serviceDate = "";
        for (var c : t.calls) {
            c.key = "";
            c.outgoing = null;
            c.actual(false);
            c.actualArrived = c.actualDeparted = 0;
            c.move(-offset);
            c.plannedArr = c.arr;
            c.plannedDep = c.dep;
        }
        return t;
    }

    public static byte[] encode(DispatchPlan plan) {
        byte[] data = RailwayNbt.encode("kuayue:daily_plan", plan);
        if (data.length > MAX) throw new IllegalArgumentException("运行图过大");
        return data;
    }

    public static DispatchPlan decode(byte[] data) {
        try {
            if (data.length > MAX) throw new IllegalArgumentException();
            var d = Objects.requireNonNull(RailwayNbt.decode(data, "kuayue:daily_plan", DispatchPlan.class));
            Objects.requireNonNull(d.date);
            normalizeOrders(d);
            Objects.requireNonNull(d.section);
            Objects.requireNonNull(d.sites);
            for (var site : d.sites) {
                Objects.requireNonNull(site);
                Objects.requireNonNull(site.id());
                Objects.requireNonNull(site.name());
                List.copyOf(site.tracks());
                List.copyOf(site.trackIds());
            }
            java.time.LocalDate.parse(d.date);
            int rows = d.sites.size();
            if (rows == 0 || rows > 512) throw new IllegalArgumentException();
            d.routes.validate();
            for (var route : d.routes.paths)
                for (var stop : route.stops())
                    if (stop.row() >= rows)
                        throw new IllegalArgumentException();
            if (d.trains.size() > 4096
                    || d.marks.size() > 500
                    || d.interval < 0
                    || d.interval > 120
                    || d.shift < 0
                    || d.shift > 1) throw new IllegalArgumentException();
            for (int t : d.runningTimes.values())
                if (t <= 0 || t > LIMIT) throw new IllegalArgumentException("区间运行时分无效");
            var all = new ArrayList<>(d.trains);
            var suspended = new TreeMap<String, Period>();
            d.suspended.forEach((key, value) -> {
                if (suspended.putIfAbsent(trainNumber(key), Objects.requireNonNull(value)) != null)
                    throw new IllegalArgumentException("停运车次重复");
            });
            d.suspended = suspended;
            var extra = new TreeMap<String, Extra>();
            d.extra.forEach(
                    (key, value) -> {
                        var number = trainNumber(key);
                        if (!number.equals(trainNumber(value.train().number)) || value.dates() == null
                                || extra.putIfAbsent(number, value) != null)
                            throw new IllegalArgumentException();
                        all.add(value.train());
                    });
            d.extra = extra;
            int minArr = -LIMIT;
            for (var t : all) {
                Objects.requireNonNull(t);
                Objects.requireNonNull(t.runKey);
                Objects.requireNonNull(t.initialNumber);
                t.number = trainNumber(t.number);
                if (!t.initialNumber.isEmpty()) t.initialNumber = trainNumber(t.initialNumber);
                Objects.requireNonNull(t.enginePosition);
                List.of(t.category, t.runningClass, t.timingClass);
                for (var e : t.engines) List.of(e.number(), e.mode(), e.type(), e.from(), e.to());
                if (t.calls.size() < 2
                        || t.calls.size() > 512
                        || t.engine == null
                        || t.hat == null) throw new IllegalArgumentException();
                int prior = minArr;
                for (var c : t.calls) {
                    Objects.requireNonNull(c);
                    Objects.requireNonNull(c.key);
                    if (!c.arrivalNumber.isEmpty()) c.arrivalNumber = trainNumber(c.arrivalNumber);
                    if (!c.departureNumber.isEmpty()) c.departureNumber = trainNumber(c.departureNumber);
                    Objects.requireNonNull(c.line);
                    if (c.dwellMinimum < 0
                            || c.dwellMinimum > LIMIT
                            || c.runMinutes < 0
                            || c.runMinutes > LIMIT
                            || c.earlyLimit < 0
                            || c.earlyLimit > LIMIT
                            || c.row < 0
                            || c.row >= rows
                            || c.arr < minArr
                            || c.arr < prior
                            || c.dep < c.arr
                            || c.dep > LIMIT
                            || c.track == null
                            || c.note == null
                            || c.sectionNote == null
                            || c.halt == null)
                        throw new IllegalArgumentException();
                    prior = c.dep;
                }
            }
            for (var m : d.marks)
                if (m.row < 0
                        || m.row >= rows
                        || m.extendedTo < 0
                        || m.extendedTo > LIMIT
                        || m.extraMinutes < 0
                        || m.extraMinutes > 600
                        || m.from < 0
                        || m.from > m.to
                        || m.to > LIMIT
                        || m.text == null
                        || m.type == null
                        || m.direction == null
                        || m.position == null
                        || m.label == null
                        || m.speed == null
                        || m.fromKm == null
                        || m.toKm == null) throw new IllegalArgumentException();
            for (var w : d.work) List.of(w.train(), w.station(), w.kind(), w.text(), w.track());
            for (var a : d.stock) {
                List.of(a.station(), a.track(), a.model(), a.kind(), a.job(), a.direction());
                if (a.count() < 1 || a.count() > 9999) throw new IllegalArgumentException();
            }
            for (var order : d.orders) {
                Objects.requireNonNull(order.id());
                Objects.requireNonNull(order.text());
                Objects.requireNonNull(order.type());
                List.copyOf(order.receivers());
                Objects.requireNonNull(order.dispatcher());
                Objects.requireNonNull(order.train());
                Objects.requireNonNull(order.engine());
            }
            Map.copyOf(d.notes);
            Map.copyOf(d.labels);
            for (var key : d.labels.keySet())
                if (!key.matches("[0-9]{1,2}:[0-9]{1,2}")) throw new IllegalArgumentException();
            List.copyOf(d.words);
            Set.copyOf(d.options);
            Objects.requireNonNull(d.operator);
            Objects.requireNonNull(d.shadow);
            return d;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("阶段计划数据无效", e);
        }
    }

    /** Give pre-ID orders stable, day-scoped identities without changing their other fields. */
    static void normalizeOrders(DispatchPlan plan) {
        for (int i = 0; i < plan.orders.size(); i++) {
            var order = plan.orders.get(i);
            if (order != null && order.id() == null) {
                var source = plan.date + "/" + i + "/" + JSON.toJson(order);
                plan.orders.set(i, order.withId(UUID.nameUUIDFromBytes(source.getBytes(UTF_8))));
            }
        }
    }
}
