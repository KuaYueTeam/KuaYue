package cn.kycraft.kuayue.signage.client.renderer;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.data.SimpleSignData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.Matrix4f;

/**
 * 3D world renderer for {@code EditType.SPEED} and {@code EditType.NUM} signage.
 */
public final class SimpleSignRenderer {

    private static final ResourceLocation CARRIAGE_NO_BG_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "textures/gui/editable/carriage_no_sign_texture.png");

    private static final float NO_PLATE_SIZE = 0.1875f; // 3/16 block (0.125 * 1.5 from NeoKuayue)

    private SimpleSignRenderer() {
    }

    public static void renderSpeed(
            EditablePanelBlockEntity blockEntity,
            Font font,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        renderSpeed(blockEntity.getBlockState(), blockEntity.getPanelData(), font, poseStack, bufferSource, packedLight);
    }

    public static void renderSpeed(
            BlockState state,
            net.minecraft.nbt.CompoundTag panelData,
            Font font,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        SimpleSignData data = SimpleSignData.fromTag(panelData, SimpleSignData.createDefaultSpeed());
        String content = data.getContent();
        if (content.isEmpty()) return;

        int argb = 0xFF000000 | (data.getColor() & 0xFFFFFF);
        float textWidth = font.width(content);
        float textHeight = font.lineHeight;

        poseStack.pushPose();
        poseStack.translate(0.5d, 0.5d, 0.5d);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            float yRot = -state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite().toYRot();
            poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
        }
        poseStack.translate(0.0d, 0.1d, 0.501d);
        poseStack.translate(data.getOffsetX(), data.getOffsetY(), 0.0d);
        poseStack.scale(0.02f, -0.02f, 1.0f);
        poseStack.translate(-textWidth / 2.0f, -textHeight / 2.0f, 0.0f);
        font.drawInBatch(content, 0.0f, 0.0f, argb, false, poseStack.last().pose(), bufferSource, Font.DisplayMode.NORMAL, 0, packedLight);
        poseStack.popPose();
    }

    public static void renderCarriageNo(
            EditablePanelBlockEntity blockEntity,
            Font font,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        renderCarriageNo(blockEntity.getBlockState(), blockEntity.getPanelData(), font, poseStack, bufferSource, packedLight);
    }

    public static void renderCarriageNo(
            BlockState state,
            net.minecraft.nbt.CompoundTag panelData,
            Font font,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        SimpleSignData data = SimpleSignData.fromTag(panelData, SimpleSignData.createDefaultNum());
        String content = data.getContent();

        int argb = 0xFF000000 | (data.getColor() & 0xFFFFFF);

        poseStack.pushPose();
        poseStack.translate(0.5d, 0.5d, 0.5d);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            float yRot = -state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
        }

        // Flush with exterior face of upper panel (z = -0.4375) at the lower-left corner + user offset
        poseStack.translate(-0.37d, -0.37d, -0.432d);
        poseStack.translate(data.getOffsetX(), data.getOffsetY(), 0.0d);

        // 1. White square backing plate
        float half = NO_PLATE_SIZE / 2.0f;
        renderQuad(poseStack, bufferSource, RenderType.entityTranslucent(CARRIAGE_NO_BG_TEXTURE),
                -half, -half, 0.0f, NO_PLATE_SIZE, NO_PLATE_SIZE, packedLight);

        // 2. Centered carriage number text inside the plate
        if (!content.isEmpty()) {
            int pixelW = font.width(content);
            int pixelH = Math.max(1, font.lineHeight);
            float targetH = NO_PLATE_SIZE * 0.65f;
            float maxW = NO_PLATE_SIZE * 0.82f;
            float scaleY = targetH / (float) pixelH;
            float scaleX = Math.min(scaleY, maxW / (float) Math.max(1, pixelW));

            poseStack.pushPose();
            poseStack.translate(0.0f, 0.0f, 0.002f);
            poseStack.scale(scaleX, -scaleY, 1.0f);
            font.drawInBatch(
                    content,
                    -pixelW / 2.0f,
                    -pixelH / 2.0f,
                    argb,
                    false,
                    poseStack.last().pose(),
                    bufferSource,
                    Font.DisplayMode.NORMAL,
                    0,
                    packedLight
            );
            poseStack.popPose();
        }

        poseStack.popPose();
    }

    private static void renderQuad(
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            RenderType renderType,
            float x,
            float y,
            float z,
            float width,
            float height,
            int packedLight
    ) {
        Matrix4f matrix = poseStack.last().pose();
        VertexConsumer consumer = bufferSource.getBuffer(renderType);
        float x2 = x + width;
        float y2 = y + height;

        // Top-left 1/8 x 1/8 sprite of carriage_no_sign_texture.png is the framed white square plate
        float u0 = 0.0f, v0 = 0.0f, u1 = 0.125f, v1 = 0.125f;

        consumer.addVertex(matrix, x, y2, z).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x2, y2, z).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x2, y, z).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x, y, z).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);

        consumer.addVertex(matrix, x, y, z).setColor(255, 255, 255, 255).setUv(u0, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, -1.0f);
        consumer.addVertex(matrix, x2, y, z).setColor(255, 255, 255, 255).setUv(u1, v1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, -1.0f);
        consumer.addVertex(matrix, x2, y2, z).setColor(255, 255, 255, 255).setUv(u1, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, -1.0f);
        consumer.addVertex(matrix, x, y2, z).setColor(255, 255, 255, 255).setUv(u0, v0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, -1.0f);
    }
}
