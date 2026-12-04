package cn.kycraft.kuayue.signage.client.renderer;

import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import cn.kycraft.kuayue.signage.data.SimpleSignData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * 3D world renderer for {@code EditType.SPEED} and {@code EditType.NUM} signage.
 */
public final class SimpleSignRenderer {

    private SimpleSignRenderer() {
    }

    public static void renderSpeed(
            EditablePanelBlockEntity blockEntity,
            Font font,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight
    ) {
        BlockState state = blockEntity.getBlockState();
        SimpleSignData data = SimpleSignData.fromTag(blockEntity.getPanelData(), SimpleSignData.createDefaultSpeed());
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
        BlockState state = blockEntity.getBlockState();
        SimpleSignData data = SimpleSignData.fromTag(blockEntity.getPanelData(), SimpleSignData.createDefaultNum());
        String content = data.getContent();
        if (content.isEmpty()) return;

        int argb = 0xFF000000 | (data.getColor() & 0xFFFFFF);
        float textWidth = font.width(content);

        poseStack.pushPose();
        poseStack.translate(0.5d, 0.5d, 0.5d);
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            float yRot = -state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            poseStack.mulPose(Axis.YP.rotationDegrees(yRot));
        }
        poseStack.translate(0.0d, -0.3d, -0.43d);
        poseStack.translate(data.getOffsetX(), data.getOffsetY(), 0.0d);
        float scale = 0.133f * 0.08f;
        poseStack.scale(scale, -scale, scale);
        poseStack.translate(-textWidth / 2.0f, -font.lineHeight / 2.0f, 0.0f);
        font.drawInBatch(content, 0.0f, 0.0f, argb, false, poseStack.last().pose(), bufferSource, Font.DisplayMode.NORMAL, 0, packedLight);
        poseStack.popPose();
    }
}
