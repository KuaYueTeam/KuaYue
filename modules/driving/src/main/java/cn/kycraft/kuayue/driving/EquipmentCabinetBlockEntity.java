package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.content.equipment.DeviceContainerBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public final class EquipmentCabinetBlockEntity extends DeviceContainerBlockEntity<DeviceInventory>
        implements DeviceContainerEntity {
    public static final int SLOTS = EquipmentCabinetBlock.LAYOUT.capacity();

    public EquipmentCabinetBlockEntity(BlockPos pos, BlockState state) {
        super(
                MonitorModule.CABINET_ENTITY.get(),
                pos,
                state,
                ((DeviceContainer) state.getBlock()).inventory());
    }
}
