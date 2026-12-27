package cn.kycraft.kuayue.parts.interior;

import cn.kycraft.kuayue.parts.KuaYueTrainPanelModule;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.registration.PanelReg;
import cn.kycraft.kuayue.parts.running_gear.KuaYueRunningGearCreativeTabs;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.item.ItemReg;
import io.micronaut.context.annotation.Context;
import jakarta.inject.Named;
import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

import java.util.List;
import java.util.Map;

/** Shared interior fittings, independent of which passenger presets are installed. */
@Context
public class CarriageInterior {
    private static final BlockReg<LuggageRackBlock> RACK = BlockReg.of("ceilin_shelf", LuggageRackBlock::new)
            .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);
    private static final ItemReg<BlockItem> ITEM = ItemReg.of("ceilin_shelf", p -> new BlockItem(RACK.getEntry(), p))
            .setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);
    // The legacy platform assets are shared by locomotives from different preset packs.
    private static final List<PanelReg<TrainPanelBlock>> QUARTZ_PANELS = List.of(
            quartzPanel("smooth_quartz_panel_4", Block.box(0, 0, 12, 16, 16, 16)),
            quartzPanel("smooth_quartz_panel_half", Block.box(0, 0, 8, 16, 16, 16)),
            quartzPanel("smooth_quartz_angle_22_up", Shapes.or(
                    Block.box(0, 0, 9.25, 16, 2, 16),
                    Block.box(0, 2, 10, 16, 4, 16),
                    Block.box(0, 4, 10.5, 16, 5, 16),
                    Block.box(0, 5, 11.25, 16, 7, 16),
                    Block.box(0, 7, 12.25, 16, 9, 16),
                    Block.box(0, 9, 13, 16, 11, 16),
                    Block.box(0, 11, 13.75, 16, 13, 16),
                    Block.box(0, 13, 14.75, 16, 15, 16),
                    Block.box(0, 15, 15, 16, 16, 16)))
    );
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
        bus.addListener(CarriageInterior::addFittings);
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

    private static PanelReg<TrainPanelBlock> quartzPanel(String id, VoxelShape south) {
        VoxelShaper shapes = VoxelShaper.forHorizontal(south, Direction.SOUTH);
        return new PanelReg<>(id, properties -> {
            TrainPanelBlock panel = new TrainPanelBlock(properties.noOcclusion().strength(0.8f));
            panel.configureModelAabb(Map.of(
                    "facing=north", shapes.get(Direction.NORTH), "facing=south", shapes.get(Direction.SOUTH),
                    "facing=east", shapes.get(Direction.EAST), "facing=west", shapes.get(Direction.WEST)
            ));
            return panel;
        }).setParent(KuaYueTrainPanelModule.RUNTIME_REGISTRY_GROUP);
    }

    private static void addFittings(BuildCreativeModeTabContentsEvent event) {
        if (event.getTab() != KuaYueRunningGearCreativeTabs.CARRIAGE_TAB.getEntry()) return;
        event.accept(ITEM.getEntry());
        for (PanelReg<TrainPanelBlock> panel : QUARTZ_PANELS) event.accept(panel.getItem());
    }
}
