package cn.kycraft.kuayue.signage.client.renderer;

import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;

/**
 * Block entity renderer for {@link EditablePanelBlockEntity}, dispatching by {@code EditType}.
 */
public class EditablePanelBlockEntityRenderer implements BlockEntityRenderer<EditablePanelBlockEntity> {

    private final Font font;

    public EditablePanelBlockEntityRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
    }

    @Override
    public AABB getRenderBoundingBox(EditablePanelBlockEntity blockEntity) {
        return new AABB(blockEntity.getBlockPos()).inflate(1.0);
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
        // Assembled Create contraptions render via SignageMovementBehaviour#renderInContraption
        if (blockEntity.getLevel() instanceof VirtualRenderWorld) {
            return;
        }
        switch (blockEntity.getEditType()) {
            case LAQUERED -> LaqueredBoardRenderer.render(blockEntity, font, poseStack, bufferSource, packedLight);
            case TYPE -> CarriageTypeSignRenderer.render(blockEntity, font, poseStack, bufferSource, packedLight);
            case SPEED -> SimpleSignRenderer.renderSpeed(blockEntity, font, poseStack, bufferSource, packedLight);
            case NUM -> SimpleSignRenderer.renderCarriageNo(blockEntity, font, poseStack, bufferSource, packedLight);
            case NONE -> {
            }
        }
    }
}
