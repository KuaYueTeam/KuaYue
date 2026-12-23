package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;

final class KuaYueContextMenu {
    record Item(String label, Runnable action, boolean separator) {
        Item(String label, Runnable action) { this(label, action, false); }
    }

    static Item separator() { return new Item("", null, true); }
    static final int ROW = 15;
    private final int x;
    private final int y;
    private final int width;
    private final List<Item> items;
    private int selected = -1;

    KuaYueContextMenu(Font font, float x, float y, int bottom, List<Item> items) {
        this.items = List.copyOf(items);
        width = Math.clamp(items.stream().mapToInt(item -> font.width(item.label())).max().orElse(0) + 14, 92, 290);
        this.x = Math.clamp(Math.round(x), 0, KuaYueDesktop.WIDTH - width);
        this.y = Math.clamp(Math.round(y), 0, bottom - height() - 2);
    }

    private static final int SEPARATOR = 7;

    private int height() {
        int total = 4;
        for (var item : items) total += item.separator() ? SEPARATOR : ROW;
        return total;
    }

    private int top(int index) {
        int top = y + 2;
        for (int i = 0; i < index; i++) top += items.get(i).separator() ? SEPARATOR : ROW;
        return top;
    }

    void paint(GuiGraphics graphics, Font font) {
        TrsSkin.rect(graphics, x, y, width, height(), TrsSkin.SILVER);
        TrsSkin.raised(graphics, x, y, width, height());
        for (int index = 0; index < items.size(); index++) {
            var item = items.get(index);
            int rowTop = top(index);
            if (item.separator()) {
                TrsSkin.hline(graphics, x + 3, rowTop + 3, width - 6, TrsSkin.SILVER_DARK);
                TrsSkin.hline(graphics, x + 3, rowTop + 4, width - 6, TrsSkin.WHITE);
                continue;
            }
            boolean highlight = selected == index && item.action() != null;
            if (highlight) TrsSkin.rect(graphics, x + 2, rowTop, width - 4, ROW, TrsSkin.NAVY);
            TrsSkin.textIn(graphics, font, font.plainSubstrByWidth(item.label(), width - 10), x + 5, rowTop, ROW,
                    highlight ? TrsSkin.WHITE : item.action() == null ? TrsSkin.SILVER_DARK : TrsSkin.BLACK);
        }
    }

    void hover(float mouseX, float mouseY) {
        selected = -1;
        if (mouseX < x + 2 || mouseX >= x + width - 2) return;
        for (int index = 0; index < items.size(); index++) {
            var item = items.get(index);
            if (item.separator()) continue;
            int rowTop = top(index);
            if (mouseY >= rowTop && mouseY < rowTop + ROW) {
                selected = index;
                return;
            }
        }
    }

    Runnable action(float mouseX, float mouseY) {
        hover(mouseX, mouseY);
        return selectedAction();
    }

    Runnable selectedAction() {
        return selected >= 0 ? items.get(selected).action() : null;
    }

    void step(int direction) {
        int next = selected < 0 && direction < 0 ? 0 : selected;
        for (int i = 0; i < items.size(); i++) {
            next = Math.floorMod(next + direction, items.size());
            if (items.get(next).separator() || items.get(next).action() == null) continue;
            selected = next;
            return;
        }
    }
}
