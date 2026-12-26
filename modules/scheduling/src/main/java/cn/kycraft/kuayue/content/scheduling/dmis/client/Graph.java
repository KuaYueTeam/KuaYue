package cn.kycraft.kuayue.content.scheduling.dmis.client;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.content.scheduling.dmis.*;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import net.minecraft.nbt.CompoundTag;

import java.util.*;

/** Diagram view. Mouse picks, ink and drag previews all use the same time/row transform. */
final class Graph {
    static final String[] FILTERS = {"上行", "下行", "上下行", "客车", "货车", "客货车"};
    final DispatchDesk d;
    final DeskPaint p;
    final Set<Integer> expanded = new HashSet<>();
    int[] rows = new int[0];
    int[] offsets = new int[0];
    List<Train> basic = List.of();
    double scale = 3, spacing = 47;
    int left, top, right, bottom, origin, scroll, endY, toolPage, areaX, areaY;
    int direction = 2, kind = 2, blue, red;
    boolean mouseReport;
    Train selected, draft, editing;
    private int prefix;
    private static final Set<String> TOOLS = Set.of("区间封锁", "区间慢行", "电网检修", "区间变更闭塞方式",
            "区间作业(前行)", "区间作业(折返)", "轻型车辆", "站内封锁", "站内缓行", "站内天窗修", "图表注解", "记事注解");
    Mark extending;
    private final List<Caption> captions = new ArrayList<>();

    private record Caption(int left, int top, int right, int bottom) {
        boolean overlaps(Caption b) {
            return right >= b.left && left <= b.right && bottom >= b.top && top <= b.bottom;
        }
    }

    int idx, adjustEnd = -1;
    Mark mark;
    String tool = "";
    int start = -1, startRow, dragPoint;
    boolean depart, draggingPoint;

    Graph(DispatchDesk d) {
        this.d = d;
        p = d.p;
    }

    void bind(boolean initial) {
        if (!initial) {
            // The dispatcher receives new reports while drawing. Rebind references, not the editor.
            if (selected != null && !d.book.trains.contains(selected))
                select(selected.runKey, selectedCall(), idx);
            if (editing != null && !d.book.trains.contains(editing)) {
                var view = new CompoundTag();
                new ChartDrawing(draft, editing, prefix).write(view);
                restoreDrawing(view);
            }
            if (mark != null && !d.book.marks.contains(mark)) {
                mark = null;
                extending = null;
            }
            return;
        }
        clear();
        expanded.clear();
        rows = new int[d.rows().size()];
        offsets = new int[rows.length];
        if (d.book.online()) {
            origin = Math.max(minTime(), d.currentMinute() - 75);
            blue = d.currentMinute() + 180;
            red = blue + 180;
            basic = d.menu.network.basic == null ? List.of() : d.menu.network.basic.trains;
        }
    }

    private String selectedCall() {
        return selected != null && idx >= 0 && idx < selected.calls.size() ? point().key : "";
    }

    private void select(String run, String call, int fallback) {
        Train train = ChartDrawing.service(d.book, run);
        int index = ChartDrawing.index(train, call, fallback);
        selected = index < 0 ? null : train;
        idx = Math.max(0, index);
    }

    private void restoreDrawing(CompoundTag view) {
        var drawing = ChartDrawing.read(view, d.book);
        draft = drawing == null ? null : drawing.draft();
        editing = drawing == null ? null : drawing.editing();
        prefix = drawing == null ? 0 : drawing.prefix();
        if (editing != null) idx = prefix - 1;
    }

    void presentation(CompoundTag v, boolean restore) {
        if (!restore) {
            v.putString("run", selected == null ? "" : selected.runKey);
            v.putInt("call", idx);
            v.putString("callKey", selectedCall());
            v.putString("chart.adjustEnd", selected != null && adjustEnd > idx && adjustEnd < selected.calls.size()
                    ? selected.calls.get(adjustEnd).key : "");
            v.putIntArray("chart.expanded", expanded.stream().mapToInt(Integer::intValue).sorted().toArray());
            v.putInt("chart.blue", blue);
            v.putInt("chart.red", red);
            v.putBoolean("chart.report", mouseReport);
            v.putString("chart.tool", tool);
            v.putInt("chart.start", start);
            v.putInt("chart.row", startRow);
            v.putString("chart.mark", mark == null ? "" : mark.type);
            v.putIntArray("chart.range", mark == null ? new int[0]
                    : new int[]{d.book.marks.indexOf(mark), mark.row, mark.from, mark.to});
            v.putBoolean("chart.extend", extending != null);
            new ChartDrawing(draft, editing, prefix).write(v);
            return;
        }
        if (draggingPoint) return;
        select(v.getString("run"), v.getString("callKey"), v.getInt("call"));
        adjustEnd = ChartDrawing.index(selected, v.getString("chart.adjustEnd"), -1);
        expanded.clear();
        for (int row : v.getIntArray("chart.expanded"))
            if (row >= 0 && row < rows.length) expanded.add(row);
        blue = Math.clamp(v.getInt("chart.blue"), -LIMIT, LIMIT - 1);
        red = Math.clamp(v.getInt("chart.red"), blue + 1, LIMIT);
        mouseReport = v.getBoolean("chart.report");
        tool = TOOLS.contains(v.getString("chart.tool")) ? v.getString("chart.tool") : "";
        startRow = v.getInt("chart.row");
        start = tool.isEmpty() || startRow < 0 || startRow >= rows.length
                ? -1 : Math.clamp(v.getInt("chart.start"), -1, LIMIT);
        mark = findMark(v.getString("chart.mark"), v.getIntArray("chart.range"));
        extending = v.getBoolean("chart.extend") && d.book.marks.contains(mark) ? mark : null;
        restoreDrawing(v);
    }

    private Mark findMark(String type, int[] range) {
        if (!TOOLS.contains(type) || range.length != 4 || range[1] < 0 || range[1] >= rows.length
                || range[2] < 0 || range[2] > range[3] || range[3] > LIMIT) return null;
        if (range[0] == -1) {
            if (mark != null && !d.book.marks.contains(mark) && mark.type.equals(type)
                    && mark.row == range[1] && mark.from == range[2] && mark.to == range[3]) return mark;
            return new Mark(type, range[1], range[2], range[3], type);
        }
        if (range[0] < 0 || range[0] >= d.book.marks.size()) return null;
        var m = d.book.marks.get(range[0]);
        return m.type.equals(type) && m.row == range[1] && m.from == range[2] && m.to == range[3] ? m : null;
    }

    int minTime() {
        if (!d.book.online()) return 0;
        int earliest = 0;
        for (var t : d.book.trains)
            if (!t.calls.isEmpty()) earliest = Math.min(earliest, t.start().arr);
        return earliest < 0 ? Math.max(-LIMIT, Math.floorDiv(earliest - 60, 60) * 60) : 0;
    }

    int x(int t) {
        return left + (int) Math.round((t - origin) * scale);
    }

    int timeAt(int x) {
        return Math.clamp(origin + (int) Math.round((x - left) / scale), minTime(), LIMIT);
    }

    int rowAt(int y) {
        int best = 0;
        for (int i = 0; i < rows.length; i++)
            if (Math.abs(y - rows[i]) < Math.abs(y - rows[best])) best = i;
        return best;
    }

    int at(Call c) {
        return rows[c.row]
                + (expanded.contains(c.row)
                        ? (Math.max(0, d.book.tracks(c.row).indexOf(c.track)) + 1) * 10
                        : 0);
    }

    int lastVisible() {
        return timeAt(right);
    }

    String selection() {
        return selected == null
                ? ""
                : selected.number
                        + "   "
                        + d.rows().get(point().row)
                        + "    "
                        + d.book.moment(point().arr)
                        + " / "
                        + d.book.moment(point().dep)
                        + "    "
                        + point().track;
    }

    String state() {
        return extending != null
                ? "延长画线"
                : draft != null
                        ? "画线"
                        : !tool.isEmpty()
                                ? tool
                                : mouseReport ? "鼠标收点" : draggingPoint ? "改车状态" : "正常";
    }

    Call point() {
        return selected.calls.get(idx);
    }

    void clear() {
        escape();
        selected = null;
        idx = 0;
        mark = null;
        adjustEnd = -1;
    }

    boolean escape() {
        boolean used =
                extending != null || draft != null || !tool.isEmpty() || mouseReport || start >= 0;
        if (editing != null) selected = editing;
        editing = null;
        extending = null;
        draft = null;
        tool = "";
        start = -1;
        mouseReport = false;
        draggingPoint = false;
        return used;
    }

    void choose(Train train, int index) {
        selected = train;
        idx = index;
        mark = null;
        adjustEnd = -1;
    }

    void locate(Train train) {
        choose(train, 0);
        scrollX(train.start().arr - origin - 45);
        scrollY(rows[train.start().row] - top - 90);
    }

    void scrollX(int by) {
        int min = minTime();
        origin = Math.clamp(origin + by, min, Math.max(min, LIMIT - (int) ((right - left) / scale)));
    }

    void scrollY(int by) {
        scroll = Math.clamp(scroll + by, 0, Math.max(0, endY - (bottom - top)));
    }

    void zoom(double factor) {
        int anchor = p.hover(left, top, right - left, bottom - top) ? p.mx : (right + left) / 2,
                old = timeAt(anchor);
        scale = Math.clamp(scale * factor, .4, 12);
        spacing = Math.clamp(spacing * factor, 15, 110);
        scrollX(old - timeAt(anchor));
        scrollY(0);
    }

    void draw(int x, int y, int w, int h) {
        areaX = x;
        areaY = y;
        left = x + 109;
        top = y + 36;
        right = x + w - 18;
        int status = d.flag("系统信息窗") ? 91 : 0;
        bottom = y + h - 18 - (d.flag("显示工具条") ? 26 : 0) - status;
        p.fill(x, y, w, h, WHITE);
        if (d.flag("显示工具条")) toolbar(x, y + h - 23, w);
        if (status != 0) {
            p.well(x, bottom + 19, w, 90, WHITE);
            p.text("系统信息", x + 6, bottom + 24);
            p.text(
                    d.book.moment(d.currentMinute())
                            + "    "
                            + d.book.operator
                            + "    读入 "
                            + d.book.section
                            + " 阶段计划",
                    x + 8,
                    bottom + 48,
                    NAVY);
            p.text(d.message, x + 8, bottom + 69, BLUE);
        }
        int yy = 42;
        for (int i = 0; i < rows.length; i++) {
            rows[i] = top + yy - scroll;
            offsets[i] = expanded.contains(i) ? (d.book.tracks(i).size() + 1) * 10 : 0;
            yy += Math.round((float) spacing) + offsets[i];
        }
        endY = yy + 30;
        scrollX(0);
        scrollY(0);
        p.clip(left, y, right - left, top - y);
        p.fill(left, y + 19, right - left, 2, GREEN);
        int nextLabel = left;
        for (int t = origin - Math.floorMod(origin, 10); t <= lastVisible(); t += 10) {
            int tx = x(t);
            if (tx < left || tx >= right) continue;
            if (Math.floorMod(t, 60) == 0) {
                if (tx >= nextLabel) {
                    String text = d.book.moment(t);
                    int width = p.width(text) + 4;
                    int label = Math.clamp(tx - width / 2, left, Math.max(left, right - width));
                    if (label >= nextLabel) {
                        p.center(text, label, y + 1, width, 14, GREEN);
                        nextLabel = label + width + 6;
                    }
                }
                p.fill(tx, y + 13, 2, 7, GREEN);
            } else p.fill(tx, y + 17, 1, 3, GREEN);
        }
        // Keep both handles clear of the date labels, even when a handle coincides with a tick.
        for (int k = 0; k < 6; k++) {
            p.fill(x(blue) - 5 + k, y + 13 + k, 11 - 2 * k, 1, BLUE);
            p.fill(x(red) - k, y + 21 + k, 1 + 2 * k, 1, RED);
        }
        p.unclip();
        p.clip(x, top, right - x, bottom - top);
        p.fill(
                left,
                top,
                Math.max(0, x(d.currentMinute()) - left),
                bottom - top,
                0xffc8c5c9);
        for (int r = 0; r < rows.length; r++) {
            int sy = rows[r];
            if (sy > bottom || sy + offsets[r] < top) continue;
            p.center(d.rows().get(r), x + 21, sy - 5, 90, 15, GREEN);
            p.fill(left, sy, right - left, 1, GREEN);
            if (offsets[r] > 0) {
                for (int j = 0; j < d.book.tracks(r).size(); j++) {
                    int cy = sy + (j + 1) * 10;
                    p.small(d.book.tracks(r).get(j), left - 15, cy - 4, GRAY);
                    p.dash(left, cy, right - left, GREEN);
                }
                p.fill(left, sy + offsets[r], right - left, 1, GREEN);
                p.center(d.rows().get(r), x + 15, sy + offsets[r] - 6, 90, 15, GREEN);
            }
        }
        p.unclip();
        p.clip(left, top, right - left, bottom - top);
        int step = scale > .9 ? 10 : 30;
        for (int t = origin - Math.floorMod(origin, step); t <= lastVisible(); t += step) {
            for (int i = 0; i < rows.length; i++)
                if (i != rows.length - 1
                        && rows[i] < bottom
                        && rows[i + 1] >= top)
                    p.fill(
                            x(t),
                            rows[i] + offsets[i],
                            Math.floorMod(t, 60) == 0 ? 2 : 1,
                            rows[i + 1] - rows[i] - offsets[i],
                            GREEN);
        }
        captions.clear();
        if (d.flag("显示基本图")) for (var t : basic) plot(t, true);
        for (var t : d.book.trains) if (t != selected && t != editing) plot(t, false);
        if (selected != null) plot(selected, false);
        p.fill(x(d.currentMinute()), top, 1, bottom - top, BLUE);
        for (var m : d.book.marks) drawMark(m);
        if (extending != null) extension(extending, timeAt(p.mx));
        if (start >= 0 && !tool.isEmpty())
            drawMark(new Mark(tool, startRow, start, timeAt(p.mx), ""));
        if (draft != null) {
            plot(draft, false);
            if (!draft.calls.isEmpty())
                p.line(
                        x(draft.end().dep),
                        at(draft.end()),
                        x(timeAt(p.mx)),
                        rows[rowAt(p.my)],
                        BLUE);
        }
        if (draggingPoint && selected != null) {
            var c = point();
            int sy = at(c);
            if (idx > 0) {
                var q = selected.calls.get(idx - 1);
                p.line(x(q.dep), at(q), x(dragPoint), sy, BLUE);
            }
            if (idx + 1 < selected.calls.size()) {
                var q = selected.calls.get(idx + 1);
                p.line(x(dragPoint), sy, x(q.arr), at(q), BLUE);
            }
            p.fill(x(dragPoint) - 2, sy - 2, 5, 5, BLUE);
            String label = d.book.moment(dragPoint);
            p.text(
                    label,
                    Math.max(left, Math.min(x(dragPoint) + 6, right - p.width(label))),
                    sy - 16,
                    BLUE);
        }
        p.unclip();
        int min = minTime();
        scrollbar(left, bottom, right - left, false, origin - min, LIMIT - min, lastVisible() - origin);
        scrollbar(right, top, bottom - top, true, scroll, endY, bottom - top);
        p.fill(right, bottom, 18, 18, FACE);
    }

    void scrollbar(int x, int y, int length, boolean v, int pos, int total, int view) {
        int size = Math.clamp((length - 32) * view / Math.max(1, total), 15, length - 32),
                travel = length - 32 - size;
        int limit = Math.max(0, total - view);
        int thumb = 16 + travel * pos / Math.max(1, limit);
        p.fill(x, y, v ? 16 : length, v ? length : 16, 0xffe8e5e0);
        for (int i = 0; i < 2; i++) {
            int a = x + (v ? 0 : i * (length - 16)),
                    b = y + (v ? i * (length - 16) : 0),
                    dir = i == 0 ? -1 : 1;
            p.button(
                    "",
                    a,
                    b,
                    16,
                    16,
                    () -> {
                        if (v) scrollY(47 * dir);
                        else scrollX(10 * dir);
                    });
            p.arrow(a + 8, b + 8, i + (v ? 0 : 2), BLACK);
        }
        p.bevel(x + (v ? 0 : thumb), y + (v ? thumb : 0), v ? 16 : size, v ? size : 16, false);
        p.hit(
                x + (v ? 0 : 16),
                y + (v ? 16 : 0),
                v ? 16 : length - 32,
                v ? length - 32 : 16,
                () -> {
                    int base = v ? p.my - y : p.mx - x;
                    int anchor = base >= thumb && base < thumb + size ? base - thumb : size / 2;
                    d.drag =
                            done -> {
                                int n =
                                        Math.clamp(
                                                ((v ? p.my - y : p.mx - x) - anchor - 16)
                                                        * limit
                                                        / Math.max(1, travel),
                                                0,
                                                limit);
                                if (v) scroll = n;
                                else origin = minTime() + n;
                            };
                    d.drag.accept(false);
                });
    }

    private int ink(Train t, boolean actual) {
        if (t == selected || t == draft) return BLUE;
        return t.passenger ? (actual ? RED : 0xffff00ff) : (actual ? BLACK : 0xff686868);
    }

    // Place the number at the end of its leader, alternating lines on a busy station row.
    private boolean caption(Train t, String number, int a, int y, int sign, int color) {
        String text = number + t.hat;
        int width = Math.min(p.width(text), 80);
        int laneCount =
                2;
        for (int step = 0; step < laneCount * 4; step++) {
            int rise = 15 + (step % laneCount) * 15;
            int center = a - (step / laneCount) * (width / 2 + 4);
            int x = Math.clamp(center - width / 2, left + 2, right - width - 2);
            int ly = y + sign * rise, ty = ly + (sign < 0 ? -14 : 3);
            var candidate = new Caption(x - 2, ty - 1, x + width + 2, ty + 12);
            if (ty < top || ty + 12 > bottom || captions.stream().anyMatch(candidate::overlaps))
                continue;
            captions.add(candidate);
            int stem = Math.clamp(a, x, x + width);
            for (var box : captions)
                if (box.bottom >= Math.min(ly, y)
                        && box.top <= Math.max(ly, y)
                        && a >= box.left
                        && a <= box.right)
                    stem =
                            Math.abs(a - box.left) < Math.abs(a - box.right)
                                    ? box.left - 1
                                    : box.right + 1;
            p.line(a, y, stem, y + sign * 11, color);
            p.line(stem, y + sign * 11, stem, ly, color);
            p.line(Math.min(x, stem), ly, Math.max(x + width, stem), ly, color);
            p.text(text, x, ty, color, width);
            if (d.flag("显示机车号") && !t.engine.isEmpty() && !t.enginePosition.equals("不显示")) {
                int dy =
                        switch (t.enginePosition) {
                            case "下方" -> 15;
                            case "中间" -> 0;
                            default -> -15;
                        };
                p.text(t.engine, x + (dy == 0 ? width + 3 : 0), ty + dy, RED);
            }
            return true;
        }
        return false;
    }

    private void plot(Train t, boolean base) {
        if (t.calls.isEmpty() || x(t.end().dep) < left - 48 || x(t.start().arr) > right + 48)
            return;
        if (t != draft
                && (!t.shown(direction, kind)
                        || t.number.toLowerCase(Locale.ROOT).startsWith("f")
                                && !d.flag("显示f或F开头的列车"))) return;
        Call prev = null;
        boolean labelled = base;
        String number = t.number;
        int dir = t.up() ? -1 : 1;
        for (int i = 0; i < t.calls.size(); i++) {
            var c = t.calls.get(i);
            if (!base
                    && t.number.equals(t.initialNumber)
                    && !c.departureNumber.isEmpty()
                    && !number.equals(c.departureNumber)) {
                number = c.departureNumber;
                labelled = false;
            }
            int a = x(c.arr),
                    b = x(c.dep),
                    y = at(c),
                    color = base ? 0xffb7b7b7 : ink(t, false);
            if (prev != null) {
                int seg = color;
                int px = x(prev.dep), py = at(prev);
                boolean joined = prev.outgoing != null || d.flag("连线");
                if (joined) p.line(px, py, a, y, seg);
                else if (d.flag("接入交出")) {
                    p.line(px, py, px + 7, py + dir * 12, seg);
                    p.line(a - 7, y - dir * 12, a, y, seg);
                }
                if (!base) {
                    if ((joined || d.flag("接入交出")) && d.flag("显示反向行车")
                            && d.book.reverseRunning(t, i - 1)) {
                        int mx = joined ? (px + a) / 2 : px;
                        int my = joined ? (py + y) / 2 : py;
                        p.text("反", mx - 16, my + (y > py ? 2 : -16), RED);
                    }
                    if (!prev.sectionNote.isBlank())
                        p.text(prev.sectionNote, (a + px) / 2 + 5, (y + py) / 2, RED);
                    if (!prev.halt.isBlank()) {
                        int tx = (a + px) / 2, ty = (py + y) / 2;
                        p.box(tx - 4, ty - 4, 9, 9, RED);
                        p.small(prev.halt, tx + 6, ty - 4, RED);
                    }
                }
            }
            if (!base) {
                int actual = ink(t, true);
                if (prev != null && prev.actualDeparted != 0 && c.actualArrived != 0)
                    p.line(
                            x(d.minuteOf(prev.actualDeparted)),
                            at(prev),
                            x(d.minuteOf(c.actualArrived)),
                            y,
                            actual,
                            2);
                if (c.actualArrived != 0 || c.actualDeparted != 0) {
                    int ax =
                            x(
                                    d.minuteOf(
                                            c.actualArrived != 0
                                                    ? c.actualArrived
                                                    : c.actualDeparted));
                    int bx =
                            x(
                                    d.minuteOf(
                                            c.actualDeparted != 0
                                                    ? c.actualDeparted
                                                    : c.actualArrived));
                    p.line(ax, y, bx, y, actual, 2);
                    p.fill(ax - 2, y - 2, 5, 5, actual);
                    if (i == 0 || prev == null || prev.actualDeparted == 0)
                        caption(t, number, ax, y, dir, actual);
                }
            }
            prev = c;
            if (b > a)
                p.line(a, y, b, y, color);
            if (base || a > right + 55 || b < left - 55 || y < top - 35 || y > bottom + 35)
                continue;
            // Keep the number visible when the origin has scrolled off the chart.
            if (!labelled && y >= top && y <= bottom && a <= right && b >= left - 55) {
                labelled =
                        caption(t, number, a, y, -dir, color)
                                || caption(t, number, a, y, dir, color);
            }
            if (i == 0) {
                int sign = -dir;
                if (t.origin) {
                    p.circle(a, y + sign * 7, 5, color);
                    p.circle(a, y + sign * 7, 4, WHITE);
                }
            }
            if (i == t.calls.size() - 1) {
                if (t.temporary) p.text("临停", b + 8, y + dir * 10, RED);
                p.line(b, y, b, y + dir * 9, color);
                if (t.terminal) {
                    p.circle(b, y + dir * 14, 6, color);
                    p.circle(b, y + dir * 14, 5, WHITE);
                } else {
                    p.line(b - 6, y + dir * 9, b + 6, y + dir * 9, color);
                    p.line(b - 6, y + dir * 9, b, y + dir * 20, color);
                    p.line(b + 6, y + dir * 9, b, y + dir * 20, color);
                }
            }
            if (spacing > 23 && scale >= 1.3) {
                if (i > 0)
                    p.small("" + Math.floorMod(c.arr, 10), a - 8, y + (dir == 1 ? -11 : 2), color);
                if (i == 0 || a != b)
                    p.small("" + Math.floorMod(c.dep, 10), b + 3, y + (dir == 1 ? 2 : -11), color);
            }
            if (!c.note.isEmpty()) p.text(c.note, a + 6, y - 14, RED, 160);
            if (t == selected || t == draft) {
                for (int pos : new int[] {a, b}) {
                    p.fill(pos - 3, y - 3, 7, 7, t == selected && i == idx ? BLUE : WHITE);
                    p.box(pos - 3, y - 3, 7, 7, BLUE);
                }
            }
            if (d.flag("显示正晚点") || d.flag(t.passenger ? "分界口客车晚点情况" : "区段站货车晚点情况")) {
                int dt = c.arr - c.plannedArr;
                if (dt != 0) {
                    int ink = dt > 0 ? BLUE : RED;
                    p.circle(a + 9, y - 14, 9, ink);
                    p.circle(a + 9, y - 14, 8, WHITE);
                    p.center("" + Math.abs(dt), a, y - 22, 18, 16, ink);
                }
            }
            boolean invalid = i > 0 && c.arr == t.calls.get(i - 1).dep;
            if (d.flag("显示错误标志") && invalid || d.flag("显示不可调整标志") && c.adjustFailed) {
                int markColor = c.adjustFailed ? RED : 0xff008000;
                p.line(a - 4, y - 4, a + 4, y + 4, markColor, 2);
                p.line(a - 4, y + 4, a + 4, y - 4, markColor, 2);
            }
            if (d.flag("显示冲突") && d.book.conflict(t, c)) p.circle(a, y, 4, 0xff008000);
            if (d.flag("显示列车加锁的标记") && c.locked) {
                p.fill(a + 3, y - 8, 7, 6, RED);
                p.box(a + 4, y - 11, 5, 5, RED);
            }
            if (d.flag("显示侧线通过") && d.book.sidingThrough(t, i))
                p.text(c.track, a + 6, y + 4, BLUE);
            if (d.flag("显示待避波浪线") && b - a > 8)
                for (int tx = a; tx + 4 < b; tx += 4)
                    p.line(tx, y - 4, tx + 4, y - 4 + (((tx - a) / 4 % 2 == 0) ? 2 : -2), color);
        }
    }

    private int markEnd(Mark m) {
        int row = Math.min(d.book.lastRow(m.row), m.row + (m.type.equals("站内天窗修") ? 3 : 1));
        return rows[row] + offsets[row] + 3;
    }

    void extension(Mark m, int until) {
        if (until <= m.to) return;
        int a = x(m.to), b = x(until), y = (rows[m.row] + markEnd(m)) / 2;
        p.dash(a, y, b - a, BLUE);
        p.fill(b, y - 6, 1, 13, RED);
        p.center("延长线", a, y - 16, Math.max(42, b - a), 15, RED);
    }

    void drawMark(Mark m) {
        if (direction != 2 && !m.applies(direction == 0)) return;
        int a = x(m.from), b = x(m.to), y = rows[m.row] - 4, end = markEnd(m);
        y += m.position.equals("上") ? -10 : m.position.equals("下") ? 10 : 0;
        if (m.annotation()) {
            p.text(m.text, a, y + (m.label.equals("下") ? 8 : -12), RED);
            return;
        }
        int c = m == mark ? BLUE : RED;
        if (m.type.contains("慢行") || m.type.contains("缓行")) {
            p.dash(a, y, b - a, c);
            p.dash(a, end, b - a, c);
            p.line(a, y, a, end, c);
            p.line(b, y, b, end, c);
        } else {
            p.box(a, y, b - a + 1, Math.max(2, end - y + 1), c);
            if (m.type.contains("封锁")) {
                p.line(a, y, b, end, c);
                p.line(a, end, b, y, c);
            }
        }
        if (m != extending) extension(m, m.extendedTo);
        int ty = m.label.equals("上") ? y - 15 : m.label.equals("下") ? end + 2 : (y + end) / 2 - 9;
        String name = m.text + (m.speed.isEmpty() ? "" : "  " + m.speed + " km/h");
        int box = Math.max(p.width(name) + 6, b - a);
        p.center(name, (a + b - box) / 2, ty, box, 17, c);
        for (int t : new int[] {m.from, m.to}) {
            p.small("" + t % 10, x(t) - 3, y - 12, c);
            p.small("" + t % 10, x(t) - 3, end + 3, c);
        }
    }

    private void toolbar(int x, int y, int w) {
        int n = x + 5;
        p.fill(x, y - 2, w, 26, FACE);
        boolean narrow = w < 1425;
        if (!narrow) toolPage = 0;
        if (toolPage == 0) {
            String[] cmd = {"放    大", "缩    小", "转实际", "下计划", "发邻台(F12)", "收计划(F11)"};
            String[] actions = {"放大", "缩小", "转实际", "下达计划", "发邻台", "收计划"};
            for (int i = 0; i < 6; i++) {
                String act = actions[i];
                p.button(cmd[i], n, y, 79, 21, () -> d.action(act));
                n += 79;
            }
            for (int i = 0; i < 6; i++) {
                int a = i;
                p.check(
                        FILTERS[i],
                        n + 2,
                        y + 3,
                        72,
                        (i < 3 ? direction : kind) == i % 3,
                        true,
                        () -> filter(a));
                n += i % 3 == 2 ? 80 : 72;
            }
            p.check(
                    "鼠标收点",
                    n + 3,
                    y + 3,
                    81,
                    mouseReport,
                    false,
                    () -> {
                        boolean was = mouseReport;
                        escape();
                        mouseReport = !was;
                    });
            n += 83;
        }
        for (var act : List.of("开始画线", "结束画线", "调度命令", "管理调度命令", "生成图定计划")) {
            if (narrow && n + 79 > x + w - 17) break;
            p.button(act, n, y, 79, 21, () -> d.action(act));
            n += 79;
        }
        if (narrow) {
            p.button("", x + w - 17, y, 17, 21, () -> toolPage = 1 - toolPage);
            p.arrow(x + w - 9, y + 10, toolPage == 0 ? 3 : 2, BLACK);
        }
    }

    void filter(int n) {
        if (n < 3) direction = n;
        else kind = n - 3;
    }

    void press() {
        int mx = p.mx, my = p.my;
        if (mx < areaX || mx >= right || my < areaY || my >= bottom) return;
        if (my < top) {
            if (Math.abs(x(blue) - mx) < 10) d.drag = end -> blue = Math.min(red - 1, timeAt(p.mx));
            else if (Math.abs(x(red) - mx) < 10)
                d.drag = end -> red = Math.max(blue + 1, timeAt(p.mx));
            else {
                int old = origin;
                d.drag = end -> scrollX(old - origin + (int) ((mx - p.mx) / scale));
            }
            return;
        }
        int row = rowAt(my), t = timeAt(mx);
        if (mx < left) {
            if (Math.abs(rows[row] - my) < 16) {
                if (!expanded.add(row)) expanded.remove(row);
            }
            return;
        }
        if (extending != null) {
            if (d.button == 1) {
                escape();
                return;
            }
            if (t <= extending.to) throw new IllegalArgumentException("请选择结束时刻以后的延长点");
            extending.extendedTo = t;
            extending = null;
            d.save();
            return;
        }
        if (draft != null) {
            if (d.button == 1) {
                d.action("结束画线");
                return;
            }
            draft.add(row, t, true);
            draft.end().track = d.book.tracks(row).getFirst();
            return;
        }
        if (!tool.isEmpty()) {
            if (d.button == 1) {
                escape();
                return;
            }
            int markTime = Math.max(0, t);
            if (start < 0) {
                start = markTime;
                startRow = row;
                if (tool.startsWith("区间") || tool.startsWith("电网")) {
                    if (my < rows[row] && row > d.book.firstRow(row)) startRow--;
                    if (startRow == d.book.lastRow(startRow)) {
                        start = -1;
                        throw new IllegalArgumentException("请选择相邻站线间的区间");
                    }
                }
                if (!tool.endsWith("注解")) return;
            }
            mark = new Mark(tool, startRow, start, markTime, tool);
            start = -1;
            tool = "";
            if (mark.type.equals("区间封锁") || mark.type.equals("站内封锁")) {
                d.book.marks.add(mark);
                d.save();
            } else d.forms.mark(mark);
            return;
        }
        int best = 13, index = -1;
        Train nearest = null;
        for (var train : d.book.trains) {
            if (!train.shown(direction, kind)
                    || train.number.toLowerCase(Locale.ROOT).startsWith("f")
                            && !d.flag("显示f或F开头的列车")) continue;
            for (int i = 0; i < train.calls.size(); i++) {
                var c = train.calls.get(i);
                int score =
                        Math.abs(my - at(c)) + Math.max(0, Math.max(mx - x(c.dep), x(c.arr) - mx));
                if (score < best) {
                    best = score;
                    nearest = train;
                    index = i;
                }
            }
        }
        for (var m : d.book.marks) {
            int a = x(m.from), b = x(m.to), y = rows[m.row] - 4, e = markEnd(m);
            if (m.annotation()
                    ? mx >= a && mx <= a + p.width(m.text) && my >= y - 16 && my <= y + 4
                    : mx >= a - 4
                            && mx <= b + 4
                            && my >= y - 4
                            && my <= e + 4
                            && (nearest == null || Math.abs(a - mx) < 3 || Math.abs(b - mx) < 3)) {
                mark = m;
                selected = null;
                if (d.button == 1) d.menus.mark(m, p.mx, p.my);
                else if (d.twice) d.forms.mark(m);
                return;
            }
        }
        mark = null;
        if (nearest == null) {
            selected = null;
            return;
        }
        if (d.button == 1 && selected == nearest && index > idx) adjustEnd = index;
        else choose(nearest, index);
        var c = point();
        if (d.button == 1) {
            d.menus.train(c.arr == c.dep, p.mx, p.my);
            return;
        }
        if (mouseReport) {
            if (c.key.isBlank()) throw new IllegalArgumentException("请先保存计划线再收点");
            boolean both = c.arr == c.dep;
            boolean arrival = !both && mx < (x(c.arr) + x(c.dep)) / 2;
            if (both && c.actualArrival && c.actualDeparture
                    || arrival && c.actualArrival
                    || !both && !arrival && c.actualDeparture) {
                d.notice("该点已报点，请在人工报点窗口修改");
                return;
            }
            d.menu.command(
                    "actual",
                    c.key,
                    both || arrival ? d.book.moment(c.arr) : "",
                    both || !arrival ? d.book.moment(c.dep) : "");
            return;
        }
        if (d.twice) {
            toggleStop();
            return;
        }
        depart = c.dep != c.arr && mx > (x(c.arr) + x(c.dep)) / 2;
        d.drag =
                end -> {
                    if (Math.abs(mx - p.mx) > 2) {
                        dragPoint = timeAt(p.mx);
                        draggingPoint = true;
                    } else draggingPoint = false;
                    if (!end) return;
                    boolean moved = draggingPoint;
                    int target = dragPoint;
                    draggingPoint = false;
                    if (!moved) return;
                    d.checkpoint();
                    selected.change(
                            idx,
                            depart ? c.arr : target,
                            depart || c.arr == c.dep ? target : c.dep,
                            d.flag("多点调整"),
                            d.book.online());
                    lock();
                    d.save();
                };
    }

    void lock() {
        if (d.flag("自动锁定人工调整列车"))
            for (int i = 0; i <= idx; i++) selected.calls.get(i).locked = true;
    }

    void toggleStop() {
        var c = point();
        d.checkpoint();
        selected.change(
                idx,
                c.arr,
                c.dep == c.arr ? c.arr + 2 : c.arr,
                d.flag("多点调整"),
                d.book.online());
        lock();
        d.save();
    }

    Train require() {
        if (selected == null) throw new IllegalArgumentException("请选中运行线与站线的交点");
        return selected;
    }

    void remove() {
        require();
        d.checkpoint();
        d.book.trains.remove(selected);
        selected = null;
        d.save();
    }

    void endDrawing(boolean terminal) {
        if (draft.calls.size() < 2) throw new IllegalArgumentException("请至少绘制两站");
        d.checkpoint();
        draft.terminal = terminal;
        if (editing == null) d.book.trains.add(draft);
        else {
            int index = d.book.trains.indexOf(editing);
            d.book.trains.set(index, draft);
            editing = null;
        }
        choose(draft, draft.calls.size() - 1);
        draft = null;
        d.save();
    }

    boolean action(String name) {
        for (int i = 0; i < 6; i++)
            if (name.equals("显示" + FILTERS[i] + (i < 3 ? "方向" : ""))) {
                filter(i);
                return true;
            }
        if (name.startsWith("下发") && name.endsWith("命令")) {
            d.forms.orders.create(name, null);
            return true;
        }
        if (name.equals("删除线") && mark != null) name = "删除";
        if (TOOLS.contains(name)) {
            escape();
            tool = name;
            mark = null;
            return true;
        }
        switch (name) {
            case "还原", "最大化" -> {
                if (d.minimized) d.minimized = false;
                else d.restore();
            }
            case "最小化" -> d.minimized = true;
            case "关闭", "下一个" -> d.notice("阶段计划窗口不可关闭");
            case "移动", "大小" -> {
                if (!d.restored) d.restore();
            }
            case SECTION, "图形窗口" -> d.minimized = false;
            case "放大" -> zoom(1.25);
            case "缩小" -> zoom(.8);
            case "满屏显示" -> {
                scroll = 0;
                scale = (right - left) / 1440.;
                origin = Math.max(minTime(), d.currentMinute() - 75);
                spacing = Math.max(12, (bottom - top - 105.) / d.rows().size());
                expanded.clear();
            }
            case "站场图" -> d.showMonitor();
            case "显示TMIS日班计划" -> d.notice("未连接 TMIS 日班计划");
            case "调整回退" -> d.back();
            case "改股道",
                    "改车次",
                    "修改计划参数",
                    "输入戴帽列车",
                    "改戴帽车次",
                    "运输信息",
                    "变换折返车次",
                    "牵引/附挂机车",
                    "列车属性",
                    "删除列车",
                    "变换列车径路",
                    "删除线",
                    "列车详细数据",
                    "早晚点",
                    "列车速报",
                    "甩挂作业",
                    "列车编组",
                    "列车编组单",
                    "另存为长期增开列车",
                    "分界口/区段站晚点时分" -> {
                require();
                if (name.equals("删除线")) remove();
                else d.forms.show(name);
            }
            case "转实际" -> {
                require();
                var c = point();
                if (c.key.isBlank()) throw new IllegalArgumentException("请先保存计划线再收点");
                if (c.actualArrival && c.actualDeparture) {
                    d.notice("该点已报点，请在人工报点窗口修改");
                    return true;
                }
                d.menu.command("actual", c.key, c.actualArrival ? "" : d.book.moment(c.arr),
                        c.actualDeparture ? "" : d.book.moment(c.dep));
            }
            case "撤销删除" -> d.menu.command("undo_delete");
            case "属性" -> d.forms.mark(mark);
            case "删除" -> {
                d.book.marks.remove(mark);
                mark = null;
                extending = null;
                d.save();
            }
            case "延长画线" -> extending = mark;
            case "调整", "不避让调整", "自动调整" -> {
                boolean all = name.equals("自动调整");
                if (!all) require();
                d.checkpoint();
                int updated =
                        d.book.adjust(
                                all ? null : selected,
                                all ? 0 : idx,
                                all || adjustEnd < 0 ? 999 : adjustEnd,
                                all ? blue : 0,
                                all ? red : LIMIT,
                                !name.equals("不避让调整"));
                adjustEnd = -1;
                d.notice("调整 " + updated + " 处");
                d.save();
            }
            case "到开变通过", "通过变到开" -> {
                require();
                toggleStop();
            }
            case "后继停运", "后继交出", "临时停运", "中间始发", "中间接入", "中间分割" -> {
                var t = require();
                boolean before = name.equals("中间始发") || name.equals("中间接入");
                boolean split = name.equals("中间分割");
                if ((before || split) && idx == t.calls.size() - 1 || (!before && idx == 0))
                    throw new IllegalArgumentException("截断后不足两站");
                if (split) {
                    if (d.menu.plan != d.book || d.menu.pending != 0)
                        throw new IllegalArgumentException("请等待运行图更新");
                    d.menu.command("split", t.runKey, t.calls.get(idx).key);
                    break;
                }
                d.checkpoint();
                if (before) {
                    t.calls.subList(0, idx).clear();
                    idx = 0;
                    t.origin = name.equals("中间始发");
                } else {
                    t.calls.subList(idx + 1, t.calls.size()).clear();
                    t.terminal = !name.equals("后继交出");
                    t.temporary = name.equals("临时停运");
                }
                d.save();
            }
            case "继续画线" -> {
                editing = require();
                prefix = idx + 1;
                draft = PlanFile.copy(editing);
                draft.calls.subList(prefix, draft.calls.size()).clear();
                selected = null;
            }
            case "区间停车", "机外停车", "取消区间/机外停车" -> {
                point().halt = name.startsWith("取消") ? "" : name;
                d.save();
            }
            case "单点调整", "多点调整" -> {
                d.set("单点调整", name.equals("单点调整"));
                d.set("多点调整", name.equals("多点调整"));
                d.save();
            }
            case "统计早晚点", "取消统计" -> {
                d.set("显示正晚点", name.equals("统计早晚点"));
                d.save();
            }
            case "上方", "中间", "下方", "不显示" -> {
                require().enginePosition = name;
                d.save();
            }
            case "邻台拒绝" -> d.toggle("拒绝" + require().number);
            case "系统信息窗", "自动接受车站报点", "分界口客车晚点情况", "区段站货车晚点情况" -> d.toggle(name);
            default -> {
                if (name.startsWith("显示")) d.toggle(name);
                else return false;
            }
        }
        return true;
    }
}
