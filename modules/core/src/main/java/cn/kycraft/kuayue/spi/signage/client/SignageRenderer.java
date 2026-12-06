package cn.kycraft.kuayue.spi.signage.client;

import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageSurface;

/**
 * Client-only SPI in {@code core}. Signage modules implement this; host renderers call it
 * to draw the sign layer on top of their own block geometry.
 */
public interface SignageRenderer {

    void render(
            SignageDocument document,
            SignageSurface surface,
            SignageRenderContext context
    );
}
