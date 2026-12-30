package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;

/** Single-line shell text entry with a caret and selection. */
final class KuaYueTextField {
    private final int limit;
    private final boolean masked;
    private String value = "";
    private int caret;
    private int anchor;

    KuaYueTextField(int limit) { this(limit, false); }
    KuaYueTextField(int limit, boolean masked) {
        this.limit = limit;
        this.masked = masked;
    }
    String value() { return value; }

    void presentation(net.minecraft.nbt.CompoundTag view, String key, boolean restore) {
        if (masked) return;
        if (!restore) {
            view.putString(key, value);
            view.putInt(key + ".caret", caret);
            view.putInt(key + ".anchor", anchor);
        } else if (view.contains(key)) {
            if (!value.equals(view.getString(key))) set(view.getString(key));
            caret = Math.clamp(view.getInt(key + ".caret"), 0, value.length());
            anchor = Math.clamp(view.getInt(key + ".anchor"), 0, value.length());
        }
    }
    boolean hasSelection() { return caret != anchor; }

    void set(String value) {
        this.value = "";
        caret = anchor = 0;
        insert(value);
    }

    void selectAll() { selectPrefix(value.length()); }

    void selectPrefix(int end) {
        anchor = 0;
        caret = Math.clamp(end, 0, value.length());
    }

    void insert(String input) {
        String clean = input.replaceAll("\\p{Cntrl}", "");
        int start = Math.min(caret, anchor);
        int end = Math.max(caret, anchor);
        int remaining = Math.max(0, limit - value.codePointCount(0, start) - value.codePointCount(end, value.length()));
        clean = clean.substring(0, clean.offsetByCodePoints(0, Math.min(remaining, clean.codePointCount(0, clean.length()))));
        value = value.substring(0, start) + clean + value.substring(end);
        caret = anchor = start + clean.length();
    }

    boolean keyPressed(Minecraft minecraft, int key, int modifiers) {
        if (Screen.isSelectAll(key)) {
            selectAll();
        } else if (Screen.isCopy(key) || Screen.isCut(key)) {
            if (caret != anchor) {
                if (!masked) minecraft.keyboardHandler.setClipboard(value.substring(Math.min(caret, anchor), Math.max(caret, anchor)));
                if (Screen.isCut(key)) insert("");
            }
        } else if (Screen.isPaste(key)) {
            insert(minecraft.keyboardHandler.getClipboard());
        } else if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
            boolean extend = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
            int step = key == GLFW.GLFW_KEY_LEFT ? -1 : 1;
            if (!extend && caret != anchor) caret = step < 0 ? Math.min(caret, anchor) : Math.max(caret, anchor);
            else if (step < 0 && caret > 0 || step > 0 && caret < value.length()) caret = value.offsetByCodePoints(caret, step);
            if (!extend) anchor = caret;
        } else if (key == GLFW.GLFW_KEY_HOME || key == GLFW.GLFW_KEY_END) {
            caret = key == GLFW.GLFW_KEY_HOME ? 0 : value.length();
            if ((modifiers & GLFW.GLFW_MOD_SHIFT) == 0) anchor = caret;
        } else if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) {
            int step = key == GLFW.GLFW_KEY_DELETE ? 1 : -1;
            if (caret == anchor && (step < 0 && caret > 0 || step > 0 && caret < value.length())) {
                anchor = value.offsetByCodePoints(caret, step);
            }
            if (caret != anchor) insert("");
        } else return false;
        return true;
    }

    void click(Font font, float localX, int width) {
        String display = display();
        int start = visibleStart(font, display, width);
        caret = anchor = start + font.plainSubstrByWidth(display.substring(start), Math.max(0, (int) localX)).length();
        if (caret > 0 && caret < value.length() && Character.isLowSurrogate(value.charAt(caret))) anchor = --caret;
    }

    private String display() { return masked ? "*".repeat(value.length()) : value; }

    private int visibleStart(Font font, String display, int width) {
        return caret - font.plainSubstrByWidth(display.substring(0, caret), width, true).length();
    }

    void paint(GuiGraphics graphics, Font font, int x, int y, int width, int height, boolean focused) {
        paint(graphics, font, x, y, width, height, focused, false);
    }

    void paint(GuiGraphics graphics, Font font, int x, int y, int width, int height, boolean focused, boolean grayscale) {
        TrsSkin.sunken(graphics, x, y, width, height);
        TrsSkin.rect(graphics, x + 1, y + 1, width - 2, height - 2, TrsSkin.FIELD_BG);
        paintContents(graphics, font, x + 4, y, width - 8, height, focused, TrsSkin.BLACK,
                grayscale ? 0xFF454545 : TrsSkin.NAVY, false);
    }

    void paintConsole(GuiGraphics graphics, Font font, int x, int y, int width, int height, boolean focused, int ink) {
        paintContents(graphics, font, x, y, width, height, focused, ink, 0xFF355577, true);
    }

    private void paintContents(GuiGraphics graphics, Font font, int textX, int y, int content, int height,
                               boolean focused, int ink, int highlight, boolean console) {
        String display = display();
        int start = focused ? visibleStart(font, display, content) : 0;
        String shown = font.plainSubstrByWidth(display.substring(start), content);
        int end = start + shown.length();
        int selectedStart = Math.clamp(Math.min(caret, anchor), start, end);
        int selectedEnd = Math.clamp(Math.max(caret, anchor), start, end);
        TrsSkin.textIn(graphics, font, shown, textX, y, height, ink);
        if (focused && selectedStart < selectedEnd) {
            String selected = display.substring(selectedStart, selectedEnd);
            int highlightX = textX + font.width(display.substring(start, selectedStart));
            TrsSkin.rect(graphics, highlightX, y + 3, font.width(selected), height - 6, highlight);
            TrsSkin.textIn(graphics, font, selected, highlightX, y, height, TrsSkin.WHITE);
        } else if (focused && System.currentTimeMillis() / 500 % 2 == 0) {
            int cursorX = textX + font.width(display.substring(start, Math.min(caret, end)));
            if (console) TrsSkin.rect(graphics, cursorX, y + height - 2, 5, 1, ink);
            else TrsSkin.vline(graphics, cursorX, y + 4, height - 8, ink);
        }
    }
}
