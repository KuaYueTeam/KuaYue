package cn.kycraft.kuayue.coupling.network;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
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

import java.util.ArrayList;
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
            int carriageCount,
            List<Optional<UUID>> carriageOwners
    ) {
        public TrainSnapshot {
            carriageOwners = carriageOwners == null ? List.of() : List.copyOf(carriageOwners);
        }

        public TrainSnapshot(
                UUID trainId,
                @Nullable UUID ownerId,
                boolean derailed,
                int carriageCount
        ) {
            this(trainId, ownerId, derailed, carriageCount, List.of());
        }

        /**
         * Returns the effective owner of {@code carriageIndex}, falling back to {@link #ownerId()}
         * when per-carriage ownership is not populated.
         */
        public Optional<UUID> carriageOwner(int carriageIndex) {
            if (carriageIndex >= 0 && carriageIndex < carriageOwners.size()) {
                return carriageOwners.get(carriageIndex);
            }
            return Optional.ofNullable(ownerId);
        }

        public static TrainSnapshot from(Train train) {
            CouplingDeviceSystem device = CouplingDeviceSystem.get(train);
            List<Optional<UUID>> owners = List.of();
            if (device != null && device.getCarriages().size() == train.carriages.size()
                    && !train.carriages.isEmpty()) {
                List<Optional<UUID>> resolved = new ArrayList<>(train.carriages.size());
                for (CarriageAdditionalData data : device.getCarriages()) {
                    UUID effective = data.hasRecordedOwner() ? data.getOwnerId() : train.owner;
                    resolved.add(Optional.ofNullable(effective));
                }
                owners = List.copyOf(resolved);
            }
            return new TrainSnapshot(
                    train.id,
                    train.owner,
                    train.derailed,
                    train.carriages.size(),
                    owners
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

    /**
     * Checks whether {@code player} may modify or operate fittings on {@code carriageIndex}.
     * Respects per-carriage original ownership when present on {@link TrainSnapshot}.
     */
    public static boolean hasCarriagePermission(PlayerContext player, TrainSnapshot train, int carriageIndex) {
        if (player == null || train == null || !player.mayBuild()) {
            return false;
        }
        if (carriageIndex < 0 || carriageIndex >= train.carriageCount()) {
            return false;
        }
        if (player.hasOperatorPermission()) {
            return true;
        }
        Optional<UUID> owner = train.carriageOwner(carriageIndex);
        return owner.isEmpty() || owner.get().equals(player.playerId());
    }

    /**
     * Checks whether {@code player} may uncouple the joint between {@code splitIndex} and
     * {@code splitIndex + 1}. Either owner on a cross-owner joint may detach their own consist;
     * when either side is owned, unowned third parties without operator permission are rejected.
     */
    public static boolean hasDividePermission(PlayerContext player, TrainSnapshot train, int splitIndex) {
        if (player == null || train == null || !player.mayBuild()) {
            return false;
        }
        if (splitIndex < 0 || splitIndex >= train.carriageCount() - 1) {
            return false;
        }
        if (player.hasOperatorPermission()) {
            return true;
        }
        Optional<UUID> leftOwner = train.carriageOwner(splitIndex);
        Optional<UUID> rightOwner = train.carriageOwner(splitIndex + 1);
        if (leftOwner.isEmpty() && rightOwner.isEmpty()) {
            return true;
        }
        return (leftOwner.isPresent() && leftOwner.get().equals(player.playerId()))
                || (rightOwner.isPresent() && rightOwner.get().equals(player.playerId()));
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
        int resolvedCarriageIndex = carriage != null ? carriage.id : bestEntity.carriageIndex;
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
        if (!hasDividePermission(player, train, serverSplitIndex)) {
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
        if (!hasCarriagePermission(player, train, aimed.carriageIndex())) {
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
        if (!player.alive() || player.spectator() || !player.holdingWrench() || !player.mayBuild()) {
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
