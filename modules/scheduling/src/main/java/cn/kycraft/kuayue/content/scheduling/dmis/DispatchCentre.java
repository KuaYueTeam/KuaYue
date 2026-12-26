package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.train.TrainNumber;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.content.scheduling.diagram.Conflict;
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
    static final long DAY_MILLIS = 86400000L;
    static final int MAX_AUDIT = 500, MAX_MESSAGES = 100;
    private static final String FORMAT = "kuayue:dmis";
    private final transient Map<String, byte[]> editions = new LinkedHashMap<>();
    private final TreeMap<Long, String> dates = new TreeMap<>();
    private ServiceBook services = ServiceBook.empty();
    private final Map<String, DispatchPlan> days = new LinkedHashMap<>();
    private final Map<String, DispatchPlan> original = new LinkedHashMap<>();
    private final Map<UUID, Office> offices = new LinkedHashMap<>();
    private final List<String> audit = new ArrayList<>();
    private String pending;
    private long sequence;
    private transient Runnable dirty = () -> {};
    private transient Timetable.Result loaded;
    private transient String edition;

    private record Position(DispatchPlan day, Train train, int index) {
        Call call() { return train.calls.get(index); }
    }
    private record Stop(UUID site, String key) {}
    private final transient Map<Stop, List<Position>> positions = new HashMap<>();
    private final transient Map<String, String> descriptions = new HashMap<>();
    private final transient Map<UUID, String> desks = new HashMap<>();
    private final transient Map<UUID, PlanUndo> undos = new HashMap<>();
    private transient String tour = "";
    private boolean autoAccept = true;
    private transient long orderChanges;
    long orderChanges() { return orderChanges; }

    void join(UUID disk, LocalDate date, int shift, String user) {
        var next = date + "/" + shift;
        if (!next.equals(tour)) {
            desks.clear();
            undos.clear();
        }
        undos.remove(disk);
        tour = next;
        desks.put(disk, user);
    }

    void leave(UUID disk) { desks.remove(disk); undos.remove(disk); }

    String duty(UUID disk, LocalDate date) {
        return tour.startsWith(date + "/") ? desks.getOrDefault(disk, "") : "";
    }

    private void index(DispatchPlan day, boolean add) {
        for (var train : day.trains)
            for (int i = 0; i < train.calls.size(); i++) {
                var c = train.calls.get(i);
                var key = new Stop(day.sites.get(c.row).id(), c.key);
                if (add) positions.computeIfAbsent(key, unused -> new ArrayList<>()).add(new Position(day, train, i));
                else positions.computeIfPresent(key, (k, list) -> {
                    list.removeIf(p -> p.day == day);
                    return list.isEmpty() ? null : list;
                });
            }
    }

    void acceptance(boolean automatic, String user, long now) {
        if (autoAccept == automatic) return;
        autoAccept = automatic;
        log(now, user + (automatic ? " 自动接受车站报点" : " 手工接受车站报点"));
    }

    boolean includes(UUID site, String key, DispatchPlan day) {
        return positions.getOrDefault(new Stop(site, key), List.of()).stream().anyMatch(p -> p.day == day);
    }

    boolean automatic() { return autoAccept; }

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
        RailwayNbt.check(tag);
        var db = RailwayNbt.model(tag.get("Records"), DispatchCentre.class);
        for (var item : tag.getList("Editions", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) item;
            db.editions.put(entry.getString("Id"), entry.getByteArray("Drawing").clone());
        }
        if (db == null || !db.editions.keySet().containsAll(db.dates.values()))
            throw new IllegalArgumentException("基本图版本缺失");
        for (var day : db.days.values()) {
            PlanFile.normalizeOrders(day);
            PlanFile.decode(PlanFile.encode(day));
            db.index(day, true);
        }
        db.trimAudit();
        for (var office : db.offices.values()) office.trimMessages();
        return db;
    }

    @Override
    public CompoundTag snapshot() {
        var t = new CompoundTag();
        t.putString("Format", FORMAT);
        RailwayNbt.stamp(t);
        t.put("Records", RailwayNbt.fields(this));
        var files = new net.minecraft.nbt.ListTag();
        editions.forEach((id, bytes) -> {
            var entry = new CompoundTag();
            entry.putString("Id", id);
            entry.putByteArray("Drawing", bytes.clone());
            files.add(entry);
        });
        t.put("Editions", files);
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

    private static void validateNumbers(Timetable.Result data) {
        for (var request : data.job().trains()) {
            for (int i = 0; i < request.legs().size(); ++i) {
                var number = request.legs().get(i).number();
                try {
                    TrainNumber.station(number);
                } catch (IllegalArgumentException invalid) {
                    var station = request.station(data.routes(), i);
                    throw new IllegalArgumentException(data.startDate().plusDays(request.days().getFirst())
                            + " 起 " + request.number() + " 在 " + station.name() + " 开出车次 “"
                            + number + "” 无效，" + invalid.getMessage(), invalid);
                }
            }
        }
    }

    /** Receiving a file never changes the timetable on duty. */
    String publish(byte[] file, String author, long now) {
        var result = DiagramFile.readPublished(file);
        validateNumbers(result);
        var problem = Conflict.firstPublicationBlocker(result);
        PlanFile.decode(PlanFile.encode(project(result, result.startDate())));
        if (problem != null)
            throw new IllegalArgumentException("运行图存在冲突 · " + problem.kind().label);
        String id = UUID.nameUUIDFromBytes(file).toString();
        if (!editions.containsKey(id)) {
            editions.put(id, file.clone());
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
            loaded = DiagramFile.readPublished(editions.get(id));
            edition = id;
        }
        return loaded;
    }

    String describe(String id) {
        return descriptions.computeIfAbsent(id, this::description);
    }

    private String description(String id) {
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
        validateNumbers(candidate);
        PlanFile.decode(PlanFile.encode(project(candidate, from)));
        if (Conflict.firstPublicationBlocker(candidate) != null) throw new IllegalArgumentException("启用日期内存在冲突");
        var until = dates.higherKey(from.toEpochDay());
        if (days.keySet().stream().map(LocalDate::parse).anyMatch(date ->
                !date.isBefore(from) && (until == null || date.toEpochDay() < until)))
            throw new IllegalArgumentException("已生成当日或后续日期的运行图，请选择之后的日期");
        var schedule = new TreeMap<>(dates);
        schedule.put(from.toEpochDay(), id);
        var preview = basic(from, id, schedule);
        services.populate(preview, days);
        PlanFile.decode(PlanFile.encode(preview));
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
        var base = basic(date, entry.getValue(), dates);
        var plan = PlanFile.decode(PlanFile.encode(base));
        services.populate(plan, days);
        PlanFile.decode(PlanFile.encode(plan));
        original.put(name, base);
        days.put(name, plan);
        index(plan, true);
        dirty.run();
        return plan;
    }

    DispatchPlan original(String date) {
        return original.get(date);
    }

    private DispatchPlan basic(LocalDate date, String id, TreeMap<Long, String> schedule) {
        var base = project(timetable(id).forDate(date), date);
        base.trains.removeIf(t -> !effective(schedule, t, id));
        // A change of edition must not replace trains already in transit, even if nobody
        // opened the previous day's graph. Runs are bounded by the timetable calendar.
        var prior = new LinkedHashSet<String>();
        for (int i = 1; i <= Timetable.CALENDAR_DAYS; i++) {
            var e = schedule.floorEntry(date.minusDays(i).toEpochDay());
            if (e != null && !id.equals(e.getValue())) prior.add(e.getValue());
        }
        for (var other : prior) {
            var earlier = project(timetable(other).forDate(date), date);
            for (var t : earlier.trains)
                if (effective(schedule, t, other)) base.trains.add(ServiceBook.project(earlier, t, base, 0));
        }
        return base;
    }

    private static boolean effective(TreeMap<Long, String> schedule, Train t, String id) {
        var entry = schedule.floorEntry(LocalDate.parse(t.serviceDate).toEpochDay());
        return entry != null && id.equals(entry.getValue());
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
            d.network.add(route, data.job().rules().speed(data.routes().indexOf(route)));
            var path = new ArrayList<DeskRoutes.Via>();
            for (var station : line.stations()) {
                var site = new Site(station.id(), station.name(),
                        station.tracks().stream().map(Timetable.Track::name).toList(),
                        station.tracks().stream().map(Timetable.Track::id).toList());
                int row = rows.computeIfAbsent(station.id(), id -> d.sites.size());
                if (row == d.sites.size()) d.sites.add(site);
                else d.sites.set(row, StationNetwork.merge(d.sites.get(row), site, route.source()));
                path.add(new DeskRoutes.Via(row, 1, 3));
            }
            if (path.size() > 1) {
                int n = d.routes.paths.size() + 1;
                if (line.available(false))
                    d.routes.paths.add(
                            new DeskRoutes.Route(n, line.pathName() + " 下行 " + n, path, true, StationNetwork.id(line)));
                n = d.routes.paths.size() + 1;
                if (line.available(true))
                    d.routes.paths.add(
                            new DeskRoutes.Route(
                                    n, line.pathName() + " 上行 " + n, path.reversed(), true, StationNetwork.id(line)));
            }
        }
        long offset =
                Math.multiplyExact(date.toEpochDay() - data.startDate().toEpochDay(), 86400L);
        long endOffset = Math.addExact(offset, 86400L);
        for (var run : data.runs()) {
            var calls = run.calls();
            if (calls.getFirst().departure() >= endOffset
                    || calls.getLast().arrival() < offset) continue;
            var request = data.request(run);
            var train = new Train(run.number());
            train.serviceDate = data.firstDate(run).toString();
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
                if (i > 0 && i < calls.size() - 1) {
                    var in = request.legs().get(i - 1);
                    var entering = data.routes().get(in.route()).line().stations().get(in.to());
                    var leaving = data.routes().get(leg.route()).line().stations().get(leg.from());
                    c.mainTracks = mainTracks(entering, in.up(), leaving, leg.up());
                }
                c.line = data.routes().get(leg.route()).line().pathName();
                c.arrivalNumber = request.numberAt(Math.max(0, i - 1));
                c.departureNumber = request.numberAt(i);
                c.track = station.tracks().get(stop.track()).name();
                c.stock = station.tracks().get(stop.track()).id();
                c.runMinutes = stop.running() / 60;
                if (i > 0) {
                    var incoming = request.legs().get(i - 1);
                    var route = data.routes().get(incoming.route());
                    train.end().path = StationNetwork.id(route.line());
                    train.end().outgoing = new IntervalPath(train.end().path, c.key, route.reverse(incoming.up()));
                    var edge = d.network.resolve(d, train.end().row, c.row, train.end().path).getFirst();
                    d.runningTimes.putIfAbsent(edge.key(), Math.max(1, Math.ceilDiv(stop.running(), 60)));
                }
                train.calls.add(c);
            }
            d.trains.add(train);
        }
        return d;
    }

    static Set<UUID> mainTracks(Timetable.Station incoming, boolean upIn, Timetable.Station outgoing, boolean upOut) {
        if (!incoming.id().equals(outgoing.id()) || incoming.main(upIn) < 0 || outgoing.main(upOut) < 0)
            return Set.of();
        var ids = new LinkedHashSet<UUID>();
        ids.addAll(incoming.mainTracks());
        ids.addAll(outgoing.mainTracks());
        return Set.copyOf(ids);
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
        commit(submitted, expected, author, now, false);
    }

    void adjust(UUID desk, DispatchPlan next, long expected, String user, long now, boolean reversible) {
        var previous = days.get(next.date);
        commit(next, expected, user, now);
        remember(desk, previous, next, reversible);
    }

    private void remember(UUID desk, DispatchPlan previous, DispatchPlan next, boolean reversible) {
        var delta = new PlanUndo(previous, next);
        if (delta.empty()) return;
        if (reversible) undos.put(desk, delta);
        else undos.remove(desk);
    }

    void undoDeletion(UUID desk, DispatchPlan day, String user, long now) {
        var delta = undos.get(desk);
        if (delta == null || !delta.singleDeletion()) throw new IllegalArgumentException("没有可撤销的删除");
        undo(desk, day, user, now);
    }

    void undo(UUID desk, DispatchPlan day, String user, long now) {
        var adjustment = undos.get(desk);
        if (adjustment == null) throw new IllegalArgumentException("没有可回退的调整");
        commit(adjustment.apply(day), day.revision, user, now, true);
        undos.remove(desk);
    }

    void split(UUID desk, DispatchPlan day, String run, String key, String author, long now) {
        var next = PlanFile.decode(PlanFile.encode(day));
        var head = next.trains.stream().filter(t -> t.runKey.equals(run)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("请重新选择运行线"));
        int at = 1;
        while (at < head.calls.size() - 1 && !head.calls.get(at).key.equals(key)) at++;
        if (at >= head.calls.size() - 1) throw new IllegalArgumentException("请选择中间站");
        var boundary = head.calls.get(at);
        if (boundary.actualDeparted != 0)
            throw new IllegalArgumentException(day.sites.get(boundary.row).name() + " 已报发点，不能分割");
        var tail = PlanFile.copy(head);
        tail.runKey = UUID.randomUUID().toString();
        tail.calls.subList(0, at).clear();
        tail.origin = true;
        var departure = tail.start();
        departure.key = UUID.randomUUID().toString();
        departure.actualArrived = 0;
        departure.actualArrival = false;
        departure.arr = departure.dep;
        departure.plannedArr = departure.plannedDep;
        departure.arrSecond = departure.depSecond;
        head.calls.subList(at + 1, head.calls.size()).clear();
        head.terminal = true;
        boundary.dep = boundary.arr;
        boundary.plannedDep = boundary.plannedArr;
        boundary.depSecond = boundary.arrSecond;
        next.trains.add(tail);
        commit(next, day.revision, author, now, true);
        remember(desk, day, next, true);
    }

    // Only split and undo construct their entire input at the centre.
    private void commit(DispatchPlan submitted, long expected, String author, long now, boolean internal) {
        var old = days.get(submitted.date);
        if (old == null || old.revision != expected || !old.sites.equals(submitted.sites))
            throw new IllegalArgumentException("运行图已有变更，请重新读取");
        submitted.network = old.network;
        var timings = new HashSet<String>();
        for (var link : old.network.links()) timings.add(link.key());
        if (!timings.containsAll(submitted.runningTimes.keySet()))
            throw new IllegalArgumentException("区间运行时分与当前径路不符");
        submitted.platformSeconds = old.platformSeconds;
        submitted.section = old.section;
        submitted.operator = old.operator;
        submitted.shadow = old.shadow;
        submitted.shift = old.shift;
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
        Map<String, String> owner = new HashMap<>();
        Map<String, String> runs = new HashMap<>();
        for (var t : old.trains) {
            runs.put(t.runKey, t.serviceDate);
            for (var c : t.calls) {
                before.put(c.key, c);
                owner.put(c.key, t.runKey);
            }
        }
        Set<String> seen = new HashSet<>();
        for (var t : submitted.trains) {
            var start = runs.remove(t.runKey);
            if (start == null && internal) start = t.serviceDate;
            if (start == null) {
                t.runKey = UUID.randomUUID().toString();
                start = LocalDate.parse(submitted.date).plusDays(Math.floorDiv(t.start().dep, 1440)).toString();
            }
            t.serviceDate = start;
            long last = Long.MIN_VALUE;
            for (int i = 0; i < t.calls.size(); i++) {
                var c = t.calls.get(i);
                if (!internal) {
                    if (!owner.containsKey(c.key) || before.get(c.key).row != c.row)
                        c.key = UUID.randomUUID().toString();
                    else if (!t.runKey.equals(owner.get(c.key))) throw new IllegalArgumentException("经停列车已变化");
                }
                if (!seen.add(c.key)) throw new IllegalArgumentException("重复经停记录");
                Call prior = before.get(c.key);
                if (c.arrSecond < 0 || c.arrSecond > 59 || c.depSecond < 0 || c.depSecond > 59)
                    throw new IllegalArgumentException("请核对到发秒数");
                if (!internal && prior != null
                        && (c.arrSecond != prior.arrSecond || c.depSecond != prior.depSecond))
                    throw new IllegalArgumentException("秒值与原始时刻不符");
                if (prior != null
                        && (prior.actualArrived != 0 && (prior.arr != c.arr || prior.row != c.row)
                                || prior.actualDeparted != 0
                                        && (prior.dep != c.dep || prior.row != c.row)))
                    throw new IllegalArgumentException("已报点的时刻不可移动");
                if (!internal && prior != null && prior.outgoing != null && i + 1 < t.calls.size()
                        && prior.outgoing.nextKey().equals(t.calls.get(i + 1).key)
                        && prior.row == c.row && before.get(prior.outgoing.nextKey()).row == t.calls.get(i + 1).row)
                    c.path = prior.path;
                else if (!internal && prior != null && Objects.equals(c.path, prior.path)) c.path = null;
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
            submitted.network.bind(submitted, t);
        }
        for (var c : before.values())
            if (!seen.contains(c.key) && (c.actualArrived != 0 || c.actualDeparted != 0))
                throw new IllegalArgumentException("不能删除已经报点的经停");
        submitted.revision = old.revision + 1;
        var update = services.stage(days, original, old, submitted);
        services = update.book();
        for (var page : update.pages().values()) {
            index(days.put(page.date, page), false);
            index(page, true);
        }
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
            if (number == null) return false;
            var n = TrainNumber.normalize(number);
            return in.equals(n) || out.equals(n);
        }
    }

    public static final class Batch {
        public UUID id = UUID.randomUUID(), order;
        public String author = "", signer = "", section = "", category = "阶段计划", body = "";
        public long sent, received, signed, start, end, revision;
        public Map<String, Visit> entries = new LinkedHashMap<>();
        public Map<String, Visit> replaced = new LinkedHashMap<>();
        public Map<String, Visit> withdrawn = new LinkedHashMap<>();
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

        static final int ARR = 1, DEP = 2, IN = 4, OUT = 8, TRACK = 16, NOTE = 32;
        public String source = "";
        public long sequence, version;
        public int edits;
        public UUID submission, terminal;
        public boolean conflict;

        public Event() {}

        void checkTimes() {
            if (departed != 0 && departed < arrived) throw new IllegalArgumentException("请核对到发顺序");
        }

        void manual(Event prior) {
            submission = UUID.randomUUID();
            if (prior == null) prior = new Event();
            version = prior.version;
            if (arrived != prior.arrived) edits |= ARR;
            if (departed != prior.departed) edits |= DEP;
            if (!in.equals(prior.in)) edits |= IN;
            if (!out.equals(prior.out)) edits |= OUT;
            if (!track.equals(prior.track)) edits |= TRACK;
            if (!note.equals(prior.note)) edits |= NOTE;
            checkTimes();
        }

        // A fresh detection may extend an earlier report, but never erase a correction.
        void preserve(Event prior, int mask) {
            if ((mask & ARR) != 0) arrived = prior.arrived;
            if ((mask & DEP) != 0) departed = prior.departed;
            if ((mask & IN) != 0) in = prior.in;
            if ((mask & OUT) != 0) out = prior.out;
            if ((mask & TRACK) != 0) track = prior.track;
            if ((mask & NOTE) != 0) note = prior.note;
            if ((mask & (ARR | DEP)) != 0) through = arrived != 0 && arrived == departed;
        }
    }

    public static final class Office {
        public String name = "";
        public List<Batch> mail = new ArrayList<>();
        public Map<String, Visit> signed = new LinkedHashMap<>();
        public Map<String, Event> events = new LinkedHashMap<>();
        final Set<UUID> submissions = new HashSet<>();
        final Map<String, Long> observed = new HashMap<>();
        final Set<String> pending = new LinkedHashSet<>();
        transient long changes, mailVersion;
        transient int receivedThrough;
        void mailChanged() {
            changes++;
            mailVersion++;
        }
        private transient Map<UUID, Batch> orders;

        Batch order(UUID revision) {
            if (orders == null) {
                orders = new HashMap<>();
                for (var batch : mail) if (batch.order != null) orders.put(batch.order, batch);
            }
            return orders.get(revision);
        }
        public List<String> messages = new ArrayList<>();
        private final Map<String, Visit> issued = new LinkedHashMap<>();
        private final Map<String, UUID> releases = new LinkedHashMap<>();

        void addMessage(String message) {
            changes++;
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
            // A signature or supersession changes a batch in place. Events, in contrast, are
            // replaced at commit time, so an offline copy can retain the old event objects.
            var snapshot = copy.frozenMail();
            snapshot.events.putAll(events);
            return snapshot;
        }

        private Office frozenMail() {
            return JSON.fromJson(JSON.toJson(this), Office.class);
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

    /** Compare both old and new times, strictly within the requested set of recipients. */
    int issue(
            DispatchPlan plan, Set<UUID> selected, long from, long until, String author, long now) {
        var result = requestRelease(plan, selected, from, until, author, now);
        if (result.pending != null) throw new IllegalArgumentException(result.pending.page().rows().getFirst());
        return result.count;
    }

    record Release(int count, ReleaseCheck.Pending pending) {}

    Release requestRelease(DispatchPlan plan, Set<UUID> selected, long from, long until, String author, long now) {
        var problems = review(plan, selected, from, until, 0);
        if (!problems.rows().isEmpty())
            return new Release(0, new ReleaseCheck.Pending(UUID.randomUUID(), plan, plan.revision,
                    Set.copyOf(selected), from, until, author, problems));
        return new Release(release(plan, selected, from, until, author, now), null);
    }

    ReleaseCheck.Page review(DispatchPlan plan, Set<UUID> selected, long from, long until, int page) {
        if (days.get(plan.date) != plan) throw new IllegalArgumentException("请重新核对当日图");
        if (selected.isEmpty() || until <= from || until - from > DAY_MILLIS
                || !plan.sites.stream().map(Site::id).toList().containsAll(selected))
            throw new IllegalArgumentException("请核对收件站和时间");
        var edition = dates.floorEntry(LocalDate.parse(plan.date).toEpochDay());
        return new ReleaseCheck(timetable(edition.getValue()), plan, selected, from, until).page(page);
    }

    int confirm(ReleaseCheck.Pending review, String token, String author, long now) {
        if (review == null || !review.matches(token, days.get(review.plan().date), author))
            throw new IllegalArgumentException("下达内容已变化，请重新核对");
        log(now, author + " 确认冲突后下达 " + review.plan().date + " 第 " + review.revision() + " 版");
        return release(review.plan(), review.selected(), review.start(), review.end(), author, now);
    }

    private int release(DispatchPlan plan, Set<UUID> selected, long from, long until, String author, long now) {
        if (selected.isEmpty() || until <= from || until - from > DAY_MILLIS)
            throw new IllegalArgumentException("请核对收件站和时间");
        if (days.get(plan.date) != plan) throw new IllegalArgumentException("请重新核对当日图");
        var visits = new LinkedHashMap<UUID, Map<String, Visit>>();
        for (var site : plan.sites) visits.put(site.id(), new LinkedHashMap<>());
        if (!visits.keySet().containsAll(selected)) throw new IllegalArgumentException("台区外车站");
        var omitted = new HashSet<String>();
        for (var t : plan.trains) {
            if (plan.suspended(t) || plan.options.contains("保密/" + t.number)) {
                for (var c : t.calls) omitted.add(c.key);
                continue;
            }
            for (int i = 0; i < t.calls.size(); i++) {
                var c = t.calls.get(i);
                var v = visit(plan, t, i);
                var station = plan.sites.get(c.row);
                visits.get(station.id()).put(v.key, v);
            }
        }
        int count = 0;
        for (var site : plan.sites) {
            if (!selected.contains(site.id())) continue;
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
                if (old.dep < from || old.arr >= until) continue;
                var next = current.get(old.key);
                if (next == null ? services.removed(old.key) || omitted.contains(old.key)
                                || positions.getOrDefault(new Stop(site.id(), old.key), List.of()).stream()
                                        .anyMatch(p -> p.day.suspended(p.train)
                                                || !visit(p.day, p.train, p.index).equals(old))
                        : next.dep < from || next.arr >= until)
                    batch.removed.add(old.key);
            }
            if (selected.contains(site.id()))
                for (var v : current.values()) {
                    if (v.dep < from || v.arr >= until || v.equals(office.issued.get(v.key)))
                        continue;
                    var replaced = office.issued.get(v.key);
                    if (replaced != null) batch.replaced.put(v.key, replaced);
                    batch.entries.put(v.key, v);
                }
            if (batch.entries.isEmpty() && batch.removed.isEmpty()) continue;
            batch.entries.keySet().forEach(k -> office.replace(k, batch));
            batch.removed.forEach(
                    k -> {
                        office.replace(k, batch);
                        batch.withdrawn.put(k, office.issued.remove(k));
                    });
            office.issued.putAll(batch.entries);
            office.mailChanged();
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
        if (order != null && station(site).order(order) != null)
            return;
        if (text.isBlank() || text.length() > 4096) throw new IllegalArgumentException("请核对正文");
        var batch = new Batch();
        batch.author = author;
        batch.section = section;
        batch.sent = now;
        batch.category = category;
        batch.order = order;
        batch.body = text;
        station(site).mailChanged();
        station(site).mail.add(batch);
        if (order != null) {
            station(site).orders.put(order, batch);
            orderChanges++;
        }
        log(now, author + " 发送" + category);
    }

    boolean receive(UUID site, long stamp) {
        boolean changed = false;
        var office = station(site);
        for (var b : office.mail.subList(office.receivedThrough, office.mail.size()))
            if (b.received == 0 && !b.obsolete()) {
                b.received = stamp;
                if (b.order != null) orderChanges++;
                changed = true;
            }
        office.receivedThrough = office.mail.size();
        if (changed) office.mailChanged();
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
        office.mailChanged();
        batch.signer = signer;
        batch.signed = now;
        if (batch.order != null) orderChanges++;
        log(now, signer + " 签收 " + id);
    }

    /** Only real reports from the preceding and following visits can populate the two columns. */
    Map<String, DeskConnection.Neighbour> adjacent(UUID site) {
        Map<String, DeskConnection.Neighbour> out = new HashMap<>();
        for (var key : station(site).signed.keySet())
            for (var position : positions.getOrDefault(new Stop(site, key), List.of())) {
                int i = position.index;
                var calls = position.train.calls;
                // A hand-drawn segment may cross unplotted stations. Only a single
                // measured interval can supply the adjacent-station journal fields.
                long before = i == 0 || calls.get(i - 1).outgoing == null
                        ? 0 : calls.get(i - 1).actualDeparted;
                long after = i + 1 == calls.size() || calls.get(i).outgoing == null
                        ? 0 : calls.get(i + 1).actualArrived;
                if (before != 0 || after != 0) out.put(key, new DeskConnection.Neighbour(before, after));
            }
        return out;
    }

    enum Result { APPLIED, DUPLICATE, CONFLICT }

    Result report(UUID site, Event event) {
        return report(site, event, false);
    }

    Result report(UUID site, Event incoming, boolean dispatcher) {
        var office = station(site);
        var prior = office.events.get(incoming.key);
        boolean manual = incoming.submission != null;
        boolean automatic = !incoming.source.isBlank();
        if (manual && office.submissions.contains(incoming.submission)) return Result.DUPLICATE;
        if (manual && incoming.version != (prior == null ? 0 : prior.version)) return Result.CONFLICT;
        if (automatic && office.observed.getOrDefault(incoming.source, -1L) >= incoming.sequence && !manual)
            return Result.DUPLICATE;
        var e = JSON.fromJson(JSON.toJson(incoming), Event.class);
        if (prior != null) {
            if (automatic && !prior.source.isEmpty() && !prior.source.equals(e.source)) return Result.CONFLICT;
            if (!manual && !automatic && e.changed == prior.changed && e.arrived == prior.arrived
                    && e.departed == prior.departed && e.left == prior.left) return Result.DUPLICATE;
            if (manual && !automatic) e.preserve(prior, ~e.edits);
            else e.preserve(prior, prior.edits & ~e.edits);
            e.edits |= prior.edits;
            if (prior.entered != 0) e.entered = prior.entered;
            if (prior.left != 0) e.left = prior.left;
            if (e.stock.isBlank()) e.stock = prior.stock;
            if (!automatic) {
                e.source = prior.source;
                e.sequence = prior.sequence;
            }
            if (!manual) e.submission = prior.submission;
        }
        if (e.departed != 0 && e.departed < e.arrived) return Result.CONFLICT;
        if (prior != null) audit.add("更正前 " + JSON.toJson(prior));
        if (manual) office.submissions.add(e.submission);
        if (automatic) office.observed.merge(e.source, e.sequence, Math::max);
        e.version = (prior == null ? 0 : prior.version) + 1;
        office.changes++;
        office.events.put(e.key, e);
        if (dispatcher || autoAccept && !office.pending.contains(e.key)) apply(site, e);
        else if (positions.containsKey(new Stop(site, e.key))) office.pending.add(e.key);
        log(e.changed, e.operator + " 报点 " + e.in + " " + e.out + " " + e.note);
        return Result.APPLIED;
    }

    void accept(UUID site, String key, long version, String user, long now) {
        var office = station(site);
        var e = office.events.get(key);
        if (e == null || e.version != version || !office.pending.contains(key)
                || !positions.containsKey(new Stop(site, key)))
            throw new IllegalArgumentException("本站报点已变化，请重新核对");
        apply(site, e);
        log(now, user + " 接受报点 " + e.in + " " + e.out);
    }

    private void apply(UUID site, Event e) {
        station(site).pending.remove(e.key);
        for (var p : positions.getOrDefault(new Stop(site, e.key), List.of())) {
            var c = p.call();
            if (c.actualArrived == e.arrived && c.actualDeparted == e.departed) continue;
            c.actualArrived = e.arrived;
            c.actualDeparted = e.departed;
            c.actualArrival = e.arrived != 0;
            c.actualDeparture = e.departed != 0;
            p.day.revision++;
            services.record(p.day, p.train);
            for (int n : new int[]{p.index - 1, p.index + 1})
                if (n >= 0 && n < p.train.calls.size())
                    station(p.day.sites.get(p.train.calls.get(n).row).id()).changes++;
        }
    }
}
