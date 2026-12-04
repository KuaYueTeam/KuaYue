package cn.kycraft.kuayue.signage.contraption;

import cn.kycraft.kuayue.signage.client.renderer.SignageContraptionRenderer;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import net.minecraft.client.renderer.MultiBufferSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * Create {@link MovementBehaviour} ensuring laquered boards, carriage type signs,
 * speed signs, and carriage numbers render reliably on assembled train contraptions.
 */
public final class SignageMovementBehaviour implements MovementBehaviour {

    @Override
    public boolean mustTickWhileDisabled() {
        return false;
    }

    @Override
    public boolean disableBlockEntityRendering() {
        return true;
    }

    @Override
    @OnlyIn(Dist.CLIENT)
    public void renderInContraption(
            MovementContext context,
            VirtualRenderWorld renderWorld,
            ContraptionMatrices matrices,
            MultiBufferSource buffer
    ) {
        SignageContraptionRenderer.renderInContraption(context, renderWorld, matrices, buffer);
    }
}
