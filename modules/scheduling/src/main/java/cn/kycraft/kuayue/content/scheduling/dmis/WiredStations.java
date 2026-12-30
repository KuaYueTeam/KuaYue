package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;

import cn.kycraft.kuayue.dispatch.StationFeed;
import cn.kycraft.kuayue.dispatch.StationFeed.*;
import cn.kycraft.kuayue.radio.*;
import cn.kycraft.kuayue.storage.*;
import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

/**
 * Persist STPC registration separately from the server. A closed menu is not a stopped terminal.
 */
final class WiredStations extends SavedData {
    private final Map<UUID, Terminal> desks = new LinkedHashMap<>();

    static final int MAX_ARCHIVES = 128;
    private final List<Terminal> detached = new ArrayList<>();

    // Received centre copies can age out. Never silently evict the only copy of a local
    // report, an outstanding handover, or an unreadable journal.
    private boolean pruneOldest() {
        var it = detached.iterator();
        while (it.hasNext()) {
            var saved = it.next();
            if (saved.destination == null && saved.damaged == null
                    && saved.waiting.isEmpty() && saved.local.isEmpty()) {
                it.remove();
                return true;
            }
        }
        return false;
    }

    private void archive(Terminal desk) {
        archive(desk, false);
    }

    private void archive(Terminal desk, boolean replacing) {
        if (!replacing && detached.size() >= MAX_ARCHIVES && !pruneOldest())
            throw new IllegalArgumentException("车务终端归档已满，请先恢复旧终端处理本地日志或接收移交");
        desk.cached = null;
        desk.current = null;
        desk.operator = "";
        desk.sequence = -1;
        detached.add(desk);
    }

    String alarm(UUID cabinet) {
        return desks.values().stream().filter(t -> cabinet.equals(t.cabinet) && !t.alarm().isBlank())
                .map(t -> t.board.name() + " " + t.alarm()).findFirst().orElse("");
    }

    static WiredStations get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(
                        new Factory<>(WiredStations::new, WiredStations::read), "kuayue_stpc");
    }

    static final class Terminal {
        UUID cabinet, disk, owner, destination;
        String radio = "", warning = "", gap = "";
        Tag damaged;
        transient String operator = "";
        String detachedBy = "";

        String alarm() {
            if (damaged != null) return "行车日志损坏，原件已保留，暂停补传";
            if (!warning.isEmpty()) return warning;
            if (!gap.isEmpty()) return gap;
            if (waiting.values().stream().anyMatch(e -> e.conflict)) return "报点冲突，请核对后重新上报";
            return "";
        }

        GsmNetwork.Port selectedRadio(List<GsmNetwork.Port> choices) {
            if (radio.isEmpty()) return choices.size() == 1 ? choices.getFirst() : null;
            return choices.stream().filter(port -> radio.equals(port.number())).findFirst().orElse(null);
        }

        GsmNetwork.Port port(ServerLevel level, Workstation computer) {
            return selectedRadio(GsmEquipment.terminals(level, computer));
        }

        boolean unresolved(List<GsmNetwork.Port> choices) {
            return (!radio.isEmpty() || !choices.isEmpty()) && selectedRadio(choices) == null;
        }

        BlockPos pos;
        Board board;
        long revision = -1;
        final Map<String, String> matches = new HashMap<>();
        final Map<String, Event> waiting = new LinkedHashMap<>();
        final List<Event> local = new ArrayList<>();
        transient Workstation cached;
        // Copy only records actually received while the cable was up.
        Office received = new Office();
        Map<String, DeskConnection.Neighbour> neighbours = Map.of();
        transient DispatchCentre current;
        transient long sequence = -1, mailVersion = -1;

        boolean sync(DispatchCentre db) {
            var office = db.station(board.site());
            if (current == db && sequence == office.changes) return false;
            if (current != db || mailVersion != office.mailVersion) {
                received = office.receivedCopy();
                mailVersion = office.mailVersion;
            } else {
                received.events.clear();
                received.events.putAll(office.events);
                received.messages.clear();
                received.messages.addAll(office.messages);
            }
            current = db;
            sequence = office.changes;
            neighbours = db.adjacent(board.site());
            return true;
        }

        @FunctionalInterface
        interface StockMatcher {
            boolean matches(String area, UUID stock, String window);
        }

        String match(String ident, Event event, Office office) {
            return match(ident, event, office, (area, stock, window) -> StationFeed.provider().sameStock(area, stock, window));
        }

        String match(String ident, Event event, Office office, StockMatcher sameStock) {
            var known = matches.get(ident);
            if (known != null) return known;
            Visit visit = findVisit(event.in, event, office, sameStock);
            if (visit == null
                    && event.out != null
                    && !event.out.isBlank()
                    && !event.out.equals(event.in))
                visit = findVisit(event.out, event, office, sameStock);
            return visit != null ? visit.key() : ident;
        }

        private Visit findVisit(
                String number, Event event, Office office, StockMatcher sameStock) {
            if (number == null || number.isBlank()) return null;
            Visit visit = office.effective(number, event.changed);
            return visit != null && sameStock.matches(board.area(), visit.stock(), event.stock)
                    ? visit
                    : null;
        }

        void queueAuto(String ident, Event event) {
            event.source = ident;
            event.terminal = disk;
            var manual = waiting.get(event.key);
            if (manual != null && (manual.submission != null || manual != waiting.get(ident))) {
                if (manual.source.equals(ident) && manual.sequence >= event.sequence) return;
                mergeTelemetry(manual, event);
                return;
            }
            var prior = waiting.get(ident);
            if (prior != null && prior.sequence >= event.sequence) return;
            waiting.put(ident, event);
        }

        private static void mergeTelemetry(Event manual, Event automatic) {
            manual.source = automatic.source;
            manual.sequence = automatic.sequence;
            manual.entered = automatic.entered;
            manual.left = automatic.left;
            manual.stock = automatic.stock;
            manual.preserve(automatic, ~manual.edits & ~Event.NOTE);
        }

        void clearWaiting(String key) {
            waiting.entrySet().removeIf(en -> en.getKey().equals(key) || en.getValue().key.equals(key));
        }

        void queueManual(Event event, boolean send) {
            local.removeIf(old -> old.key.equals(event.key));
            if (!send) {
                local.add(event);
                return;
            }
            for (var old : waiting.values())
                if (old.key.equals(event.key) && !old.source.isBlank()) {
                    mergeTelemetry(event, old);
                    break;
                }
            clearWaiting(event.key);
            waiting.put(event.key, event);
        }

        void collect(CompoundTag row) {
            String ident = board.host() + "/" + board.area() + "/" + row.getUUID("Registration");
            if (row.getBoolean("Check") || row.getBoolean("Cancelled")) {
                for (var it = waiting.values().iterator(); it.hasNext();) {
                    var e = it.next();
                    if (!ident.equals(e.source)) continue;
                    if (e.submission == null) it.remove();
                    else e.conflict = true;
                }
                return;
            }
            if (row.getLong("Entered") == 0 && row.getLong("Arrived") == 0
                    && row.getLong("Departed") == 0) return;
            var event = new Event();
            event.sequence = row.getLong("Sequence");
            event.in = row.getString("Original");
            event.out = row.getString("Number");
            event.entered = row.getLong("Entered");
            event.arrived = row.getLong("Arrived");
            event.departed = row.getLong("Departed");
            event.left = row.getLong("Left");
            event.changed = Math.max(Math.max(event.entered, event.arrived), Math.max(event.left, event.departed));
            event.operator = row.getString("Operator");
            event.track = row.getString("Stock");
            event.stock = row.getString("StockId");
            event.through = row.getBoolean("Through");
            event.key = match(ident, event, received);
            var stored = received.events.get(event.key);
            if (stored != null) {
                event.preserve(stored, stored.edits);
                event.version = stored.version;
            }
            queueAuto(ident, event);
        }

        boolean flush(DispatchCentre db, int budget, boolean linked) {
            boolean changed = false;
            var office = db.station(board.site());
            for (var it = waiting.entrySet().iterator(); it.hasNext() && budget > 0;) {
                var entry = it.next();
                var e = entry.getValue();
                if (e.conflict || !linked && !e.source.isEmpty()) continue;
                budget--;
                changed = true;
                String source = e.source;
                if (e.submission == null && !source.isBlank()) e.key = match(source, e, office);
                var result = db.report(board.site(), e);
                if (result == Result.CONFLICT) {
                    e.conflict = true;
                    continue;
                }
                if (!source.isBlank() && !e.key.equals(source)) {
                    matches.put(source, e.key);
                    var provisional = office.events.get(source);
                    if (provisional != null && provisional.edits == 0) office.events.remove(source);
                }
                it.remove();
            }
            return changed;
        }

        Workstation pc(ServerLevel l) {
            if (!l.hasChunkAt(pos)) {
                if (cached == null || !cached.connected())
                    cached = cn.kycraft.kuayue.storage.StationLinks.get(l).station(l, pos, disk, cabinet);
                return cached;
            }
            if (cached == null || !cached.connected()) {
                if (!(l.getBlockEntity(pos) instanceof Workstation.Terminal computer)) return null;
                cached = computer.connect(SchedulingSoftware.STPC);
            }
            return cached != null
                            && disk.equals(cached.diskId())
                            && cabinet.equals(cached.selectedRack())
                    ? cached
                    : null;
        }

        Workstation online(ServerLevel level, ServerRacks.Rack rack) {
            if (rack == null || !rack.running(SERVICE) || !rack.id().equals(cabinet)) return null;
            var pc = pc(level);
            return pc != null && pc.racks().contains(rack) ? pc : null;
        }
    }

    Terminal local(Workstation terminal) {
        return desks.get(terminal.diskId());
    }

    static boolean isOfflineBinding(Terminal local, Workstation pc, ServerRacks racks) {
        return local != null
                && local.cabinet.equals(pc.selectedRack())
                && local.pos.equals(pc.position())
                && racks.find(local.cabinet) != null
                && pc.racks().stream().noneMatch(r -> r.id().equals(local.cabinet));
    }

    static boolean isKnownBinding(
            Terminal local, Workstation pc, UUID requested, ServerRacks racks) {
        return local != null
                && local.cabinet.equals(requested == null ? pc.selectedRack() : requested)
                && local.pos.equals(pc.position())
                && racks.find(local.cabinet) != null;
    }

    static ServerRacks.Rack resolveRack(
            Terminal local, Workstation pc, UUID requested, ServerRacks racks) {
        boolean known = isKnownBinding(local, pc, requested, racks);
        var rack = known && requested == null ? racks.find(local.cabinet) : selected(pc, requested);
        if (rack == null) throw new IllegalArgumentException("未找到本站机柜");
        return rack;
    }

    void onRackPurged(UUID rackId) {
        if (rackId == null) return;
        boolean changed = false;
        var it = desks.values().iterator();
        while (it.hasNext()) {
            var desk = it.next();
            if (!rackId.equals(desk.cabinet)) continue;
            if (desk.damaged == null && desk.waiting.isEmpty()
                    && desk.local.isEmpty()
                    && desk.matches.isEmpty()
                    && desk.received.mail.isEmpty()
                    && desk.received.events.isEmpty()
                    && desk.received.signed.isEmpty()) it.remove();
            else {
                desk.cached = null;
                desk.current = null;
                desk.sequence = -1;
            }
            changed = true;
        }
        if (changed) setDirty();
    }

    // A release is addressed to one wired cabinet. Reopening at the origin revokes it.
    void offer(Workstation pc, UUID destination) {
        var source = local(pc);
        if (source == null || !source.pos.equals(pc.position()) || source.damaged != null
                || source.cabinet.equals(destination)
                || pc.racks().stream().noneMatch(r -> r.id().equals(destination) && r.running(SERVICE)))
            throw new IllegalArgumentException("请接入目标机柜并启动中心");
        unbind(pc);
        source.destination = destination;
    }

    List<Terminal> offers(Terminal target) {
        return detached.stream().filter(t -> target.cabinet.equals(t.destination)
                && t.disk.equals(target.disk) && t.pos.equals(target.pos)
                && t.board.site().equals(target.board.site())).toList();
    }

    void accept(Terminal target, UUID from) {
        var source = offers(target).stream().filter(t -> t.cabinet.equals(from)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("原站移交已失效"));
        if (target != desks.get(target.disk) || source.damaged != null || target.damaged != null)
            throw new IllegalArgumentException("请核对本站登记及日志");
        // The receiving centre keeps its own releases and signatures. Manual points require
        // review against the new centre. Automatic records can only be rematched by source.
        for (var e : source.local) target.local.add(transferred(e));
        for (var e : source.waiting.values()) {
            if (!e.source.isBlank() && e.submission == null) {
                e.key = e.source;
                target.queueAuto(e.source, e);
            } else {
                var saved = transferred(e);
                saved.conflict = true;
                target.waiting.put(saved.key, saved);
            }
        }
        source.local.clear();
        source.waiting.clear();
        source.destination = null;
        setDirty();
    }

    private static Event transferred(Event e) {
        e.key = UUID.randomUUID().toString();
        e.source = "";
        e.sequence = e.version = 0;
        return e;
    }

    String unbind(Workstation pc) {
        var bound = desks.get(pc.diskId());
        if (bound != null && !bound.pos.equals(pc.position()))
            throw new IllegalArgumentException("请从原车务终端解除绑定");
        if (bound == null) throw new IllegalArgumentException("本站尚未绑定机柜");
        archive(bound);
        desks.remove(pc.diskId());
        pc.clearSelectedRack();
        setDirty();
        return bound.board.name();
    }

    Terminal open(ServerLevel world, ServerRacks.Rack rack, Workstation pc, String file) {
        var old = local(pc);
        if (old != null
                && old.pos.equals(pc.position())
                && old.cabinet.equals(rack.id())
                && file.isEmpty()) return old;
        return open(
                ServerRacks.get(world),
                rack,
                pc,
                StationFeed.provider().boards(world, pc, file),
                RailwayClock.millis());
    }

    Terminal open(
            ServerRacks racks,
            ServerRacks.Rack rack,
            Workstation pc,
            List<Board> boards,
            long now) {
        var old = local(pc);
        if (boards.size() != 1) throw new IllegalArgumentException("请在文件管理中选用单站画面");
        var board = boards.getFirst();
        if (old != null && old.owner == null) {
            var originalRack = racks.find(old.cabinet);
            if (originalRack != null) old.owner = originalRack.owner();
        }
        if (old != null && !old.pos.equals(pc.position()))
            throw new IllegalArgumentException("请从原车务终端操作");
        if (old != null && !old.cabinet.equals(rack.id()) && !pc.racks().contains(rack))
            throw new IllegalArgumentException("请用原车务终端接入新机柜后迁移");
        if (old != null
                && (!old.cabinet.equals(rack.id()) || !old.board.site().equals(board.site()))
                && !old.waiting.isEmpty()
                && (racks.find(old.cabinet) != null || !old.board.site().equals(board.site())))
            throw new IllegalArgumentException("原站有报点待补传，请先接回原机柜");
        if (old != null && !old.board.site().equals(board.site())
                && (!old.local.isEmpty() || !old.matches.isEmpty()
                        || !old.received.mail.isEmpty() || !old.received.events.isEmpty()
                        || !old.received.signed.isEmpty()))
            throw new IllegalArgumentException("原站记录尚在，请先从原终端解除绑定");
        if (old != null && !old.cabinet.equals(rack.id()) && racks.find(old.cabinet) != null)
            throw new IllegalArgumentException("请先从原中心解绑，原站资料将单独保留");
        boolean changingSite = old != null && !old.board.site().equals(board.site());
        var d = old != null && !changingSite ? old : detached.stream().filter(t -> t.disk.equals(pc.diskId())
                && t.pos.equals(pc.position()) && t.cabinet.equals(rack.id())
                && t.board.site().equals(board.site())).findFirst().orElseGet(Terminal::new);
        // Reopening an archived entry frees its slot before archiving the previous site.
        boolean restored = detached.remove(d);
        if (changingSite) archive(old, restored);
        d.destination = null;
        boolean sameSource = d.board != null && d.board.host().equals(board.host())
                && d.board.area().equals(board.area());
        if (d == old && !old.cabinet.equals(rack.id())) {
            // Matches refer to the old centre's visit keys. Re-evaluate provisional
            // automatic reports against the selected new centre before backfill.
            d.matches.clear();
            d.received = new Office();
            d.neighbours = Map.of();
            d.current = null;
            d.operator = "";
            for (var entry : d.waiting.entrySet())
                if (entry.getKey().startsWith(d.board.host() + "/"))
                    entry.getValue().key = entry.getKey();
        }
        d.disk = pc.diskId();
        d.cabinet = rack.id();
        d.owner = rack.owner();
        d.pos = pc.position();
        d.board = board;
        d.cached = pc;
        if (!sameSource) d.revision = -1;
        desks.put(d.disk, d);
        var db = getCentre(rack);
        db.station(board.site()).name = board.name();
        db.log(now, "登记 " + board.name());
        setDirty();
        return d;
    }

    static DispatchCentre getCentre(ServerRacks.Rack rack) {
        return DispatchCentre.get(rack);
    }

    record TerminalInfo(UUID disk, UUID site, String name, boolean online, String detail) {}

    List<TerminalInfo> list(ServerLevel world, ServerRacks.Rack rack) {
        return list(world, ServerRacks.get(world), rack);
    }

    List<TerminalInfo> list(ServerLevel world, ServerRacks racks, ServerRacks.Rack rack) {
        var result = new ArrayList<TerminalInfo>();
        for (var desk : desks.values()) {
            boolean orphaned = racks.find(desk.cabinet) == null;
            if (!rack.id().equals(desk.cabinet)
                    && (!orphaned || desk.owner == null || !desk.owner.equals(rack.owner())))
                continue;
            var local = orphaned || world == null ? null : desk.online(world, rack);
            var b = desk.board;
            String detail =
                    b.name()
                            + " "
                            + b.site().toString().substring(0, 8)
                            + "   "
                            + (orphaned
                                    ? "原机柜已清除"
                                    : local == null
                                            ? "脱机"
                                            : "在线   "
                                                    + (local.linkedEndpoints().contains(b.device())
                                                                    ? "联锁接线正常"
                                                                    : "联锁中断")
                                                    + (desk.port(world, local) != null
                                                            ? "   G网接入"
                                                            : "   G网未接"));
            result.add(new TerminalInfo(desk.disk, b.site(), b.name(), local != null, detail));
        }
        return List.copyOf(result);
    }

    String removeOffline(ServerLevel world, ServerRacks.Rack rack, UUID disk) {
        return removeOffline(world, ServerRacks.get(world), rack, disk);
    }

    String removeOffline(ServerLevel world, ServerRacks racks, ServerRacks.Rack rack, UUID disk) {
        var desk = desks.get(disk);
        if (desk == null) throw new IllegalArgumentException("未找到该车站终端");
        boolean orphaned = racks.find(desk.cabinet) == null;
        if (!rack.id().equals(desk.cabinet)
                && (!orphaned || desk.owner == null || !desk.owner.equals(rack.owner())))
            throw new IllegalArgumentException("未找到该车站终端");
        if (!orphaned && world != null && desk.online(world, rack) != null)
            throw new IllegalArgumentException("在线终端不可移除");
        archive(desk);
        desks.remove(disk);
        setDirty();
        return desk.board.name();
    }

    List<Source> sources(ServerLevel world, ServerRacks.Rack rack) {
        var result = new LinkedHashMap<UUID, Source>();
        for (var desk : desks.values())
            if (rack.id().equals(desk.cabinet)) {
                var pc = desk.online(world, rack);
                var prior = result.get(desk.board.site());
                if (prior == null || prior.terminal() == null)
                    result.put(desk.board.site(), new Source(desk.board, pc));
            }
        return List.copyOf(result.values());
    }

    GsmNetwork.Port radio(ServerLevel level, ServerRacks.Rack rack, Set<UUID> sites) {
        GsmNetwork.Port unique = null;
        for (var t : desks.values()) {
            if (t.damaged != null || !sites.contains(t.board.site())) continue;
            var pc = t.online(level, rack);
            if (pc == null) continue;
            var choices = GsmEquipment.terminals(level, pc);
            if (t.unresolved(choices)) throw new IllegalArgumentException(
                    t.board.name() + " 请在车务终端核对 G 网接入终端");
            var port = t.selectedRadio(choices);
            if (port == null) continue;
            if (unique != null && !unique.number().equals(port.number()))
                throw new IllegalArgumentException("受令范围有多个 G 网接入终端，请核对受令站和本站选择");
            unique = port;
        }
        return unique;
    }

    static boolean needsChoice(Workstation pc) {
        var choices = pc.racks();
        return choices.size() > 1
                || (choices.size() == 1
                        && pc.selectedRack() != null
                        && !pc.selectedRack().equals(choices.getFirst().id()));
    }

    /** Resolve the clicked machine by identity, never by its position in the displayed list. */
    static ServerRacks.Rack selected(Workstation pc, UUID requested) {
        var choices = pc.racks();
        if (choices.isEmpty()) throw new IllegalArgumentException("请用信号线接入服务器机柜");
        var id = requested != null ? requested : pc.selectedRack();
        if (id == null && choices.size() == 1) return choices.getFirst();
        return choices.stream()
                .filter(r -> r.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("所选机柜接线已断开，请重新选择调度中心"));
    }

    void tick(ServerLevel world) {
        Set<String> seen = new HashSet<>();
        var racks = ServerRacks.get(world);
        for (var t : desks.values()) {
            var rack = racks.find(t.cabinet);
            if (rack == null) continue;
            var pc = t.pc(world);
            if (pc == null) continue;
            var active = t.online(world, rack);
            var site = t.board.site();
            if (t.damaged != null) continue;
            if (active != null && seen.add(t.cabinet + "/" + site)) {
                var db = getCentre(rack);
                if (db.receive(site, RailwayClock.millis())) rack.traffic(world.getGameTime());
            }
            if (active != null && t.sync(getCentre(rack))) setDirty();
            boolean linked = pc.linkedEndpoints().contains(t.board.device());
            if (linked) {
                var snap = StationFeed.provider().reports(world, t.board, t.revision);
                if (snap.contains("Error") && !t.gap.equals(snap.getString("Error"))) {
                    // An acknowledgement must not revive a registration that might have been withdrawn
                    // in the missing interval. A new, complete observation can still supersede it.
                    for (var queued : t.waiting.values())
                        if (!queued.source.isEmpty()) queued.conflict = true;
                    t.gap = snap.getString("Error");
                    setDirty();
                }
                if (snap.contains("Warning") && !t.warning.equals(snap.getString("Warning"))) {
                    t.warning = snap.getString("Warning");
                    setDirty();
                }
                if (!snap.contains("Revision")) linked = false;
                else {
                    long rev = snap.getLong("Revision");
                    if (t.revision != rev) {
                        for (Tag raw : snap.getList("Rows", Tag.TAG_COMPOUND)) t.collect((CompoundTag) raw);
                        t.revision = rev;
                        setDirty();
                    }
                    if (snap.getBoolean("More")) continue;
                }
            }
            if (active == null || t.waiting.isEmpty()) continue;
            // Reconcile withdrawals before sending queued observations from an interrupted feed.
            if (t.flush(getCentre(rack), 32, linked)) {
                rack.traffic(world.getGameTime());
                setDirty();
            }
        }
    }

    static final class Radio implements StationFeed.Advice {
        private Terminal resolve(ServerLevel world, UUID host, String area) {
            Terminal found = null;
            String number = null;
            for (var t : get(world).desks.values()) {
                if (t.damaged != null || !t.board.host().equals(host) || !t.board.area().equals(area)) continue;
                var pc = t.online(world, ServerRacks.get(world).find(t.cabinet));
                if (pc == null || !pc.linkedEndpoints().contains(t.board.device())) continue;
                var choices = GsmEquipment.terminals(world, pc);
                if (t.unresolved(choices)) return null;
                var port = t.selectedRadio(choices);
                if (port == null) continue;
                if (found != null && (!found.cabinet.equals(t.cabinet)
                        || !found.board.site().equals(t.board.site())
                        || !port.number().equals(number))) return null;
                found = t;
                number = port.number();
            }
            return found;
        }

        @Override
        public boolean managed(ServerLevel level, UUID host, String area) {
            var racks = ServerRacks.get(level);
            return get(level).desks.values().stream().anyMatch(t -> host.equals(t.board.host())
                    && area.equals(t.board.area()) && racks.find(t.cabinet) != null);
        }

        @Override
        public void alarm(ServerLevel level, UUID host, String area, String message) {
            var book = get(level);
            for (var t : book.desks.values()) {
                if (!host.equals(t.board.host()) || !area.equals(t.board.area()) || t.warning.equals(message)) continue;
                t.warning = message;
                book.setDirty();
            }
        }

        @Override
        public boolean collecting(ServerLevel level, UUID host, String area) {
            boolean registered = false;
            var racks = ServerRacks.get(level);
            for (var t : get(level).desks.values()) {
                if (!t.board.host().equals(host) || !t.board.area().equals(area)) continue;
                if (racks.find(t.cabinet) == null) continue;
                registered = true;
                var pc = t.pc(level);
                if (pc != null && pc.linkedEndpoints().contains(t.board.device())) return true;
            }
            return !registered;
        }

        @Override
        public String target(ServerLevel level, UUID host, String area, String train) {
            var t = resolve(level, host, area);
            if (t == null) return "";
            var port = t.port(level, t.pc(level));
            return port == null
                    ? ""
                    : port.resolve(train)
                            .map(number -> t.cabinet + "/" + port.number() + "/" + port.channel() + "/" + number)
                            .orElse("");
        }

        @Override
        public Notice text(
                ServerLevel level,
                UUID host,
                String area,
                String train,
                String track,
                String window,
                boolean entry,
                boolean through,
                String direction) {
            var t = resolve(level, host, area);
            if (t == null) return Notice.NONE;
            var db = getCentre(ServerRacks.get(level).find(t.cabinet));
            var visit = db.station(t.board.site()).effective(train, RailwayClock.millis());
            if (visit == null || !StationFeed.provider().sameStock(area, visit.stock(), window))
                return Notice.NONE;
            return new Notice(t.board.name(), advice(visit, t.board.name(), train, track, entry, through, direction),
                    entry && through && visit.kind() == Kind.THROUGH);
        }

        @Override
        public boolean send(ServerLevel level, UUID host, String area, String train, String body) {
            var t = resolve(level, host, area);
            if (t == null || body.isBlank()) return false;
            return RadioDispatch.get(level)
                    .advise(
                            t.port(level, t.pc(level)),
                            t.cabinet,
                            train,
                            t.board.name(),
                            body);
        }
    }

    static String advice(
            Visit visit,
            String name,
            String train,
            String track,
            boolean entry,
            boolean through,
            String direction) {
        if (visit == null
                || !visit.track().equals(track)
                || !(entry ? visit.in() : visit.out()).equals(train)) return "";
        if (!entry && (visit.kind() == Kind.TERMINAL || visit.kind() == Kind.BOUNDARY)) return "";
        track = track.replaceFirst("(?<=[0-9Ⅰ-Ⅻ])[Gg]$", "");
        String header =
                train
                        + "次，"
                        + name
                        + (name.endsWith("站") ? "" : "站")
                        + track
                        + (track.endsWith("道") ? "" : "道");
        if (!entry)
            return header + "，" + (direction.isBlank() ? "" : "往" + direction + "方向，") + "出站信号已开放。";
        return switch (visit.kind()) {
            case STOP, TERMINAL -> header + "停车，进站信号已开放。";
            case THROUGH -> through ? header + "通过，进、出站信号已开放。" : header + "，进站信号已开放，注意出站信号。";
            default -> "";
        };
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider p) {
        RailwayNbt.stamp(tag);
        var rows = new ListTag();
        for (var t : java.util.stream.Stream.concat(desks.values().stream(), detached.stream()).toList()) {
            var n = new CompoundTag();
            n.putBoolean("Detached", t != desks.get(t.disk));
            n.putString("DetachedBy", t.detachedBy);
            if (t.destination != null) n.putUUID("Destination", t.destination);
            n.putString("Warning", t.warning);
            n.putString("Gap", t.gap);
            n.putUUID("Disk", t.disk);
            n.putString("Radio", t.radio);
            n.putUUID("Rack", t.cabinet);
            if (t.owner != null) n.putUUID("Owner", t.owner);
            n.putLong("Pos", t.pos.asLong());
            n.putString("Name", t.board.name());
            n.putString("Area", t.board.area());
            n.putUUID("Site", t.board.site());
            n.putUUID("Host", t.board.host());
            n.putLong("Device", t.board.device().asLong());
            n.putByteArray("Drawing", t.board.drawing());
            n.putLong("Revision", t.revision);
            var data = new Journal(t.waiting, t.matches, t.local, t.received, t.neighbours);
            n.put("Events", t.damaged != null ? t.damaged.copy() : RailwayNbt.fields(data));
            rows.add(n);
        }
        tag.put("Stations", rows);
        return tag;
    }

    private record Journal(
            Map<String, Event> waiting,
            Map<String, String> matches,
            List<Event> local,
            Office received,
            Map<String, DeskConnection.Neighbour> neighbours) {}

    static WiredStations read(CompoundTag tag, HolderLookup.Provider p) {
        RailwayNbt.check(tag);
        var all = new WiredStations();
        for (var raw : tag.getList("Stations", Tag.TAG_COMPOUND)) {
            var n = (CompoundTag) raw;
            var t = new Terminal();
            t.disk = n.getUUID("Disk");
            t.radio = n.getString("Radio");
            t.cabinet = n.getUUID("Rack");
            if (n.hasUUID("Owner")) t.owner = n.getUUID("Owner");
            t.pos = BlockPos.of(n.getLong("Pos"));
            t.board =
                    new Board(
                            n.getUUID("Site"),
                            n.getString("Name"),
                            n.getUUID("Host"),
                            BlockPos.of(n.getLong("Device")),
                            n.getString("Area"),
                            n.getByteArray("Drawing"));
            t.revision = n.getLong("Revision");
            Journal journal = null;
            try {
                journal = RailwayNbt.model(n.get("Events"), Journal.class);
            } catch (RuntimeException invalid) {
                // Preserve the exact damaged field below, including a non-compound tag.
            }
            t.warning = n.getString("Warning");
            t.gap = n.getString("Gap");
            t.detachedBy = n.getString("DetachedBy");
            if (n.hasUUID("Destination")) t.destination = n.getUUID("Destination");
            if (journal == null || journal.waiting == null || journal.matches == null || journal.local == null
                    || journal.received == null || journal.waiting.containsValue(null) || journal.local.contains(null)
                    || journal.received.mail == null || journal.received.events == null || journal.received.signed == null) {
                t.damaged = n.contains("Events") ? n.get("Events").copy() : new CompoundTag();
            } else {
                if (journal.waiting != null) t.waiting.putAll(journal.waiting);
                if (journal.matches != null) t.matches.putAll(journal.matches);
                if (journal.local != null) t.local.addAll(journal.local);
                if (journal.received != null) t.received = journal.received;
                if (journal.neighbours != null) t.neighbours = journal.neighbours;
            }
            if (n.getBoolean("Detached")) all.detached.add(t);
            else all.desks.put(t.disk, t);
        }
        // Oversized old archives containing only protected entries can shrink by rebinding.
        while (all.detached.size() > MAX_ARCHIVES && all.pruneOldest()) all.setDirty();
        return all;
    }
}
