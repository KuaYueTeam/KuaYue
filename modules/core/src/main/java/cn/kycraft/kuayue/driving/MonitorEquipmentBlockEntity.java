package cn.kycraft.kuayue.driving;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Stationary storage travels in the contraption's block NBT after assembly. */
public final class MonitorEquipmentBlockEntity extends BlockEntity {
    public java.util.UUID deviceId = java.util.UUID.randomUUID();
    public static final String DATA = "MonitorEquipment";
    private CompoundTag data = new CompoundTag();

    public MonitorEquipmentBlockEntity(BlockPos pos, BlockState state) {
        super(MonitorModule.BLOCK_ENTITY.get(), pos, state);
    }

    public CompoundTag data() {
        return data.copy();
    }

    public void data(CompoundTag value) {
        data = value.copy();
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID("DeviceId", deviceId);
        tag.put(DATA, data.copy());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("DeviceId")) deviceId = tag.getUUID("DeviceId");
        data = tag.getCompound(DATA).copy();
    }
}
