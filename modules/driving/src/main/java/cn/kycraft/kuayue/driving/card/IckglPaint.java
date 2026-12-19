package cn.kycraft.kuayue.driving.card;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** XP-era controls in reference-image coordinates; text always follows Minecraft's default Font. */
final class IckglPaint {
    static final int FACE = 0xffece9d8, BUTTON = 0xffefedde, WHITE = 0xffffffff;
    static final int BLACK = 0xff000000, SHADOW = 0xffaca899, GRID = 0xffc0c0c0;
    static final int BLUE = 0xff0054e3, SELECT = 0xff316ac5, TEAL = 0xff008080;
    final GuiGraphics g;
    final float fontSize;

    IckglPaint(GuiGraphics g, float fontSize) {
        this.g = g;
        this.fontSize = fontSize;
    }

    void fill(int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, color);
    }

    void line(int x, int y, int width, int color) {
        fill(x, y, width, 1, color);
    }

    void box(int x, int y, int width, int height, int color) {
        line(x, y, width, color);
        line(x, y + height - 1, width, color);
        fill(x, y, 1, height, color);
        fill(x + width - 1, y, 1, height, color);
    }

    void bevel(int x, int y, int width, int height, boolean down) {
        box(x, y, width, height, down ? WHITE : SHADOW);
        line(x, y, width - 1, down ? SHADOW : WHITE);
        fill(x, y, 1, height - 1, down ? SHADOW : WHITE);
    }

    void field(int x, int y, int width, int height) {
        fill(x, y, width, height, WHITE);
        bevel(x, y, width, height, true);
    }

    void group(String title, int x, int y, int width, int height) {
        bevel(x, y + 6, width, height - 6, true);
        fill(x + 7, y, (int) width(title) + 6, 14, FACE);
        text(title, x + 10, y, BLACK);
    }

    void text(String text, float x, float y, int color) {
        text(text, x, y, color, fontSize);
    }

    void text(String text, float x, float y, int color, float size) {
        var font = Minecraft.getInstance().font;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        float scale = size / font.lineHeight;
        g.pose().scale(scale, scale, 1);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    float width(String text) {
        return Minecraft.getInstance().font.width(text)
                * fontSize
                / Minecraft.getInstance().font.lineHeight;
    }

    void fit(String text, int x, int y, int width, int color) {
        float size =
                Math.min(fontSize, fontSize * Math.max(1, width - 4) / Math.max(1, width(text)));
        text(text, x + 2, y + (fontSize - size) / 2, color, size);
    }

    void center(String text, int x, int y, int width, int color) {
        float size =
                Math.min(fontSize, fontSize * Math.max(1, width - 4) / Math.max(1, width(text)));
        float actualWidth =
                Minecraft.getInstance().font.width(text)
                        * size
                        / Minecraft.getInstance().font.lineHeight;
        text(text, x + (width - actualWidth) / 2, y + (fontSize - size) / 2, color, size);
    }

    void right(String text, int x, int y, int width, int color) {
        float size =
                Math.min(fontSize, fontSize * Math.max(1, width - 2) / Math.max(1, width(text)));
        float actualWidth =
                Minecraft.getInstance().font.width(text)
                        * size
                        / Minecraft.getInstance().font.lineHeight;
        text(text, x + width - 1 - actualWidth, y + (fontSize - size) / 2, color, size);
    }

    void title(String text, int width, int height) {
        title(text, width, height, 28);
    }

    void title(String text, int width, int height, int barHeight) {
        frame(width, height, barHeight);
        if (barHeight == 31) {
            IckglGlyphs.SCREEN_APP.draw(this, 4, 3);
            text(text, 28, 6, WHITE, 18);
        } else if (barHeight == 30) {
            IckglGlyphs.NOTICE_APP.draw(this, 4, 7);
            text(text, 24, 8, WHITE, 13.5f);
        } else {
            IckglGlyphs.APP.draw(this, 4, 6);
            text(text, 21, 8, WHITE, barHeight == 24 ? 11 : 13.5f);
        }
    }

    private void frame(int width, int height, int barHeight) {
        fill(0, 0, width, height, FACE);
        box(0, 0, width, height, 0xff0035b0);
        box(1, 1, width - 2, height - 2, BLUE);
        for (int y = 2; y < barHeight - 1; y++) {
            int color =
                    y < 6
                            ? blend(0xff5ca4fc, BLUE, (y - 2) / 4f)
                            : y > 21 ? blend(BLUE, 0xff0035b0, (y - 21) / 6f) : BLUE;
            fill(2, y, width - 4, 1, color);
        }
        line(2, barHeight - 1, width - 4, WHITE);
    }

    void radio(int x, int y, boolean checked) {
        fill(x + 2, y, 8, 12, WHITE);
        fill(x, y + 2, 12, 8, WHITE);
        line(x + 3, y, 6, SHADOW);
        fill(x, y + 3, 1, 6, SHADOW);
        if (checked) {
            fill(x + 4, y + 3, 4, 6, SELECT);
            fill(x + 3, y + 4, 6, 4, SELECT);
        }
    }

    void triangle(int x, int y, int direction, int color) {
        for (int i = 0; i < 4; i++) {
            if (direction == 0 || direction == 1)
                fill(
                        x + i,
                        y + (direction == 0 ? 3 - i : i),
                        1,
                        direction == 0 ? 1 + 2 * i : 7 - 2 * i,
                        color);
            else fill(x + i, y + i, 7 - 2 * i, 1, color);
        }
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int blue = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xff000000 | (r << 16) | (g << 8) | blue;
    }
}
