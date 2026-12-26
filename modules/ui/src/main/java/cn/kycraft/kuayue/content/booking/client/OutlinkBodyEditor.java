package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractScrollWidget;
import net.minecraft.client.gui.components.MultilineTextField;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;

final class OutlinkBodyEditor extends AbstractScrollWidget {
    private static final int LIMIT = 1200;
    private static final int LINE_HEIGHT = 10;
    private final Font font;
    private final Text text;
    private final String placeholder;
    private final int limit, background, ink;
    private final boolean showCount;

    OutlinkBodyEditor(Font font, int x, int y, int width, int height) {
        this(font, x, y, width, height, "邮件正文", "在此输入邮件正文", LIMIT, TrsSkin.WHITE, TrsSkin.BLACK);
    }

    OutlinkBodyEditor(Font font, int x, int y, int width, int height, String label, String placeholder,
                     int limit, int background, int ink) {
        super(x, y, width, height, Component.literal(label));
        this.font = font;
        this.placeholder = placeholder;
        this.limit = limit;
        this.background = background;
        this.ink = ink;
        showCount = !placeholder.isEmpty();
        text = new Text(font, width - totalInnerPadding() - 1);
        text.setCharacterLimit(limit);
        text.setCursorListener(this::revealCursor);
    }

    String getValue() { return text.value(); }
    void setValue(String value) { text.setValue(value); }

    void selection(net.minecraft.nbt.CompoundTag view, boolean restore) {
        if (!restore) {
            var selection = text.selection();
            view.putInt("cursor", text.cursor());
            view.putInt("anchor", selection.beginIndex() == text.cursor() ? selection.endIndex() : selection.beginIndex());
            view.putDouble("offset", scrollAmount());
            return;
        }
        text.setSelecting(false);
        text.seekCursor(net.minecraft.client.gui.components.Whence.ABSOLUTE, Math.clamp(view.getInt("anchor"), 0, getValue().length()));
        text.setSelecting(true);
        text.seekCursor(net.minecraft.client.gui.components.Whence.ABSOLUTE, Math.clamp(view.getInt("cursor"), 0, getValue().length()));
        text.setSelecting(false);
        setScrollAmount(view.getDouble("offset"));
    }

    @Override protected void renderBackground(GuiGraphics g) {
        TrsSkin.rect(g, getX(), getY(), getWidth(), getHeight(), background);
        TrsSkin.sunken(g, getX(), getY(), getWidth(), getHeight());
    }

    @Override protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = getX() + innerPadding();
        int y = getY() + innerPadding();
        String value = text.value();
        if (value.isEmpty() && !isFocused()) {
            g.drawString(font, placeholder, x, y, TrsSkin.SILVER_DARK, false);
            return;
        }
        var selection = text.hasSelection() && isFocused() ? text.selection() : null;
        int cursorLine = text.getLineAtCursor();
        for (int lineNumber = 0; lineNumber < text.getLineCount(); lineNumber++) {
            var line = text.line(lineNumber);
            int from = line.beginIndex();
            int to = line.endIndex();
            if (selection != null && selection.beginIndex() <= to && selection.endIndex() > from) {
                int start = Math.max(from, selection.beginIndex());
                int end = Math.min(to, selection.endIndex());
                int left = x + font.width(value.substring(from, start));
                int right = x + font.width(value.substring(from, end)) + (selection.endIndex() > to ? 3 : 0);
                TrsSkin.rect(g, left, y - 1, right - left, LINE_HEIGHT, background == TrsSkin.WHITE ? 0xFFBED5F4 : 0xFF3F639A);
            }
            g.drawString(font, value.substring(from, to), x, y, ink, false);
            if (isFocused() && lineNumber == cursorLine && Util.getMillis() / 450 % 2 == 0) {
                int cursor = Math.clamp(text.cursor(), from, to);
                TrsSkin.vline(g, x + font.width(value.substring(from, cursor)), y - 1, LINE_HEIGHT, ink);
            }
            y += LINE_HEIGHT;
        }
    }

    @Override protected void renderDecorations(GuiGraphics g) {
        super.renderDecorations(g);
        if (showCount) TrsSkin.textInRight(g, font, getValue().length() + "/" + limit, getX() + getWidth(),
                getY() + getHeight(), 14, TrsSkin.SILVER_DARK);
    }

    private void revealCursor() {
        int top = text.getLineAtCursor() * LINE_HEIGHT;
        int bottom = top + LINE_HEIGHT + totalInnerPadding();
        if (top < scrollAmount()) setScrollAmount(top);
        else if (bottom > scrollAmount() + getHeight()) setScrollAmount(bottom - getHeight());
    }

    private void seek(double x, double y) {
        int row = Math.max(0, (int) Math.floor((y - getY() - innerPadding() + scrollAmount()) / LINE_HEIGHT));
        text.seekCursorToPoint(x - getX() - innerPadding(), row * font.lineHeight);
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button != 0 || !withinContentAreaPoint(x, y)) return super.mouseClicked(x, y, button);
        text.setSelecting(Screen.hasShiftDown());
        seek(x, y);
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (super.mouseDragged(x, y, button, dx, dy)) return true;
        if (button != 0 || !withinContentAreaPoint(x, y)) return false;
        text.setSelecting(true);
        seek(x, y);
        text.setSelecting(Screen.hasShiftDown());
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) { return text.keyPressed(key); }

    @Override public boolean charTyped(char c, int modifiers) {
        if (!isFocused() || !StringUtil.isAllowedChatCharacter(c)) return false;
        text.insertText(Character.toString(c));
        return true;
    }

    @Override protected int getInnerHeight() { return text.getLineCount() * LINE_HEIGHT; }
    @Override protected double scrollRate() { return LINE_HEIGHT; }

    @Override protected void updateWidgetNarration(NarrationElementOutput narration) {
        narration.add(NarratedElementType.TITLE, getMessage());
    }
    private record Span(int beginIndex, int endIndex) {}

    private static final class Text extends MultilineTextField {
        Text(Font font, int width) { super(font, width); }

        Span line(int number) { return span(getLineView(number)); }
        Span selection() { return span(getSelected()); }

        private static Span span(StringView view) {
            return new Span(view.beginIndex(), view.endIndex());
        }
    }
}
