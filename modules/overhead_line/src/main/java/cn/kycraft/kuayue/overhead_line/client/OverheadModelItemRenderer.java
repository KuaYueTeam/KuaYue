package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.EndWeight;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelLayer;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.mc.backend.MCBackendContext;
import cn.kycraft.lattice.rendering.models.mc.backend.schedule.ModelRenderScheduler;
import cn.kycraft.lattice.rendering.models.mc.backend.schedule.RenderScheduleMode;
import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.EnumMap;
import net.minecraft.resources.ResourceLocation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

public final class OverheadModelItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static final EnumMap<OverheadSupportType, McModelHandle> SUPPORT_ITEMS = new EnumMap<>(OverheadSupportType.class);
    private static final EnumMap<OverheadSupportType, ModelInstance> POSED_ITEMS = new EnumMap<>(OverheadSupportType.class);
    private static final EnumMap<OverheadSupportType, McModelHandle[]> COMPOSITE_ITEMS = new EnumMap<>(OverheadSupportType.class);
    private static final EnumMap<OverheadSupportType, ModelInstance[]> COMPOSITE_POSED = new EnumMap<>(OverheadSupportType.class);
    public static void releaseSupportItems() {
        for (var handles : COMPOSITE_ITEMS.values()) for (var handle : handles) handle.destroy();
        COMPOSITE_ITEMS.clear();
        COMPOSITE_POSED.clear();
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
        var type = OverheadSupportType.fromId(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block));
        if (!PipelineRegistry.isInitialized() || PipelineRegistry.backend() == null) {
            fallback(stack, poses, buffers, light, overlay);
            return;
        }
        if (EndWeight.MODEL.equals(block.model().getPath())) {
            for (var layer : END_WEIGHT_LAYERS) {
                if (!staticItem(layer.model()).mount()) {
                    fallback(stack, poses, buffers, light, overlay);
                    return;
                }
            }
            for (var layer : END_WEIGHT_LAYERS) {
                poses.pushPose();
                try {
                    poses.mulPose(layer.transform());
                    renderInstance(staticItem(layer.model()).instance(), poses, buffers, light, overlay);
                } finally {
                    poses.popPose();
                }
            }
            return;
        }
        if (type != null && type.isComposite()) {
            renderCompositeItem(type, poses, buffers, light, overlay);
            return;
        }
        var handle = type == null
                ? staticItem(model)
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
        try { renderInstance(instance, poses, buffers, light, overlay); }
        finally { poses.popPose(); }
    }

    // Inventory stacks have neither wires nor installed weights.
    private static final java.util.List<OverheadModelLayer> END_WEIGHT_LAYERS =
            new EndWeight().layers(new Matrix4f(), Double.NaN);

    private static McModelHandle staticItem(ResourceLocation model) {
        return STATIC_ITEMS.computeIfAbsent(model, key -> McModelHandle.of(key, null,
                key.withPrefix("overhead_item/"), null).scheduleVanillaRenderer());
    }

    private void renderCompositeItem(OverheadSupportType type, PoseStack poses, MultiBufferSource buffers,
                                     int light, int overlay) {
        var handles = COMPOSITE_ITEMS.computeIfAbsent(type, key -> {
            var array = new McModelHandle[key.armCount()];
            for (int arm = 0; arm < array.length; arm++) {
                var rig = key.arm(arm).rigType();
                array[arm] = McModelHandle.of(rig.model(), null,
                        rig.model().withPrefix("support_item/" + key.name().toLowerCase(java.util.Locale.ROOT)
                                + "_" + arm + "/"), null).scheduleVanillaRenderer();
            }
            return array;
        });
        for (var handle : handles) {
            if (!handle.mount()) return;
        }
        var posed = COMPOSITE_POSED.computeIfAbsent(type, key -> new ModelInstance[key.armCount()]);
        poses.pushPose();
        try {
            for (int arm = 0; arm < handles.length; arm++) {
                var instance = handles[arm].instance();
                if (posed[arm] != instance) {
                    OverheadSupportPose.pose(instance, type.arm(arm).rigType(), OverheadSupportAdjustment.ZERO);
                    OverheadSupportPose.freeze(instance);
                    var root = new Matrix4f().translation(0, 0, type.arm(arm).lateralOffset())
                            .mul(OverheadSupportPose.modelScale());
                    instance.getSkeletonInstance().transformRoot(new Transform().set(root));
                    instance.updateImmediate();
                    posed[arm] = instance;
                }
                renderInstance(instance, poses, buffers, light, overlay);
            }
        } finally {
            poses.popPose();
        }
    }

    private static void renderInstance(ModelInstance instance, PoseStack poses, MultiBufferSource buffers,
                                       int light, int overlay) {
        var client = Minecraft.getInstance();
        var backendContext = new MCBackendContext(null, poses, client.renderBuffers(),
                buffers instanceof MultiBufferSource.BufferSource source ? source : null, null, null,
                RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), 0, client.getTimer(), client.level)
                .withItemLighting(light, overlay);
        ModelRenderScheduler.setMode(instance, RenderScheduleMode.ALWAYS);
        try { PipelineRegistry.backend().renderInstance(instance, backendContext); }
        finally { ModelRenderScheduler.setMode(instance, RenderScheduleMode.VANILLA_RENDERER); }
    }

    private static void fallback(ItemStack stack, PoseStack poses, MultiBufferSource buffers,
                                 int light, int overlay) {
        var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        String icon = switch (id.getPath()) {
            case "overhead_line_insulator_a", "overhead_line_insulator_a_wall" -> "insulator_a";
            case "overhead_line_insulator_b", "overhead_line_insulator_b_wall" -> "insulator_b";
            case "overhead_line_insulator_bracket" -> id.getPath();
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
