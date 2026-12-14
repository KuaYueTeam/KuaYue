package cn.kycraft.kuayue.update.legacy;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Snapshot parser for KuaYue 1.0 (NeoKuayue) {@code PlayerDataManager} SavedData
 * ({@code tech_tree_data.dat}).
 */
public final class LegacyTechTreePlayerData {

    public static final String LEGACY_SAVED_DATA_KEY = "tech_tree_data";

    private final Map<UUID, LegacyPlayerProgress> players;

    public LegacyTechTreePlayerData(Map<UUID, LegacyPlayerProgress> players) {
        this.players = Collections.unmodifiableMap(new LinkedHashMap<>(players));
    }

    public Map<UUID, LegacyPlayerProgress> players() {
        return players;
    }

    public @Nullable LegacyPlayerProgress getPlayer(UUID playerId) {
        return players.get(playerId);
    }

    public static LegacyTechTreePlayerData fromTag(CompoundTag root) {
        Map<UUID, LegacyPlayerProgress> players = new LinkedHashMap<>();
        for (String key : root.getAllKeys()) {
            if (!root.contains(key, Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag entry = root.getCompound(key);
            UUID id = entry.hasUUID("id") ? entry.getUUID("id") : tryParseUuid(key);
            if (id == null) {
                continue;
            }
            CompoundTag data = entry.contains("data", Tag.TAG_COMPOUND) ? entry.getCompound("data") : entry;
            players.put(id, LegacyPlayerProgress.fromTag(id, data));
        }
        return new LegacyTechTreePlayerData(players);
    }

    private static @Nullable UUID tryParseUuid(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public record LegacyPlayerProgress(
            UUID playerId,
            List<String> unlockedNodes,
            List<String> unlockedGroups,
            List<String> visibleGroups,
            List<String> visibleNodes
    ) {
        public static LegacyPlayerProgress fromTag(UUID playerId, CompoundTag data) {
            return new LegacyPlayerProgress(
                    playerId,
                    readStringList(data, "nodes"),
                    readStringList(data, "unlock_groups"),
                    readStringList(data, "visible_groups"),
                    readStringList(data, "visible_nodes")
            );
        }

        private static List<String> readStringList(CompoundTag tag, String key) {
            List<String> result = new ArrayList<>();
            if (!tag.contains(key, Tag.TAG_LIST)) {
                return List.of();
            }
            ListTag list = tag.getList(key, Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                String value = list.getString(i);
                if (!value.isEmpty()) {
                    result.add(value);
                }
            }
            return List.copyOf(result);
        }
    }
}
