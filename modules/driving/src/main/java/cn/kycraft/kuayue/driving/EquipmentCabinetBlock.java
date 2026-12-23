package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class EquipmentCabinetBlock extends EquipmentBlock {
    public static final DeviceContainerReg LAYOUT = DeviceContainerReg.rack(8);

    public EquipmentCabinetBlock(Properties properties) {
        super(properties, LAYOUT);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EquipmentCabinetBlockEntity(pos, state);
    }
}
