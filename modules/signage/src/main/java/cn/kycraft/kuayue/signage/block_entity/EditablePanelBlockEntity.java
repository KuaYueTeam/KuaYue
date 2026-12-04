package cn.kycraft.kuayue.signage.block_entity;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.data.PanelColorPalette;
import cn.kycraft.kuayue.signage.data.SimpleSignData;
import cn.kycraft.kuayue.signage.init.SignageRegistries;
import cn.kycraft.kuayue.signage.menu.CarriageTypeSignMenu;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import cn.kycraft.kuayue.signage.menu.SimpleSignMenu;
import com.simibubi.create.content.equipment.clipboard.ClipboardCloneable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
public class EditablePanelBlockEntity extends BlockEntity implements MenuProvider, ClipboardCloneable {

    private static final String TAG_DATA = "data";

    private CompoundTag panelData;

    public EditablePanelBlockEntity(BlockPos pos, BlockState state) {
        super(SignageRegistries.EDITABLE_PANEL_BE.getEntry(), pos, state);
        this.panelData = createDefaultData(getEditType(state), state);
    }

    private static TrainPanelProperties.EditType getEditType(BlockState state) {
        if (state.hasProperty(TrainPanelBlock.EDIT_TYPE)) {
            return state.getValue(TrainPanelBlock.EDIT_TYPE);
        }
        return TrainPanelProperties.EditType.NONE;
    }

    public static CompoundTag createDefaultData(TrainPanelProperties.EditType editType) {
        return createDefaultData(editType, null);
    }

    public static CompoundTag createDefaultData(TrainPanelProperties.EditType editType, @Nullable BlockState state) {
        return switch (editType) {
            case LAQUERED -> {
                LaqueredBoardData data = LaqueredBoardData.createDefault();
                if (state != null) {
                    data.setColor(PanelColorPalette.resolve(state).color());
                }
                yield data.toTag();
            }
            case TYPE -> {
                CarriageTypeSignData data = CarriageTypeSignData.createDefault();
                if (state != null) {
                    PanelColorPalette.SeriesDefaults defaults = PanelColorPalette.resolve(state);
                    data.setColor(defaults.color());
                    data.setField(3, defaults.modelCode());
                }
                yield data.toTag();
            }
            case SPEED -> SimpleSignData.createDefaultSpeed().toTag();
            case NUM -> SimpleSignData.createDefaultNum().toTag();
            case NONE -> new CompoundTag();
        };
    }

    public static boolean isValidData(TrainPanelProperties.EditType editType, CompoundTag data) {
        return switch (editType) {
            case LAQUERED -> LaqueredBoardData.isValidTag(data);
            case TYPE -> CarriageTypeSignData.isValidTag(data);
            case SPEED, NUM -> SimpleSignData.isValidTag(data);
            case NONE -> false;
        };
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
        return switch (getEditType()) {
            case LAQUERED -> Component.translatable("screen.kuayue.laquered_board.title");
            case TYPE -> Component.translatable("screen.kuayue.carriage_type.title");
            case SPEED -> Component.translatable("screen.kuayue.speed_sign.title");
            case NUM -> Component.translatable("screen.kuayue.carriage_no.title");
            case NONE -> Component.empty();
        };
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        return switch (getEditType()) {
            case LAQUERED -> new LaqueredBoardMenu(containerId, playerInventory, this);
            case TYPE -> new CarriageTypeSignMenu(containerId, playerInventory, this);
            case SPEED, NUM -> new SimpleSignMenu(containerId, playerInventory, this);
            case NONE -> null;
        };
    }

    @Override
    public String getClipboardKey() {
        return "edit_panel";
    }

    @Override
    public boolean writeToClipboard(HolderLookup.Provider registries, CompoundTag tag, Direction side) {
        TrainPanelProperties.EditType type = getEditType();
        if (type == TrainPanelProperties.EditType.NONE) {
            return false;
        }
        tag.putString("edit_type", type.name());
        tag.put(TAG_DATA, this.panelData.copy());
        return true;
    }

    @Override
    public boolean readFromClipboard(HolderLookup.Provider registries, CompoundTag tag, Player player, Direction side, boolean simulate) {
        TrainPanelProperties.EditType currentType = getEditType();
        if (currentType == TrainPanelProperties.EditType.NONE) {
            return false;
        }
        if (!tag.contains("edit_type", CompoundTag.TAG_STRING)
                || !currentType.name().equals(tag.getString("edit_type"))) {
            return false;
        }
        if (!tag.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) {
            return false;
        }
        CompoundTag incoming = tag.getCompound(TAG_DATA);
        if (!isValidData(currentType, incoming)) {
            return false;
        }
        if (!simulate) {
            setPanelData(incoming);
        }
        return true;
    }
}
