package cn.kycraft.kuayue.update.tds;

import cn.kycraft.kuayue.update.DataModelUpgrader;
import cn.kycraft.kuayue.update.legacy.LegacyBogeyAdditionalData;
import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem.BogeyWeightEntry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Upgrades KuaYue 1.0 {@code BogeyAdditionalData} into KuaYue 2.0's TDS
 * {@link BogeyWeightDeviceSystem} ({@code kuayue:bogey_weight}) NBT and runtime state.
 */
public final class BogeyAdditionalDataToTdsUpgrader
        implements DataModelUpgrader<Collection<LegacyBogeyAdditionalData>, CompoundTag> {

    public static final String ID = "kuayue:v1_bogey_additional_data_to_tds";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Upgrades KuaYue 1.0 BogeyAdditionalData into KuaYue 2.0 BogeyWeightDeviceSystem (TDS) format.";
    }

    /**
     * Converts a collection of 1.0 {@link LegacyBogeyAdditionalData} entries into a complete TDS system entry tag
     * ({@code Type}, {@code SchemaVersion}, {@code Data}) compatible with {@link TrainDeviceManager#read(CompoundTag)}.
     */
    @Override
    public CompoundTag upgrade(Collection<LegacyBogeyAdditionalData> legacyEntries) {
        CompoundTag systemTag = new CompoundTag();
        systemTag.putString(TrainDeviceManager.TAG_SYSTEM_TYPE, BogeyWeightDeviceSystem.ID.toString());
        systemTag.putInt("SchemaVersion", TrainDeviceSystem.CURRENT_SCHEMA_VERSION);
        systemTag.put("Data", buildBogeyWeightDataTag(legacyEntries));
        return systemTag;
    }

    public BogeyWeightEntry toEntry(LegacyBogeyAdditionalData legacy) {
        return new BogeyWeightEntry(
                legacy.styleId(),
                legacy.sizeId(),
                legacy.axleCount(),
                legacy.maxWeightPerAxle()
        );
    }

    public CompoundTag buildBogeyWeightDataTag(Collection<LegacyBogeyAdditionalData> legacyEntries) {
        CompoundTag dataTag = new CompoundTag();
        ListTag list = new ListTag();
        for (LegacyBogeyAdditionalData legacy : legacyEntries) {
            list.add(toEntry(legacy).toTag());
        }
        dataTag.put(BogeyWeightDeviceSystem.TAG_BOGEYS, list);
        return dataTag;
    }

    /**
     * Applies the upgraded 1.0 {@code BogeyAdditionalData} entries directly onto a live 2.0 {@link BogeyWeightDeviceSystem}.
     */
    public void applyToSystem(
            Collection<LegacyBogeyAdditionalData> legacyEntries,
            BogeyWeightDeviceSystem target
    ) {
        List<BogeyWeightEntry> upgraded = new ArrayList<>(legacyEntries.size());
        for (LegacyBogeyAdditionalData legacy : legacyEntries) {
            upgraded.add(toEntry(legacy));
        }
        target.replaceEntries(upgraded);
    }
}
