package cn.kycraft.kuayue.driving;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Physical item slots, with no equipment-specific type dispatch. */
public final class EquipmentCabinetBlockEntity extends BlockEntity
        implements DeviceContainerEntity {
    public static final int SLOTS = 4;
    private final DeviceInventory devices;

    public EquipmentCabinetBlockEntity(BlockPos pos, BlockState state) {
        super(MonitorModule.CABINET_ENTITY.get(), pos, state);
        devices = ((DeviceContainer) state.getBlock()).inventory();
    }

    public DeviceInventory devices() {
        return devices;
    }

    public void devicesChanged() {
        setChanged();
        if (level != null)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    public void setRemoved() {
        devices().closeRuntimes();
        super.setRemoved();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        devices.write(tag, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        devices.read(tag, registries);
    }
}
