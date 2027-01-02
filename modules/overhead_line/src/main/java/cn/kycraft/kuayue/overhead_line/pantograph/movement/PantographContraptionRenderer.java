package cn.kycraft.kuayue.overhead_line.pantograph.movement;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import net.minecraft.client.renderer.MultiBufferSource;

/**
 * Client-side rendering hook for a train-mounted pantograph. The client package registers an
 * implementation through {@link PantographMovementRendering#setRenderer}. The signature matches
 * Create's {@code MovementBehaviour.renderInContraption} call site (four parameters, no partial
 * tick argument); implementations that need a partial tick can obtain it from the client timer.
 */
public interface PantographContraptionRenderer {
    void renderInContraption(MovementContext context, VirtualRenderWorld renderWorld,
                             ContraptionMatrices matrices, MultiBufferSource buffer);
}
