package cn.kycraft.kuayue.parts;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.Set;

/**
 * Temporary hover note for vehicle families that are not fully commissioned yet.
 *
 * <p>The affected blocks are data-driven and share generic item classes with finished vehicles.
 * Lattice exposes no tooltip property and the data-driven item schema has no tooltip field, so the
 * note is appended by exact item id through {@link ItemTooltipEvent} instead of changing the shared
 * block item classes or factories.</p>
 */
@EventBusSubscriber(modid = "kuayue")
public final class UndebuggedVehicleTooltips {

    public static final String TOOLTIP_KEY = "tooltip.kuayue.vehicle.unfinished";

    /**
     * All BlockItems of DFH21, GC220II and the N31/C31/P31 metre-gauge freight family, including
     * the internal collision/coupler/company helper blocks and the shared type-31 parts.
     */
    public static final Set<ResourceLocation> UNDEBUGGED_BLOCKS = Set.of(
            // DFH21
            id("dfh21_body_panel"),
            id("dfh21_chimney"),
            id("dfh21_collision_part"),
            id("dfh21_coupler_part"),
            id("dfh21_door_1"),
            id("dfh21_door_2"),
            id("dfh21_end_face"),
            id("dfh21_end_face_2"),
            id("dfh21_equipment_door_1"),
            id("dfh21_equipment_door_2"),
            id("dfh21_equipment_door_3"),
            id("dfh21_floor"),
            id("dfh21_floor_2"),
            id("dfh21_floor_3"),
            id("dfh21_floor_4"),
            id("dfh21_head"),
            id("dfh21_head_2"),
            id("dfh21_radiator_door"),
            id("dfh21_radiator_fan"),
            id("dfh21_radiator_grille"),
            id("dfh21_roof_1"),
            id("dfh21_roof_2"),
            id("dfh21_roof_3"),
            id("dfh21_tank"),
            // GC220II
            id("gc220ii_cowcatcher"),
            id("gc220ii_door"),
            id("gc220ii_equipment_1"),
            id("gc220ii_equipment_2"),
            id("gc220ii_equipment_3"),
            id("gc220ii_floor"),
            id("gc220ii_floor_ladder"),
            id("gc220ii_head_1"),
            id("gc220ii_head_2"),
            id("gc220ii_panel"),
            id("gc220ii_panel_logo"),
            id("gc220ii_roof"),
            id("gc220ii_vent"),
            id("gc220ii_vent_2"),
            // N31 / C31 / P31 metre-gauge freight family (including shared type-31 parts)
            id("31_freight_floor"),
            id("31_freight_underfloor_equipment"),
            id("c31_board"),
            id("c31_board_2"),
            id("c31_board_company"),
            id("c31_coupler_interaction"),
            id("c31_door"),
            id("c31_door_part"),
            id("c31_end_face"),
            id("c31_end_face_2"),
            id("c31_floor"),
            id("meter_freight_tarpaulin"),
            id("meter_freight_tarpaulin_part"),
            id("n31_board_company"),
            id("n31_end_face"),
            id("n31_no_sideboard"),
            id("n31_no_sideboard_2"),
            id("n31_sideboard"),
            id("n31_sideboard_2"),
            id("p31_boarding_step"),
            id("p31_coupler_handwheel"),
            id("p31_door"),
            id("p31_end_face"),
            id("p31_end_face_2"),
            id("p31_railing_door"),
            id("p31_roof"),
            id("p31_sideboard_1"),
            id("p31_sideboard_2"),
            id("p31_sideboard_3"),
            id("p31_sideboard_4"),
            id("p31_sideboard_5")
    );

    private UndebuggedVehicleTooltips() {
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !UNDEBUGGED_BLOCKS.contains(id)) {
            return;
        }
        event.getToolTip().add(Component.translatable(TOOLTIP_KEY));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", path);
    }
}
