package cn.kycraft.kuayue.overhead_line.pantograph.movement;

import org.jetbrains.annotations.Nullable;

/**
 * Static holder for the client-side contraption renderer hook. The common movement behaviour
 * calls {@link #renderer()} only from its client-only render method, and the client package
 * installs the renderer during client bootstrap; no client class is referenced from here.
 */
public final class PantographMovementRendering {
    @Nullable
    private static volatile PantographContraptionRenderer renderer;

    private PantographMovementRendering() {
    }

    public static void setRenderer(@Nullable PantographContraptionRenderer contraptionRenderer) {
        renderer = contraptionRenderer;
    }

    @Nullable
    public static PantographContraptionRenderer renderer() {
        return renderer;
    }

    public static boolean hasRenderer() {
        return renderer != null;
    }
}
