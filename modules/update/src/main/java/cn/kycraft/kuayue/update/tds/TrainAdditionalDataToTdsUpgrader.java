package cn.kycraft.kuayue.update.tds;

import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.update.DataModelUpgrader;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyCarriageAdditionalData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyConductorData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyTrainAdditionalData;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import lib.kasuga.create.content.train.device.TrainDeviceManager;
import lib.kasuga.create.content.train.device.TrainDeviceSystem;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Upgrades KuaYue 1.0 {@code TrainAdditionalData} into KuaYue 2.0's TDS
 * {@link CouplingDeviceSystem} ({@code kuayue:coupling}) NBT and runtime state.
 */
public final class TrainAdditionalDataToTdsUpgrader
        implements DataModelUpgrader<LegacyTrainAdditionalData, CompoundTag> {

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
