package cn.kycraft.kuayue.parts.core.panel.signage;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageSurface;
import cn.kycraft.kuayue.spi.signage.client.SignageClientSpi;
import cn.kycraft.kuayue.spi.signage.client.SignageRenderContext;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/**
 * Host block entity renderer for {@link TrainPanelSignageBlockEntity}.
 * Delegates sign-layer drawing to the client-only {@link SignageClientSpi}.
 */
public class TrainPanelSignageRenderer implements BlockEntityRenderer<TrainPanelSignageBlockEntity> {

    private final Font font;

    public TrainPanelSignageRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
    }

    @Override
    public AABB getRenderBoundingBox(TrainPanelSignageBlockEntity blockEntity) {
        return new AABB(blockEntity.getBlockPos()).inflate(1.0);
    }

    @Override
    public void render(
            TrainPanelSignageBlockEntity blockEntity,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            int packedOverlay
    ) {
        if (blockEntity.getLevel() instanceof VirtualRenderWorld) {
            return;
        }
        SignageDocument document = blockEntity.getDocument();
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
