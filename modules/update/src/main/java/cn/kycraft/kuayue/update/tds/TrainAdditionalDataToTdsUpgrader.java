package cn.kycraft.kuayue.update.tds;

import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.update.DataModelUpgrader;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyCarriageAdditionalData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyConductorData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyConductorLocation;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyTrainAdditionalData;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Upgrades KuaYue 1.0 {@code TrainAdditionalData} into KuaYue 2.0's TDS
 * {@link CouplingDeviceSystem} ({@code kuayue:coupling}) NBT and runtime state.
 */
public final class TrainAdditionalDataToTdsUpgrader
        implements DataModelUpgrader<LegacyTrainAdditionalData, CompoundTag> {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String ID = "kuayue:v1_train_additional_data_to_tds";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String description() {
        return "Upgrades KuaYue 1.0 TrainAdditionalData into KuaYue 2.0 CouplingDeviceSystem (TDS) format.";
    }

    /**
     * Converts a 1.0 {@link LegacyTrainAdditionalData} into a complete TDS system entry tag
     * ({@code Type}, {@code SchemaVersion}, {@code Data}) compatible with {@link TrainDeviceManager#read(CompoundTag)}.
     */
    @Override
    public CompoundTag upgrade(LegacyTrainAdditionalData legacy) {
        CompoundTag systemTag = new CompoundTag();
        systemTag.putString(TrainDeviceManager.TAG_SYSTEM_TYPE, CouplingDeviceSystem.ID.toString());
        systemTag.putInt("SchemaVersion", TrainDeviceSystem.CURRENT_SCHEMA_VERSION);
        systemTag.put("Data", buildCouplingDataTag(legacy));
        return systemTag;
    }

    /**
     * Sanitizes a legacy train record against the live train's actual carriage count and existing train IDs,
     * dropping carriages beyond {@code actualCarriageCount}, conductors with out-of-bounds or mismatched
     * locations, and dangling {@code connected} references to non-existent trains or carriages.
     */
    public LegacyTrainAdditionalData sanitizeForTrain(
            LegacyTrainAdditionalData legacy,
            int actualCarriageCount,
            @Nullable Set<UUID> existingTrainIds
    ) {
        if (actualCarriageCount <= 0 || legacy.carriages().isEmpty()) {
            return new LegacyTrainAdditionalData(legacy.trainId(), List.of());
        }
        int limit = Math.min(legacy.carriages().size(), actualCarriageCount);
        if (legacy.carriages().size() > actualCarriageCount) {
            LOGGER.warn(
                    "Legacy train {} has {} carriage coupling records but live train only has {} carriages; truncating excess records.",
                    legacy.trainId(), legacy.carriages().size(), actualCarriageCount
            );
        }

        List<LegacyCarriageAdditionalData> sanitized = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            LegacyCarriageAdditionalData carriage = legacy.carriages().get(i);
            LegacyConductorData first = sanitizeConductor(
                    carriage.firstConductor(), legacy.trainId(), limit, existingTrainIds
            );
            LegacyConductorData second = sanitizeConductor(
                    carriage.secondConductor(), legacy.trainId(), limit, existingTrainIds
            );
            sanitized.add(new LegacyCarriageAdditionalData(
                    carriage.blockCount(),
                    carriage.bogeyCount(),
                    carriage.secondBogeyPos(),
                    first,
                    second,
                    carriage.shouldRemap()
            ));
        }
        return new LegacyTrainAdditionalData(legacy.trainId(), List.copyOf(sanitized));
    }

    private static @Nullable LegacyConductorData sanitizeConductor(
            @Nullable LegacyConductorData conductor,
            UUID expectedTrainId,
            int validCarriageCount,
            @Nullable Set<UUID> existingTrainIds
    ) {
        if (conductor == null) {
            return null;
        }
        LegacyConductorLocation self = conductor.self();
        if (self == null
                || !expectedTrainId.equals(self.trainId())
                || self.carriageIndex() < 0
                || self.carriageIndex() >= validCarriageCount) {
            LOGGER.warn(
                    "Dropping invalid legacy conductor on train {} (self={}) because carriage index is out of bounds [0, {}).",
                    expectedTrainId, self, validCarriageCount
            );
            return null;
        }

        LegacyConductorLocation connected = conductor.connected();
        if (connected != null) {
            boolean targetMissing = existingTrainIds != null && !existingTrainIds.contains(connected.trainId());
            boolean targetOutOfBounds = connected.carriageIndex() < 0
                    || (expectedTrainId.equals(connected.trainId()) && connected.carriageIndex() >= validCarriageCount);
            if (targetMissing || targetOutOfBounds) {
                LOGGER.warn(
                        "Clearing dangling legacy conductor connection from {} to {} (missingTrain={}, outOfBounds={}).",
                        self, connected, targetMissing, targetOutOfBounds
                );
                connected = null;
            }
        }

        return new LegacyConductorData(
                conductor.typeId(),
                self,
                conductor.offset(),
                conductor.distanceToAnchorX(),
                conductor.distanceToAnchorY(),
                conductor.priority(),
                connected
        );
    }

    /**
     * Builds the inner {@code Data} payload expected by {@link CouplingDeviceSystem#readCarriages(CompoundTag, GlobalRailwayManager)}.
     */
    public CompoundTag buildCouplingDataTag(LegacyTrainAdditionalData legacy) {
        CompoundTag dataTag = new CompoundTag();
        List<LegacyCarriageAdditionalData> carriages = legacy.carriages();
        for (int i = 0; i < carriages.size(); i++) {
            dataTag.put("conductor" + i, buildCarriageTag(carriages.get(i)));
        }
        return dataTag;
    }

    /**
     * Applies the upgraded 1.0 {@code TrainAdditionalData} directly onto a live 2.0 {@link CouplingDeviceSystem}.
     */
    public void applyToSystem(
            LegacyTrainAdditionalData legacy,
            CouplingDeviceSystem target,
            @Nullable GlobalRailwayManager railway
    ) {
        CompoundTag dataTag = buildCouplingDataTag(legacy);
        target.readCarriages(dataTag, railway);
    }

    /**
     * Sanitizes and applies the upgraded 1.0 {@code TrainAdditionalData} onto a live 2.0 {@link CouplingDeviceSystem},
     * guarding against stale train IDs and out-of-bounds carriage indices.
     */
    public boolean applyToSystemSafely(
            LegacyTrainAdditionalData legacy,
            CouplingDeviceSystem target,
            @Nullable GlobalRailwayManager railway,
            int actualCarriageCount,
            @Nullable Set<UUID> existingTrainIds
    ) {
        LegacyTrainAdditionalData sanitized = sanitizeForTrain(legacy, actualCarriageCount, existingTrainIds);
        if (sanitized.carriages().isEmpty()) {
            return false;
        }
        applyToSystem(sanitized, target, railway);
        return true;
    }

    private static CompoundTag buildCarriageTag(LegacyCarriageAdditionalData carriage) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("blockCount", carriage.blockCount());
        tag.putInt("bogeyCount", carriage.bogeyCount());
        tag.putInt("secondBogeyPosX", carriage.secondBogeyPos().getX());
        tag.putInt("secondBogeyPosY", carriage.secondBogeyPos().getY());
        tag.putInt("secondBogeyPosZ", carriage.secondBogeyPos().getZ());
        // 2.0 additions default to uninitialized/zero so the scanner will populate extremities on first tick.
        tag.putBoolean("extInit", false);
        tag.putFloat("heightOffset", 0.0f);
        tag.putBoolean("shouldRemap", carriage.shouldRemap());
        if (carriage.firstConductor() != null) {
            tag.put("conductor1", buildConductorTag(carriage.firstConductor()));
        }
        if (carriage.secondConductor() != null) {
            tag.put("conductor2", buildConductorTag(carriage.secondConductor()));
        }
        return tag;
    }

    private static CompoundTag buildConductorTag(LegacyConductorData conductor) {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", conductor.typeId());
        tag.put("self", conductor.self().toTag());
        tag.putFloat("offset", conductor.offset());
        tag.putBoolean("localPosInit", false);
        CompoundTag distanceTag = new CompoundTag();
        distanceTag.putFloat("x", conductor.distanceToAnchorX());
        distanceTag.putFloat("y", conductor.distanceToAnchorY());
        tag.put("distanceToAnchor", distanceTag);
        tag.putInt("priority", conductor.priority());
        if (conductor.connected() != null) {
            tag.put("connected", conductor.connected().toTag());
        }
        return tag;
    }
}
