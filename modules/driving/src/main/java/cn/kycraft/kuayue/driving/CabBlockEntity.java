package cn.kycraft.kuayue.driving;

import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class CabBlockEntity extends BlockEntity {
    public java.util.UUID deviceId = java.util.UUID.randomUUID();
    public CabState state = new CabState();

    public CabBlockEntity(BlockPos pos, BlockState state) {
        super(CabModule.CAB_ENTITY.get(), pos, state);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID("DeviceId", deviceId);
        tag.put("Cab", CabPersistence.write(state));
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("DeviceId")) deviceId = tag.getUUID("DeviceId");
        state = CabPersistence.read(tag.getCompound("Cab"));
    }
}
