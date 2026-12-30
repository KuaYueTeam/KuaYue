package cn.kycraft.kuayue.dispatch.client;

import cn.kycraft.kuayue.dispatch.DmisDiagram;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;

import static org.lwjgl.glfw.GLFW.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.dispatch.DmisDiagram.Window;
import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.nbt.*;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.*;

/** The dispatcher edits train descriptions, never signal or switch commands. */
public final class DmisStationPanel {
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("MM/dd").withZone(RailwayClock.ZONE);
    private static final String[] HEADERS = {
        "日期", "车次", "接车口", "进站", "股道", "到达", "出发", "发车口", "出清", "状态", "原车次", "填报人"
    };
    private final DeskPaint p;
    private final Consumer<String> report;
    private final List<CompoundTag> rows = new ArrayList<>();
    private final Map<String, CompoundTag> active = new HashMap<>();
    private DmisDiagram diagram;
    private long revision, editingRevision, now;
    private Window editing;
    private String number = "", prior = "", title = "";
    private boolean replace, removing;
    private int scroll;

    private enum Mode {
        STATION,
        LOG,
        GRAPH
    }

    private Mode mode = Mode.STATION;
    private Window underPointer;
    private boolean online, readOnly;

    /** Bind number reports to this monitor session. */
    public DmisStationPanel(DeskPaint paint, Consumer<String> report) {
        p = paint;
        this.report = report;
    }

    /** Refresh the selected page and its server-owned reports. A null diagram closes editing. */
    public void update(DmisDiagram next, String pageTitle, CompoundTag view) {
        readOnly = view.getBoolean("ReadOnlyRemote");
        if (readOnly) editing = null;
        if (!Objects.equals(next, diagram)) close();
        diagram = next;
        title = pageTitle;
        now = view.getLong("RailwayTime");
        var data = view.getCompound("Reports");
        online = diagram != null && data.contains(diagram.area());
        if (!online) {
            close();
            return;
        }
        var station = data.getCompound(diagram.area());
        revision = station.getLong("Revision");
        rows.clear();
        active.clear();
        for (var t : station.getList("Rows", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) t;
            rows.add(row);
            String id = row.getString("Window");
            if (!id.isBlank()) active.put(id, row);
        }
    }

    /** Discard the local editor and return to the station view. */
    public void close() {
        editing = null;
        mode = Mode.STATION;
        underPointer = null;
        scroll = 0;
    }

    /** Copy the current monitor page or restore it without submitting a train-number report. */
    public void presentation(CompoundTag view, boolean restore) {
        if (diagram == null || !online) return;
        if (!restore) {
            view.putInt("monitor.mode", mode.ordinal());
            view.putInt("monitor.scroll", scroll);
            view.putString("monitor.window", editing == null ? "" : editing.id());
            if (editing != null) {
                view.putString("monitor.area", diagram.area());
                view.putLong("monitor.revision", editingRevision);
                view.putString("monitor.number", number);
                view.putBoolean("monitor.replace", replace);
                view.putBoolean("monitor.removing", removing);
            }
            return;
        }
        int index = view.getInt("monitor.mode");
        if (index >= 0 && index < Mode.values().length) mode = Mode.values()[index];
        scroll = Math.clamp(view.getInt("monitor.scroll"), 0, 100000);
        String window = view.getString("monitor.window");
        if (window.isEmpty()) { editing = null; return; }
        if (readOnly || mode != Mode.STATION || !diagram.area().equals(view.getString("monitor.area"))
                || revision != view.getLong("monitor.revision")) return;
        var match = diagram.windows().stream().filter(w -> window.equals(w.id())).findFirst();
        if (match.isEmpty()) return;
        String draft = view.getString("monitor.number");
        if (draft.length() > 10 || !draft.chars().allMatch(cn.kycraft.kuayue.train.TrainNumber::accepts)) return;
        edit(match.get());
        number = draft;
        replace = view.getBoolean("monitor.replace");
        removing = view.getBoolean("monitor.removing");
    }

    /** Whether this panel is handling input instead of the underlying station view. */
    public boolean modal() {
        return editing != null || mode != Mode.STATION;
    }

    /** Scroll the active log or graph by the requested step count. */
    public void scroll(int delta) {
        scroll = Math.max(0, scroll + delta);
    }

    /** Handle a window context click and report whether it was consumed. */
    public boolean rightClick() {
        if (modal()) {
            close();
            return true;
        }
        if (underPointer == null) return false;
        edit(underPointer);
        return true;
    }

    private void edit(Window w) {
        editing = w;
        var row = active.get(w.id());
        number = prior = row == null ? "" : row.getString("Number");
        editingRevision = revision;
        replace = true;
        removing = false;
    }

    /** Accept a character in the active train-number editor. */
    public void type(int c) {
        if (editing == null || removing || !cn.kycraft.kuayue.train.TrainNumber.accepts(c)) return;
        if (replace) number = "";
        replace = false;
        if (number.length() < 10) number += (char) Character.toUpperCase(c);
    }

    /** Handle a keyboard action in the open panel. */
    public void key(int key) {
        if (key == GLFW_KEY_ESCAPE) {
            close();
            return;
        }
        if (editing == null) {
            if (key == GLFW_KEY_DOWN || key == GLFW_KEY_PAGE_DOWN) scroll(1);
            if (key == GLFW_KEY_UP || key == GLFW_KEY_PAGE_UP) scroll(-1);
        } else if (key == GLFW_KEY_ENTER || key == GLFW_KEY_KP_ENTER) submit();
        else if (key == GLFW_KEY_BACKSPACE && !number.isEmpty()) {
            number = replace ? "" : number.substring(0, number.length() - 1);
            replace = false;
        }
    }

    private void submit() {
        if (editing == null || !online || !removing && number.isEmpty()) return;
        report.accept(
                diagram.area()
                        + "/"
                        + editing.id()
                        + "/"
                        + editingRevision
                        + "/"
                        + (removing ? "" : number));
        close();
    }

    /** Draw the train-number toolbar in the available width. */
    public void toolbar(int w) {
        if (!online) return;
        p.button("行车日志", 130, 60, 84, 23, () -> mode = Mode.LOG);
        p.button("实绩图", 216, 60, 76, 23, () -> mode = Mode.GRAPH);
        p.text("铁路时间  " + time(now), w - 263, 65, WHITE, 180);
    }

    /** Project station coordinates into the visible screen rectangle. */
    public void windows(DoubleToIntFunction x, DoubleToIntFunction y, int w, int top, int bottom) {
        underPointer = null;
        if (!online) return;
        for (var win : diagram.windows()) {
            int px = x.applyAsInt(win.x()), py = y.applyAsInt(win.y());
            var row = active.get(win.id());
            String label = row == null ? "" : row.getString("Number");
            int width = Math.max(72, p.width(label) + 10);
            int bx = px - width / 2, by = py + (win.gate() ? (px < w / 2 ? 14 : -34) : -27);
            if (bx < 0 || bx + width > w || by < top || by + 20 > bottom) continue;
            boolean hover = p.hover(bx, by, width, 20);
            if (!readOnly && hover && !modal()) underPointer = win;
            if (!win.gate()) p.text(win.name(), bx - p.width(win.name()) - 6, by + 4, WHITE);
            int frame = row != null && row.getBoolean("Check") ? RED : hover ? YELLOW : TEAL;
            p.fill(bx, by, width, 20, row == null ? BLACK : WHITE);
            p.box(bx, by, width, 20, frame);
            p.center(label, bx, by, width, 20, frame == RED ? RED : BLUE);
            if (!readOnly) p.hit(bx, by, width, 20, () -> edit(win));
        }
    }

    /** Return the current monitor status hint. */
    public String hint() {
        if (!online) return "当前画面无实站车次窗，请核对设备和测绘图或重新导出画面";
        if (readOnly) return "站场复示    Esc 返回运行图";
        if (underPointer == null) return "点站口或股道车次窗填报、改号    联锁只读    Esc 返回运行图";
        var row = active.get(underPointer.id());
        return underPointer.name()
                + "    "
                + (row == null
                        ? "填报车次"
                        : row.getString("Number")
                                + "    "
                                + row.getString("State")
                                + "    点击改号或撤销");
    }

    /** Draw the active panel using the enclosing station view dimensions. */
    public void draw(int w, int h) {
        if (!modal()) return;
        p.clearHits();
        if (editing != null) {
            int x = w / 2 - 180, y = h / 2 - 74;
            p.bevel(x, y, 360, 148, false);
            p.title(x + 3, y + 3, 354, "车次窗    " + title + "    " + editing.name());
            p.text(removing ? "确认撤销车次  " + prior + " ？" : "车次号", x + 19, y + 46);
            if (!removing) {
                p.well(x + 88, y + 37, 246, 28, WHITE);
                if (replace) p.fill(x + 93, y + 42, p.width(number) + 2, 17, NAVY);
                p.text(number + (replace ? "" : "_"), x + 94, y + 45, replace ? WHITE : BLACK);
            }
            p.text(removing ? "保留已报点记录" : "最多 10 位字母或数字    Enter 确定", x + 19, y + 77);
            p.button("确定", x + 19, y + 106, 92, 26, this::submit);
            p.button(
                    "撤销车次",
                    x + 122,
                    y + 106,
                    103,
                    26,
                    prior.isEmpty() || removing ? null : () -> removing = true);
            p.button("取消", x + 236, y + 106, 98, 26, this::close);
            return;
        }
        int x = 29, y = 94, width = w - 58, height = h - 172;
        p.bevel(x, y, width, height, false);
        p.title(
                x + 3,
                y + 3,
                width - 6,
                title + "    " + (mode == Mode.LOG ? "车站行车日志" : "本站实际运行图") + "    " + time(now));
        p.button("返回站场", x + width - 104, y + height - 35, 92, 26, this::close);
        p.button(
                mode == Mode.LOG ? "实绩图" : "行车日志",
                x + width - 207,
                y + height - 35,
                97,
                26,
                () -> {
                    mode = mode == Mode.LOG ? Mode.GRAPH : Mode.LOG;
                    scroll = 0;
                });
        p.well(x + 9, y + 28, width - 18, height - 72, WHITE);
        if (mode == Mode.LOG) log(x + 12, y + 31, width - 24, height - 78);
        else graph(x + 12, y + 31, width - 24, height - 78);
        p.text("最近 100 条及在站车次    滚轮翻阅    待核对时请核实车次窗", x + 14, y + height - 29);
    }

    private static String date(long t) {
        return t == 0 ? "" : DATE.format(Instant.ofEpochMilli(t));
    }

    private static String time(long t) {
        return RailwayClock.displaySecond(t);
    }

    private static long stamp(CompoundTag r) {
        for (String k : List.of("Entered", "Arrived", "Departed", "Left"))
            if (r.getLong(k) > 0) return r.getLong(k);
        return 0;
    }

    private void log(int x, int y, int w, int h) {
        int width = w / HEADERS.length;
        for (int i = 0; i < HEADERS.length; i++) {
            p.bevel(x + i * width, y, width, 26, false);
            p.center(HEADERS[i], x + i * width, y, width, 26, BLACK);
        }
        int lines = (h - 26) / 25;
        scroll = Math.clamp(scroll, 0, Math.max(0, rows.size() - lines));
        for (int i = 0; i < lines; i++) {
            int ty = y + 26 + i * 25;
            if (i % 2 == 1) p.fill(x, ty, w, 25, 0xffedf3fa);
            p.line(x, ty + 24, x + w - 1, ty + 24, 0xffd0d0d0);
            for (int j = 1; j < HEADERS.length; j++)
                p.line(x + j * width, ty, x + j * width, ty + 24, 0xffd0d0d0);
            if (i + scroll >= rows.size()) continue;
            var r = rows.get(i + scroll);
            var fields =
                    List.of(
                            date(stamp(r) > 0 ? stamp(r) : r.getLong("Reported")),
                            r.getString("Number"),
                            r.getString("Entry"),
                            time(r.getLong("Entered")),
                            r.getString("Stock"),
                            time(r.getLong("Arrived")),
                            time(r.getLong("Departed")),
                            r.getString("Exit"),
                            time(r.getLong("Left")),
                            r.getString("State"),
                            r.getString("Original"),
                            r.getString("Operator"));
            for (int j = 0; j < fields.size(); j++)
                p.center(
                        fields.get(j),
                        x + j * width,
                        ty,
                        width,
                        25,
                        r.getBoolean("Check") ? RED : j == 1 ? BLUE : BLACK);
        }
        if (rows.isEmpty()) p.center("本站尚无填报记录", x, y + 65, w, 20, GRAY);
    }

    private void graphLabel(String text, int x, int right, int y, int ink) {
        p.text(text, Math.min(x + 5, right - p.width(text)), y, ink);
    }

    private void graph(int x, int y, int w, int h) {
        int left = x + 97, right = x + w - 26, top = y + 54, bottom = y + h - 42;
        var tracks =
                diagram.windows().stream()
                        .filter(win -> !win.gate())
                        .sorted(Comparator.comparingDouble(Window::y))
                        .toList();
        int capacity = Math.max(1, (bottom - top) / 40 - 1);
        scroll = Math.clamp(scroll, 0, Math.max(0, tracks.size() - capacity));
        var lines = new ArrayList<String>();
        lines.add("进站");
        for (var win : tracks.stream().skip(scroll).limit(capacity).toList()) lines.add(win.name());
        lines.add("出站");
        int step = (bottom - top) / (lines.size() - 1);
        for (int j = 0; j < lines.size(); j++) {
            int ty = top + j * step;
            p.text(lines.get(j), x + 10, ty - 6, BLACK, 80);
            p.line(left, ty, right, ty, BLACK);
        }
        long hour = 3600000;
        long first =
                rows.stream()
                                .mapToLong(DmisStationPanel::stamp)
                                .filter(t -> t > 0)
                                .min()
                                .orElse(now)
                        / hour
                        * hour;
        long last = Math.max(first + hour, now / hour * hour + hour);
        long interval = Math.max(1, (last - first + 12 * hour - 1) / (12 * hour)) * hour;
        LongToIntFunction xx =
                t ->
                        left
                                + (int)
                                        (Math.clamp((t - first) / (double) (last - first), 0, 1)
                                                * (right - left));
        for (long t = first; t < last; t += interval / 6) {
            int tx = xx.applyAsInt(t);
            boolean major = (t - first) % interval == 0;
            p.line(tx, top, tx, bottom, major ? 0xff509980 : 0xffc9e3cc);
            if (major || last - first <= 2 * hour) {
                int color = major ? BLACK : GRAY;
                p.center(date(t), tx - 26, y + 2, 52, 16, color);
                p.center(
                        RailwayClock.dateTime(t).toLocalTime().withSecond(0).withNano(0).toString(),
                        tx - 26,
                        y + 18,
                        52,
                        16,
                        color);
            }
        }
        int n = 0;
        for (var r : rows) {
            if (stamp(r) == 0) continue;
            int idx = lines.indexOf(r.getString("Stock"));
            if (idx < 1) continue;
            int ty = top + idx * step;
            long a = r.getLong("Entered"),
                    b = r.getLong("Arrived"),
                    c = r.getLong("Departed"),
                    d = r.getLong("Left");
            int ink = r.getBoolean("Check") ? RED : NAVY;
            if (a > 0 && b > 0) p.line(xx.applyAsInt(a), top, xx.applyAsInt(b), ty, ink, 2);
            if (b > 0 && c > 0) p.line(xx.applyAsInt(b), ty, xx.applyAsInt(c), ty, ink, 2);
            if (c > 0 && d > 0) p.line(xx.applyAsInt(c), ty, xx.applyAsInt(d), bottom, ink, 2);
            int tx = xx.applyAsInt(stamp(r)), py = a > 0 ? top : ty;
            p.circle(tx, py, 3, ink);
            if (b > 0) p.circle(xx.applyAsInt(b), ty, 3, ink);
            if (c > 0) p.circle(xx.applyAsInt(c), ty, 3, ink);
            if (d > 0) p.circle(xx.applyAsInt(d), bottom, 3, ink);
            p.text(
                    r.getString("Number") + "  " + r.getString("Entry"),
                    Math.min(tx + 5, right - 84),
                    py - 17,
                    ink);
            if (b > 0) graphLabel(time(b), xx.applyAsInt(b), right, ty + 5, ink);
            if (c > 0 && b > 0) graphLabel(time(c), xx.applyAsInt(c), right, ty - 18, ink);
            if (d > 0)
                graphLabel(
                        r.getString("Exit") + "  " + time(d),
                        xx.applyAsInt(d),
                        right,
                        bottom + 6,
                        ink);
            n++;
        }
        if (n == 0) p.center("暂无实际报点", left, y + h - 31, right - left, 22, GRAY);
    }
}
