package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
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
import com.simibubi.create.content.trains.GlobalRailwayManager;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import org.apache.commons.lang3.tuple.MutablePair;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Train consist mutations: sorting, merging, dividing, carriage reversal, and coupling device synchronization.
 */
public final class TrainConsistOperations {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TrainConsistOperations() {}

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

    public static ConductorHelper.TrainSortResult sortTrains(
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
            return new ConductorHelper.TrainSortResult(trainA, conductorA, trainB, conductorB, isAHead, shouldReverse);
        } else {
            boolean shouldReverse = (isBHead == isAHead);
            return new ConductorHelper.TrainSortResult(trainB, conductorB, trainA, conductorA, isBHead, shouldReverse);
        }
    }

    public static boolean mergeCouplingDevices(
            UUID locoId,
            @Nullable CouplingDeviceSystem locoData,
            @Nullable CouplingDeviceSystem attachedData,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            @Nullable List<@Nullable StructureTransform> reverseTransforms
    ) {
        if (locoData == null || attachedData == null) {
            return false;
        }

        List<CarriageAdditionalData> attachedCarriages = new ArrayList<>(attachedData.getCarriages());
        if (shouldReverseCarriages) {
            for (int i = 0; i < attachedCarriages.size(); i++) {
                StructureTransform transform = (reverseTransforms != null && i < reverseTransforms.size())
                        ? reverseTransforms.get(i)
                        : null;
                attachedCarriages.get(i).reverse(transform);
            }
            Collections.reverse(attachedCarriages);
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
                mergedCarriages.get(joinLeftIndex).ports.joinMechanical(mergedCarriages.get(joinLeftIndex+1).ports);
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

    public static @Nullable StructureTransform reverseCarriage(Carriage carriage, boolean isClientSide) {
        if (carriage == null) {
            return null;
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
        StructureTransform appliedTransform = null;
        if (entity != null && entity.getContraption() instanceof CarriageContraption cc) {
            StructureTransform transform = new StructureTransform(
                    BlockPos.ZERO.relative(cc.getAssemblyDirection(), carriage.bogeySpacing),
                    Direction.Axis.Y,
                    Rotation.CLOCKWISE_180,
                    Mirror.NONE
            );
            appliedTransform = transform;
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

            var oldInteractors = new HashMap<>(cc.getInteractors());
            cc.getInteractors().clear();
            for (var entry : oldInteractors.entrySet()) {
                cc.getInteractors().put(transform.apply(entry.getKey()), entry.getValue());
            }

            List<BlockPos> seats = cc.getSeats();
            for (int i = 0; i < seats.size(); i++) {
                seats.set(i, transform.apply(seats.get(i)));
            }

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
        return appliedTransform;
    }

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

        Pair<Float, Float> inelastic = TrainCollisionPhysics.momentumExchange(loco, attached, 0.0f);

        int oldLocoSize = loco.carriages.size();
        int oldAttachedSize = attached.carriages.size();
        List<Carriage> attachedCarriages = new ArrayList<>(attached.carriages);
        List<Integer> attachedSpacing = new ArrayList<>(attached.carriageSpacing);
        List<StructureTransform> reverseTransforms = null;
        if (shouldReverseCarriages) {
            reverseTransforms = new ArrayList<>(attachedCarriages.size());
            for (Carriage c : attachedCarriages) {
                reverseTransforms.add(reverseCarriage(c, false));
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

        reindexCarriages(loco);
        if (loco instanceof TrainAccessor accessor) {
            accessor.kuayue$setStress(new double[loco.carriageSpacing.size()]);
        }
        updateDoubleEnded(loco, attached, shouldReverseCarriages);

        if (inelastic != null) {
            loco.speed = inelastic.getFirst();
        }
        loco.derailed = false;

        mergeCouplingDevices(
                loco.id,
                CouplingDeviceSystem.getOrCreate(loco),
                CouplingDeviceSystem.get(attached),
                isLocoHead,
                shouldReverseCarriages,
                reverseTransforms
        );
        ScheduleHandler.get().handleMerge(
                loco, attached, isLocoHead, shouldReverseCarriages, oldLocoSize, oldAttachedSize
        );

        Create.RAILWAYS.removeTrain(attached.id);
        int effectCarriage = isLocoHead ? attachedCarriages.size() - 1 : loco.carriages.size() - attachedCarriages.size() - 1;
        TrainConductorScanner.playCouplerEffects(loco, Math.max(0, effectCarriage), false);
        LOGGER.info(
                "Merged train {} into {} (carriages now {}, isLocoHead={}, reversed={})",
                attached.id, loco.id, loco.carriages.size(), isLocoHead, shouldReverseCarriages
        );
        return true;
    }

    public static boolean mergeCreateTrainsInManager(
            GlobalRailwayManager manager,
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

        List<Carriage> attachedCarriages = new ArrayList<>(attached.carriages);
        List<Integer> attachedSpacing = new ArrayList<>(attached.carriageSpacing);
        List<StructureTransform> reverseTransforms = null;
        if (shouldReverseCarriages) {
            reverseTransforms = new ArrayList<>(attachedCarriages.size());
            for (Carriage c : attachedCarriages) {
                reverseTransforms.add(reverseCarriage(c, true));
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
        reindexCarriages(loco);
        if (loco instanceof TrainAccessor accessor) {
            accessor.kuayue$setStress(new double[loco.carriageSpacing.size()]);
        }
        updateDoubleEnded(loco, attached, shouldReverseCarriages);
        mergeCouplingDevices(
                loco.id,
                CouplingDeviceSystem.getOrCreate(loco),
                CouplingDeviceSystem.get(attached),
                isLocoHead,
                shouldReverseCarriages,
                reverseTransforms
        );
        manager.removeTrain(attached.id);
        return true;
    }

    public static @Nullable Train divideCreateTrainsInManager(
            GlobalRailwayManager manager,
            UUID trainId,
            UUID newTrainId,
            int splitIndex,
            boolean isClientSide
    ) {
        Train original = manager.trains.get(trainId);
        if (original == null || splitIndex < 0 || splitIndex >= original.carriages.size() - 1) {
            return null;
        }
        if (original.getCurrentStation() != null) {
            original.leaveStation();
        }
        original.navigation.cancelNavigation();

        if(!isClientSide) cn.kycraft.kuayue.coupling.attachment.FittingPlacement.releaseCable(original,splitIndex,false);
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

        reindexCarriages(original);
        reindexCarriages(newTrain);

        recomputeDoubleEnded(original);
        recomputeDoubleEnded(newTrain);

        divideCouplingDevices(
                original.id,
                newTrain.id,
                CouplingDeviceSystem.get(original),
                CouplingDeviceSystem.getOrCreate(newTrain),
                splitIndex,
                !isClientSide
        );
        if (!isClientSide) {
            ScheduleHandler.get().handleDivide(original, newTrain, splitIndex);
        }

        manager.addTrain(newTrain);
        LOGGER.info(
                "Divided train {} at index {} -> new train {} (kept={}, split={})",
                trainId, splitIndex, newTrainId, original.carriages.size(), newTrain.carriages.size()
        );
        return newTrain;
    }

    public static boolean divideCouplingDevices(
            UUID trainId,
            UUID newTrainId,
            @Nullable CouplingDeviceSystem original,
            @Nullable CouplingDeviceSystem splitTarget,
            int splitIndex,
            boolean registerCooldown
    ) {
        if (original == null || splitTarget == null
                || splitIndex < 0 || splitIndex >= original.getCarriages().size() - 1) {
            return false;
        }

        List<CarriageAdditionalData> kept = new ArrayList<>(original.getCarriages().subList(0, splitIndex + 1));
        List<CarriageAdditionalData> split = new ArrayList<>(original.getCarriages().subList(splitIndex + 1, original.getCarriages().size()));

        kept.getLast().ports.disconnect(false);
        split.getFirst().ports.disconnect(true);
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

        if (registerCooldown && leftTail != null && rightHead != null) {
            TrainExtensionSystem.getInstance().getConductorsCoolingDown().put(
                    Couple.create(leftTail.getLoc(), rightHead.getLoc()),
                    new TrainExtensionSystem.ConductorCooldownInfo(leftTail, rightHead)
            );
        }
        return true;
    }

    private static void reindexCarriages(Train train) {
        // This operation writes Carriage.train directly, bypassing the Create setTrain hook.
        var devices = cn.kycraft.lattice.create.content.train.device.TrainDeviceManager.getManager(train);
        if (devices != null) devices.markConsistDirty();
        for (int i = 0; i < train.carriages.size(); i++) {
            Carriage c = train.carriages.get(i);
            c.train = train;
            c.id = i;
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null) {
                entity.trainId = train.id;
                entity.carriageIndex = i;
            }
        }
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
}
