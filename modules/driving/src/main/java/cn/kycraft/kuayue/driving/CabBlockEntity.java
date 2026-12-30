package cn.kycraft.kuayue.driving;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class CabBlockEntity extends BlockEntity implements DeviceContainerEntity {
    public java.util.UUID deviceId = java.util.UUID.randomUUID();
    public CabState state = new CabState();

    public CabBlockEntity(BlockPos pos, BlockState state) {
        super(CabModule.CAB_ENTITY.get(), pos, state);
    }

    public DeviceInventory devices() {
        return state.devices;
    }

    public java.util.UUID controlIdentity() {
        return deviceId;
    }

    public void controlIdentity(java.util.UUID id) {
        if (id != null) deviceId = id;
    }

    public CompoundTag controlData() {
        return CabPersistence.write(state, level.registryAccess());
    }

    public void controlData(CompoundTag tag) {
        readState(tag, level.registryAccess());
    }

    private void readState(CompoundTag tag, HolderLookup.Provider registries) {
        var next = CabPersistence.read(tag);
        state.devices.read(tag, registries);
        state.power = next.power;
        state.direction = next.direction;
        state.brakeI = next.brakeI;
        state.brakeD = next.brakeD;
        state.engaged = next.engaged;
        state.key = next.key;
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
    public void onChunkUnloaded() {
        devices().closeRuntimes();
        super.onChunkUnloaded();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = saveWithoutMetadata(registries);
        if (tag.contains("Cab", Tag.TAG_COMPOUND)) {
            var cab = tag.getCompound("Cab");
            for (var raw : cab.getList(DeviceInventory.KEY, Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) raw;
                if (row.contains("Item", Tag.TAG_COMPOUND)) {
                    stripRadioSession(row.getCompound("Item"));
                }
            }
            for (var raw : cab.getList("Unmounted", Tag.TAG_COMPOUND)) {
                stripRadioSession((CompoundTag) raw);
            }
        }
        return tag;
    }

    private static void stripRadioSession(CompoundTag itemTag) {
        if (!itemTag.contains("components", Tag.TAG_COMPOUND)) return;
        var components = itemTag.getCompound("components");
        if (!components.contains("minecraft:custom_data", Tag.TAG_COMPOUND)) return;
        var customData = components.getCompound("minecraft:custom_data");
        if (!customData.contains("State", Tag.TAG_COMPOUND)) return;
        customData.getCompound("State").remove("RadioSession");
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID("DeviceId", deviceId);
        tag.put("Cab", CabPersistence.write(state, registries));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("DeviceId")) deviceId = tag.getUUID("DeviceId");
        readState(tag.getCompound("Cab"), registries);
    }
}
