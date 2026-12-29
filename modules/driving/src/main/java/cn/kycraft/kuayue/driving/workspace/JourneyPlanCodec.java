package cn.kycraft.kuayue.driving.workspace;

import cn.kycraft.kuayue.driving.data.LkjData.SignalKind;
import cn.kycraft.kuayue.driving.data.LkjSurveyRefresh.Conflict;
import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan;
import cn.kycraft.kuayue.driving.survey.LkjLineMap.Vertex;
import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan.*;
import cn.kycraft.kuayue.interlocking.survey.SurveyOverview;

import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Dialog-only wire data. The map contains no editable drawings or project history. */
final class JourneyPlanCodec {
    private JourneyPlanCodec() {}

    private static <T> void rows(CompoundTag tag, String key, Collection<T> items, BiConsumer<CompoundTag, T> write) {
        if (items.isEmpty()) return;
        var list = new ListTag();
        for (var item : items) {
            var value = new CompoundTag();
            write.accept(value, item);
            list.add(value);
        }
        tag.put(key, list);
    }

    private static <T> List<T> rows(CompoundTag tag, String key, Function<CompoundTag, T> read) {
        return tag.getList(key, Tag.TAG_COMPOUND).stream().map(v -> read.apply((CompoundTag) v)).toList();
    }

    private static void pair(CompoundTag tag, Pair pair) {
        tag.putUUID("up", pair.up());
        tag.putUUID("down", pair.down());
    }

    private static Pair pair(CompoundTag tag) {
        return new Pair(tag.getUUID("up"), tag.getUUID("down"));
    }

    private static void points(CompoundTag tag, List<Vec3> points) {
        long[] data = new long[points.size() * 3];
        int i = 0;
        for (var point : points) {
            data[i++] = Double.doubleToLongBits(point.x);
            data[i++] = Double.doubleToLongBits(point.y);
            data[i++] = Double.doubleToLongBits(point.z);
        }
        tag.putLongArray("points", data);
    }

    private static List<Vec3> points(CompoundTag tag) {
        var data = tag.getLongArray("points");
        var points = new ArrayList<Vec3>();
        for (int i = 0; i < data.length; i += 3)
            points.add(new Vec3(Double.longBitsToDouble(data[i]), Double.longBitsToDouble(data[i + 1]),
                    Double.longBitsToDouble(data[i + 2])));
        return points;
    }

    static void write(CompoundTag root, LkjJourneyPlan plan) {
        if (plan.equals(LkjJourneyPlan.EMPTY)) return;
        var tag = new CompoundTag();
        if (plan.focus() != null) tag.putUUID("focus", plan.focus());
        rows(tag, "stations", plan.map().stations(), (v, s) -> {
            v.putUUID("id", s.id());
            v.putString("name", s.name());
            points(v, List.of(s.point()));
        });
        rows(tag, "rails", plan.map().strokes(), (v, s) -> {
            if (s.station() != null) v.putUUID("station", s.station());
            if (s.visit() != null) v.putUUID("visit", s.visit());
            points(v, s.points());
        });
        rows(tag, "paths", plan.visits().entrySet(), (v, e) -> {
            v.putUUID("option", e.getKey());
            rows(v, "visits", e.getValue(), (part, id) -> part.putUUID("id", id));
        });
        rows(tag, "adopted", plan.adopted().entrySet(), (v, e) -> {
            v.putUUID("id", e.getKey());
            pair(v, e.getValue());
        });
        rows(tag, "proposals", plan.proposals(), (v, row) -> {
            pair(v, row.pair());
            v.putString("upName", row.up());
            v.putString("downName", row.down());
            v.putBoolean("checked", row.checked());
        });
        rows(tag, "turns", plan.turns(), (v, row) -> {
            v.putUUID("owner", row.owner());
            v.putUUID("exit", row.exit());
            v.putUUID("target", row.target());
            v.putInt("number", row.number());
        });
        rows(tag, "conflicts", plan.conflicts(), (v, row) -> {
            v.putUUID("id", row.id());
            v.putString("route", row.route());
            v.putDouble("at", row.at());
            v.putString("kind", row.kind().name());
            v.putString("original", row.original());
            if (row.replacement() != null) {
                v.putString("newKind", row.newKind().name());
                v.putString("replacement", row.replacement());
            }
        });
        rows(tag, "lines", plan.lines().entrySet(), (v, e) -> {
            v.putUUID("route", e.getKey());
            points(v, e.getValue().stream().map(Vertex::point).toList());
            v.putLongArray("at", e.getValue().stream().mapToLong(p -> Double.doubleToLongBits(p.at())).toArray());
        });
        root.put("journeyPlan", tag);
    }

    static LkjJourneyPlan read(CompoundTag root) {
        if (!root.contains("journeyPlan")) return LkjJourneyPlan.EMPTY;
        var tag = root.getCompound("journeyPlan");
        var map = new SurveyOverview(rows(tag, "stations", v -> new SurveyOverview.Station(
                v.getUUID("id"), v.getString("name"), points(v).getFirst())),
                rows(tag, "rails", v -> new SurveyOverview.Stroke(v.hasUUID("station") ? v.getUUID("station") : null,
                        v.hasUUID("visit") ? v.getUUID("visit") : null, points(v))));
        var visits = new HashMap<UUID, List<UUID>>();
        for (var value : tag.getList("paths", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) value;
            visits.put(item.getUUID("option"), rows(item, "visits", v -> v.getUUID("id")));
        }
        var adopted = new HashMap<UUID, Pair>();
        for (var value : tag.getList("adopted", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) value;
            adopted.put(item.getUUID("id"), pair(item));
        }
        var lines = new LinkedHashMap<UUID, List<Vertex>>();
        for (var value : tag.getList("lines", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) value;
            var points = points(item);
            var at = item.getLongArray("at");
            var line = new ArrayList<Vertex>();
            for (int i = 0; i < at.length; i++) line.add(new Vertex(points.get(i), Double.longBitsToDouble(at[i])));
            lines.put(item.getUUID("route"), List.copyOf(line));
        }
        return new LkjJourneyPlan(map, visits, adopted,
                rows(tag, "proposals", v -> new Proposal(pair(v), v.getString("upName"),
                        v.getString("downName"), v.getBoolean("checked"))),
                rows(tag, "turns", v -> new Turn(v.getUUID("owner"), v.getUUID("exit"),
                        v.getUUID("target"), v.getInt("number"))),
                tag.hasUUID("focus") ? tag.getUUID("focus") : null,
                rows(tag, "conflicts", v -> new Conflict(v.getUUID("id"), v.getString("route"),
                        v.getDouble("at"), SignalKind.valueOf(v.getString("kind")), v.getString("original"),
                        v.contains("newKind") ? SignalKind.valueOf(v.getString("newKind")) : null,
                        v.contains("replacement") ? v.getString("replacement") : null)), lines);
    }
}
