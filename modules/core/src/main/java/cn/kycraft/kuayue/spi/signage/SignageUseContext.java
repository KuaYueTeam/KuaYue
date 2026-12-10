package cn.kycraft.kuayue.spi.signage;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Objects;

/**
 * Context supplied to {@link SignageInteractionHandler#handleUse(SignageUseContext)}.
 */
public record SignageUseContext(
        Level level,
        BlockPos pos,
        BlockState state,
        Player player,
        InteractionHand hand,
        ItemStack stack,
        BlockHitResult hit,
        SignageHost host
) {
    public SignageUseContext {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(hand, "hand");
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(hit, "hit");
        Objects.requireNonNull(host, "host");
    }
}
