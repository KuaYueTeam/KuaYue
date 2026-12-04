package cn.kycraft.kuayue.signage.menu;

import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Container menu bridging server-side {@link EditablePanelBlockEntity} and the client
 * laquered board editor screen.
 */
public class LaqueredBoardMenu extends AbstractContainerMenu {

    private final BlockPos blockPos;
    @Nullable
    private final EditablePanelBlockEntity blockEntity;
    private final CompoundTag initialData;

    public LaqueredBoardMenu(int containerId, Inventory playerInventory, EditablePanelBlockEntity blockEntity) {
        super(SignageRegistries.LAQUERED_BOARD_MENU.getEntry(), containerId);
        this.blockPos = blockEntity.getBlockPos();
        this.blockEntity = blockEntity;
        this.initialData = blockEntity.getPanelData();
    }

    public LaqueredBoardMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        super(SignageRegistries.LAQUERED_BOARD_MENU.getEntry(), containerId);
        this.blockPos = extraData.readBlockPos();
        CompoundTag received = extraData.readNbt();
        Level level = playerInventory.player.level();
        BlockEntity be = level.getBlockEntity(this.blockPos);
        this.blockEntity = be instanceof EditablePanelBlockEntity editable ? editable : null;
        if (received != null) {
            this.initialData = received;
        } else if (this.blockEntity != null) {
            this.initialData = this.blockEntity.getPanelData();
        } else {
            this.initialData = LaqueredBoardData.createDefault().toTag();
        }
    }

    public BlockPos getBlockPos() {
        return blockPos;
    }

    @Nullable
    public EditablePanelBlockEntity getBlockEntity() {
        return blockEntity;
    }

    public LaqueredBoardData getInitialBoardData() {
        return LaqueredBoardData.fromTag(initialData);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(
                blockPos.getX() + 0.5,
                blockPos.getY() + 0.5,
                blockPos.getZ() + 0.5
        ) <= 64.0;
    }
}
