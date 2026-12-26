package cn.kycraft.kuayue.content.scheduling.dmis.client;

import cn.kycraft.kuayue.content.scheduling.dmis.DeskConnection;

import cn.kycraft.kuayue.client.ui.DeskPaint;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;

import static org.lwjgl.glfw.GLFW.*;

import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.client.gui.screens.Screen;

import java.util.*;
import java.util.function.*;

/** Shared, movable classic dialog. A dialog owns its edit buffer until confirmation. */
final class DeskDialog {
    final DispatchDesk d;
    final DeskPaint p;
    final String title;
    String shared = "", subject = "", sourceRevision = "";
    int tab, selectedRow;
    DeskDialog parent;
    IntConsumer openChild;
    int childRow = -2;

    void child(int index) {
        if (openChild == null || index < -1) return;
        openChild.accept(index);
        if (d.forms.dialog != this) {
            d.forms.dialog.parent = this;
            d.forms.dialog.childRow = index;
        }
    }

    void saveStack(CompoundTag v, DeskDialog top) {
        presentation(v, false);
        v.putInt("dialog.child", top.childRow);
        if (top != this) {
            var child = new CompoundTag();
            top.presentation(child, false);
            for (String key : child.getAllKeys()) v.put("sub." + key, child.get(key));
        }
        d.menus.presentation(v, false);
    }

    void restoreStack(CompoundTag v) {
        presentation(v, true);
        int row = v.getInt("dialog.child");
        if (row != -2) {
            child(row);
            if (d.forms.dialog != this) {
                var child = new CompoundTag();
                for (String key : v.getAllKeys()) if (key.startsWith("sub.")) child.put(key.substring(4), v.get(key));
                d.forms.dialog.presentation(child, true);
            }
        }
        d.menus.presentation(v, true);
    }
    BiConsumer<CompoundTag, Boolean> extra = (view, restore) -> {};

    // A table owns its pending edits until the operator confirms the dialog.
    <T> void table(List<T> rows, int[] selection, int columns,
                   Function<T, List<String>> encode, Function<List<String>, T> decode) {
        extra = (v, restore) -> {
            if (!restore) {
                var cells = new net.minecraft.nbt.ListTag();
                for (T row : rows) for (String cell : encode.apply(row))
                    cells.add(net.minecraft.nbt.StringTag.valueOf(cell));
                v.put("dialog.cells", cells);
                v.putInt("dialog.selection", selection[0]);
                return;
            }
            var cells = v.getList("dialog.cells", net.minecraft.nbt.Tag.TAG_STRING);
            if (cells.size() % columns != 0) return;
            var pending = new ArrayList<T>();
            try {
                for (int i = 0; i < cells.size(); i += columns) {
                    var row = new ArrayList<String>(columns);
                    for (int j = 0; j < columns; j++) row.add(cells.getString(i + j));
                    T item = decode.apply(row);
                    if (item == null) return;
                    pending.add(item);
                }
            } catch (IllegalArgumentException invalidRow) {
                return;
            }
            rows.clear();
            rows.addAll(pending);
            int i = v.getInt("dialog.selection");
            selection[0] = i < 0 || i >= rows.size() ? -1 : i;
        };
    }

    void selection(List<String> keys, int[] selection) {
        extra = (v, restore) -> {
            if (restore) selection[0] = keys.indexOf(v.getString("dialog.selectionKey"));
            else v.putString("dialog.selectionKey", selection[0] < 0 ? "" : keys.get(selection[0]));
        };
    }

    boolean matches(net.minecraft.nbt.CompoundTag view) {
        return shared.equals(view.getString("dialog")) && subject.equals(view.getString("dialog.subject"))
                && sourceRevision.equals(view.getString("dialog.revision"));
    }

    void presentation(net.minecraft.nbt.CompoundTag v, boolean restore) {
        if (!restore) {
            v.putString("dialog.subject", subject);
            v.putString("dialog.revision", sourceRevision);
            v.putInt("dialog.tab", tab);
            v.putInt("dialog.row", selectedRow);
            for (int i = 0; i < 4; i++) {
                var grid = grids.get(i);
                v.putInt("dialog.grid" + i, grid == null ? 0 : grid.start);
            }
            v.putInt("dialog.x", x);
            v.putInt("dialog.y", y);
            v.putInt("dialog.scroll", scroll);
            v.putString("dialog.focus", focus);
            v.putInt("dialog.caret", caret);
            v.putInt("dialog.anchor", anchor);
            // A fresh dialog must not inherit an earlier editor's optional fields.
            var keys = new net.minecraft.nbt.ListTag();
            values.forEach((key, value) -> {
                keys.add(net.minecraft.nbt.StringTag.valueOf(key));
                v.putString("dialog.v." + key, value);
            });
            v.put("dialog.keys", keys);
            var selected = new net.minecraft.nbt.ListTag();
            for (var key : flags) selected.add(net.minecraft.nbt.StringTag.valueOf(key));
            v.put("dialog.flags", selected);
        } else {
            x = Math.clamp(v.getInt("dialog.x"), 0, Math.max(0, d.w - w));
            y = Math.clamp(v.getInt("dialog.y"), 0, Math.max(0, d.h - h));
            // The receiving dialog has not necessarily painted its first row yet.
            scroll = Math.clamp(v.getInt("dialog.scroll"), 0, 100000);
            tab = Math.clamp(v.getInt("dialog.tab"), 0, 5);
            selectedRow = Math.clamp(v.getInt("dialog.row"), 0, 100000);
            for (int i = 0; i < 4; i++) {
                int start = Math.clamp(v.getInt("dialog.grid" + i), 0, 100000);
                if (start > 0 || grids.containsKey(i)) grids.computeIfAbsent(i, k -> new GridCursor()).start = start;
            }
            for (var key : v.getList("dialog.keys", net.minecraft.nbt.Tag.TAG_STRING)) {
                String name = key.getAsString();
                if (name.length() <= 60 && v.contains("dialog.v." + name))
                    values.put(name, v.getString("dialog.v." + name));
            }
            String field = v.getString("dialog.focus");
            if (field.isEmpty() || values.containsKey(field) || fields.contains(field)) focus = field;
            caret = Math.clamp(v.getInt("dialog.caret"), 0, val(focus).length());
            anchor = Math.clamp(v.getInt("dialog.anchor"), 0, val(focus).length());
            if (v.contains("dialog.flags")) {
                flags.clear();
                for (var entry : v.getList("dialog.flags", net.minecraft.nbt.Tag.TAG_STRING))
                    flags.add(entry.getAsString());
            }
        }
        extra.accept(v, restore);
    }

    final int w, h;
    int x, y, scroll, maxScroll;
    private final Map<Integer, GridCursor> grids = new HashMap<>();
    private int gridCount;

    private static final class GridCursor {
        int start, limit, left, top, width, height;

        void move(int n) {
            start = Math.clamp(start + n, 0, Math.max(0, limit));
        }
    }

    void showRow(int index) {
        GridCursor grid = grids.get(0);
        if (grid != null) grid.start = Math.clamp(index - 5, 0, Math.max(0, grid.limit));
    }

    // Give a document its own viewport, even when two other tables share the dialog.
    private String document;
    private int documentWidth;
    private final List<String> lines = new ArrayList<>();

    void textPage(String text, int left, int top, int width, int rows) {
        var cursor = grids.computeIfAbsent(gridCount++, k -> new GridCursor());
        cursor.left = left;
        cursor.top = top;
        cursor.width = width;
        cursor.height = rows * 17 + 24;
        if (!text.equals(document) || width != documentWidth) {
            document = text;
            documentWidth = width;
            cursor.start = 0;
            lines.clear();
            var line = new StringBuilder();
            int pixels = 0;
            for (String glyph : text.codePoints().mapToObj(Character::toString).toList()) {
                int size = p.width(glyph);
                if (glyph.equals("\n") || pixels + size >= width - 16) {
                    lines.add(line.toString());
                    line.setLength(0);
                    pixels = 0;
                }
                if (!glyph.equals("\n")) {
                    line.append(glyph);
                    pixels += size;
                }
            }
            lines.add(line.toString());
        }
        cursor.limit = Math.max(0, lines.size() - rows);
        cursor.move(0);
        p.well(left, top, width, cursor.height, WHITE);
        for (int n = cursor.start; n < Math.min(lines.size(), cursor.start + rows); n++)
            p.text(lines.get(n), left + 5, top + 5 + (n - cursor.start) * 17);
        if (cursor.limit > 0) p.text("滚轮翻阅 " + (cursor.start + 1) + "–"
                + (cursor.start + rows) + "/" + lines.size(), left + 5, top + 5 + rows * 17);
    }

    void wheel(int n) {
        for (var g : grids.values())
            if (p.mx - x >= g.left
                    && p.mx - x < g.left + g.width
                    && p.my - y >= g.top
                    && p.my - y < g.top + g.height
                    && g.limit > 0) {
                g.move(n * 3);
                return;
            }
        scroll = Math.clamp(scroll + n * 3, 0, Math.max(0, maxScroll));
    }

    final Map<String, String> values = new LinkedHashMap<>();
    final Set<String> flags = new HashSet<>();
    final Map<String, Integer> firstLines = new HashMap<>();
    final List<String> fields = new ArrayList<>();
    String focus = "";
    int caret, anchor;
    Runnable paint = () -> {}, cancel, confirm;

    DeskDialog(DispatchDesk d, String title, int w, int h) {
        this.d = d;
        p = d.p;
        this.title = title;
        this.w = w;
        this.h = h;
        x = (d.w - w) / 2;
        y = (d.h - h) / 2;
        cancel = this::close;
        confirm = this::close;
    }

    void close() {
        if (d.forms.dialog == this) d.forms.dialog = null;
        d.menus.close();
    }

    void done() {
        d.save();
        close();
    }

    void draw() {
        p.translate(x, y);
        p.bevel(0, 0, w, h, false);
        p.title(3, 3, w - 6, title);
        p.hit(
                3,
                3,
                w - 25,
                18,
                () -> {
                    int a = p.mx - x, b = p.my - y;
                    d.drag =
                            end -> {
                                x = Math.clamp(p.mx - a, 0, d.w - w);
                                y = Math.clamp(p.my - b, 0, d.h - h);
                            };
                });
        p.captionButton(w - 21, 5, 2, cancel);
        fields.clear();
        gridCount = 0;
        maxScroll = 0;
        paint.run();
        grids.keySet().removeIf(i -> i >= gridCount);
        p.translate(0, 0);
    }

    void pair(int x, int y, int width, int gap) {
        p.button("确认", x, y, width, 23, confirm);
        p.button("取消", x + width + gap, y, width, 23, cancel);
    }

    String val(String key) {
        return values.getOrDefault(key, "");
    }

    void put(String key, String v) {
        values.put(key, v);
        if (key.equals(focus)) caret = anchor = v.length();
    }

    void focus(String key) {
        focus = key;
        anchor = 0;
        caret = val(key).length();
    }

    void field(String key, int a, int b, int width) {
        area(key, a, b, width, 22);
    }

    void read(String value, int a, int b, int width) {
        p.well(a, b, width, 22, FACE);
        p.text(value, a + 4, b + 5, DARK, width - 8);
    }

    void area(String key, int a, int b, int width, int height) {
        fields.add(key);
        p.well(a, b, width, height, WHITE);
        String value = val(key);
        boolean active = key.equals(focus);
        int low = Math.min(caret, anchor), high = Math.max(caret, anchor);
        int dx = a + 4;
        int dy = b + 5, cursor = 0;
        if (active && height < 30)
            dx -= Math.max(0, p.width(value.substring(0, caret)) - width + 12);
        p.clip(a + 2, b + 2, width - 4, height - 4);
        var lines = new ArrayList<String>();
        var positions = new ArrayList<Integer>();
        int current = 0;
        for (String raw : value.split("\n", -1)) {
            int begin = 0;
            do {
                int end = raw.length();
                if (height > 25) {
                    end = begin;
                    while (end < raw.length()
                            && p.width(raw.substring(begin, end + 1)) < width - 10) end++;
                    if (end == begin && end < raw.length()) end++;
                }
                lines.add(raw.substring(begin, end));
                positions.add(cursor + begin);
                if (active && caret >= cursor + begin) current = lines.size() - 1;
                begin = end;
            } while (begin < raw.length() && height > 25);
            cursor += raw.length() + 1;
        }
        int visible = Math.max(1, (height - 5) / 16), first = firstLines.getOrDefault(key, 0);
        if (active) first = Math.clamp(first, Math.max(0, current - visible + 1), current);
        first = Math.min(first, Math.max(0, lines.size() - visible));
        firstLines.put(key, first);
        int line = 0;
        for (int k = first; k < Math.min(lines.size(), first + visible); k++) {
            String part = lines.get(k);
            int pos = positions.get(k);
            int ty = dy + line * 16;
            if (active && low < pos + part.length() && high > pos) {
                int l = Math.max(0, low - pos), r = Math.min(high - pos, part.length());
                int x1 = dx + p.width(part.substring(0, l)),
                        x2 = dx + p.width(part.substring(0, r));
                p.fill(x1, ty - 1, x2 - x1, 14, NAVY);
                p.text(part.substring(0, l), dx, ty);
                p.text(part.substring(l, r), x1, ty, WHITE);
                p.text(part.substring(r), x2, ty);
            } else p.text(part, dx, ty);
            if (active
                    && current == k
                    && caret >= pos
                    && caret <= pos + part.length()
                    && System.currentTimeMillis() / 500 % 2 == 0)
                p.fill(dx + p.width(part.substring(0, caret - pos)), ty - 1, 1, 14, BLACK);
            final int start = dx;
            p.hit(
                    a,
                    ty - 4,
                    width,
                    16,
                    () -> {
                        int n = 0;
                        while (n < part.length()
                                && p.width(part.substring(0, n + 1)) < p.mx - x - start + 3) n++;
                        focus = key;
                        caret = anchor = pos + n;
                    });
            line++;
        }
        p.unclip();
        if (height > 25 && lines.size() <= visible)
            p.hit(
                    a,
                    Math.min(b + height, dy + line * 16 - 4),
                    width,
                    Math.max(0, b + height - dy - line * 16 + 4),
                    () -> {
                        focus = key;
                        caret = anchor = value.length();
                    });
    }

    void edit(String inserted) {
        if (focus.isEmpty()) return;
        String v = val(focus);
        int i = Math.min(caret, anchor), j = Math.max(caret, anchor);
        int limit = !focus.equals("body") ? DeskConnection.TITLE_LIMIT
                : shared.equals("order") ? DeskConnection.ORDER_TEXT_LIMIT : DeskConnection.BODY_LIMIT;
        if (inserted.length() + v.length() - (j - i) > limit) {
            d.notice("内容过长");
            return;
        }
        values.put(focus, v.substring(0, i) + inserted + v.substring(j));
        anchor = caret = i + inserted.length();
    }

    void key(int code, int mods) {
        boolean shift = (mods & GLFW_MOD_SHIFT) != 0;
        if (code == GLFW_KEY_ENTER || code == GLFW_KEY_KP_ENTER) {
            if (focus.equals("body") && (mods & GLFW_MOD_CONTROL) == 0) edit("\n");
            else confirm.run();
            return;
        }
        if (code == GLFW_KEY_TAB && !fields.isEmpty()) {
            focus(
                    fields.get(
                            Math.floorMod(
                                    fields.indexOf(focus) + (shift ? -1 : 1), fields.size())));
            return;
        }
        if (focus.isEmpty()) return;
        String v = val(focus);
        var keys = Minecraft.getInstance().keyboardHandler;
        if (Screen.isSelectAll(code)) {
            focus(focus);
            return;
        }
        if (Screen.isCopy(code) || Screen.isCut(code)) {
            keys.setClipboard(v.substring(Math.min(anchor, caret), Math.max(anchor, caret)));
            if (Screen.isCut(code)) edit("");
            return;
        }
        if (Screen.isPaste(code)) {
            edit(
                    keys.getClipboard()
                            .replace("\r", "")
                            .replace("\n", focus.equals("body") ? "\n" : " "));
            return;
        }
        if (code == GLFW_KEY_BACKSPACE || code == GLFW_KEY_DELETE) {
            if (anchor == caret)
                anchor = Math.clamp(caret + (code == GLFW_KEY_DELETE ? 1 : -1), 0, v.length());
            edit("");
            return;
        }
        switch (code) {
            case GLFW_KEY_LEFT -> caret = Math.max(0, caret - 1);
            case GLFW_KEY_RIGHT -> caret = Math.min(v.length(), caret + 1);
            case GLFW_KEY_UP, GLFW_KEY_DOWN -> {
                int start = v.lastIndexOf('\n', caret - 1) + 1, end = v.indexOf('\n', caret);
                if (code == GLFW_KEY_UP)
                    caret =
                            start == 0
                                    ? 0
                                    : Math.min(
                                            start - 1,
                                            v.lastIndexOf('\n', start - 2) + 1 + caret - start);
                else {
                    int after = end < 0 ? -1 : v.indexOf('\n', end + 1);
                    caret =
                            end < 0
                                    ? v.length()
                                    : Math.min(
                                            after < 0 ? v.length() : after,
                                            end + 1 + caret - start);
                }
            }
            case GLFW_KEY_HOME -> caret = 0;
            case GLFW_KEY_END -> caret = v.length();
            default -> {
                return;
            }
        }
        if (!shift) anchor = caret;
    }

    void combo(String key, int a, int b, int width, List<String> choices) {
        combo(key, a, b, width, choices, v -> put(key, v));
    }

    void combo(String key, int a, int b, int width, List<String> choices, Consumer<String> setter) {
        p.well(a, b, width, 21, WHITE);
        p.text(val(key), a + 4, b + 5, BLACK, width - 27);
        p.bevel(a + width - 19, b + 2, 17, 17, false);
        p.arrow(a + width - 11, b + 10, 1, BLACK);
        d.menus.combo(key, x + a, y + b + 21, width, choices, setter, false);
        p.hit(a, b, width, 21, () -> d.menus.combo(key, x + a, y + b + 21, width, choices, setter, true));
    }

    void check(String key, String label, int x, int y, int width) {
        p.check(label, x, y, width, flags.contains(key), false, () -> toggle(key));
    }

    void toggle(String key) {
        if (!flags.add(key)) flags.remove(key);
    }

    void radio(String key, String label, int x, int y, int width) {
        p.check(label, x, y, width, val(key).equals(label), true, () -> put(key, label));
    }

    void grid(
            int x,
            int y,
            int width,
            int height,
            String[] cols,
            int[] widths,
            List<String[]> data,
            int selected,
            IntConsumer pick) {
        var cursor = grids.computeIfAbsent(gridCount++, k -> new GridCursor());
        cursor.left = x;
        cursor.top = y;
        cursor.width = width;
        cursor.height = height;
        p.well(x, y, width, height, GRAY);
        int xx = x + 2;
        for (int i = 0; i < cols.length; i++) {
            p.bevel(xx, y + 2, widths[i], 19, false);
            p.center(cols[i], xx, y + 2, widths[i], 19, BLACK);
            xx += widths[i];
        }
        int visible = (height - 23) / 19;
        int maxScroll = cursor.limit = Math.max(0, data.size() - visible);
        cursor.move(0);
        int scroll = cursor.start;
        if (gridCount == 1) this.scroll = scroll;
        for (int i = scroll; i < Math.min(data.size(), scroll + visible); i++) {
            var row = data.get(i);
            xx = x + 2;
            int yy = y + 21 + (i - scroll) * 19;
            boolean on = selected == i;
            for (int j = 0; j < cols.length; j++) {
                int cw = widths[j];
                p.fill(xx, yy, cw - 1, 18, on ? NAVY : j == 0 ? FACE : WHITE);
                var s = row[j];
                boolean actual = s.startsWith("*");
                if (s.equals("☐") || s.equals("☑"))
                    p.check("选中", xx + 8, yy + 1, cw - 10, s.equals("☑"), false, () -> {});
                else
                    p.center(
                            actual ? s.substring(1) : s,
                            xx,
                            yy,
                            cw,
                            18,
                            on ? WHITE : actual ? RED : BLACK);
                xx += cw;
            }
            int n = i;
            if (pick != null) p.hit(x + 2, yy, width - 4, 19, () -> pick.accept(n));
        }
        if (maxScroll > 0) {
            int a = x + width - 18;
            p.fill(a, y + 2, 16, height - 4, 0xffe2dfd8);
            p.button("", a, y + 2, 16, 16, () -> cursor.move(-1));
            p.arrow(a + 8, y + 9, 0, BLACK);
            p.button("", a, y + height - 18, 16, 16, () -> cursor.move(1));
            p.arrow(a + 8, y + height - 9, 1, BLACK);
            int track = height - 36, s = Math.max(16, track * visible / data.size());
            p.bevel(a, y + 18 + (track - s) * scroll / maxScroll, 16, s, false);
            p.hit(
                    a,
                    y + 18,
                    16,
                    track,
                    () ->
                            d.drag =
                                    done ->
                                            cursor.start =
                                                    Math.clamp(
                                                            (p.my - this.y - y - 18 - s / 2)
                                                                    * maxScroll
                                                                    / Math.max(1, track - s),
                                                            0,
                                                            maxScroll));
        }
    }
}
