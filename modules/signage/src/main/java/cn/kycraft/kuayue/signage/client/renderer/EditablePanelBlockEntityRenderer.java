package cn.kycraft.kuayue.signage.client.renderer;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;

/**
 * Block entity renderer for {@link EditablePanelBlockEntity}, dispatching by {@code EditType}.
 */
public class EditablePanelBlockEntityRenderer implements BlockEntityRenderer<EditablePanelBlockEntity> {

    private final Font font;

    public EditablePanelBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
    }

    @Override
    public void render(
            EditablePanelBlockEntity blockEntity,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            int packedOverlay
    ) {
        if (blockEntity.getEditType() == TrainPanelProperties.EditType.LAQUERED) {
            LaqueredBoardRenderer.render(blockEntity, font, poseStack, bufferSource, packedLight);
        }
    }
}
