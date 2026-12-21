package cn.kycraft.kuayue.parts.locomotives.dfh.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.rendering.models.mc.api.item.ItemModelRenderers;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

import java.util.Map;

/** Renders DFH2 proxy-backed block items with their native .bbmodel pipeline models. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class DFH2ItemClientExtensions {
    private static final Map<ResourceLocation, Preview> MODELS = Map.ofEntries(
            entry("dfh2_cowcatcher_end1", 0.70f),
            entry("dfh2_cowcatcher_end2", 0.60f),
            entry("dfh2_head_end2", 0.80f),
            entry("dfh2_cab", 0.28f),
            entry("dfh2_underframe_fuel_transmission", 0.60f),
            entry("dfh2_chimney", 0.90f),
            entry("dfh2_boarding_ladder", 0.85f),
            entry("dfh2_side_roof_window_standard", 0.70f),
            entry("dfh2_side_roof_window_transition", 0.60f),
            entry("dfh2_side_roof_window_multicell", 0.45f),
            entry("dfh2_roof_above_louver", 0.50f),
            entry("dfh2_side_roof_intake_louver", 0.50f),
            entry("dfh2_center_roof", 0.90f),
            entry("dfh2_center_roof_transition", 0.70f),
            entry("dfh2_center_floor", 0.90f),
            entry("dfh2_side_floor", 0.90f),
            entry("dfh2_radiator_intake_louver", 0.60f),
            entry("dfh2_walkway_handrail_standard", 0.85f),
            entry("dfh2_walkway_handrail_transition", 0.75f),
            entry("dfh2_louver_lower_door", 0.80f),
            entry("dfh2_louver_lower_door_multicell", 0.65f),
            entry("dfh2_engine_room_door_standard", 0.55f),
            entry("dfh2_engine_room_wall_transition", 0.55f),
            entry("dfh2_engine_room_wall_multicell", 0.40f),
            entry("dfh2_cab_door_left", 0.55f),
            entry("dfh2_cab_door_right", 0.55f),
            entry("dfh2_roof_radiator_louver", 0.55f)
    );

    private DFH2ItemClientExtensions() {
    }

    @SubscribeEvent
    public static void register(RegisterClientExtensionsEvent event) {
        MODELS.forEach((itemId, preview) -> {
            Item item = BuiltInRegistries.ITEM.get(itemId);
            if (item == Items.AIR) {
                return;
            }
            ItemModelRenderers.register(item, preview.model(), null, preview.guiScale());
            event.registerItem(ItemModelRenderers.clientExtensions(), item);
        });
    }

    private static Map.Entry<ResourceLocation, Preview> entry(String itemPath, float guiScale) {
        return Map.entry(
                ResourceLocation.fromNamespaceAndPath("kuayue", itemPath),
                new Preview(
                        ResourceLocation.fromNamespaceAndPath(
                                "kuayue",
                                "models/block/dfh2/" + itemPath + ".bbmodel"
                        ),
                        guiScale
                )
        );
    }

    private record Preview(ResourceLocation model, float guiScale) {
    }
}
