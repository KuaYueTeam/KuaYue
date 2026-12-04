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
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * SmartBlockEntity attached to editable {@link TrainPanelBlock} surfaces.
 * Persists {@code edit_type} inside its own NBT (since {@code TrainPanelBlock.EDIT_TYPE} is an
 * {@code UnModeledBlockProperty} stripped by KasugaLib's {@code MixinNbtUtils} during
 * {@code NbtUtils.readBlockState} on chunk reload and Create contraption assembly/disassembly).
 */
public class EditablePanelBlockEntity extends SmartBlockEntity implements MenuProvider, ClipboardCloneable {

    public static final String TAG_EDIT_TYPE = "edit_type";
    public static final String TAG_DATA = "data";

    private TrainPanelProperties.EditType editType;
    private CompoundTag panelData;

    public EditablePanelBlockEntity(BlockPos pos, BlockState state) {
        super(SignageRegistries.EDITABLE_PANEL_BE.getEntry(), pos, state);
        this.editType = getStateEditType(state);
        this.panelData = createDefaultData(this.editType, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
    }

    private static TrainPanelProperties.EditType getStateEditType(BlockState state) {
        if (state != null && state.hasProperty(TrainPanelBlock.EDIT_TYPE)) {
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
        if (this.editType != null && this.editType != TrainPanelProperties.EditType.NONE) {
            return this.editType;
        }
        return getStateEditType(getBlockState());
    }

    public void setEditType(TrainPanelProperties.EditType targetType) {
        TrainPanelProperties.EditType resolved = targetType == null ? TrainPanelProperties.EditType.NONE : targetType;
        if (this.editType != resolved) {
            this.editType = resolved;
            this.panelData = createDefaultData(resolved, getBlockState());
            notifyUpdate();
        }
    }

    public CompoundTag getPanelData() {
        return panelData.copy();
    }

    public void setPanelData(CompoundTag data) {
        this.panelData = data == null ? new CompoundTag() : data.copy();
        notifyUpdate();
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        TrainPanelProperties.EditType activeType = getEditType();
        tag.putString(TAG_EDIT_TYPE, activeType.getSerializedName());
        tag.put(TAG_DATA, panelData.copy());
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (tag.contains(TAG_EDIT_TYPE, CompoundTag.TAG_STRING)) {
            this.editType = TrainPanelProperties.EditType.fromString(tag.getString(TAG_EDIT_TYPE));
        } else {
            this.editType = getStateEditType(getBlockState());
        }
        if (tag.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) {
            this.panelData = tag.getCompound(TAG_DATA).copy();
        } else {
            this.panelData = createDefaultData(this.editType, getBlockState());
        }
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
        tag.putString(TAG_EDIT_TYPE, type.name());
        tag.put(TAG_DATA, this.panelData.copy());
        return true;
    }

    @Override
    public boolean readFromClipboard(HolderLookup.Provider registries, CompoundTag tag, Player player, Direction side, boolean simulate) {
        TrainPanelProperties.EditType currentType = getEditType();
        if (currentType == TrainPanelProperties.EditType.NONE) {
            return false;
        }
        if (!tag.contains(TAG_EDIT_TYPE, CompoundTag.TAG_STRING)
                || !currentType.name().equals(tag.getString(TAG_EDIT_TYPE))) {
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
