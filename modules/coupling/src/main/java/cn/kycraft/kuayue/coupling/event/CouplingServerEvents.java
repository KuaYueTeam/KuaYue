package cn.kycraft.kuayue.coupling.event;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.content.train.event.ModifyCarriagePostureEvent;
import net.createmod.catnip.data.Couple;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class CouplingServerEvents {

    private static final float COUPLING_DISTANCE_THRESHOLD = 2.2f;
    private static final float COOLDOWN_CLEAR_DIST_SQR = 6.25f;
    private static final int COOLDOWN_CHECK_INTERVAL = 10;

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
        int index = carriage.id;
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

        // 1. Clear spurious derailment flag on newly merged trains.
        if (!system.getNewlyMerged().isEmpty()) {
            synchronized (system.getNewlyMerged()) {
                for (Train train : system.getNewlyMerged()) {
                    if (train.derailed) {
                        train.derailed = false;
                    }
                }
                system.getNewlyMerged().clear();
            }
        }

        // 2. Tick uncoupling cooldowns.
        tickCooldowns(system);

        // 3. Scan train pairs for free end-conductors ready to couple.
        scanCouplingCandidates(system);

        // 4. Execute queued merges.
        processPendingMerges(system);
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
            for (int j = i + 1; j < trainList.size(); j++) {
                Train trainB = trainList.get(j);
                if (trainB == null || trainB.derailed || trainB.carriages.isEmpty() || claimed.contains(trainB.id)) {
                    continue;
                }
                ConductorHelper.CollidedConnectors collided =
                        ConductorHelper.getCollidedConnector(trainA, trainB, COUPLING_DISTANCE_THRESHOLD);
                if (!ConductorHelper.isValidCollide(collided)) {
                    // No compatible free couplers at meeting ends: check outermost front/back block collision.
                    double combinedSpeed = Math.abs(trainA.speed) + Math.abs(trainB.speed);
                    Vec3 collisionPos = combinedSpeed > 0.01
                            ? ConductorHelper.findExtremityCollisionPos(trainA, trainB, 1.5f)
                            : null;
                    if (collisionPos != null) {
                        if (combinedSpeed > ConductorHelper.MAX_SAFE_COLLISION_SPEED) {
                            Level level = resolveLevel(trainA.carriages.get(0), trainB.carriages.get(0));
                            if (level != null) {
                                level.explode(
                                        null,
                                        collisionPos.x,
                                        collisionPos.y,
                                        collisionPos.z,
                                        (float) Math.min(3.0 * combinedSpeed, 5.0),
                                        Level.ExplosionInteraction.NONE
                                );
                            }
                            trainA.crash();
                            trainB.crash();
                        } else {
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
                if (isCoolingDown(system, conductorA.getLoc(), conductorB.getLoc())) {
                    continue;
                }
                if (conductorA.carriage() < 0 || conductorA.carriage() >= trainA.carriages.size()
                        || conductorB.carriage() < 0 || conductorB.carriage() >= trainB.carriages.size()) {
                    continue;
                }
                Carriage carriageA = trainA.carriages.get(conductorA.carriage());
                Carriage carriageB = trainB.carriages.get(conductorB.carriage());
                Level level = resolveLevel(carriageA, carriageB);
                if (level == null) {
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

    private void processPendingMerges(TrainExtensionSystem system) {
        if (pendingMerges.isEmpty()) {
            return;
        }
        List<ConductorHelper.TrainMergeRequest> requests = new ArrayList<>(pendingMerges);
        pendingMerges.clear();

        for (ConductorHelper.TrainMergeRequest req : requests) {
            if (!Create.RAILWAYS.trains.containsKey(req.loco().id)
                    || !Create.RAILWAYS.trains.containsKey(req.carriages().id)
                    || req.loco().derailed
                    || req.carriages().derailed) {
                continue;
            }
            boolean ownersCompatible = ConductorHelper.haveCompatibleOwners(req.loco(), req.carriages());
            TrainCouplerPreMergeEvent preEvent = new TrainCouplerPreMergeEvent(
                    req.loco().id,
                    req.carriages().id,
                    req.isLocoHead(),
                    req.shouldReverseCarriages(),
                    req.spacing(),
                    req.loco().owner,
                    req.carriages().owner,
                    ownersCompatible
            );
            if (NeoForge.EVENT_BUS.post(preEvent).isCanceled()) {
                continue;
            }
            if (!ownersCompatible && !preEvent.isCrossOwnerApproved()) {
                continue;
            }

            if (!ConductorHelper.mergeCreateTrains(
                    req.loco(),
                    req.carriages(),
                    req.isLocoHead(),
                    req.shouldReverseCarriages(),
                    req.spacing(),
                    preEvent.isCrossOwnerApproved()
            )) {
                continue;
            }

            system.getNewlyMerged().add(req.loco());

            PacketDistributor.sendToAllPlayers(new TrainCouplingPayloads.TrainMergePayload(
                    req.loco().id,
                    req.carriages().id,
                    req.shouldReverseCarriages(),
                    req.isLocoHead(),
                    req.spacing()
            ));

            NeoForge.EVENT_BUS.post(new TrainCouplerPostMergeEvent(
                    req.loco().id,
                    req.carriages().id,
                    req.isLocoHead(),
                    req.shouldReverseCarriages(),
                    req.spacing()
            ));
        }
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
