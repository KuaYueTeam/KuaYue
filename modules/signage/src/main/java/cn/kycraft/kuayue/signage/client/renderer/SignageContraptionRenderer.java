package cn.kycraft.kuayue.signage.client.renderer;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.signage.block_entity.EditablePanelBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Client-only contraption renderer invoked by {@link cn.kycraft.kuayue.signage.contraption.SignageMovementBehaviour}.
 * Reads {@code edit_type} from {@code context.blockEntityData} (falling back to block state) and
 * translates into {@code context.localPos} inside the contraption's model-view space.
 */
public final class SignageContraptionRenderer {

    private SignageContraptionRenderer() {
    }

    public static void renderInContraption(
            MovementContext context,
            VirtualRenderWorld renderWorld,
            ContraptionMatrices matrices,
            MultiBufferSource buffer
    ) {
        BlockState state = context.state;
        if (state == null) {
            return;
        }

        TrainPanelProperties.EditType editType = resolveEditType(context, state);
        if (editType == TrainPanelProperties.EditType.NONE) {
            return;
        }

        CompoundTag panelData;
        if (context.blockEntityData != null && context.blockEntityData.contains(EditablePanelBlockEntity.TAG_DATA, CompoundTag.TAG_COMPOUND)) {
            panelData = context.blockEntityData.getCompound(EditablePanelBlockEntity.TAG_DATA);
        } else {
            panelData = EditablePanelBlockEntity.createDefaultData(editType, state);
        }

        int packedLight = LevelRenderer.getLightColor(renderWorld, context.localPos);
        if (packedLight == 0) {
            packedLight = LightTexture.FULL_BRIGHT;
        }

        Font font = Minecraft.getInstance().font;
        PoseStack poseStack = matrices.getModelViewProjection();
        poseStack.pushPose();
        poseStack.translate(context.localPos.getX(), context.localPos.getY(), context.localPos.getZ());
        switch (editType) {
            case LAQUERED -> LaqueredBoardRenderer.render(state, panelData, font, poseStack, buffer, packedLight);
            case TYPE -> CarriageTypeSignRenderer.render(state, panelData, font, poseStack, buffer, packedLight);
            case SPEED -> SimpleSignRenderer.renderSpeed(state, panelData, font, poseStack, buffer, packedLight);
            case NUM -> SimpleSignRenderer.renderCarriageNo(state, panelData, font, poseStack, buffer, packedLight);
            case NONE -> {
            }
        }
        poseStack.popPose();
    }

    private static TrainPanelProperties.EditType resolveEditType(MovementContext context, BlockState state) {
        if (context.blockEntityData != null
                && context.blockEntityData.contains(EditablePanelBlockEntity.TAG_EDIT_TYPE, CompoundTag.TAG_STRING)) {
            TrainPanelProperties.EditType fromNbt = TrainPanelProperties.EditType.fromString(
                    context.blockEntityData.getString(EditablePanelBlockEntity.TAG_EDIT_TYPE)
            );
            if (fromNbt != TrainPanelProperties.EditType.NONE) {
                return fromNbt;
            }
        }
        if (state.hasProperty(TrainPanelBlock.EDIT_TYPE)) {
            return state.getValue(TrainPanelBlock.EDIT_TYPE);
        }
        return TrainPanelProperties.EditType.NONE;
    }
}
