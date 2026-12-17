package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.spi.signage.HostSnapshot;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import com.simibubi.create.content.equipment.clipboard.ClipboardCloneable;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Host block entity owned by {@code :modules:train-parts} for editable {@link TrainPanelBlock} surfaces.
 * Persists the active {@link SignageDocument} in its own NBT so it survives chunk reload and
 * Create contraption assembly/disassembly (where {@code UnModeledBlockProperty} is stripped).
 */
public class TrainPanelSignageBlockEntity extends SmartBlockEntity implements ClipboardCloneable {

    public static final String TAG_SIGNAGE_TYPE = "signage_type";
    public static final String TAG_EDIT_TYPE = "edit_type";
    public static final String TAG_DATA = "data";

    @Nullable
    private ResourceLocation signageType;
    private CompoundTag signageData = new CompoundTag();
    private long revision;

    public TrainPanelSignageBlockEntity(BlockPos pos, BlockState state) {
        super(TrainPanelSignageRegistries.EDITABLE_PANEL_BE.getEntry(), pos, state);
        this.signageType = editTypeToSignageType(getStateEditType(state));
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
    }

    private static TrainPanelProperties.EditType getStateEditType(@Nullable BlockState state) {
        if (state != null && state.hasProperty(TrainPanelBlock.EDIT_TYPE)) {
            return state.getValue(TrainPanelBlock.EDIT_TYPE);
        }
        return TrainPanelProperties.EditType.NONE;
    }

    @Nullable
    public static ResourceLocation editTypeToSignageType(TrainPanelProperties.EditType editType) {
        if (editType == null) {
            return null;
        }
        return switch (editType) {
            case LAQUERED -> SignageTypes.LAQUERED_BOARD;
            case TYPE -> SignageTypes.CARRIAGE_TYPE;
            case SPEED -> SignageTypes.SPEED_SIGN;
            case NUM -> SignageTypes.CARRIAGE_NUMBER;
            case NONE -> null;
        };
    }

    public static TrainPanelProperties.EditType signageTypeToEditType(@Nullable ResourceLocation typeId) {
        if (typeId == null) {
            return TrainPanelProperties.EditType.NONE;
        }
        if (SignageTypes.LAQUERED_BOARD.equals(typeId)) {
            return TrainPanelProperties.EditType.LAQUERED;
        }
        if (SignageTypes.CARRIAGE_TYPE.equals(typeId)) {
            return TrainPanelProperties.EditType.TYPE;
        }
        if (SignageTypes.SPEED_SIGN.equals(typeId)) {
            return TrainPanelProperties.EditType.SPEED;
        }
        if (SignageTypes.CARRIAGE_NUMBER.equals(typeId)) {
            return TrainPanelProperties.EditType.NUM;
        }
        return TrainPanelProperties.EditType.NONE;
    }

    @Nullable
    public ResourceLocation getSignageType() {
        if (signageType != null) {
            return signageType;
        }
        return editTypeToSignageType(getStateEditType(getBlockState()));
    }

    @Nullable
    public SignageDocument getDocument() {
        ResourceLocation activeType = getSignageType();
        if (activeType == null) {
            return null;
        }
        return new SignageDocument(activeType, signageData);
    }

    public long getRevision() {
        return revision;
    }

    public HostSnapshot readSnapshot() {
        return new HostSnapshot(getDocument(), revision);
    }

    public void setDocument(@Nullable SignageDocument document) {
        if (document == null) {
            this.signageType = null;
            this.signageData = new CompoundTag();
        } else {
            this.signageType = document.typeId();
            this.signageData = document.data();
        }
        this.revision++;
        notifyUpdate();
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        ResourceLocation activeType = getSignageType();
        if (activeType != null) {
            tag.putString(TAG_SIGNAGE_TYPE, activeType.toString());
            tag.putString(TAG_EDIT_TYPE, signageTypeToEditType(activeType).getSerializedName());
        } else {
            tag.putString(TAG_EDIT_TYPE, TrainPanelProperties.EditType.NONE.getSerializedName());
        }
        tag.put(TAG_DATA, signageData.copy());
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (tag.contains(TAG_SIGNAGE_TYPE, CompoundTag.TAG_STRING)) {
            this.signageType = ResourceLocation.tryParse(tag.getString(TAG_SIGNAGE_TYPE));
        } else if (tag.contains(TAG_EDIT_TYPE, CompoundTag.TAG_STRING)) {
            this.signageType = editTypeToSignageType(
                    TrainPanelProperties.EditType.fromString(tag.getString(TAG_EDIT_TYPE))
            );
        } else {
            this.signageType = editTypeToSignageType(getStateEditType(getBlockState()));
        }
        if (tag.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) {
            this.signageData = tag.getCompound(TAG_DATA).copy();
        } else {
            this.signageData = new CompoundTag();
        }
    }

    @Override
    public String getClipboardKey() {
        ResourceLocation activeType = getSignageType();
        return "kuayue_editable_panel_" + (activeType == null ? "none" : activeType.getPath());
    }

    @Override
    public boolean writeToClipboard(HolderLookup.Provider registries, CompoundTag tag, Direction side) {
        ResourceLocation activeType = getSignageType();
        if (activeType == null) {
            return false;
        }
        tag.putString(TAG_SIGNAGE_TYPE, activeType.toString());
        tag.put(TAG_DATA, signageData.copy());
        return true;
    }

    @Override
    public boolean readFromClipboard(HolderLookup.Provider registries, CompoundTag tag, Player player, Direction side, boolean simulate) {
        if (!tag.contains(TAG_SIGNAGE_TYPE, CompoundTag.TAG_STRING) || !tag.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) {
            return false;
        }
        ResourceLocation incomingType = ResourceLocation.tryParse(tag.getString(TAG_SIGNAGE_TYPE));
        if (incomingType == null) {
            return false;
        }
        ResourceLocation activeType = getSignageType();
        if (activeType != null && !activeType.equals(incomingType)) {
            return false;
        }
        if (!simulate) {
            setDocument(new SignageDocument(incomingType, tag.getCompound(TAG_DATA)));
        }
        return true;
    }
}
