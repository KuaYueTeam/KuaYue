package cn.kycraft.kuayue.parts.core.panel.proxy;

import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyTickers;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Supplies the proxy entity for animated doors that retain an existing panel block class. */
public interface TrainPanelClipHost extends EntityBlock {
    @Override
    default @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return TrainPanelProxyBlockEntityFactories.createEntity(pos, state);
    }

    @Override
    default <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type
    ) {
        return ProxyTickers.forClientBlockEntity(type);
    }
}
