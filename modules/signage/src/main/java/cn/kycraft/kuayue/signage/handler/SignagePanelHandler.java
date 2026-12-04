package cn.kycraft.kuayue.signage.handler;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.parts.core.panel.editable.TrainPanelEditableHandler;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import cn.kycraft.kuayue.signage.init.SignageTags;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Connects {@link TrainPanelBlock} interactions and block entity creation to the signage module.
 */
public final class SignagePanelHandler implements TrainPanelEditableHandler {

    @Nullable
    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        if (state.hasProperty(TrainPanelBlock.EDIT_TYPE)
                && state.getValue(TrainPanelBlock.EDIT_TYPE) != TrainPanelProperties.EditType.NONE) {
            return new EditablePanelBlockEntity(pos, state);
        }
        return null;
    }

    @Override
    public ItemInteractionResult handleUseItemOn(
            ItemStack stack,
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            InteractionHand hand,
            BlockHitResult hit
    ) {
        if (!(state.getBlock() instanceof TrainPanelBlock)
                || !state.hasProperty(TrainPanelBlock.EDIT_TYPE)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }

        Item laqueredBoard = BuiltInRegistries.ITEM.get(SignageRegistries.LAQUERED_BOARD_ITEM_ID);
        Item coloredBrush = BuiltInRegistries.ITEM.get(SignageRegistries.COLORED_BRUSH_ITEM_ID);
        TrainPanelProperties.EditType currentType = state.getValue(TrainPanelBlock.EDIT_TYPE);

        boolean holdingLaqueredBoard = laqueredBoard != Items.AIR && stack.is(laqueredBoard);
        boolean holdingBrushOnLaquered = coloredBrush != Items.AIR
                && stack.is(coloredBrush)
                && currentType == TrainPanelProperties.EditType.LAQUERED;

        if ((holdingLaqueredBoard || holdingBrushOnLaquered) && state.is(SignageTags.BOTTOM_PANEL)) {
            BlockState targetState = state.setValue(TrainPanelBlock.EDIT_TYPE, TrainPanelProperties.EditType.LAQUERED);
            boolean changed = currentType != TrainPanelProperties.EditType.LAQUERED;
            return openLaqueredEditor(level, pos, player, targetState, changed);
        }

        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    private ItemInteractionResult openLaqueredEditor(
            Level level,
            BlockPos pos,
            Player player,
            BlockState targetState,
            boolean changed
    ) {
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        if (changed) {
            level.setBlock(pos, targetState, Block.UPDATE_ALL);
        }
        BlockEntity be = level.getBlockEntity(pos);
        EditablePanelBlockEntity editable;
        if (be instanceof EditablePanelBlockEntity existing) {
            editable = existing;
        } else {
            editable = new EditablePanelBlockEntity(pos, targetState);
            level.setBlockEntity(editable);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            final EditablePanelBlockEntity menuHost = editable;
            serverPlayer.openMenu(menuHost, buf -> {
                buf.writeBlockPos(pos);
                buf.writeNbt(menuHost.getPanelData());
            });
        }
        return ItemInteractionResult.CONSUME;
    }
}
