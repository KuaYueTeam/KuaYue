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
    private HangerAdjustment hangerAdjustment = HangerAdjustment.IDENTITY;
    private OverheadSupportAdjustments supportAdjustments = OverheadSupportAdjustments.ZERO;
    private long hangerCommitRevision;

    private Runnable releaseClientModel;
    private static java.util.function.BiConsumer<Level, BlockPos> hangerCommitListener = (level, pos) -> {};

    /** Installed on the client without linking common block entity code to the render classes. */
    public static void onHangerCommit(java.util.function.BiConsumer<Level, BlockPos> listener) {
        hangerCommitListener = Objects.requireNonNull(listener);
    }

    /** Replace root and bone parameters together before publishing a single final block update. */
    public void applyHangerEdit(OverheadModelPose.Adjustment root, HangerAdjustment edit,
                                BlockState previousState) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(edit, "edit");
        Objects.requireNonNull(previousState, "previousState");
        if (level != null && level.isClientSide) return;
        boolean changed = !root.equals(modelAdjustment) || !edit.equals(hangerAdjustment)
                || !previousState.equals(getBlockState());
        modelAdjustment = root;
        hangerAdjustment = edit;
        if (!changed) return;
        hangerCommitRevision = Math.max(1, hangerCommitRevision + 1);
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, previousState, getBlockState(), Block.UPDATE_ALL);
            level.updateNeighborsAt(worldPosition, getBlockState().getBlock());
            if (!previousState.equals(getBlockState())) {
                previousState.updateIndirectNeighbourShapes(level, worldPosition, Block.UPDATE_CLIENTS, 512);
                getBlockState().updateNeighbourShapes(level, worldPosition, Block.UPDATE_CLIENTS, 512);
                getBlockState().updateIndirectNeighbourShapes(level, worldPosition, Block.UPDATE_CLIENTS, 512);
            }
        }
    }

    /** Primary (for C/C2: left) hanger adjustment. */
    public OverheadSupportAdjustment supportAdjustment() { return supportAdjustments.arm(0); }

    /** Both hanger adjustments; single-arm supports keep arm 1 at ZERO. */
    public OverheadSupportAdjustments supportAdjustments() { return supportAdjustments; }

    /** Monotonic revision of model/hanger/support adjustments for stale editor submissions. */
    public long supportRevision() { return hangerCommitRevision; }

    public void applySupportAdjustment(OverheadSupportAdjustment adjustment) {
        var type = OverheadSupportType.find(getBlockState());
        if (type == null || !type.accepts(type.blockId(), adjustment))
            throw new IllegalArgumentException("Invalid support adjustment");
        applySupportAdjustments(type.isComposite()
                ? supportAdjustments.withArm(0, adjustment)
                : new OverheadSupportAdjustments(adjustment, OverheadSupportAdjustment.ZERO));
    }

    public void applySupportAdjustments(OverheadSupportAdjustments adjustment) {
        var type = OverheadSupportType.find(getBlockState());
        if (type == null || !type.accepts(type.blockId(), adjustment))
            throw new IllegalArgumentException("Invalid support adjustment");
        var normalized = type.isComposite() ? adjustment
                : new OverheadSupportAdjustments(adjustment.arm0(), OverheadSupportAdjustment.ZERO);
        if (level != null && level.isClientSide || normalized.equals(supportAdjustments)) return;
        supportAdjustments = normalized;
        hangerCommitRevision = Math.max(1, hangerCommitRevision + 1);
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    public HangerAdjustment hangerAdjustment() { return hangerAdjustment; }

    /** Includes the editor's vertical displacement in the same root used by meshes and anchors. */
    public OverheadModelPose.Adjustment effectiveModelAdjustment() {
        return new OverheadModelPose.Adjustment(modelAdjustment.translation().add(0, hangerAdjustment.lift(), 0),
                modelAdjustment.yawDegrees(), modelAdjustment.scale());
    }

    public void setHangerAdjustment(HangerAdjustment adjustment) {
        Objects.requireNonNull(adjustment, "adjustment");
        if ((level != null && level.isClientSide) || adjustment.equals(hangerAdjustment)) return;
        hangerAdjustment = adjustment;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    final EndWeight weight;
    public EndWeight weight() { return weight; }
    long lastWeightAction = Long.MIN_VALUE;
    java.util.UUID lastWeightPlayer;

    public OverheadModelBlockEntity(BlockPos pos, BlockState state) {
        super(OverheadLineFactoies.MODEL_ENTITY.getEntry(), pos, state);
        weight = state.getBlock() instanceof cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock support
                && EndWeight.MODEL.equals(support.model().getPath()) ? new EndWeight() : null;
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
        if (weight != null && next != null && next.isClientSide) WeightCell.publish(this, false);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        var oldSupport = supportAdjustments;
        var oldRoot = modelAdjustment;
        var oldEdit = hangerAdjustment;
        long oldCommit = hangerCommitRevision;
        super.loadAdditional(tag, registries);
        if (weight != null) weight.load(tag);
        supportAdjustments = OverheadSupportAdjustments.loadFrom(tag, OverheadSupportType.find(getBlockState()));
        hangerCommitRevision = Math.max(0, tag.getLong("HangerCommitRevision"));
        modelAdjustment = OverheadModelPose.Adjustment.IDENTITY;
        hangerAdjustment = tag.contains("HangerAdjustment", Tag.TAG_COMPOUND)
                ? HangerAdjustment.load(tag.getCompound("HangerAdjustment")) : HangerAdjustment.IDENTITY;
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
        if (weight != null && level != null && level.isClientSide) WeightCell.publish(this, false);
        if (level != null && level.isClientSide
                && (oldCommit != hangerCommitRevision || !oldRoot.equals(modelAdjustment)
                || !oldEdit.equals(hangerAdjustment) || !oldSupport.equals(supportAdjustments))) {
            hangerCommitListener.accept(level, worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (weight != null) weight.save(tag, false);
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
        supportAdjustments.saveInto(tag, OverheadSupportType.find(getBlockState()));
        tag.put("HangerAdjustment", hangerAdjustment.save());
        tag.putLong("HangerCommitRevision", hangerCommitRevision);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = saveWithoutMetadata(registries);
        if (weight != null) weight.save(tag, true);
        return tag;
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
    public void onLoad() {
        super.onLoad();
        if (weight != null) {
            if (level.isClientSide) WeightCell.publish(this, false);
            else EndWeight.watch(this);
        }
    }

    @Override
    public void setRemoved() {
        if (weight != null) EndWeight.forget(this);
        super.setRemoved();
        releaseModel();
    }

    @Override
    public void onChunkUnloaded() {
        if (weight != null) EndWeight.forget(this);
        releaseModel();
        super.onChunkUnloaded();
    }
}
