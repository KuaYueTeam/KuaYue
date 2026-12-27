package cn.kycraft.kuayue.dispatch;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

/** Station-side records survive closing the desk. Never loads a chunk to obtain an indication. */
public final class DmisStations extends SavedData {
    private static final int MAX_ROWS = 500;
    private final Map<String, Station> stations = new HashMap<>();

    private final List<CompoundTag> damaged = new ArrayList<>();

    private boolean damaged(UUID host) {
        return damaged.stream().anyMatch(t -> t.hasUUID("Host") && host.equals(t.getUUID("Host")));
    }

    private record Station(UUID host, long position, DmisTracker tracker) {}

    /** Read the station log belonging to this level. */
    public static DmisStations get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(
                        new Factory<>(DmisStations::new, DmisStations::load),
                        "kuayue_dmis_stations");
    }

    static DmisStations load(CompoundTag tag, HolderLookup.Provider registry) {
        RailwayNbt.check(tag);
        var book = new DmisStations();
        for (var entry : tag.getList("Stations", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) entry;
            DmisTracker tracker = null;
            try {
                tracker =
                        RailwayNbt.model(t.get("Tracker"), DmisTracker.class);
                if (tracker == null || tracker.diagram == null || tracker.diagram.area() == null
                        || tracker.rows == null || !t.hasUUID("Host")) throw new IllegalArgumentException();
                for (var row : tracker.rows) {
                    if (row == null || row.number == null || row.window == null)
                        throw new IllegalArgumentException();
                    if (row.registration == null) row.registration = UUID.randomUUID();
                    if (row.sequence == 0) row.sequence = ++tracker.revision;
                }
                prune(tracker);
                var station = new Station(t.getUUID("Host"), t.getLong("Pos"), tracker);
                book.stations.put(station.host() + "/" + tracker.diagram.area(), station);
            } catch (RuntimeException invalid) {
                book.damaged.add(t.copy());
            }
        }
        return book;
    }

    private static void prune(DmisTracker tracker) {
        if (tracker.rows == null) return;
        tracker.rows.removeIf(Objects::isNull);
        if (tracker.rows.size() <= MAX_ROWS) return;
        int excess = tracker.rows.size() - MAX_ROWS;
        var keep = new ArrayList<DmisTracker.Row>(MAX_ROWS);
        for (var row : tracker.rows) {
            if (excess > 0 && !row.active()) {
                tracker.prunedThrough = Math.max(tracker.prunedThrough, row.sequence);
                excess--;
                continue;
            }
            keep.add(row);
        }
        tracker.rows.clear();
        tracker.rows.addAll(keep);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        RailwayNbt.stamp(tag);
        var list = new ListTag();
        damaged.forEach(t -> list.add(t.copy()));
        for (var station : stations.values()) {
            prune(station.tracker());
            if (station.tracker().rows.isEmpty()) continue;
            var t = new CompoundTag();
            t.putUUID("Host", station.host());
            t.putLong("Pos", station.position());
            t.put("Tracker", RailwayNbt.fields(station.tracker()));
            list.add(t);
        }
        tag.put("Stations", list);
        return tag;
    }

    /** Resolve only loaded, online hosts matching the recorded installation identity. */
    @FunctionalInterface
    public interface Source {
        /** Return the current observation or null when the source is unavailable. */
        StationObservation read(BlockPos position, UUID host);
    }

    /** Advance active registrations after this level's interlocking outputs have settled. */
    public void tick(ServerLevel level, Source source) {
        for (var station : stations.values()) {
            var tracker = station.tracker();
            if (tracker.activeRows().isEmpty()) continue;
            var pos = BlockPos.of(station.position());
            var snap = source.read(pos, station.host());
            var radio = StationFeed.advice();
            boolean collecting = radio.collecting(level, station.host(), tracker.diagram.area());
            String priorAlarm = tracker.alarm();
            tickStation(
                    tracker,
                    snap,
                    RailwayClock.millis(),
                    level.getGameTime(),
                    collecting,
                    (train, stock, entry, through, direction) ->
                            radio.text(
                                    level,
                                    station.host(),
                                    tracker.diagram.area(),
                                    train,
                                    stock.name(),
                                    stock.id(),
                                    entry,
                                    through,
                                    direction),
                    train ->
                            radio.target(
                                    level, station.host(), tracker.diagram.area(), train),
                    (train, body) ->
                            radio.send(
                                    level,
                                    station.host(),
                                    tracker.diagram.area(),
                                    train,
                                    body));
            if (!priorAlarm.equals(tracker.alarm()))
                radio.alarm(level, station.host(), tracker.diagram.area(), tracker.alarm());
        }
    }

    /**
     * Advance interlocking-backed train tracking independently from STPC/GSM-R collection state.
     * Unloading the STPC computer chunk suppresses wireless advice without dropping live
     * interlocking tracking.
     */
    void tickStation(
            DmisTracker tracker,
            StationObservation snap,
            long clockMillis,
            long gameTime,
            boolean collecting,
            DmisTracker.Formatter formatter,
            java.util.function.Function<String, String> target,
            java.util.function.BiPredicate<String, String> send) {
        if (tracker.tick(snap, clockMillis)) {
            prune(tracker);
            setDirty();
        }
        if (collecting
                && snap != null
                && formatter != null
                && target != null
                && send != null
                && tracker.advise(snap, gameTime, formatter, target, send)) {
            setDirty();
        }
    }

    /** Reject a topology change that would strand active registrations. */
    public void checkDiagram(UUID host, DmisDiagram diagram) {
        var station = stations.get(host + "/" + diagram.area());
        if (station != null
                && !station.tracker().activeRows().isEmpty()
                && !station.tracker().compatible(diagram))
            throw new IllegalArgumentException("原图幅仍有在途车次，请先核对本站拓扑");
    }

    /** Apply an operator report against the expected station revision. */
    public void report(
            UUID host,
            BlockPos pos,
            DmisDiagram diagram,
            String window,
            long expected,
            String number,
            String operator) {
        String key = host + "/" + diagram.area();
        if (damaged(host) && !stations.containsKey(key))
            throw new IllegalArgumentException("本站跟踪记录损坏，已保留原件，请恢复备份");
        var existing = stations.get(key);
        var tracker = existing == null ? new DmisTracker(diagram) : existing.tracker();
        if (!tracker.compatible(diagram)) {
            if (!tracker.activeRows().isEmpty())
                throw new IllegalArgumentException("本站有未结束的车次，请先核对原站场");
            var updated = new DmisTracker(diagram);
            updated.rows.addAll(tracker.rows);
            updated.revision = tracker.revision;
            updated.prunedThrough = tracker.prunedThrough;
            tracker = updated;
        }
        tracker.report(expected, window, number, operator);
        prune(tracker);
        stations.put(key, new Station(host, pos.asLong(), tracker));
        setDirty();
    }

    /** Return recent rows and active registrations for display. */
    public CompoundTag view(UUID host, String area) {
        return snapshot(host, area, null);
    }

    /** Return a bounded page following the persisted station cursor. */
    public CompoundTag reports(UUID host, String area, long after) {
        return snapshot(host, area, after);
    }

    private CompoundTag snapshot(UUID host, String area, Long after) {
        var result = new CompoundTag();
        var station = stations.get(host + "/" + area);
        if (station == null) {
            if (damaged(host)) result.putString("Error", "跟踪记录损坏，已保留原件");
            return result;
        }
        var tracker = station.tracker();
        result.putLong("Revision", tracker.revision);
        result.putString("Warning", tracker.alarm());
        var list = new ListTag();
        Collection<DmisTracker.Row> recent;
        if (after == null) {
            recent = new LinkedHashSet<>(tracker.rows.reversed().subList(0, Math.min(100, tracker.rows.size())));
            recent.addAll(tracker.activeRows());
        } else {
            if (tracker.prunedThrough > Math.max(0, after))
                result.putString("Error", "采集历史不完整，缺失范围 " + Math.max(1, after + 1)
                        + " 至 " + tracker.prunedThrough + "，请核对行车日志");
            recent = after == tracker.revision ? List.of() : tracker.rows.stream()
                    .filter(r -> r.sequence > after)
                    .sorted(Comparator.comparingLong(r -> r.sequence)).limit(64).toList();
            result.putBoolean("More", recent.size() == 64);
            if (recent.size() == 64)
                result.putLong("Revision", recent.stream().mapToLong(r -> r.sequence).max().orElseThrow());
        }
        for (var r : recent) {
            var row = new CompoundTag();
            row.putUUID("Registration", r.registration);
            row.putLong("Sequence", r.sequence);
            row.putBoolean("Cancelled", r.cancelled);
            row.putBoolean("Through", r.through);
            row.putString("Number", r.number);
            row.putString("Original", r.firstNumber);
            row.putString("Window", r.window);
            row.putString("Stock", r.stock);
            row.putString("StockId", r.stockId);
            row.putString("Entry", r.entry);
            row.putString("Exit", r.exit);
            row.putString("State", r.state());
            row.putString("Operator", r.operator);
            row.putLong("Reported", r.reported);
            row.putLong("Entered", r.entered);
            row.putLong("Arrived", r.arrived);
            row.putLong("Departed", r.departed);
            row.putLong("Left", r.left);
            row.putBoolean("Check", r.check);
            list.add(row);
        }
        result.put("Rows", list);
        return result;
    }
}
