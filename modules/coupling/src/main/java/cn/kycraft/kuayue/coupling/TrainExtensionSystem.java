package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.ConductorType;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Couple;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class TrainExtensionSystem {

    public static final class ConductorCooldownInfo {
        public final Conductable conductorA;
        public final Conductable conductorB;
        public int checkInterval;

        public ConductorCooldownInfo(Conductable conductorA, Conductable conductorB) {
            this.conductorA = conductorA;
            this.conductorB = conductorB;
            this.checkInterval = 0;
        }
    }

    private static final TrainExtensionSystem INSTANCE = new TrainExtensionSystem();

    private final Map<UUID, TrainAdditionalData> data = new ConcurrentHashMap<>();
    private final Set<UUID> trainsToRemove = ConcurrentHashMap.newKeySet();
    private final Set<Train> newlyMerged = Collections.synchronizedSet(new HashSet<>());
    private final ConcurrentHashMap<Couple<ConductorLocation>, ConductorCooldownInfo> conductorsCoolingDown =
            new ConcurrentHashMap<>();

    private TrainExtensionSystem() {
        AllConductorTypes.init();
    }

    public static TrainExtensionSystem getInstance() {
        return INSTANCE;
    }

    public void registerType(ConductorType type) {
        ConductorType.register(type);
    }

    public @Nullable ConductorType getType(ResourceLocation id) {
        return ConductorType.get(id);
    }

    public boolean hasType(ResourceLocation id) {
        return ConductorType.contains(id);
    }

    public Map<UUID, TrainAdditionalData> getData() {
        return data;
    }

    public @Nullable TrainAdditionalData get(UUID trainId) {
        return data.get(trainId);
    }

    public @NotNull TrainAdditionalData getOrCreate(Train train) {
        return data.computeIfAbsent(train.id, ignored -> new TrainAdditionalData(train));
    }

    public void put(TrainAdditionalData trainData) {
        data.put(trainData.getTrain(), trainData);
    }

    public void remove(UUID trainId) {
        data.remove(trainId);
    }

    public boolean contains(UUID trainId) {
        return data.containsKey(trainId);
    }

    public Set<UUID> getTrainsToRemove() {
        return trainsToRemove;
    }

    public void markTrainForRemoval(UUID trainId) {
        trainsToRemove.add(trainId);
    }

    public void cancelTrainRemoval(UUID trainId) {
        trainsToRemove.remove(trainId);
    }

    public Set<Train> getNewlyMerged() {
        return newlyMerged;
    }

    public ConcurrentHashMap<Couple<ConductorLocation>, ConductorCooldownInfo> getConductorsCoolingDown() {
        return conductorsCoolingDown;
    }

    public void loadFromLevel(ServerLevel level) {
        TrainExtensionSavedData savedData = TrainExtensionSavedData.get(level);
        data.clear();
        data.putAll(savedData.getTrainData());
    }

    public void saveToLevel(ServerLevel level) {
        TrainExtensionSavedData savedData = TrainExtensionSavedData.get(level);
        savedData.replaceAll(new HashMap<>(data));
    }

    public void clearRuntimeState() {
        data.clear();
        trainsToRemove.clear();
        newlyMerged.clear();
        conductorsCoolingDown.clear();
    }
}
