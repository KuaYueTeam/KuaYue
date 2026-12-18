package cn.kycraft.kuayue.interlocking.signal.passing;

import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignalBlock;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import net.minecraft.world.level.block.entity.BlockEntityType;

public class PassingSignalBlock extends ConfiguredSignalBlock<PassingSignalBlockEntity> {
    public PassingSignalBlock(Properties properties) {
        super(properties);
    }

    @Override
    public Class<PassingSignalBlockEntity> getBlockEntityClass() {
        return PassingSignalBlockEntity.class;
    }

    @Override
    public BlockEntityType<PassingSignalBlockEntity> getBlockEntityType() {
        return SignalModule.PASSING_SIGNAL.getBlockEntity().getEntry();
    }
}
