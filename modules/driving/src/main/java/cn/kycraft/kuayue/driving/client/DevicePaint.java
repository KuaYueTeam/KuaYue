package cn.kycraft.kuayue.driving.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;

/** Shared primitives for the native LDLib instrument surfaces, in reference-image coordinates. */
final class DevicePaint {
    // Sampled from the lossless TYX-II figures, not an approximate Windows palette.
    static final int BLACK = 0xff000000,
            WHITE = 0xfffcfcfc,
            BLUE = 0xff0000a8,
            GRAY = 0xffa8a8a8,
            SHADOW = 0xff545454,
            INPUT = 0xffe0e0e0,
            SELECT = 0xffa80000,
            SELECT_TEXT = 0xfffc5454;
    private static final Style FONT = Style.EMPTY.withFont(ResourceLocation.parse("kuayue:lkj"));

    static void fill(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, color);
    }

    static void border(GuiGraphics g, int x, int y, int w, int h, int color) {
        fill(g, x, y, w, 1, color);
        fill(g, x, y + h - 1, w, 1, color);
        fill(g, x, y, 1, h, color);
        fill(g, x + w - 1, y, 1, h, color);
    }

    static void text(GuiGraphics g, String value, float x, float y, float size, int color) {
        var font = Minecraft.getInstance().font;
        g.pose().pushPose();
        g.pose().translate(x, y, 1);
        g.pose().scale(size / 9, size / 9, 1);
        g.drawString(font, Component.literal(value).withStyle(FONT), 0, 0, color, false);
        g.pose().popPose();
    }

    static float textWidth(String value, float size) {
        return Minecraft.getInstance().font.width(Component.literal(value).withStyle(FONT))
                * size
                / 9;
    }

    static void fit(GuiGraphics g, String value, int x, int y, int width, float size, int color) {
        float natural =
                Minecraft.getInstance().font.width(Component.literal(value).withStyle(FONT))
                        * size
                        / 9;
        text(g, value, x, y, size * Math.min(1, width / Math.max(1, natural)), color);
    }

    static void centered(
            GuiGraphics g, String value, int x, int y, int width, float size, int color) {
        float natural =
                net.minecraft.client.Minecraft.getInstance()
                                .font
                                .width(Component.literal(value).withStyle(FONT))
                        * size
                        / 9;
        fit(g, value, x + (int) Math.max(0, (width - natural) / 2), y, width, size, color);
    }

    static void bevel(GuiGraphics g, int x, int y, int w, int h, boolean inset) {
        int light = inset ? SHADOW : WHITE, dark = inset ? WHITE : SHADOW;
        fill(g, x, y, w, 2, light);
        fill(g, x, y, 2, h, light);
        fill(g, x + 1, y + h - 2, w - 1, 2, dark);
        fill(g, x + w - 2, y + 1, 2, h - 1, dark);
    }

    static void button(GuiGraphics g, String value, int x, int y, int w, int h, boolean active) {
        fill(g, x, y, w, h, GRAY);
        bevel(g, x, y, w, h, false);
        if (active) fill(g, x + 2, y + 2, w - 4, h - 4, SELECT);
        fit(g, value, x + 4, y + (h - 20) / 2, w - 8, 20, active ? SELECT_TEXT : BLACK);
    }

    static void input(GuiGraphics g, String value, int x, int y, int w, int h, boolean focused) {
        fill(g, x, y, w, h, INPUT);
        bevel(g, x, y, w, h, true);
        String shown = value + (focused ? "|" : "");
        float size = 20 * Math.min(1, (w - 4) / Math.max(1, textWidth(shown, 20)));
        text(g, shown, x + 2, y + (h - size) / 2, size, BLACK);
    }

    static void window(GuiGraphics g, String title, int x, int y, int w, int h) {
        fill(g, x, y, w, h, GRAY);
        bevel(g, x, y, w, h, false);
        fill(g, x + 2, y + 2, w - 4, 24, BLUE);
        text(g, title, x + 5, y + 3, 22, WHITE);
    }

    static void group(GuiGraphics g, String title, int x, int y, int w, int h) {
        fill(g, x, y, w, h, GRAY);
        bevel(g, x, y, w, h, false);
        border(g, x + 5, y + 9, w - 11, h - 15, SHADOW);
        border(g, x + 6, y + 10, w - 11, h - 15, WHITE);
        int titleWidth =
                Minecraft.getInstance().font.width(Component.literal(title).withStyle(FONT))
                        * 22
                        / 9;
        fill(g, x + 13, y + 2, titleWidth + 5, 27, GRAY);
        text(g, title, x + 14, y + 5, 22, BLACK);
    }

    /** Native 640 × 480 LKJ alarm plaque. The 8-character sample is 151 × 28 at (230, 202). */
    static void alarm(GuiGraphics g, String value) {
        if (value.isEmpty()) return;
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 30);
            g.pose().scale(1.25f, 1.25f, 1);
            int count = value.codePointCount(0, value.length());
            int width = Math.min(567, Math.max(151, 23 + 16 * count));
            int x = 305 - width / 2;
            fill(g, x, 202, width, 28, 0xffa8a8a8);
            fill(g, x + 2, 204, width - 4, 24, 0xffa80000);
            float advance = Math.min(16f, (width - 18f) / count);
            float left = x + (width - count * advance) / 2;
            for (int ch : value.codePoints().toArray()) {
                var letter = new String(Character.toChars(ch));
                centered(g, letter, Math.round(left), 207, Math.round(advance), 17, 0xffffff57);
                left += advance;
            }
        } finally {
            g.pose().popPose();
        }
    }

    static void line(GuiGraphics g, int x, int y, int x2, int y2, int color) {
        int dx = Math.abs(x2 - x),
                dy = -Math.abs(y2 - y),
                sx = x < x2 ? 1 : -1,
                sy = y < y2 ? 1 : -1,
                err = dx + dy;
        while (true) {
            fill(g, x, y, 1, 1, color);
            if (x == x2 && y == y2) return;
            int e = err * 2;
            if (e >= dy) {
                err += dy;
                x += sx;
            }
            if (e <= dx) {
                err += dx;
                y += sy;
            }
        }
    }

    static boolean inside(float x, float y, int bx, int by, int w, int h) {
        return x >= bx && x < bx + w && y >= by && y < by + h;
    }
}
