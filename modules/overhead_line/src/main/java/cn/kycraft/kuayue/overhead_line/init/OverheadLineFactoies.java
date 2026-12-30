package cn.kycraft.kuayue.overhead_line.init;

import cn.kycraft.kuayue.overhead_line.block.decorating.AllOverheadDirectionalBlock;
import cn.kycraft.kuayue.overhead_line.block.decorating.OverheadPillarBlock;
import cn.kycraft.kuayue.overhead_line.block.decorating.OverheadStateModel;
import cn.kycraft.kuayue.overhead_line.block.decorating.TrussHangerBlock;
import cn.kycraft.kuayue.overhead_line.OverheadLineModule;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.client.OverheadModelRenderer;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineElectricRailwayWire;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEltricWire;
import cn.kycraft.kuayue.overhead_line.wire.SteelStringWire;
import cn.kycraft.kuayue.overhead_line.wire.WireDiameter;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityRendererReg;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.item.BlockItem;
import cn.kycraft.kuayue.overhead_line.block.support.WeightCell;
import cn.kycraft.kuayue.overhead_line.block.support.WeightUnitBlock;

import java.util.function.Function;

public class OverheadLineFactoies {
    public static final String OVERHEAD_LINE_WIRE = "wire";
    public static final String OVERHEAD_LINE_SUPPORT = "overhead_line_support";
    public static final String ELECTRONIC_WIRE  = "electronic_wire";
    public static final String STEEL_STRING = "steel_string";
    public static final String SUPPORT = "support";
    public static final String OVERHEAD_DIRECTIONAL = "overhead_directional";
    public static final String OVERHEAD_PILLAR = "overhead_pillar";
    public static final String TRUSS_HANGER = "truss_hanger";

    public static final BlockEntityReg<OverheadModelBlockEntity> MODEL_ENTITY =
            BlockEntityReg.of("overhead_model", OverheadModelBlockEntity::new)
                    .validBlocks((id, block) -> block instanceof ModelledOverheadSupportBlock
                            || block instanceof OverheadStateModel)
                    .setParent(OverheadLineModule.REGISTRY_GROUP);

    private static final BlockEntityRendererReg<OverheadModelBlockEntity> MODEL_RENDERER =
            new BlockEntityRendererReg<>(() -> OverheadModelRenderer::new)
                    .withBlockEntity(MODEL_ENTITY::getEntry)
                    .setParent(OverheadLineModule.REGISTRY_GROUP);

    private static final BlockReg<WeightCell> WEIGHT_CELL =
            BlockReg.of("end_weight_cell", WeightCell::new).setParent(OverheadLineModule.REGISTRY_GROUP);

    private OverheadLineFactoies(){}

    private static boolean registered;
    public static synchronized final void register(){
        if (registered){return;}
        FactoryRegistry.registerItem("overhead_material", (id, params) -> ItemReg.of(id, Item::new));
        FactoryRegistry.registerItem(OVERHEAD_LINE_WIRE, (id, params) -> {
            double wireDia = WireDiameter.fromParams(params);
            return (Reg<ItemReg<?>, Item>) (Reg<?, ?>) ItemReg.of(id,
                    (Function<Item.Properties, OverheadLineElectricRailwayWire>)
                            properties -> new OverheadLineElectricRailwayWire(properties, wireDia));
        });
        FactoryRegistry.registerItem("contact_wire", (id, params) -> {
            double wireDia = WireDiameter.fromParams(params);
            if (params == null || !params.has("line_type"))
                throw new IllegalArgumentException("Missing contact_wire line_type for " + id);
            var type = net.minecraft.resources.ResourceLocation.parse(params.get("line_type").getAsString());
            return (Reg<ItemReg<?>, Item>) (Reg<?, ?>) ItemReg.of(id,
                    (Function<Item.Properties, OverheadLineEltricWire>)
                            properties -> new OverheadLineEltricWire(properties, wireDia, type));
        });
        FactoryRegistry.registerItem(ELECTRONIC_WIRE, (id, params) -> {
            double wireDia = WireDiameter.fromParams(params);
            return (Reg<ItemReg<?>, Item>) (Reg<?, ?>) ItemReg.of(id,
                    (Function<Item.Properties, OverheadLineEltricWire>)
                            properties -> new OverheadLineEltricWire(properties, wireDia));
        });
        FactoryRegistry.registerItem(STEEL_STRING, (id, params) -> {
            double wireDia = WireDiameter.fromParams(params);
            return (Reg<ItemReg<?>, Item>) (Reg<?, ?>) ItemReg.of(id,
                    (Function<Item.Properties, SteelStringWire>)
                            properties -> new SteelStringWire(properties, wireDia));
        });

        FactoryRegistry.register("overhead_weight_unit", (id, params) -> {
            BlockReg<WeightUnitBlock> unit = BlockReg.of(id, WeightUnitBlock::new);
            unit.withBlockItem(id, () -> BlockItem::new);
            return (Reg<BlockReg<?>, Block>) (Reg<?, ?>) unit;
        });

        FactoryRegistry.register(SUPPORT, (id,params) -> (Reg<BlockReg<?>, Block>) (Reg<?, ?>) AllOverheadDirectionalBlock.createSupportRegistration(id, params));

        FactoryRegistry.register(OVERHEAD_DIRECTIONAL, (id, params) ->
                (Reg<BlockReg<?>, Block>) (Reg<?, ?>) AllOverheadDirectionalBlock.createRegistration(id, params));

        FactoryRegistry.register(OVERHEAD_PILLAR, (id, params) ->
                (Reg<BlockReg<?>, Block>) (Reg<?, ?>) OverheadPillarBlock.createRegistration(id, params));

        FactoryRegistry.register(TRUSS_HANGER, (id, params) ->
                (Reg<BlockReg<?>, Block>) (Reg<?, ?>) TrussHangerBlock.createRegistration(id, params));
        registered = true;
    }
}
