package cn.kycraft.kuayue.signage.block_entity;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Block entity attached to {@link TrainPanelBlock} when its {@code edit_type} is non-{@code NONE}.
 * Stores the panel's signage NBT payload and opens the corresponding edit menu.
 */
public class EditablePanelBlockEntity extends BlockEntity implements MenuProvider {

    private static final String TAG_DATA = "data";

    private CompoundTag panelData;

    public EditablePanelBlockEntity(BlockPos pos, BlockState state) {
        super(SignageRegistries.EDITABLE_PANEL_BE.getEntry(), pos, state);
        this.panelData = createDefaultData(getEditType(state));
    }

    private static TrainPanelProperties.EditType getEditType(BlockState state) {
        if (state.hasProperty(TrainPanelBlock.EDIT_TYPE)) {
            return state.getValue(TrainPanelBlock.EDIT_TYPE);
        }
        return TrainPanelProperties.EditType.NONE;
    }

    private static CompoundTag createDefaultData(TrainPanelProperties.EditType editType) {
        if (editType == TrainPanelProperties.EditType.LAQUERED) {
            return LaqueredBoardData.createDefault().toTag();
        }
        return new CompoundTag();
    }

    public TrainPanelProperties.EditType getEditType() {
        return getEditType(getBlockState());
    }

    public CompoundTag getPanelData() {
        return panelData.copy();
    }

    public void setPanelData(CompoundTag data) {
        this.panelData = data == null ? new CompoundTag() : data.copy();
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put(TAG_DATA, panelData.copy());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) {
            this.panelData = tag.getCompound(TAG_DATA).copy();
        } else {
            this.panelData = createDefaultData(getEditType());
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.put(TAG_DATA, panelData.copy());
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("screen.kuayue.laquered_board.title");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        if (getEditType() == TrainPanelProperties.EditType.LAQUERED) {
            return new LaqueredBoardMenu(containerId, playerInventory, this);
        }
        return null;
    }
}
