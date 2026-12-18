package cn.kycraft.kuayue.parts.core.panel.registration;

import cn.kycraft.kuayue.parts.core.panel.PanelShapeBindings;
import cn.kycraft.kuayue.parts.core.panel.SlabBlock;
import cn.kycraft.kuayue.parts.core.panel.SlabBlockItem;
import cn.kycraft.kuayue.parts.core.factory.KuaYueBlockReg;
import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block.BlockRegConfigurations;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemRegConfigurations;
import net.minecraft.world.flag.FeatureFlag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Function;

public class SlabReg<T extends SlabBlock> extends Reg<SlabReg<T>, Block> implements BlockRegConfigurations<SlabReg<T>>, ItemRegConfigurations<SlabReg<T>> {
    private final BlockReg<T> blockReg;
    private final ItemReg<SlabBlockItem> itemReg;

    public SlabReg(String name, Function<BlockBehaviour.Properties, T> blockSupplier) {
        this.blockReg = BlockReg.of(name, blockSupplier).setParent(this);
        this.itemReg = ItemReg.of(name, (i)->new SlabBlockItem(blockReg.getEntry(), i)).setParent(this);
    }

    public SlabReg(
            String name,
            JsonObject params,
            Function<BlockBehaviour.Properties, T> blockSupplier
    ) {
        Function<BlockBehaviour.Properties, T> configured = properties -> {
            T block = blockSupplier.apply(properties);
            block.configureMultiCell(MultiCellFootprint.parse(params));
            PanelShapeBindings.install(block, params);
            return block;
        };
        BlockReg<T> registration = params != null && params.has("shape_bindings")
                ? KuaYueBlockReg.of(name, configured)
                : BlockReg.of(name, configured);
        this.blockReg = registration.setParent(this);
        this.itemReg = ItemReg.of(name, (i)->new SlabBlockItem(blockReg.getEntry(), i)).setParent(this);
    }

    @Override
    public SlabReg<T> requiredFeatures(FeatureFlag[] requiredFeatures) {
        return BlockRegConfigurations.super.requiredFeatures(requiredFeatures);
    }

    @Override
    public SlabBlock getEntry() {
        return null;
    }

    public ItemReg<SlabBlockItem> getItem() {
        return itemReg;
    }
}
