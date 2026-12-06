package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.init.OverheadLineFactoies;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

public final class OverheadModelBlockEntity extends BlockEntity {
    private static final String ADJUSTMENT_KEY = "ModelAdjustment";

    private OverheadModelPose.Adjustment modelAdjustment = OverheadModelPose.Adjustment.IDENTITY;
    private Runnable releaseClientModel;

    public OverheadModelBlockEntity(BlockPos pos, BlockState state) {
        super(OverheadLineFactoies.MODEL_ENTITY.getEntry(), pos, state);
    }

    public OverheadModelPose.Adjustment modelAdjustment() {
        return modelAdjustment;
    }

    public void setModelAdjustment(OverheadModelPose.Adjustment adjustment) {
        Objects.requireNonNull(adjustment, "adjustment");
        if ((level != null && level.isClientSide) || adjustment.equals(modelAdjustment)) return;
        modelAdjustment = adjustment;
        setChanged();
        if (level != null) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void setLevel(Level next) {
        if (level != next) releaseModel();
        super.setLevel(next);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        modelAdjustment = OverheadModelPose.Adjustment.IDENTITY;
        if (tag.contains(ADJUSTMENT_KEY, Tag.TAG_COMPOUND)) {
            CompoundTag value = tag.getCompound(ADJUSTMENT_KEY);
            try {
                modelAdjustment = new OverheadModelPose.Adjustment(
                        new Vec3(value.getDouble("X"), value.getDouble("Y"), value.getDouble("Z")),
                        value.getFloat("Yaw"),
                        new Vec3(value.getDouble("ScaleX"), value.getDouble("ScaleY"), value.getDouble("ScaleZ")));
            } catch (IllegalArgumentException ignored) {
                modelAdjustment = OverheadModelPose.Adjustment.IDENTITY;
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        CompoundTag value = new CompoundTag();
        Vec3 translation = modelAdjustment.translation();
        Vec3 scale = modelAdjustment.scale();
        value.putDouble("X", translation.x);
        value.putDouble("Y", translation.y);
        value.putDouble("Z", translation.z);
        value.putFloat("Yaw", modelAdjustment.yawDegrees());
        value.putDouble("ScaleX", scale.x);
        value.putDouble("ScaleY", scale.y);
        value.putDouble("ScaleZ", scale.z);
        tag.put(ADJUSTMENT_KEY, value);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public void onClientModelRelease(Runnable callback) {
        releaseClientModel = callback;
    }

    private void releaseModel() {
        Runnable release = releaseClientModel;
        releaseClientModel = null;
        if (release != null) release.run();
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        releaseModel();
    }

    @Override
    public void onChunkUnloaded() {
        releaseModel();
        super.onChunkUnloaded();
    }
}
