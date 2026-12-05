package cn.kycraft.kuayue.spi.signage.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;

/**
 * Client-only render context passed to {@link SignageRenderer#render}.
 */
public record SignageRenderContext(
        BlockState state,
        Font font,
        PoseStack poseStack,
        MultiBufferSource bufferSource,
        int packedLight,
        int packedOverlay
) {
    public SignageRenderContext {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(font, "font");
        Objects.requireNonNull(poseStack, "poseStack");
        Objects.requireNonNull(bufferSource, "bufferSource");
    }
}
