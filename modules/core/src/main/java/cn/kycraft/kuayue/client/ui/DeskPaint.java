package cn.kycraft.kuayue.client.ui;

import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * Pixel measures in the handbook's client area. Primitives are shared by the chart and the MDI
 * dialogs.
 */
public final class DeskPaint {
    public static final int FACE = 0xffd4d0c8,
            DARK = 0xff404040,
            GRAY = 0xff808080,
            WHITE = -1,
            BLACK = 0xff000000,
            NAVY = 0xff0a246a,
            RED = 0xffff0000,
            BLUE = 0xff0000ff,
            GREEN = 0xff00ce00,
            TEAL = 0xff008080,
            YELLOW = 0xffffff00;
    private final ResourceLocation icon;

    /** Creates a per-view paint context for the given 16-pixel application icon. */
    public DeskPaint(String icon) {
        this.icon = ResourceLocation.parse("kuayue:textures/gui/booking/" + icon + ".png");
    }

    /** Logical workstation pixels, with the same transform for drawing and pointer events. */
    public record Frame(ComputerSkin.Monitor monitor, int width, int height) {}

    /**
     * Fits the logical 1065 by 829 desktop to a GUI-sized viewport, preserving the window ratio.
     */
    public static Frame frame(int w, int h) {
        double factor = Minecraft.getInstance().getWindow().getGuiScale();
        int rim = Math.max(5, Math.round(h / 48f));
        int rw = (int) Math.max(1, (w - 2 * rim) * factor);
        int rh = (int) Math.max(1, (h - 2.5 * rim) * factor);
        double ratio = Math.min(Math.min(rw / 1065., rh / 829.), Math.max(1, rh / 1150.));
        int width = (int) Math.max(1065, rw / ratio);
        int height = (int) Math.max(829, rh / ratio);
        return new Frame(ComputerSkin.Monitor.fit(w, h, width, height, false), width, height);
    }

    record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(int a, int b) {
            return a >= x && a < x + w && b >= y && b < y + h;
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    private int ox, oy;
    public int mx, my;
    GuiGraphics g;
    public boolean down;

    /** Discard underlying hit regions before painting a modal popup. */
    public void clearHits() {
        hits.clear();
    }

    public void begin(GuiGraphics graphics) {
        g = graphics;
        ox = oy = 0;
        hits.clear();
    }

    public void translate(int x, int y) {
        ox = x;
        oy = y;
    }

    public boolean hover(int x, int y, int w, int h) {
        return mx >= x + ox && mx < x + ox + w && my >= y + oy && my < y + oy + h;
    }

    public void hit(int x, int y, int w, int h, Runnable action) {
        hits.add(new Hit(ox + x, oy + y, w, h, action));
    }

    public boolean click(int x, int y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            var a = hits.get(i);
            if (a.contains(x, y)) {
                a.action.run();
                return true;
            }
        }
        return false;
    }

    public void fill(int x, int y, int w, int h, int c) {
        if (w > 0 && h > 0) g.fill(x + ox, y + oy, x + ox + w, y + oy + h, c);
    }

    public void clip(int x, int y, int w, int h) {
        var matrix = g.pose().last().pose();
        var a = matrix.transformPosition(new org.joml.Vector3f(ox + x, oy + y, 0));
        var b = matrix.transformPosition(new org.joml.Vector3f(ox + x + w, oy + y + h, 0));
        g.enableScissor(Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
    }

    public void unclip() {
        g.disableScissor();
    }

    public void line(int x, int y, int u, int v, int color) {
        line(x, y, u, v, color, 1);
    }

    public void line(int x, int y, int u, int v, int color, int size) {
        if (y == v) {
            fill(Math.min(x, u), y, Math.abs(x - u) + 1, size, color);
            return;
        }
        if (x == u) {
            fill(x, Math.min(y, v), size, Math.abs(y - v) + 1, color);
            return;
        }
        var pose = g.pose();
        pose.pushPose();
        pose.translate(ox + x + .5f, oy + y + .5f, 0);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(v - y, u - x)));
        pose.translate(-.5f, -size * .5f, 0);
        g.fill(0, 0, (int) Math.round(Math.hypot(u - x, v - y)) + 1, size, color);
        pose.popPose();
    }

    public void dash(int x, int y, int w, int color) {
        for (int dx = 0; dx < w; dx += 7) fill(x + dx, y, Math.min(3, w - dx), 1, color);
    }

    public void box(int x, int y, int w, int h, int c) {
        edge(x, y, w, h, c, c);
    }

    public void edge(int x, int y, int w, int h, int a, int b) {
        fill(x, y, w, 1, a);
        fill(x, y, 1, h, a);
        fill(x + w - 1, y, 1, h, b);
        fill(x, y + h - 1, w, 1, b);
    }

    public void bevel(int x, int y, int w, int h, boolean inset) {
        fill(x, y, w, h, FACE);
        edge(x, y, w, h, inset ? GRAY : WHITE, inset ? WHITE : DARK);
        edge(x + 1, y + 1, w - 2, h - 2, inset ? DARK : 0xffdfdfdf, inset ? 0xffdfdfdf : GRAY);
    }

    public void well(int x, int y, int w, int h, int color) {
        bevel(x, y, w, h, true);
        fill(x + 2, y + 2, w - 4, h - 4, color);
    }

    public void title(int x, int y, int w, String label) {
        ComputerSkin.titleBar(g, ox + x, oy + y, w, 18, true);
        text(label, x + 3, y + 2, WHITE, w - 23);
    }

    public void icon(int x, int y, int size) {
        g.blit(icon, x + ox, y + oy, size, size, 0, 0, 16, 16, 16, 16);
    }

    public int width(String text) {
        return Math.round(fontWidth(text) * 1.4f);
    }

    private int fontWidth(String t) {
        return Minecraft.getInstance().font.width(t);
    }

    public void text(String t, int x, int y) {
        text(t, x, y, BLACK);
    }

    public void text(String t, int x, int y, int color) {
        text(t, x, y, color, 3000);
    }

    public void text(String t, int x, int y, int color, int max) {
        type(t, x, y, color, max, 1.4f);
    }

    public void small(String t, int x, int y, int color) {
        type(t, x, y, color, 3000, 1.12f);
    }

    public void type(String t, int x, int y, int color, int max, float size) {
        if (t == null || t.isEmpty() || max <= 0) return;
        var font = Minecraft.getInstance().font;
        float sx = Math.min(size, (float) max / Math.max(1, font.width(t)));
        g.pose().pushPose();
        g.pose().translate(x + ox, y + oy, 0);
        g.pose().scale(sx, size, 1);
        g.drawString(font, t, 0, 0, color, false);
        g.pose().popPose();
    }

    public void center(String s, int x, int y, int w, int h, int c) {
        text(s, x + Math.max(2, (w - width(s)) / 2), y + (h - 12) / 2, c, w - 4);
    }

    public void button(String label, int x, int y, int w, int h, Runnable action) {
        boolean pressed = action != null && down && hover(x, y, w, h);
        bevel(x, y, w, h, pressed);
        center(
                label,
                x + (pressed ? 1 : 0),
                y + (pressed ? 1 : 0),
                w,
                h,
                action == null ? GRAY : BLACK);
        if (action != null) hit(x, y, w, h, action);
    }

    public void group(String t, int x, int y, int w, int h) {
        box(x + 1, y + 1, w, h, WHITE);
        box(x, y, w, h, GRAY);
        if (!t.isEmpty()) {
            fill(x + 9, y - 6, width(t) + 6, 14, FACE);
            text(t, x + 12, y - 6);
        }
    }

    public void circle(int x, int y, int r, int color) {
        for (int i = -r; i <= r; i++) {
            int d = (int) Math.round(Math.sqrt(r * r - i * i));
            fill(x - d, y + i, 2 * d + 1, 1, color);
        }
    }

    public void check(
            String s, int x, int y, int w, boolean checked, boolean radio, Runnable action) {
        if (radio) {
            circle(x + 6, y + 7, 6, GRAY);
            circle(x + 6, y + 8, 5, WHITE);
            if (checked) circle(x + 6, y + 7, 2, BLACK);
        } else {
            well(x, y + 1, 13, 13, WHITE);
            if (checked) {
                line(x + 3, y + 6, x + 5, y + 9, BLACK, 2);
                line(x + 5, y + 9, x + 10, y + 4, BLACK, 2);
            }
        }
        text(s, x + 16, y + 1, action == null ? GRAY : BLACK, w - 16);
        if (action != null) hit(x, y - 2, w, 19, action);
    }

    public void arrow(int x, int y, int direction, int c) {
        for (int i = 0; i < 5; i++) {
            int offset = (direction % 2 == 0 ? 1 : -1) * (i - 2);
            if (direction < 2) fill(x - i, y + offset, 1 + 2 * i, 1, c);
            else fill(x + offset, y - i, 1, 1 + 2 * i, c);
        }
    }

    public void captionButton(int x, int y, int type, Runnable action) {
        button("", x, y, 16, 14, action);
        if (type == 0) fill(x + 3, y + 9, 7, 2, BLACK);
        if (type == 1) {
            box(x + 3, y + 3, 10, 8, BLACK);
            fill(x + 3, y + 4, 10, 1, BLACK);
        }
        if (type == 2) {
            line(x + 4, y + 3, x + 11, y + 10, BLACK, 2);
            line(x + 11, y + 3, x + 4, y + 10, BLACK, 2);
        }
        if (type == 3) {
            box(x + 5, y + 2, 8, 7, BLACK);
            fill(x + 3, y + 5, 8, 7, FACE);
            box(x + 3, y + 5, 8, 7, BLACK);
        }
    }
}
