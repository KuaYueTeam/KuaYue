package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageSurface;
import cn.kycraft.kuayue.spi.signage.client.SignageClientSpi;
import cn.kycraft.kuayue.spi.signage.client.SignageRenderContext;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the document on the existing host, including in Create virtual worlds.
 * Delegates sign-layer drawing to the client-only {@link SignageClientSpi}.
 */
public class TrainPanelSignageRenderer implements BlockEntityRenderer<BlockEntity> {

    private final Font font;

    public TrainPanelSignageRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
    }

    @Override
    public boolean shouldRender(BlockEntity blockEntity, Vec3 cameraPosition) {
        return blockEntity instanceof PanelSignage.Holder holder
                && holder.signage().snapshot().document() != null
                && BlockEntityRenderer.super.shouldRender(blockEntity, cameraPosition);
    }

    @Override
    public AABB getRenderBoundingBox(BlockEntity blockEntity) {
        return new AABB(blockEntity.getBlockPos()).inflate(1.0);
    }

    @Override
    public void render(
            BlockEntity blockEntity,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            int packedOverlay
    ) {
        if (!(blockEntity instanceof PanelSignage.Holder holder)) {
            return;
        }
        SignageDocument document = holder.signage().snapshot().document();
        if (document == null) {
            return;
        }
        BlockState state = blockEntity.getBlockState();
        Direction facing = state.hasProperty(TrainPanelBlock.FACING)
                ? state.getValue(TrainPanelBlock.FACING)
                : Direction.NORTH;
        SignageClientSpi.render(
                document,
                SignageSurface.exterior(facing),
                new SignageRenderContext(state, font, poseStack, bufferSource, packedLight, packedOverlay)
        );
    }
}
