package cn.kycraft.kuayue.coupling.attachment;

import static cn.kycraft.kuayue.coupling.attachment.EndFittingBlock.*;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Sides are relative to FACING, so rotating a carriage never exchanges the two physical devices.
 */
public final class FittingEntity extends BlockEntity
        implements cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.Attachment {
    private EndPort first;
    private EndPort second;

    public FittingEntity(BlockPos pos, BlockState state) {
        super(EndFittings.ENTITY.get(), pos, state);
    }

    public EndPort port(Direction outward) {
        var front = getBlockState().getValue(FACING);
        return outward == front ? first : outward == front.getOpposite() ? second : null;
    }

    public void install(Direction outward, EndPort port, boolean connect) {
        if (port(outward) != null
                || !accepts(getBlockState(), port.line())
                || first == null
                        && !port.line().equals(((EndFittingBlock) getBlockState().getBlock()).line))
            throw new IllegalArgumentException("安装位冲突");
        if (first == null) first = port;
        else {
            if (outward != getBlockState().getValue(FACING).getOpposite())
                throw new IllegalArgumentException("连接器必须相向安装");
            second = port;
            if (connect && !first.coupled(second)) {
                first.detach();
                first.toggle(second);
            }
        }
        refresh(outward, false);
    }

    /** Clears dangling mate/cable state when a port is no longer coupled to the opposite side. */
    static boolean cleanOrphan(EndPort port, EndPort other, Runnable refundCable) {
        if (port == null || port.coupled(other)) return false;
        boolean hadMate = port.mate() != null;
        int cables = port.drainRefundableCables();
        for (int i = 0; i < cables; i++) refundCable.run();
        if (hadMate) port.detach();
        return hadMate || cables > 0;
    }

    public EndPort take(Direction outward, boolean moving) {
        var removed = port(outward);
        if (removed == null) return null;
        if (!moving) {
            if (first.coupled(second))
                EndFittingBlock.dropCable(level, worldPosition, first, second);
            else EndFittingBlock.dropCable(level, worldPosition, removed);
        }
        boolean flip = removed == first;
        if (flip) first = second;
        second = null;
        if (first == null) level.removeBlock(worldPosition, moving);
        else {
            first.detach();
            if (!first.line().equals(((EndFittingBlock) getBlockState().getBlock()).line)) {
                // Removing the first half can change the host block. Transfer the surviving
                // port before onRemove runs so it is neither duplicated nor converted.
                var survivor = first;
                first = null;
                var state =
                        of(survivor.line())
                                .defaultBlockState()
                                .setValue(FACING, outward.getOpposite());
                level.setBlock(worldPosition, state, 3);
                if (level.getBlockEntity(worldPosition) instanceof FittingEntity next)
                    next.install(outward.getOpposite(), survivor, false);
            } else refresh(null, flip);
            if (moving && level != null && !level.isClientSide)
                level.scheduleTick(worldPosition, level.getBlockState(worldPosition).getBlock(), 1);
        }
        return removed;
    }

    void portsChanged() {
        refresh(null, false);
    }

    private void refresh(Direction installed, boolean flip) {
        var facing = getBlockState().getValue(FACING);
        if (flip) facing = facing.getOpposite();
        else if (second == null && installed != null) facing = installed;
        var state =
                getBlockState()
                        .setValue(FACING, facing)
                        .setValue(DUAL, second != null)
                        .setValue(LINKED, first.coupled(second))
                        .setValue(OPEN, first.exposed())
                        .setValue(OTHER_OPEN, second == null || second.exposed());
        setChanged();
        level.setBlock(worldPosition, state, 3);
        level.sendBlockUpdated(worldPosition, state, state, 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (first != null) tag.put("Port", first.save());
        if (second != null) tag.put("OtherPort", second.save());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        first = EndPort.read(tag.getCompound("Port"));
        second = EndPort.read(tag.getCompound("OtherPort"));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }
}
