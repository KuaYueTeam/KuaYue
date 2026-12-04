package cn.kycraft.kuayue.parts.core.panel.editable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Extension point implemented by signage/editable-panel modules to attach block entities
 * and item-driven editing triggers to {@link cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock}
 * without introducing a reverse dependency from {@code train-parts} onto {@code signage}.
 */
public interface TrainPanelEditableHandler {

    /**
     * Creates a block entity for a panel whose {@code edit_type} is not {@code NONE}.
     *
     * @return the created block entity, or {@code null} if this handler does not own the state
     */
    @Nullable
    BlockEntity createBlockEntity(BlockPos pos, BlockState state);

    /**
     * Handles right-clicking a panel with an item (for example, applying a laquered board
     * or editing an existing one with a colored brush).
     *
     * @return {@link ItemInteractionResult#PASS_TO_DEFAULT_BLOCK_INTERACTION} when unhandled
     */
    ItemInteractionResult handleUseItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit
    );
}
