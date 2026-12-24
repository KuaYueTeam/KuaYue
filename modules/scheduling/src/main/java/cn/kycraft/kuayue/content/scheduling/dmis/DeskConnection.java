package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;
import static cn.kycraft.kuayue.storage.Workstation.Software.*;

import cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile;
import cn.kycraft.kuayue.interlocking.dispatch.*;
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
        public boolean selecting;
        public List<Centre> centres = List.of();
        public UUID selected;
        public String mode = "", machine = "", name = "", duty = "", today = "", notice = "";
        public boolean running, backup, readOnly;
        public long time;
        public Map<String, String> versions = new LinkedHashMap<>();
        public List<String> audit = List.of();
        public Map<String, Status> stations = new LinkedHashMap<>();
        public Map<UUID, Map<String, Status>> orders = new LinkedHashMap<>();
        public List<Batch> mail = List.of();
        public List<Visit> visits = List.of();
        public List<Event> events = List.of();
        public int journalPage, journalPages = 1;
        public List<String> messages = List.of();
        public List<TerminalEntry> terminals = List.of();
        public Map<String, Neighbour> adjacent = Map.of();
        public List<String> staff = List.of();
        public DispatchPlan basic;
    }

    final ServerLevel level;
    final ServerRacks.Rack rack;
    final Workstation pc;
    final Workstation.Software app;
    final WiredStations.Terminal station;
    final ServerPlayer player;
    final String role;
    final String user;
    private final WiredStations stations;
    private final boolean readOnly;
    private final LocalDate date;
    private long generation;
    private boolean duty;
    private int journalPage;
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
            if (!path.startsWith("cbi_screens/")
                    || !path.endsWith(".cbi_screen")
                    || path.contains("..")) throw new IllegalArgumentException("请选用 CBI 画面");
            String name =
                    path.substring("cbi_screens/".length(), path.length() - ".cbi_screen".length());
            var t =
                    WiredStations.get(player.serverLevel())
                            .open(
                                    player.serverLevel(),
                                    rack,
                                    pc,
                                    (action.equals("usb_board") ? "usb:" : "") + name);
            pc.selectRack(rack.id());
            return "车务终端已装入 " + t.board.name();
        }
        if (usb ? !path.endsWith(".ky_timetable") : !path.equals(DiagramFile.PATH))
            throw new IllegalArgumentException("运行图文件类型不符");
        var volume = usb ? pc.usb() : pc.volume();
        if (volume == null || !volume.paths().contains(path))
            throw new IllegalArgumentException("请核对运行图文件");
        var bytes = volume.read(path);
        if ("package".equals(action)) {
            DiagramFile.readSaved(bytes);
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

    DeskConnection(ServerPlayer player, Workstation pc, Workstation.Software app, UUID requested) {
        this.pc = pc;
        this.player = player;
        this.app = app;
        level = player.serverLevel();
        date = RailwayClock.date();
        user = player.getGameProfile().getName();
        stations = WiredStations.get(level);
        var racks = ServerRacks.get(level);
        var local = app == STPC ? stations.local(pc) : null;
        boolean known = WiredStations.isKnownBinding(local, pc, requested, racks);
        rack = WiredStations.resolveRack(local, pc, requested, racks);
        readOnly = app == DMIS && !rack.permits(player.getUUID(), "dispatch");
        role =
                app == STPC
                        ? "station"
                        : app == DMIS_MAINT ? "admin" : readOnly ? "view" : "dispatch";
        if (!known || !rack.permits(player.getUUID(), role)) check(rack, player, role);
        generation = rack.generation();
        station = known ? local : app == STPC ? stations.open(level, rack, pc, "") : null;
        if (app == DMIS && db().hasDay(date)) readDay();
        if (pc.racks().contains(rack)) pc.selectRack(rack.id());
        if (station != null && wired()) db().receive(station.board.site(), RailwayClock.millis());
    }

    void login(int shift) {
        if (app == DMIS_MAINT || readOnly || player.isSpectator()) return;
        command("login", app == DMIS ? List.of(Integer.toString(shift)) : List.of(), revision);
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
        int shift = parseShift(args);
        db.log(now, user + " 接班");
        if (!hasPlan) return null;
        var current = db.day(date);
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
                && (app == DMIS_MAINT || rack.running(SERVICE))
                && rack.permits(player.getUUID(), role);
    }

    boolean valid() {
        return (app != DMIS || date.equals(RailwayClock.date())) && wired()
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
        return app == DMIS && plan != null;
    }

    boolean dayChanged() {
        return hasPlan() && db().day(date).revision != revision;
    }

    void save(byte[] data) {
        ensure();
        if (!hasPlan() || !duty) throw new IllegalArgumentException("请先接班登录");
        var submitted = PlanFile.decode(data);
        if (!date.toString().equals(submitted.date) || submitted.revision != revision)
            throw new IllegalArgumentException("运行图版本已变化，请重新读取");
        submitted.operator = user;
        db().commit(submitted, revision, user, RailwayClock.millis());
        readDay();
    }

    StationMonitor.Session monitor(BiConsumer<ServerPlayer, String> notify) {
        if (app == DMIS_MAINT) return null;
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
                if (!duty) {
                    notify.accept(p, "请先登录值班员账号");
                    return;
                }
            }
            session.query(p, menu, query, arg, rev);
        };
    }

    GsmNetwork.Port radio(List<String> recipients) {
        if (!wired() || !hasPlan()) return null;
        GsmNetwork.Port unique = null;
        for (var source : stations.sources(level, rack)) {
            if (source.terminal() == null) continue;
            int row = -1;
            for (int i = 0; i < plan.sites.size(); i++)
                if (plan.sites.get(i).id().equals(source.board().site())) row = i;
            if (row < 0 || !recipients.isEmpty() && !recipients.contains(plan.names().get(row)))
                continue;
            var port = GsmEquipment.access(level, source.terminal());
            if (port == null) continue;
            if (unique != null && unique != port) return null;
            unique = port;
        }
        return unique;
    }

    private static final int VIEW_LIMIT = 256;

    View view(boolean base) {
        var v = new View();
        v.machine = rack.name();
        v.centres = choices(pc);
        v.selected = rack.id();
        v.mode = app == DMIS && !hasPlan() ? "MONITOR" : app.name();
        v.today = RailwayClock.date().toString();
        v.time = RailwayClock.millis();
        v.running = wired() && rack.running(SERVICE);
        v.duty = duty ? user : "";
        v.readOnly = readOnly;
        if (app == DMIS_MAINT) {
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
            if (v.running && station.sync(db())) stations.setDirty();
            var office = station.received;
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
            for (var ev : station.local) mergedEvents.put(ev.key, ev);
            for (var ev : station.waiting.values()) mergedEvents.put(ev.key, ev);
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
            journalPage = Math.clamp(journalPage, 0, v.journalPages - 1);
            v.journalPage = journalPage;
            int first = journalPage * VIEW_LIMIT;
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

            var visibleKeys = new HashSet<String>();
            for (var ev : v.events) visibleKeys.add(ev.key);
            for (var visit : v.visits) visibleKeys.add(visit.key());
            var adj = new LinkedHashMap<String, Neighbour>();
            station.neighbours.forEach(
                    (k, n) -> {
                        if (visibleKeys.contains(k)) adj.put(k, n);
                    });
            v.adjacent = adj;

            v.messages =
                    office.messages.size() <= MAX_MESSAGES
                            ? List.copyOf(office.messages)
                            : List.copyOf(
                                    office.messages.subList(
                                            office.messages.size() - MAX_MESSAGES,
                                            office.messages.size()));
        } else {
            if (!hasPlan()) return v;
            if (base) v.basic = db().original(plan.date);
            Set<UUID> online = new HashSet<>();
            for (var source : stations.sources(level, rack))
                if (source.terminal() != null) online.add(source.board().site());
            var names = plan.names();
            var allOrders = new LinkedHashMap<UUID, Map<String, Status>>();
            for (int row = 0; row < plan.sites.size(); row++) {
                var id = plan.sites.get(row).id();
                var office = db().station(id);
                for (var order : office.mail)
                    if (order.order != null) {
                        allOrders
                                .computeIfAbsent(order.order, unused -> new LinkedHashMap<>())
                                .put(
                                        names.get(row),
                                        new Status(
                                                order.sent,
                                                0,
                                                0,
                                                order.received,
                                                order.signed,
                                                order.signer,
                                                online.contains(id)));
                    }
                var b = office.lastPlan();
                v.stations.put(
                        names.get(row),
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
            v.orders = windowOrders(allOrders);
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
        if (app == STPC && op.equals("journal_page") && station != null
                && station == stations.local(pc) && station.pos.equals(pc.position())
                && pc.connected()) {
            requireArgs(args, 1);
            try {
                int page = Integer.parseInt(args.getFirst());
                if (page < 0 || page > 100000)
                    throw new IllegalArgumentException("请核对历史页码");
                journalPage = page;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("请核对历史页码");
            }
            return "";
        }
        if (app == STPC && op.equals("unbind") && valid()) {
            if (player.isSpectator()) throw new IllegalArgumentException("旁观者不能解绑终端");
            requireArgs(args, 0);
            String name = stations.unbind(pc);
            if (wired()) db().log(now, user + " 解绑终端 " + name);
            return "已解除 " + name + " 终端绑定";
        }
        if (app == STPC && op.equals("report") && duty && valid() && !player.isSpectator())
            return report(args, now);
        if (app == STPC
                && !wired()
                && (op.equals("login") || op.equals("logout"))
                && valid()
                && !player.isSpectator()) {
            requireArgs(args, 0);
            duty = op.equals("login");
            return duty ? "已在本站接班" : "已交班";
        }
        ensure();
        var db = db();
        rack.traffic(level.getGameTime());
        if (app == DMIS_MAINT) {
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
        if (op.equals("logout")) {
            requireArgs(args, 0);
            duty = false;
            db.log(now, user + " 交班");
            return "已交班";
        }
        if (op.equals("login")) {
            if (app == DMIS) {
                var updated = loginDispatch(db, date, hasPlan(), args, user, now);
                if (updated != null) plan = updated;
            } else {
                requireArgs(args, 0);
                db.log(now, user + " 接班");
            }
            duty = true;
            return "已接班";
        }
        if (app == STPC) {
            if (!duty) throw new IllegalArgumentException("请先登录");
            if (op.equals("sign")) {
                requireArgs(args, 1);
                UUID id;
                try {
                    id = UUID.fromString(args.getFirst());
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("请核对签收批次");
                }
                db.sign(station.board.site(), id, user, now);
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
                int dir;
                try {
                    dir = Integer.parseInt(args.get(0));
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("请核对邻站方向");
                }
                var day = db.day(RailwayClock.date());
                var sites = day.sites;
                var from = station.board.site();
                int index = -1;
                for (int i = 0; i < sites.size(); i++)
                    if (from.equals(sites.get(i).id())) index = i;
                int next = index + Integer.signum(dir);
                if (index < 0 || next < 0 || next >= sites.size() || next == index)
                    throw new IllegalArgumentException("请核对邻站");
                db.station(sites.get(next).id()).addMessage(msg);
                db.station(from).addMessage("发往 " + sites.get(next).name() + " " + msg);
                db.log(now, user + " " + msg);
                return "已发送";
            }
            throw new IllegalArgumentException("本站无此功能");
        }
        if (!duty) throw new IllegalArgumentException("请先接班登录");
        if (!hasPlan() || dayChanged() || expected != revision)
            throw new IllegalArgumentException("运行图已更新，请重新核对");
        var names = plan.names();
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
                        e.note = "调度员人工报点";
                        db.report(site, e);
                        return "已收点";
                    }
            throw new IllegalArgumentException("请核对运行线");
        }
        if (op.equals("issue")) {
            requireArgs(args, 3, 514);
            long start = midnight(plan.date) + plan.parseMoment(args.get(0), 0) * 60000L;
            long end = midnight(plan.date) + plan.parseMoment(args.get(1), 0) * 60000L;
            if (end <= start && !args.get(1).contains("/")) end += DAY;
            var selected = new LinkedHashSet<UUID>();
            for (String name : args.subList(2, args.size())) {
                int row = names.indexOf(name);
                if (row < 0) throw new IllegalArgumentException("请核对受令站");
                selected.add(plan.sites.get(row).id());
            }
            int count = db.issue(plan, selected, start, end, user, now);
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
            if (order.receivers().isEmpty() || !names.containsAll(order.receivers()))
                throw new IllegalArgumentException("请选择受令车站");
            for (String name : order.receivers())
                db.message(
                        plan.sites.get(names.indexOf(name)).id(),
                        "调度命令",
                        plan.section,
                        user,
                        "第 " + order.number() + " 号 " + order.train() + "\n" + order.text(),
                        now,
                        order.revision());
            stations.tick(level);
            return "命令已下达";
        }
        if (op.equals("memo")) {
            requireArgs(args, 2);
            int row = names.indexOf(args.getFirst());
            if (row < 0) throw new IllegalArgumentException("请选择车站");
            db.message(plan.sites.get(row).id(), "阶段记事", plan.section, user, args.get(1), now);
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
        requireArgs(args, 8);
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
        Event previous = station.waiting.get(key);
        if (previous == null)
            for (var waiting : station.waiting.values())
                if (waiting.key.equals(key)) {
                    previous = waiting;
                    break;
                }
        if (previous == null)
            for (var local : station.local)
                if (local.key.equals(key)) {
                    previous = local;
                    break;
                }
        if (previous == null) previous = office.events.get(key);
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
        boolean send = Boolean.parseBoolean(args.get(7));
        if (!send || !wired()) station.queueManual(e, send);
        else {
            station.local.removeIf(old -> old.key.equals(e.key));
            station.clearWaiting(e.key);
            db().report(site, e);
        }
        stations.setDirty();
        return !send ? "已登记" : !wired() ? "已登记，待补传" : "已上报";
    }
}
