package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelLayer;
import cn.kycraft.kuayue.overhead_line.block.support.HangerAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.HangerRig;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Draws the block's ordered model layers, with a handle for every layer.
 *
 * <p>A block may need more than one layer (legacy pillar bases used a second texture, which the Java
 * model pipeline cannot bind inside one model). Layer index and model id identify a handle, so the
 * same model can appear more than once with different transforms. Obsolete handles are released.</p>
 */
@EventBusSubscriber(modid = KuaYue.MODID, value = Dist.CLIENT)
public final class OverheadModelRenderer implements BlockEntityRenderer<OverheadModelBlockEntity> {
    private static final Map<OverheadModelBlockEntity, Instance> INSTANCES = new IdentityHashMap<>();

    public OverheadModelRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(OverheadModelBlockEntity entity, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light, int overlay) {
        if (entity.isRemoved()) return;
        if (entity.getBlockState().getRenderShape() == net.minecraft.world.level.block.RenderShape.MODEL) {
            release(entity);
            return;
        }
        var supportType = OverheadSupportType.find(entity.getBlockState());
        List<OverheadModelLayer> modelLayers;
        if (supportType == null) {
            modelLayers = OverheadModelLayer.forState(entity.getBlockState(), entity.effectiveModelAdjustment());
        } else if (supportType.isComposite()) {
            var block = (ModelledOverheadSupportBlock) entity.getBlockState().getBlock();
            var adjustments = entity.supportAdjustments();
            var mirrored = block.mirrored(entity.getBlockState());
            var layers = new java.util.ArrayList<OverheadModelLayer>(supportType.armCount());
            for (int arm = 0; arm < supportType.armCount(); arm++) {
                var hanger = supportType.arm(arm);
                var adjustment = adjustments.arm(arm);
                layers.add(new OverheadModelLayer(hanger.rigType().model(),
                        OverheadSupportPose.placement(block.modelYaw(entity.getBlockState()), adjustment,
                                hanger.lateralOffset(), mirrored), hanger.rigType(), adjustment));
            }
            modelLayers = layers;
        } else {
            var block = (ModelledOverheadSupportBlock) entity.getBlockState().getBlock();
            modelLayers = List.of(new OverheadModelLayer(supportType.model(),
                    OverheadSupportPose.placement(block.modelYaw(entity.getBlockState()),
                            entity.supportAdjustment()),
                    supportType, entity.supportAdjustment()));
        }
        if (!modelLayers.isEmpty() && entity.weight() != null && entity.getLevel() != null)
            modelLayers = entity.weight().layers(modelLayers.getFirst().transform(),
                    entity.getLevel().getGameTime() + (double)partialTick);
        if (modelLayers.isEmpty()) {
            release(entity);
            return;
        }

        Instance instance = INSTANCES.get(entity);
        if (instance == null) {
            instance = new Instance();
            INSTANCES.put(entity, instance);
            entity.onClientModelRelease(() -> release(entity));
        }
        instance.retain(modelLayers);

        for (int index = 0; index < modelLayers.size(); index++) {
            OverheadModelLayer modelLayer = modelLayers.get(index);
            LayerKey key = new LayerKey(index, modelLayer.model());
            Layer layer = instance.layers.computeIfAbsent(key, ignored -> new Layer(modelLayer.model()));
            if (!layer.handle.mount()) continue;
            ModelInstance mounted = layer.handle.instance();
            Matrix4f transform = modelLayer.transform();
            var skeleton = mounted.getSkeletonInstance();
            boolean transformChanged = mounted != layer.mounted;
            if (!skeleton.isFloatingOriginEnabled()) {
                var pos = entity.getBlockPos();
                // Keep large world positions out of the float model matrix, just as anchor lookup does.
                skeleton.enableFloatingOrigin(new Vector3d(pos.getX(), pos.getY(), pos.getZ()));
                transformChanged = true;
            }
            var poseType = modelLayer.rigType() != null ? modelLayer.rigType() : supportType;
            var poseAdjustment = modelLayer.adjustment() != null ? modelLayer.adjustment()
                    : entity.supportAdjustment();
            if (poseType != null && (transformChanged || !poseAdjustment.equals(layer.supportEdit)
                    || !transform.equals(layer.transform))) {
                OverheadSupportPose.pose(mounted, poseType, poseAdjustment);
                OverheadSupportPose.freeze(mounted);
                layer.supportEdit = poseAdjustment;
                transformChanged = true;
            }
            if (transformChanged || !transform.equals(layer.transform)) {
                layer.handle.setPose(new Transform().set(transform));
                layer.transform = transform;
                if (supportType != null) mounted.updateImmediate();
            }
            HangerAdjustment edit = entity.hangerAdjustment();
            HangerRig rig = HangerRig.forModel(modelLayer.model());
            if (rig != null && (mounted != layer.mounted || !edit.equals(layer.edit))) {
                rig.transforms(edit).forEach((bone, matrix) ->
                        skeleton.transform(bone, new Transform().set(matrix)));
                mounted.update();
                layer.edit = edit;
            }
            layer.mounted = mounted;
            layer.handle.markRenderedThisFrame();
        }
    }

    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox(OverheadModelBlockEntity entity) {
        if (entity.weight() == null) return BlockEntityRenderer.super.getRenderBoundingBox(entity);
        double bottom = Math.min(entity.weight().groups[0].bottom, entity.weight().groups[1].bottom);
        return new net.minecraft.world.phys.AABB(entity.getBlockPos()).inflate(3).expandTowards(0, bottom, 0);
    }

    @Override
    public boolean shouldRenderOffScreen(OverheadModelBlockEntity entity) {
        return true;
    }

    @SubscribeEvent
    public static void registerReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> {
            OverheadSupportPose.invalidateGeometry();
            OverheadSupportPreviewSource.invalidateMeshBounds();
            INSTANCES.values().forEach(Instance::destroyAll);
            INSTANCES.clear();
            OverheadModelItemRenderer.releaseSupportItems();
        });
    }

    private static void release(OverheadModelBlockEntity entity) {
        Instance instance = INSTANCES.remove(entity);
        if (instance != null) {
            instance.destroyAll();
        }
    }

    private static final class Instance {
        final Map<LayerKey, Layer> layers = new LinkedHashMap<>();

        /** Release layers the current state no longer needs, retaining handles at stable indices. */
        void retain(List<OverheadModelLayer> wanted) {
            layers.entrySet().removeIf(entry -> {
                LayerKey key = entry.getKey();
                if (key.index() < wanted.size() && key.model().equals(wanted.get(key.index()).model())) {
                    return false;
                }
                entry.getValue().handle.destroy();
                return true;
            });
        }

        void destroyAll() {
            layers.values().forEach(layer -> layer.handle.destroy());
            layers.clear();
        }
    }

    private static final class Layer {
        final McModelHandle handle;
        ModelInstance mounted;
        Matrix4f transform;
        HangerAdjustment edit;
        OverheadSupportAdjustment supportEdit;

        Layer(ResourceLocation model) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                    KuaYue.MODID, "overhead/" + UUID.randomUUID());
            handle = McModelHandle.of(model, null, id, null).scheduleVanillaRenderer();
        }
    }

    private record LayerKey(int index, ResourceLocation model) {}
}
