package cn.kycraft.kuayue.parts.core.panel.registration;

import cn.kycraft.kuayue.parts.core.panel.PanelBlockItem;
import cn.kycraft.kuayue.parts.core.panel.PanelShapeBindings;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.factory.KuaYueBlockReg;
import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block.BlockRegConfigurations;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemRegConfigurations;
import net.minecraft.world.flag.FeatureFlag;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Function;

public class PanelReg<T extends TrainPanelBlock> extends Reg<PanelReg<T>, Block> implements BlockRegConfigurations<PanelReg<T>>, ItemRegConfigurations<PanelReg<T>> {
    private final BlockReg<T> blockReg;
    private final ItemReg<PanelBlockItem> itemReg;

    public PanelReg(String name, Function<BlockBehaviour.Properties, T> blockSupplier) {
        this.blockReg = BlockReg.of(name, blockSupplier).setParent(this);
        this.itemReg = ItemReg.of(name, (i)->new PanelBlockItem(blockReg.getEntry(), i)).setParent(this);
    }

    public PanelReg(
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
        this.itemReg = ItemReg.of(name, (i)->new PanelBlockItem(blockReg.getEntry(), i)).setParent(this);
    }

    @Override
    public Block getEntry() {
        return blockReg.getEntry();
    }

    @Override
    public PanelReg requiredFeatures(FeatureFlag[] requiredFeatures) {
        return BlockRegConfigurations.super.requiredFeatures(requiredFeatures);
    }

    public Item getItem() {
        return itemReg.getEntry();
    }
}
