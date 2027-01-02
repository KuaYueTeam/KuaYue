package cn.kycraft.kuayue.overhead_line.pantograph.movement;

import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;

/**
 * Registers the Create movement and interaction behaviours for every {@link PantographBlock}.
 * This is a plain block-class provider (not a per-block data registry entry), so it works for
 * both the statically placed block and the block placed on a contraption.
 */
@Context
public final class PantographMovementModule {
    @PostConstruct
    public void init() {
        MovementBehaviour.REGISTRY.registerProvider(
                block -> block instanceof PantographBlock ? PantographMovementBehaviour.INSTANCE : null);
        MovingInteractionBehaviour.REGISTRY.registerProvider(
                block -> block instanceof PantographBlock ? PantographInteractionBehaviour.INSTANCE : null);
        MovementBehaviour.REGISTRY.invalidate();
        MovingInteractionBehaviour.REGISTRY.invalidate();
    }
}
