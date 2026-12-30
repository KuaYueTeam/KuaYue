package cn.kycraft.kuayue.driving;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;

/** Moving mounts use the server's write-through inventory, never a client-side block entity. */
final class EquipmentInteraction extends MovingInteractionBehaviour {
    @Override
    public boolean handlePlayerInteraction(
            Player player,
            InteractionHand hand,
            BlockPos localPos,
            AbstractContraptionEntity entity) {
        if (!(entity instanceof CarriageContraptionEntity) || hand != InteractionHand.MAIN_HAND)
            return false;
        if (player instanceof ServerPlayer server && entity.getContraption() != null)
            EquipmentMenu.open(server, localPos, entity.getId());
        return true;
    }
}
