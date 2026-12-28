package cn.kycraft.kuayue.parts.core.panel.proxy;

import cn.kycraft.kuayue.parts.core.panel.signage.PanelSignage;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlockFactories;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelProxy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** KuaYue-owned proxy-model BE for TrainPanel-compatible block behavior. */
public final class TrainPanelProxyBlockEntity extends ProxyModelBlockEntity implements PanelSignage.Holder {
    private final PanelSignage signage = new PanelSignage(this);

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

    @Override
    public PanelSignage signage() {
        return signage;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        signage.save(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        signage.load(tag);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        signage.save(tag);
        return tag;
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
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
