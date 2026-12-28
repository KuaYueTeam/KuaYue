package cn.kycraft.kuayue.coupling.event;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.TrainCollisionPhysics;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class CouplingServerEvents {

    private static final float COUPLING_DISTANCE_THRESHOLD = 2.2f;
    private static final float COOLDOWN_CLEAR_DIST_SQR = 6.25f;
    private static final int COOLDOWN_CHECK_INTERVAL = 10;
    private static final double SEPARATING_SPEED_THRESHOLD = -0.005;
    private static final double MIN_BUMP_CLOSING_SPEED = 0.01;

    private final List<ConductorHelper.TrainMergeRequest> pendingMerges = new ArrayList<>();

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        pendingMerges.clear();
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
        cn.kycraft.kuayue.coupling.attachment.PortInteraction.tick();
        TrainExtensionSystem system = TrainExtensionSystem.getInstance();

        // 1. Tick uncoupling cooldowns.
        tickCooldowns(system);

        // 2. Scan train pairs for free end-conductors ready to couple or collide.
        scanCouplingCandidates(system);

        // 3. Execute queued merges.
        processPendingMerges();
    }

    private void tickCooldowns(TrainExtensionSystem system) {
        if (system.getConductorsCoolingDown().isEmpty()) {
            return;
        }
        Set<Couple<ConductorLocation>> toRemove = new HashSet<>();
        system.getConductorsCoolingDown().forEach((pair, info) -> {
            info.checkInterval++;
            if (info.checkInterval < COOLDOWN_CHECK_INTERVAL) {
                return;
            }
            info.checkInterval = 0;
            float distSqr = ConductorHelper.getConductorFlatDistSqr(pair, info);
            if (distSqr < 0 || distSqr > COOLDOWN_CLEAR_DIST_SQR) {
                toRemove.add(pair);
            }
        });
        toRemove.forEach(system.getConductorsCoolingDown()::remove);
    }

    private void scanCouplingCandidates(TrainExtensionSystem system) {
        Map<UUID, Train> trains = Create.RAILWAYS.trains;
        if (trains.isEmpty()) return;
        List<Train> trainList = new ArrayList<>(trains.values());
        Set<UUID> claimed = new HashSet<>();

        for (Train train : trainList) {
            if (train != null && !train.derailed) {
                ConductorHelper.ensureTrainIndexed(train);
            }
        }

        for (int i = 0; i < trainList.size(); i++) {
            Train trainA = trainList.get(i);
            if (trainA == null || trainA.derailed || trainA.carriages.isEmpty() || claimed.contains(trainA.id)) {
                continue;
            }
            CouplingDeviceSystem dataA = CouplingDeviceSystem.get(trainA);
            if (dataA == null || !dataA.isIndexedFor(trainA)) {
                continue;
            }
            for (int j = i + 1; j < trainList.size(); j++) {
                Train trainB = trainList.get(j);
                if (trainB == null || trainB.derailed || trainB.carriages.isEmpty() || claimed.contains(trainB.id)) {
                    continue;
                }
                if (trainA.graph != trainB.graph) {
                    continue;
                }
                CouplingDeviceSystem dataB = CouplingDeviceSystem.get(trainB);
                if (dataB == null || !dataB.isIndexedFor(trainB)) {
                    continue;
                }
                ConductorHelper.CollidedConnectors collided =
                        ConductorHelper.getCollidedConnector(trainA, trainB, COUPLING_DISTANCE_THRESHOLD);
                if (!ConductorHelper.isValidCollide(collided)) {
                    // No compatible free couplers at meeting ends: check outermost front/back block collision.
                    TrainCollisionPhysics.ExtremityCollision ext =
                            TrainCollisionPhysics.findExtremityCollision(trainA, trainB, 1.5f);
                    if (ext != null) {
                        double closingSpeed = TrainCollisionPhysics.closingSpeed(
                                trainA.speed, ext.isAHead(), trainB.speed, ext.isBHead()
                        );
                        if (closingSpeed > ConductorHelper.MAX_SAFE_COLLISION_SPEED) {
                            Level level = resolveLevel(trainA.carriages.get(0), trainB.carriages.get(0));
                            crashTrainsAt(level, ext.pos(), closingSpeed, trainA, trainB);
                            claimed.add(trainA.id);
                            claimed.add(trainB.id);
                            break;
                        } else if (closingSpeed > MIN_BUMP_CLOSING_SPEED) {
                            // Low-speed bump without couplers: transfer momentum so the moving train pushes the other.
                            var exchanged = ConductorHelper.momentumExchange(trainA, trainB, 0.3f);
                            if (exchanged != null) {
                                ConductorHelper.gentlyCrash(trainA, exchanged.getFirst());
                                ConductorHelper.gentlyCrash(trainB, exchanged.getSecond());
                                PacketDistributor.sendToAllPlayers(
                                        new TrainCouplingPayloads.TrainCrashSyncPayload(trainA.id, exchanged.getFirst())
                                );
                                PacketDistributor.sendToAllPlayers(
                                        new TrainCouplingPayloads.TrainCrashSyncPayload(trainB.id, exchanged.getSecond())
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
                    Vec3 posA = ConductorHelper.getConductorWorldPos(trainA, conductorA);
                    Vec3 posB = ConductorHelper.getConductorWorldPos(trainB, conductorB);
                    Vec3 crashPos = posA != null && posB != null
                            ? posA.lerp(posB, 0.5)
                            : (posA != null ? posA : posB);
                    crashTrainsAt(level, crashPos, closingSpeed, trainA, trainB);
                    claimed.add(trainA.id);
                    claimed.add(trainB.id);
                    break;
                }
                // Actively separating trains must not couple.
                if (closingSpeed < SEPARATING_SPEED_THRESHOLD) {
                    continue;
                }
                if (isCoolingDown(system, conductorA.getLoc(), conductorB.getLoc())) {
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
                break;
            }
        }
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

        TrainCouplerPreMergeEvent preEvent = new TrainCouplerPreMergeEvent(
                loco.id,
                attached.id,
                req.isLocoHead(),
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
