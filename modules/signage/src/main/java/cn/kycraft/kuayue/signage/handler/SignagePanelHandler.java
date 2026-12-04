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
 * Connects {@link TrainPanelBlock} interactions and block entity creation to the signage module
 * for all supported {@link TrainPanelProperties.EditType} modes: LAQUERED, TYPE, SPEED, and NUM.
 */
public final class SignagePanelHandler implements TrainPanelEditableHandler {

    @Nullable
    @Override
    public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof TrainPanelBlock
                && (isBottomPanel(state) || isFloor(state) || isUpperPanel(state))) {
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
        Item sticker = BuiltInRegistries.ITEM.get(SignageRegistries.STICKER_ITEM_ID);

        TrainPanelProperties.EditType currentType = state.getValue(TrainPanelBlock.EDIT_TYPE);
        if (level.getBlockEntity(pos) instanceof EditablePanelBlockEntity existing
                && existing.getEditType() != TrainPanelProperties.EditType.NONE) {
            currentType = existing.getEditType();
        }

        boolean holdingLaqueredBoard = laqueredBoard != Items.AIR && stack.is(laqueredBoard);
        boolean holdingBrush = coloredBrush != Items.AIR && stack.is(coloredBrush);
        boolean holdingSticker = sticker != Items.AIR && stack.is(sticker);

        // 1. Laquered board: laquered_board_item on bottom panel, or brush on existing LAQUERED bottom panel
        if ((holdingLaqueredBoard || (holdingBrush && currentType == TrainPanelProperties.EditType.LAQUERED))
                && isBottomPanel(state)) {
            return openEditor(level, pos, player, state, TrainPanelProperties.EditType.LAQUERED);
        }

        // 2. Carriage type / speed sign: colored brush on bottom panel or floor (or existing SPEED)
        if (holdingBrush || currentType == TrainPanelProperties.EditType.SPEED) {
            if (isBottomPanel(state) && holdingBrush) {
                return openEditor(level, pos, player, state, TrainPanelProperties.EditType.TYPE);
            }
            if (isFloor(state)) {
                return openEditor(level, pos, player, state, TrainPanelProperties.EditType.SPEED);
            }
        }

        // 3. Carriage number sticker: sticker on upper panel
        if (holdingSticker && isUpperPanel(state)) {
            return openEditor(level, pos, player, state, TrainPanelProperties.EditType.NUM);
        }

        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    private static boolean isBottomPanel(BlockState state) {
        if (state.is(SignageTags.BOTTOM_PANEL)) {
            return true;
        }
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.contains("panel_bottom")
                || path.contains("bottom_panel")
                || path.contains("panel_symbol_marshalled");
    }

    private static boolean isFloor(BlockState state) {
        if (state.is(SignageTags.FLOOR)) {
            return true;
        }
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.contains("floor");
    }

    private static boolean isUpperPanel(BlockState state) {
        if (state.is(SignageTags.UPPER_PANEL)) {
            return true;
        }
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.contains("panel_top")
                || path.contains("upper_panel")
                || path.contains("panel_mid");
    }

    private ItemInteractionResult openEditor(
            Level level,
            BlockPos pos,
            Player player,
            BlockState currentState,
            TrainPanelProperties.EditType targetType
    ) {
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        BlockState targetState = currentState.setValue(TrainPanelBlock.EDIT_TYPE, targetType);
        if (currentState.getValue(TrainPanelBlock.EDIT_TYPE) != targetType) {
            level.setBlock(pos, targetState, Block.UPDATE_ALL);
        }
        BlockEntity be = level.getBlockEntity(pos);
        EditablePanelBlockEntity editable;
        if (be instanceof EditablePanelBlockEntity existing) {
            editable = existing;
            editable.setEditType(targetType);
        } else {
            editable = new EditablePanelBlockEntity(pos, targetState);
            editable.setEditType(targetType);
            level.setBlockEntity(editable);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            final EditablePanelBlockEntity menuHost = editable;
            serverPlayer.openMenu(menuHost, buf -> {
                buf.writeBlockPos(pos);
                if (targetType == TrainPanelProperties.EditType.SPEED || targetType == TrainPanelProperties.EditType.NUM) {
                    buf.writeUtf(targetType.getSerializedName());
                }
                buf.writeNbt(menuHost.getPanelData());
            });
        }
        return ItemInteractionResult.CONSUME;
    }
}
