package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.LkjStatusIndicators;

import net.minecraft.client.gui.GuiGraphics;

import java.util.List;

/** Raised status cells, sampled from the approved 640×480 original screenshots. */
final class LkjStatusBadges {
    private static final int SURROUND = 0xff707070, LIGHT = 0xffffffff, DARK = 0xff000000;

    static void draw(GuiGraphics g, List<LkjStatusIndicators.Cell> cells) {
        // Include the grey between cells and the separate right-side outer frame.
        box(g, 596, 63, 638, 460, SURROUND);
        box(g, 636, 63, 637, 460, LIGHT);
        box(g, 637, 63, 638, 460, DARK);
        for (int index = 0; index < cells.size(); index++) {
            var cell = cells.get(index);
            int top = LkjStatusIndicators.referenceTop(index);
            int height = index == 12 || index == 13 ? 35 : 21;
            // Black right/bottom, white top/left. Active fill never paints over either edge.
            box(g, 599, top, 635, top + height, DARK);
            box(g, 600, top + 1, 634, top + height - 1, cell.palette().background);
            box(g, 599, top, 634, top + 1, LIGHT);
            box(g, 599, top + 1, 600, top + height - 1, LIGHT);
            String[] rows = cell.text().split("\n");
            fit(
                    g,
                    rows[0],
                    pixel(600),
                    pixel(top + 3),
                    pixel(634) - pixel(600),
                    20,
                    cell.palette().text);
            if (rows.length > 1)
                centered(
                        g,
                        rows[1],
                        pixel(600),
                        pixel(top + 20),
                        pixel(634) - pixel(600),
                        16,
                        cell.palette().text);
        }
    }

    private static int pixel(int reference) {
        return (int) Math.round(reference * 1.25);
    }

    private static void box(GuiGraphics g, int left, int top, int right, int bottom, int color) {
        // Map each boundary independently: a source pixel may occupy one or two native pixels.
        g.fill(pixel(left), pixel(top), pixel(right), pixel(bottom), color);
    }
}
