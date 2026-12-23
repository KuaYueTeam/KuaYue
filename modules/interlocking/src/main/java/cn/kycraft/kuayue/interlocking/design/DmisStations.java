package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.dispatch.StationFeed;
import cn.kycraft.kuayue.time.RailwayClock;

import com.google.gson.Gson;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Station-side records survive closing the desk. Never loads a chunk to obtain an indication. */
final class DmisStations extends SavedData {
    private static final Gson JSON = new Gson();
    private static final int MAX_ROWS = 500;
    private final Map<String, Station> stations = new HashMap<>();

    private record Station(UUID host, long position, DmisTracker tracker) {}

    static DmisStations get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(
                        new Factory<>(DmisStations::new, DmisStations::load),
                        "kuayue_dmis_stations");
    }

    static DmisStations load(CompoundTag tag, HolderLookup.Provider registry) {
        var book = new DmisStations();
        for (var entry : tag.getList("Stations", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) entry;
            DmisTracker tracker = null;
            try {
                tracker =
                        JSON.fromJson(
                                new String(t.getByteArray("Tracker"), StandardCharsets.UTF_8),
                                DmisTracker.class);
            } catch (com.google.gson.JsonParseException ignored) {
            }
            if (tracker == null || tracker.diagram == null) continue;
            prune(tracker);
            var station = new Station(t.getUUID("Host"), t.getLong("Pos"), tracker);
            book.stations.put(station.host() + "/" + tracker.diagram.area(), station);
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
        var list = new ListTag();
        for (var station : stations.values()) {
            prune(station.tracker());
            if (station.tracker().rows.isEmpty()) continue;
            var t = new CompoundTag();
            t.putUUID("Host", station.host());
            t.putLong("Pos", station.position());
            t.putByteArray(
                    "Tracker", JSON.toJson(station.tracker()).getBytes(StandardCharsets.UTF_8));
            list.add(t);
        }
        tag.put("Stations", list);
        return tag;
    }

    void tick(ServerLevel level) {
        for (var station : stations.values()) {
            var tracker = station.tracker();
            if (tracker.activeRows().isEmpty()) continue;
            var pos = BlockPos.of(station.position());
            InterlockingHostEndpoint host = null;
            if (level.hasChunkAt(pos)
                    && level.getBlockEntity(pos) instanceof InterlockingHostEndpoint device
                    && station.host().equals(device.hostId())) host = device.currentInstallation();
            var snap = host != null && host.hostOnline() ? host.telemetrySnapshot() : null;
            var radio = StationFeed.advice();
            boolean collecting =
                    radio != null
                            && radio.collecting(level, station.host(), tracker.diagram.area());
            tickStation(
                    tracker,
                    snap,
                    RailwayClock.millis(),
                    level.getGameTime(),
                    collecting,
                    radio == null
                            ? null
                            : (train, stock, entry, through, direction) ->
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
                    radio == null
                            ? null
                            : train ->
                                    radio.target(
                                            level, station.host(), tracker.diagram.area(), train),
                    radio == null
                            ? null
                            : (train, body) ->
                                    radio.send(
                                            level,
                                            station.host(),
                                            tracker.diagram.area(),
                                            train,
                                            body));
        }
    }

    /**
     * Advance interlocking-backed train tracking independently from STPC/GSM-R collection state.
     * Unloading the STPC computer chunk suppresses wireless advice without dropping live
     * interlocking tracking.
     */
    void tickStation(
            DmisTracker tracker,
            StationTelemetry.StationTelemetrySnapshot snap,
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

    void checkDiagram(UUID host, DmisDiagram diagram) {
        var station = stations.get(host + "/" + diagram.area());
        if (station != null
                && !station.tracker().activeRows().isEmpty()
                && !station.tracker().compatible(diagram))
            throw new IllegalArgumentException("原图幅仍有在途车次，请先核对本站拓扑");
    }

    void report(
            UUID host,
            BlockPos pos,
            DmisDiagram diagram,
            String window,
            long expected,
            String number,
            String operator) {
        String key = host + "/" + diagram.area();
        var existing = stations.get(key);
        var tracker = existing == null ? new DmisTracker(diagram) : existing.tracker();
        if (!tracker.compatible(diagram)) {
            if (!tracker.activeRows().isEmpty())
                throw new IllegalArgumentException("本站有未结束的车次，请先核对原站场");
            var updated = new DmisTracker(diagram);
            updated.rows.addAll(tracker.rows);
            updated.revision = tracker.revision;
            tracker = updated;
        }
        tracker.report(expected, window, number, operator);
        prune(tracker);
        stations.put(key, new Station(host, pos.asLong(), tracker));
        setDirty();
    }

    CompoundTag view(UUID host, String area) {
        var result = new CompoundTag();
        var station = stations.get(host + "/" + area);
        if (station == null) return result;
        var tracker = station.tracker();
        result.putLong("Revision", tracker.revision);
        var list = new ListTag();
        // Transmit the recent log and all open windows. Older rows remain in saved data.
        var recent =
                new LinkedHashSet<>(
                        tracker.rows.reversed().subList(0, Math.min(100, tracker.rows.size())));
        recent.addAll(tracker.activeRows());
        for (var r : recent) {
            var row = new CompoundTag();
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
