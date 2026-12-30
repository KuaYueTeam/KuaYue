package cn.kycraft.kuayue.coupling.event;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.TrainCollisionPhysics;
import cn.kycraft.kuayue.coupling.conductor.TrainConductorScanner;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackGraph;
import cn.kycraft.lattice.create.content.train.event.ModifyCarriagePostureEvent;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

public final class CouplingServerEvents {

    private static final float COUPLING_DISTANCE_THRESHOLD = 2.2f;
    private static final float COOLDOWN_CLEAR_DIST_SQR = 6.25f;
    private static final int COOLDOWN_CHECK_INTERVAL = 10;
    private static final double SEPARATING_SPEED_THRESHOLD = -0.005;
    private static final double MIN_BUMP_CLOSING_SPEED = 0.01;
    private static final double BUMP_SYNC_RADIUS = 128.0;
    public static final int SPATIAL_CELL_SIZE = 4;

    private static final int[][] HALF_NEIGHBOR_OFFSETS = {
            {1, 0},
            {-1, 1},
            {0, 1},
            {1, 1}
    };

    public record SpatialCell(ResourceKey<Level> dimension, int cellX, int cellZ) {
        public static SpatialCell of(ResourceKey<Level> dimension, Vec3 pos) {
            return new SpatialCell(
                    dimension,
                    Math.floorDiv((int) Math.floor(pos.x), SPATIAL_CELL_SIZE),
                    Math.floorDiv((int) Math.floor(pos.z), SPATIAL_CELL_SIZE)
            );
        }
    }

    public record PositionedItem<T>(T item, ResourceKey<Level> dimension, Vec3 pos) {}

    private record OrderedIdPair(UUID first, UUID second) {
        static OrderedIdPair of(UUID a, UUID b) {
            return a.compareTo(b) <= 0 ? new OrderedIdPair(a, b) : new OrderedIdPair(b, a);
        }
    }

    private final List<ConductorHelper.TrainMergeRequest> pendingMerges = new ArrayList<>();

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        pendingMerges.clear();
        TrainCouplingPayloads.clearPendingHeightUpdates();
        cn.kycraft.kuayue.coupling.attachment.PortInteraction.clear();
        ScheduleHandler.get().clearRuntimeState();
        TrainExtensionSystem.getInstance().clearRuntimeState();
    }

    @SubscribeEvent
    public void onModifyCarriagePosture(ModifyCarriagePostureEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Carriage carriage = event.getCarriage();
        if (carriage == null || carriage.train == null) {
            return;
        }
        CouplingDeviceSystem device = CouplingDeviceSystem.get(carriage.train);
        if (device == null) {
            return;
        }
        int index = carriage.train.carriages.indexOf(carriage);
        if (index < 0 || index >= device.getCarriages().size()) {
            return;
        }
        CarriageAdditionalData data = device.getCarriages().get(index);
        if (data.heightOffset != 0.0f) {
            event.setYOffset(event.getYOffset() + data.heightOffset);
        }
    }

    @SubscribeEvent
    public void onServerTickPre(ServerTickEvent.Pre event) {
        TrainCouplingPayloads.flushPendingHeightUpdates();
        cn.kycraft.kuayue.coupling.attachment.PortInteraction.tick();
        TrainExtensionSystem system = TrainExtensionSystem.getInstance();

        // 1. Tick uncoupling cooldowns.
        tickCooldowns(system);

        // 2. Scan spatially proximate train pairs for free end-conductors ready to couple or collide.
        scanCouplingCandidates(system);

        // 3. Execute queued merges.
        processPendingMerges();
    }

    /**
     * Advances cooldown timers and clears only pairs whose trains were removed or whose loaded ends
     * have genuinely separated beyond {@link #COOLDOWN_CLEAR_DIST_SQR}. Temporarily unloaded chunks
     * never clear a pending cooldown.
     */
    public static void tickCooldowns(TrainExtensionSystem system) {
        if (!system.getStableCooldowns().isEmpty()) {
            Set<TrainExtensionSystem.CooldownPair> toRemove = new HashSet<>();
            system.getStableCooldowns().forEach((pair, info) -> {
                info.checkInterval++;
                if (info.checkInterval < COOLDOWN_CHECK_INTERVAL) {
                    return;
                }
                info.checkInterval = 0;
                TrainConductorScanner.SeparationStatus status =
                        TrainConductorScanner.checkCooldownSeparation(pair, COOLDOWN_CLEAR_DIST_SQR);
                if (status == TrainConductorScanner.SeparationStatus.TRAIN_REMOVED
                        || status == TrainConductorScanner.SeparationStatus.SEPARATED) {
                    toRemove.add(pair);
                }
            });
            toRemove.forEach(system.getStableCooldowns()::remove);
        }

        if (!system.getConductorsCoolingDown().isEmpty()) {
            Set<Couple<ConductorLocation>> toRemove = new HashSet<>();
            system.getConductorsCoolingDown().forEach((pair, info) -> {
                info.checkInterval++;
                if (info.checkInterval < COOLDOWN_CHECK_INTERVAL) {
                    return;
                }
                info.checkInterval = 0;
                TrainConductorScanner.SeparationStatus status =
                        TrainConductorScanner.checkLegacyCooldownSeparation(pair, info, COOLDOWN_CLEAR_DIST_SQR);
                if (status == TrainConductorScanner.SeparationStatus.TRAIN_REMOVED
                        || status == TrainConductorScanner.SeparationStatus.SEPARATED) {
                    toRemove.add(pair);
                }
            });
            toRemove.forEach(system.getConductorsCoolingDown()::remove);
        }
    }

    /**
     * Groups positioned items into per-dimension horizontal cells of size {@link #SPATIAL_CELL_SIZE}
     * and returns each unique unordered pair whose cells fall within a 3x3 neighborhood.
     */
    public static <T> List<Pair<T, T>> findSpatialNeighborPairs(
            List<PositionedItem<T>> items,
            Function<T, UUID> idExtractor
    ) {
        if (items.size() < 2) {
            return List.of();
        }
        Map<SpatialCell, List<T>> buckets = new HashMap<>();
        for (PositionedItem<T> item : items) {
            if (item == null || item.item() == null || item.dimension() == null || item.pos() == null) {
                continue;
            }
            SpatialCell cell = SpatialCell.of(item.dimension(), item.pos());
            buckets.computeIfAbsent(cell, k -> new ArrayList<>(2)).add(item.item());
        }
        if (buckets.isEmpty()) {
            return List.of();
        }

        List<Pair<T, T>> pairs = new ArrayList<>();
        Set<OrderedIdPair> seen = new HashSet<>();
        for (Map.Entry<SpatialCell, List<T>> entry : buckets.entrySet()) {
            SpatialCell cell = entry.getKey();
            List<T> local = entry.getValue();
            for (int i = 0; i < local.size(); i++) {
                T a = local.get(i);
                UUID idA = idExtractor.apply(a);
                for (int j = i + 1; j < local.size(); j++) {
                    T b = local.get(j);
                    UUID idB = idExtractor.apply(b);
                    if (!idA.equals(idB) && seen.add(OrderedIdPair.of(idA, idB))) {
                        pairs.add(Pair.of(a, b));
                    }
                }
            }
            for (int[] offset : HALF_NEIGHBOR_OFFSETS) {
                SpatialCell neighborKey = new SpatialCell(
                        cell.dimension(),
                        cell.cellX() + offset[0],
                        cell.cellZ() + offset[1]
                );
                List<T> neighbor = buckets.get(neighborKey);
                if (neighbor == null) {
                    continue;
                }
                for (T a : local) {
                    UUID idA = idExtractor.apply(a);
                    for (T b : neighbor) {
                        UUID idB = idExtractor.apply(b);
                        if (!idA.equals(idB) && seen.add(OrderedIdPair.of(idA, idB))) {
                            pairs.add(Pair.of(a, b));
                        }
                    }
                }
            }
        }
        return pairs;
    }

    private void scanCouplingCandidates(TrainExtensionSystem system) {
        Map<UUID, Train> trains = Create.RAILWAYS.trains;
        if (trains.isEmpty()) return;

        Map<UUID, List<TrainConductorScanner.TrainEndSnapshot>> endsByTrain = new HashMap<>();
        List<PositionedItem<Train>> positionedEnds = new ArrayList<>();

        for (Train train : trains.values()) {
            if (train == null || train.derailed || train.carriages.isEmpty()) {
                continue;
            }
            CouplingDeviceSystem data = ConductorHelper.ensureTrainIndexed(train);
            if (data == null || !data.isIndexedFor(train)) {
                continue;
            }
            if (data.hasPendingCableRefunds()) {
                data.settleLoadedPendingCables();
            }
            List<TrainConductorScanner.TrainEndSnapshot> ends =
                    TrainConductorScanner.snapshotTrainEnds(train, data);
            if (ends.isEmpty()) {
                continue;
            }
            endsByTrain.put(train.id, ends);
            for (TrainConductorScanner.TrainEndSnapshot end : ends) {
                SpatialCell extCell = SpatialCell.of(end.dimension(), end.extremityPos());
                positionedEnds.add(new PositionedItem<>(train, end.dimension(), end.extremityPos()));
                if (end.conductorPos() != null) {
                    SpatialCell condCell = SpatialCell.of(end.dimension(), end.conductorPos());
                    if (!condCell.equals(extCell)) {
                        positionedEnds.add(new PositionedItem<>(train, end.dimension(), end.conductorPos()));
                    }
                }
            }
        }

        if (endsByTrain.size() < 2) {
            return;
        }

        List<Pair<Train, Train>> nearbyPairs = findSpatialNeighborPairs(positionedEnds, t -> t.id);
        if (nearbyPairs.isEmpty()) {
            return;
        }

        Set<UUID> claimed = new HashSet<>();
        for (Pair<Train, Train> candidate : nearbyPairs) {
            Train trainA = candidate.getFirst();
            Train trainB = candidate.getSecond();
            if (claimed.contains(trainA.id) || claimed.contains(trainB.id)) {
                continue;
            }
            if (trainA.derailed || trainB.derailed || trainA.graph != trainB.graph) {
                continue;
            }
            List<TrainConductorScanner.TrainEndSnapshot> endsA = endsByTrain.get(trainA.id);
            List<TrainConductorScanner.TrainEndSnapshot> endsB = endsByTrain.get(trainB.id);
            if (endsA == null || endsB == null) {
                continue;
            }

            ConductorHelper.CollidedConnectors collided =
                    TrainConductorScanner.matchCollidedConnector(endsA, endsB, COUPLING_DISTANCE_THRESHOLD);
            if (!ConductorHelper.isValidCollide(collided)) {
                // No compatible free couplers at meeting ends: check outermost front/back block collision.
                TrainCollisionPhysics.ExtremityCollision ext =
                        TrainConductorScanner.matchExtremityCollision(endsA, endsB, 1.5f);
                if (ext != null) {
                    double closingSpeed = TrainCollisionPhysics.closingSpeed(
                            trainA.speed, ext.isAHead(), trainB.speed, ext.isBHead()
                    );
                    if (closingSpeed > ConductorHelper.MAX_SAFE_COLLISION_SPEED) {
                        Level level = resolveLevel(trainA.carriages.get(0), trainB.carriages.get(0));
                        crashTrainsAt(level, ext.pos(), closingSpeed, trainA, trainB);
                        claimed.add(trainA.id);
                        claimed.add(trainB.id);
                    } else if (closingSpeed > MIN_BUMP_CLOSING_SPEED) {
                        // Low-speed bump without couplers: transfer momentum so the moving train pushes the other.
                        var exchanged = ConductorHelper.momentumExchange(trainA, trainB, 0.3f);
                        if (exchanged != null) {
                            ConductorHelper.gentlyCrash(trainA, exchanged.getFirst());
                            ConductorHelper.gentlyCrash(trainB, exchanged.getSecond());
                            sendBumpSyncNearby(
                                    resolveLevel(trainA.carriages.get(0), trainB.carriages.get(0)),
                                    ext.pos(),
                                    trainA.id,
                                    exchanged.getFirst(),
                                    trainB.id,
                                    exchanged.getSecond()
                            );
                        }
                    }
                }
                continue;
            }

            Conductable conductorA = collided.conductorA();
            Conductable conductorB = collided.conductorB();
            if (conductorA == null || conductorB == null) {
                continue;
            }
            if (conductorA.carriage() < 0 || conductorA.carriage() >= trainA.carriages.size()
                    || conductorB.carriage() < 0 || conductorB.carriage() >= trainB.carriages.size()) {
                continue;
            }

            double closingSpeed = TrainCollisionPhysics.closingSpeed(
                    trainA.speed, collided.isAHead(), trainB.speed, collided.isBHead()
            );
            Carriage carriageA = trainA.carriages.get(conductorA.carriage());
            Carriage carriageB = trainB.carriages.get(conductorB.carriage());
            Level level = resolveLevel(carriageA, carriageB);
            if (level == null) {
                continue;
            }

            // High-speed impact through compatible couplers must still crash rather than silently couple.
            if (closingSpeed > ConductorHelper.MAX_SAFE_COLLISION_SPEED) {
                Vec3 posA = findConductorPos(endsA, collided.isAHead());
                Vec3 posB = findConductorPos(endsB, collided.isBHead());
                Vec3 crashPos = posA != null && posB != null
                        ? posA.lerp(posB, 0.5)
                        : (posA != null ? posA : posB);
                crashTrainsAt(level, crashPos, closingSpeed, trainA, trainB);
                claimed.add(trainA.id);
                claimed.add(trainB.id);
                continue;
            }
            // Actively separating trains must not couple.
            if (closingSpeed < SEPARATING_SPEED_THRESHOLD) {
                continue;
            }
            if (system.isCoolingDown(trainA, conductorA, trainB, conductorB)) {
                continue;
            }
            if (!conductorA.canConnectTo(level, trainB, carriageB, conductorB)
                    || !conductorB.canConnectTo(level, trainA, carriageA, conductorA)) {
                continue;
            }

            ConductorHelper.TrainSortResult sorted = ConductorHelper.sortTrains(
                    trainA, conductorA, collided.isAHead(),
                    trainB, conductorB, collided.isBHead()
            );
            pendingMerges.add(new ConductorHelper.TrainMergeRequest(
                    sorted.loco(),
                    sorted.carriages(),
                    sorted.shouldReverseCarriages(),
                    sorted.isLocoHead(),
                    collided.spacing(),
                    false
            ));
            claimed.add(trainA.id);
            claimed.add(trainB.id);
        }
    }

    private static @Nullable Vec3 findConductorPos(
            List<TrainConductorScanner.TrainEndSnapshot> ends,
            boolean leading
    ) {
        for (TrainConductorScanner.TrainEndSnapshot end : ends) {
            if (end.leading() == leading) {
                return end.conductorPos();
            }
        }
        return null;
    }

    private static void sendBumpSyncNearby(
            @Nullable Level level,
            Vec3 pos,
            UUID trainAId,
            float speedA,
            UUID trainBId,
            float speedB
    ) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        PacketDistributor.sendToPlayersNear(
                serverLevel,
                null,
                pos.x,
                pos.y,
                pos.z,
                BUMP_SYNC_RADIUS,
                new TrainCouplingPayloads.TrainCrashSyncPayload(trainAId, speedA)
        );
        PacketDistributor.sendToPlayersNear(
                serverLevel,
                null,
                pos.x,
                pos.y,
                pos.z,
                BUMP_SYNC_RADIUS,
                new TrainCouplingPayloads.TrainCrashSyncPayload(trainBId, speedB)
        );
    }

    private static void crashTrainsAt(
            @Nullable Level level,
            @Nullable Vec3 pos,
            double closingSpeed,
            Train trainA,
            Train trainB
    ) {
        if (level != null && pos != null) {
            level.explode(
                    null,
                    pos.x,
                    pos.y,
                    pos.z,
                    (float) Math.min(3.0 * closingSpeed, 5.0),
                    Level.ExplosionInteraction.NONE
            );
        }
        trainA.crash();
        trainB.crash();
    }

    private void processPendingMerges() {
        if (pendingMerges.isEmpty()) {
            return;
        }
        List<ConductorHelper.TrainMergeRequest> requests = new ArrayList<>(pendingMerges);
        pendingMerges.clear();

        for (ConductorHelper.TrainMergeRequest req : requests) {
            executeMergeRequest(req);
        }
    }

    /**
     * Validates a queued merge request before and after posting {@link TrainCouplerPreMergeEvent},
     * ensuring pre-event consist/graph/derailment mutations abort cleanly without broadcasting.
     */
    public static boolean executeMergeRequest(ConductorHelper.TrainMergeRequest req) {
        if (req == null || req.loco() == null || req.carriages() == null) {
            return false;
        }
        Train loco = Create.RAILWAYS.trains.get(req.loco().id);
        Train attached = Create.RAILWAYS.trains.get(req.carriages().id);
        if (loco != req.loco() || attached != req.carriages() || loco == attached) {
            return false;
        }
        if (loco.derailed || attached.derailed || loco.graph != attached.graph) {
            return false;
        }
        CouplingDeviceSystem locoData = CouplingDeviceSystem.get(loco);
        CouplingDeviceSystem attachedData = CouplingDeviceSystem.get(attached);
        if (locoData == null || attachedData == null
                || !locoData.isIndexedFor(loco) || !attachedData.isIndexedFor(attached)) {
            return false;
        }
        List<UUID> locoIdsBefore = CouplingDeviceSystem.reliableCarriageIds(loco);
        List<UUID> attachedIdsBefore = CouplingDeviceSystem.reliableCarriageIds(attached);
        if (locoIdsBefore == null || attachedIdsBefore == null) {
            return false;
        }
        if (!hasFreeMeetingEnds(locoData, attachedData, req.isLocoHead(), req.shouldReverseCarriages())) {
            return false;
        }
        TrackGraph graphBefore = loco.graph;
        boolean attachedHead = req.isLocoHead() == req.shouldReverseCarriages();

        TrainCouplerPreMergeEvent preEvent = new TrainCouplerPreMergeEvent(
                loco.id,
                attached.id,
                req.isLocoHead(),
                attachedHead,
                req.shouldReverseCarriages(),
                req.spacing()
        );
        if (NeoForge.EVENT_BUS.post(preEvent).isCanceled()) {
            return false;
        }

        // Re-verify trains, graphs, derailment, carriage UUIDs, index, and free ends after pre-event listeners.
        if (Create.RAILWAYS.trains.get(loco.id) != loco
                || Create.RAILWAYS.trains.get(attached.id) != attached
                || loco.derailed
                || attached.derailed
                || loco.graph != graphBefore
                || attached.graph != graphBefore
                || !Objects.equals(locoIdsBefore, CouplingDeviceSystem.reliableCarriageIds(loco))
                || !Objects.equals(attachedIdsBefore, CouplingDeviceSystem.reliableCarriageIds(attached))
                || !locoData.isIndexedFor(loco)
                || !attachedData.isIndexedFor(attached)
                || !hasFreeMeetingEnds(locoData, attachedData, req.isLocoHead(), req.shouldReverseCarriages())) {
            return false;
        }

        if (!ConductorHelper.mergeCreateTrains(
                loco,
                attached,
                req.isLocoHead(),
                req.shouldReverseCarriages(),
                req.spacing()
        )) {
            return false;
        }

        PacketDistributor.sendToAllPlayers(new TrainCouplingPayloads.TrainMergePayload(
                loco.id,
                attached.id,
                req.shouldReverseCarriages(),
                req.isLocoHead(),
                req.spacing()
        ));

        NeoForge.EVENT_BUS.post(new TrainCouplerPostMergeEvent(
                loco.id,
                attached.id,
                req.isLocoHead(),
                attachedHead,
                req.shouldReverseCarriages(),
                req.spacing()
        ));
        return true;
    }

    private static boolean hasFreeMeetingEnds(
            CouplingDeviceSystem locoData,
            CouplingDeviceSystem attachedData,
            boolean isLocoHead,
            boolean shouldReverseCarriages
    ) {
        Pair<Conductable, Conductable> locoEnds = locoData.getSidedConductors();
        Pair<Conductable, Conductable> attachedEnds = attachedData.getSidedConductors();
        Conductable locoEnd = isLocoHead ? locoEnds.getFirst() : locoEnds.getSecond();
        boolean attachedMeetsWithHead = isLocoHead == shouldReverseCarriages;
        Conductable attachedEnd = attachedMeetsWithHead ? attachedEnds.getFirst() : attachedEnds.getSecond();
        return locoEnd != null && attachedEnd != null && locoEnd.canBeConnected() && attachedEnd.canBeConnected();
    }

    public static boolean isCoolingDown(
            TrainExtensionSystem system,
            ConductorLocation locA,
            ConductorLocation locB
    ) {
        return system.getConductorsCoolingDown().containsKey(Couple.create(locA, locB))
                || system.getConductorsCoolingDown().containsKey(Couple.create(locB, locA));
    }

    private static Level resolveLevel(Carriage a, Carriage b) {
        var entityA = a.anyAvailableEntity();
        var entityB = b.anyAvailableEntity();
        if (entityA != null && entityB != null) {
            if (!entityA.level().dimension().equals(entityB.level().dimension())) {
                return null;
            }
            return entityA.level();
        }
        if (entityA != null) {
            return entityA.level();
        }
        if (entityB != null) {
            return entityB.level();
        }
        return null;
    }
}
