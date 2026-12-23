package cn.kycraft.kuayue.driving.editor;

import cn.kycraft.kuayue.client.ui.ComputerSkin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** Classic desktop primitives, measured in pixels of the 1355 x 703 reference. */
final class CompilerPaint {
    static final int FACE = ComputerSkin.FACE, WHITE = 0xffffffff, BLACK = 0xff000000;
    static final int SHADOW = ComputerSkin.SHADOW, GRID = 0xffc0c0c0, BLUE = 0xff0000ff;
    static final int SELECT = ComputerSkin.SELECT;
    static final float FONT_SIZE = 13.5f;
    private static final float LARGE_FONT_SIZE = 14;
    final GuiGraphics g;

    CompilerPaint(GuiGraphics g) {
        this.g = g;
    }

    void fill(int x, int y, int w, int h, int c) {
        g.fill(x, y, x + w, y + h, c);
    }

    void line(int x, int y, int w, int c) {
        fill(x, y, w, 1, c);
    }

    void frame(int x, int y, int w, int h, boolean sunken) {
        fill(x, y, w, h, FACE);
        int a = sunken ? SHADOW : WHITE, b = sunken ? WHITE : SHADOW;
        line(x, y, w, a);
        fill(x, y, 1, h, a);
        line(x, y + h - 1, w, b);
        fill(x + w - 1, y, 1, h, b);
    }

    void titleBar(int x, int y, int width, int height) {
        ComputerSkin.titleBar(g, x, y, width, height, true);
    }

    void scrollbar(int height, CompilerScroll scroll) {
        fill(0, 0, 18, height, ComputerSkin.LIGHT);
        frame(0, 0, 18, 18, false);
        frame(0, height - 18, 18, 18, false);
        int ink = scroll.maximum() == 0 ? SHADOW : BLACK;
        arrow(5, 6, true, ink);
        arrow(5, height - 10, false, ink);
        if (scroll.maximum() > 0) frame(0, scroll.thumbTop(), 18, scroll.thumbHeight(), false);
    }

    void text(String text, float x, float y, int color) {
        drawText(text, x, y, color, FONT_SIZE / Minecraft.getInstance().font.lineHeight);
    }

    static float textWidth(String text) {
        var font = Minecraft.getInstance().font;
        return font.width(text) * FONT_SIZE / font.lineHeight;
    }

    void center(String text, int x, int y, int w, int color) {
        var font = Minecraft.getInstance().font;
        float scale = Math.min(FONT_SIZE / font.lineHeight, Math.max(1, w - 4f) / Math.max(1, font.width(text)));
        drawText(text, x + (w - font.width(text) * scale) / 2,
                y + (FONT_SIZE - font.lineHeight * scale) / 2, color, scale);
    }

    void centerLarge(String text, int x, int y, int w, int color) {
        var font = Minecraft.getInstance().font;
        int width = font.width(text);
        float scale = Math.min(LARGE_FONT_SIZE / font.lineHeight, (w - 4f) / Math.max(1, width));
        drawText(
                text,
                x + (w - width * scale) / 2,
                y + (LARGE_FONT_SIZE - font.lineHeight * scale) / 2,
                color,
                scale);
    }

    private void drawText(String text, float x, float y, int color, float scale) {
        // Use the same default Font as LDLib TextField, including the player's resource packs
        // and Unicode-font setting. Chinese and digits share the same drawing baseline.
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(Minecraft.getInstance().font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    void arrow(int x, int y, boolean up, int color) {
        for (int i = 0; i < 4; i++) fill(x + 3 - i, y + (up ? i : 3 - i), i * 2 + 1, 1, color);
    }
}
