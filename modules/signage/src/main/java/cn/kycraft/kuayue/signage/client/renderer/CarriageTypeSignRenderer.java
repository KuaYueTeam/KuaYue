package cn.kycraft.kuayue.signage.client.renderer;

import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * 3D world renderer for carriage type signage ({@code EditType.TYPE}), e.g.
 * {@code 硬座车 / YINGZUOCHE  YZ 25B 345676}.
 *
 * <p>Uses a unified local coordinate system flush with the panel's exterior face
 * ({@code z = -0.432}, facing {@code +Z}) with clean A/B block composition so both
 * normal and {@code revert} layouts stay centered and never overlap.</p>
 */
public final class CarriageTypeSignRenderer {

    private static final float MAX_TOTAL_WIDTH = 1.28f;
    private static final float BLOCK_GAP = 0.06f;
    private static final float SUB_GAP = 0.025f;

    // Target heights in block units (1.0 = 1 block)
    private static final float H_ZH = 0.110f;      // data0: 硬座车
    private static final float H_PY = 0.058f;      // data1: YINGZUOCHE
    private static final float H_CODE = 0.185f;    // data2: YZ
    private static final float H_MODEL = 0.082f;   // data3: 25B (subscript)
    private static final float H_NUM = 0.185f;     // data4: 345676

    private CarriageTypeSignRenderer() {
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
        CarriageTypeSignData data = CarriageTypeSignData.fromTag(panelData);
        int argb = 0xFF000000 | (data.getColor() & 0xFFFFFF);
        boolean revert = data.isRevert();

        String zh = safe(data.getField(0));    // 硬座车
        String py = safe(data.getField(1));    // YINGZUOCHE
        String code = safe(data.getField(2));  // YZ
        String model = safe(data.getField(3)); // 25B
        String num = safe(data.getField(4));   // 345676

        int lineH = Math.max(1, font.lineHeight);
        float sZh = H_ZH / lineH;
        float sPy = H_PY / lineH;
        float sCode = H_CODE / lineH;
        float sModel = H_MODEL / lineH;
        float sNum = H_NUM / lineH;

        float wZh = font.width(zh) * sZh;
        float wPy = font.width(py) * sPy;
        float blockAW = Math.max(wZh, wPy);

        float wCode = font.width(code) * sCode;
        float wModel = font.width(model) * sModel;
        float wNum = font.width(num) * sNum;
        float blockBW = wCode
                + (wCode > 0 && wModel > 0 ? SUB_GAP : 0.0f) + wModel
                + ((wCode > 0 || wModel > 0) && wNum > 0 ? SUB_GAP * 1.4f : 0.0f) + wNum;

        float hasBothGap = (blockAW > 0 && blockBW > 0) ? BLOCK_GAP : 0.0f;
        float totalW = blockAW + hasBothGap + blockBW;
        if (totalW <= 0.0f) {
            return;
        }

        // Prevent overflow beyond panel width
        float fitScale = totalW > MAX_TOTAL_WIDTH ? (MAX_TOTAL_WIDTH / totalW) : 1.0f;

        poseStack.pushPose();
        poseStack.translate(0.5d, 0.5d, 0.5d);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            float yRot = -state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
        }

        // Flush with exterior face of bottom panel (z = -0.4375) facing +Z;
        // Y = -0.25 aligns with NeoKuayue 1.0's lower carriage-type band (-0.3 baseline)
        poseStack.translate(0.0d, -0.25d, -0.432d);
        poseStack.translate(data.getOffsetX(), data.getOffsetY(), 0.0d);
        poseStack.scale(fitScale, fitScale, 1.0f);

        float startX = -totalW / 2.0f;
        float blockAX = revert ? (startX + blockBW + hasBothGap) : startX;
        float blockBX = revert ? startX : (startX + blockAW + hasBothGap);

        // Block A: Chinese name on top, Pinyin below, horizontally centered within blockAW
        float blockACenterX = blockAX + blockAW / 2.0f;
        drawTextCentered(font, zh, argb, blockACenterX, 0.042f, sZh, poseStack, bufferSource, packedLight);
        drawTextCentered(font, py, argb, blockACenterX, -0.055f, sPy, poseStack, bufferSource, packedLight);

        // Block B: [YZ] [25B subscript] [345676]
        float cursorX = blockBX;
        if (wCode > 0) {
            drawTextLeft(font, code, argb, cursorX, 0.0f, sCode, poseStack, bufferSource, packedLight);
            cursorX += wCode + SUB_GAP;
        }
        if (wModel > 0) {
            drawTextLeft(font, model, argb, cursorX, -0.052f, sModel, poseStack, bufferSource, packedLight);
            cursorX += wModel + SUB_GAP * 1.4f;
        }
        if (wNum > 0) {
            drawTextLeft(font, num, argb, cursorX, 0.0f, sNum, poseStack, bufferSource, packedLight);
        }

        poseStack.popPose();
    }

    private static void drawTextCentered(
            Font font,
            String text,
            int argb,
            float centerX,
            float centerY,
            float scale,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        if (text.isEmpty()) return;
        int pixelW = font.width(text);
        int pixelH = Math.max(1, font.lineHeight);
        poseStack.pushPose();
        poseStack.translate(centerX, centerY, 0.0f);
        poseStack.scale(scale, -scale, 1.0f);
        font.drawInBatch(text, -pixelW / 2.0f, -pixelH / 2.0f, argb, false, poseStack.last().pose(), bufferSource, Font.DisplayMode.NORMAL, 0, packedLight);
        poseStack.popPose();
    }

    private static void drawTextLeft(
            Font font,
            String text,
            int argb,
            float leftX,
            float centerY,
            float scale,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        if (text.isEmpty()) return;
        int pixelH = Math.max(1, font.lineHeight);
        poseStack.pushPose();
        poseStack.translate(leftX, centerY, 0.0f);
        poseStack.scale(scale, -scale, 1.0f);
        font.drawInBatch(text, 0.0f, -pixelH / 2.0f, argb, false, poseStack.last().pose(), bufferSource, Font.DisplayMode.NORMAL, 0, packedLight);
        poseStack.popPose();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
