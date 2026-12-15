package cn.kycraft.kuayue.parts.core.panel.proxy;

import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;

/** Proxy-rendered train panel block that acts as a climbable ladder. */
public class TrainPanelProxyLadderBlock extends TrainPanelProxyBlock {
    public TrainPanelProxyLadderBlock(Properties properties, MultiCellFootprint footprint) {
        super(properties, footprint);
    }

    @Override
    public boolean isLadder(BlockState state, LevelReader level, BlockPos pos, LivingEntity entity) {
        return true;
    }
}
