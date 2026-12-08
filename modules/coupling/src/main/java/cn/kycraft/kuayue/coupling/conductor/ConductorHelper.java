package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.CouplingSounds;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler;
import cn.kycraft.kuayue.mixins.CarriageBogeyAccessor;
import cn.kycraft.kuayue.mixins.CarriageContraptionAccessor;
import cn.kycraft.kuayue.mixins.ContraptionAccessor;
import cn.kycraft.kuayue.mixins.TrainAccessor;
import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.bogey.AbstractBogeyBlock;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.entity.TravellingPoint;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Iterate;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.apache.commons.lang3.tuple.MutablePair;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ConductorHelper {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final float MAX_SAFE_COLLISION_SPEED = 0.3f;

    public record TrainCollideResult(byte aFlag, byte bFlag, float spacing) {
        public static TrainCollideResult invalid() {
            return new TrainCollideResult((byte) 0, (byte) 0, -1);
        }
    }

    public record CollidedConnectors(
            byte aFlag,
            @Nullable Conductable conductorA,
            byte bFlag,
            @Nullable Conductable conductorB,
            float spacing
    ) {
        public static CollidedConnectors invalid() {
            return new CollidedConnectors((byte) 0, null, (byte) 0, null, -1);
        }

        public boolean isAHead() {
            return aFlag > 0;
        }

        public boolean isBHead() {
            return bFlag > 0;
        }

        public boolean isValid() {
            return aFlag != 0 && bFlag != 0 && conductorA != null && conductorB != null && spacing >= 0;
        }
    }

    public record TrainSortResult(
            Train loco,
            Conductable locoConductor,
            Train carriages,
            Conductable carriageConductor,
            boolean isLocoHead,
            boolean shouldReverseCarriages
    ) {}

    public record TrainMergeRequest(
            Train loco,
            Train carriages,
            boolean shouldReverseCarriages,
            boolean isLocoHead,
            float spacing,
            boolean clientSide
    ) {}

    public record TrainDivideRequest(
            Train loco,
            UUID newTrainUUID,
            int carriageIndex
    ) {}

    private ConductorHelper() {}

    /**
     * Computes 1D elastic/inelastic momentum exchange for two colliding trains.
     *
     * @return {@code Pair.of(newSpeedA, newSpeedB)} or {@code null} if invalid mass.
     */
    public static @Nullable Pair<Float, Float> momentumExchange(
            float massA,
            float speedA,
            float massB,
            float speedB,
            float restitution
    ) {
        if (massA <= 0f || massB <= 0f) {
            return null;
        }
        float totalMass = massA + massB;
        float e = Math.max(0f, Math.min(1f, restitution));
        float newSpeedA = (massA * speedA + massB * speedB - massB * e * (speedA - speedB)) / totalMass;
        float newSpeedB = (massA * speedA + massB * speedB + massA * e * (speedA - speedB)) / totalMass;
        return Pair.of(newSpeedA, newSpeedB);
    }

    public static @Nullable Pair<Float, Float> momentumExchange(Train trainA, Train trainB, float restitution) {
        float massA = estimateTrainMass(trainA);
        float massB = estimateTrainMass(trainB);
        boolean oppositeOrientation = areTrainsOppositeFacing(trainA, trainB);
        float speedA = (float) trainA.speed;
        float speedBInAFrame = oppositeOrientation ? (float) (-trainB.speed) : (float) trainB.speed;
        Pair<Float, Float> exchanged = momentumExchange(massA, speedA, massB, speedBInAFrame, restitution);
        if (exchanged == null) {
            return null;
        }
        float finalSpeedB = oppositeOrientation ? -exchanged.getSecond() : exchanged.getSecond();
        return Pair.of(exchanged.getFirst(), finalSpeedB);
    }

    private static boolean areTrainsOppositeFacing(Train trainA, Train trainB) {
        Vec3 dirA = getTrainFacing(trainA);
        Vec3 dirB = getTrainFacing(trainB);
        if (dirA == null || dirB == null) {
            return false;
        }
        return dirA.dot(dirB) < 0.0;
    }

    private static @Nullable Vec3 getTrainFacing(Train train) {
        if (train == null || train.carriages.isEmpty()) {
            return null;
        }
        Carriage first = train.carriages.get(0);
        CarriageBogey leading = first.leadingBogey();
        if (leading == null || leading.getAnchorPosition() == null) {
            return null;
        }
        if (first.isOnTwoBogeys() && first.trailingBogey() != null && first.trailingBogey().getAnchorPosition() != null) {
            return leading.getAnchorPosition().subtract(first.trailingBogey().getAnchorPosition()).normalize();
        }
        if (leading.leading().edge != null && train.graph != null) {
            Vec3 front = leading.leading().getPosition(train.graph, leading.isUpsideDown());
            return front.subtract(leading.getAnchorPosition()).normalize();
        }
        return null;
    }

    public static float estimateTrainMass(Train train) {
        CouplingDeviceSystem device = CouplingDeviceSystem.get(train);
        if (device != null && !device.getCarriages().isEmpty()) {
            int totalBlocks = 0;
            for (CarriageAdditionalData carriage : device.getCarriages()) {
                totalBlocks += Math.max(1, carriage.blockCount);
            }
            if (totalBlocks > 0) {
                return totalBlocks;
            }
        }
        return Math.max(1, train.carriages.size()) * 100f;
    }

    public static void gentlyCrash(Train train, float newSpeed) {
        train.speed = newSpeed;
        train.targetSpeed = 0;
        train.derailed = false;
    }

    public static boolean canDivideTrain(Train train, int carriageIndex, boolean isLeading) {
        if (train == null || train.carriages.size() <= 1) {
            return false;
        }
        if (carriageIndex < 0 || carriageIndex >= train.carriages.size()) {
            return false;
        }
        if (carriageIndex == 0 && isLeading) {
            return false;
        }
        return !(carriageIndex == train.carriages.size() - 1 && !isLeading);
    }

    /**
     * Determines which train acts as the locomotive (master) and whether the attached train needs to be reversed.
     */
    public static TrainSortResult sortTrains(
            Train trainA,
            Conductable conductorA,
            boolean isAHead,
            Train trainB,
            Conductable conductorB,
            boolean isBHead
    ) {
        boolean aIsLoco = Math.abs(trainA.speed) >= Math.abs(trainB.speed);
        if (aIsLoco) {
            boolean shouldReverse = (isAHead == isBHead);
            return new TrainSortResult(trainA, conductorA, trainB, conductorB, isAHead, shouldReverse);
        } else {
            boolean shouldReverse = (isBHead == isAHead);
            return new TrainSortResult(trainB, conductorB, trainA, conductorA, isBHead, shouldReverse);
        }
    }

    public static boolean isValidCollide(CollidedConnectors collided) {
        return collided != null && collided.isValid();
    }

    /**
     * Ensures the train's {@link CouplingDeviceSystem} (TDS) has scanned and indexed conductor blocks.
     */
    public static @Nullable CouplingDeviceSystem ensureTrainIndexed(Train train) {
        if (train == null || train.carriages.isEmpty()) {
            return null;
        }
        CouplingDeviceSystem device = CouplingDeviceSystem.getOrCreate(train);
        if (device == null) {
            return null;
        }
        if (device.isIndexedFor(train)) {
            return device;
        }

        List<CarriageAdditionalData> carriageDataList = new ArrayList<>(train.carriages.size());
        for (Carriage carriage : train.carriages) {
            CarriageContraptionEntity entity = carriage.anyAvailableEntity();
            if (entity == null || !(entity.getContraption() instanceof CarriageContraption cc)) {
                return device;
            }
            Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks = cc.getBlocks();
            Direction assemblyDir = cc.getAssemblyDirection();
            int axisStep = assemblyDir.getAxisDirection().getStep();

            Conductable bestLeading = null;
            int bestLeadingCoord = Integer.MAX_VALUE;
            Conductable bestTrailing = null;
            int bestTrailingCoord = Integer.MIN_VALUE;

            BlockPos leadExtPos = BlockPos.ZERO;
            int leadExtCoord = Integer.MAX_VALUE;
            BlockPos trailExtPos = BlockPos.ZERO;
            int trailExtCoord = Integer.MIN_VALUE;

            for (Map.Entry<BlockPos, StructureTemplate.StructureBlockInfo> entry : blocks.entrySet()) {
                BlockPos pos = entry.getKey();
                int signedCoord = (assemblyDir.getAxis() == Direction.Axis.X ? pos.getX() : pos.getZ()) * axisStep;
                if (signedCoord < leadExtCoord) {
                    leadExtCoord = signedCoord;
                    leadExtPos = pos;
                }
                if (signedCoord > trailExtCoord) {
                    trailExtCoord = signedCoord;
                    trailExtPos = pos;
                }

                ConductorProvider provider = ConductorCandidateRegistry.getProvider(entry.getValue().state());
                if (provider == null) {
                    continue;
                }
                if (signedCoord <= 0 && signedCoord < bestLeadingCoord) {
                    bestLeadingCoord = signedCoord;
                    bestLeading = provider.modifyConductor(provider.getType().build(train, carriage, true));
                    bestLeading.setLocalPos(pos);
                }
                if (signedCoord >= 0 && signedCoord > bestTrailingCoord) {
                    bestTrailingCoord = signedCoord;
                    bestTrailing = provider.modifyConductor(provider.getType().build(train, carriage, false));
                    bestTrailing.setLocalPos(pos);
                }
            }

            int bogeyCount = carriage.isOnTwoBogeys() ? 2 : 1;
            CarriageAdditionalData carriageData = new CarriageAdditionalData(
                    blocks.size(),
                    bogeyCount,
                    BlockPos.ZERO,
                    Pair.of(bestLeading, bestTrailing)
            );
            carriageData.leadingExtremityPos = leadExtPos;
            carriageData.trailingExtremityPos = trailExtPos;
            carriageData.extremitiesInitialized = true;
            carriageDataList.add(carriageData);
        }

        device.replaceCarriages(carriageDataList);
        Pair<Conductable, Conductable> ends = device.getSidedConductors();
        LOGGER.info(
                "Indexed train {} ({} carriages): head={}@{}, tail={}@{}",
                train.id,
                carriageDataList.size(),
                ends.getFirst() != null ? ends.getFirst().type().id() : "none",
                ends.getFirst() != null ? ends.getFirst().getLocalPos() : "n/a",
                ends.getSecond() != null ? ends.getSecond().type().id() : "none",
                ends.getSecond() != null ? ends.getSecond().getLocalPos() : "n/a"
        );
        return device;
    }

    public static @Nullable Vec3 getConductorWorldPos(Train train, Conductable conductor) {
        if (train == null || conductor == null) {
            return null;
        }
        int idx = conductor.carriage();
        if (idx < 0 || idx >= train.carriages.size()) {
            return null;
        }
        Carriage carriage = train.carriages.get(idx);
        CarriageContraptionEntity entity = carriage.anyAvailableEntity();
        if (entity == null) {
            return null;
        }
        return entity.toGlobalVector(Vec3.atCenterOf(conductor.getLocalPos()), 1.0f);
    }

    public static float getConductorFlatDistSqr(
            Couple<ConductorLocation> pair,
            TrainExtensionSystem.ConductorCooldownInfo info
    ) {
        Train trainA = Create.RAILWAYS.trains.get(pair.getFirst().getTrainId());
        Train trainB = Create.RAILWAYS.trains.get(pair.getSecond().getTrainId());
        if (trainA == null || trainB == null) {
            return -1f;
        }
        Vec3 posA = getConductorWorldPos(trainA, info.conductorA);
        Vec3 posB = getConductorWorldPos(trainB, info.conductorB);
        if (posA == null || posB == null) {
            return -1f;
        }
        double dx = posA.x - posB.x;
        double dz = posA.z - posB.z;
        return (float) (dx * dx + dz * dz);
    }

    public static CollidedConnectors getCollidedConnector(Train trainA, Train trainB, float maxDistance) {
        CouplingDeviceSystem dataA = CouplingDeviceSystem.get(trainA);
        CouplingDeviceSystem dataB = CouplingDeviceSystem.get(trainB);
        if (dataA == null || dataB == null) {
            return CollidedConnectors.invalid();
        }
        Pair<Conductable, Conductable> endsA = dataA.getSidedConductors();
        Pair<Conductable, Conductable> endsB = dataB.getSidedConductors();

        float maxDistSqr = maxDistance * maxDistance;
        Conductable[] listA = new Conductable[]{endsA.getFirst(), endsA.getSecond()};
        byte[] flagsA = new byte[]{1, -1};
        Conductable[] listB = new Conductable[]{endsB.getFirst(), endsB.getSecond()};
        byte[] flagsB = new byte[]{1, -1};

        for (int i = 0; i < 2; i++) {
            Conductable ca = listA[i];
            if (ca == null || !ca.canBeConnected()) {
                continue;
            }
            Vec3 posA = getConductorWorldPos(trainA, ca);
            if (posA == null) {
                continue;
            }
            for (int j = 0; j < 2; j++) {
                Conductable cb = listB[j];
                if (cb == null || !cb.canBeConnected()) {
                    continue;
                }
                Vec3 posB = getConductorWorldPos(trainB, cb);
                if (posB == null) {
                    continue;
                }
                double distSqr = posA.distanceToSqr(posB);
                if (distSqr <= maxDistSqr) {
                    float spacing = computeBogeySpacing(trainA, flagsA[i] > 0, trainB, flagsB[j] > 0, ca, cb);
                    return new CollidedConnectors(flagsA[i], ca, flagsB[j], cb, spacing);
                }
            }
        }
        return CollidedConnectors.invalid();
    }

    /**
     * Merges {@link CouplingDeviceSystem} carriage data of {@code attachedData} into {@code locoData}
     * and re-indexes all conductors.
     */
    public static boolean mergeCouplingDevices(
            UUID locoId,
            @Nullable CouplingDeviceSystem locoData,
            @Nullable CouplingDeviceSystem attachedData,
            boolean isLocoHead,
            boolean shouldReverseCarriages
    ) {
        if (locoData == null || attachedData == null) {
            return false;
        }

        List<CarriageAdditionalData> attachedCarriages = new ArrayList<>(attachedData.getCarriages());
        if (shouldReverseCarriages) {
            Collections.reverse(attachedCarriages);
            for (CarriageAdditionalData carriage : attachedCarriages) {
                carriage.reverse();
            }
        }

        List<CarriageAdditionalData> mergedCarriages = new ArrayList<>(
                locoData.getCarriages().size() + attachedCarriages.size()
        );
        int joinLeftIndex;
        if (isLocoHead) {
            mergedCarriages.addAll(attachedCarriages);
            mergedCarriages.addAll(locoData.getCarriages());
            joinLeftIndex = attachedCarriages.size() - 1;
        } else {
            mergedCarriages.addAll(locoData.getCarriages());
            mergedCarriages.addAll(attachedCarriages);
            joinLeftIndex = locoData.getCarriages().size() - 1;
        }

        if (joinLeftIndex >= 0 && joinLeftIndex + 1 < mergedCarriages.size()) {
            Conductable leftTail = mergedCarriages.get(joinLeftIndex).getSecondConductor();
            Conductable rightHead = mergedCarriages.get(joinLeftIndex + 1).getFirstConductor();
            if (leftTail != null && rightHead != null) {
                leftTail.setConnected(rightHead);
                rightHead.setConnected(leftTail);
            }
        }

        for (int idx = 0; idx < mergedCarriages.size(); idx++) {
            CarriageAdditionalData c = mergedCarriages.get(idx);
            if (c.hasFirstConductor()) {
                c.getFirstConductor().setTrain(locoId);
                c.getFirstConductor().setCarriage(idx);
            }
            if (c.hasSecondConductor()) {
                c.getSecondConductor().setTrain(locoId);
                c.getSecondConductor().setCarriage(idx);
            }
        }

        locoData.replaceCarriages(mergedCarriages);
        return true;
    }

    private static float computeBogeySpacing(
            Train trainA,
            boolean isAHead,
            Train trainB,
            boolean isBHead,
            Conductable ca,
            Conductable cb
    ) {
        Carriage carriageA = isAHead ? trainA.carriages.get(0) : trainA.carriages.get(trainA.carriages.size() - 1);
        Carriage carriageB = isBHead ? trainB.carriages.get(0) : trainB.carriages.get(trainB.carriages.size() - 1);
        CarriageBogey bogeyA = (carriageA.isOnTwoBogeys() && !isAHead) ? carriageA.trailingBogey() : carriageA.leadingBogey();
        CarriageBogey bogeyB = (carriageB.isOnTwoBogeys() && !isBHead) ? carriageB.trailingBogey() : carriageB.leadingBogey();
        Vec3 anchorA = bogeyA != null ? bogeyA.getAnchorPosition() : null;
        Vec3 anchorB = bogeyB != null ? bogeyB.getAnchorPosition() : null;
        if (anchorA != null && anchorB != null) {
            return (float) Math.max(1.0, anchorA.distanceTo(anchorB));
        }
        return Math.max(1f, ca.getOffset() + cb.getOffset());
    }

    public static void reverseCarriage(Carriage carriage, boolean isClientSide) {
        if (carriage == null) {
            return;
        }
        if (!carriage.isOnTwoBogeys()) {
            CarriageBogey bogey = carriage.bogeys.getFirst();
            if (bogey instanceof CarriageBogeyAccessor accessor) {
                Couple<TravellingPoint> points = accessor.kuayue$getPoints();
                for (boolean first : Iterate.trueAndFalse) {
                    points.get(first).reverse(carriage.train.graph);
                }
                accessor.kuayue$setPoints(Couple.create(points.getSecond(), points.getFirst()));
                flipDirectionalBogeyType(accessor);
            }
        } else {
            for (boolean firstBogey : Iterate.trueAndFalse) {
                CarriageBogey bogey = carriage.bogeys.get(firstBogey);
                if (bogey instanceof CarriageBogeyAccessor accessor) {
                    Couple<TravellingPoint> points = accessor.kuayue$getPoints();
                    for (boolean firstPoint : Iterate.trueAndFalse) {
                        points.get(firstPoint).reverse(carriage.train.graph);
                    }
                    accessor.kuayue$setLeading(!accessor.kuayue$isLeading());
                    accessor.kuayue$setPoints(Couple.create(points.getSecond(), points.getFirst()));
                    flipDirectionalBogeyType(accessor);
                }
            }
            carriage.bogeys = Couple.create(carriage.bogeys.getSecond(), carriage.bogeys.getFirst());
        }

        CarriageContraptionEntity entity = carriage.anyAvailableEntity();
        if (entity != null && entity.getContraption() instanceof CarriageContraption cc) {
            StructureTransform transform = new StructureTransform(
                    BlockPos.ZERO.relative(cc.getAssemblyDirection(), carriage.bogeySpacing),
                    Direction.Axis.Y,
                    Rotation.CLOCKWISE_180,
                    Mirror.NONE
            );
            Map<BlockPos, StructureTemplate.StructureBlockInfo> oldBlocks = new HashMap<>(cc.getBlocks());
            cc.getBlocks().clear();
            for (Map.Entry<BlockPos, StructureTemplate.StructureBlockInfo> entry : oldBlocks.entrySet()) {
                BlockPos newPos = transform.apply(entry.getKey());
                StructureTemplate.StructureBlockInfo info = entry.getValue();
                StructureTemplate.StructureBlockInfo transformed = new StructureTemplate.StructureBlockInfo(
                        newPos,
                        transform.apply(info.state()),
                        info.nbt()
                );
                cc.getBlocks().put(newPos, transformed);
            }

            // Remap actors (e.g., train controls levers, doors) so they stay aligned with rotated blocks.
            for (MutablePair<StructureTemplate.StructureBlockInfo, MovementContext> actor : cc.getActors()) {
                StructureTemplate.StructureBlockInfo oldInfo = actor.getLeft();
                BlockPos newPos = transform.apply(oldInfo.pos());
                StructureTemplate.StructureBlockInfo newInfo = new StructureTemplate.StructureBlockInfo(
                        newPos,
                        transform.apply(oldInfo.state()),
                        oldInfo.nbt()
                );
                actor.setLeft(newInfo);
                MovementContext ctx = actor.getRight();
                if (ctx != null) {
                    ctx.localPos = newPos;
                    ctx.state = newInfo.state();
                }
            }

            // Remap interactors (e.g., controls interaction hitboxes).
            var oldInteractors = new HashMap<>(cc.getInteractors());
            cc.getInteractors().clear();
            for (var entry : oldInteractors.entrySet()) {
                cc.getInteractors().put(transform.apply(entry.getKey()), entry.getValue());
            }

            // Remap seats.
            List<BlockPos> seats = cc.getSeats();
            for (int i = 0; i < seats.size(); i++) {
                seats.set(i, transform.apply(seats.get(i)));
            }

            // Remap superglue boxes so disassembly restores glue at the rotated positions.
            if (cc instanceof ContraptionAccessor contraptionAccessor) {
                List<AABB> oldGlues = contraptionAccessor.kuayue$getSuperglue();
                if (oldGlues != null && !oldGlues.isEmpty()) {
                    List<AABB> newGlues = new ArrayList<>(oldGlues.size());
                    Direction dir = cc.getAssemblyDirection();
                    int spacing = carriage.bogeySpacing;
                    for (AABB glue : oldGlues) {
                        BlockPos start = new BlockPos(-(int) glue.minX + 1, (int) glue.minY, -(int) glue.minZ + 1)
                                .relative(dir, spacing);
                        BlockPos end = new BlockPos(-(int) glue.maxX + 1, (int) glue.maxY, -(int) glue.maxZ + 1)
                                .relative(dir, spacing);
                        newGlues.add(new AABB(
                                Math.min(start.getX(), end.getX()),
                                Math.min(start.getY(), end.getY()),
                                Math.min(start.getZ(), end.getZ()),
                                Math.max(start.getX(), end.getX()),
                                Math.max(start.getY(), end.getY()),
                                Math.max(start.getZ(), end.getZ())
                        ));
                    }
                    contraptionAccessor.kuayue$setSuperglue(newGlues);
                }
            }

            // Swap forward/backward controls flags after 180-degree reversal.
            if (cc instanceof CarriageContraptionAccessor ccAccessor) {
                boolean oldForward = ccAccessor.kuayue$hasForwardControls();
                ccAccessor.kuayue$setForwardControls(ccAccessor.kuayue$hasBackwardControls());
                ccAccessor.kuayue$setBackwardControls(oldForward);
            }

            cc.invalidateColliders();
            if (isClientSide) {
                cc.resetClientContraption();
                float snappedYaw = (entity.yaw + 180.0f) % 360.0f;
                entity.yaw = snappedYaw;
                entity.prevYaw = snappedYaw;
                entity.xo = entity.getX();
                entity.yo = entity.getY();
                entity.zo = entity.getZ();
                entity.yRotO = entity.getYRot();
            }
        }
    }

    /**
     * Merges {@code attached} Create {@link Train} into {@code loco} and removes {@code attached} from the railway manager.
     */
    public static boolean mergeCreateTrains(
            Train loco,
            Train attached,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            float spacing
    ) {
        if (loco == null || attached == null || loco == attached) {
            return false;
        }
        if (loco.getCurrentStation() != null) {
            loco.leaveStation();
        }
        if (attached.getCurrentStation() != null) {
            attached.leaveStation();
        }
        loco.navigation.cancelNavigation();
        attached.navigation.cancelNavigation();
        int oldLocoSize = loco.carriages.size();
        int oldAttachedSize = attached.carriages.size();
        List<Carriage> attachedCarriages = new ArrayList<>(attached.carriages);
        List<Integer> attachedSpacing = new ArrayList<>(attached.carriageSpacing);
        if (shouldReverseCarriages) {
            for (Carriage c : attachedCarriages) {
                reverseCarriage(c, false);
            }
            Collections.reverse(attachedCarriages);
            Collections.reverse(attachedSpacing);
        }

        int joinSpacing = Math.max(1, Math.round(spacing));
        if (isLocoHead) {
            List<Carriage> combinedCarriages = new ArrayList<>(attachedCarriages.size() + loco.carriages.size());
            combinedCarriages.addAll(attachedCarriages);
            combinedCarriages.addAll(loco.carriages);

            List<Integer> combinedSpacing = new ArrayList<>(attachedSpacing.size() + loco.carriageSpacing.size() + 1);
            combinedSpacing.addAll(attachedSpacing);
            combinedSpacing.add(joinSpacing);
            combinedSpacing.addAll(loco.carriageSpacing);

            loco.carriages = combinedCarriages;
            loco.carriageSpacing = combinedSpacing;
        } else {
            loco.carriages.addAll(attachedCarriages);
            loco.carriageSpacing.add(joinSpacing);
            loco.carriageSpacing.addAll(attachedSpacing);
        }

        for (int i = 0; i < loco.carriages.size(); i++) {
            Carriage c = loco.carriages.get(i);
            c.train = loco;
            c.id = i;
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null) {
                entity.trainId = loco.id;
                entity.carriageIndex = i;
            }
        }
        if (loco instanceof TrainAccessor accessor) {
            accessor.kuayue$setStress(new double[loco.carriageSpacing.size()]);
        }
        updateDoubleEnded(loco, attached, shouldReverseCarriages);

        Pair<Float, Float> inelastic = momentumExchange(loco, attached, 0.0f);
        if (inelastic != null) {
            loco.speed = inelastic.getFirst();
        }
        loco.derailed = false;

        mergeCouplingDevices(
                loco.id,
                CouplingDeviceSystem.getOrCreate(loco),
                CouplingDeviceSystem.get(attached),
                isLocoHead,
                shouldReverseCarriages
        );
        ScheduleHandler.get().handleMerge(
                loco, attached, isLocoHead, shouldReverseCarriages, oldLocoSize, oldAttachedSize
        );

        Create.RAILWAYS.removeTrain(attached.id);
        int effectCarriage = isLocoHead ? attachedCarriages.size() - 1 : loco.carriages.size() - attachedCarriages.size() - 1;
        playCouplerEffects(loco, Math.max(0, effectCarriage), false);
        LOGGER.info(
                "Merged train {} into {} (carriages now {}, isLocoHead={}, reversed={})",
                attached.id, loco.id, loco.carriages.size(), isLocoHead, shouldReverseCarriages
        );
        return true;
    }

    public static boolean mergeCreateTrainsInManager(
            com.simibubi.create.content.trains.GlobalRailwayManager manager,
            UUID locoId,
            UUID attachedId,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            float spacing
    ) {
        Train loco = manager.trains.get(locoId);
        Train attached = manager.trains.get(attachedId);
        if (loco == null || attached == null || loco == attached) {
            return false;
        }
        if (loco.getCurrentStation() != null) {
            loco.leaveStation();
        }
        if (attached.getCurrentStation() != null) {
            attached.leaveStation();
        }
        loco.navigation.cancelNavigation();
        attached.navigation.cancelNavigation();
        if (loco.getCurrentStation() != null) {
            loco.leaveStation();
        }
        if (attached.getCurrentStation() != null) {
            attached.leaveStation();
        }
        loco.navigation.cancelNavigation();
        attached.navigation.cancelNavigation();
        int oldLocoSize = loco.carriages.size();
        int oldAttachedSize = attached.carriages.size();
        List<Carriage> attachedCarriages = new ArrayList<>(attached.carriages);
        List<Integer> attachedSpacing = new ArrayList<>(attached.carriageSpacing);
        if (shouldReverseCarriages) {
            for (Carriage c : attachedCarriages) {
                reverseCarriage(c, true);
            }
            Collections.reverse(attachedCarriages);
            Collections.reverse(attachedSpacing);
        }
        int joinSpacing = Math.max(1, Math.round(spacing));
        if (isLocoHead) {
            List<Carriage> combinedCarriages = new ArrayList<>(attachedCarriages.size() + loco.carriages.size());
            combinedCarriages.addAll(attachedCarriages);
            combinedCarriages.addAll(loco.carriages);
            List<Integer> combinedSpacing = new ArrayList<>(attachedSpacing.size() + loco.carriageSpacing.size() + 1);
            combinedSpacing.addAll(attachedSpacing);
            combinedSpacing.add(joinSpacing);
            combinedSpacing.addAll(loco.carriageSpacing);
            loco.carriages = combinedCarriages;
            loco.carriageSpacing = combinedSpacing;
        } else {
            loco.carriages.addAll(attachedCarriages);
            loco.carriageSpacing.add(joinSpacing);
            loco.carriageSpacing.addAll(attachedSpacing);
        }
        for (int i = 0; i < loco.carriages.size(); i++) {
            Carriage c = loco.carriages.get(i);
            c.train = loco;
            c.id = i;
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null) {
                entity.trainId = loco.id;
                entity.carriageIndex = i;
            }
        }
        if (loco instanceof TrainAccessor accessor) {
            accessor.kuayue$setStress(new double[loco.carriageSpacing.size()]);
        }
        updateDoubleEnded(loco, attached, shouldReverseCarriages);
        manager.removeTrain(attached.id);
        return true;
    }

    /**
     * Splits {@code trainId} after {@code splitIndex} (keeping {@code 0..splitIndex} in original train
     * and moving {@code splitIndex+1..end} to {@code newTrainId}) in the given railway manager.
     */
    public static @Nullable Train divideCreateTrainsInManager(
            com.simibubi.create.content.trains.GlobalRailwayManager manager,
            UUID trainId,
            UUID newTrainId,
            int splitIndex
    ) {
        Train original = manager.trains.get(trainId);
        if (original == null || splitIndex < 0 || splitIndex >= original.carriages.size() - 1) {
            return null;
        }
        if (original.getCurrentStation() != null) {
            original.leaveStation();
        }
        original.navigation.cancelNavigation();

        List<Carriage> keptCarriages = new ArrayList<>(original.carriages.subList(0, splitIndex + 1));
        List<Carriage> splitCarriages = new ArrayList<>(original.carriages.subList(splitIndex + 1, original.carriages.size()));

        List<Integer> keptSpacing = new ArrayList<>(original.carriageSpacing.subList(0, splitIndex));
        List<Integer> splitSpacing = new ArrayList<>(original.carriageSpacing.subList(splitIndex + 1, original.carriageSpacing.size()));

        original.carriages = keptCarriages;
        original.carriageSpacing = keptSpacing;
        if (original instanceof TrainAccessor accessor) {
            accessor.kuayue$setStress(new double[keptSpacing.size()]);
        }

        Train newTrain = new Train(
                newTrainId,
                original.owner,
                original.graph,
                splitCarriages,
                splitSpacing,
                original.doubleEnded,
                original.mapColorIndex
        );
        newTrain.speed = original.speed;
        newTrain.name = original.name.copy();

        for (int i = 0; i < original.carriages.size(); i++) {
            Carriage c = original.carriages.get(i);
            c.train = original;
            c.id = i;
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null) {
                entity.trainId = original.id;
                entity.carriageIndex = i;
            }
        }
        for (int i = 0; i < newTrain.carriages.size(); i++) {
            Carriage c = newTrain.carriages.get(i);
            c.train = newTrain;
            c.id = i;
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null) {
                entity.trainId = newTrain.id;
                entity.carriageIndex = i;
            }
        }

        recomputeDoubleEnded(original);
        recomputeDoubleEnded(newTrain);

        divideCouplingDevices(
                original.id,
                newTrain.id,
                CouplingDeviceSystem.get(original),
                CouplingDeviceSystem.getOrCreate(newTrain),
                splitIndex
        );
        ScheduleHandler.get().handleDivide(original, newTrain, splitIndex);

        manager.addTrain(newTrain);
        LOGGER.info(
                "Divided train {} at index {} -> new train {} (kept={}, split={})",
                trainId, splitIndex, newTrainId, original.carriages.size(), newTrain.carriages.size()
        );
        return newTrain;
    }

    /**
     * Splits {@link CouplingDeviceSystem} carriage data after {@code splitIndex}, disconnects the separated
     * conductors, and registers them into the anti-recouple cooldown table.
     */
    public static boolean divideCouplingDevices(
            UUID trainId,
            UUID newTrainId,
            @Nullable CouplingDeviceSystem original,
            @Nullable CouplingDeviceSystem splitTarget,
            int splitIndex
    ) {
        if (original == null || splitTarget == null
                || splitIndex < 0 || splitIndex >= original.getCarriages().size() - 1) {
            return false;
        }

        List<CarriageAdditionalData> kept = new ArrayList<>(original.getCarriages().subList(0, splitIndex + 1));
        List<CarriageAdditionalData> split = new ArrayList<>(original.getCarriages().subList(splitIndex + 1, original.getCarriages().size()));

        Conductable leftTail = kept.get(kept.size() - 1).getSecondConductor();
        Conductable rightHead = split.get(0).getFirstConductor();
        if (leftTail != null) {
            leftTail.setConnected(null);
        }
        if (rightHead != null) {
            rightHead.setConnected(null);
        }

        for (int i = 0; i < kept.size(); i++) {
            CarriageAdditionalData c = kept.get(i);
            if (c.hasFirstConductor()) {
                c.getFirstConductor().setTrain(trainId);
                c.getFirstConductor().setCarriage(i);
            }
            if (c.hasSecondConductor()) {
                c.getSecondConductor().setTrain(trainId);
                c.getSecondConductor().setCarriage(i);
            }
        }
        for (int i = 0; i < split.size(); i++) {
            CarriageAdditionalData c = split.get(i);
            if (c.hasFirstConductor()) {
                c.getFirstConductor().setTrain(newTrainId);
                c.getFirstConductor().setCarriage(i);
            }
            if (c.hasSecondConductor()) {
                c.getSecondConductor().setTrain(newTrainId);
                c.getSecondConductor().setCarriage(i);
            }
        }

        original.replaceCarriages(kept);
        splitTarget.replaceCarriages(split);

        if (leftTail != null && rightHead != null) {
            TrainExtensionSystem.getInstance().getConductorsCoolingDown().put(
                    Couple.create(leftTail.getLoc(), rightHead.getLoc()),
                    new TrainExtensionSystem.ConductorCooldownInfo(leftTail, rightHead)
            );
        }
        return true;
    }

    private static void recomputeDoubleEnded(Train train) {
        boolean hasForward = false;
        boolean hasBackward = false;
        for (Carriage c : train.carriages) {
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null && entity.getContraption() instanceof CarriageContraptionAccessor ccAccessor) {
                hasForward |= ccAccessor.kuayue$hasForwardControls();
                hasBackward |= ccAccessor.kuayue$hasBackwardControls();
            }
        }
        train.doubleEnded = hasForward && hasBackward;
    }

    private static void updateDoubleEnded(Train loco, Train attached, boolean reversed) {
        boolean hasForward = false;
        boolean hasBackward = false;
        for (Carriage c : loco.carriages) {
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null && entity.getContraption() instanceof CarriageContraptionAccessor ccAccessor) {
                hasForward |= ccAccessor.kuayue$hasForwardControls();
                hasBackward |= ccAccessor.kuayue$hasBackwardControls();
            }
        }
        loco.doubleEnded = loco.doubleEnded || attached.doubleEnded || reversed || (hasForward && hasBackward);
    }

    private static void flipDirectionalBogeyType(CarriageBogeyAccessor accessor) {
        AbstractBogeyBlock<?> current = accessor.kuayue$getType();
        if (current == null) {
            return;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(current);
        if (!"kuayue".equals(id.getNamespace())) {
            return;
        }
        String path = id.getPath();
        String oppositePath;
        if (path.contains("_backward_bogey")) {
            oppositePath = path.replace("_backward_bogey", "_bogey");
        } else if (path.endsWith("_bogey") || path.contains("_bogey_")) {
            oppositePath = path.replace("_bogey", "_backward_bogey");
        } else {
            return;
        }
        ResourceLocation oppositeId = ResourceLocation.fromNamespaceAndPath("kuayue", oppositePath);
        if (BuiltInRegistries.BLOCK.containsKey(oppositeId)) {
            Block opposite = BuiltInRegistries.BLOCK.get(oppositeId);
            if (opposite instanceof AbstractBogeyBlock<?> bogeyBlock) {
                accessor.kuayue$setType(bogeyBlock);
            }
        }
    }

    /**
     * Checks whether the outermost leading/trailing blocks of two trains are colliding within {@code maxDistance}.
     *
     * @return the midpoint world position of the colliding extremities, or {@code null} if not colliding.
     */
    public static @Nullable Vec3 findExtremityCollisionPos(Train trainA, Train trainB, float maxDistance) {
        CouplingDeviceSystem dataA = CouplingDeviceSystem.get(trainA);
        CouplingDeviceSystem dataB = CouplingDeviceSystem.get(trainB);
        if (dataA == null || dataB == null
                || dataA.getCarriages().isEmpty() || dataB.getCarriages().isEmpty()) {
            return null;
        }
        Vec3[] endsA = getTrainExtremityWorldPositions(trainA, dataA);
        Vec3[] endsB = getTrainExtremityWorldPositions(trainB, dataB);
        double maxDistSqr = (double) maxDistance * maxDistance;

        for (Vec3 pa : endsA) {
            if (pa == null) {
                continue;
            }
            for (Vec3 pb : endsB) {
                if (pb == null) {
                    continue;
                }
                if (pa.distanceToSqr(pb) <= maxDistSqr) {
                    return pa.add(pb).scale(0.5);
                }
            }
        }
        return null;
    }

    private static Vec3[] getTrainExtremityWorldPositions(Train train, CouplingDeviceSystem data) {
        Vec3 headPos = null;
        Vec3 tailPos = null;
        if (!train.carriages.isEmpty() && !data.getCarriages().isEmpty()) {
            Carriage firstCarriage = train.carriages.get(0);
            CarriageContraptionEntity firstEntity = firstCarriage.anyAvailableEntity();
            if (firstEntity != null) {
                headPos = firstEntity.toGlobalVector(
                        Vec3.atCenterOf(data.getCarriages().get(0).leadingExtremityPos), 1.0f
                );
            }
            int lastIdx = Math.min(train.carriages.size(), data.getCarriages().size()) - 1;
            Carriage lastCarriage = train.carriages.get(lastIdx);
            CarriageContraptionEntity lastEntity = lastCarriage.anyAvailableEntity();
            if (lastEntity != null) {
                tailPos = lastEntity.toGlobalVector(
                        Vec3.atCenterOf(data.getCarriages().get(lastIdx).trailingExtremityPos), 1.0f
                );
            }
        }
        return new Vec3[]{headPos, tailPos};
    }

    public static void playCouplerEffects(Train train, int carriageIndex, boolean isLeading) {
        if (train == null || carriageIndex < 0 || carriageIndex >= train.carriages.size()) {
            return;
        }
        Carriage carriage = train.carriages.get(carriageIndex);
        CarriageContraptionEntity entity = carriage.anyAvailableEntity();
        if (entity == null || !(entity.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockPos localPos = BlockPos.ZERO;
        CouplingDeviceSystem data = CouplingDeviceSystem.get(train);
        if (data != null && carriageIndex < data.getCarriages().size()) {
            CarriageAdditionalData cd = data.getCarriages().get(carriageIndex);
            Conductable c = isLeading ? cd.getFirstConductor() : cd.getSecondConductor();
            if (c != null && c.isLocalPosInitialized()) {
                localPos = c.getLocalPos();
            } else {
                localPos = isLeading ? cd.leadingExtremityPos : cd.trailingExtremityPos;
            }
        }
        Vec3 effectPos = entity.toGlobalVector(Vec3.atCenterOf(localPos), 1.0f);
        serverLevel.playSound(
                null,
                BlockPos.containing(effectPos),
                CouplingSounds.COUPLER.get(),
                SoundSource.BLOCKS,
                0.8f,
                1.0f
        );
        serverLevel.sendParticles(
                ParticleTypes.CRIT,
                effectPos.x, effectPos.y, effectPos.z,
                20, 0.2, 0.2, 0.2, 0.2
        );
    }
}
