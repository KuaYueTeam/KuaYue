package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.Locale;

/** All strips and symbols share the same host-relative metre axis. */
final class LkjRouteLayers {
    private static final ResourceLocation ATLAS =
            ResourceLocation.parse("kuayue:textures/gui/lkj2000/devices.png");
    private static final int INK = 0xff5454fc;

    static int x(double meters) {
        return LkjPlotAxis.x(meters);
    }

    static void draw(GuiGraphics g, LkjRouteView route, LkjCabSignal signal, long tick) {
        for (var f : route.features()) {
            int a = Math.max(45, x(f.from())), b = Math.min(746, x(f.to()));
            if (b < 45 || a > 746) continue;
            switch (f.kind()) {
                case SIGNAL_ENTRY, SIGNAL_EXIT, SIGNAL_BLOCK, SIGNAL_CHAIN -> {
                    drawSignal(g, f, route.currentSignal(f) ? signal : LkjCabSignal.NONE, tick);
                }
                case STATION -> {
                    if (x(f.from()) < 45 || x(f.from()) > 746) continue;
                    int center = x(f.from());
                    // Approved reference: circle bounds y=65..81, name to its left.
                    // Scale only our existing sprite; station data and pole X stay unchanged.
                    g.blit(ATLAS, center - 10, 81, 21, 21, 225, 87, 18, 18, 256, 256);
                    pole(g, center, 102, 452);
                    int right = center - 14;
                    int available = Math.min(130, right - 46);
                    if (available > 0) {
                        float size = 20 * Math.min(1, available / Math.max(1, textWidth(f.label(), 20)));
                        text(g, f.label(), right - textWidth(f.label(), size), 83, size, WHITE);
                    }
                }
                // No approved independent station-boundary symbol; retain its data only.
                case BOUNDARY -> {}
                case NEUTRAL_MARKER -> {
                    int center = x(f.from());
                    if (center < 45 || center > 746) continue;
                    body(g, center - 9, 245, 224, 67, 19, 19);
                    pole(g, center, 264, 452);
                    if (f.label().contains("未编制")) fit(g, "范围未编制", center + 10, 265, 110, 13, INK);
                }
                case NEUTRAL -> {
                    line(g, a, 310, b, 310, INK);
                    fill(g, a, 306, 1, 9, INK);
                    fill(g, b, 306, 1, 9, INK);
                }
                case MILEAGE -> {
                    String value = String.format(Locale.ROOT, "%.3f", f.value());
                    int width = (int) Math.ceil(textWidth(value, 15));
                    int left = Math.max(46, Math.min(746 - width, x(f.from()) - width / 2));
                    text(g, value, left, 575, 15, BLACK);
                }
                default -> {} // Engineering bands are projected together below.
            }
        }
        for (var turnout : LkjEngineeringPlot.turnouts(route)) {
            // Approved 640×480 image: the small head is 11×7 at y=81. At 800×600,
            // draw 14×9 at y=101. The atlas pole maps to x=5 (x=8 with reversed UVs),
            // so resizing never moves the actual turnout's metre-axis anchor.
            if (turnout.entry())
                g.blit(ATLAS, turnout.x() - 8, 101, 14, 9, 243, 106, -19, 19, 256, 256);
            else g.blit(ATLAS, turnout.x() - 5, 101, 14, 9, 224, 106, 19, 19, 256, 256);
            pole(g, turnout.x(), 110, 452);
        }
        var drawing = LkjEngineeringPlot.project(route);
        for (var segment : drawing.lines())
            line(g, segment.x1(), segment.y1(), segment.x2(), segment.y2(), LkjEngineeringPlot.INK);
        for (var label : drawing.labels()) {
            if (label.rotated()) {
                float size = Math.min(Math.min(11, label.width()), 35 / Math.max(1, textWidth(label.text(), 1)));
                g.pose().pushPose();
                g.pose().translate(label.x(), label.y(), 0);
                g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-90));
                text(
                        g,
                        label.text(),
                        -textWidth(label.text(), size) / 2,
                        -size / 2,
                        size,
                        LkjEngineeringPlot.RADIUS);
                g.pose().popPose();
            } else {
                float size = Math.min(12, label.width() / Math.max(1, textWidth(label.text(), 1)));
                float width = textWidth(label.text(), size);
                fill(
                        g,
                        (int) (label.x() - width / 2),
                        label.y(),
                        (int) Math.ceil(width),
                        (int) Math.ceil(size),
                        BLACK);
                text(
                        g,
                        label.text(),
                        label.x() - width / 2,
                        label.y(),
                        size,
                        LkjEngineeringPlot.INK);
            }
        }
    }

    private static void drawSignal(
            GuiGraphics g, LkjRouteView.Feature f, LkjCabSignal signal, long tick) {
        int center = x(f.from());
        boolean single = f.kind() == LkjRouteView.Kind.SIGNAL_BLOCK;
        // The existing sprite has lens centres 6 and 18 pixels below its top edge.
        body(g, center - 7, 355, 242, single ? 77 : 65, 14, single ? 13 : 25);
        int top = signal.markerUpper(tick), bottom = signal.markerLower(tick);
        if (single && top != 0 && bottom != 0 && top != bottom) {
            for (int y = -5; y <= 5; y++) {
                int dx = (int) Math.sqrt(25 - y * y);
                fill(g, center - dx, 361 + y, 2 * dx + 1, 1, y < 0 ? top : bottom);
            }
        } else {
            if (!single && top != 0) LkjDisplay.circle(g, center, 361, 5, top);
            if (bottom != 0 || single && top != 0)
                LkjDisplay.circle(g, center, single ? 361 : 373, 5, bottom != 0 ? bottom : top);
        }
        pole(g, center, 355 + (single ? 13 : 25), 452);
        int width = Math.min(80, (int) Math.ceil(textWidth(f.label(), 16)));
        int labelX = center + 10 + width <= 746 ? center + 10 : center - 10 - width;
        fit(g, f.label(), labelX, 375, 80, 16, INK);
        String mileage = String.format(Locale.ROOT, "%.3f", f.value());
        int mileageWidth = Math.min(58, (int) Math.ceil(textWidth(mileage, 12)));
        fit(g, mileage, Math.clamp(center - 15, 46, 746 - mileageWidth), 435, 58, 12, INK);
    }

    private static void body(GuiGraphics g, int x, int y, int u, int v, int w, int h) {
        g.blit(ATLAS, x, y, w, h, u, v, w, h, 256, 256);
    }

    private static void pole(GuiGraphics g, int x, int top, int bottom) {
        // Separate pole UV; the marker body keeps its native proportions.
        for (int y = top; y < bottom; y += 38) {
            int h = Math.min(38, bottom - y);
            body(g, x, y, 249, 90, 1, h);
        }
    }
}
