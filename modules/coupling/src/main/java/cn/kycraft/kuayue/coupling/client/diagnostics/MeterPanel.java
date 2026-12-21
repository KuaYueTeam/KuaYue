package cn.kycraft.kuayue.coupling.client.diagnostics;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** Shared pixel grid for the LDLib instruments. Mouse coordinates stay local after UI scaling. */
abstract class MeterPanel extends UIElement {
    static final int TEXT = 0xff242729,
            PAPER = 0xfffaf9f3,
            ALTERNATE = 0xffefefe9,
            HOVER = 0xffdce7ee,
            SUBTLE = 0xff51595c,
            RULE = 0xffc4c6c1,
            BLUE = 0xff235388,
            AMBER = 0xff805212,
            GREEN = 0xff1e6644,
            WARN = 0xffa33022,
            CHROME = 0xffc8c7c0,
            LIGHT = 0xfff8f7f0,
            SHADE = 0xff75766f,
            HEADER = 0xffe2e2da;
    static final int W = 332, H = 192;
    static final int HEAD = 18;
    static final int ROW_HEIGHT = 13;

    MeterPanel() {
        style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, t) -> {
                                    var p = getLocalMouse(mx, my);
                                    g.pose().pushPose();
                                    g.pose().translate(x, y, 0);
                                    draw(
                                            g,
                                            (int) (p.x - getPositionX()),
                                            (int) (p.y - getPositionY()));
                                    g.pose().popPose();
                                }));
        addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0) return;
                    var p = getLocalMouse(e.x, e.y);
                    press((int) (p.x - getPositionX()), (int) (p.y - getPositionY()));
                    e.stopPropagation();
                });
        addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    wheel(-(int) Math.signum(e.deltaY));
                    e.stopPropagation();
                });
    }

    abstract void draw(GuiGraphics g, int mx, int my);

    void press(int x, int y) {}

    void wheel(int step) {}

    static void at(UIElement parent, UIElement child, int x, int y, int w, int h) {
        child.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(x).top(y).width(w).height(h));
        parent.addChild(child);
    }

    static void rect(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, color);
    }

    static void border(GuiGraphics g, int x, int y, int w, int h, int hi, int lo) {
        rect(g, x, y, w, 1, hi);
        rect(g, x, y, 1, h, hi);
        rect(g, x, y + h - 1, w, 1, lo);
        rect(g, x + w - 1, y, 1, h, lo);
    }

    static void text(GuiGraphics g, String s, int x, int y, int color) {
        g.drawString(Minecraft.getInstance().font, s, x, y, color, false);
    }

    static int width(String s) {
        return Minecraft.getInstance().font.width(s);
    }

    static String clip(String s, int w) {
        if (width(s) <= w) return s;
        return Minecraft.getInstance().font.plainSubstrByWidth(s, w - 8) + "…";
    }

    static void right(GuiGraphics g, String s, int x, int y, int color) {
        text(g, s, x - width(s), y, color);
    }

    static void center(GuiGraphics g, String s, int x, int y, int color) {
        text(g, s, x - width(s) / 2, y, color);
    }

    static String compact(java.util.UUID id) {
        return id.toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
    }

    static void scroll(GuiGraphics g, int x, int y, int h, int skip, int count, int visible) {
        if (count <= visible) return;
        int bar = Math.max(9, visible * h / count);
        rect(g, x, y, 3, h, HEADER);
        rect(g, x, y + skip * (h - bar) / (count - visible), 3, bar, SHADE);
    }

    static void header(GuiGraphics g, int w, String title) {
        rect(g, 0, 0, w, HEAD, HEADER);
        rect(g, 0, HEAD - 1, w, 1, RULE);
        text(g, title, 8, 5, TEXT);
    }

    static void button(GuiGraphics g, int x, int y, int w, int h, boolean over) {
        rect(g, x, y, w, h, over ? HOVER : CHROME);
        border(g, x, y, w, h, LIGHT, SHADE);
    }
}
