package cn.kycraft.kuayue.update;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * World-level record of completed KuaYue 1.0 -> 2.0 data model upgrades so each migration runs once.
 */
public final class UpdateHistorySavedData extends SavedData {

    public static final String DATA_NAME = "kuayue_update_history";
    public static final int SCHEMA_VERSION = 1;

    private static final String TAG_SCHEMA_VERSION = "schema_version";
    private static final String TAG_COMPLETED = "completed";
    private static final String TAG_MIGRATED_COUNT = "migrated_count";
    private static final String TAG_TIMESTAMP = "timestamp";

    public static final SavedData.Factory<UpdateHistorySavedData> FACTORY =
            new SavedData.Factory<>(UpdateHistorySavedData::new, UpdateHistorySavedData::load);

    public record UpgradeRecord(String upgraderId, int migratedCount, long timestampMillis) {}

    private final Map<String, UpgradeRecord> completed = new LinkedHashMap<>();

    public UpdateHistorySavedData() {}

    public static UpdateHistorySavedData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static UpdateHistorySavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        UpdateHistorySavedData data = new UpdateHistorySavedData();
        if (tag.contains(TAG_COMPLETED)) {
            CompoundTag completedTag = tag.getCompound(TAG_COMPLETED);
            for (String key : completedTag.getAllKeys()) {
                CompoundTag entry = completedTag.getCompound(key);
                int count = entry.getInt(TAG_MIGRATED_COUNT);
                long timestamp = entry.getLong(TAG_TIMESTAMP);
                data.completed.put(key, new UpgradeRecord(key, count, timestamp));
            }
        }
        return data;
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, HolderLookup.@NotNull Provider registries) {
        tag.putInt(TAG_SCHEMA_VERSION, SCHEMA_VERSION);
        CompoundTag completedTag = new CompoundTag();
        for (UpgradeRecord record : completed.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putInt(TAG_MIGRATED_COUNT, record.migratedCount());
            entry.putLong(TAG_TIMESTAMP, record.timestampMillis());
            completedTag.put(record.upgraderId(), entry);
        }
        tag.put(TAG_COMPLETED, completedTag);
        return tag;
    }

    public boolean isCompleted(String upgraderId) {
        return completed.containsKey(upgraderId);
    }

    public void markCompleted(String upgraderId, int migratedCount) {
        completed.put(upgraderId, new UpgradeRecord(upgraderId, migratedCount, System.currentTimeMillis()));
        setDirty();
    }

    public Map<String, UpgradeRecord> getCompleted() {
        return Collections.unmodifiableMap(completed);
    }
}
