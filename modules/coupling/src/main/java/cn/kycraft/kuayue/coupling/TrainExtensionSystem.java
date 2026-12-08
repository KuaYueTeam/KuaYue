package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.ConductorType;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Couple;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds cross-train transient coupling runtime state (post-merge derail guard and anti-recouple cooldowns).
 * Per-train persistent and synced coupling data lives in {@link cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem} (TDS).
 */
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

    public Set<Train> getNewlyMerged() {
        return newlyMerged;
    }

    public ConcurrentHashMap<Couple<ConductorLocation>, ConductorCooldownInfo> getConductorsCoolingDown() {
        return conductorsCoolingDown;
    }

    public void clearRuntimeState() {
        newlyMerged.clear();
        conductorsCoolingDown.clear();
    }
}
