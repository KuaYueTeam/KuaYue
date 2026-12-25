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

/** Renders DFH3 proxy-backed block items with their native .bbmodel pipeline models. */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class DFH3ItemClientExtensions {
    private static final Map<ResourceLocation, Preview> MODELS = Map.ofEntries(
            entry("dfh3_head", 0.30f),
            entry("dfh3_cowcatcher", 0.45f),
            entry("dfh3_cab_rear_wall", 0.38f),
            entry("dfh3_cab_door", 0.55f),
            entry("dfh3_side_floor", 0.85f),
            entry("dfh3_fuel_tank", 0.38f),
            entry("dfh3_gearbox_air_reservoir", 0.38f),
            entry("dfh3_center_roof", 0.90f),
            entry("dfh3_side_roof", 0.85f),
            entry("dfh3_chimney", 0.45f),
            entry("dfh3_roof_radiator_louver", 0.35f),
            entry("dfh3_lower_wall_standard", 0.90f),
            entry("dfh3_lower_wall_emblem", 0.90f),
            entry("dfh3_lower_wall_transition", 0.75f),
            entry("dfh3_upper_wall_standard", 0.85f),
            entry("dfh3_side_window_standard", 0.85f),
            entry("dfh3_side_window_transition", 0.70f),
            entry("dfh3_engine_intake_grille", 0.75f),
            entry("dfh3_engine_upper_air_filter", 0.55f),
            entry("dfh3_engine_lower_air_filter", 0.55f),
            entry("dfh3_radiator_grille_group", 0.42f)
    );

    private DFH3ItemClientExtensions() {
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
                                "models/block/dfh3/" + itemPath + ".bbmodel"
                        ),
                        guiScale
                )
        );
    }

    private record Preview(ResourceLocation model, float guiScale) {
    }
}
