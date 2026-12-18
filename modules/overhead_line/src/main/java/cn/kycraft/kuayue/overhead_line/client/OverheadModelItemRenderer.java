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
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTextureData;
import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Sprite;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2f;
import org.joml.Vector3f;

public final class OverheadModelItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static final EnumMap<OverheadSupportType, McModelHandle> SUPPORT_ITEMS = new EnumMap<>(OverheadSupportType.class);
    private static final EnumMap<OverheadSupportType, cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance> POSED_ITEMS = new EnumMap<>(OverheadSupportType.class);
    public static void releaseSupportItems() {
        SUPPORT_ITEMS.values().forEach(McModelHandle::destroy);
        SUPPORT_ITEMS.clear();
        POSED_ITEMS.clear();
    }
    public OverheadModelItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poses,
                             MultiBufferSource buffers, int light, int overlay) {
        if (stack.getItem() instanceof BlockItem supportItem && supportItem.getBlock() instanceof ModelledOverheadSupportBlock support) {
            var type = OverheadSupportType.fromModel(support.itemModel());
            if (type != null) { renderSupportItem(type, context, poses, buffers, light, overlay); return; }
        }
        if (!(stack.getItem() instanceof BlockItem item)
                || !(item.getBlock() instanceof ModelledOverheadSupportBlock block)
                || !block.itemModel().getPath().endsWith(".obj") || !PipelineRegistry.isInitialized()) {
            return;
        }

        var pipeline = PipelineRegistry.resolve(block.itemModel());
        Model model = pipeline == null ? null : pipeline.getModel(block.itemModel());
        if (model == null) return;

        PoseStack.Pose pose = poses.last();
        Vector3f faceNormal = new Vector3f();
        Vector3f edgeA = new Vector3f();
        Vector3f edgeB = new Vector3f();
        for (Mesh face : model.getMeshes()) {
            Vertex[] vertices = face.getVertices();
            if (vertices.length < 3) continue;

            faceNormal.zero();
            Vector3f origin = vertices[0].getPosition();
            for (int i = 1; i < vertices.length - 1; i++) {
                edgeA.set(vertices[i].getPosition()).sub(origin);
                edgeB.set(vertices[i + 1].getPosition()).sub(origin);
                faceNormal.add(edgeA.cross(edgeB));
            }
            if (faceNormal.lengthSquared() == 0) continue;
            faceNormal.normalize();

            for (Material material : face.getMaterials()) {
                if (material.getSprites().isEmpty()) continue;
                Sprite sprite = material.getSprites().getFirst().getSprite(0);
                if (sprite.getTexture() == null || !(sprite.getTexture().getData() instanceof MCTextureData texture)) {
                    continue;
                }
                TextureAtlasSprite atlasSprite = texture.getSprite();
                if (atlasSprite == null) {
                    atlasSprite = texture.getTextureManager().getTextureAtlas().getSprite(MissingTextureAtlasSprite.getLocation());
                    if (atlasSprite == null) continue;
                }
                VertexConsumer out = ItemRenderer.getFoilBufferDirect(buffers,
                        RenderType.entityCutoutNoCull(atlasSprite.atlasLocation()), true, stack.hasFoil());
                if (vertices.length == 4) {
                    for (Vertex vertex : vertices) {
                        emit(out, pose, vertex, face, faceNormal, material, sprite, atlasSprite, light, overlay);
                    }
                } else {
                    for (int i = 1; i < vertices.length - 1; i++) {
                        emit(out, pose, vertices[0], face, faceNormal, material, sprite, atlasSprite, light, overlay);
                        emit(out, pose, vertices[i], face, faceNormal, material, sprite, atlasSprite, light, overlay);
                        emit(out, pose, vertices[i + 1], face, faceNormal, material, sprite, atlasSprite, light, overlay);
                        emit(out, pose, vertices[i + 1], face, faceNormal, material, sprite, atlasSprite, light, overlay);
                    }
                }
            }
        }
    }

    private static void renderSupportItem(OverheadSupportType type, ItemDisplayContext context, PoseStack poses,
                                          MultiBufferSource buffers, int light, int overlay) {
        if (!PipelineRegistry.isInitialized() || PipelineRegistry.backend() == null) return;
        var handle = SUPPORT_ITEMS.computeIfAbsent(type, key -> McModelHandle.of(key.model(), null,
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("kuayue", "support_item/" + key.name().toLowerCase(java.util.Locale.ROOT)), null)
                .scheduleVanillaRenderer());
        if (!handle.mount()) return;
        var instance = handle.instance();
        // Two item instances, default IK pose; no per-stack edits or world origin.
        if (POSED_ITEMS.get(type) != instance) {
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

    private static void emit(VertexConsumer out, PoseStack.Pose pose, Vertex vertex, Mesh face,
                             Vector3f faceNormal, Material material, Sprite sprite, TextureAtlasSprite atlasSprite,
                             int light, int overlay) {
        Vector2f uv = vertex.getUV(face, material);
        float u = uv == null ? 0 : Math.clamp(uv.x(), 0, 1);
        float v = uv == null ? 0 : Math.clamp(uv.y(), 0, 1);
        if (sprite.flipU) u = 1 - u;
        if (sprite.flipV) v = 1 - v;
        Vector3f normal = vertex.getNormals().get(face);
        if (normal == null || normal.lengthSquared() == 0) normal = faceNormal;
        out.addVertex(pose, vertex.getPosition())
                .setColor(sprite.color.x(), sprite.color.y(), sprite.color.z(), sprite.color.w())
                .setUv(atlasSprite.getU(u), atlasSprite.getV(v))
                .setOverlay(overlay)
                .setLight(light)
                .setNormal(pose, normal.x(), normal.y(), normal.z());
    }
}
