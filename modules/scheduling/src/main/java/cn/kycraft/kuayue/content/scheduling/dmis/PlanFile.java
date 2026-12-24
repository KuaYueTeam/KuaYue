package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import static java.nio.charset.StandardCharsets.UTF_8;

import cn.kycraft.kuayue.storage.WorkVolume;

import com.google.gson.Gson;

import java.io.IOException;
import java.util.*;

/** A desk is local to its disk. Opening a second window must not silently overwrite edits. */
public final class PlanFile {
    public static final String PATH = "DMIS/郑南台/阶段计划.json";
    public static final int MAX = 512 * 1024;
    private static final Gson JSON = new Gson();
    private final WorkVolume disk;
    private byte[] previous;

    public PlanFile(WorkVolume disk) {
        this.disk = disk;
    }

    public byte[] load() throws IOException {
        if (!disk.paths().contains(PATH)) disk.write(PATH, encode(Zhengnan.sample()));
        byte[] data = disk.read(PATH);
        decode(data);
        return previous = data;
    }

    public void save(byte[] data) throws IOException {
        decode(data);
        if (previous == null || !Arrays.equals(previous, disk.read(PATH)))
            throw new IOException("运行图已由其他用户修改，请重新打开");
        disk.write(PATH, data);
        previous = data;
    }

    public static Train copy(Train t) {
        return JSON.fromJson(JSON.toJson(t), Train.class);
    }

    public static boolean fits(DispatchPlan plan) {
        return JSON.toJson(plan).getBytes(UTF_8).length <= MAX;
    }

    public static byte[] encode(DispatchPlan plan) {
        byte[] data = JSON.toJson(plan).getBytes(UTF_8);
        if (data.length > MAX) throw new IllegalArgumentException("运行图过大");
        return data;
    }

    public static DispatchPlan decode(byte[] data) {
        try {
            if (data.length > MAX) throw new IllegalArgumentException();
            var d = Objects.requireNonNull(JSON.fromJson(new String(data, UTF_8), DispatchPlan.class));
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
            int rows = d.online() ? d.sites.size() : ROWS.size();
            if (rows > 512) throw new IllegalArgumentException();
            d.routes.validate();
            for (var route : d.routes.paths)
                for (var stop : route.stops())
                    if (stop.row() >= rows
                            || !d.online()
                                    && first(stop.row()) != first(route.stops().getFirst().row()))
                        throw new IllegalArgumentException();
            if (d.trains.size() > 500
                    || d.marks.size() > 500
                    || d.times.length != rows
                    || d.interval < 0
                    || d.interval > 120
                    || d.shift < 0
                    || d.shift > 1) throw new IllegalArgumentException();
            for (int t : d.times)
                if (t < 0 || t > (d.online() ? 44640 : 600)) throw new IllegalArgumentException();
            var all = new ArrayList<>(d.trains);
            d.suspended.forEach(
                    (key, value) -> {
                        trainNumber(key);
                        Objects.requireNonNull(value);
                    });
            d.extra.forEach(
                    (key, value) -> {
                        if (!key.equals(value.train().number) || value.dates() == null)
                            throw new IllegalArgumentException();
                        all.add(value.train());
                    });
            int minArr = d.online() ? -1440 : 0;
            for (var t : all) {
                Objects.requireNonNull(t);
                Objects.requireNonNull(t.runKey);
                Objects.requireNonNull(t.initialNumber);
                trainNumber(t.number);
                Objects.requireNonNull(t.enginePosition);
                List.of(t.category, t.runningClass, t.timingClass);
                for (var e : t.engines) List.of(e.number(), e.mode(), e.type(), e.from(), e.to());
                if (t.calls.size() < 2
                        || t.calls.size() > (d.online() ? 512 : rows)
                        || t.engine == null
                        || t.hat == null) throw new IllegalArgumentException();
                int prior = minArr, last = -1;
                for (var c : t.calls) {
                    Objects.requireNonNull(c);
                    Objects.requireNonNull(c.key);
                    Objects.requireNonNull(c.arrivalNumber);
                    Objects.requireNonNull(c.departureNumber);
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
                            || c.dep > (d.online() ? 32 * 1440 : LIMIT)
                            || c.track == null
                            || c.note == null
                            || c.sectionNote == null
                            || c.halt == null
                            || !d.online()
                                    && last >= 0
                                    && (first(last) != first(c.row)
                                            || last == c.row
                                            || t.up() != (last > c.row)))
                        throw new IllegalArgumentException();
                    prior = c.dep;
                    last = c.row;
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
