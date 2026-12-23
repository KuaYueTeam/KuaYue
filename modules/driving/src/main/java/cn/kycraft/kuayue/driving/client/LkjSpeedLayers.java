package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;
import static cn.kycraft.kuayue.driving.LkjSpeedPlot.*;

import cn.kycraft.kuayue.driving.LkjPlotAxis;
import cn.kycraft.kuayue.driving.LkjSpeedPlot;

import net.minecraft.client.gui.GuiGraphics;

/** Drawn underneath the route, train, status indicators and dialogs. */
final class LkjSpeedLayers {
    private static final int RED = 0xfffc0000, GREEN = 0xff00fc00;

    static void draw(GuiGraphics g, LkjSpeedPlot plot) {
        int band = plot.warning().color();
        if (band != 0)
            for (var segment : plot.control()) {
                if (!segment.platform()) continue;
                int top = segment.y() + 3;
                if (top <= BOTTOM)
                    fill(g, segment.left(), top, segment.right() - segment.left(),
                            Math.min(7, BOTTOM + 1 - top), band);
            }
        for (var segment : plot.control()) stroke(g, segment, RED);
        for (var segment : plot.actual()) stroke(g, segment, GREEN);
        if (plot.warning().magnify()) ruler(g, plot);
    }

    private static void stroke(GuiGraphics g, Line s, int color) {
        if (s.y() == s.endY())
            fill(g, s.left(), s.y(), s.right() - s.left(), Math.min(2, BOTTOM + 1 - s.y()), color);
        else if (s.left() == s.right())
            fill(g, s.left(), Math.min(s.y(), s.endY()), 1, Math.abs(s.y() - s.endY()) + 1, color);
        else line(g, s.left(), s.y(), s.right(), s.endY(), color);
    }

    private static void ruler(GuiGraphics g, LkjSpeedPlot plot) {
        int x = LkjPlotAxis.LEFT + 1;
        int red = Math.clamp(plot.headY(), TOP + 35, BOTTOM - 58);
        int top = red - 35, bottom = red + 57;
        fill(g, x, top, 50, bottom - top, BLACK);
        fill(g, x, top + 2, 15, bottom - top - 4, 0xff808080);
        for (int step = -3; step <= 5; step++)
            fill(g, x + (step == 0 ? 0 : 6), red + step * 10, step == 0 ? 15 : 9, 1, BLACK);
        var warning = plot.warning();
        if (warning.color() != 0)
            fill(g, x + 15, red + 20, 33, (warning.warningRange() - 2) * 10, warning.color());
        fill(g, x + 15, red, 33, 2, RED);
        int margin = warning.margin();
        int green = red + Math.clamp(margin, -3, 5) * 10;
        fill(g, x + 15, green, 33, 1, GREEN);
        if (margin > 0) {
            int size = Math.min(18, margin * 10 - 2);
            centered(g, Integer.toString(margin), x + 15, green - size, 33, size, RED);
        }
        fill(g, x + 48, top, 2, bottom - top, WHITE);
        fill(g, x, bottom, 50, 2, WHITE);
    }
}
