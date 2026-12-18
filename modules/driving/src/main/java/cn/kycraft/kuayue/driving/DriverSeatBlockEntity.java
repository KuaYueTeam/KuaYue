package cn.kycraft.kuayue.driving;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class DriverSeatBlockEntity extends BlockEntity {
    public DriverSeatBlockEntity(BlockPos pos, BlockState state) {
        super(CabModule.SEAT_ENTITY.get(), pos, state);
    }
}
