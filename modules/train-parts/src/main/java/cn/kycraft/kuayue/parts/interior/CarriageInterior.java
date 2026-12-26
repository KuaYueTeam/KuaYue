package cn.kycraft.kuayue.parts.interior;

import cn.kycraft.kuayue.parts.KuaYueTrainPanelModule;
import cn.kycraft.kuayue.parts.running_gear.KuaYueRunningGearCreativeTabs;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import io.micronaut.context.annotation.Context;
import jakarta.inject.Named;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

/** Shared interior fittings, independent of which passenger presets are installed. */
@Context
public class CarriageInterior {
    private static final BlockReg<LuggageRackBlock> RACK = BlockReg.of("ceilin_shelf", LuggageRackBlock::new)
            .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);
    private static final ItemReg<BlockItem> ITEM = ItemReg.of("ceilin_shelf", p -> new BlockItem(RACK.getEntry(), p))
            .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);
    private static final ModConfigSpec.Builder CONFIG = new ModConfigSpec.Builder();
    static final ModConfigSpec.BooleanValue LIGHTS = CONFIG
            .comment("Light nearby luggage racks with Lattice. Disable for baked models only.")
            .define("enableCarriageLights", true);
    static final ModConfigSpec.IntValue LIGHT_BUDGET = CONFIG
            .comment("Maximum nearby carriage light strips. Lower this to reduce world-light and shadow work.")
            .defineInRange("maxCarriageLightStrips", 12, 0, Integer.MAX_VALUE);
    static final ModConfigSpec SPEC = CONFIG.build();

    public CarriageInterior(ModContainer container, @Named("modEventBus") IEventBus bus) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC, "kuayue-interior-client.toml");
        bus.addListener(CarriageInterior::addRack);
    }

    /** Whether the client should track and render rack lights. */
    public static boolean lightsEnabled() {
        return SPEC.isLoaded() && LIGHTS.get();
    }

    /** Maximum nearby light strips admitted by the client-side discovery pass. */
    public static int lightBudget() {
        return LIGHT_BUDGET.get();
    }

    /** Identifies the shared rack without resolving a registry entry on the render thread. */
    public static boolean isRack(BlockState state) {
        return state.getBlock() instanceof LuggageRackBlock;
    }

    private static void addRack(BuildCreativeModeTabContentsEvent event) {
        if (event.getTab() == KuaYueRunningGearCreativeTabs.CARRIAGE_TAB.getEntry()) event.accept(ITEM.getEntry());
    }
}
