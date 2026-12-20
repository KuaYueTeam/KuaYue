package cn.kycraft.kuayue.client.ui;

import net.minecraft.client.gui.GuiGraphics;

/** Window colours shared by the workstation desktop and its full-screen LDLib applications. */
public final class ComputerSkin {
    private ComputerSkin() {}

    public static final int FACE = 0xffc0c0c0, SHADOW = 0xff808080, LIGHT = 0xffdfdfdf;
    public static final int SELECT = 0xff000080, TEAL = 0xff007070;

    /** Horizontal navy-to-sky gradient of the caption bar. */
    public static void titleBar(
            GuiGraphics graphics, float x, float y, float width, float height, boolean active) {
        int x0 = Math.round(x);
        int x1 = Math.round(x + width);
        int y0 = Math.round(y);
        int y1 = Math.round(y + height);
        int from = active ? 0xFF263C76 : 0xFF7C7C7C;
        int to = active ? 0xFF9FC3EA : 0xFFB4B4B4;
        int span = Math.max(1, x1 - x0);
        for (int i = 0; i < span; i++) {
            graphics.fill(x0 + i, y0, x0 + i + 1, y1, blend(from, to, i / (float) span));
        }
    }

    public static int blend(int from, int to, float t) {
        int a =
                Math.min(
                        255,
                        Math.max(0, Math.round(lerp((from >>> 24) & 0xFF, (to >>> 24) & 0xFF, t))));
        int r =
                Math.min(
                        255,
                        Math.max(0, Math.round(lerp((from >>> 16) & 0xFF, (to >>> 16) & 0xFF, t))));
        int g =
                Math.min(
                        255,
                        Math.max(0, Math.round(lerp((from >>> 8) & 0xFF, (to >>> 8) & 0xFF, t))));
        int b = Math.min(255, Math.max(0, Math.round(lerp(from & 0xFF, to & 0xFF, t))));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
