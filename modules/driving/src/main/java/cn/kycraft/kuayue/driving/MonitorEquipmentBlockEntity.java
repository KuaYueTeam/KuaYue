package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.content.equipment.DeviceContainerBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public final class MonitorEquipmentBlockEntity extends DeviceContainerBlockEntity<DeviceInventory>
        implements DeviceContainerEntity {
    public static final String DATA = "MonitorEquipment";

    public MonitorEquipmentBlockEntity(BlockPos pos, BlockState state) {
        super(
                MonitorModule.BLOCK_ENTITY.get(),
                pos,
                state,
                ((DeviceContainer) state.getBlock()).inventory());
    }
}
