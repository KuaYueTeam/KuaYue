package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Colours and drawing primitives of the 2006 TRS 5.0 station terminal.
 *
 * <p>Everything here works in <em>design units</em>: the screen paints inside a pose that maps the
 * 480x360 canvas onto the window, so every coordinate below is "video pixels x 0.75". The palette was
 * sampled from the training video; controls use classic Windows-style bevels:</p>
 *
 * <ul>
 *   <li>{@code #C0C0C0} silver faces and the list background</li>
 *   <li>{@code #F7F7F7} sunken entry boxes</li>
 *   <li>title bar gradient from {@code #263C76} to {@code #99BCE4}</li>
 *   <li>{@code #008080} teal function-key captions</li>
 * </ul>
 */
final class TrsSkin {
    private TrsSkin() {
    }

    static final int SILVER = 0xFFC0C0C0;
    static final int SILVER_LIGHT = 0xFFDFDFDF;
    static final int SILVER_DARK = 0xFF808080;
    static final int SILVER_DARKER = 0xFF6D6D6D;
    static final int WHITE = 0xFFFFFFFF;
    static final int BLACK = 0xFF000000;
    static final int FIELD_BG = 0xFFF7F7F7;
    static final int NAVY = 0xFF000080;
    static final int TEAL = 0xFF007070;
    static final int RED = 0xFFFF0000;
    static final int GRID = 0xFF9C9C9C;
    static final int DESKTOP = 0xFF366EA9;
    static final int TICKET_PAPER = 0xFFFDF4E6;
    static final int TICKET_RED = 0xFFB3242A;
    static final ResourceLocation STATION_ART =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/login_background.png");

    static void desktop(GuiGraphics graphics, int width, int height) {
        graphics.fill(0, 0, width, height, DESKTOP);
    }

    static void rect(GuiGraphics graphics, float x, float y, float width, float height, int argb) {
        graphics.fill(Math.round(x), Math.round(y), Math.round(x + width), Math.round(y + height), argb);
    }

    /** Solid outline one design pixel thick. */
    static void outline(GuiGraphics graphics, float x, float y, float width, float height, int argb) {
        int x0 = Math.round(x);
        int y0 = Math.round(y);
        int x1 = Math.round(x + width);
        int y1 = Math.round(y + height);
        graphics.fill(x0, y0, x1, y0 + 1, argb);
        graphics.fill(x0, y1 - 1, x1, y1, argb);
        graphics.fill(x0, y0, x0 + 1, y1, argb);
        graphics.fill(x1 - 1, y0, x1, y1, argb);
    }

    static void raised(GuiGraphics graphics, float x, float y, float width, float height) {
        bevelEdge(graphics, x, y, width, height, WHITE, SILVER_DARK);
    }

    static void sunken(GuiGraphics graphics, float x, float y, float width, float height) {
        bevelEdge(graphics, x, y, width, height, SILVER_DARK, WHITE);
    }

    private static void bevelEdge(GuiGraphics graphics, float x, float y, float width, float height,
                                  int topLeft, int bottomRight) {
        if (width < 2 || height < 2) return;
        hline(graphics, x, y, width - 1, topLeft);
        vline(graphics, x, y, height - 1, topLeft);
        hline(graphics, x, y + height - 1, width, bottomRight);
        vline(graphics, x + width - 1, y, height, bottomRight);
    }

    record ButtonPress(int x, int y, int width, int height, Runnable action) {
        boolean contains(float pointerX, float pointerY) {
            return pointerX >= x && pointerX < x + width && pointerY >= y && pointerY < y + height;
        }

        boolean drawsPressed(int buttonX, int buttonY, float pointerX, float pointerY) {
            return x == buttonX && y == buttonY && contains(pointerX, pointerY);
        }
    }

    static void button(GuiGraphics graphics, Font font, String label, float x, float y, float width, float height,
                       boolean enabled, boolean pressed) {
        pressed &= enabled;
        buttonFace(graphics, x, y, width, height, pressed);
        float offset = pressed ? 1 : 0;
        float center = x + width / 2 + offset;
        if (!enabled) textInCentered(graphics, font, label, center + 1, y + 1, height, WHITE);
        textInCentered(graphics, font, label, center, y + offset, height, enabled ? BLACK : SILVER_DARK);
    }

    static void closeButton(GuiGraphics graphics, float x, float y, float width, float height, boolean pressed) {
        buttonFace(graphics, x, y, width, height, pressed);
        float left = x + (float) Math.floor((width - 5) / 2) + (pressed ? 1 : 0);
        float top = y + (float) Math.floor((height - 5) / 2) + (pressed ? 1 : 0);
        for (int row = 0; row < 5; row++) {
            rect(graphics, left + row, top + row, 1, 1, BLACK);
            rect(graphics, left + 4 - row, top + row, 1, 1, BLACK);
        }
    }

    private static void buttonFace(GuiGraphics graphics, float x, float y, float width, float height, boolean pressed) {
        rect(graphics, x, y, width, height, SILVER);
        if (pressed) sunken(graphics, x, y, width, height);
        else raised(graphics, x, y, width, height);
    }

    /** Application window surface with a single raised edge. */
    static void windowChrome(GuiGraphics graphics, float x, float y, float width, float height) {
        rect(graphics, x, y, width, height, SILVER);
        raised(graphics, x, y, width, height);
    }

    /** Horizontal navy-to-sky gradient of the caption bar. */
    static void titleBar(GuiGraphics graphics, float x, float y, float width, float height, boolean active) {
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

    static void modalTitleBar(GuiGraphics graphics, float x, float y, float width, float height) {
        titleBar(graphics, x, y, width, height, true);
    }

    static int blend(int from, int to, float t) {
        int a = Math.min(255, Math.max(0, Math.round(lerp((from >>> 24) & 0xFF, (to >>> 24) & 0xFF, t))));
        int r = Math.min(255, Math.max(0, Math.round(lerp((from >>> 16) & 0xFF, (to >>> 16) & 0xFF, t))));
        int g = Math.min(255, Math.max(0, Math.round(lerp((from >>> 8) & 0xFF, (to >>> 8) & 0xFF, t))));
        int b = Math.min(255, Math.max(0, Math.round(lerp(from & 0xFF, to & 0xFF, t))));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    static void text(GuiGraphics graphics, Font font, String value, float x, float y, int argb) {
        graphics.drawString(font, value, Math.round(x), Math.round(y), argb, false);
    }

    static void textCentered(GuiGraphics graphics, Font font, String value, float centerX, float y, int argb) {
        text(graphics, font, value, centerX - font.width(value) / 2f, y, argb);
    }

    static void textRight(GuiGraphics graphics, Font font, String value, float rightX, float y, int argb) {
        text(graphics, font, value, rightX - font.width(value), y, argb);
    }

    /** Text vertically centred inside a box. */
    static void textIn(GuiGraphics graphics, Font font, String value, float x, float top, float height, int argb) {
        text(graphics, font, value, x, top + (height - 8) / 2f, argb);
    }

    static void textInRight(GuiGraphics graphics, Font font, String value, float rightX, float top, float height,
                            int argb) {
        textRight(graphics, font, value, rightX, top + (height - 8) / 2f, argb);
    }

    static void textInCentered(GuiGraphics graphics, Font font, String value, float centerX, float top, float height,
                               int argb) {
        textCentered(graphics, font, value, centerX, top + (height - 8) / 2f, argb);
    }

    /** Dotted keyboard-focus rectangle drawn inside a control. */
    static void focusDots(GuiGraphics graphics, float x, float y, float width, float height, int argb) {
        int x0 = Math.round(x);
        int y0 = Math.round(y);
        int x1 = Math.round(x + width);
        int y1 = Math.round(y + height);
        for (int px = x0; px < x1; px += 2) {
            graphics.fill(px, y0, px + 1, y0 + 1, argb);
            graphics.fill(px, y1 - 1, px + 1, y1, argb);
        }
        for (int py = y0; py < y1; py += 2) {
            graphics.fill(x0, py, x0 + 1, py + 1, argb);
            graphics.fill(x1 - 1, py, x1, py + 1, argb);
        }
    }

    static void hline(GuiGraphics graphics, float x, float y, float width, int argb) {
        graphics.fill(Math.round(x), Math.round(y), Math.round(x + width), Math.round(y) + 1, argb);
    }

    static void vline(GuiGraphics graphics, float x, float y, float height, int argb) {
        graphics.fill(Math.round(x), Math.round(y), Math.round(x) + 1, Math.round(y + height), argb);
    }

    /** Deterministic Code-39-ish bar pattern used by the ticket preview and the printed stub. */
    static void barcode(GuiGraphics graphics, float x, float y, float width, float height, String seed, int argb) {
        int hash = seed.hashCode();
        int pen = Math.round(x);
        int end = Math.round(x + width);
        int top = Math.round(y);
        int bottom = Math.round(y + height);
        int index = 0;
        while (pen < end) {
            int step = ((hash >>> (index % 24)) & 0x3) + 1;
            if ((index & 1) == 0) {
                graphics.fill(pen, top, Math.min(end, pen + step), bottom, argb);
            }
            pen += step + 1;
            index++;
        }
    }
}
