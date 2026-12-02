package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import com.mojang.blaze3d.vertex.PoseStack;
import lib.kasuga.rendering.models.mc.api.McModelHandle;
import lib.kasuga.rendering.models.uml.math.Transform;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3d;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

public final class OverheadModelRenderer implements BlockEntityRenderer<OverheadModelBlockEntity> {
    private static final Map<OverheadModelBlockEntity, Instance> INSTANCES = new IdentityHashMap<>();

    public OverheadModelRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(OverheadModelBlockEntity entity, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int light, int overlay) {
        var state = entity.getBlockState();
        if (entity.isRemoved() || !(state.getBlock() instanceof ModelledOverheadSupportBlock block)) return;
        Instance instance = INSTANCES.computeIfAbsent(entity, key -> {
            var id = ResourceLocation.fromNamespaceAndPath("kuayue", "overhead/" + UUID.randomUUID());
            var handle = McModelHandle.of(block.model(), null, id, null).scheduleVanillaRenderer();
            entity.onClientModelRelease(() -> {
                INSTANCES.remove(entity);
                handle.destroy();
            });
            return new Instance(handle);
        });
        if (!instance.handle.mount()) return;
        var skeleton = instance.handle.instance().getSkeletonInstance();
        if (!skeleton.isFloatingOriginEnabled()) {
            var pos = entity.getBlockPos();
            // Keep large world positions out of the float model matrix, just as anchor lookup does.
            skeleton.enableFloatingOrigin(new Vector3d(pos.getX(), pos.getY(), pos.getZ()));
            instance.pose = null;
        }
        OverheadModelPose pose = block.modelPose(state, entity.modelAdjustment());
        if (!pose.equals(instance.pose)) {
            instance.handle.setPose(new Transform().set(pose.localTransform()));
            instance.pose = pose;
        }
        instance.handle.markRenderedThisFrame();
    }

    @Override
    public boolean shouldRenderOffScreen(OverheadModelBlockEntity entity) {

        return true;
    }

    private static final class Instance {
        final McModelHandle handle;
        OverheadModelPose pose;

        Instance(McModelHandle handle) {
            this.handle = handle;
        }
    }
}
