package cn.kycraft.kuayue.interlocking.signal.platform;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignalBlock;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import net.minecraft.world.level.block.entity.BlockEntityType;

public class StationExitBlock extends ConfiguredSignalBlock<StationExitBlockEntity> {
    public StationExitBlock(Properties properties) {
        super(properties);
    }

    @Override
    public Class<StationExitBlockEntity> getBlockEntityClass() {
        return StationExitBlockEntity.class;
    }

    @Override
    public BlockEntityType<StationExitBlockEntity> getBlockEntityType() {
        return SignalModule.STATION_EXIT.getBlockEntity().getEntry();
    }
}
