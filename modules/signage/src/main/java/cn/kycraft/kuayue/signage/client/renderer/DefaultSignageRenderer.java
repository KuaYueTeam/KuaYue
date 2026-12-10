package cn.kycraft.kuayue.signage.client.renderer;

import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageSurface;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import cn.kycraft.kuayue.spi.signage.client.SignageRenderContext;
import cn.kycraft.kuayue.spi.signage.client.SignageRenderer;
import net.minecraft.resources.ResourceLocation;

/**
 * Default {@link SignageRenderer} registered by {@code :modules:signage} into {@code core}'s
 * client SPI. Dispatches by {@link SignageDocument#typeId()}.
 */
public final class DefaultSignageRenderer implements SignageRenderer {

    @Override
    public void render(
            SignageDocument document,
            SignageSurface surface,
            SignageRenderContext context
    ) {
        ResourceLocation typeId = document.typeId();
        if (SignageTypes.LAQUERED_BOARD.equals(typeId)) {
            LaqueredBoardRenderer.render(
                    context.state(),
                    document.data(),
                    context.font(),
                    context.poseStack(),
                    context.bufferSource(),
                    context.packedLight()
            );
        } else if (SignageTypes.CARRIAGE_TYPE.equals(typeId)) {
            CarriageTypeSignRenderer.render(
                    context.state(),
                    document.data(),
                    context.font(),
                    context.poseStack(),
                    context.bufferSource(),
                    context.packedLight()
            );
        } else if (SignageTypes.SPEED_SIGN.equals(typeId)) {
            SimpleSignRenderer.renderSpeed(
                    context.state(),
                    document.data(),
                    context.font(),
                    context.poseStack(),
                    context.bufferSource(),
                    context.packedLight()
            );
        } else if (SignageTypes.CARRIAGE_NUMBER.equals(typeId)) {
            SimpleSignRenderer.renderCarriageNo(
                    context.state(),
                    document.data(),
                    context.font(),
                    context.poseStack(),
                    context.bufferSource(),
                    context.packedLight()
            );
        }
    }
}
