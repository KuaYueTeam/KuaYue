package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;

import cn.kycraft.kuayue.interlocking.dispatch.StationFeed;
import cn.kycraft.kuayue.interlocking.dispatch.StationFeed.*;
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

    static WiredStations get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(
                        new Factory<>(WiredStations::new, WiredStations::read), "kuayue_stpc");
    }

    static final class Terminal {
        UUID cabinet, disk, owner;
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
        transient long sequence = -1;

        boolean sync(DispatchCentre db) {
            if (current == db && sequence == db.version()) return false;
            current = db;
            sequence = db.version();
            var office = db.station(board.site());
            received = office.receivedCopy();
            neighbours = db.adjacent(board.site());
            return true;
        }

        @FunctionalInterface
        interface StockMatcher {
            boolean matches(String area, UUID stock, String window);
        }

        String match(String ident, Event event, Office office) {
            return match(ident, event, office, StationFeed.provider()::sameStock);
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
            for (var existing : waiting.values())
                if (existing.key.equals(event.key) && existing.changed > event.changed) return;
            waiting.entrySet()
                    .removeIf(
                            en ->
                                    en.getValue().key.equals(event.key)
                                            && !en.getKey().equals(ident));
            waiting.put(ident, event);
        }

        void clearWaiting(String key) {
            waiting.entrySet()
                    .removeIf(en -> en.getKey().equals(key) || en.getValue().key.equals(key));
        }

        void queueManual(Event event, boolean send) {
            local.removeIf(old -> old.key.equals(event.key));
            clearWaiting(event.key);
            if (!send) local.add(event);
            else waiting.put(event.key, event);
        }

        Workstation pc(ServerLevel l) {
            if (!l.hasChunkAt(pos)) return null;
            if (cached == null || !cached.connected()) {
                if (!(l.getBlockEntity(pos) instanceof Workstation.Terminal computer)) return null;
                cached = computer.connect(Workstation.Software.STPC);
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
            if (desk.waiting.isEmpty()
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

    String unbind(Workstation pc) {
        var bound = desks.get(pc.diskId());
        if (bound != null && !bound.pos.equals(pc.position()))
            throw new IllegalArgumentException("请从原车务终端解除绑定");
        var removed = desks.remove(pc.diskId());
        if (removed == null) throw new IllegalArgumentException("本站尚未绑定机柜");
        pc.clearSelectedRack();
        setDirty();
        return removed.board.name();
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
        var d = old != null && old.board.site().equals(board.site()) ? old : new Terminal();
        if (d == old && !old.cabinet.equals(rack.id())) {
            // Matches refer to the old centre's visit keys. Re-evaluate provisional
            // automatic reports against the selected new centre before backfill.
            d.matches.clear();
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
        d.revision = -1;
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
                                                                            && world.hasChunkAt(
                                                                                    b.device())
                                                                    ? "联锁接线正常"
                                                                    : "联锁中断")
                                                    + (GsmEquipment.access(world, local) != null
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
            if (active != null && seen.add(t.cabinet + "/" + site)) {
                var db = getCentre(rack);
                if (db.receive(site, RailwayClock.millis())) rack.traffic(world.getGameTime());
            }
            if (pc.linkedEndpoints().contains(t.board.device())
                    && world.hasChunkAt(t.board.device())) {
                var snap = StationFeed.provider().reports(world, t.board);
                var rev = snap.getLong("Revision");
                if (t.revision != rev) {
                    for (Tag raw : snap.getList("Rows", Tag.TAG_COMPOUND)) {
                        var row = (CompoundTag) raw;
                        if (row.getBoolean("Check")
                                || row.getLong("Entered") == 0
                                        && row.getLong("Arrived") == 0
                                        && row.getLong("Departed") == 0) continue;
                        var event = new Event();
                        String ident =
                                t.board.host()
                                        + "/"
                                        + t.board.area()
                                        + "/"
                                        + row.getLong("Reported")
                                        + "/"
                                        + row.getString("Original");
                        event.key = ident;
                        event.in = row.getString("Original");
                        event.out = row.getString("Number");
                        event.entered = row.getLong("Entered");
                        event.arrived = row.getLong("Arrived");
                        event.departed = row.getLong("Departed");
                        event.left = row.getLong("Left");
                        event.changed =
                                Math.max(
                                        Math.max(event.entered, event.arrived),
                                        Math.max(event.left, event.departed));
                        event.operator = row.getString("Operator");
                        event.track = row.getString("Stock");
                        event.stock = row.getString("StockId");
                        event.through = row.getString("State").equals("通过");
                        event.key = t.match(ident, event, t.received);
                        t.queueAuto(ident, event);
                    }
                    t.revision = rev;
                    setDirty();
                }
            }
            if (active == null) continue;
            if (t.sync(getCentre(rack))) setDirty();
            if (t.waiting.isEmpty()) continue;
            var db = getCentre(rack);
            var deduped = new LinkedHashMap<String, Event>();
            for (var e : t.waiting.entrySet()) {
                Event event = e.getValue();
                if (!t.matches.containsKey(e.getKey())
                        && e.getKey().startsWith(t.board.host() + "/")) {
                    // Revalidate the provisional match on reconnect. The plan may have changed.
                    event.key = t.match(e.getKey(), event, db.station(site));
                    if (!event.key.equals(e.getKey())) {
                        t.matches.put(e.getKey(), event.key);
                        db.station(site).events.remove(e.getKey());
                        t.local.removeIf(old -> old.key.equals(e.getKey()));
                    }
                }
                event.key = t.matches.getOrDefault(e.getKey(), event.key);
                var prior = deduped.get(event.key);
                if (prior == null || event.changed >= prior.changed) deduped.put(event.key, event);
            }
            for (var event : deduped.values()) db.report(site, event);
            t.waiting.clear();
            rack.traffic(world.getGameTime());
            setDirty();
        }
    }

    static final class Radio implements StationFeed.Advice {
        private Terminal resolve(ServerLevel world, UUID host, String area) {
            Terminal found = null;
            for (var t : get(world).desks.values()) {
                if (!t.board.host().equals(host) || !t.board.area().equals(area)) continue;
                var pc = t.online(world, ServerRacks.get(world).find(t.cabinet));
                if (pc == null
                        || !pc.linkedEndpoints().contains(t.board.device())
                        || GsmEquipment.access(world, pc) == null) continue;
                if (found != null && !found.cabinet.equals(t.cabinet)) return null;
                if (found == null) found = t;
            }
            return found;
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
            var port = GsmEquipment.access(level, t.pc(level));
            return port == null
                    ? ""
                    : port.resolve(train)
                            .map(number -> t.cabinet + "/" + port.channel() + "/" + number)
                            .orElse("");
        }

        @Override
        public String text(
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
            if (t == null) return "";
            var db = getCentre(ServerRacks.get(level).find(t.cabinet));
            var visit = db.station(t.board.site()).effective(train, RailwayClock.millis());
            if (visit == null || !StationFeed.provider().sameStock(area, visit.stock(), window))
                return "";
            return advice(visit, t.board.name(), train, track, entry, through, direction);
        }

        @Override
        public boolean send(ServerLevel level, UUID host, String area, String train, String body) {
            var t = resolve(level, host, area);
            if (t == null || body.isBlank()) return false;
            return RadioDispatch.get(level)
                    .advise(
                            GsmEquipment.access(level, t.pc(level)),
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
        var rows = new ListTag();
        for (var t : desks.values()) {
            var n = new CompoundTag();
            n.putUUID("Disk", t.disk);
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
            n.putByteArray(
                    "Events", JSON.toJson(data).getBytes(java.nio.charset.StandardCharsets.UTF_8));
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

    private static WiredStations read(CompoundTag tag, HolderLookup.Provider p) {
        var all = new WiredStations();
        for (var raw : tag.getList("Stations", Tag.TAG_COMPOUND)) {
            var n = (CompoundTag) raw;
            var t = new Terminal();
            t.disk = n.getUUID("Disk");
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
                journal =
                        JSON.fromJson(
                                new String(
                                        n.getByteArray("Events"),
                                        java.nio.charset.StandardCharsets.UTF_8),
                                Journal.class);
            } catch (com.google.gson.JsonParseException ignored) {
            }
            if (journal != null) {
                if (journal.waiting != null) t.waiting.putAll(journal.waiting);
                if (journal.matches != null) t.matches.putAll(journal.matches);
                if (journal.local != null) t.local.addAll(journal.local);
                if (journal.received != null) t.received = journal.received;
                if (journal.neighbours != null) t.neighbours = journal.neighbours;
            }
            all.desks.put(t.disk, t);
        }
        return all;
    }
}
