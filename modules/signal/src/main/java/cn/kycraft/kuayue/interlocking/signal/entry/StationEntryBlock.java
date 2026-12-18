package cn.kycraft.kuayue.interlocking.signal.entry;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignalBlock;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import net.minecraft.world.level.block.entity.BlockEntityType;

public class StationEntryBlock extends ConfiguredSignalBlock<StationEntryBlockEntity> {
    public StationEntryBlock(Properties properties) {
        super(properties);
    }

    @Override
    public Class<StationEntryBlockEntity> getBlockEntityClass() {
        return StationEntryBlockEntity.class;
    }

    @Override
    public BlockEntityType<StationEntryBlockEntity> getBlockEntityType() {
        return SignalModule.STATION_ENTRY.getBlockEntity().getEntry();
    }
}
