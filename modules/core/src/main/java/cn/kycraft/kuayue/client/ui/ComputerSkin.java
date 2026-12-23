package cn.kycraft.kuayue.client.ui;

import net.minecraft.client.gui.GuiGraphics;

/** Window colours shared by the workstation desktop and its full-screen LDLib applications. */
public final class ComputerSkin {
    private ComputerSkin() {}

    public static final int FACE = 0xffc0c0c0, SHADOW = 0xff808080, LIGHT = 0xffdfdfdf;
    public static final int SELECT = 0xff000080, TEAL = 0xff007070;

    /** Logical screen, in GUI coordinates. The case occupies the margins outside this rectangle. */
    public record Monitor(int x, int y, int width, int height, float scale, int rim) {
        /** Retain the desktop's integer pixel scale whenever it fits inside the case. */
        public static Monitor fit(
                int width, int height, int canvasWidth, int canvasHeight, boolean desktop) {
            int rim = Math.clamp(Math.round(Math.min(width, height) / 48f), 5, 24);
            if (Math.min(width, height) < 64) rim = 0;
            float scale =
                    Math.min(
                            Math.max(1, width - 2 * rim) / (float) canvasWidth,
                            Math.max(1, height - 2 * rim - rim / 2) / (float) canvasHeight);
            if (desktop) {
                int integer = Math.min(width / canvasWidth, height / canvasHeight);
                if (integer > 0) scale = Math.min(scale, integer);
            }
            int w = Math.round(scale * canvasWidth), h = Math.round(scale * canvasHeight);
            return new Monitor((width - w) / 2, (height - h - rim / 2) / 2, w, h, scale, rim);
        }

        public void draw(GuiGraphics g) {
            if (rim == 0) return;
            int u = Math.max(1, rim / 9);
            int l = x - rim, r = x + width + rim, t = y - rim, b = y + height + rim + rim / 2;
            // Moulded case, shallow bevel around the glass and a dark inner gasket.
            g.fill(l, t + u, r, b - u, 0xff383935);
            g.fill(l + u, t, r - u, b, 0xff383935);
            bevel(g, l + u, t + u, r - u, b - u, u, 0xfff4f2e7, 0xff77786f);
            bevel(g, l + 2 * u, t + 2 * u, r - 2 * u, b - 2 * u, u, 0xffe6e4d8, 0xffaeaca0);
            g.fill(l + 3 * u, t + 3 * u, r - 3 * u, b - 3 * u, 0xffcecdc2);
            int p = Math.min(rim - 2 * u, 4 * u);
            bevel(g, x - p, y - p, x + width + p, y + height + p, u, 0xff8e8c83, 0xffebe9dd);
            bevel(
                    g,
                    x - p + u,
                    y - p + u,
                    x + width + p - u,
                    y + height + p - u,
                    u,
                    0xff555650,
                    0xffa4a59b);
            g.fill(x - u, y - u, x + width + u, y + height + u, 0xff1a1c1d);
            if (rim < 8) return;
            int cy = b - 5 * u;
            for (int i = 0; i < 6; i++) {
                int sx = x + 3 * i * u;
                g.fill(sx, cy - u, sx + u, cy + u, 0xff77786f);
                g.fill(sx + u, cy - u, sx + 2 * u, cy + u, 0xffeceadf);
            }
            int end = x + width;
            bevel(g, end - 7 * u, cy - 2 * u, end, cy + 2 * u, u, 0xfff5f2e6, 0xff74756e);
            g.fill(end - 14 * u, cy - 2 * u, end - 10 * u, cy + 2 * u, 0xff50514c);
            g.fill(end - 13 * u, cy - u, end - 11 * u, cy + u, 0xff73f79a);
        }

        private static void bevel(
                GuiGraphics g, int x, int y, int r, int b, int u, int light, int dark) {
            g.fill(x, y, r, y + u, light);
            g.fill(x, y + u, x + u, b, light);
            g.fill(x + u, b - u, r, b, dark);
            g.fill(r - u, y, r, b - u, dark);
        }
    }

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
