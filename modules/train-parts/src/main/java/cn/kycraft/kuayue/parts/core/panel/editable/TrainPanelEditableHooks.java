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

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Registry of {@link TrainPanelEditableHandler} instances consulted by
 * {@link cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock}.
 */
public final class TrainPanelEditableHooks {

    private static final List<TrainPanelEditableHandler> HANDLERS = new CopyOnWriteArrayList<>();

    private TrainPanelEditableHooks() {
    }

    public static void register(TrainPanelEditableHandler handler) {
        Objects.requireNonNull(handler, "handler");
        if (!HANDLERS.contains(handler)) {
            HANDLERS.add(handler);
        }
    }

    public static void unregister(TrainPanelEditableHandler handler) {
        HANDLERS.remove(handler);
    }

    @Nullable
    public static BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        for (TrainPanelEditableHandler handler : HANDLERS) {
            BlockEntity created = handler.createBlockEntity(pos, state);
            if (created != null) {
                return created;
            }
        }
        return null;
    }

    public static ItemInteractionResult handleUseItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit
    ) {
        for (TrainPanelEditableHandler handler : HANDLERS) {
            ItemInteractionResult result = handler.handleUseItemOn(stack, state, level, pos, player, hand, hit);
            if (result != ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
                return result;
            }
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }
}
