package cn.kycraft.kuayue.signage.menu;

import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Container menu for editing carriage type signage.
 */
public class CarriageTypeSignMenu extends AbstractContainerMenu {

    private final BlockPos blockPos;
    private final long expectedRevision;
    private final CompoundTag initialData;

    public CarriageTypeSignMenu(int containerId, Inventory playerInventory, BlockPos blockPos, long expectedRevision, CompoundTag initialData) {
        super(SignageRegistries.CARRIAGE_TYPE_MENU.getEntry(), containerId);
        this.blockPos = blockPos;
        this.expectedRevision = expectedRevision;
        this.initialData = initialData == null ? CarriageTypeSignData.createDefault().toTag() : initialData.copy();
    }

    public CarriageTypeSignMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        super(SignageRegistries.CARRIAGE_TYPE_MENU.getEntry(), containerId);
        this.blockPos = extraData.readBlockPos();
        this.expectedRevision = extraData.readVarLong();
        CompoundTag received = extraData.readNbt();
        this.initialData = received != null ? received : CarriageTypeSignData.createDefault().toTag();
    }

    public BlockPos getBlockPos() {
        return blockPos;
    }

    public long getExpectedRevision() {
        return expectedRevision;
    }

    public CarriageTypeSignData getInitialData() {
        return CarriageTypeSignData.fromTag(initialData);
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
