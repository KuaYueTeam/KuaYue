package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageSurface;
import cn.kycraft.kuayue.spi.signage.client.SignageClientSpi;
import cn.kycraft.kuayue.spi.signage.client.SignageRenderContext;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.contraptions.render.ContraptionMatrices;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Client-only contraption renderer for {@link TrainPanelSignageMovementBehaviour}.
 */
public final class TrainPanelSignageContraptionRenderer {

    private TrainPanelSignageContraptionRenderer() {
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
        ResourceLocation typeId = resolveSignageType(context, state);
        if (typeId == null) {
            return;
        }
        CompoundTag data = (context.blockEntityData != null
                && context.blockEntityData.contains(TrainPanelSignageBlockEntity.TAG_DATA, CompoundTag.TAG_COMPOUND))
                ? context.blockEntityData.getCompound(TrainPanelSignageBlockEntity.TAG_DATA)
                : new CompoundTag();

        int packedLight = LevelRenderer.getLightColor(renderWorld, context.localPos);
        if (packedLight == 0) {
            packedLight = LightTexture.FULL_BRIGHT;
        }

        Direction facing = state.hasProperty(TrainPanelBlock.FACING)
                ? state.getValue(TrainPanelBlock.FACING)
                : Direction.NORTH;
        Font font = Minecraft.getInstance().font;
        PoseStack poseStack = matrices.getModelViewProjection();
        poseStack.pushPose();
        poseStack.translate(context.localPos.getX(), context.localPos.getY(), context.localPos.getZ());
        SignageClientSpi.render(
                new SignageDocument(typeId, data),
                SignageSurface.exterior(facing),
                new SignageRenderContext(state, font, poseStack, buffer, packedLight, OverlayTexture.NO_OVERLAY)
        );
        poseStack.popPose();
    }

    @Nullable
    private static ResourceLocation resolveSignageType(MovementContext context, BlockState state) {
        if (context.blockEntityData != null) {
            if (context.blockEntityData.contains(TrainPanelSignageBlockEntity.TAG_SIGNAGE_TYPE, CompoundTag.TAG_STRING)) {
                ResourceLocation parsed = ResourceLocation.tryParse(
                        context.blockEntityData.getString(TrainPanelSignageBlockEntity.TAG_SIGNAGE_TYPE)
                );
                if (parsed != null) {
                    return parsed;
                }
            }
            if (context.blockEntityData.contains(TrainPanelSignageBlockEntity.TAG_EDIT_TYPE, CompoundTag.TAG_STRING)) {
                ResourceLocation fromLegacy = TrainPanelSignageBlockEntity.editTypeToSignageType(
                        TrainPanelProperties.EditType.fromString(
                                context.blockEntityData.getString(TrainPanelSignageBlockEntity.TAG_EDIT_TYPE)
                        )
                );
                if (fromLegacy != null) {
                    return fromLegacy;
                }
            }
        }
        if (state.hasProperty(TrainPanelBlock.EDIT_TYPE)) {
            return TrainPanelSignageBlockEntity.editTypeToSignageType(state.getValue(TrainPanelBlock.EDIT_TYPE));
        }
        return null;
    }
}
