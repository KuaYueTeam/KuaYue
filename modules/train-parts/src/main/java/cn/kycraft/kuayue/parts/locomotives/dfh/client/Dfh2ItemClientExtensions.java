package cn.kycraft.kuayue.parts.locomotives.dfh.client;

import cn.kycraft.kuayue.KuaYue;
import com.mojang.blaze3d.vertex.PoseStack;
import cn.kycraft.lattice.rendering.models.mc.api.item.ItemModelRenderers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

import java.util.List;

@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class Dfh2ItemClientExtensions {
    private record Preview(String item, String model, float guiScale,
                           float centerX, float bottomY, float centerZ, float groundScale) {}

    private static final List<Preview> PREVIEWS = List.of(
            new Preview("dfh2_cab", "cab", 0.171f, 0.50000f, -0.62500f, 1.43750f, 0.28571f),
            new Preview("dfh2_head_ii", "head_ii", 0.235f, 0.50000f, 0.00000f, 0.29688f, 0.39024f),
            new Preview("dfh2_pilot_i", "pilot_i", 0.260f, 0.50000f, -0.53125f, 0.75000f, 0.32653f),
            new Preview("dfh2_pilot_ii", "pilot_ii", 0.260f, 0.50000f, -0.56250f, 0.75000f, 0.34043f),
            new Preview("dfh2_cab_door_left", "cab_door_left", 0.320f, -0.03125f, 0.18750f, 0.26562f, 0.51613f),
            new Preview("dfh2_cab_door_right", "cab_door_right", 0.315f, 0.26562f, 0.18750f, 0.23438f, 0.51613f),
            new Preview("dfh2_walkway_door", "walkway_door", 0.301f, 0.31250f, 0.18750f, 0.81250f, 0.51613f),
            new Preview("dfh2_walkway_rail", "walkway_rail", 0.389f, 0.50000f, -0.06250f, 0.98438f, 0.88889f),
            new Preview("dfh2_cab_rail", "cab_rail", 0.343f, 0.68750f, -0.06250f, 0.98438f, 0.72727f),
            new Preview("dfh2_ladder", "ladder", 0.397f, 0.62500f, -0.21875f, 0.50000f, 0.82051f),
            new Preview("dfh2_fuel_tank", "fuel_tank", 0.286f, 0.51562f, -0.43750f, 0.50000f, 0.29907f),
            new Preview("dfh2_roof_center", "roof_center", 0.452f, 0.50000f, 0.31250f, 0.50000f, 1.00000f),
            new Preview("dfh2_roof_window", "roof_window", 0.452f, 0.50000f, -0.12500f, 0.78125f, 1.00000f),
            new Preview("dfh2_roof_window_extended", "roof_window_extended", 0.538f, 0.06250f, -0.12500f, 0.78125f, 1.00000f),
            new Preview("dfh2_roof_window_transition", "roof_window_transition", 0.384f, 0.68750f, -0.12500f, 0.78125f, 0.72727f),
            new Preview("dfh2_roof_radiator", "roof_radiator", 0.298f, 0.78125f, 0.25000f, 0.78125f, 0.41026f),
            new Preview("dfh2_radiator_hatch", "radiator_hatch", 0.397f, 0.50000f, 0.00000f, 0.81250f, 1.00000f),
            new Preview("dfh2_radiator_hatch_extended", "radiator_hatch_extended", 0.397f, 0.28125f, 0.00000f, 0.81250f, 0.69565f),
            new Preview("dfh2_equipment_wall_extended", "equipment_wall_extended", 0.313f, 0.06250f, 0.00000f, 0.81250f, 0.53333f),
            new Preview("dfh2_equipment_wall_transition", "equipment_wall_transition", 0.272f, 0.68750f, 0.00000f, 0.81250f, 0.53333f),
            new Preview("dfh2_equipment_door", "equipment_door", 0.293f, 0.50000f, 0.00000f, 0.81250f, 0.53333f),
            new Preview("dfh2_radiator_intake", "radiator_intake", 0.268f, 0.78125f, 0.00000f, 0.75000f, 0.41026f),
            new Preview("dfh2_exhaust", "exhaust", 0.452f, 0.50000f, 0.31250f, 0.50000f, 1.00000f),
            new Preview("dfh2_roof_louver", "roof_louver", 0.395f, 0.00000f, 0.31250f, -0.46875f, 0.55172f),
            new Preview("dfh2_central_floor", "central_floor", 0.397f, 0.50000f, 0.50000f, 0.50000f, 1.00000f)
    );

    private Dfh2ItemClientExtensions() {}

    @SubscribeEvent
    public static void register(RegisterClientExtensionsEvent event) {
        for (Preview preview : PREVIEWS) {
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, preview.item()));
            if (item == Items.AIR) continue;

            var model = ResourceLocation.fromNamespaceAndPath(
                    KuaYue.MODID, "models/block/dfh2/" + preview.model() + ".bbmodel");
            ItemModelRenderers.register(item, model, null, preview.guiScale());
            event.registerItem(new IClientItemExtensions() {
                private BlockEntityWithoutLevelRenderer renderer;

                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (renderer == null) renderer = new Dfh2ItemRenderer(preview);
                    return renderer;
                }
            }, item);
        }
    }

    private static final class Dfh2ItemRenderer extends BlockEntityWithoutLevelRenderer {
        private final Preview preview;

        private Dfh2ItemRenderer(Preview preview) {
            super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
            this.preview = preview;
        }

        @Override
        public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                                 MultiBufferSource buffer, int light, int overlay) {
            var delegate = ItemModelRenderers.clientExtensions().getCustomRenderer();
            if (context != ItemDisplayContext.GROUND) {
                delegate.renderByItem(stack, context, pose, buffer, light, overlay);
                return;
            }

            // The shared renderer adds (0.5, 3.5, 0.5) before scaling the model by 0.25.
            // Bring its scaled bounds back to the dropped stack's center and base.
            float scale = preview.groundScale();
            pose.pushPose();
            try {
                pose.translate(
                        0.5f - scale * (0.5f + 0.25f * preview.centerX()),
                        0.6875f - scale * (3.5f + 0.25f * preview.bottomY()),
                        0.5f - scale * (0.5f + 0.25f * preview.centerZ()));
                pose.scale(scale, scale, scale);
                delegate.renderByItem(stack, context, pose, buffer, light, overlay);
            } finally {
                pose.popPose();
            }
        }
    }
}
