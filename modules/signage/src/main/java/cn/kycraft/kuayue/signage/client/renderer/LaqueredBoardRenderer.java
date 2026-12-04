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
 * Uses a single unified local coordinate system ({@code width = 1.3}, {@code height = 0.23},
 * centered at {@code (0, 0)} on the panel's exterior face) so background, stripes, logo,
 * and all 7 text slots stay strictly aligned.
 */
public final class LaqueredBoardRenderer {

    private static final ResourceLocation WHITE_BG_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "textures/laquered_board/1px_1px_white_bg.png");
    private static final ResourceLocation LOGO_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "textures/laquered_board/laquered_board_logo.png");

    private static final float BOARD_W = 1.30f;
    private static final float BOARD_H = 0.23f;
    private static final float HALF_W = BOARD_W / 2.0f;
    private static final float HALF_H = BOARD_H / 2.0f;

    private static final float STRIPE_W = 0.50f;
    private static final float STRIPE_H = 0.07f;
    private static final float LOGO_SIZE = 0.145f;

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
        render(blockEntity.getBlockState(), blockEntity.getPanelData(), font, poseStack, bufferSource, packedLight);
    }

    public static void render(
            BlockState state,
            net.minecraft.nbt.CompoundTag panelData,
            Font font,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        LaqueredBoardData data = LaqueredBoardData.fromTag(panelData);

        int boardColor = data.getColor() & 0xFFFFFF;
        int alphaByte = Math.clamp(Math.round(data.getAlpha() * 255.0f), 0, 255);
        int stripeR = (boardColor >> 16) & 0xFF;
        int stripeG = (boardColor >> 8) & 0xFF;
        int stripeB = boardColor & 0xFF;

        poseStack.pushPose();

        // Center on block and rotate to panel facing
        poseStack.translate(0.5d, 0.5d, 0.5d);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            float yRot = -state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
        }

        // TrainPanelShapes places the panel at local z in [-0.5625, -0.4375] with its exterior face at z = -0.4375 facing +Z (FACING)
        poseStack.translate(0.0d, 0.12d, -0.432d);
        poseStack.translate(data.getOffsetX(), data.getOffsetY(), 0.0d);

        // 1. White board background: [-0.65, +0.65] x [-0.115, +0.115]
        renderQuad(poseStack, bufferSource, RenderType.entityTranslucent(WHITE_BG_TEXTURE),
                -HALF_W, -HALF_H, 0.0f, BOARD_W, BOARD_H,
                255, 255, 255, 255, packedLight);

        // 2. Left & right colored stripes along the bottom
        renderQuad(poseStack, bufferSource, RenderType.entityTranslucent(WHITE_BG_TEXTURE),
                -HALF_W, -HALF_H, 0.0015f, STRIPE_W, STRIPE_H,
                stripeR, stripeG, stripeB, alphaByte, packedLight);
        renderQuad(poseStack, bufferSource, RenderType.entityTranslucent(WHITE_BG_TEXTURE),
                HALF_W - STRIPE_W, -HALF_H, 0.0015f, STRIPE_W, STRIPE_H,
                stripeR, stripeG, stripeB, alphaByte, packedLight);

        // 3. Center railway logo
        float logoX = -LOGO_SIZE / 2.0f;
        float logoY = -HALF_H + STRIPE_H + 0.008f;
        renderQuad(poseStack, bufferSource, RenderType.entityTranslucent(LOGO_TEXTURE),
                logoX, logoY, 0.0015f, LOGO_SIZE, LOGO_SIZE,
                255, 255, 255, 255, packedLight);

        // 4. Text layer (slightly in front of stripes/logo at z = +0.003, facing +Z outward)
        float textZ = 0.003f;
        float topCenterY = (-HALF_H + STRIPE_H + HALF_H) / 2.0f;
        float bottomCenterY = -HALF_H + STRIPE_H / 2.0f;
        float leftCenterX = -HALF_W + STRIPE_W / 2.0f;
        float rightCenterX = HALF_W - STRIPE_W / 2.0f;

        // Left & right Chinese destinations
        drawFittedCenteredText(font, safe(data.getLeftTop()), TEXT_BLACK,
                leftCenterX, topCenterY, textZ, STRIPE_W - 0.04f, 0.115f,
                poseStack, bufferSource, packedLight);
        drawFittedCenteredText(font, safe(data.getRightTop()), TEXT_BLACK,
                rightCenterX, topCenterY, textZ, STRIPE_W - 0.04f, 0.115f,
                poseStack, bufferSource, packedLight);

        // Left & right Pinyin on colored stripes
        drawFittedCenteredText(font, safe(data.getLeftBottom()), TEXT_WHITE,
                leftCenterX, bottomCenterY, textZ, STRIPE_W - 0.04f, 0.052f,
                poseStack, bufferSource, packedLight);
        drawFittedCenteredText(font, safe(data.getRightBottom()), TEXT_WHITE,
                rightCenterX, bottomCenterY, textZ, STRIPE_W - 0.04f, 0.052f,
                poseStack, bufferSource, packedLight);

        // Train number under the logo
        float centerBandW = BOARD_W - STRIPE_W * 2.0f;
        drawFittedCenteredText(font, safe(data.getTrainNumber()), TEXT_BLACK,
                0.0f, bottomCenterY, textZ, centerBandW - 0.02f, 0.055f,
                poseStack, bufferSource, packedLight);

        // Left & right train levels flanking the logo (multi-character, uniform aspect ratio)
        float sideSlotW = (centerBandW - LOGO_SIZE) / 2.0f;
        float leftLevelX = -LOGO_SIZE / 2.0f - sideSlotW / 2.0f;
        float rightLevelX = LOGO_SIZE / 2.0f + sideSlotW / 2.0f;
        float levelY = logoY + LOGO_SIZE * 0.80f;
        drawFittedCenteredText(font, safe(data.getLeftTrainLevel()), TEXT_BLACK,
                leftLevelX, levelY, textZ, Math.max(0.05f, sideSlotW - 0.01f), 0.052f, true,
                poseStack, bufferSource, packedLight);
        drawFittedCenteredText(font, safe(data.getRightTrainLevel()), TEXT_BLACK,
                rightLevelX, levelY, textZ, Math.max(0.05f, sideSlotW - 0.01f), 0.052f, true,
                poseStack, bufferSource, packedLight);

        poseStack.popPose();
    }

    private static void drawFittedCenteredText(
            Font font,
            String text,
            int argbColor,
            float centerX,
            float centerY,
            float z,
            float maxWidth,
            float targetHeight,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        drawFittedCenteredText(font, text, argbColor, centerX, centerY, z, maxWidth, targetHeight, false, poseStack, bufferSource, packedLight);
    }

    private static void drawFittedCenteredText(
            Font font,
            String text,
            int argbColor,
            float centerX,
            float centerY,
            float z,
            float maxWidth,
            float targetHeight,
            boolean uniformScale,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        if (text.isEmpty()) {
            return;
        }
        int pixelW = font.width(text);
        int pixelH = Math.max(1, font.lineHeight);
        if (pixelW <= 0) {
            return;
        }
        float scaleY = targetHeight / (float) pixelH;
        float scaleX = Math.min(scaleY, maxWidth / (float) pixelW);
        if (uniformScale) {
            scaleY = scaleX;
        }

        poseStack.pushPose();
        poseStack.translate(centerX, centerY, z);
        // Flip Y for Minecraft Font rendering (which draws downward in +Y)
        poseStack.scale(scaleX, -scaleY, 1.0f);
        font.drawInBatch(
                text,
                -pixelW / 2.0f,
                -pixelH / 2.0f,
                argbColor,
                false,
                poseStack.last().pose(),
                bufferSource,
                Font.DisplayMode.NORMAL,
                0,
                packedLight
        );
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
            int r,
            int g,
            int b,
            int a,
            int packedLight
    ) {
        Matrix4f matrix = poseStack.last().pose();
        VertexConsumer consumer = bufferSource.getBuffer(renderType);
        float x2 = x + width;
        float y2 = y + height;

        // Front face (facing -Z exterior)
        consumer.addVertex(matrix, x, y2, z).setColor(r, g, b, a).setUv(0.0f, 0.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, -1.0f);
        consumer.addVertex(matrix, x2, y2, z).setColor(r, g, b, a).setUv(1.0f, 0.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, -1.0f);
        consumer.addVertex(matrix, x2, y, z).setColor(r, g, b, a).setUv(1.0f, 1.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, -1.0f);
        consumer.addVertex(matrix, x, y, z).setColor(r, g, b, a).setUv(0.0f, 1.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, -1.0f);

        // Back face (double-sided safety)
        consumer.addVertex(matrix, x, y, z).setColor(r, g, b, a).setUv(0.0f, 1.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x2, y, z).setColor(r, g, b, a).setUv(1.0f, 1.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x2, y2, z).setColor(r, g, b, a).setUv(1.0f, 0.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
        consumer.addVertex(matrix, x, y2, z).setColor(r, g, b, a).setUv(0.0f, 0.0f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(0.0f, 0.0f, 1.0f);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
