package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.lattice.rendering.models.mc.backend.ui.ModelPreviewWidget;
import net.minecraft.client.gui.components.Renderable;

import javax.annotation.Nullable;

/**
 * Screen-side mounting point for the Lattice preview widget owned by
 * {@link KuayueCreativeTabUi}.
 *
 * <p>The creative inventory screen adds the Lattice {@link ModelPreviewWidget} above the
 * LDLib2 panel and keeps the preview overlay (empty/error hint and inspected block card) above
 * the preview widget. Implemented by the creative inventory screen mixin.</p>
 */
public interface KuayueCreativePreviewHost {

    /**
     * Replaces the mounted Lattice preview widget while preserving the render order above the
     * LDLib2 panel and below the preview overlay. Passing {@code null} removes the widget.
     */
    void kuayueos$setPreviewWidget(@Nullable ModelPreviewWidget widget);

    /**
     * Replaces the overlay rendered above the preview widget. Passing {@code null} removes it.
     */
    void kuayueos$setPreviewOverlay(@Nullable Renderable overlay);
}
