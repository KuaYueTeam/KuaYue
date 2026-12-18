package cn.kycraft.kuayue.interlocking.signal.shunt;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignalBlock;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import net.minecraft.world.level.block.entity.BlockEntityType;

public class ShuntSignalBlock extends ConfiguredSignalBlock<ShuntSignalBlockEntity> {
    public ShuntSignalBlock(Properties properties) {
        super(properties);
    }

    @Override
    public Class<ShuntSignalBlockEntity> getBlockEntityClass() {
        return ShuntSignalBlockEntity.class;
    }

    @Override
    public BlockEntityType<ShuntSignalBlockEntity> getBlockEntityType() {
        return SignalModule.SHUNT_SIGNAL.getBlockEntity().getEntry();
    }
}
