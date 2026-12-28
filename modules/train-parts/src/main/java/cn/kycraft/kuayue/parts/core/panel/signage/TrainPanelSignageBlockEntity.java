package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.spi.signage.SignageDocument;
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

import java.util.List;

import static cn.kycraft.kuayue.parts.core.panel.signage.PanelSignage.TAG_DATA;
import static cn.kycraft.kuayue.parts.core.panel.signage.PanelSignage.TAG_SIGNAGE_TYPE;

/** Non-ticking host for ordinary editable panels. Create's clipboard requires a SmartBlockEntity. */
public final class TrainPanelSignageBlockEntity extends SmartBlockEntity implements PanelSignage.Holder, ClipboardCloneable {
    private final PanelSignage signage = new PanelSignage(this);

    public TrainPanelSignageBlockEntity(BlockPos pos, BlockState state) {
        super(TrainPanelSignageRegistries.EDITABLE_PANEL_BE.getEntry(), pos, state);
    }

    @Override
    public PanelSignage signage() {
        return signage;
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        signage.save(tag);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        signage.load(tag);
    }

    @Override
    public String getClipboardKey() {
        SignageDocument document = signage.snapshot().document();
        return "kuayue_editable_panel_" + (document == null ? "none" : document.typeId().getPath());
    }

    @Override
    public boolean writeToClipboard(HolderLookup.Provider registries, CompoundTag tag, Direction side) {
        SignageDocument document = signage.snapshot().document();
        if (document == null) return false;
        tag.putString(TAG_SIGNAGE_TYPE, document.typeId().toString());
        tag.put(TAG_DATA, document.data());
        return true;
    }

    @Override
    public boolean readFromClipboard(HolderLookup.Provider registries, CompoundTag tag, Player player, Direction side, boolean simulate) {
        if (!tag.contains(TAG_SIGNAGE_TYPE, CompoundTag.TAG_STRING) || !tag.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) {
            return false;
        }
        ResourceLocation type = ResourceLocation.tryParse(tag.getString(TAG_SIGNAGE_TYPE));
        if (type == null || !TrainPanelSignageHost.supportedTypesFor(getBlockState()).contains(type)) return false;
        SignageDocument current = signage.snapshot().document();
        if (current != null && !current.typeId().equals(type)) return false;
        if (!simulate) signage.setDocument(new SignageDocument(type, tag.getCompound(TAG_DATA)));
        return true;
    }
}
