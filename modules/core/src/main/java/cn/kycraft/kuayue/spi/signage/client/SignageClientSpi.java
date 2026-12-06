package cn.kycraft.kuayue.spi.signage.client;

import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageSurface;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-only registry for {@link SignageRenderer} implementations in {@code :modules:core}.
 */
public final class SignageClientSpi {

    private static final List<SignageRenderer> RENDERERS = new CopyOnWriteArrayList<>();

    private SignageClientSpi() {
    }

    public static void registerRenderer(SignageRenderer renderer) {
        Objects.requireNonNull(renderer, "renderer");
        if (!RENDERERS.contains(renderer)) {
            RENDERERS.add(renderer);
        }
    }

    public static void unregisterRenderer(SignageRenderer renderer) {
        RENDERERS.remove(renderer);
    }

    public static void render(
            SignageDocument document,
            SignageSurface surface,
            SignageRenderContext context
    ) {
        if (document == null || surface == null || context == null) {
            return;
        }
        for (SignageRenderer renderer : RENDERERS) {
            renderer.render(document, surface, context);
        }
    }
}
