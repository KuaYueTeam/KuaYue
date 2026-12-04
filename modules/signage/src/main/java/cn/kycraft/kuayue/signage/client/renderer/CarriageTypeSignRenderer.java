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
 * 3D world renderer for carriage type signage ({@code EditType.TYPE}),
 * mirroring NeoKuayue's {@code CARRIAGE_TYPE_RENDER}.
 */
public final class CarriageTypeSignRenderer {

    private CarriageTypeSignRenderer() {
    }

    public static void render(
            EditablePanelBlockEntity blockEntity,
            Font font,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        BlockState state = blockEntity.getBlockState();
        CarriageTypeSignData data = CarriageTypeSignData.fromTag(blockEntity.getPanelData());
        int argb = 0xFF000000 | (data.getColor() & 0xFFFFFF);
        boolean revert = data.isRevert();

        String f0 = data.getField(0); // 硬座车
        String f1 = data.getField(1); // YINGZUOCHE
        String f2 = data.getField(2); // YZ
        String f3 = data.getField(3); // 25B
        String f4 = data.getField(4); // 345676

        float size0 = font.width(f0) * 0.13f;
        float size1 = font.width(f1) * 0.08f;
        float size2 = font.width(f2) * 0.23f;
        float size3 = font.width(f3) * 0.12f;
        float size4 = font.width(f4) * 0.30f;

        poseStack.pushPose();
        poseStack.translate(0.5d, 0.5d, 0.5d);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            float yRot = -state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
        }
        poseStack.translate(0.0d, 0.12d, -0.432d);
        poseStack.translate(data.getOffsetX(), data.getOffsetY(), 0.0d);

        if (revert) {
            poseStack.translate(0.4d - size1 * 0.133f * 0.5f, 0.0d, 0.0d);
        } else {
            poseStack.translate(-0.4d, 0.0d, 0.0d);
        }

        float standard = 0.133f * 0.55f;
        poseStack.scale(standard, -standard, standard);

        poseStack.scale(0.08f, 0.08f, 1.0f);
        drawText(font, f1, argb, poseStack, bufferSource, packedLight);
        poseStack.scale(12.5f, 12.5f, 1.0f);

        poseStack.translate((size1 - size0) / 2.0f, -1.7f, 0.0f);
        poseStack.scale(0.13f, 0.18f, 1.0f);
        drawText(font, f0, argb, poseStack, bufferSource, packedLight);
        poseStack.scale(7.6923076924f, 5.555555555555f, 1.0f);

        if (revert) {
            poseStack.translate(-size2 - size4 - size3 - 1.0f, 0.0f, 0.0f);
        } else {
            poseStack.translate(size1, 0.0f, 0.0f);
        }

        poseStack.scale(0.23f, 0.32f, 1.0f);
        drawText(font, f2, argb, poseStack, bufferSource, packedLight);
        poseStack.scale(4.347826086956f, 3.125f, 1.0f);

        poseStack.translate(size2, 1.6f, 0.0f);
        poseStack.scale(0.12f, 0.12f, 1.0f);
        drawText(font, f3, argb, poseStack, bufferSource, packedLight);
        poseStack.scale(8.333333333333f, 8.333333333333f, 1.0f);

        poseStack.translate(size3 + 1.0f, -1.6f, 0.0f);
        poseStack.scale(0.26f, 0.32f, 1.0f);
        drawText(font, f4, argb, poseStack, bufferSource, packedLight);

        poseStack.popPose();
    }

    private static void drawText(
            Font font,
            String text,
            int argb,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        if (text == null || text.isEmpty()) return;
        font.drawInBatch(text, 0.0f, 0.0f, argb, false, poseStack.last().pose(), bufferSource, Font.DisplayMode.NORMAL, 0, packedLight);
    }
}
