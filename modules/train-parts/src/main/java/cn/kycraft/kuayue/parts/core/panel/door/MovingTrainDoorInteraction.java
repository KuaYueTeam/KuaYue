package cn.kycraft.kuayue.parts.core.panel.door;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/** Uses Create's native state packet and collider invalidation; the client only acknowledges. */
public final class MovingTrainDoorInteraction extends MovingInteractionBehaviour {
    @Override
    public boolean handlePlayerInteraction(
            Player player,
            InteractionHand hand,
            BlockPos localPos,
            AbstractContraptionEntity entity
    ) {
        Contraption contraption = entity.getContraption();
        if (contraption == null) {
            return false;
        }
        var info = contraption.getBlocks().get(localPos);
        if (info == null || !(info.state().getBlock() instanceof OpenableTrainDoor door)
                || !door.hasDoor()
                || !info.state().hasProperty(door.doorOpenProperty())) {
            return false;
        }
        if (entity.level().isClientSide()) {
            return true;
        }
        Vec3 localHit = raycastLocalHit(player, entity, contraption, localPos, info.state(), door);
        BooleanProperty targetProperty = door.doorOpenPropertyForHit(info.state(), localPos, localHit);
        if (!info.state().hasProperty(targetProperty)) {
            return false;
        }
        return TrainDoorContraptionState.setOpen(
                entity,
                localPos,
                targetProperty,
                !info.state().getValue(targetProperty),
                player
        );
    }

    static @Nullable Vec3 raycastLocalHit(
            @Nullable Player player,
            AbstractContraptionEntity entity,
            Contraption contraption,
            BlockPos localPos,
            BlockState state,
            OpenableTrainDoor door
    ) {
        if (player == null) {
            return null;
        }
        double reach = player.blockInteractionRange() + 2.0;
        Vec3 worldOrigin = player.getEyePosition();
        Vec3 worldTarget = worldOrigin.add(player.getLookAngle().scale(reach));
        return raycastLocalHit(entity, contraption, localPos, state, door, worldOrigin, worldTarget);
    }

    static @Nullable Vec3 raycastLocalHit(
            AbstractContraptionEntity entity,
            Contraption contraption,
            BlockPos localPos,
            BlockState state,
            OpenableTrainDoor door,
            Vec3 worldOrigin,
            Vec3 worldTarget
    ) {
        Vec3 localOrigin = entity.toLocalVector(worldOrigin, 1.0f);
        Vec3 localTarget = entity.toLocalVector(worldTarget, 1.0f);
        VoxelShape shape = door.getContraptionShape(state, contraption.getContraptionWorld(), localPos);
        BlockHitResult hit = shape.clip(localOrigin, localTarget, localPos);
        if (hit != null) {
            return hit.getLocation();
        }
        // Fallback when train movement shifts the block slightly between client click and server receipt:
        // test each component AABB inflated slightly and return the center of the closest leaf.
        Vec3 bestLeafCenter = null;
        double bestDistSqr = Double.POSITIVE_INFINITY;
        for (AABB box : shape.toAabbs()) {
            AABB shifted = box.move(localPos);
            Optional<Vec3> inflatedHit = shifted.inflate(0.25).clip(localOrigin, localTarget);
            if (inflatedHit.isPresent()) {
                double distSqr = localOrigin.distanceToSqr(inflatedHit.get());
                if (distSqr < bestDistSqr) {
                    bestDistSqr = distSqr;
                    bestLeafCenter = shifted.getCenter();
                }
            }
        }
        return bestLeafCenter;
    }
}
