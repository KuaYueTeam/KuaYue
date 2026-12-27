package cn.kycraft.kuayue.coupling.network;

import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import com.simibubi.create.AllItems;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side validation and target resolution for train uncoupling and carriage height adjustment requests.
 */
public final class CouplingInteractionValidator {

    public static final float MIN_HEIGHT_OFFSET = -1.0f;
    public static final float MAX_HEIGHT_OFFSET = 1.0f;

    public record PlayerContext(
            UUID playerId,
            boolean alive,
            boolean spectator,
            boolean mayBuild,
            boolean hasOperatorPermission,
            boolean holdingWrench,
            ResourceKey<Level> dimension,
            double interactionRange
    ) {
        public static PlayerContext from(ServerPlayer player) {
            return new PlayerContext(
                    player.getUUID(),
                    player.isAlive(),
                    player.isSpectator(),
                    player.mayBuild(),
                    player.hasPermissions(2),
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
            Direction assemblyDirection
    ) {}

    public record TrainSnapshot(
            UUID trainId,
            @Nullable UUID ownerId,
            boolean derailed,
            int carriageCount
    ) {
        public static TrainSnapshot from(Train train) {
            return new TrainSnapshot(
                    train.id,
                    train.owner,
                    train.derailed,
                    train.carriages.size()
            );
        }
    }

    public record ValidatedDivide(UUID trainId, int splitIndex) {}

    public record ValidatedHeightUpdate(UUID trainId, int carriageIndex, float clampedOffset) {}

    private CouplingInteractionValidator() {}

    public static boolean computeIsLeading(BlockPos localPos, Direction assemblyDirection) {
        int coord = assemblyDirection.getAxis() == Direction.Axis.X ? localPos.getX() : localPos.getZ();
        return coord * assemblyDirection.getAxisDirection().getStep() < 0;
    }

    public static int computeSplitIndex(int carriageIndex, boolean isLeading) {
        return isLeading ? carriageIndex - 1 : carriageIndex;
    }

    public static float clampHeightOffset(float value) {
        return Math.max(MIN_HEIGHT_OFFSET, Math.min(MAX_HEIGHT_OFFSET, value));
    }

    public static boolean hasOperationPermission(PlayerContext player, TrainSnapshot train) {
        if (!player.mayBuild()) {
            return false;
        }
        if (train.ownerId() == null) {
            return true;
        }
        return train.ownerId().equals(player.playerId()) || player.hasOperatorPermission();
    }

    public static @Nullable AimedCarriageHit findAimedCarriage(ServerPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return null;
        }
        double reach = player.blockInteractionRange() + 1.0;
        Vec3 origin = player.getEyePosition();
        Vec3 target = origin.add(player.getLookAngle().scale(reach));
        AABB searchBox = new AABB(origin, target).inflate(3.0);

        List<CarriageContraptionEntity> nearby = player.serverLevel().getEntitiesOfClass(
                CarriageContraptionEntity.class,
                searchBox
        );

        CarriageContraptionEntity bestEntity = null;
        CarriageContraption bestContraption = null;
        BlockPos bestPos = null;
        double bestDistSqr = Double.MAX_VALUE;

        for (CarriageContraptionEntity cce : nearby) {
            if (!cce.level().dimension().equals(player.level().dimension())) {
                continue;
            }
            if (!(cce.getContraption() instanceof CarriageContraption cc)) {
                continue;
            }
            Vec3 localOrigin = cce.toLocalVector(origin, 1.0f);
            Vec3 localTarget = cce.toLocalVector(target, 1.0f);
            BlockHitResult nativeHit = clipContraptionBlocks(cc, localOrigin, localTarget);
            BlockHitResult picked = ContraptionInteractionShapes.pick(
                    cc,
                    player.serverLevel(),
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

        if (bestEntity == null || bestContraption == null || bestPos == null) {
            return null;
        }
        // A moving rack, valve or cab must get the click before a train-wide split shortcut.
        if (bestContraption.getInteractors().containsKey(bestPos)) return null;
        var targeted = bestContraption.getBlocks().get(bestPos);
        if (targeted != null && targeted.state().getBlock() instanceof
                cn.kycraft.kuayue.coupling.attachment.EndFittingBlock fitting && !fitting.line.mechanical())
            return null;
        Carriage carriage = bestEntity instanceof CarriageContraptionEntityAccess access
                ? access.lattice$getCarriage()
                : null;
        UUID resolvedTrainId = carriage != null && carriage.train != null
                ? carriage.train.id
                : bestEntity.trainId;
        int resolvedCarriageIndex = carriage != null && carriage.train != null ?
                carriage.train.carriages.indexOf(carriage) :
                bestEntity.carriageIndex;
        return new AimedCarriageHit(
                resolvedTrainId,
                resolvedCarriageIndex,
                bestEntity.level().dimension(),
                Math.sqrt(bestDistSqr),
                bestPos,
                bestContraption.getAssemblyDirection()
        );
    }

    public static @Nullable BlockHitResult clipContraptionBlocks(
            CarriageContraption cc,
            Vec3 localOrigin,
            Vec3 localTarget
    ) {
        BlockHitResult bestHit = null;
        double bestDistSqr = Double.MAX_VALUE;
        for (BlockPos pos : cc.getBlocks().keySet()) {
            if (cc.isHiddenInPortal(pos)) {
                continue;
            }
            var state = cc.getBlocks().get(pos).state();
            var box = state.getBlock() instanceof cn.kycraft.kuayue.coupling.attachment.EndFittingBlock
                    ? state.getShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, pos).bounds().move(pos)
                    : new AABB(pos);
            Optional<Vec3> clip = box.clip(localOrigin, localTarget);
            if (clip.isEmpty()) {
                continue;
            }
            double distSqr = localOrigin.distanceToSqr(clip.get());
            if (distSqr < bestDistSqr) {
                bestDistSqr = distSqr;
                bestHit = new BlockHitResult(clip.get(), Direction.UP, pos, false);
            }
        }
        return bestHit;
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
        if (aimed.carriageIndex() < 0 || aimed.carriageIndex() >= train.carriageCount()) {
            return false;
        }
        return hasOperationPermission(player, train);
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
