package cn.kycraft.kuayue.signage.menu;

import cn.kycraft.kuayue.signage.data.SimpleSignData;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * Container menu for editing {@link SignageTypes#SPEED_SIGN} and {@link SignageTypes#CARRIAGE_NUMBER} signage.
 */
public class SimpleSignMenu extends AbstractContainerMenu {

    private final BlockPos blockPos;
    private final long expectedRevision;
    private final ResourceLocation typeId;
    private final CompoundTag initialData;

    public SimpleSignMenu(
            int containerId,
            Inventory playerInventory,
            BlockPos blockPos,
            long expectedRevision,
            ResourceLocation typeId,
            CompoundTag initialData
    ) {
        super(SignageRegistries.SIMPLE_SIGN_MENU.getEntry(), containerId);
        this.blockPos = blockPos;
        this.expectedRevision = expectedRevision;
        this.typeId = typeId;
        SimpleSignData fallback = SignageTypes.CARRIAGE_NUMBER.equals(typeId)
                ? SimpleSignData.createDefaultNum()
                : SimpleSignData.createDefaultSpeed();
        this.initialData = initialData == null ? fallback.toTag() : initialData.copy();
    }

    public SimpleSignMenu(int containerId, Inventory playerInventory, FriendlyByteBuf extraData) {
        super(SignageRegistries.SIMPLE_SIGN_MENU.getEntry(), containerId);
        this.blockPos = extraData.readBlockPos();
        this.expectedRevision = extraData.readVarLong();
        this.typeId = extraData.readResourceLocation();
        CompoundTag received = extraData.readNbt();
        SimpleSignData fallback = SignageTypes.CARRIAGE_NUMBER.equals(typeId)
                ? SimpleSignData.createDefaultNum()
                : SimpleSignData.createDefaultSpeed();
        this.initialData = received != null ? received : fallback.toTag();
    }

    public BlockPos getBlockPos() {
        return blockPos;
    }

    public long getExpectedRevision() {
        return expectedRevision;
    }

    public ResourceLocation getTypeId() {
        return typeId;
    }

    public SimpleSignData getInitialData() {
        SimpleSignData fallback = SignageTypes.CARRIAGE_NUMBER.equals(typeId)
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
