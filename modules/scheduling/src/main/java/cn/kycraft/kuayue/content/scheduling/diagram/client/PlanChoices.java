package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.client.DeskPaint.*;

import static org.lwjgl.glfw.GLFW.*;

import java.util.List;
import java.util.function.IntConsumer;

/** The open list belongs to the form, so it can overlap the rows below its field. */
final class PlanChoices {
    private static final int ROW = 23;
    private final int x, y, width, rows;
    private final List<String> entries;
    private final IntConsumer select;
    private int first, active;

    PlanChoices(
            int x,
            int y,
            int width,
            int bottom,
            List<String> entries,
            int selected,
            IntConsumer select) {
        this.x = x;
        this.width = width;
        this.entries = entries;
        this.select = select;
        int below = (bottom - y - 24 - 4) / ROW, above = (y - 8) / ROW;
        rows = Math.min(Math.min(8, entries.size()), Math.max(1, Math.max(above, below)));
        this.y = below >= rows ? y + 24 : y - rows * ROW - 4;
        active = selected;
        first = Math.clamp(selected - rows / 2, 0, entries.size() - rows);
    }

    int[] position(int left, int top) {
        return new int[]{left, top, first, active};
    }

    void restore(int[] position) {
        if (position.length != 4 || rows == 0) return;
        first = Math.clamp(position[2], 0, entries.size() - rows);
        active = Math.clamp(position[3], first, first + rows - 1);
    }

    void scroll(int step) {
        first = Math.clamp(first + step, 0, entries.size() - rows);
        active = Math.clamp(active, first, first + rows - 1);
    }

    boolean key(int key) {
        switch (key) {
            case GLFW_KEY_ESCAPE, GLFW_KEY_TAB -> {
                return true;
            }
            case GLFW_KEY_ENTER, GLFW_KEY_KP_ENTER -> {
                select.accept(active);
                return true;
            }
            case GLFW_KEY_UP -> active--;
            case GLFW_KEY_DOWN -> active++;
            case GLFW_KEY_PAGE_UP -> active -= rows;
            case GLFW_KEY_PAGE_DOWN -> active += rows;
            case GLFW_KEY_HOME -> active = 0;
            case GLFW_KEY_END -> active = entries.size() - 1;
        }
        active = Math.clamp(active, 0, entries.size() - 1);
        first = Math.clamp(first, active - rows + 1, active);
        return false;
    }

    void draw(DeskPaint p, Runnable close) {
        int height = rows * ROW + 4;
        p.hits.clear();
        p.hit(-p.ox, -p.oy, Integer.MAX_VALUE, Integer.MAX_VALUE, close);
        p.fill(x + 2, y + 2, width, height, 0x55000000);
        p.fill(x, y, width, height, WHITE);
        p.box(x, y, width, height, BLACK);
        int w = width - 4;
        if (entries.size() > rows) {
            w -= 17;
            int sx = x + width - 18;
            p.fill(sx, y + 1, 17, height - 2, FACE);
            p.button("", sx, y + 1, 17, 17, () -> scroll(-1));
            p.arrow(sx + 8, y + 9, 0, BLACK);
            p.button("", sx, y + height - 18, 17, 17, () -> scroll(1));
            p.arrow(sx + 8, y + height - 10, 1, BLACK);
            int track = height - 36;
            int thumb = Math.max(10, track * rows / entries.size());
            int top = y + 18 + (track - thumb) * first / (entries.size() - rows);
            p.bevel(sx, top, 17, thumb, false);
            p.hit(sx, y + 18, 17, track, () -> scroll(p.my - p.oy < top ? -rows : rows));
        }
        for (int i = 0; i < rows; i++) {
            int index = first + i, top = y + 2 + i * ROW;
            boolean current = index == active;
            if (current || p.hover(x + 2, top, w, ROW))
                p.fill(x + 2, top, w, ROW, current ? NAVY : 0xffddeaff);
            p.text(entries.get(index), x + 6, top + 5, current ? WHITE : BLACK, w - 8);
            p.hit(
                    x + 2,
                    top,
                    w,
                    ROW,
                    () -> {
                        close.run();
                        select.accept(index);
                    });
        }
    }
}
