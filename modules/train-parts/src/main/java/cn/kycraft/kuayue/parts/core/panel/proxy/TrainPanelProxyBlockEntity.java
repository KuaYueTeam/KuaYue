package cn.kycraft.kuayue.parts.core.panel.proxy;

import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlockFactories;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelProxy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** KuaYue-owned proxy-model BE for TrainPanel-compatible block behavior. */
public final class TrainPanelProxyBlockEntity extends ProxyModelBlockEntity {
    public TrainPanelProxyBlockEntity(
            BlockEntityType<?> type,
            BlockPos pos,
            BlockState state,
            ProxyModelBlockFactories.ModelSettings settings
    ) {
        super(
                type,
                pos,
                state,
                settings.selection(),
                settings.yawOffset(),
                settings.facingYaw(),
                settings.lightingMode()
        );
    }

    public ProxyComposition<TrainPanelProxyBlockEntity, ProxyModelInput, Void, Void, Void>
    createComposition() {
        if (getBlockState().getBlock() instanceof TrainPanelClipHost) {
            return PanelBooleanClipProxy.create(this, BlockStateProperties.OPEN, "open", "train_door_model");
        }
        if (getBlockState().getBlock() instanceof TrainPanelProxyBlock block) {
            return block.createProxyComposition(this);
        }
        return ProxyModelProxy.defaultComposition(this);
    }
}
