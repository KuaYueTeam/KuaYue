package cn.kycraft.kuayue.signage.menu;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.data.SimpleSignData;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Container menu for editing {@code EditType.SPEED} and {@code EditType.NUM} signage.
 */
public class SimpleSignMenu extends AbstractContainerMenu {

    private final BlockPos blockPos;
    private final TrainPanelProperties.EditType editType;
    private final CompoundTag initialData;

    public SimpleSignMenu(int containerId, Inventory playerInventory, EditablePanelBlockEntity blockEntity) {
        super(SignageRegistries.SIMPLE_SIGN_MENU.getEntry(), containerId);
        this.blockPos = blockEntity.getBlockPos();
        this.editType = blockEntity.getEditType();
        this.initialData = blockEntity.getPanelData();
    }

    public SimpleSignMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        super(SignageRegistries.SIMPLE_SIGN_MENU.getEntry(), containerId);
        this.blockPos = extraData.readBlockPos();
        this.editType = TrainPanelProperties.EditType.fromString(extraData.readUtf());
        CompoundTag received = extraData.readNbt();
        SimpleSignData fallback = editType == TrainPanelProperties.EditType.NUM
                ? SimpleSignData.createDefaultNum()
                : SimpleSignData.createDefaultSpeed();
        this.initialData = received != null ? received : fallback.toTag();
    }

    public BlockPos getBlockPos() {
        return blockPos;
    }

    public TrainPanelProperties.EditType getEditType() {
        return editType;
    }

    public SimpleSignData getInitialData() {
        SimpleSignData fallback = editType == TrainPanelProperties.EditType.NUM
                ? SimpleSignData.createDefaultNum()
                : SimpleSignData.createDefaultSpeed();
        return SimpleSignData.fromTag(initialData, fallback);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(blockPos.getX() + 0.5, blockPos.getY() + 0.5, blockPos.getZ() + 0.5) <= 64.0;
    }
}
