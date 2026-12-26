package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.mc.backend.MCBackendContext;
import cn.kycraft.lattice.rendering.models.mc.backend.schedule.ModelRenderScheduler;
import cn.kycraft.lattice.rendering.models.mc.backend.schedule.RenderScheduleMode;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.EnumMap;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.vertex.PoseStack;
import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

public final class OverheadModelItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static final EnumMap<OverheadSupportType, McModelHandle> SUPPORT_ITEMS = new EnumMap<>(OverheadSupportType.class);
    private static final EnumMap<OverheadSupportType, cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance> POSED_ITEMS = new EnumMap<>(OverheadSupportType.class);
    public static void releaseSupportItems() {
        SUPPORT_ITEMS.values().forEach(McModelHandle::destroy);
        SUPPORT_ITEMS.clear();
        STATIC_ITEMS.values().forEach(McModelHandle::destroy);
        STATIC_ITEMS.clear();
        POSED_ITEMS.clear();
    }
    public OverheadModelItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    private static final java.util.Map<ResourceLocation, McModelHandle> STATIC_ITEMS = new java.util.HashMap<>();

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poses,
                             MultiBufferSource buffers, int light, int overlay) {
        if (!(stack.getItem() instanceof BlockItem item)
                || !(item.getBlock() instanceof ModelledOverheadSupportBlock block)) return;
        var model = block.itemModel();
        var type = OverheadSupportType.fromModel(model);
        if (!PipelineRegistry.isInitialized() || PipelineRegistry.backend() == null) {
            fallback(stack, poses, buffers, light, overlay);
            return;
        }
        var handle = type == null
                ? STATIC_ITEMS.computeIfAbsent(model, key -> McModelHandle.of(key, null,
                        key.withPrefix("overhead_item/"), null).scheduleVanillaRenderer())
                : SUPPORT_ITEMS.computeIfAbsent(type, key -> McModelHandle.of(key.model(), null,
                        key.model().withPrefix("support_item/"), null).scheduleVanillaRenderer());
        if (!handle.mount()) {
            fallback(stack, poses, buffers, light, overlay);
            return;
        }
        var instance = handle.instance();
        // Only adjustable supports require an IK pose.
        if (type != null && POSED_ITEMS.get(type) != instance) {
            OverheadSupportPose.pose(instance, type, OverheadSupportAdjustment.ZERO);
            OverheadSupportPose.freeze(instance);
            // Same base-pivot model scale as the world/UI; vanilla item display JSON still applies outside.
            instance.getSkeletonInstance().transformRoot(
                    new Transform().set(OverheadSupportPose.modelScale()));
            instance.updateImmediate();
            POSED_ITEMS.put(type, instance);
        }
        poses.pushPose();
        try {
            // Vanilla already applies the authored item-model display transform to this stack.
            var client = Minecraft.getInstance();
            var backendContext = new MCBackendContext(null, poses, client.renderBuffers(),
                    buffers instanceof MultiBufferSource.BufferSource source ? source : null, null, null,
                    RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), 0, client.getTimer(), client.level)
                    .withItemLighting(light, overlay);
            ModelRenderScheduler.setMode(instance, RenderScheduleMode.ALWAYS);
            try { PipelineRegistry.backend().renderInstance(instance, backendContext); }
            finally { ModelRenderScheduler.setMode(instance, RenderScheduleMode.VANILLA_RENDERER); }
        } finally { poses.popPose(); }
    }

    private static void fallback(ItemStack stack, PoseStack poses, MultiBufferSource buffers,
                                 int light, int overlay) {
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        String icon = switch (id.getPath()) {
            case "overhead_line_insulator_a", "overhead_line_insulator_a_wall" -> "insulator_a";
            case "overhead_line_insulator_b", "overhead_line_insulator_b_wall" -> "insulator_b";
            case "overhead_line_insulator_bracket", "fixed_anchor", "center_anchor" -> id.getPath();
            case "overhead_line_end_weight" -> "end_weight_item";
            default -> null;
        };
        if (icon == null) return;
        var texture = id.withPath("textures/item/overhead_line/" + icon + ".png");
        var out = buffers.getBuffer(RenderType.entityCutoutNoCull(texture));
        for (int corner = 0; corner < 4; corner++) {
            float u = corner >= 2 ? 1 : 0;
            float v = corner == 0 || corner == 3 ? 1 : 0;
            out.addVertex(poses.last(), u, 1 - v, .5f).setColor(-1).setUv(u, v)
                    .setOverlay(overlay).setLight(light).setNormal(poses.last(), 0, 0, 1);
        }
    }
}
