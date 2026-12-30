package cn.kycraft.kuayue.content.scheduling.dmis;

import net.minecraft.resources.ResourceLocation;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.SchedulingSoftware.*;

import cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile;
import cn.kycraft.kuayue.dispatch.StationFeed;
import cn.kycraft.kuayue.dispatch.StationMonitor;
import cn.kycraft.kuayue.radio.*;
import cn.kycraft.kuayue.storage.*;
import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.server.level.*;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.function.BiConsumer;

/** A verified seat, tied to a physical cable and to the service generation at logon. */
public final class DeskConnection {
    public static final int TITLE_LIMIT = 96;
    /** Maximum length of a station memo, in UTF-16 units. */
    public static final int BODY_LIMIT = 3000;
    /** Maximum text accepted by dispatch orders and their transport. */
    public static final int ORDER_TEXT_LIMIT = 2048;
    public record Neighbour(long departure, long arrival) {}

    public record Status(
            long sent,
            long start,
            long end,
            long received,
            long signed,
            String signer,
            boolean connected) {}

    public record Centre(UUID id, String name, String position, String state) {
        public String label() {
            return name + " " + position + " " + state;
        }
    }

    public record TerminalEntry(UUID id, String label, boolean online) {}

    public static final class View {
        public String releaseToken = "", releaseScope = "";
        public List<String> warnings = List.of();
        public int warningPage;
        public boolean moreWarnings;
        public boolean selecting;
        public boolean automatic = true;
        public String alarm = "", category = "";
        public int drafts, waiting, mailPage, mailPages;
        public List<Batch> history = List.of();
        public Map<UUID, String> transfers = new LinkedHashMap<>();
        public Map<String, Event> pending = new LinkedHashMap<>();
        public List<Centre> centres = List.of();
        public UUID selected;
        public String mode = "", machine = "", name = "", duty = "", today = "", notice = "";
        public boolean running, backup, readOnly;
        public long time;
        public Map<String, String> versions = new LinkedHashMap<>();
        public List<String> audit = List.of();
        public Map<String, Status> stations = new LinkedHashMap<>();
        public Map<String, Event> conflicts = new LinkedHashMap<>();
        public List<Batch> mail = List.of();
        public List<Visit> visits = List.of();
        public List<Event> events = List.of();
        public int journalPage, journalPages = 1;
        public List<String> messages = List.of();
        public List<TerminalEntry> terminals = List.of();
        public String selectedRadio = "";
        public Map<String, String> radios = new LinkedHashMap<>();
        public Map<String, UUID> neighbours = Map.of();
        public Map<String, Neighbour> adjacent = Map.of();
        public List<String> staff = List.of();
        public DispatchPlan basic;

        // Compare what this seat can see, preserving row order. The clock travels separately
        // and the basic diagram is only attached to an explicit full read. Batches and events
        // remain mutable in the centre, so retaining the old View would miss in-place edits.
        List<?> visibleState() {
            return Arrays.asList(releaseToken, releaseScope, List.copyOf(warnings), warningPage,
                    moreWarnings, selecting, automatic, alarm, category, drafts, waiting, mailPage,
                    mailPages, history.stream().map(View::batch).toList(), rows(transfers),
                    events(pending), List.copyOf(centres), selected, mode, machine, name, duty, today,
                    running, backup, readOnly, rows(versions), List.copyOf(audit), rows(stations),
                    events(conflicts), mail.stream().map(View::batch).toList(), List.copyOf(visits),
                    events.stream().map(View::event).toList(), journalPage, journalPages,
                    List.copyOf(messages), List.copyOf(terminals), selectedRadio, rows(radios),
                    rows(neighbours), rows(adjacent), List.copyOf(staff));
        }

        private static List<?> batch(Batch b) {
            return Arrays.asList(b.id,b.order,b.author,b.signer,b.section,b.category,b.body,b.sent,
                    b.received,b.signed,b.start,b.end,b.revision,rows(b.entries),rows(b.replaced),
                    rows(b.withdrawn),List.copyOf(b.removed),List.copyOf(b.superseded));
        }

        private static List<?> event(Event e) {
            if (e == null) return List.of();
            return Arrays.asList(e.key,e.in,e.out,e.track,e.note,e.operator,e.stock,e.arrived,
                    e.departed,e.entered,e.left,e.changed,e.through,e.source,e.sequence,e.version,
                    e.edits,e.submission,e.terminal,e.conflict);
        }

        private static List<?> events(Map<String, Event> events) {
            return events.entrySet().stream().map(e -> List.of(e.getKey(),event(e.getValue()))).toList();
        }

        private static List<?> rows(Map<?, ?> source) {
            return source.entrySet().stream().map(e -> Map.entry(e.getKey(), e.getValue())).toList();
        }
    }

    final ServerLevel level;
    final ServerRacks.Rack rack;
    final Workstation pc;
    final ResourceLocation app;
    final WiredStations.Terminal station;
    final ServerPlayer player;
    final String role;
    final String user;
    private final WiredStations stations;
    private final boolean readOnly;
    private final LocalDate date;
    private long generation;
    static final class Pages {
        String category = "";
        int mailPage, journalPage;

        static Pages on(Workstation pc) {
            return pc.shared(Pages.class, Pages::new);
        }
    }
    private final Pages pages;

    private String duty() {
        if (station != null) return station.operator;
        return DMIS.equals(app) && wired() ? db().duty(pc.diskId(), date) : "";
    }
    private ReleaseCheck.Pending review;
    long revision = -1;
    private DispatchPlan plan;

    static List<Centre> choices(Workstation pc) {
        return pc.racks().stream()
                .map(
                        r -> {
                            String state =
                                    !r.installed().contains(SERVICE)
                                            ? "未安装"
                                            : r.running(SERVICE) ? "运行" : "停止";
                            return new Centre(
                                    r.id(),
                                    r.name().replace('|', '｜'),
                                    "(" + r.position().toShortString() + ")",
                                    state);
                        })
                .toList();
    }

    static String publish(
            ServerPlayer player, Workstation pc, String action, String path, UUID requested)
            throws IOException {
        boolean usb = "import".equals(action);
        if (player.isSpectator() || !pc.valid(player)) throw new IllegalArgumentException("电脑已断开");
        if (action.equals("board") || action.equals("usb_board")) {
            var rack = WiredStations.selected(pc, requested);
            check(rack, player, "station");
            if (!VolumeFile.screen(path)) throw new IllegalArgumentException("请选用 CBI 画面");
            boolean removable = action.equals("usb_board");
            var drive = removable ? pc.usb() : pc.volume();
            if (drive == null) throw new IllegalArgumentException("磁盘已断开");
            var selected = new VolumeFile(removable, drive.id(), path);
            var t =
                    WiredStations.get(player.serverLevel())
                            .open(
                                    player.serverLevel(),
                                    rack,
                                    pc,
                                    selected.token());
            pc.selectRack(rack.id());
            return "车务终端已装入 " + t.board.name();
        }
        if (usb ? !path.endsWith(".ky_timetable") : !path.equals(DiagramFile.PATH))
            throw new IllegalArgumentException("运行图文件类型不符");
        var volume = usb ? pc.usb() : pc.volume();
        var bytes = volume == null ? null : volume.readIfPresent(path);
        if (bytes == null)
            throw new IllegalArgumentException("请核对运行图文件");
        if ("package".equals(action)) {
            DiagramFile.readPublished(bytes);
            if (pc.usb() == null) throw new IllegalArgumentException("请先插入 U 盘");
            String out =
                    "运行图/"
                            + UUID.nameUUIDFromBytes(bytes).toString().substring(0, 12)
                            + ".ky_timetable";
            pc.usb().write(out, bytes);
            return "已导出 " + out;
        }
        var rack = WiredStations.selected(pc, requested);
        check(rack, player, usb ? "admin" : "publish");
        var id =
                DispatchCentre.get(rack)
                        .publish(bytes, player.getGameProfile().getName(), RailwayClock.millis());
        pc.selectRack(rack.id());
        return rack.name() + " 已收存基本图 " + id.substring(0, 8) + "，请在系统维护中启用";
    }

    private static void check(ServerRacks.Rack rack, ServerPlayer player, String role) {
        if (!rack.installed().contains(SERVICE))
            throw new IllegalArgumentException("机柜未安装 DMIS 中心系统");
        if (!rack.running(SERVICE) && !role.equals("admin"))
            throw new IllegalArgumentException("DMIS 中心系统已停止");
        if (!rack.permits(player.getUUID(), role))
            throw new IllegalArgumentException("请联系机柜管理员授予对应岗位");
    }

    static void tick(LevelTickEvent.Post e) {
        if (e.getLevel() instanceof ServerLevel world && world.getGameTime() % 10 == 0)
            WiredStations.get(world).tick(world);
    }

    DeskConnection(ServerPlayer player, Workstation pc, ResourceLocation app, UUID requested) {
        this.pc = pc;
        pages = Pages.on(pc);
        this.player = player;
        this.app = app;
        level = player.serverLevel();
        date = RailwayClock.date();
        user = player.getGameProfile().getName();
        stations = WiredStations.get(level);
        var racks = ServerRacks.get(level);
        var local = STPC.equals(app) ? stations.local(pc) : null;
        boolean known = WiredStations.isKnownBinding(local, pc, requested, racks);
        rack = WiredStations.resolveRack(local, pc, requested, racks);
        readOnly = DMIS.equals(app) && !rack.permits(player.getUUID(), "dispatch");
        role =
                STPC.equals(app)
                        ? "station"
                        : DMIS_MAINT.equals(app) ? "admin" : readOnly ? "view" : "dispatch";
        if (!known || !rack.permits(player.getUUID(), role)) check(rack, player, role);
        generation = rack.generation();
        station = known ? local : STPC.equals(app) ? stations.open(level, rack, pc, "") : null;
        if (DMIS.equals(app) && db().hasDay(date)) readDay();
        if (pc.racks().contains(rack)) pc.selectRack(rack.id());
        if (station != null && station.damaged == null && wired()) db().receive(station.board.site(), RailwayClock.millis());
    }

    void login(int shift, String shadow) {
        if (DMIS_MAINT.equals(app) || readOnly || player.isSpectator()) return;
        command("login", DMIS.equals(app) ? List.of(Integer.toString(shift), shadow) : List.of(), revision);
    }

    static int parseShift(List<String> args) {
        requireArgs(args, 1);
        int shift;
        try {
            shift = Integer.parseInt(args.getFirst());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("请核对班别");
        }
        if (shift < 0 || shift > 1) throw new IllegalArgumentException("请核对班别");
        return shift;
    }

    static DispatchPlan loginDispatch(
            DispatchCentre db,
            LocalDate date,
            boolean hasPlan,
            List<String> args,
            String user,
            long now) {
        requireArgs(args, 1, 2);
        String shadow = args.size() > 1 ? args.get(1).strip() : "";
        if (shadow.length() > 32) throw new IllegalArgumentException("跟班姓名过长");
        int shift = parseShift(args.subList(0, 1));
        db.log(now, user + " 接班");
        if (!hasPlan) return null;
        var current = db.day(date);
        if (!shadow.equals(current.shadow)) {
            current.shadow = shadow;
            current.revision++;
        }
        db.handover(current, shift, user, now);

        return current;
    }

    private DispatchCentre db() {
        return DispatchCentre.get(rack);
    }

    boolean wired() {
        return (station == null || station == stations.local(pc))
                && (station == null || station.pos.equals(pc.position()))
                && pc.connected()
                && rack.id().equals(pc.selectedRack())
                && pc.racks().contains(rack)
                && (station != null || rack.generation() == generation)
                && (DMIS_MAINT.equals(app) || rack.running(SERVICE))
                && rack.permits(player.getUUID(), role);
    }

    boolean valid() {
        return (!DMIS.equals(app) || date.equals(RailwayClock.date())) && wired()
                || station != null
                        && pc.connected()
                        && station == stations.local(pc)
                        && station.pos.equals(pc.position())
                        && rack.id().equals(pc.selectedRack())
                        && ServerRacks.get(level).find(rack.id()) != null
                        && rack.permits(player.getUUID(), role);
    }

    private void ensure() {
        if (!wired()) throw new IllegalArgumentException("中心通信中断，请检查机柜和接线");
        if (readOnly || player.isSpectator()) throw new IllegalArgumentException("复示席只读");
    }

    DispatchPlan readDay() {
        plan = db().day(date);
        revision = plan.revision;
        return plan;
    }

    boolean hasPlan() {
        return DMIS.equals(app) && plan != null;
    }

    boolean dayChanged() {
        return hasPlan() && db().day(date).revision != revision;
    }

    void save(byte[] data, boolean reversible) {
        ensure();
        if (!hasPlan() || duty().isBlank()) throw new IllegalArgumentException("请先接班登录");
        var submitted = PlanFile.decode(data);
        if (!date.toString().equals(submitted.date) || submitted.revision != revision)
            throw new IllegalArgumentException("运行图版本已变化，请重新读取");
        submitted.operator = user;
        db().adjust(pc.diskId(), submitted, revision, user, RailwayClock.millis(), reversible);
        readDay();
    }

    StationMonitor.Session monitor(BiConsumer<ServerPlayer, String> notify) {
        if (DMIS_MAINT.equals(app)) return null;
        var session =
                StationFeed.provider()
                        .monitor(
                                () -> {
                                    if (station != null)
                                        return List.of(
                                                new StationFeed.Source(
                                                        station.board, station.pc(level)));
                                    if (!wired()) return List.of();
                                    if (plan == null) return stations.sources(level, rack);
                                    var ids =
                                            plan.sites.stream().map(DispatchPlan.Site::id).toList();
                                    return stations.sources(level, rack).stream()
                                            .filter(s -> ids.contains(s.board().site()))
                                            .toList();
                                },
                                station != null);
        return (p, menu, query, arg, rev) -> {
            if (!valid()) return;
            if (query == StationMonitor.Query.REPORT_TRAIN) {
                if (station == null || p.isSpectator()) return;
                if (duty().isBlank()) {
                    notify.accept(p, "请先登录值班员账号");
                    return;
                }
            }
            session.query(p, menu, query, arg, rev);
        };
    }

    GsmNetwork.Port radio(String relay) {
        if (!wired() || !hasPlan() || duty().isEmpty()) throw new IllegalArgumentException("请先接班登录");
        var sites = new LinkedHashSet<UUID>();
        if (relay.isEmpty()) plan.sites.forEach(s -> sites.add(s.id()));
        else sites.add(plan.siteId(relay));
        return stations.radio(level, rack, sites);
    }

    DispatchCentre centre() { return db(); }

    DispatchPlan currentPlan() { return plan; }

    String radioStatus() {
        if (!wired() || !hasPlan()) return "未接终端";
        try {
            var sites = new HashSet<UUID>();
            plan.sites.forEach(site -> sites.add(site.id()));
            return describe(stations.radio(level, rack, sites));
        } catch (IllegalArgumentException ambiguous) {
            return "请核对受令站及接入终端";
        }
    }

    static String describe(GsmNetwork.Port port) {
        return port == null ? "未接终端" : "G" + port.number() + " " + port.channelName()
                + (port.available() ? "" : " 离线");
    }

    private static final int VIEW_LIMIT = 256;

    View view(boolean base) {
        var v = new View();
        v.machine = rack.name();
        v.centres = choices(pc);
        v.selected = rack.id();
        v.mode = DMIS.equals(app) && !hasPlan() ? "MONITOR" : app.getPath().toUpperCase(java.util.Locale.ROOT);
        v.today = RailwayClock.date().toString();
        v.time = RailwayClock.millis();
        v.running = wired() && rack.running(SERVICE);
        v.duty = duty();
        v.alarm = station != null ? station.alarm() : stations.alarm(rack.id());
        v.readOnly = readOnly;
        if (DMIS_MAINT.equals(app)) {
            v.backup = rack.hasBackup(SERVICE);
            var db = db();
            var ids = new ArrayList<>(db.versions());
            Collections.reverse(ids);
            for (String id : ids) v.versions.put(id, db.describe(id));
            v.audit = db.audit();
            v.terminals =
                    stations.list(level, rack).stream()
                            .map(t -> new TerminalEntry(t.disk(), t.detail(), t.online()))
                            .toList();
            v.staff =
                    level.getServer().getPlayerList().getPlayers().stream()
                            .map(x -> x.getGameProfile().getName())
                            .toList();
        } else if (station != null) {
            v.name = station.board.name();
            v.selectedRadio = station.radio;
            for (var port : GsmEquipment.terminals(level, pc)) v.radios.put(port.number(), describe(port));
            if (stations != null) for (var offer : stations.offers(station)) {
                var origin = ServerRacks.get(level).find(offer.cabinet);
                v.transfers.put(offer.cabinet, (origin == null ? "原中心" : origin.name())
                        + " " + offer.cabinet.toString().substring(0, 8) + " 本地 " + offer.local.size()
                        + " 待报 " + offer.waiting.size());
            }
            v.drafts = station.local.size();
            v.waiting = station.waiting.size();
            if (v.running && station.damaged == null && station.sync(db())) stations.setDirty();
            var office = station.received;
            if (pages.category != null && !pages.category.isEmpty()) {
                var history = office.mail.reversed().stream().filter(b -> b.category.equals(pages.category)).toList();
                v.category = pages.category;
                v.mailPages = Math.max(1, (history.size() + 15) / 16);
                v.mailPage = Math.min(pages.mailPage, v.mailPages - 1);
                v.history = history.subList(16 * v.mailPage, Math.min(history.size(), 16 * (v.mailPage + 1)));
            }
            var recentMail =
                    office.mail.reversed().stream()
                            .filter(x -> x.received != 0 && !x.obsolete())
                            .toList();
            var mailWindow = new ArrayList<Batch>();
            for (var b : recentMail)
                if (b.signed == 0 && mailWindow.size() < MAX_MESSAGES) mailWindow.add(b);
            for (var b : recentMail)
                if (b.signed != 0 && mailWindow.size() < MAX_MESSAGES) mailWindow.add(b);
            v.mail = List.copyOf(mailWindow);

            var mergedEvents = new LinkedHashMap<String, Event>();
            office.events.forEach((k, ev) -> mergedEvents.put(ev.key.isEmpty() ? k : ev.key, ev));
            for (var ev : station.waiting.values()) mergedEvents.put(ev.key, ev);
            for (var ev : station.local) mergedEvents.put(ev.key, ev);
            var active = office.signed.values().stream()
                    .filter(visit -> {
                        var event = mergedEvents.get(visit.key());
                        return event == null || event.left == 0;
                    })
                    .sorted(Comparator.comparingLong(
                            (Visit visit) -> Math.max(visit.arr(), visit.dep())).reversed())
                    .toList();
            var activeKeys = new HashSet<String>();
            active.forEach(visit -> activeKeys.add(visit.key()));
            var historical = mergedEvents.values().stream()
                    .filter(event -> !activeKeys.contains(event.key))
                    .sorted(Comparator.comparingLong(
                            (Event event) -> Math.max(event.changed,
                                    Math.max(event.arrived, event.departed))).reversed())
                    .toList();
            v.journalPages = Math.max(1,
                    (active.size() + historical.size() + VIEW_LIMIT - 1) / VIEW_LIMIT);
            pages.journalPage = Math.clamp(pages.journalPage, 0, v.journalPages - 1);
            v.journalPage = pages.journalPage;
            int first = pages.journalPage * VIEW_LIMIT;
            var activePage = active.stream().skip(first).limit(VIEW_LIMIT).toList();
            int historyStart = Math.max(0, first - active.size());
            var pageEvents = historical.stream().skip(historyStart)
                    .limit(VIEW_LIMIT - activePage.size()).toList();
            var visits = new ArrayList<Visit>();
            var events = new ArrayList<Event>();
            visits.addAll(activePage);
            for (var visit : activePage) {
                var event = mergedEvents.get(visit.key());
                if (event != null) events.add(event);
            }
            for (var event : pageEvents) {
                events.add(event);
                var visit = office.signed.get(event.key);
                if (visit != null) visits.add(visit);
            }
            v.visits = List.copyOf(visits);
            v.events = List.copyOf(events);
            for (var ev : events) {
                var centre = office.events.get(ev.key);
                if (centre != null && (ev.conflict || ev != centre && ev.version != centre.version))
                    v.conflicts.put(ev.key, centre);
            }

            var visibleKeys = new HashSet<String>();
            for (var ev : v.events) visibleKeys.add(ev.key);
            for (var visit : v.visits) visibleKeys.add(visit.key());
            var adj = new LinkedHashMap<String, Neighbour>();
            station.neighbours.forEach(
                    (k, n) -> {
                        if (visibleKeys.contains(k)) adj.put(k, n);
                    });
            v.adjacent = adj;
            if (wired() && db().hasDay(RailwayClock.date())) {
                var today = db().day(RailwayClock.date());
                v.neighbours = today.network.neighbours(today, station.board.site());
            }

            v.messages =
                    office.messages.size() <= MAX_MESSAGES
                            ? List.copyOf(office.messages)
                            : List.copyOf(
                                    office.messages.subList(
                                            office.messages.size() - MAX_MESSAGES,
                                            office.messages.size()));
        } else {
            if (!hasPlan()) return v;
            if (review != null && review.matches(review.id().toString(), plan, user) && !duty().isBlank()) {
                v.releaseToken = review.id().toString();
                v.releaseScope = RailwayClock.displayMinute(review.start()) + " — "
                        + RailwayClock.displayMinute(review.end()) + "    " + review.selected().size() + " 站";
                v.warnings = review.page().rows();
                v.warningPage = review.page().index();
                v.moreWarnings = review.page().more();
            } else review = null;
            v.automatic = db().automatic();
            if (base) v.basic = db().original(plan.date);
            Set<UUID> online = new HashSet<>();
            for (var source : stations.sources(level, rack))
                if (source.terminal() != null) online.add(source.board().site());

            for (int row = 0; row < plan.sites.size(); row++) {
                var id = plan.sites.get(row).id();
                var office = db().station(id);
                for (var key : office.pending)
                    if (v.pending.size() < VIEW_LIMIT && db().includes(id, key, plan))
                        v.pending.put(key, office.events.get(key));
                var b = office.lastPlan();
                v.stations.put(
                        id.toString(),
                        b == null
                                ? new Status(0, 0, 0, 0, 0, "", online.contains(id))
                                : new Status(
                                        b.sent,
                                        b.start,
                                        b.end,
                                        b.received,
                                        b.signed,
                                        b.signer,
                                        online.contains(id)));
            }

        }
        return v;
    }

    static Map<UUID, Map<String, Status>> windowOrders(Map<UUID, Map<String, Status>> allOrders) {
        if (allOrders.size() <= VIEW_LIMIT) return allOrders;
        var entries = new ArrayList<>(allOrders.entrySet());
        Comparator<Map.Entry<UUID, Map<String, Status>>> byNewest =
                Comparator.comparingLong(
                                (Map.Entry<UUID, Map<String, Status>> en) ->
                                        en.getValue().values().stream()
                                                .mapToLong(Status::sent)
                                                .max()
                                                .orElse(0L))
                        .reversed();
        var out = new LinkedHashMap<UUID, Map<String, Status>>();
        entries.stream()
                .filter(en -> en.getValue().values().stream().anyMatch(s -> s.signed() == 0))
                .sorted(byNewest)
                .limit(VIEW_LIMIT)
                .forEach(en -> out.put(en.getKey(), en.getValue()));
        entries.stream()
                .filter(en -> !out.containsKey(en.getKey()))
                .sorted(byNewest)
                .limit(Math.max(0, VIEW_LIMIT - out.size()))
                .forEach(en -> out.put(en.getKey(), en.getValue()));
        return out;
    }

    private static void requireArgs(List<String> args, int exact) {
        if (args.size() != exact) throw new IllegalArgumentException("参数数量有误");
    }

    private static void requireArgs(List<String> args, int min, int max) {
        if (args.size() < min || args.size() > max)
            throw new IllegalArgumentException("参数数量有误");
    }

    static String formatStatement(String stationName, List<String> args) {
        requireArgs(args, 4);
        if (!Set.of("速报表", "现存车管理").contains(args.get(0)) || args.get(3).isBlank())
            throw new IllegalArgumentException("请填写报表");
        if (args.get(1).length() > 32 || args.get(2).length() > 32 || args.get(3).length() > 384)
            throw new IllegalArgumentException("报表内容过长");
        String report = stationName + " " + String.join(" ", args);
        if (report.length() > 512) throw new IllegalArgumentException("报表内容过长");
        return report;
    }

    static String formatNeighbour(String stationName, List<String> args) {
        requireArgs(args, 3);
        if (args.get(2).length() > 384) throw new IllegalArgumentException("邻站信息过长");
        String msg = stationName + " " + DispatchPlan.trainNumber(args.get(1)) + " " + args.get(2);
        if (msg.length() > 512) throw new IllegalArgumentException("邻站信息过长");
        return msg;
    }

    String command(String op, List<String> args, long expected) {
        var now = RailwayClock.millis();
        if (STPC.equals(app) && op.equals("journal_page") && station != null
                && station == stations.local(pc) && station.pos.equals(pc.position())
                && pc.connected()) {
            requireArgs(args, 1);
            try {
                int page = Integer.parseInt(args.getFirst());
                if (page < 0 || page > 100000)
                    throw new IllegalArgumentException("请核对历史页码");
                pages.journalPage = page;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("请核对历史页码");
            }
            return "";
        }
        if (STPC.equals(app) && op.equals("mail_page") && valid()) {
            requireArgs(args, 2);
            if (!Set.of("调度命令", "阶段计划", "阶段记事").contains(args.getFirst()))
                throw new IllegalArgumentException("未知收件类别");
            pages.category = args.getFirst();
            pages.mailPage = Math.clamp(Integer.parseInt(args.get(1)), 0, 100000);
            return "";
        }
        if (STPC.equals(app) && op.equals("unbind") && valid()) {
            if (player.isSpectator()) throw new IllegalArgumentException("旁观者不能解绑终端");
            requireArgs(args, 0);
            String audit = user + " 解绑终端 " + station.board.name();
            if (wired()) db().log(now, audit);
            else station.detachedBy = now + " " + audit;
            String name = stations.unbind(pc);
            return "已解除 " + name + " 终端绑定";
        }
        if (station != null && station.damaged != null && !Set.of("login", "logout").contains(op))
            throw new IllegalArgumentException(station.alarm());
        if (STPC.equals(app) && op.equals("report") && !duty().isBlank() && valid() && !player.isSpectator())
            return report(args, now);
        if (STPC.equals(app)
                && !wired()
                && (op.equals("login") || op.equals("logout"))
                && valid()
                && !player.isSpectator()) {
            requireArgs(args, 0);
            station.operator = op.equals("login") ? user : "";
            return !station.operator.isEmpty() ? "已在本站接班" : "已交班";
        }
        ensure();
        var db = db();
        rack.traffic(level.getGameTime());
        if (DMIS_MAINT.equals(app)) {
            switch (op) {
                case "activate" -> {
                    requireArgs(args, 2);
                    LocalDate from;
                    try {
                        from = LocalDate.parse(args.get(1));
                    } catch (DateTimeException ex) {
                        throw new IllegalArgumentException("启用日期格式应为 yyyy-MM-dd");
                    }
                    db.enable(args.getFirst(), from, user, now);
                }
                case "power" -> {
                    requireArgs(args, 0);
                    rack.power(SERVICE, !rack.running(SERVICE));
                }
                case "backup" -> {
                    requireArgs(args, 0);
                    rack.backup(SERVICE);
                }
                case "restore" -> {
                    requireArgs(args, 0);
                    rack.restore(SERVICE, DispatchCentre::read);
                }
                case "rename" -> {
                    requireArgs(args, 1);
                    rack.rename(args.getFirst());
                }
                case "remove_terminal" -> {
                    requireArgs(args, 1);
                    UUID disk;
                    try {
                        disk = UUID.fromString(args.getFirst());
                    } catch (IllegalArgumentException ex) {
                        throw new IllegalArgumentException("请核对终端标识");
                    }
                    String removed = stations.removeOffline(level, rack, disk);
                    db.log(now, user + " 移除脱机终端 " + removed);
                }
                case "grant", "revoke" -> {
                    requireArgs(args, 2);
                    var target = level.getServer().getPlayerList().getPlayerByName(args.getFirst());
                    if (target == null
                            || !Set.of("admin", "publish", "station", "dispatch", "view")
                                    .contains(args.get(1)))
                        throw new IllegalArgumentException("请核对岗位及用户");
                    rack.grant(target.getUUID(), args.get(1), op.equals("grant"));
                    db.log(now, user + " " + op + " " + args.getFirst() + " " + args.get(1));
                }
                default -> throw new IllegalArgumentException("本席无此功能");
            }
            generation = rack.generation();
            return "操作完成";
        }
        if (op.equals("login") || op.equals("logout")) review = null;
        if (op.equals("logout")) {
            requireArgs(args, 0);
            if (station != null) station.operator = "";
            else db.leave(pc.diskId());
            db.log(now, user + " 交班");
            return "已交班";
        }
        if (op.equals("login")) {
            if (DMIS.equals(app)) {
                var updated = loginDispatch(db, date, hasPlan(), args, user, now);
                db.join(pc.diskId(), date, Integer.parseInt(args.getFirst()), user);
                if (updated != null) plan = updated;
            } else {
                requireArgs(args, 0);
                db.log(now, user + " 接班");
            }
            if (station != null) station.operator = user;
            return "已接班";
        }
        if (STPC.equals(app)) {
            if (duty().isBlank()) throw new IllegalArgumentException("请先登录");
            if (op.equals("transfer_out")) {
                requireArgs(args, 1);
                UUID target = UUID.fromString(args.getFirst());
                stations.offer(pc, target);
                db.log(now, user + " 移交 " + station.board.name() + " 终端资料至 " + target);
                return "已移交，请从原电脑接入目标机柜并在本站接收";
            }
            if (op.equals("transfer_in")) {
                requireArgs(args, 1);
                UUID from = UUID.fromString(args.getFirst());
                stations.accept(station, from);
                db.log(now, user + " 接收 " + station.board.name() + " 终端资料自 " + from);
                return "已接收，请核对原站人工报点";
            }
            if (op.equals("select_radio")) {
                requireArgs(args, 1);
                var requested = args.getFirst();
                if (!requested.isEmpty() && GsmEquipment.terminals(level, pc).stream()
                        .noneMatch(port -> requested.equals(port.number())))
                    throw new IllegalArgumentException("该接入终端已断开");
                station.radio = requested;
                stations.setDirty();
                return requested.isEmpty() ? "仅自动使用唯一接入终端" : "已选择 G" + requested;
            }
            if (op.equals("sign")) {
                requireArgs(args, 1);
                UUID id;
                try {
                    id = UUID.fromString(args.getFirst());
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("请核对签收批次");
                }
                db.sign(station.board.site(), id, station.operator, now);
                return "签收完成";
            }
            if (op.equals("statement")) {
                String report = formatStatement(station.board.name(), args);
                db.log(now, user + " " + report);
                db.station(station.board.site()).addMessage("调度所已接收 " + report);
                return "调度所已接收";
            }
            if (op.equals("neighbour")) {
                String msg = formatNeighbour(station.board.name(), args);
                var day = db.day(RailwayClock.date());
                var from = station.board.site();
                var target = UUID.fromString(args.getFirst());
                if (!day.network.neighbours(day, from).containsValue(target))
                    throw new IllegalArgumentException("请核对邻站");
                db.station(target).addMessage(msg);
                db.station(from).addMessage("发往 " + day.stationLabel(target.toString()) + " " + msg);
                db.log(now, user + " " + msg);
                return "已发送";
            }
            throw new IllegalArgumentException("本站无此功能");
        }
        if (duty().isBlank()) throw new IllegalArgumentException("请先接班登录");
        if (!hasPlan() || dayChanged() || expected != revision)
            throw new IllegalArgumentException("运行图已更新，请重新核对");
        if (op.equals("split")) {
            requireArgs(args, 2);
            db.split(pc.diskId(), plan, args.getFirst(), args.getLast(), user, now);
            return "已分割运行线";
        }
        if (op.equals("undo_delete")) {
            requireArgs(args, 0);
            db.undoDeletion(pc.diskId(), plan, user, now);
            return "已撤销删除";
        }
        if (op.equals("undo")) {
            requireArgs(args, 0);
            db.undo(pc.diskId(), plan, user, now);
            return "已回退调整";
        }
        if (op.equals("acceptance")) {
            requireArgs(args, 1);
            db.acceptance(Boolean.parseBoolean(args.getFirst()), user, now);
            return "报点接受方式已更新";
        }
        if (op.equals("accept")) {
            requireArgs(args, 3);
            UUID site = plan.siteId(args.getFirst());
            if (!db.includes(site, args.get(1), plan)) throw new IllegalArgumentException("经停已变化");
            db.accept(site, args.get(1), Long.parseLong(args.get(2)), user, now);
            return "已接受车站报点";
        }
        if (op.equals("actual")) {
            requireArgs(args, 3);
            for (var t : plan.trains)
                for (var c : t.calls)
                    if (c.key.equals(args.getFirst())) {
                        var site = plan.sites.get(c.row).id();
                        var v = visit(plan, t, t.calls.indexOf(c));
                        var e = new Event();
                        e.key = c.key;
                        e.operator = user;
                        e.changed = now;
                        e.in = v.in();
                        e.out = v.out();
                        e.track = c.track;
                        e.arrived = actualTime(args.get(1), c.actualArrived, c.arr);
                        e.departed = actualTime(args.get(2), c.actualDeparted, c.dep);
                        if (e.departed > 0 && e.departed < e.arrived)
                            throw new IllegalArgumentException("请核对到发顺序");
                        e.through = e.arrived != 0 && e.arrived == e.departed;
                        var prior = db.station(site).events.get(c.key);
                        if (prior != null) {
                            e.in = prior.in;
                            e.out = prior.out;
                            e.track = prior.track;
                            e.note = prior.note;
                            if (e.arrived == c.actualArrived) e.arrived = prior.arrived;
                            if (e.departed == c.actualDeparted) e.departed = prior.departed;
                        }
                        e.terminal = pc.diskId();
                        e.manual(prior);
                        if (db.report(site, e, true) == Result.CONFLICT)
                            throw new IllegalArgumentException("报点已变化，请重新核对");
                        return "已收点";
                    }
            throw new IllegalArgumentException("请核对运行线");
        }
        if (op.equals("review_cancel")) {
            review = null;
            return "";
        }
        if (op.equals("review_page")) {
            requireArgs(args, 2);
            if (review == null || !review.matches(args.getFirst(), plan, user))
                throw new IllegalArgumentException("请重新核对下达内容");
            int page = review.page().index() + ("+".equals(args.getLast()) ? 1 : -1);
            var warnings = db.review(plan, review.selected(), review.start(), review.end(), page);
            if (!warnings.rows().isEmpty())
                review = new ReleaseCheck.Pending(review.id(), plan, revision, review.selected(),
                        review.start(), review.end(), user, warnings);
            return "";
        }
        if (op.equals("issue_confirm")) {
            requireArgs(args, 1);
            var pending = review;
            review = null;
            int count = db.confirm(pending, args.getFirst(), user, now);
            stations.tick(level);
            return count == 0 ? "无新增或变更的计划" : "计划已下达 " + count + " 站";
        }
        if (op.equals("issue")) {
            review = null;
            requireArgs(args, 3, 514);
            long start = midnight(plan.date) + plan.parseMoment(args.get(0), 0) * 60000L;
            long end = midnight(plan.date) + plan.parseMoment(args.get(1), 0) * 60000L;
            if (end <= start && !args.get(1).contains("/")) end += DAY_MILLIS;
            var selected = new LinkedHashSet<UUID>();
            for (String name : args.subList(2, args.size())) {
                selected.add(plan.siteId(name));
            }
            var result = db.requestRelease(plan, selected, start, end, user, now);
            review = result.pending();
            if (review != null) return "阶段计划存在冲突，请核对后再次确认";
            int count = result.count();
            stations.tick(level);
            return count == 0 ? "无新增或变更的计划" : "计划已下达 " + count + " 站";
        }
        if (op.equals("order")) {
            requireArgs(args, 1);
            var order =
                    plan.orders.stream()
                            .filter(o -> o.revision().toString().equals(args.getFirst()))
                            .findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("未找到该调度命令"));
            if (order.receivers().isEmpty())
                throw new IllegalArgumentException("请选择受令车站");
            for (UUID site : order.receivers().stream().map(plan::siteId).distinct().toList())
                db.message(
                        site,
                        "调度命令",
                        plan.section,
                        user,
                        "第 " + order.number() + " 号 " + order.train() + "\n" + order.text(),
                        now,
                        order.revision());
            DispatchOrders.get(level).issued(rack.id(), plan, order, false,
                    Boolean.parseBoolean(plan.notes.get("命令/" + order.number() + "/retain")), null, user, now);
            stations.tick(level);
            return "命令已下达";
        }
        if (op.equals("memo")) {
            requireArgs(args, 3);
            db.message(plan.siteId(args.getFirst()), "阶段记事", plan.section, user,
                    args.get(1) + " " + args.get(2), now);
            return "阶段记事已下达";
        }
        throw new IllegalArgumentException("无效请求");
    }

    private long actualTime(String input, long previous, int planned) {
        // Editing one column must not round the other event to the displayed minute.
        if (input.isBlank() || input.equals(RailwayClock.displayMinute(previous))) return previous;
        return midnight(plan.date) + plan.parseMoment(input, planned) * 60000L;
    }

    private String report(List<String> args, long now) {
        requireArgs(args, 8, 10);
        var e = new Event();
        String key = args.get(0);
        var site = station.board.site();
        var office = wired() ? db().station(site) : station.received;
        if (key.isBlank()) key = UUID.randomUUID().toString();
        else {
            String lookupKey = key;
            if (!office.signed.containsKey(lookupKey)
                    && !office.events.containsKey(lookupKey)
                    && !station.waiting.containsKey(lookupKey)
                    && station.waiting.values().stream().noneMatch(r -> r.key.equals(lookupKey))
                    && station.local.stream().noneMatch(r -> r.key.equals(lookupKey)))
                throw new IllegalArgumentException("本站没有该车次");
        }
        e.key = key;
        // The report form edits arrival/departure fields only. Keep telemetry that is
        // not represented in the form, including the completion marker and stock ID.
        Event previous = null;
        for (var local : station.local) if (local.key.equals(key)) previous = local;
        if (previous == null)
            for (var waiting : station.waiting.values()) if (waiting.key.equals(key)) previous = waiting;
        var central = office.events.get(key);
        boolean recheck = previous != null && (previous.conflict || central != null && previous.version != central.version);
        if (previous == null) previous = central;
        if (args.size() >= 9 && Long.parseLong(args.get(8)) != (previous == null ? 0 : previous.version)
                || recheck && central != null && (args.size() < 10 || Long.parseLong(args.get(9)) != central.version))
            throw new IllegalArgumentException("车站报点已有更新，请重新核对");
        e.terminal = pc.diskId();
        if (previous != null) {
            e.entered = previous.entered;
            e.left = previous.left;
            e.stock = previous.stock;
        }
        e.operator = user;
        e.changed = now;
        e.in = args.get(1).isBlank() ? "" : DispatchPlan.trainNumber(args.get(1));
        e.out = args.get(2).isBlank() ? "" : DispatchPlan.trainNumber(args.get(2));
        if (e.in.isEmpty() && e.out.isEmpty()) throw new IllegalArgumentException("请输入车次");
        if (args.get(3).length() > 32 || args.get(6).length() > 256)
            throw new IllegalArgumentException("股道或记事内容过长");
        e.track = args.get(3);
        e.arrived = previous != null
                        && args.get(4).equals(RailwayClock.displaySecond(previous.arrived))
                ? previous.arrived
                : DispatchTime.report(args.get(4), now);
        e.departed = previous != null
                        && args.get(5).equals(RailwayClock.displaySecond(previous.departed))
                ? previous.departed
                : DispatchTime.departure(args.get(5), now, e.arrived);
        e.through = e.arrived != 0 && e.arrived == e.departed;
        e.note = args.get(6);
        e.manual(recheck ? central : previous);
        if (!recheck && previous != null && previous != central) e.edits |= previous.edits;

        boolean send = Boolean.parseBoolean(args.get(7));
        if (!send || !wired()) station.queueManual(e, send);
        else {
            if (!recheck && previous != null && previous != central && !previous.source.isEmpty()) {
                e.source = previous.source;
                e.sequence = previous.sequence;
            }
            if (db().report(site, e) == Result.CONFLICT)
                throw new IllegalArgumentException("中心报点已有变化，请核对后重新上报");
            station.local.removeIf(old -> old.key.equals(e.key));
            station.clearWaiting(e.key);
        }
        stations.setDirty();
        return !send ? "已登记" : !wired() ? "已登记，待补传" : "已上报";
    }
}
