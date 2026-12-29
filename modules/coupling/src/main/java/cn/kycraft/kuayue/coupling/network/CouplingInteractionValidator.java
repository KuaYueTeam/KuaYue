package cn.kycraft.kuayue.coupling.network;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.attachment.EndFittingBlock;
import cn.kycraft.kuayue.coupling.attachment.SocketHit;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import com.simibubi.create.AllItems;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.content.train.CarriageContraptionEntityAccess;
import cn.kycraft.lattice.create.interaction.ContraptionInteractionShapes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side physical and target validation for train uncoupling and carriage height adjustment
 * requests. No ownership or build-permission checks are enforced on coupling operations.
 */
public final class CouplingInteractionValidator {

    public static final float MIN_HEIGHT_OFFSET = -1.0f;
    public static final float MAX_HEIGHT_OFFSET = 1.0f;
    /**
     * Maximum distance (in blocks along the carriage's assembly axis) between the aimed block and
     * the target coupler/extremity for a wrench uncoupling shortcut to be accepted.
     */
    public static final int MAX_COUPLER_END_DISTANCE = 4;

    public record PlayerContext(
            UUID playerId,
            boolean alive,
            boolean spectator,
            boolean holdingWrench,
            ResourceKey<Level> dimension,
            double interactionRange
    ) {
        public static PlayerContext from(ServerPlayer player) {
            return new PlayerContext(
                    player.getUUID(),
                    player.isAlive(),
                    player.isSpectator(),
                    AllItems.WRENCH.isIn(player.getMainHandItem()),
                    player.level().dimension(),
                    player.blockInteractionRange() + 1.0
            );
        }
    }

    public record AimedCarriageHit(
            UUID trainId,
            int carriageIndex,
            ResourceKey<Level> dimension,
            double distance,
            BlockPos localPos,
            Direction assemblyDirection,
            boolean nearTargetEnd
    ) {
        public AimedCarriageHit(
                UUID trainId,
                int carriageIndex,
                ResourceKey<Level> dimension,
                double distance,
                BlockPos localPos,
                Direction assemblyDirection
        ) {
            this(trainId, carriageIndex, dimension, distance, localPos, assemblyDirection, true);
        }
    }

    public record TrainSnapshot(
            UUID trainId,
            boolean derailed,
            int carriageCount
    ) {
        public static TrainSnapshot from(Train train) {
            return new TrainSnapshot(
                    train.id,
                    train.derailed,
                    train.carriages.size()
            );
        }
    }

    public record ValidatedDivide(UUID trainId, int splitIndex) {}

    public record ValidatedHeightUpdate(UUID trainId, int carriageIndex, float clampedOffset) {}

    private CouplingInteractionValidator() {}

    /**
     * Determines whether {@code localPos} belongs to the leading half of a carriage assembled along
     * {@code assemblyDirection}. Matches {@code TrainConductorScanner}'s {@code coord <= 0} rule.
     */
    public static boolean computeIsLeading(BlockPos localPos, Direction assemblyDirection) {
        return axisCoord(localPos, assemblyDirection) <= 0;
    }

    public static int computeSplitIndex(int carriageIndex, boolean isLeading) {
        return isLeading ? carriageIndex - 1 : carriageIndex;
    }

    public static float clampHeightOffset(float value) {
        return Math.max(MIN_HEIGHT_OFFSET, Math.min(MAX_HEIGHT_OFFSET, value));
    }

    public static boolean isWithinCouplerEndRange(
            BlockPos hitPos,
            BlockPos endAnchorPos,
            Direction assemblyDirection
    ) {
        if (hitPos == null || endAnchorPos == null || assemblyDirection == null) {
            return false;
        }
        return Math.abs(axisCoord(hitPos, assemblyDirection) - axisCoord(endAnchorPos, assemblyDirection))
                <= MAX_COUPLER_END_DISTANCE;
    }

    /**
     * Checks whether {@code hitPos} is within {@link #MAX_COUPLER_END_DISTANCE} blocks along the
     * assembly axis of the targeted coupler/end on {@code cc} so the middle of a long coach cannot
     * act as a remote uncoupling trigger.
     */
    public static boolean isNearCouplerEnd(
            BlockPos hitPos,
            Direction assemblyDirection,
            CarriageContraption cc,
            @Nullable Train train,
            int carriageIndex,
            boolean isLeading
    ) {
        if (hitPos == null || assemblyDirection == null || cc == null) {
            return false;
        }
        CouplingDeviceSystem device = CouplingDeviceSystem.get(train);
        if (device != null && carriageIndex >= 0 && carriageIndex < device.getCarriages().size()) {
            CarriageAdditionalData data = device.getCarriages().get(carriageIndex);
            Conductable conductor = isLeading ? data.getFirstConductor() : data.getSecondConductor();
            if (conductor != null && conductor.isLocalPosInitialized()) {
                return isWithinCouplerEndRange(hitPos, conductor.getLocalPos(), assemblyDirection);
            }
            if (data.extremitiesInitialized) {
                BlockPos ext = isLeading ? data.leadingExtremityPos : data.trailingExtremityPos;
                return isWithinCouplerEndRange(hitPos, ext, assemblyDirection);
            }
        }
        int hitCoord = axisCoord(hitPos, assemblyDirection);
        int targetCoord = isLeading ? Integer.MAX_VALUE : Integer.MIN_VALUE;
        boolean foundAny = false;
        for (BlockPos pos : cc.getBlocks().keySet()) {
            int c = axisCoord(pos, assemblyDirection);
            if (isLeading ? c < targetCoord : c > targetCoord) {
                targetCoord = c;
                foundAny = true;
            }
        }
        return foundAny && Math.abs(hitCoord - targetCoord) <= MAX_COUPLER_END_DISTANCE;
    }

    private static int axisCoord(BlockPos pos, Direction assemblyDirection) {
        int coord = assemblyDirection.getAxis() == Direction.Axis.X ? pos.getX() : pos.getZ();
        return coord * assemblyDirection.getAxisDirection().getStep();
    }

    public static @Nullable AimedCarriageHit findAimedCarriage(ServerPlayer player) {
        return findAimedCarriage(player, 1);
    }

    /**
     * Resolves the visible part under the wrench at the given render tick fraction.
     * The overlay and the server use the same current train index and stop at a world block
     * or a closer interactive device. Server requests use the end of the tick.
     */
    public static @Nullable AimedCarriageHit findAimedCarriage(Player player, float partial) {
        if (player == null || !player.isAlive() || player.isSpectator()
                || SocketHit.pick(player, partial) != null) return null;
        var level = player.level();
        Vec3 origin = player.getEyePosition(partial);
        Vec3 target = origin.add(player.getViewVector(partial).scale(player.blockInteractionRange() + 1));
        var wall = level.clip(new ClipContext(origin, target, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        if (wall.getType() == HitResult.Type.BLOCK) target = wall.getLocation();
        AABB searchBox = new AABB(origin, target).inflate(3.0);

        List<CarriageContraptionEntity> nearby = level.getEntitiesOfClass(
                CarriageContraptionEntity.class,
                searchBox
        );

        CarriageContraptionEntity bestEntity = null;
        CarriageContraption bestContraption = null;
        BlockPos bestPos = null;
        double bestDistSqr = Double.MAX_VALUE;

        for (CarriageContraptionEntity cce : nearby) {
            if (cce.isRemoved() || !cce.level().dimension().equals(player.level().dimension())) {
                continue;
            }
            if (!(cce.getContraption() instanceof CarriageContraption cc)) {
                continue;
            }
            Vec3 localOrigin = cce.toLocalVector(origin, partial);
            Vec3 localTarget = cce.toLocalVector(target, partial);
            BlockHitResult nativeHit = clipContraptionBlocks(cc, localOrigin, localTarget);
            BlockHitResult picked = ContraptionInteractionShapes.pick(
                    cc,
                    level,
                    localOrigin,
                    localTarget,
                    nativeHit
            );
            if (picked == null) {
                continue;
            }
            double distSqr = localOrigin.distanceToSqr(picked.getLocation());
            if (distSqr < bestDistSqr) {
                bestDistSqr = distSqr;
                bestEntity = cce;
                bestContraption = cc;
                bestPos = picked.getBlockPos();
            }
        }

        if (bestEntity == null || bestContraption == null || bestPos == null || bestEntity.isRemoved()) {
            return null;
        }
        // A moving rack, valve or cab must get the click before a train-wide split shortcut.
        if (bestContraption.getInteractors().containsKey(bestPos)) {
            return null;
        }
        var targeted = bestContraption.getBlocks().get(bestPos);
        if (targeted != null && targeted.state().getBlock() instanceof EndFittingBlock fitting
                && !fitting.line.mechanical()) {
            return null;
        }
        // Require a live carriage bound to an authoritative active Train; never fall back to
        // stale residual trainId / carriageIndex fields on a detached or removed entity.
        Carriage carriage = bestEntity instanceof CarriageContraptionEntityAccess access
                ? access.lattice$getCarriage()
                : null;
        if (carriage == null || carriage.train == null) {
            return null;
        }
        Train liveTrain = Create.RAILWAYS.sided(level).trains.get(carriage.train.id);
        if (liveTrain != carriage.train) {
            return null;
        }
        int resolvedCarriageIndex = liveTrain.carriages.indexOf(carriage);
        if (resolvedCarriageIndex < 0) {
            return null;
        }
        Direction assemblyDirection = bestContraption.getAssemblyDirection();
        boolean isLeading = computeIsLeading(bestPos, assemblyDirection);
        boolean nearTargetEnd = isNearCouplerEnd(
                bestPos, assemblyDirection, bestContraption, liveTrain, resolvedCarriageIndex, isLeading
        );
        return new AimedCarriageHit(
                liveTrain.id,
                resolvedCarriageIndex,
                bestEntity.level().dimension(),
                Math.sqrt(bestDistSqr),
                bestPos,
                assemblyDirection,
                nearTargetEnd
        );
    }

    /**
     * Traverses only the contraption voxels intersected by the local ray segment using voxel DDA
     * ({@link BlockGetter#traverseBlocks}), avoiding O(total contraption blocks) scans.
     */
    public static @Nullable BlockHitResult clipContraptionBlocks(
            CarriageContraption cc,
            Vec3 localOrigin,
            Vec3 localTarget
    ) {
        if (cc == null || cc.getBlocks().isEmpty()) {
            return null;
        }
        return BlockGetter.traverseBlocks(
                localOrigin,
                localTarget,
                cc,
                (contraption, pos) -> {
                    var info = contraption.getBlocks().get(pos);
                    if (info == null || contraption.isHiddenInPortal(pos)) {
                        return null;
                    }
                    var state = info.state();
                    var box = state.getBlock() instanceof EndFittingBlock
                            ? state.getShape(EmptyBlockGetter.INSTANCE, pos).bounds().move(pos)
                            : new AABB(pos);
                    Optional<Vec3> clip = box.clip(localOrigin, localTarget);
                    return clip.map(vec -> new BlockHitResult(vec, Direction.UP, pos.immutable(), false))
                            .orElse(null);
                },
                contraption -> null
        );
    }

    public static @Nullable ValidatedDivide validateDivideRequest(
            @Nullable PlayerContext player,
            @Nullable AimedCarriageHit aimed,
            @Nullable TrainSnapshot train,
            @Nullable UUID requestedTrainId,
            int requestedSplitIndex
    ) {
        if (!validateCommon(player, aimed, train, requestedTrainId)) {
            return null;
        }
        if (!aimed.nearTargetEnd()) {
            return null;
        }
        if (train.carriageCount() <= 1) {
            return null;
        }
        boolean isLeading = computeIsLeading(aimed.localPos(), aimed.assemblyDirection());
        if (!canDivide(train.carriageCount(), aimed.carriageIndex(), isLeading)) {
            return null;
        }
        int serverSplitIndex = computeSplitIndex(aimed.carriageIndex(), isLeading);
        if (serverSplitIndex < 0 || serverSplitIndex >= train.carriageCount() - 1) {
            return null;
        }
        if (requestedSplitIndex != serverSplitIndex) {
            return null;
        }
        return new ValidatedDivide(train.trainId(), serverSplitIndex);
    }

    public static @Nullable ValidatedHeightUpdate validateHeightUpdate(
            @Nullable PlayerContext player,
            @Nullable AimedCarriageHit aimed,
            @Nullable TrainSnapshot train,
            @Nullable UUID requestedTrainId,
            int requestedCarriageIndex,
            float requestedHeightOffset
    ) {
        if (!Float.isFinite(requestedHeightOffset)) {
            return null;
        }
        if (!validateCommon(player, aimed, train, requestedTrainId)) {
            return null;
        }
        if (requestedCarriageIndex != aimed.carriageIndex()) {
            return null;
        }
        return new ValidatedHeightUpdate(
                train.trainId(),
                aimed.carriageIndex(),
                clampHeightOffset(requestedHeightOffset)
        );
    }

    private static boolean validateCommon(
            @Nullable PlayerContext player,
            @Nullable AimedCarriageHit aimed,
            @Nullable TrainSnapshot train,
            @Nullable UUID requestedTrainId
    ) {
        if (player == null || aimed == null || train == null || requestedTrainId == null) {
            return false;
        }
        if (!player.alive() || player.spectator() || !player.holdingWrench()) {
            return false;
        }
        if (train.derailed() || train.carriageCount() <= 0) {
            return false;
        }
        if (!player.dimension().equals(aimed.dimension())) {
            return false;
        }
        if (aimed.distance() < 0.0 || aimed.distance() > player.interactionRange()) {
            return false;
        }
        if (!train.trainId().equals(aimed.trainId()) || !train.trainId().equals(requestedTrainId)) {
            return false;
        }
        return aimed.carriageIndex() >= 0 && aimed.carriageIndex() < train.carriageCount();
    }

    private static boolean canDivide(int carriageCount, int carriageIndex, boolean isLeading) {
        if (carriageCount <= 1 || carriageIndex < 0 || carriageIndex >= carriageCount) {
            return false;
        }
        if (carriageIndex == 0 && isLeading) {
            return false;
        }
        return !(carriageIndex == carriageCount - 1 && !isLeading);
    }
}
