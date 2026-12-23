package cn.kycraft.kuayue.driving;

import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;

import net.minecraft.client.renderer.MultiBufferSource;
import net.neoforged.api.distmarker.*;

final class EquipmentMovement implements MovementBehaviour {
    @Override
    public boolean disableBlockEntityRendering() {
        return true;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void renderInContraption(
            MovementContext context,
            VirtualRenderWorld world,
            ContraptionMatrices matrices,
            MultiBufferSource buffers) {
        if (context.state.getBlock() instanceof AirMachineBlock) return;
        cn.kycraft.kuayue.driving.client.EquipmentRenderer.moving(context, matrices, buffers);
    }
}
