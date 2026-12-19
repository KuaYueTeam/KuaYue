package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.LkjPlotAxis;
import cn.kycraft.kuayue.driving.LkjRouteView;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Position and initialized length, drawn inside the existing supersampled plot. */
final class LkjTrainPosition {
    private static final ResourceLocation ATLAS =
            ResourceLocation.parse("kuayue:textures/gui/lkj2000/devices.png");
    private static final int YELLOW = 0xfffff433;

    static void draw(GuiGraphics g, LkjRouteView route) {
        LkjPlotAxis.train(route)
                .ifPresent(
                        span -> {
                            // Draw after the route layers so all three strips retain their common
                            // reference.
                            fill(g, span.head(), 79, 1, 486, YELLOW);
                            // NeoKuayue MainEntry.tsx: blue body UV (64,3,8,1), hollow triangular
                            // head UV (64,4,4,4). Keep those assets; only the metre conversion
                            // changes.
                            int noseWidth = 6;
                            int bodyWidth = Math.max(0, span.head() - noseWidth - span.bodyStart());
                            if (bodyWidth > 0)
                                g.blit(
                                        ATLAS,
                                        span.bodyStart(),
                                        441,
                                        bodyWidth,
                                        6,
                                        64,
                                        3,
                                        8,
                                        1,
                                        256,
                                        256);
                            // The fixed head symbol is an icon, like the route signal heads; its
                            // width
                            // does not replace the initialized body's metre extent.
                            g.blit(
                                    ATLAS,
                                    span.head() - noseWidth,
                                    441,
                                    noseWidth,
                                    6,
                                    64,
                                    4,
                                    4,
                                    4,
                                    256,
                                    256);
                        });
    }
}
