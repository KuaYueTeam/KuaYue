package cn.kycraft.kuayue.coupling;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class TrainExtensionSavedData extends SavedData {

    public static final String DATA_NAME = "kuayue_train_extension";

    public static final SavedData.Factory<TrainExtensionSavedData> FACTORY =
            new SavedData.Factory<>(TrainExtensionSavedData::new, TrainExtensionSavedData::load);

    private final Map<UUID, TrainAdditionalData> trainData;

    public TrainExtensionSavedData() {
        this.trainData = new HashMap<>();
    }

    private TrainExtensionSavedData(Map<UUID, TrainAdditionalData> trainData) {
        this.trainData = trainData;
    }

    public static TrainExtensionSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static TrainExtensionSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        return load(tag, Create.RAILWAYS);
    }

    public static TrainExtensionSavedData load(CompoundTag tag, @Nullable GlobalRailwayManager railway) {
        Map<UUID, TrainAdditionalData> loaded = new HashMap<>();
        int index = 0;
        while (tag.contains("train" + index)) {
            CompoundTag trainTag = tag.getCompound("train" + index);
            TrainAdditionalData data = new TrainAdditionalData(trainTag, railway);
            loaded.put(data.getTrain(), data);
            index++;
        }
        return new TrainExtensionSavedData(loaded);
    }

    public Map<UUID, TrainAdditionalData> getTrainData() {
        return trainData;
    }

    public void replaceAll(Map<UUID, TrainAdditionalData> source) {
        this.trainData.clear();
        this.trainData.putAll(source);
        setDirty();
    }

    @Override
    public @NotNull CompoundTag save(@NotNull CompoundTag tag, @NotNull HolderLookup.Provider registries) {
        int index = 0;
        for (TrainAdditionalData data : trainData.values()) {
            CompoundTag trainTag = new CompoundTag();
            data.write(trainTag);
            tag.put("train" + index, trainTag);
            index++;
        }
        return tag;
    }
}
