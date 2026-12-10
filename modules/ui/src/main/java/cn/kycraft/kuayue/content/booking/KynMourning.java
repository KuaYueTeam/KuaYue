package cn.kycraft.kuayue.content.booking;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

final class KynMourning {
    static final long WINDOW = 120_000;
    private final LinkedHashMap<UUID, Case> cases = new LinkedHashMap<>();

    static String followUpId(String id) {
        return UUID.nameUUIDFromBytes(("kyn/respawn/" + id).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private record Case(String id, String name, int deaths, long updated, boolean pending, String incident) {
        KynFeed.Entry entry(UUID player, KynFeed.Kind kind) {
            return new KynFeed.Entry(id, kind, name, updated, player, deaths, incident);
        }
    }

    KynFeed.Entry death(UUID player, String name, long now, String incident) {
        Case previous = cases.remove(player);
        boolean follow = previous != null && now - previous.updated() < WINDOW;
        var current = new Case(follow ? previous.id() : UUID.randomUUID().toString(), KynFeed.clean(name, 32),
                follow ? previous.deaths() + 1 : 1, now, true, KynFeed.clean(incident, 60));
        cases.put(player, current);
        if (cases.size() > 64) cases.pollFirstEntry();
        return current.entry(player, KynFeed.Kind.OBITUARY);
    }

    KynFeed.Entry respawn(UUID player, long now) {
        var previous = cases.get(player);
        if (previous == null || !previous.pending()) return null;
        var current = new Case(previous.id(), previous.name(), previous.deaths(), now, false, previous.incident());
        cases.put(player, current);
        return current.entry(player, KynFeed.Kind.RECOVERY);
    }

    List<KynFeed.Entry> active(long now) {
        return cases.reversed().entrySet().stream()
                .filter(e -> e.getValue().pending() && now - e.getValue().updated() < WINDOW)
                .limit(KynFeed.LIMIT)
                .map(e -> e.getValue().entry(e.getKey(), KynFeed.Kind.OBITUARY)).toList();
    }

    void save(CompoundTag tag) {
        var rows = new ListTag();
        cases.forEach((player, current) -> {
            var row = new CompoundTag();
            row.putUUID("player", player);
            row.putString("id", current.id());
            row.putString("name", current.name());
            row.putInt("deaths", current.deaths());
            row.putLong("updated", current.updated());
            row.putBoolean("pending", current.pending());
            row.putString("incident", current.incident());
            rows.add(row);
        });
        tag.put("mourning", rows);
    }

    void load(CompoundTag tag) {
        for (Tag item : tag.getList("mourning", Tag.TAG_COMPOUND)) {
            if (cases.size() == 64) break;
            var row = (CompoundTag) item;
            var id = row.getString("id");
            if (!row.hasUUID("player") || !id.matches("[a-f0-9-]{36}")) continue;
            cases.put(row.getUUID("player"), new Case(id, KynFeed.clean(row.getString("name"), 32),
                    Math.max(1, row.getInt("deaths")), row.getLong("updated"), row.getBoolean("pending"),
                    KynFeed.clean(row.getString("incident"), 60)));
        }
    }
}
