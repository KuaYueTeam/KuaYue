package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile;
import cn.kycraft.kuayue.content.scheduling.diagram.Timetable;
import cn.kycraft.kuayue.storage.ServerRacks;
import cn.kycraft.kuayue.time.RailwayClock;

import com.google.gson.Gson;

import net.minecraft.nbt.CompoundTag;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** Persistent state for one physical centre. All mutations run on the server thread. */
public final class DispatchCentre implements ServerRacks.Database {
    static final Gson JSON = new Gson();
    static final String SERVICE = "dmis";
    static final long DAY = 86400000L;
    static final int MAX_AUDIT = 500, MAX_MESSAGES = 100;
    private static final String FORMAT = "kuayue:dmis/1";
    private final Map<String, String> editions = new LinkedHashMap<>();
    private final TreeMap<Long, String> dates = new TreeMap<>();
    private final Map<String, DispatchPlan> days = new LinkedHashMap<>();
    private final Map<String, DispatchPlan> original = new LinkedHashMap<>();
    private final Map<UUID, Office> offices = new LinkedHashMap<>();
    private final List<String> audit = new ArrayList<>();
    private String pending;
    private long sequence;
    private transient Runnable dirty = () -> {};
    private transient Timetable.Result loaded;
    private transient String edition;

    static DispatchCentre get(ServerRacks.Rack rack) {
        var db = rack.database(SERVICE, DispatchCentre.class, DispatchCentre::read);
        db.dirty = rack::changed;
        return db;
    }

    /**
     * Read an independent snapshot; the caller only replaces the service after a complete decode.
     */
    public static DispatchCentre read(CompoundTag tag) {
        if (tag.isEmpty()) return new DispatchCentre();
        if (!FORMAT.equals(tag.getString("Format"))) throw new IllegalArgumentException("中心数据版本不符");
        var db =
                JSON.fromJson(
                        new String(tag.getByteArray("Records"), StandardCharsets.UTF_8),
                        DispatchCentre.class);
        if (db == null || !db.editions.keySet().containsAll(db.dates.values()))
            throw new IllegalArgumentException("基本图版本缺失");
        for (var day : db.days.values()) {
            PlanFile.normalizeOrders(day);
            PlanFile.decode(PlanFile.encode(day));
        }
        db.trimAudit();
        for (var office : db.offices.values()) office.trimMessages();
        return db;
    }

    @Override
    public CompoundTag snapshot() {
        var t = new CompoundTag();
        t.putString("Format", FORMAT);
        t.putByteArray("Records", JSON.toJson(this).getBytes(StandardCharsets.UTF_8));
        return t;
    }

    static long midnight(String date) {
        return LocalDate.parse(date).atStartOfDay(RailwayClock.ZONE).toInstant().toEpochMilli();
    }

    static String date(long stamp) {
        return Instant.ofEpochMilli(stamp).atZone(RailwayClock.ZONE).toLocalDate().toString();
    }

    private static String key(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    void log(long stamp, String op) {
        audit.add(stamp + " " + op);
        trimAudit();
        sequence++;
        dirty.run();
    }

    private void trimAudit() {
        if (audit.size() > MAX_AUDIT) audit.subList(0, audit.size() - MAX_AUDIT).clear();
    }

    int auditCount() {
        return audit.size();
    }

    long version() {
        return sequence;
    }

    String pending() {
        return pending;
    }

    List<String> audit() {
        return audit.subList(Math.max(0, audit.size() - 50), audit.size());
    }

    Set<String> versions() {
        return Collections.unmodifiableSet(editions.keySet());
    }

    /** Receiving a file never changes the timetable on duty. */
    String publish(byte[] file, String author, long now) {
        var result = DiagramFile.readSaved(file);
        var problems = result.conflicts();
        PlanFile.decode(PlanFile.encode(project(result, result.startDate())));
        if (!problems.isEmpty())
            throw new IllegalArgumentException("运行图存在冲突 · " + problems.getFirst().kind().label);
        String id = UUID.nameUUIDFromBytes(file).toString();
        if (!editions.containsKey(id)) {
            editions.put(id, new String(file, StandardCharsets.UTF_8));
            pending = id;
            log(
                    now,
                    author
                            + " 发布基本图 "
                            + result.routes().getFirst().line().name()
                            + " "
                            + id.substring(0, 8));
        }
        return id;
    }

    private Timetable.Result timetable(String id) {
        if (!editions.containsKey(id)) throw new IllegalArgumentException("请选择已发布的基本图");
        if (!id.equals(edition)) {
            loaded = DiagramFile.readSaved(editions.get(id).getBytes(StandardCharsets.UTF_8));
            edition = id;
        }
        return loaded;
    }

    String describe(String id) {
        var result = timetable(id);
        return result.job().date()
                + " "
                + String.join(
                        "、", result.routes().stream().map(r -> r.line().name()).distinct().toList())
                + " "
                + result.job().trains().size()
                + " 列";
    }

    void enable(String id, LocalDate from, String operator, long stamp) {
        var candidate = timetable(id).forDate(from);
        PlanFile.decode(PlanFile.encode(project(candidate, from)));
        if (!candidate.conflicts().isEmpty()) throw new IllegalArgumentException("启用日期内存在冲突");
        if (days.containsKey(from.toString()))
            throw new IllegalArgumentException("当日图已经生成，请选择后续日期");
        dates.put(from.toEpochDay(), id);
        if (Objects.equals(id, pending)) pending = null;
        log(stamp, operator + " 启用 " + id.substring(0, 8) + " " + from);
    }

    boolean hasDay(LocalDate date) {
        return days.containsKey(date.toString()) || dates.floorKey(date.toEpochDay()) != null;
    }

    DispatchPlan day(LocalDate date) {
        var name = date.toString();
        if (days.containsKey(name)) return days.get(name);
        var entry = dates.floorEntry(date.toEpochDay());
        if (entry == null) throw new IllegalArgumentException("当日尚无启用的基本图");
        var plan = project(timetable(entry.getValue()).forDate(date), date);
        var base = PlanFile.decode(PlanFile.encode(plan));
        // A midnight change of duty must not recreate a train that was already adjusted.
        var previous = days.get(date.minusDays(1).toString());
        if (previous != null) carry(previous, plan);
        // The basic timetable must not inherit yesterday's desk edits.
        base.sites = plan.sites;
        base.times = plan.times.clone();
        PlanFile.decode(PlanFile.encode(plan));
        original.put(name, base);
        days.put(name, plan);
        dirty.run();
        return plan;
    }

    DispatchPlan original(String date) {
        return original.get(date);
    }

    private void carry(DispatchPlan previous, DispatchPlan next) {
        // A removed run may still be present in tomorrow's basic diagram. Its run key,
        // unlike its display number, identifies the same physical service across midnight.
        var oldBase = original.get(previous.date);
        if (oldBase != null) {
            var retained = new HashSet<String>();
            for (var t : previous.trains) retained.add(t.runKey);
            var withdrawn = new HashSet<String>();
            for (var t : oldBase.trains)
                if (t.end().dep >= 1440 && t.start().arr >= 0 && !retained.contains(t.runKey))
                    withdrawn.add(t.runKey);
            next.trains.removeIf(t -> withdrawn.contains(t.runKey));
        }
        for (var t : previous.trains) {
            if (t.end().dep < 1440 || t.start().arr < 0) continue;
            if (previous.suspended(t.number)) {
                next.trains.removeIf(it -> it.runKey.equals(t.runKey));
                continue;
            }
            boolean replaces = next.trains.stream().anyMatch(it -> it.runKey.equals(t.runKey));
            if (!replaces && next.trains.size() >= 500) continue;
            var copy = PlanFile.copy(t);
            for (var c : copy.calls) {
                int row = next.sites.indexOf(previous.sites.get(c.row));
                if (row < 0) {
                    if (next.sites.size() >= 512) {
                        copy = null;
                        break;
                    }
                    next.sites.add(previous.sites.get(c.row));
                    row = next.sites.size() - 1;
                    next.times = Arrays.copyOf(next.times, next.sites.size());
                }
                c.row = row;
                c.move(-1440);
                c.plannedArr -= 1440;
                c.plannedDep -= 1440;
            }
            if (copy == null) continue;
            next.trains.removeIf(it -> it.runKey.equals(t.runKey));
            next.trains.add(copy);
        }
        while (next.trains.size() > 1 && !PlanFile.fits(next)) {
            next.trains.removeLast();
        }
    }

    /**
     * Minutes are the original dispatch editor's coordinate system. Keep both second remainders.
     */
    static DispatchPlan project(Timetable.Result data, LocalDate date) {
        var d = new DispatchPlan();
        d.date = date.toString();
        d.platformSeconds = data.job().rules().platform().railwaySeconds();
        d.section =
                String.join(
                        "、", data.routes().stream().map(r -> r.line().name()).distinct().toList());
        d.routes = new DeskRoutes();
        d.sites = new ArrayList<>();
        var rows = new LinkedHashMap<UUID, Integer>();
        for (var route : data.routes()) {
            var line = route.line();
            var path = new ArrayList<DeskRoutes.Via>();
            for (var station : line.stations()) {
                int row =
                        rows.computeIfAbsent(
                                station.id(),
                                id -> {
                                    d.sites.add(
                                            new Site(
                                                    id,
                                                    station.name(),
                                                    station.tracks().stream()
                                                            .map(Timetable.Track::name)
                                                            .toList(),
                                                    station.tracks().stream()
                                                            .map(Timetable.Track::id)
                                                            .toList()));
                                    return d.sites.size() - 1;
                                });
                path.add(new DeskRoutes.Via(row, 1, 3));
            }
            if (path.size() > 1
                    && path.stream()
                            .map(DeskRoutes.Via::row)
                            .toList()
                            .equals(
                                    path.stream()
                                            .map(DeskRoutes.Via::row)
                                            .sorted()
                                            .distinct()
                                            .toList())) {
                int n = d.routes.paths.size() + 1;
                if (line.available(false))
                    d.routes.paths.add(
                            new DeskRoutes.Route(n, line.name() + " 下行 " + n, path, true));
                n = d.routes.paths.size() + 1;
                if (line.available(true))
                    d.routes.paths.add(
                            new DeskRoutes.Route(
                                    n, line.name() + " 上行 " + n, path.reversed(), true));
            }
        }
        d.times = new int[d.sites.size()];
        long offset =
                Math.multiplyExact(date.toEpochDay() - data.startDate().toEpochDay(), 86400L);
        long endOffset = Math.addExact(offset, 86400L);
        for (var run : data.runs()) {
            var calls = run.calls();
            if (calls.getFirst().departure() >= endOffset
                    || calls.getLast().arrival() < offset) continue;
            var request = data.request(run);
            var train = new Train(run.number());
            train.initialNumber = train.number;
            train.origin = request.origin();
            train.terminal = request.terminal();
            train.passenger = request.passenger();
            train.runKey =
                    key(
                            data.firstDate(run)
                                    + "/"
                                    + request.station(data.routes(), 0).id()
                                    + "/"
                                    + run.number()
                                    + "/"
                                    + Math.floorMod(calls.getFirst().departure(), 86400));
            for (int i = 0; i < calls.size(); i++) {
                var stop = calls.get(i);
                var station = request.station(data.routes(), i);
                var c =
                        new Call(
                                rows.get(station.id()),
                                Math.toIntExact(Math.floorDiv(stop.arrival() - offset, 60L)));
                c.dep =
                        c.plannedDep =
                                Math.toIntExact(Math.floorDiv(stop.departure() - offset, 60L));
                c.arrSecond = Math.floorMod(stop.arrival(), 60);
                c.depSecond = Math.floorMod(stop.departure(), 60);
                c.key = key(train.runKey + "/" + station.id() + "/" + i);
                var leg = request.legs().get(Math.min(i, request.legs().size() - 1));
                c.up = leg.up();
                c.line = data.routes().get(leg.route()).line().name();
                c.arrivalNumber = request.numberAt(Math.max(0, i - 1));
                c.departureNumber = request.numberAt(i);
                c.track = station.tracks().get(stop.track()).name();
                c.runMinutes = stop.running() / 60;
                if (i > 0) {
                    int last = train.end().row;
                    if (Math.abs(last - c.row) == 1)
                        d.times[Math.min(last, c.row)] = Math.max(1, c.runMinutes);
                }
                train.calls.add(c);
            }
            d.trains.add(train);
        }
        return d;
    }

    void handover(DispatchPlan plan, int shift, String operator, long now) {
        if (days.get(plan.date) != plan || shift < 0 || shift > 1)
            throw new IllegalArgumentException("请核对班别");
        if (Objects.equals(plan.operator, operator) && plan.shift == shift) return;
        plan.operator = operator;
        plan.shift = shift;
        plan.revision++;
        log(now, operator + " 第" + (shift + 1) + "班");
    }

    void commit(DispatchPlan submitted, long expected, String author, long now) {
        var old = days.get(submitted.date);
        if (old == null || old.revision != expected || !old.sites.equals(submitted.sites))
            throw new IllegalArgumentException("运行图已有变更，请重新读取");
        submitted.platformSeconds = old.platformSeconds;
        submitted.section = old.section;
        PlanFile.normalizeOrders(submitted);
        Set<UUID> issuedElsewhere = new HashSet<>();
        for (var entry : days.entrySet())
            if (!entry.getKey().equals(submitted.date))
                for (var order : entry.getValue().orders) issuedElsewhere.add(order.id());
        Set<UUID> submittedOrders = new HashSet<>();
        for (var order : submitted.orders)
            if (!submittedOrders.add(order.id()) || issuedElsewhere.contains(order.id()))
                throw new IllegalArgumentException("调度命令签发标识重复，请新建命令");
        Map<String, Call> before = new HashMap<>();
        for (var t : old.trains) for (var c : t.calls) before.put(c.key, c);
        Set<String> seen = new HashSet<>();
        for (var t : submitted.trains) {
            if (t.runKey.isEmpty()) t.runKey = UUID.randomUUID().toString();
            long last = Long.MIN_VALUE;
            for (var c : t.calls) {
                if (c.key.isEmpty()) c.key = UUID.randomUUID().toString();
                if (!seen.add(c.key)) throw new IllegalArgumentException("重复经停记录");
                Call prior = before.get(c.key);
                if (c.arrSecond < 0 || c.arrSecond > 59 || c.depSecond < 0 || c.depSecond > 59)
                    throw new IllegalArgumentException("请核对到发秒数");
                if (prior != null
                        && (c.arrSecond != prior.arrSecond || c.depSecond != prior.depSecond))
                    throw new IllegalArgumentException("秒值与原始时刻不符");
                if (prior != null
                        && (prior.actualArrived != 0 && (prior.arr != c.arr || prior.row != c.row)
                                || prior.actualDeparted != 0
                                        && (prior.dep != c.dep || prior.row != c.row)))
                    throw new IllegalArgumentException("已报点的时刻不可移动");
                c.up = prior == null ? null : prior.up;
                c.line = prior == null ? "" : prior.line;
                c.actualArrived = prior == null ? 0 : prior.actualArrived;
                c.actualDeparted = prior == null ? 0 : prior.actualDeparted;
                c.actualArrival = c.actualArrived != 0;
                c.actualDeparture = c.actualDeparted != 0;
                if (!submitted.tracks(c.row).contains(c.track))
                    throw new IllegalArgumentException(
                            "请核对 " + submitted.sites.get(c.row).name() + " 股道");
                long arr = c.arr * 60L + c.arrSecond, dep = c.dep * 60L + c.depSecond;
                if (arr < last || dep < arr) throw new IllegalArgumentException("到发时刻冲突");
                last = dep;
            }
        }
        for (var c : before.values())
            if (!seen.contains(c.key) && (c.actualArrived != 0 || c.actualDeparted != 0))
                throw new IllegalArgumentException("不能删除已经报点的经停");
        submitted.revision = old.revision + 1;
        days.put(submitted.date, submitted);
        log(now, author + " 调整 " + submitted.date + " 第 " + submitted.revision + " 版");
    }

    public enum Kind {
        ORIGIN,
        TERMINAL,
        STOP,
        THROUGH,
        BOUNDARY
    }

    public record Visit(
            String key,
            String in,
            String out,
            String track,
            long arr,
            long dep,
            Kind kind,
            UUID stock,
            boolean up,
            boolean passenger,
            String line) {
        public boolean relevant(String number) {
            return in.equals(number) || out.equals(number);
        }
    }

    public static final class Batch {
        public UUID id = UUID.randomUUID(), order;
        public String author = "", signer = "", section = "", category = "阶段计划", body = "";
        public long sent, received, signed, start, end, revision;
        public Map<String, Visit> entries = new LinkedHashMap<>();
        public Set<String> removed = new LinkedHashSet<>();
        public Set<String> superseded = new LinkedHashSet<>();

        public boolean current(String key) {
            return !superseded.contains(key);
        }

        public boolean obsolete() {
            return category.equals("阶段计划") && superseded.size() >= entries.size() + removed.size();
        }
    }

    public static final class Event {
        public String key = "", in = "", out = "", track = "", note = "", operator = "", stock = "";
        public long arrived, departed, entered, left, changed;
        public boolean through;

        public Event() {}
    }

    public static final class Office {
        public String name = "";
        public List<Batch> mail = new ArrayList<>();
        public Map<String, Visit> signed = new LinkedHashMap<>();
        public Map<String, Event> events = new LinkedHashMap<>();
        public List<String> messages = new ArrayList<>();
        private final Map<String, Visit> issued = new LinkedHashMap<>();
        private final Map<String, String> issuedDates = new LinkedHashMap<>();
        private final Map<String, UUID> releases = new LinkedHashMap<>();

        void addMessage(String message) {
            messages.add(message);
            trimMessages();
        }

        void trimMessages() {
            if (messages.size() > MAX_MESSAGES)
                messages.subList(0, messages.size() - MAX_MESSAGES).clear();
        }

        // A terminal can identify visits during a network outage only from receipts
        // already committed locally. Never copy an undelivered release from the centre.
        Office receivedCopy() {
            var copy = new Office();
            copy.name = name;
            copy.signed.putAll(signed);
            copy.events.putAll(events);
            int skipMsg = Math.max(0, messages.size() - MAX_MESSAGES);
            copy.messages.addAll(messages.subList(skipMsg, messages.size()));
            for (var b : mail)
                if (b.received != 0) {
                    copy.mail.add(b);
                    b.entries.forEach(
                            (key, visit) -> {
                                if (b.current(key)) {
                                    copy.issued.put(key, visit);
                                    copy.releases.put(key, b.id);
                                }
                            });
                }
            return JSON.fromJson(JSON.toJson(copy), Office.class);
        }

        public Batch lastPlan() {
            for (var item : mail.reversed()) if (item.category.equals("阶段计划")) return item;
            return null;
        }

        public Visit effective(String number, long stamp) {
            Visit found = null;
            for (var v : signed.values()) {
                if (!v.relevant(number)
                        || v.kind == Kind.BOUNDARY
                        || !v.equals(issued.get(v.key))
                        || stamp < v.arr - 3 * 3600000L
                        || stamp > v.dep + 3 * 3600000L) continue;
                // Signing a previous batch with identical times cannot acknowledge its replacement.
                var release = releases.get(v.key);
                if (release == null
                        || mail.reversed().stream()
                                .noneMatch(
                                        b ->
                                                b.id.equals(release)
                                                        && b.signed > 0
                                                        && b.current(v.key)
                                                        && v.equals(b.entries.get(v.key))))
                    continue;
                var e = events.get(v.key);
                if (e != null && e.left > 0) continue;
                if (found != null) return null;
                found = v;
            }
            return found;
        }

        void replace(String key, Batch next) {
            var prior = releases.put(key, next.id);
            if (prior != null)
                for (var item : mail.reversed())
                    if (item.id.equals(prior)) {
                        item.superseded.add(key);
                        break;
                    }
        }
    }

    Office station(UUID id) {
        return offices.computeIfAbsent(Objects.requireNonNull(id), i -> new Office());
    }

    static Visit visit(DispatchPlan plan, Train train, int index) {
        var c = train.calls.get(index);
        boolean first = index == 0, last = index == train.calls.size() - 1;
        String in = c.arrivalNumber, out = c.departureNumber;
        if (train.initialNumber.isEmpty() || !train.initialNumber.equals(train.number))
            in = out = train.number;
        long day = midnight(plan.date);
        long arr = day + 1000L * (60L * c.arr + c.arrSecond),
                dep = day + 1000L * (60L * c.dep + c.depSecond);
        Kind kind =
                first
                        ? (train.origin ? Kind.ORIGIN : Kind.BOUNDARY)
                        : last
                                ? (train.terminal ? Kind.TERMINAL : Kind.BOUNDARY)
                                : arr == dep ? Kind.THROUGH : Kind.STOP;
        return new Visit(
                c.key,
                kind == Kind.ORIGIN ? "" : in,
                kind == Kind.TERMINAL ? "" : out,
                c.track,
                arr,
                dep,
                kind,
                plan.sites.get(c.row).stock(c.track),
                c.up == null ? train.up() : c.up,
                train.passenger,
                c.line);
    }

    /** Form a station-specific difference, including withdrawals outside the new time window. */
    int issue(
            DispatchPlan plan, Set<UUID> selected, long from, long until, String author, long now) {
        if (selected.isEmpty() || until <= from || until - from > DAY)
            throw new IllegalArgumentException("请核对收件站和时间");
        if (days.get(plan.date) != plan) throw new IllegalArgumentException("请重新核对当日图");
        var visits = new LinkedHashMap<UUID, Map<String, Visit>>();
        for (var site : plan.sites) visits.put(site.id(), new LinkedHashMap<>());
        if (!visits.keySet().containsAll(selected)) throw new IllegalArgumentException("台区外车站");
        for (var t : plan.trains) {
            if (plan.suspended(t.number) || plan.options.contains("保密/" + t.number)) continue;
            for (int i = 0; i < t.calls.size(); i++) {
                var c = t.calls.get(i);
                var v = visit(plan, t, i);
                var station = plan.sites.get(c.row);
                if (selected.contains(station.id())
                        && v.dep >= from
                        && v.arr < until
                        && plan.conflict(t, c))
                    throw new IllegalArgumentException(station.name() + " " + v.track + " 股道冲突");
                visits.get(station.id()).put(v.key, v);
            }
        }
        int count = 0;
        for (var site : plan.sites) {
            var office = station(site.id());
            office.name = site.name();
            var current = visits.get(site.id());
            Batch batch = new Batch();
            batch.start = from;
            batch.end = until;
            batch.sent = now;
            batch.author = author;
            batch.section = plan.section;
            batch.revision = plan.revision;
            for (var old : office.issued.values()) {
                if (!plan.date.equals(office.issuedDates.get(old.key))
                        && !current.containsKey(old.key)) continue;
                var next = current.get(old.key);
                if (next == null
                        || (selected.contains(site.id())
                                && !old.equals(next)
                                && (next.dep < from || next.arr >= until)))
                    batch.removed.add(old.key);
            }
            if (selected.contains(site.id()))
                for (var v : current.values()) {
                    if (v.dep < from || v.arr >= until || v.equals(office.issued.get(v.key)))
                        continue;
                    batch.entries.put(v.key, v);
                }
            if (batch.entries.isEmpty() && batch.removed.isEmpty()) continue;
            batch.entries.keySet().forEach(k -> office.replace(k, batch));
            batch.removed.forEach(
                    k -> {
                        office.replace(k, batch);
                        office.issued.remove(k);
                        office.issuedDates.remove(k);
                    });
            office.issued.putAll(batch.entries);
            batch.entries.keySet().forEach(k -> office.issuedDates.put(k, plan.date));
            office.mail.add(batch);
            count++;
        }
        if (count > 0) log(now, author + " 下达计划 " + count + " 站");
        return count;
    }

    void message(UUID site, String category, String section, String author, String text, long now) {
        message(site, category, section, author, text, now, null);
    }

    void message(
            UUID site,
            String category,
            String section,
            String author,
            String text,
            long now,
            UUID order) {
        if (order != null && station(site).mail.stream().anyMatch(b -> order.equals(b.order)))
            return;
        if (text.isBlank() || text.length() > 4096) throw new IllegalArgumentException("请核对正文");
        var batch = new Batch();
        batch.author = author;
        batch.section = section;
        batch.sent = now;
        batch.category = category;
        batch.order = order;
        batch.body = text;
        station(site).mail.add(batch);
        log(now, author + " 发送" + category);
    }

    boolean receive(UUID site, long stamp) {
        boolean changed = false;
        for (var b : station(site).mail)
            if (b.received == 0 && !b.obsolete()) {
                b.received = stamp;
                changed = true;
            }
        if (changed) log(stamp, site + " 收存");
        return changed;
    }

    void sign(UUID site, UUID id, String signer, long now) {
        var office = station(site);
        var batch =
                office.mail.stream()
                        .filter(b -> b.id.equals(id))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("本站未收到该批次"));
        if (batch.signed > 0) return;
        if (batch.received == 0 || batch.obsolete() || signer.isBlank())
            throw new IllegalArgumentException("请核对本站最新收件");
        batch.entries.forEach(
                (k, v) -> {
                    if (batch.current(k)) office.signed.put(k, v);
                });
        for (var k : batch.removed) if (batch.current(k)) office.signed.remove(k);
        batch.signer = signer;
        batch.signed = now;
        log(now, signer + " 签收 " + id);
    }

    /** Only real reports from the preceding and following visits can populate the two columns. */
    Map<String, DeskConnection.Neighbour> adjacent(UUID site) {
        Map<String, DeskConnection.Neighbour> out = new HashMap<>();
        for (var day : days.values())
            for (var train : day.trains) {
                for (int i = 0; i < train.calls.size(); i++) {
                    var call = train.calls.get(i);
                    if (!day.sites.get(call.row).id().equals(site)
                            || !station(site).signed.containsKey(call.key)) continue;
                    long before = i == 0 ? 0 : train.calls.get(i - 1).actualDeparted;
                    long after =
                            i + 1 == train.calls.size() ? 0 : train.calls.get(i + 1).actualArrived;
                    if (before != 0 || after != 0)
                        out.put(call.key, new DeskConnection.Neighbour(before, after));
                }
            }
        return out;
    }

    void report(UUID site, Event event) {
        var office = station(site);
        var original = office.events.get(event.key);
        if (original != null
                && (original.changed > event.changed
                        || JSON.toJson(original).equals(JSON.toJson(event)))) return;
        if (original != null) {
            audit.add("更正前 " + JSON.toJson(original));
            trimAudit();
        }
        office.events.put(event.key, event);
        for (var day : days.values()) {
            boolean changed = false;
            for (var t : day.trains)
                for (var c : t.calls) {
                    if (!c.key.equals(event.key) || !day.sites.get(c.row).id().equals(site))
                        continue;
                    c.actualArrived = event.arrived;
                    c.actualDeparted = event.departed;
                    c.actualArrival = event.arrived != 0;
                    c.actualDeparture = event.departed != 0;
                    changed = true;
                }
            if (changed) day.revision++;
        }
        log(event.changed, event.operator + " 报点 " + event.in + " " + event.out + " " + event.note);
    }
}
