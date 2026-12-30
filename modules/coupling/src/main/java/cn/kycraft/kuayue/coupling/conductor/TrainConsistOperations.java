package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler;
import cn.kycraft.kuayue.mixins.CarriageAccessor;
import cn.kycraft.kuayue.mixins.CarriageBogeyAccessor;
import cn.kycraft.kuayue.mixins.CarriageContraptionAccessor;
import cn.kycraft.kuayue.mixins.ContraptionAccessor;
import cn.kycraft.kuayue.mixins.TrainAccessor;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceProvider;
import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.Contraption;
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
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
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

    private record ReverseStep(
            List<CarriageContraptionEntity> loadedEntities,
            @Nullable CarriageContraption unloadedContraption,
            @Nullable Level registryLevel,
            @Nullable StructureTransform transform
    ) {}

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
            CouplingDeviceSystem.connectMechanicalJoint(
                    mergedCarriages.get(joinLeftIndex),
                    mergedCarriages.get(joinLeftIndex + 1)
            );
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

    /**
     * Reverses a carriage's bogeys, all loaded dimensional contraption entities, any serialized
     * unloaded contraption snapshot, and contraption anchors.
     *
     * @return the applied {@link StructureTransform}, or {@code null} if no contraption geometry was present
     */
    public static @Nullable StructureTransform reverseCarriage(Carriage carriage, boolean isClientSide) {
        if (carriage == null) {
            return null;
        }
        Level fallbackLevel = resolveCarriageLevel(carriage, isClientSide);
        ReverseStep step = planReverseCarriage(carriage, null, fallbackLevel, isClientSide);
        if (step == null) {
            return null;
        }
        return executeReverseCarriage(carriage, step, isClientSide);
    }

    private static @Nullable List<ReverseStep> prepareReversePlan(
            Train loco,
            Train attached,
            @Nullable CouplingDeviceSystem attachedData,
            boolean isClientSide
    ) {
        Level fallbackLevel = resolveTrainLevel(attached, loco, isClientSide);
        List<ReverseStep> plan = new ArrayList<>(attached.carriages.size());
        for (int i = 0; i < attached.carriages.size(); i++) {
            Carriage carriage = attached.carriages.get(i);
            CarriageAdditionalData data = (attachedData != null && i < attachedData.getCarriages().size())
                    ? attachedData.getCarriages().get(i)
                    : null;
            ReverseStep step = planReverseCarriage(carriage, data, fallbackLevel, isClientSide);
            if (step == null) {
                return null;
            }
            plan.add(step);
        }
        return plan;
    }

    private static @Nullable ReverseStep planReverseCarriage(
            Carriage carriage,
            @Nullable CarriageAdditionalData data,
            @Nullable Level fallbackLevel,
            boolean isClientSide
    ) {
        List<CarriageContraptionEntity> loaded = new ArrayList<>();
        Direction assemblyDir = null;
        carriage.forEachPresentEntity(entity -> {
            if (entity.getContraption() instanceof CarriageContraption cc && cc.getAssemblyDirection() != null) {
                loaded.add(entity);
            }
        });
        if (!loaded.isEmpty()) {
            CarriageContraption firstCc = (CarriageContraption) loaded.getFirst().getContraption();
            assemblyDir = firstCc.getAssemblyDirection();
            for (int i = 1; i < loaded.size(); i++) {
                CarriageContraption otherCc = (CarriageContraption) loaded.get(i).getContraption();
                if (otherCc.getAssemblyDirection() != assemblyDir) {
                    LOGGER.warn("Refusing reverse: dimensional entities disagree on assemblyDirection ({} vs {})",
                            assemblyDir, otherCc.getAssemblyDirection());
                    return null;
                }
            }
            StructureTransform transform = createReverseTransform(assemblyDir, carriage.bogeySpacing);
            return new ReverseStep(loaded, null, loaded.getFirst().level(), transform);
        }

        CompoundTag serialised = carriage instanceof CarriageAccessor ca ? ca.kuayue$getSerialisedEntity() : null;
        boolean hasSerialisedContraption =
                serialised != null && serialised.contains("Contraption", Tag.TAG_COMPOUND);
        if (hasSerialisedContraption) {
            if (isClientSide) {
                return new ReverseStep(List.of(), null, null, null);
            }
            if (fallbackLevel == null) {
                LOGGER.warn("Refusing reverse: unloaded carriage has serialized contraption but no Level is available");
                return null;
            }
            try {
                Contraption raw = Contraption.fromNBT(
                        fallbackLevel, serialised.getCompound("Contraption").copy(), false
                );
                if (!(raw instanceof CarriageContraption unloadedCc) || unloadedCc.getAssemblyDirection() == null) {
                    LOGGER.warn("Refusing reverse: unloaded carriage contraption NBT is invalid");
                    return null;
                }
                StructureTransform transform =
                        createReverseTransform(unloadedCc.getAssemblyDirection(), carriage.bogeySpacing);
                return new ReverseStep(List.of(), unloadedCc, fallbackLevel, transform);
            } catch (Exception e) {
                LOGGER.warn("Refusing reverse: failed to deserialize unloaded carriage contraption", e);
                return null;
            }
        }

        if (!isClientSide && requiresGeometryTransform(data)) {
            LOGGER.warn("Refusing reverse: indexed carriage has local geometry/ports but no loaded or serialized contraption");
            return null;
        }
        return new ReverseStep(List.of(), null, null, null);
    }

    private static boolean requiresGeometryTransform(@Nullable CarriageAdditionalData data) {
        if (data == null) {
            return false;
        }
        if (!data.ports.all().isEmpty()) {
            return true;
        }
        if (data.hasFirstConductor() && data.getFirstConductor().isLocalPosInitialized()
                && !BlockPos.ZERO.equals(data.getFirstConductor().getLocalPos())) {
            return true;
        }
        if (data.hasSecondConductor() && data.getSecondConductor().isLocalPosInitialized()
                && !BlockPos.ZERO.equals(data.getSecondConductor().getLocalPos())) {
            return true;
        }
        return data.extremitiesInitialized
                && (!BlockPos.ZERO.equals(data.leadingExtremityPos)
                        || !BlockPos.ZERO.equals(data.trailingExtremityPos));
    }

    private static StructureTransform createReverseTransform(Direction assemblyDirection, int bogeySpacing) {
        return new StructureTransform(
                BlockPos.ZERO.relative(assemblyDirection, bogeySpacing),
                Direction.Axis.Y,
                Rotation.CLOCKWISE_180,
                Mirror.NONE
        );
    }

    private static @Nullable StructureTransform executeReverseCarriage(
            Carriage carriage,
            ReverseStep step,
            boolean isClientSide
    ) {
        if (!carriage.isOnTwoBogeys()) {
            CarriageBogey bogey = carriage.bogeys.getFirst();
            if (bogey instanceof CarriageBogeyAccessor accessor) {
                Couple<TravellingPoint> points = accessor.kuayue$getPoints();
                if (points != null) {
                    for (boolean first : Iterate.trueAndFalse) {
                        TravellingPoint point = points.get(first);
                        if (point != null && carriage.train != null && carriage.train.graph != null) {
                            point.reverse(carriage.train.graph);
                        }
                    }
                    accessor.kuayue$setPoints(Couple.create(points.getSecond(), points.getFirst()));
                }
                flipDirectionalBogeyType(accessor);
            }
        } else {
            for (boolean firstBogey : Iterate.trueAndFalse) {
                CarriageBogey bogey = carriage.bogeys.get(firstBogey);
                if (bogey instanceof CarriageBogeyAccessor accessor) {
                    Couple<TravellingPoint> points = accessor.kuayue$getPoints();
                    if (points != null) {
                        for (boolean firstPoint : Iterate.trueAndFalse) {
                            TravellingPoint point = points.get(firstPoint);
                            if (point != null && carriage.train != null && carriage.train.graph != null) {
                                point.reverse(carriage.train.graph);
                            }
                        }
                        accessor.kuayue$setPoints(Couple.create(points.getSecond(), points.getFirst()));
                    }
                    accessor.kuayue$setLeading(!accessor.kuayue$isLeading());
                    flipDirectionalBogeyType(accessor);
                }
            }
            carriage.bogeys = Couple.create(carriage.bogeys.getSecond(), carriage.bogeys.getFirst());
        }

        if (carriage.presentConductors != null) {
            carriage.presentConductors = Couple.create(
                    carriage.presentConductors.getSecond(),
                    carriage.presentConductors.getFirst()
            );
        }

        StructureTransform appliedTransform = step.transform();
        if (!step.loadedEntities().isEmpty() && appliedTransform != null) {
            CarriageContraption firstTransformed = null;
            for (CarriageContraptionEntity entity : step.loadedEntities()) {
                if (!(entity.getContraption() instanceof CarriageContraption cc)) {
                    continue;
                }
                transformCarriageContraption(cc, carriage.bogeySpacing, appliedTransform);
                if (firstTransformed == null) {
                    firstTransformed = cc;
                }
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
            if (!isClientSide && firstTransformed != null && step.registryLevel() != null
                    && carriage instanceof CarriageAccessor ca) {
                CompoundTag serialised = ca.kuayue$getSerialisedEntity();
                if (serialised != null && serialised.contains("Contraption", Tag.TAG_COMPOUND)) {
                    serialised.put(
                            "Contraption",
                            firstTransformed.writeNBT(step.registryLevel().registryAccess(), false)
                    );
                }
            }
        } else if (step.unloadedContraption() != null && appliedTransform != null
                && step.registryLevel() != null && carriage instanceof CarriageAccessor ca) {
            transformCarriageContraption(step.unloadedContraption(), carriage.bogeySpacing, appliedTransform);
            CompoundTag serialised = ca.kuayue$getSerialisedEntity();
            if (serialised != null) {
                serialised.put(
                        "Contraption",
                        step.unloadedContraption().writeNBT(step.registryLevel().registryAccess(), false)
                );
            }
        }

        refreshCarriageAnchorsSafely(carriage);
        if (!isClientSide) {
            TrainExtensionSystem.getInstance().flipCarriageEnds(TrainAssemblies.identity(carriage));
        }
        return appliedTransform;
    }

    private static void transformCarriageContraption(
            CarriageContraption cc,
            int bogeySpacing,
            StructureTransform transform
    ) {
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

        if (cc.conductorSeats != null && !cc.conductorSeats.isEmpty()) {
            Map<BlockPos, Couple<Boolean>> oldConductorSeats = new HashMap<>(cc.conductorSeats);
            cc.conductorSeats.clear();
            for (var entry : oldConductorSeats.entrySet()) {
                Couple<Boolean> dir = entry.getValue();
                cc.conductorSeats.put(
                        transform.apply(entry.getKey()),
                        dir != null ? Couple.create(dir.getSecond(), dir.getFirst()) : null
                );
            }
        }
        if (cc.blockConductors != null) {
            cc.blockConductors = Couple.create(cc.blockConductors.getSecond(), cc.blockConductors.getFirst());
        }

        if (cc instanceof ContraptionAccessor contraptionAccessor) {
            List<AABB> oldGlues = contraptionAccessor.kuayue$getSuperglue();
            if (oldGlues != null && !oldGlues.isEmpty()) {
                List<AABB> newGlues = new ArrayList<>(oldGlues.size());
                Direction dir = cc.getAssemblyDirection();
                for (AABB glue : oldGlues) {
                    BlockPos start = new BlockPos(-(int) glue.minX + 1, (int) glue.minY, -(int) glue.minZ + 1)
                            .relative(dir, bogeySpacing);
                    BlockPos end = new BlockPos(-(int) glue.maxX + 1, (int) glue.maxY, -(int) glue.maxZ + 1)
                            .relative(dir, bogeySpacing);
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

        if (cc.bounds != null) {
            Direction dir = cc.getAssemblyDirection();
            double ox = dir.getStepX() * (double) bogeySpacing;
            double oz = dir.getStepZ() * (double) bogeySpacing;
            cc.bounds = new AABB(
                    1.0 - cc.bounds.maxX + ox,
                    cc.bounds.minY,
                    1.0 - cc.bounds.maxZ + oz,
                    1.0 - cc.bounds.minX + ox,
                    cc.bounds.maxY,
                    1.0 - cc.bounds.minZ + oz
            );
        }

        cc.invalidateColliders();
    }

    private static void refreshCarriageAnchorsSafely(Carriage carriage) {
        if (carriage == null || carriage.train == null || carriage.train.graph == null) {
            return;
        }
        CarriageBogey leading = carriage.leadingBogey();
        CarriageBogey trailing = carriage.trailingBogey();
        if (!(leading instanceof CarriageBogeyAccessor leadingAcc)
                || !(trailing instanceof CarriageBogeyAccessor trailingAcc)) {
            return;
        }
        Couple<TravellingPoint> leadingPoints = leadingAcc.kuayue$getPoints();
        Couple<TravellingPoint> trailingPoints = trailingAcc.kuayue$getPoints();
        if (leadingPoints == null || trailingPoints == null) {
            return;
        }
        if (leadingPoints.either(t -> t == null || t.edge == null || t.node1 == null)
                || trailingPoints.either(t -> t == null || t.edge == null || t.node1 == null)) {
            return;
        }
        carriage.updateContraptionAnchors();
    }

    private static @Nullable Level resolveCarriageLevel(Carriage carriage, boolean isClientSide) {
        CarriageContraptionEntity entity = carriage.anyAvailableEntity();
        if (entity != null) {
            return entity.level();
        }
        if (carriage.train != null) {
            for (Carriage other : carriage.train.carriages) {
                CarriageContraptionEntity otherEntity = other.anyAvailableEntity();
                if (otherEntity != null) {
                    return otherEntity.level();
                }
            }
        }
        if (!isClientSide) {
            var server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                return server.overworld();
            }
        }
        return null;
    }

    private static @Nullable Level resolveTrainLevel(Train attached, Train loco, boolean isClientSide) {
        for (Carriage c : attached.carriages) {
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null) {
                return entity.level();
            }
        }
        for (Carriage c : loco.carriages) {
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null) {
                return entity.level();
            }
        }
        if (!isClientSide) {
            var server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                return server.overworld();
            }
        }
        return null;
    }

    /**
     * Merges {@code attached} into {@code loco} on the server after validating graph compatibility,
     * device index readiness, identity disjointness, and (when reversing) a complete reversal plan
     * before leaving stations, cancelling navigation, or mutating either train.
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
        if (loco.derailed || attached.derailed) {
            return false;
        }
        if (loco.carriages.isEmpty() || attached.carriages.isEmpty()) {
            return false;
        }
        if (!Float.isFinite(spacing) || spacing <= 0f) {
            return false;
        }
        if (loco.graph != attached.graph) {
            LOGGER.warn("Refusing merge between trains {} and {} on different track graphs", loco.id, attached.id);
            return false;
        }
        if (loco.carriageSpacing.size() != Math.max(0, loco.carriages.size() - 1)
                || attached.carriageSpacing.size() != Math.max(0, attached.carriages.size() - 1)) {
            return false;
        }

        CouplingDeviceSystem locoData = null;
        CouplingDeviceSystem attachedData = null;
        boolean hasDeviceProvider = loco instanceof TrainDeviceProvider && attached instanceof TrainDeviceProvider;
        if (hasDeviceProvider) {
            locoData = CouplingDeviceSystem.get(loco);
            attachedData = CouplingDeviceSystem.get(attached);
            if (locoData == null || attachedData == null
                    || !locoData.isIndexedFor(loco) || !attachedData.isIndexedFor(attached)) {
                return false;
            }
            List<UUID> locoIds = CouplingDeviceSystem.reliableCarriageIds(loco);
            List<UUID> attachedIds = CouplingDeviceSystem.reliableCarriageIds(attached);
            if (locoIds == null || attachedIds == null || !Collections.disjoint(locoIds, attachedIds)) {
                return false;
            }
        }

        List<ReverseStep> reversePlan = null;
        if (shouldReverseCarriages) {
            reversePlan = prepareReversePlan(loco, attached, attachedData, false);
            if (reversePlan == null) {
                return false;
            }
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
            for (int i = 0; i < attachedCarriages.size(); i++) {
                reverseTransforms.add(executeReverseCarriage(attachedCarriages.get(i), reversePlan.get(i), false));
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

        boolean fallbackDoubleEnded = loco.doubleEnded || attached.doubleEnded;
        reindexCarriages(loco);
        if (loco instanceof TrainAccessor accessor) {
            accessor.kuayue$setStress(new double[loco.carriageSpacing.size()]);
        }

        if (inelastic != null) {
            loco.speed = inelastic.getFirst();
        }

        if (hasDeviceProvider) {
            boolean mergedDevices = mergeCouplingDevices(
                    loco.id,
                    locoData,
                    attachedData,
                    isLocoHead,
                    shouldReverseCarriages,
                    reverseTransforms
            );
            if (!mergedDevices) {
                LOGGER.error("Unexpected coupling device migration failure while merging {} into {}",
                        attached.id, loco.id);
            }
        }
        recomputeDoubleEnded(loco, fallbackDoubleEnded);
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
        if (manager == null || locoId == null || attachedId == null || locoId.equals(attachedId)) {
            return false;
        }
        Train loco = manager.trains.get(locoId);
        Train attached = manager.trains.get(attachedId);
        if (loco == null || attached == null || loco == attached) {
            return false;
        }
        if (loco.carriages.isEmpty() || attached.carriages.isEmpty() || loco.graph != attached.graph) {
            return false;
        }
        if (!Float.isFinite(spacing) || spacing <= 0f) {
            return false;
        }
        if (loco.carriageSpacing.size() != Math.max(0, loco.carriages.size() - 1)
                || attached.carriageSpacing.size() != Math.max(0, attached.carriages.size() - 1)) {
            return false;
        }

        // Apply the server's structural update even if the client is still waiting for device data.
        CouplingDeviceSystem locoData = CouplingDeviceSystem.get(loco);
        CouplingDeviceSystem attachedData = CouplingDeviceSystem.get(attached);
        boolean migrateDevices = locoData != null && attachedData != null
                && locoData.isIndexedFor(loco) && attachedData.isIndexedFor(attached);

        List<ReverseStep> reversePlan = null;
        if (shouldReverseCarriages) {
            reversePlan = prepareReversePlan(loco, attached, migrateDevices ? attachedData : null, true);
            if (reversePlan == null) {
                return false;
            }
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
            for (int i = 0; i < attachedCarriages.size(); i++) {
                reverseTransforms.add(executeReverseCarriage(attachedCarriages.get(i), reversePlan.get(i), true));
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
        boolean fallbackDoubleEnded = loco.doubleEnded || attached.doubleEnded;
        reindexCarriages(loco);
        if (loco instanceof TrainAccessor accessor) {
            accessor.kuayue$setStress(new double[loco.carriageSpacing.size()]);
        }
        if (migrateDevices) {
            mergeCouplingDevices(
                    loco.id,
                    locoData,
                    attachedData,
                    isLocoHead,
                    shouldReverseCarriages,
                    reverseTransforms
            );
        } else if (locoData != null) {
            for (CarriageAdditionalData cd : locoData.getCarriages()) {
                cd.extremitiesInitialized = false;
            }
        }
        recomputeDoubleEnded(loco, fallbackDoubleEnded);
        manager.removeTrain(attached.id);
        return true;
    }

    /**
     * Splits a train in {@code manager} at {@code splitIndex}. On the server side, validates train
     * state and coupling index readiness before leaving stations, cancelling navigation, releasing
     * cables, or mutating the consist.
     */
    public static @Nullable Train divideCreateTrainsInManager(
            GlobalRailwayManager manager,
            UUID trainId,
            UUID newTrainId,
            int splitIndex,
            boolean isClientSide
    ) {
        if (manager == null || trainId == null || newTrainId == null || trainId.equals(newTrainId)) {
            return null;
        }
        if (manager.trains.containsKey(newTrainId)) {
            return null;
        }
        Train original = manager.trains.get(trainId);
        if (original == null || splitIndex < 0 || splitIndex >= original.carriages.size() - 1) {
            return null;
        }
        if (original.carriageSpacing.size() != original.carriages.size() - 1) {
            return null;
        }
        if (!isClientSide && original.derailed) {
            return null;
        }

        CouplingDeviceSystem originalData = CouplingDeviceSystem.get(original);
        boolean enforceIndexedDevices = !isClientSide && original instanceof TrainDeviceProvider;
        if (enforceIndexedDevices && (originalData == null || !originalData.isIndexedFor(original))) {
            try {
                originalData = TrainConductorScanner.ensureTrainIndexed(original);
            } catch (IllegalStateException unavailable) {
                LOGGER.warn("Cannot prepare coupling data for {}", original.id, unavailable);
                return null;
            }
        }
        boolean migrateDevices = originalData != null && originalData.isIndexedFor(original);
        if (enforceIndexedDevices && !migrateDevices) {
            return null;
        }

        if (original.getCurrentStation() != null) {
            original.leaveStation();
        }
        original.navigation.cancelNavigation();

        if (!isClientSide) {
            cn.kycraft.kuayue.coupling.attachment.FittingPlacement.releaseCable(original, splitIndex, false);
        }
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

        boolean originalDoubleEnded = original.doubleEnded;
        reindexCarriages(original);
        reindexCarriages(newTrain);

        CouplingDeviceSystem splitData = CouplingDeviceSystem.getOrCreate(newTrain);
        if (migrateDevices && splitData != null) {
            boolean divided = divideCouplingDevices(
                    original.id,
                    newTrain.id,
                    originalData,
                    splitData,
                    splitIndex,
                    !isClientSide
            );
            if (!divided && enforceIndexedDevices) {
                LOGGER.error("Unexpected coupling device split failure for train {} at {}", trainId, splitIndex);
            }
        } else if (originalData != null) {
            for (CarriageAdditionalData cd : originalData.getCarriages()) {
                cd.extremitiesInitialized = false;
            }
        }
        recomputeDoubleEnded(original, originalDoubleEnded);
        recomputeDoubleEnded(newTrain, originalDoubleEnded);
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
            TrainExtensionSystem.getInstance().registerCooldown(
                    original.getTrain(), leftTail, splitTarget.getTrain(), rightHead
            );
        }
        return true;
    }

    private static void reindexCarriages(Train train) {
        // This operation writes Carriage.train directly, bypassing the Create setTrain hook.
        var devices = train instanceof TrainDeviceProvider ? TrainDeviceManager.getManager(train) : null;
        if (devices != null) devices.markConsistDirty();
        for (int i = 0; i < train.carriages.size(); i++) {
            final int carriageIdx = i;
            Carriage c = train.carriages.get(i);
            c.train = train;
            // Carriage.id belongs to Create (including its chunk wait state), not the consist.
            c.forEachPresentEntity(entity -> {
                entity.trainId = train.id;
                entity.carriageIndex = carriageIdx;
            });
            if (c instanceof CarriageAccessor ca) {
                CompoundTag serialised = ca.kuayue$getSerialisedEntity();
                if (serialised != null && !serialised.isEmpty()) {
                    serialised.putUUID("TrainId", train.id);
                    serialised.putInt("CarriageIndex", carriageIdx);
                }
            }
        }
    }

    /**
     * Recomputes {@link Train#doubleEnded} strictly from the actual forward/backward controls
     * installed on each carriage (loaded contraption, serialized contraption NBT, or persisted
     * {@link CarriageAdditionalData} control facts), never inferring double-ended capability from
     * whether a consist merge involved carriage reversal.
     */
    public static void recomputeDoubleEnded(Train train) {
        recomputeDoubleEnded(train, train != null && train.doubleEnded);
    }

    static void recomputeDoubleEnded(Train train, boolean fallbackDoubleEnded) {
        if (train == null || train.carriages == null) {
            return;
        }
        CouplingDeviceSystem device = CouplingDeviceSystem.get(train);
        List<CarriageAdditionalData> cached =
                (device != null && device.getCarriages().size() == train.carriages.size())
                        ? device.getCarriages()
                        : null;
        boolean hasForward = false;
        boolean hasBackward = false;
        boolean allInspectable = true;
        for (int i = 0; i < train.carriages.size(); i++) {
            Carriage c = train.carriages.get(i);
            CarriageContraptionEntity entity = c.anyAvailableEntity();
            if (entity != null && entity.getContraption() instanceof CarriageContraptionAccessor ccAccessor) {
                boolean fwd = ccAccessor.kuayue$hasForwardControls();
                boolean bwd = ccAccessor.kuayue$hasBackwardControls();
                hasForward |= fwd;
                hasBackward |= bwd;
                if (cached != null) {
                    cached.get(i).recordControls(fwd, bwd);
                }
            } else if (c instanceof CarriageAccessor ca
                    && ca.kuayue$getSerialisedEntity() != null
                    && ca.kuayue$getSerialisedEntity().contains("Contraption", Tag.TAG_COMPOUND)) {
                CompoundTag contraptionTag = ca.kuayue$getSerialisedEntity().getCompound("Contraption");
                boolean fwd = contraptionTag.getBoolean("FrontControls");
                boolean bwd = contraptionTag.getBoolean("BackControls");
                hasForward |= fwd;
                hasBackward |= bwd;
                if (cached != null) {
                    cached.get(i).recordControls(fwd, bwd);
                }
            } else if (cached != null && cached.get(i).controlsKnown) {
                hasForward |= cached.get(i).hasForwardControls;
                hasBackward |= cached.get(i).hasBackwardControls;
            } else {
                allInspectable = false;
            }
        }
        if (hasForward && hasBackward) {
            train.doubleEnded = true;
        } else if (allInspectable) {
            train.doubleEnded = false;
        } else {
            train.doubleEnded = fallbackDoubleEnded;
        }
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
