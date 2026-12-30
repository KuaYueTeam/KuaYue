package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.ConductorType;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds cross-train coupling runtime state (anti-recouple cooldowns).
 * Per-train persistent and synced coupling data lives in {@link cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem} (TDS).
 *
 * <p>Physical anti-recouple cooldowns are tracked primarily by stable {@link CooldownPair}s of
 * {@link CarriageEndId}s (persistent carriage UUID + leading/trailing end), so prepending cars,
 * changing train IDs, or unloading chunks cannot lose or mismatch a pending separation cooldown.
 */
public final class TrainExtensionSystem {

    /**
     * Stable identifier for one physical end of a carriage.
     */
    public record CarriageEndId(UUID carriageId, boolean leading) implements Comparable<CarriageEndId> {
        public CarriageEndId {
            Objects.requireNonNull(carriageId, "carriageId");
        }

        public CarriageEndId flipped() {
            return new CarriageEndId(carriageId, !leading);
        }

        @Override
        public int compareTo(CarriageEndId other) {
            int cmp = carriageId.compareTo(other.carriageId);
            return cmp != 0 ? cmp : Boolean.compare(leading, other.leading);
        }
    }

    /**
     * Canonical, order-independent pair of physical carriage ends awaiting separation after uncoupling.
     */
    public record CooldownPair(CarriageEndId first, CarriageEndId second) {
        public CooldownPair {
            Objects.requireNonNull(first, "first");
            Objects.requireNonNull(second, "second");
        }

        public static CooldownPair of(CarriageEndId a, CarriageEndId b) {
            Objects.requireNonNull(a, "a");
            Objects.requireNonNull(b, "b");
            return a.compareTo(b) <= 0 ? new CooldownPair(a, b) : new CooldownPair(b, a);
        }

        public boolean involvesCarriage(UUID carriageId) {
            return first.carriageId().equals(carriageId) || second.carriageId().equals(carriageId);
        }
    }

    public static final class StableCooldownInfo {
        public final CooldownPair pair;
        public int checkInterval;

        public StableCooldownInfo(CooldownPair pair) {
            this.pair = Objects.requireNonNull(pair, "pair");
            this.checkInterval = 0;
        }
    }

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

    private final ConcurrentHashMap<CooldownPair, StableCooldownInfo> stableCooldowns =
            new ConcurrentHashMap<>();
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

    public ConcurrentHashMap<CooldownPair, StableCooldownInfo> getStableCooldowns() {
        return stableCooldowns;
    }

    public ConcurrentHashMap<Couple<ConductorLocation>, ConductorCooldownInfo> getConductorsCoolingDown() {
        return conductorsCoolingDown;
    }

    /**
     * Resolves a stable {@link CarriageEndId} for {@code conductor} on {@code train}, or
     * {@code null} if the carriage or its persistent UUID is unavailable.
     */
    public static @Nullable CarriageEndId endIdOf(@Nullable Train train, @Nullable Conductable conductor) {
        if (train == null || conductor == null) {
            return null;
        }
        int idx = conductor.carriage();
        if (idx < 0 || idx >= train.carriages.size()) {
            return null;
        }
        UUID carriageId = TrainAssemblies.identity(train.carriages.get(idx));
        return carriageId != null ? new CarriageEndId(carriageId, conductor.isLeading()) : null;
    }

    /**
     * Registers a stable anti-recouple cooldown between two physical carriage ends.
     */
    public void registerCooldown(@Nullable CarriageEndId a, @Nullable CarriageEndId b) {
        if (a == null || b == null || a.equals(b)) {
            return;
        }
        CooldownPair pair = CooldownPair.of(a, b);
        stableCooldowns.putIfAbsent(pair, new StableCooldownInfo(pair));
    }

    /**
     * Registers a cooldown between two conductors, preferring stable physical {@link CarriageEndId}s
     * when live train carriage identities are available and falling back to legacy
     * {@link ConductorLocation} keys for detached callers/tests.
     */
    public void registerCooldown(
            @Nullable Train trainA,
            @Nullable Conductable conductorA,
            @Nullable Train trainB,
            @Nullable Conductable conductorB
    ) {
        if (conductorA == null || conductorB == null) {
            return;
        }
        CarriageEndId endA = endIdOf(trainA, conductorA);
        CarriageEndId endB = endIdOf(trainB, conductorB);
        if (endA != null && endB != null) {
            registerCooldown(endA, endB);
            return;
        }
        conductorsCoolingDown.put(
                Couple.create(conductorA.getLoc(), conductorB.getLoc()),
                new ConductorCooldownInfo(conductorA, conductorB)
        );
    }

    /**
     * Checks whether the pair of physical ends is currently cooling down.
     */
    public boolean isCoolingDown(@Nullable CarriageEndId a, @Nullable CarriageEndId b) {
        return a != null && b != null && stableCooldowns.containsKey(CooldownPair.of(a, b));
    }

    /**
     * Checks whether two meeting conductors are currently cooling down under either stable
     * physical end IDs or legacy location keys.
     */
    public boolean isCoolingDown(
            @Nullable Train trainA,
            @Nullable Conductable conductorA,
            @Nullable Train trainB,
            @Nullable Conductable conductorB
    ) {
        if (conductorA == null || conductorB == null) {
            return false;
        }
        CarriageEndId endA = endIdOf(trainA, conductorA);
        CarriageEndId endB = endIdOf(trainB, conductorB);
        if (endA != null && endB != null && isCoolingDown(endA, endB)) {
            return true;
        }
        ConductorLocation locA = conductorA.getLoc();
        ConductorLocation locB = conductorB.getLoc();
        return conductorsCoolingDown.containsKey(Couple.create(locA, locB))
                || conductorsCoolingDown.containsKey(Couple.create(locB, locA));
    }

    /**
     * Updates any active stable cooldowns involving {@code carriageId} after that carriage is
     * reversed in place so the tracked physical end continues to match the same face.
     */
    public void flipCarriageEnds(@Nullable UUID carriageId) {
        if (carriageId == null || stableCooldowns.isEmpty()) {
            return;
        }
        List<CooldownPair> matching = new ArrayList<>();
        for (CooldownPair pair : stableCooldowns.keySet()) {
            if (pair.involvesCarriage(carriageId)) {
                matching.add(pair);
            }
        }
        for (CooldownPair oldPair : matching) {
            StableCooldownInfo info = stableCooldowns.remove(oldPair);
            if (info == null) {
                continue;
            }
            CarriageEndId nextFirst = oldPair.first().carriageId().equals(carriageId)
                    ? oldPair.first().flipped()
                    : oldPair.first();
            CarriageEndId nextSecond = oldPair.second().carriageId().equals(carriageId)
                    ? oldPair.second().flipped()
                    : oldPair.second();
            CooldownPair nextPair = CooldownPair.of(nextFirst, nextSecond);
            StableCooldownInfo nextInfo = new StableCooldownInfo(nextPair);
            nextInfo.checkInterval = info.checkInterval;
            stableCooldowns.put(nextPair, nextInfo);
        }
    }

    /**
     * Returns all active stable cooldown peers for {@code carriageId} as
     * {@code (selfLeading, peerEnd)} pairs for NBT persistence.
     */
    public List<Pair<Boolean, CarriageEndId>> cooldownPeersFor(@Nullable UUID carriageId) {
        if (carriageId == null || stableCooldowns.isEmpty()) {
            return List.of();
        }
        List<Pair<Boolean, CarriageEndId>> peers = new ArrayList<>();
        for (CooldownPair pair : stableCooldowns.keySet()) {
            if (pair.first().carriageId().equals(carriageId)) {
                peers.add(Pair.of(pair.first().leading(), pair.second()));
            }
            if (pair.second().carriageId().equals(carriageId)) {
                peers.add(Pair.of(pair.second().leading(), pair.first()));
            }
        }
        return peers;
    }

    /**
     * Clears all cooldown entries referencing any carriage of {@code train} or {@code train.id}.
     */
    public void clearForTrain(@Nullable Train train) {
        if (train == null) {
            return;
        }
        if (train.carriages != null && !stableCooldowns.isEmpty()) {
            for (Carriage car : train.carriages) {
                UUID cid = TrainAssemblies.identity(car);
                if (cid != null) {
                    clearForCarriage(cid);
                }
            }
        }
        if (train.id != null && !conductorsCoolingDown.isEmpty()) {
            conductorsCoolingDown.keySet().removeIf(pair ->
                    train.id.equals(pair.getFirst().getTrainId())
                            || train.id.equals(pair.getSecond().getTrainId()));
        }
    }

    /**
     * Clears all stable cooldown entries involving {@code carriageId}.
     */
    public void clearForCarriage(@Nullable UUID carriageId) {
        if (carriageId == null || stableCooldowns.isEmpty()) {
            return;
        }
        stableCooldowns.keySet().removeIf(pair -> pair.involvesCarriage(carriageId));
    }

    public void clearRuntimeState() {
        stableCooldowns.clear();
        conductorsCoolingDown.clear();
    }
}
