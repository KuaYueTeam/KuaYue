package cn.kycraft.kuayue.update.legacy;

import net.minecraft.core.BlockPos;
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
 * Snapshot parser for KuaYue 1.0 (NeoKuayue) {@code TrainExtensionSystem} SavedData
 * ({@code train_extension_store.dat}) and its nested {@code TrainAdditionalData} /
 * {@code CarriageAdditionalData} / {@code Conductable} NBT structures.
 */
public final class LegacyTrainExtensionData {

    public static final String LEGACY_SAVED_DATA_KEY = "train_extension_store";

    private final Map<UUID, LegacyTrainAdditionalData> trains;
    private final List<LegacyCooldownData> cooldowns;

    public LegacyTrainExtensionData(
            Map<UUID, LegacyTrainAdditionalData> trains,
            List<LegacyCooldownData> cooldowns
    ) {
        this.trains = Collections.unmodifiableMap(new LinkedHashMap<>(trains));
        this.cooldowns = List.copyOf(cooldowns);
    }

    public Map<UUID, LegacyTrainAdditionalData> trains() {
        return trains;
    }

    public List<LegacyCooldownData> cooldowns() {
        return cooldowns;
    }

    /**
     * Parses the {@code data} payload of KuaYue 1.0's {@code train_extension_store.dat}.
     */
    public static LegacyTrainExtensionData fromTag(CompoundTag root) {
        Map<UUID, LegacyTrainAdditionalData> trains = new LinkedHashMap<>();
        int index = 0;
        while (root.contains("data" + index, Tag.TAG_COMPOUND)) {
            CompoundTag trainTag = root.getCompound("data" + index);
            index++;
            LegacyTrainAdditionalData trainData = LegacyTrainAdditionalData.fromTag(trainTag);
            if (trainData != null) {
                trains.put(trainData.trainId(), trainData);
            }
        }

        List<LegacyCooldownData> cooldowns = new ArrayList<>();
        if (root.contains("cooldowns", Tag.TAG_LIST)) {
            ListTag list = root.getList("cooldowns", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag cdTag = list.getCompound(i);
                LegacyConductorLocation locA = LegacyConductorLocation.fromTag(cdTag.getCompound("locA"));
                LegacyConductorLocation locB = LegacyConductorLocation.fromTag(cdTag.getCompound("locB"));
                if (locA != null && locB != null) {
                    cooldowns.add(new LegacyCooldownData(locA, locB, cdTag.getInt("checkInterval")));
                }
            }
        }
        return new LegacyTrainExtensionData(trains, cooldowns);
    }

    public record LegacyTrainAdditionalData(
            UUID trainId,
            List<LegacyCarriageAdditionalData> carriages
    ) {
        public static @Nullable LegacyTrainAdditionalData fromTag(CompoundTag tag) {
            if (!tag.hasUUID("trainId")) {
                return null;
            }
            UUID trainId = tag.getUUID("trainId");
            List<LegacyCarriageAdditionalData> carriages = new ArrayList<>();
            int index = 0;
            while (tag.contains("conductor" + index, Tag.TAG_COMPOUND)) {
                carriages.add(LegacyCarriageAdditionalData.fromTag(tag.getCompound("conductor" + index)));
                index++;
            }
            return new LegacyTrainAdditionalData(trainId, List.copyOf(carriages));
        }
    }

    public record LegacyCarriageAdditionalData(
            int blockCount,
            int bogeyCount,
            BlockPos secondBogeyPos,
            @Nullable LegacyConductorData firstConductor,
            @Nullable LegacyConductorData secondConductor,
            boolean shouldRemap
    ) {
        public static LegacyCarriageAdditionalData fromTag(CompoundTag tag) {
            int blockCount = tag.getInt("blockCount");
            int bogeyCount = tag.getInt("bogeyCount");
            BlockPos secondBogeyPos = new BlockPos(
                    tag.getInt("secondBogeyPosX"),
                    tag.getInt("secondBogeyPosY"),
                    tag.getInt("secondBogeyPosZ")
            );
            LegacyConductorData first = tag.contains("conductor1", Tag.TAG_COMPOUND)
                    ? LegacyConductorData.fromTag(tag.getCompound("conductor1"))
                    : null;
            LegacyConductorData second = tag.contains("conductor2", Tag.TAG_COMPOUND)
                    ? LegacyConductorData.fromTag(tag.getCompound("conductor2"))
                    : null;
            boolean shouldRemap = tag.getBoolean("shouldRemap");
            return new LegacyCarriageAdditionalData(blockCount, bogeyCount, secondBogeyPos, first, second, shouldRemap);
        }
    }

    public record LegacyConductorData(
            String typeId,
            LegacyConductorLocation self,
            float offset,
            float distanceToAnchorX,
            float distanceToAnchorY,
            int priority,
            @Nullable LegacyConductorLocation connected
    ) {
        public static @Nullable LegacyConductorData fromTag(CompoundTag tag) {
            String typeId = tag.getString("type");
            LegacyConductorLocation self = LegacyConductorLocation.fromTag(tag.getCompound("self"));
            if (typeId.isEmpty() || self == null) {
                return null;
            }
            float offset = tag.getFloat("offset");
            float distX = 0.0f;
            float distY = 0.0f;
            if (tag.contains("distanceToAnchor", Tag.TAG_COMPOUND)) {
                CompoundTag distTag = tag.getCompound("distanceToAnchor");
                distX = distTag.getFloat("x");
                distY = distTag.getFloat("y");
            }
            int priority = tag.getInt("priority");
            LegacyConductorLocation connected = tag.contains("connected", Tag.TAG_COMPOUND)
                    ? LegacyConductorLocation.fromTag(tag.getCompound("connected"))
                    : null;
            return new LegacyConductorData(typeId, self, offset, distX, distY, priority, connected);
        }
    }

    public record LegacyConductorLocation(UUID trainId, int carriageIndex, boolean leading) {
        public static @Nullable LegacyConductorLocation fromTag(CompoundTag tag) {
            if (!tag.hasUUID("trainId")) {
                return null;
            }
            return new LegacyConductorLocation(
                    tag.getUUID("trainId"),
                    tag.getInt("carriageIndex"),
                    tag.getBoolean("isLeading")
            );
        }

        public CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("trainId", trainId);
            tag.putInt("carriageIndex", carriageIndex);
            tag.putBoolean("isLeading", leading);
            return tag;
        }
    }

    public record LegacyCooldownData(
            LegacyConductorLocation locA,
            LegacyConductorLocation locB,
            int checkInterval
    ) {}
}
