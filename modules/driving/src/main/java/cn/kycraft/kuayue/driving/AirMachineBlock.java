package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class AirMachineBlock extends EquipmentBlock {
    public AirMachineBlock(DeviceContainerReg layout) {
        super(Properties.of().strength(3).sound(SoundType.METAL).noOcclusion(), layout);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MonitorEquipmentBlockEntity(pos, state);
    }
}
