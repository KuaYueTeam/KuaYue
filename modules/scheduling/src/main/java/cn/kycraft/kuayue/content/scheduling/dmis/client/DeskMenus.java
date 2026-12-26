package cn.kycraft.kuayue.content.scheduling.dmis.client;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;

import java.util.*;
import java.util.function.Consumer;

final class DeskMenus {
    static final String[] BAR = {
        "交接班(L)", "编辑(E)", "绘图(D)", "阶段计划(O)", "调度命令(M)", "窗口(W)", "查询(Q)", "系统参数(P)", "选项(A)",
        "帮助(H)"
    };
    private static final int[] POS = {26, 87, 137, 188, 265, 341, 394, 447, 519, 570, 619};
    private static final String[] BODY = {
        "接班登录(G)|打印(P)|更改密码(C)||选择区段(S)>|退出~Alt+F4",
        "区间运行时分(S)|间隔参数(I)||删除线(L)|撤销删除(U)||删除多条计划(X)",
        "计划线~F2||区间封锁(B)|区间慢行(S)|电网检修(R)|区间变更闭塞方式|区间作业(前行)(Z)|区间作业(折返)(J)|轻型车辆||站内封锁(L)|站内缓行(A)|站内天窗修(C)||图表注解(T)||记事注解|合并车次|取消合并车次|救援列车|取消救援列车|常用词汇维护",
        "图定计划(B)||自动调整~F4|调整回退~<--|列车优先级~F8|车次场次管理~F7|甩挂车管理(S)|下达计划(N)|保密列车(M)||输入戴帽列车||人工报点|行车事故概况表||查找列车~Ctrl+F|分界口/区段站晚点时分|长期增开列车|长期停运列车|另存为长期增开列车",
        "调度命令~F3|甩挂车(T)|现存车(S)||调度命令管理(M)|调度命令模板管理(N)|超级模板管理(O)",
        "记事栏(N)||交接车数统计(S)|列车编组单(C)||显示机车号|显示正晚点|显示基本图(B)|显示TMIS日班计划(Y)||区间运行分析(T)|显示里程标(L)||层叠窗口(1)|垂直窗口(2)|水平窗口(3)",
        "调阅历史图|查询车务终端状态|查询红外线位置|列车详细数据",
        "车站间隔时分|车站运行时分|径路管理|用户管理|参数设置",
        "系统信息窗||满屏显示|放大|缩小||显示上行方向|显示下行方向|显示上下行方向||显示客车|显示货车|显示客货车||站场图~F10|图形窗口||自动接受车站报点||分界口客车晚点情况|区段站货车晚点情况|显示侧线通过|显示待避波浪线|显示f或F开头的列车|显示错误标志|显示不可调整标志|显示冲突|显示反向行车||单点调整|多点调整|显示工具条",
        "关于 DMIS"
    };
    private static final int[] WIDTH = {147, 142, 171, 216, 178, 169, 167, 139, 201, 126};
    private static final String TRAIN =
            "调整|不避让调整|修改计划参数|停运>|继续画线||到开变通过~F9||运输信息|早晚点统计>|区间/机外停车>|变换列车径路||改车次|改戴帽车次|变换折返车次|改股道||甩挂作业|牵引/附挂机车|机车号位置>||列车属性||删除列车~Del|邻台拒绝||列车速报|甩挂作业管理|列车编组||调整";
    private final DispatchDesk d;
    private final DeskPaint p;
    private int current = -1;
    private Pop main, sub;

    DeskMenus(DispatchDesk d) {
        this.d = d;
        p = d.p;
    }

    void bar() {
        p.fill(4, 22, d.w - 8, 20, FACE);
        p.fill(6, 23, 19, 18, WHITE);
        p.icon(7, 24, 16);
        p.hit(4, 22, 21, 20, this::systemMenu);
        for (int i = 0; i < BAR.length; i++) item(i, BAR[i], POS[i], 22, POS[i + 1] - POS[i]);
        p.captionButton(d.w - 56, 25, 0, () -> d.minimized = true);
        p.captionButton(d.w - 40, 25, 3, d::restore);
        p.captionButton(d.w - 21, 25, 2, null);
    }

    void item(int i, String s, int x, int y, int w) {
        if (i == current || p.hover(x, y, w, 20) && !d.forms.open())
            p.bevel(x, y, w, 20, i == current);
        p.center(s, x, y, w, 20, BLACK);
        p.hit(x, y, w, 20, () -> barOpen(i));
    }

    private static final int SYSTEM_MENU = -2, TRAIN_MENU = -4, MARK_MENU = -5;

    private void systemMenu() {
        open(SYSTEM_MENU, 5, 42, 161,
                "还原(R)|移动(M)|大小(S)|最小化(N)|最大化(X)||关闭(C)~Ctrl+F4||下一个(N)~Ctrl+F6");
    }

    int openBranch() {
        return 256 * current + (sub == null ? -1 : sub.parentRow);
    }

    // Only the position and branch travel. Labels and handlers are local to the selected object.
    void chartMenu(net.minecraft.nbt.CompoundTag v, boolean restore) {
        if (!restore) {
            boolean context = current == TRAIN_MENU || current == MARK_MENU;
            v.putInt("bar", current == -3 ? -1 : current);
            v.putInt("menu.x", context ? main.x : 0);
            v.putInt("menu.y", context ? main.y : 0);
            v.putInt("menu.branch", sub == null ? -1 : sub.parentRow);
            return;
        }
        close();
        int id = v.getInt("bar");
        int x = v.getInt("menu.x"), y = v.getInt("menu.y");
        if (id >= 0 && id < BODY.length) barOpen(id);
        else if (id == SYSTEM_MENU) systemMenu();
        else if (id == TRAIN_MENU && d.chart.selected != null) {
            var point = d.chart.point();
            train(point.arr == point.dep, x, y);
        } else if (id == MARK_MENU && d.chart.mark != null) mark(d.chart.mark, x, y);
        if (main != null) main.expand(v.getInt("menu.branch"));
    }

    private void barOpen(int i) {
        open(i, POS[i], 42, WIDTH[i], BODY[i]);
    }

    private void open(int i, int x, int y, int width, String s) {
        current = i;
        main = new Pop(x, y, width, s, d::action);
        sub = null;
    }

    void train(boolean through, int x, int y) {
        open(TRAIN_MENU, x, y, 189, through ? TRAIN.replace("到开变通过", "通过变到开") : TRAIN);
    }

    void mark(Mark mark, int x, int y) {
        String type = switch (mark.type) {
            case "站内封锁" -> "站内股道封锁";
            case "区间慢行" -> "区间缓行";
            default -> mark.type;
        };
        String cancel = type.endsWith("封锁") ? type.replace("封锁", "开通") : type + "取消";
        open(MARK_MENU, x, y, 213, mark.annotation() ? "删除|属性"
                : "删除|属性|延长画线||下发" + type + "命令|下发" + cancel + "命令");
    }

    int[] stationMenu() {
        return current == -3 && main != null && combo.isEmpty()
                ? new int[]{main.x, main.y, main.offset} : new int[0];
    }

    private String combo = "";
    private int pendingOffset;

    void presentation(net.minecraft.nbt.CompoundTag view, boolean restore) {
        if (!restore) {
            view.putString("dialog.combo", combo);
            view.putInt("dialog.comboOffset", combo.isEmpty() || main == null ? pendingOffset : main.offset);
            return;
        }
        String next = view.getString("dialog.combo");
        if (!next.equals(combo)) close();
        combo = next;
        if (combo.isEmpty()) return;
        pendingOffset = Math.clamp(view.getInt("dialog.comboOffset"), 0, 100000);
        if (main != null) main.offset = Math.min(pendingOffset, Math.max(0, main.rows.length - main.limit));
    }

    // Resolve the row list, position and handler from the receiving form on its next paint.
    void combo(String key, int x, int y, int width, List<String> values, Consumer<String> pick, boolean clicked) {
        if (!clicked && (main != null || !key.equals(combo))) return;
        if (values.isEmpty()) return;
        int offset = clicked ? 0 : pendingOffset;
        choose(x, y, width, values, pick);
        combo = key;
        wheel(offset);
    }

    void choose(int x, int y, int width, List<String> values, Consumer<String> pick) {
        if (values.isEmpty()) return;
        combo = "";
        current = -3;
        // Keep complete names and positions visible when connected cabinets share a name.
        int fit = width;
        for (var value : values) fit = Math.max(fit, p.width(value) + 14);
        main = new Pop(x, y, Math.min(d.w, fit), values, pick);
        sub = null;
    }

    void close() {
        combo = "";
        pendingOffset = 0;
        current = -1;
        main = sub = null;
    }

    boolean active() {
        return main != null;
    }

    void wheel(int n) {
        if (current == -3 && main != null)
            main.offset = Math.clamp(main.offset + n, 0, Math.max(0, main.rows.length - main.limit));
    }

    boolean click() {
        if (!active()) return false;
        if (sub != null && sub.select() || main.select()) return true;
        boolean wasBar =
                current >= 0 && p.my >= 22 && p.my < 42;
        close();
        return !wasBar;
    }

    void move() {
        if (current >= 0) {
            int y = 22;
            if (p.my >= y && p.my < y + 20) {
                int[] points = POS;
                for (int i = 0; i < points.length - 1; i++)
                    if (p.mx >= points[i] && p.mx < points[i + 1] && i != current) {
                        barOpen(i);
                        return;
                    }
            }
        }
        if (main != null && (sub == null || !sub.inside()) && main.inside()) main.hit(false);
    }

    void popup() {
        if (main != null) main.draw();
        if (sub != null) sub.draw();
    }

    private boolean checked(String name) {
        return switch (name) {
            case "显示上行方向", "显示下行方向", "显示上下行方向" ->
                    name.equals("显示" + Graph.FILTERS[d.chart.direction] + "方向");
            case "显示客车", "显示货车", "显示客货车" -> name.equals("显示" + Graph.FILTERS[3 + d.chart.kind]);
            case "上方", "中间", "下方", "不显示" ->
                    d.chart.selected != null && d.chart.selected.enginePosition.equals(name);
            case SECTION -> true;
            default -> d.flag(name);
        };
    }

    private final class Pop {
        final int x, y, w, h, limit;
        int offset, parentRow = -1;
        final String[] rows;
        final Consumer<String> pick;

        Pop(int left, int top, int width, String data, Consumer<String> pick) {
            this(left, top, width, List.of(data.split("[|]", -1)), pick);
        }

        Pop(int left, int top, int width, List<String> items, Consumer<String> pick) {
            rows = items.toArray(String[]::new);
            this.pick = pick;
            w = width;
            limit = current == -3 ? Math.min(16, rows.length) : rows.length;
            int height = 5;
            for (int i = 0; i < limit; i++) height += current != -3 && rows[i].isEmpty() ? 8 : 17;
            h = height;
            x = Math.clamp(left, 0, Math.max(0, d.w - w));
            y = Math.clamp(top, 0, Math.max(0, d.h - h));
        }

        boolean inside() {
            return p.hover(x, y, w, h);
        }

        boolean select() {
            if (!inside()) return false;
            hit(true);
            return true;
        }

        void expand(int i) {
            if (i < 0 || i >= rows.length || !rows[i].endsWith(">")) return;
            if (sub != null && sub.parentRow == i) return;
            int at = y + 2;
            for (int j = 0; j < i; j++) at += rows[j].isEmpty() ? 8 : 17;
            String name = clean(rows[i]);
            String items =
                    switch (name) {
                        case "停运" -> "后继停运|后继交出|中间始发|中间接入|中间分割|临时停运";
                        case "早晚点统计" -> "统计早晚点|取消统计";
                        case "区间/机外停车" -> "区间停车|机外停车|取消区间/机外停车";
                        case "机车号位置" -> "上方|中间|下方|不显示";
                        default -> SECTION;
                    };
            sub =
                    new Pop(
                            x + w + 175 > d.w ? x - 172 : x + w - 3,
                            at,
                            175,
                            items,
                            d::action);
            sub.parentRow = i;
        }

        void hit(boolean clicked) {
            int at = y + 2;
            for (int i = offset; i < offset + limit; i++) {
                var s = rows[i];
                if (current != -3 && s.isEmpty()) {
                    at += 8;
                    continue;
                }
                if (p.hover(x + 1, at, w - 2, 17)) {
                    String name = current == -3 ? s : clean(s);
                    if (current != -3 && s.endsWith(">")) {
                        expand(i);
                    } else if (clicked) {
                        close();
                        pick.accept(name);
                    } else if (this == main) sub = null;
                    return;
                }
                at += 17;
            }
        }

        String clean(String s) {
            return s.split("~")[0].replace(">", "").replaceFirst("[(][A-Z0-9][)]$", "");
        }

        void draw() {
            p.bevel(x, y, w, h, false);
            int at = y + 2;
            for (int i = offset; i < offset + limit; i++) {
                String s = rows[i];
                if (current != -3 && s.isEmpty()) {
                    p.edge(x + 3, at + 3, w - 6, 2, GRAY, WHITE);
                    at += 8;
                    continue;
                }
                boolean over = p.hover(x + 2, at, w - 4, 17);
                int ink = over ? WHITE : BLACK;
                if (over) p.fill(x + 2, at, w - 4, 17, NAVY);
                int inset = current == -3 ? 4 : 19;
                if (current != -3 && checked(clean(s))) {
                    p.line(x + 5, at + 7, x + 8, at + 10, ink, 2);
                    p.line(x + 8, at + 10, x + 13, at + 4, ink, 2);
                }
                String[] parts = current == -3 ? new String[] {s} : s.split("~", 2);
                p.text(
                        current == -3 ? parts[0] : parts[0].replace(">", ""),
                        x + inset,
                        at + 3,
                        ink,
                        w - inset - (parts.length > 1 ? 53 : 10));
                if (parts.length > 1) p.text(parts[1], x + w - 51, at + 3, ink, 46);
                if (current != -3 && s.endsWith(">")) p.arrow(x + w - 10, at + 8, 3, ink);
                at += 17;
            }
            if (offset > 0) p.arrow(x + w - 8, y + 6, 0, BLACK);
            if (offset + limit < rows.length) p.arrow(x + w - 8, y + h - 6, 1, BLACK);
        }
    }
}
