package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.gui.GuiGraphics;

/** A selection box in the coordinate system of the view that owns it. */
final class KuaYueMarquee {
    private final float startX;
    private final float startY;
    private float x;
    private float y;

    KuaYueMarquee(float x, float y) {
        startX = this.x = x;
        startY = this.y = y;
    }

    void move(float x, float y) {
        this.x = x;
        this.y = y;
    }

    boolean active() {
        return Math.max(Math.abs(x - startX), Math.abs(y - startY)) >= 3;
    }

    boolean intersects(float left, float top, float width, float height) {
        return active() && left < Math.max(x, startX) + 1 && left + width > Math.min(x, startX)
                && top < Math.max(y, startY) + 1 && top + height > Math.min(y, startY);
    }

    void paint(GuiGraphics g, int offsetX, int offsetY, int color) {
        if (!active()) return;
        float left = Math.min(x, startX) + offsetX;
        float top = Math.min(y, startY) + offsetY;
        float width = Math.abs(x - startX) + 1;
        float height = Math.abs(y - startY) + 1;
        TrsSkin.focusDots(g, left, top, width, height, color);
    }
}
