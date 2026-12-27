package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class OverheadItemClientEvents {
    /**
     * Every data-driven support that renders through the shared Next model pipeline. The world
     * block-entity renderer never covers the inventory/entity form of the item, so each such
     * BlockItem must be routed through {@link OverheadModelItemRenderer} here as well.
     */
    private static final ResourceLocation[] MODELLED_SUPPORTS = {
            id("overhead_line_support_a1"),
            id("overhead_line_support_a2"),
            id("overhead_line_support_c"),
            id("overhead_line_support_c2"),
            id("overhead_line_support_b"),
            id("overhead_line_support_b2"),
            id("overhead_line_insulator_a"),
            id("overhead_line_insulator_a_wall"),
            id("overhead_line_insulator_b"),
            id("overhead_line_insulator_bracket"),
            id("overhead_line_insulator_b_wall"),
            id("overhead_line_end_weight"), id("fixed_anchor"), id("center_anchor")
    };

    private OverheadItemClientEvents() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, path);
    }

    @SubscribeEvent
    public static void registerClientExtensions(RegisterClientExtensionsEvent event) {
        IClientItemExtensions extensions = new IClientItemExtensions() {
            private BlockEntityWithoutLevelRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new OverheadModelItemRenderer();
                return renderer;
            }
        };

        for (ResourceLocation id : MODELLED_SUPPORTS) {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (!(item instanceof BlockItem blockItem)
                    || !(blockItem.getBlock() instanceof ModelledOverheadSupportBlock)) {continue;};

            event.registerItem(extensions, item);
        }
    }
}
