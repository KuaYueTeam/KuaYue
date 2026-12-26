package cn.kycraft.kuayue.overhead_line.pantograph.compat;

import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import cn.kycraft.kuayue.parts.core.factory.KuaYueBlockReg;
import cn.kycraft.kuayue.parts.core.multiblock.MultiCellFootprint;
import cn.kycraft.kuayue.parts.core.panel.PanelShapeBindings;
import com.google.gson.JsonObject;
import cn.kycraft.lattice.registration.Reg;
import cn.kycraft.lattice.registration.factory.FactoryRegistry;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/** Dedicated HXD3D factory used by the train-parts preset. */
public final class PantographFactory {
    public static final String FACTORY_TYPE = "overhead_pantograph";
    public static final String EXPECTED_BLOCK_ID = "kuayue:hxd3d_pantograph";

    private PantographFactory() {}

    public static void install() {
        FactoryRegistry.BlockFactory factory = (id, params) -> {
            if (!EXPECTED_BLOCK_ID.equals(id) && !"hxd3d_pantograph".equals(id)) {
                throw new IllegalArgumentException("Unsupported pantograph: " + id);
            }
            return create(id, params);
        };
        FactoryRegistry.register(FACTORY_TYPE, factory, true);
    }

    static BlockReg<Block> create(String id, @Nullable JsonObject params) {
        Function<BlockBehaviour.Properties, Block> configured = properties -> {
            PantographBlock block = new PantographBlock(properties);
            block.configureMultiCell(MultiCellFootprint.parse(params));
            PanelShapeBindings.install(block, params);
            return block;
        };
        BlockReg<Block> registration = params != null && params.has("shape_bindings")
                ? KuaYueBlockReg.of(id, configured)
                : BlockReg.of(id, configured);
        return registration.withDefaultBlockItem(id);
    }

    /** True when {@code block} is the data-driven HXD3D pantograph registered under its canonical id. */
    public static boolean isCanonicalBlock(Block block, ResourceLocation id) {
        return block instanceof PantographBlock && id != null
                && id.toString().equals(EXPECTED_BLOCK_ID);
    }
}
