package cn.kycraft.kuayue.signage.client.renderer;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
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
 * 3D world renderer for a laquered board (水牌) attached to a {@code TrainPanelBlock}.
 * Mirrors the layout, proportions, and auto-centering/compression rules from NeoKuayue.
 */
public final class LaqueredBoardRenderer {

    private static final ResourceLocation WHITE_BG_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "textures/laquered_board/1px_1px_white_bg.png");
    private static final ResourceLocation LOGO_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "textures/laquered_board/laquered_board_logo.png");

    private static final int TEXT_BLACK = 0xFF0C0C0C;
    private static final int TEXT_WHITE = 0xFFFFFFFF;

    private LaqueredBoardRenderer() {
    }

    public static void render(
            EditablePanelBlockEntity blockEntity,
            Font font,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        BlockState state = blockEntity.getBlockState();
        LaqueredBoardData data = LaqueredBoardData.fromTag(blockEntity.getPanelData());

        String leftTop = safe(data.getLeftTop());
        String leftBottom = safe(data.getLeftBottom());
        String rightTop = safe(data.getRightTop());
        String rightBottom = safe(data.getRightBottom());
        String trainNumber = safe(data.getTrainNumber());
        String leftLevel = firstChar(safe(data.getLeftTrainLevel()));
        String rightLevel = firstChar(safe(data.getRightTrainLevel()));

        int boardColor = data.getColor() & 0xFFFFFF;
        int alphaByte = Math.clamp(Math.round(data.getAlpha() * 255.0f), 0, 255);
        int stripeR = (boardColor >> 16) & 0xFF;
        int stripeG = (boardColor >> 8) & 0xFF;
        int stripeB = boardColor & 0xFF;

        float leftTopWidth = font.width(leftTop);
        float leftTopLen = leftTopWidth / 9.0f;
        float leftBottomWidth = font.width(leftBottom);
        float leftBottomLen = leftBottomWidth / 6.0f;
        float rightTopWidth = font.width(rightTop);
        float rightTopLen = rightTopWidth / 9.0f;
        float rightBottomWidth = font.width(rightBottom);
        float rightBottomLen = rightBottomWidth / 6.0f;
        float trainNumberWidth = font.width(trainNumber);
        float trainNumberLen = trainNumberWidth / 6.0f;
        float leftLevelLen = font.width(leftLevel) / 6.0f;
        float rightLevelLen = font.width(rightLevel) / 6.0f;

        poseStack.pushPose();

        // Center on block and rotate to panel facing
        poseStack.translate(0.5d, 0.5d, 0.5d);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            float yRot = -state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
        }

        // Move to panel surface and apply user offset
        poseStack.translate(0.0d, -0.3d, -0.406d);
        poseStack.translate(data.getOffsetX(), data.getOffsetY(), 0.0d);

        // 1. White background board (1.3 x 0.23)
        renderQuad(poseStack, bufferSource, WHITE_BG_TEXTURE,
                -1.15f, -0.71f, -0.52f, 1.3f, 0.23f,
                255, 255, 255, 255, packedLight);

        // 2. Left & right colored stripes (0.5 x 0.07 each)
        renderQuad(poseStack, bufferSource, WHITE_BG_TEXTURE,
                -1.15f, -0.558f, -0.519f, 0.5f, 0.07f,
                stripeR, stripeG, stripeB, alphaByte, packedLight);
        renderQuad(poseStack, bufferSource, WHITE_BG_TEXTURE,
                -0.35f, -0.558f, -0.519f, 0.5f, 0.07f,
                stripeR, stripeG, stripeB, alphaByte, packedLight);

        // 3. Center railway logo (0.168 x 0.168)
        renderQuad(poseStack, bufferSource, LOGO_TEXTURE,
                -0.58f, -0.7025f, -0.519f, 0.168f, 0.168f,
                255, 255, 255, 255, packedLight);

        // 4. Text layer
        float baseScale = 0.4f * 0.3f;
        poseStack.scale(baseScale, -baseScale, baseScale);
        poseStack.translate(0.0f, 0.0f, -0.2f);

        float leftBaseLine = -5.2f;
        float rightBaseLine = 1.5f;

        // Left destination (Chinese)
        poseStack.pushPose();
        applyTopTextTransform(poseStack, leftBaseLine, leftTopLen, leftTopWidth, 1.1f);
        drawText(font, leftTop, TEXT_BLACK, poseStack, bufferSource, packedLight);
        poseStack.popPose();

        // Right destination (Chinese)
        poseStack.pushPose();
        applyTopTextTransform(poseStack, rightBaseLine, rightTopLen, rightTopWidth, 1.0f);
        drawText(font, rightTop, TEXT_BLACK, poseStack, bufferSource, packedLight);
        poseStack.popPose();

        // Left destination (Pinyin)
        poseStack.pushPose();
        applyBottomTextTransform(poseStack, leftBaseLine, leftBottomLen, leftBottomWidth, 0.06f);
        drawText(font, leftBottom, TEXT_WHITE, poseStack, bufferSource, packedLight);
        poseStack.popPose();

        // Right destination (Pinyin)
        poseStack.pushPose();
        applyBottomTextTransform(poseStack, rightBaseLine, rightBottomLen, rightBottomWidth, 0.049f);
        drawText(font, rightBottom, TEXT_WHITE, poseStack, bufferSource, packedLight);
        poseStack.popPose();

        // Train number
        poseStack.pushPose();
        float trainNumberBaseLine = -1.0f;
        if (trainNumberLen < 13.0f) {
            float v = ((13.0f - trainNumberLen) * 0.15f) / 2.0f;
            poseStack.translate(trainNumberBaseLine + v, -4.4f, 0.049f);
            poseStack.scale(0.038f, 0.038f, 1.0f);
        } else {
            poseStack.translate(trainNumberBaseLine, -4.4f, 0.049f);
            float scaleX = trainNumberWidth > 0 ? 0.9f / trainNumberWidth : 0.038f;
            poseStack.scale(scaleX, 0.038f, 1.0f);
        }
        drawText(font, trainNumber, TEXT_BLACK, poseStack, bufferSource, packedLight);
        poseStack.popPose();

        // Left train level
        poseStack.pushPose();
        poseStack.translate(-0.2685f - leftLevelLen / 2.0f, -5.75f, 0.049f);
        poseStack.scale(0.05f, 0.055f, 1.0f);
        drawText(font, leftLevel, TEXT_BLACK, poseStack, bufferSource, packedLight);
        poseStack.popPose();

        // Right train level
        poseStack.pushPose();
        poseStack.translate(1.5f - rightLevelLen / 2.0f, -5.75f, 0.049f);
        poseStack.scale(0.05f, 0.055f, 1.0f);
        drawText(font, rightLevel, TEXT_BLACK, poseStack, bufferSource, packedLight);
        poseStack.popPose();

        poseStack.popPose();
    }

    private static void applyTopTextTransform(
            PoseStack poseStack,
            float baseLine,
            float charLength,
            float pixelWidth,
            float spacingFactor
    ) {
        if (charLength <= 4.0f) {
            float v = ((4.0f - charLength) * spacingFactor) / 2.0f;
            poseStack.translate(baseLine + v, -5.6f, 0.06f);
            poseStack.scale(0.098f, 0.098f, 1.0f);
        } else {
            poseStack.translate(baseLine, -5.6f, 0.06f);
            float scaleX = pixelWidth > 0 ? 3.8f / pixelWidth : 0.098f;
            poseStack.scale(scaleX, 0.098f, 1.0f);
        }
    }

    private static void applyBottomTextTransform(
            PoseStack poseStack,
            float baseLine,
            float charLength,
            float pixelWidth,
            float zOffset
    ) {
        if (charLength < 13.0f) {
            float v = ((13.0f - charLength) * 0.3f) / 2.0f;
            poseStack.translate(baseLine + v, -4.55f, zOffset);
            poseStack.scale(0.048f, 0.048f, 1.0f);
        } else {
            poseStack.translate(baseLine, -4.55f, zOffset);
            float scaleX = pixelWidth > 0 ? 3.8f / pixelWidth : 0.048f;
            poseStack.scale(scaleX, 0.048f, 1.0f);
        }
    }

    private static void drawText(
            Font font,
            String text,
            int argbColor,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        if (text.isEmpty()) {
            return;
        }
        font.drawInBatch(
                text,
                0.0f,
                0.0f,
                argbColor,
                false,
                poseStack.last().pose(),
                bufferSource,
                Font.DisplayMode.NORMAL,
                0,
                packedLight
        );
    }

    private static void renderQuad(
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            ResourceLocation texture,
            float x,
            float y,
            float z,
            float width,
            float height,
            int r,
            int g,
            int b,
            int a,
            int packedLight
    ) {
        Matrix4f matrix = poseStack.last().pose();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.text(texture));
        float x2 = x + width;
        float y2 = y + height;

        consumer.addVertex(matrix, x, y2, z).setColor(r, g, b, a).setUv(0.0f, 1.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x2, y2, z).setColor(r, g, b, a).setUv(1.0f, 1.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x2, y, z).setColor(r, g, b, a).setUv(1.0f, 0.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x, y, z).setColor(r, g, b, a).setUv(0.0f, 0.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String firstChar(String value) {
        return value.length() >= 2 ? value.substring(0, 1) : value;
    }
}
