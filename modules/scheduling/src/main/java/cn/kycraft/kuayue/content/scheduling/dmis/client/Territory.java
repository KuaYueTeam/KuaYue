package cn.kycraft.kuayue.content.scheduling.dmis.client;

import cn.kycraft.kuayue.client.ui.DeskPaint;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;
import static cn.kycraft.kuayue.client.ui.DeskPaint.*;

import static org.lwjgl.glfw.GLFW.*;

import java.util.*;

/** Figure 7, local demonstration mimic. These tracks do not drive a relay rack. */
final class Territory {
    static final List<String> NAMES =
            List.of(
                    "郑州南", "小李庄", "谢庄", "薛店", "新郑", "官亭", "长葛", "苏桥", "许昌", "石桥", "临颍", "小商桥",
                    "新郑北", "尚庄", "宋寨", "裴沟", "新密", "孟庙");
    static final List<String> TEXT =
            List.of(
                    "进站信号机", "出站信号机", "调车信号机", "区间信号机", "股道", "无岔区段", "区间轨道", "道岔", "报警灯", "半自动闭塞",
                    "一般文字", "绝缘节");
    final DeskPaint p;
    final DispatchDesk d;
    int focus, top, bottom, scroll, numSize = 0;
    boolean one, tools = true, alarm, grid;
    double zoom = 1, s;
    String label = "";
    final Set<String> visible = new HashSet<>(List.of(TEXT.get(0), TEXT.get(4), TEXT.get(10)));

    Territory(DispatchDesk d) {
        this.d = d;
        p = d.p;
    }

    boolean checked(String name) {
        return switch (name) {
            case "显示网格" -> grid;
            case "工具条" -> tools;
            case "系统报警窗" -> alarm;
            case SECTION, "0: 区段画面" -> true;
            default -> name.equals(NAMES.get(focus));
        };
    }

    void act(String n) {
        if (NAMES.contains(n)) {
            select(NAMES.indexOf(n));
            return;
        }
        switch (n) {
            case "初始车站" -> select(0);
            case "终端车站" -> select(NAMES.size() - 1);
            case "下一车站" -> select(focus + 1);
            case "前一车站" -> select(focus - 1);
            case "显示网格" -> grid = !grid;
            case "工具条" -> tools = !tools;
            case "系统报警窗" -> alarm = !alarm;
            case "放大车次窗" -> numSize = Math.min(3, numSize + 1);
            case "缩小车次窗" -> numSize = Math.max(-1, numSize - 1);
            case "还原车次窗" -> numSize = 0;
            case "切换到运行图" -> d.stations = false;
            case "显示单站" -> one = true;
            case "显示区段", "0: 区段画面" -> one = false;
            case "放大站场" -> resize(1.2);
            case "缩小站场" -> resize(1 / 1.2);
            case "还原" -> resize(1 / zoom);
            case "退出系统" -> d.forms.show("退出");
            case SECTION -> {}
            default -> d.forms.show(n);
        }
    }

    boolean key(int code, int mods) {
        if (code == GLFW_KEY_F5) act("回放控制");
        if (code == GLFW_KEY_F4) act("查询列车");
        if (code == GLFW_KEY_F6) act("文字显示控制");
        if ((mods & GLFW_MOD_ALT) != 0) {
            if (code == GLFW_KEY_0) numSize = 0;
            if (code == GLFW_KEY_EQUAL) act("放大车次窗");
            if (code == GLFW_KEY_MINUS) act("缩小车次窗");
        }
        if (code == GLFW_KEY_DOWN || code == GLFW_KEY_UP)
            wheel(code == GLFW_KEY_DOWN ? 1 : -1, false);
        return true;
    }

    void resize(double factor) {
        zoom = Math.clamp(zoom * factor, .55, 2.5);
        select(focus);
    }

    // The overview opens on the three examples on the first 调监表示 plate.
    private static final int[] DISPLAY = {
        0, 7, 17, 1, 2, 3, 4, 5, 6, 8, 9, 10, 11, 12, 13, 14, 15, 16
    };

    private int start(int id) {
        int pos = 0;
        for (int station : DISPLAY) {
            if (id == station) return pos;
            pos += station == 0 ? 366 : station == 7 ? 274 : 310;
        }
        return pos;
    }

    private double unit() {
        return Math.min((d.w - 21) / 1003., (bottom - top) / 689.) * zoom;
    }

    void select(int i) {
        focus = Math.clamp(i, 0, NAMES.size() - 1);
        s = unit();
        scroll = q(start(focus));
    }

    void wheel(int n, boolean ctrl) {
        if (ctrl) resize(n < 0 ? 1.2 : 1 / 1.2);
        else if (one) select(focus + n);
        else scroll = Math.max(0, scroll + n * 82);
    }

    void press() {
        if (d.button == 0) d.menus.context("切换到运行图", 128);
    }

    void draw() {
        p.fill(0, 0, d.w, d.h, BLACK);
        p.fill(0, 0, d.w, 54, FACE);
        top = tools ? 54 : 21;
        bottom = d.h - (alarm ? 140 : 18);
        s = unit();
        int total = Math.max(1, q(start(-1) + 50) - (bottom - top) / 2);
        scroll = Math.clamp(scroll, 0, total - 1);
        d.menus.yards();
        if (tools) toolbar();
        p.fill(0, top, d.w, bottom - top, BLACK);
        p.clip(0, top, d.w - 17, bottom - top);
        if (grid)
            for (int a = 0; a < d.w; a += q(20))
                for (int b = top - scroll % q(20); b < bottom; b += q(20))
                    p.fill(a, b, 1, 1, 0xff585858);
        for (int i : DISPLAY) {
            if (one && focus != i) continue;
            int y = one ? (top + bottom) / 2 - q(167) : top + q(start(i)) - scroll;
            if (y + q(375) < top || y > bottom) continue;

            station(i, y);
        }
        p.unclip();
        p.bevel(0, bottom, d.w, 18, true);
        p.bevel(d.w - 17, top, 17, bottom - top, false);
        p.button("", d.w - 17, top, 17, 16, () -> wheel(-1, false));
        p.arrow(d.w - 9, top + 7, 0, BLACK);
        p.button("", d.w - 17, bottom - 16, 17, 16, () -> wheel(1, false));
        p.arrow(d.w - 9, bottom - 8, 1, BLACK);
        int size =
                Math.max(24, (bottom - top - 32) * (bottom - top) / Math.max(total, bottom - top));
        int travel = bottom - top - 32 - size;
        p.fill(d.w - 17, top + 16, 17, bottom - top - 32, 0xffe8e5df);
        p.bevel(d.w - 17, top + 16 + scroll * travel / total, 17, size, false);
        p.hit(
                d.w - 17,
                top + 16,
                17,
                bottom - top - 32,
                () ->
                        d.drag =
                                b -> {
                                    scroll =
                                            Math.clamp(
                                                    (p.my - top - 16 - size / 2)
                                                            * total
                                                            / Math.max(1, travel),
                                                    0,
                                                    total - 1);
                                });
        if (alarm) {
            p.well(0, bottom + 16, d.w, 124, WHITE);
            p.text(
                    "时刻                       车站                       系统报警信息",
                    9,
                    bottom + 25,
                    NAVY);
        }
    }

    void toolbar() {
        p.button(
                SECTION,
                6,
                25,
                130,
                23,
                () -> d.menus.choose(6, 48, 198, List.of(SECTION), this::act));
        p.arrow(127, 36, 1, BLACK);
        p.button(
                NAMES.get(focus),
                138,
                25,
                106,
                23,
                () -> d.menus.choose(138, 48, 120, NAMES, this::act));
        p.arrow(235, 36, 1, BLACK);
        String[] actions = {
            "显示区段", "显示单站", "初始车站", "前一车站", "下一车站", "终端车站", "还原", "放大站场", "缩小站场", "系统报警窗", "切换到运行图"
        };
        for (int i = 0; i < actions.length; i++) {
            int x = 247 + i * 23 + (i > 1 ? 9 : 0) + (i > 5 ? 9 : 0);
            String a = actions[i];
            p.button("", x, 25, 23, 23, () -> act(a));
            if (i < 2) {
                for (int h = 0; h < (i == 0 ? 3 : 1); h++) {
                    int y = i == 0 ? 30 + 6 * h : 36;
                    p.line(x + 4, y, x + 17, y, NAVY);
                    p.box(x + 6, y - 2, 5, 5, TEAL);
                }
            } else if (i < 6) {
                p.arrow(x + 11, 36, i >= 4 ? 3 : 2, NAVY);
                if (i == 2 || i == 5) p.fill(i == 2 ? x + 5 : x + 16, 30, 2, 13, NAVY);
            } else if (i <= 8) {
                p.circle(x + 13, 33, 7, BLACK);
                p.circle(x + 13, 33, 6, WHITE);
                p.line(x + 3, 44, x + 8, 39, BLACK, 3);
                p.fill(x + 9, 33, 9, 2, i == 8 ? BLUE : RED);
                if (i == 7) p.fill(x + 12, 29, 2, 9, RED);
            } else if (i == 9) {
                p.fill(x + 5, 32, 13, 9, YELLOW);
                p.line(x + 5, 41, x + 16, 31, BLACK, 2);
                p.box(x + 5, 31, 13, 11, BLACK);
            } else p.icon(x + 3, 29, 16);
        }
        p.button("实站调监", d.w - 287, 25, 85, 23, d::showMonitor);
        p.text("数据来源", d.w - 191, 31);
        p.well(d.w - 123, 25, 111, 24, 0xffbbbbbb);
        p.center("郑南台示例", d.w - 123, 25, 111, 24, NAVY);
    }

    int q(int x) {
        return (int) Math.round(s * x);
    }

    int x(int x) {
        return (d.w - 17) / 2 + q(x - 500);
    }

    void rail(int a, int b, int y, int shift) {
        p.line(x(a), y, x(b), y + q(shift), TEAL, 2);
    }

    void station(int id, int top) {
        int y = top + q(id == 0 ? 198 : id == 7 ? 143 : 170);
        int mid = x(id == 0 ? 500 : id == 7 ? 641 : id == 17 ? 841 : 500);
        String name = NAMES.get(id);
        p.type(name, mid - name.length() * q(12), top + q(19), WHITE, 220, (float) (s * 2.6));
        p.circle(mid, top + q(52), Math.max(3, q(4)), GRAY);
        if (visible.contains("报警灯")) p.small("示例", mid + 10, top + q(52) - 4, WHITE);
        if (id == 0) zhengzhou(y);
        else if (id == 7) suqiao(y);
        else local(id, y);
    }

    private void zhengzhou(int y) {
        int a = y - q(28),
                b = y + q(28),
                c = y + q(56),
                e = y + q(84),
                f = y + q(112),
                g = y + q(140);
        rail(6, 1003, y, 0);
        rail(6, 1003, b, 0);
        rail(76, 131, a, 0);
        rail(95, 123, a, 28);
        rail(362, 446, y - q(56), 0);
        rail(411, 467, y - q(56), 56);
        rail(550, 574, y - q(56), 0);
        rail(574, 602, y - q(56), 28);
        rail(395, 423, y, -28);
        rail(423, 653, a, 0);
        rail(557, 585, a, 28);
        rail(234, 262, y, 28);
        rail(324, 380, c, -56);
        rail(608, 664, c, -56);
        rail(694, 722, y, 28);
        rail(695, 723, b, -28);
        rail(741, 853, y, 112);
        rail(641, 697, c, -56);
        rail(7, 797, c, 0);
        rail(80, 94, c, 0);
        rail(207, 235, c, -28);
        rail(221, 277, e, -56);
        rail(106, 396, e, 0);
        rail(155, 183, f, -28);
        rail(193, 221, e, 28);
        rail(106, 155, f, 0);
        rail(221, 269, f, 0);
        rail(311, 397, f, 0);
        rail(288, 316, e, 28);
        rail(311, 339, e, 28);
        rail(351, 435, b, 84);
        rail(407, 435, c, 28);
        rail(435, 550, e, 0);
        rail(435, 578, f, 0);
        rail(577, 633, f, -56);
        rail(397, 425, e, 28);
        rail(424, 452, f, 28);
        rail(452, 550, g, 0);
        rail(550, 578, g, -28);
        rail(550, 578, e, -28);
        rail(793, 864, e, 0);
        rail(821, 863, f, 0);
        for (int[] stop :
                new int[][] {
                    {445, -56}, {553, -56}, {654, -28}, {113, 84}, {110, 112}, {254, 112},
                    {312, 112}, {370, 112}, {860, 84}, {862, 112}
                }) {
            int sx = x(stop[0]), sy = y + q(stop[1]);
            p.fill(sx - 1, sy - 4, 2, 9, TEAL);
            p.fill(sx - 4, sy - 2, 9, 1, TEAL);
        }
        legend("一般文字", "马寨方向", 6, y - q(55));
        legend("一般文字", "马寨方向", 52, y + q(37));
        legend("一般文字", "安全线", 542, y - q(71));
        legend("一般文字", "装卸段", 661, a - q(5));
        legend("一般文字", "清车线", 71, f + 2);
        signal(82, a, "XM1", false);
        signal(82, y, "XZ", false);
        signal(82, b, "XZF", false);
        signal(196, y, "XL", false);
        signal(196, b, "XLF", false);
        signal(196, c, "X04", false);
        signal(777, y, "SN", true);
        signal(777, b, "S", true);
        lamp(12, y, false, YELLOW);
        lamp(19, b, true, YELLOW);
        for (int k = 0; k < 8; k++) {
            int sx = 815 + k * 24;
            lamp(sx, y, false, k < 2 ? RED : 0xff00ff00);
            if (k != 7) lamp(sx - 6, b, true, k >= 3 && k < 6 ? RED : YELLOW);
            legend("区间信号机", "" + (103 + 2 * k), sx - 6, y - q(19));
        }
        legend("区间轨道", "1LQ", 846, y + 3);
        legend("无岔区段", "XLG", 135, y + 4);
        legend("道岔", "1", 233, y - q(12));
        legend("道岔", "2", 733, y - q(12));
        legend("半自动闭塞", "马寨", 23, y - q(17));
        legend("调车信号机", "D1", 40, c + 5);
        p.fill(x(876), b, q(55), 3, RED);
        int[] panel = {y, b, a, c, e, f, g};
        for (int i = 0; i < panel.length; i++) {
            int sy = panel[i];
            boolean occupied = i == 2 || i == 3 || i == 5;
            track(
                    0,
                    i,
                    new String[] {"Ⅰ", "Ⅱ", "3", "Ⅳ", "6", "8", "10"}[i],
                    sy,
                    458,
                    538,
                    occupied,
                    i == 0 ? 827 : i == 1 ? 875 : 490,
                    sy + q(i == 0 ? -42 : i == 1 ? 23 : -20));
        }
    }

    private void suqiao(int y) {
        int a = y - q(28), b = y + q(28), c = y + q(56);
        rail(6, 1003, y, 0);
        rail(6, 1003, b, 0);
        rail(322, 350, b, -28);
        rail(374, 402, y, 28);
        rail(447, 475, y, -28);
        rail(475, 760, a, 0);
        rail(760, 788, a, 28);
        rail(428, 456, b, 28);
        rail(456, 760, c, 0);
        rail(760, 788, c, -28);
        rail(458, 487, c, 29);
        rail(487, 580, c + q(29), 0);
        rail(580, 609, c + q(29), -29);
        rail(826, 854, y, 28);
        rail(854, 882, b, -28);
        signal(265, y, "X", false);
        signal(265, b, "XN", false);
        signal(904, b, "S", true);
        signal(904, y, "SN", true);
        for (int k : new int[] {12, 73, 82, 136, 201, 972})
            lamp(k, y, false, k == 12 || k == 73 ? 0xff00ff00 : YELLOW);
        for (int k : new int[] {50, 85, 135, 186, 201, 493}) lamp(k, b, true, 0xff00ff00);
        p.fill(x(261), b, q(251), 3, WHITE);
        p.fill(x(512), b, q(450), 3, RED);
        int[] yy = {y, b, a, c};
        for (int i = 0; i < 4; i++)
            track(
                    7,
                    i,
                    new String[] {"Ⅰ", "Ⅱ", "3", "4"}[i],
                    yy[i],
                    634,
                    710,
                    false,
                    653,
                    yy[i] - q(10));
    }

    private void local(int id, int y) {
        rail(7, 995, y, 0);
        rail(7, 995, y + q(28), 0);
        rail(224, 252, y, 28);
        rail(712, 740, y + q(28), -28);
        for (int k = 0; k < 4; k++) {
            int level = k == 2 ? -1 : k == 3 ? 2 : k, ty = y + q(28 * level);
            if (k >= 2) {
                int dy = level < 0 ? 28 : -28;
                rail(375, 708, ty, 0);
                rail(347, 375, ty + q(dy), -dy);
                rail(708, 736, ty, dy);
            }
            track(id, k, TRACKS.get(k), ty, 460, 542, false, 525, ty - 19);
        }
        signal(190, y, "X", false);
        signal(779, y + q(28), "S", true);
    }

    private void track(
            int id, int k, String tr, int y, int a, int b, boolean occupied, int labelX, int by) {
        if (occupied) p.fill(x(a), y - 1, q(b - a), 3, RED);
        legend("股道", tr + "G", a + 4, y - q(13));
        if (visible.contains("出站信号机")) {
            legend("出站信号机", "S" + tr, a - 32, y - 14);
            legend("出站信号机", "X" + tr, b + 8, y - 14);
        }
        if (visible.contains("绝缘节"))
            for (int loc : new int[] {a, b}) p.fill(x(loc), y - 4, 1, 9, WHITE);
        String key = id + ":" + k;
        int bx = x(labelX);
        String value = d.book.labels.getOrDefault(key, "");
        float size = 1.25f + .3f * numSize;
        int width = Math.max(41, (int) (p.width(value) * size / 1.4) + 6),
                height = 15 + 3 * numSize;
        if (!value.isEmpty()) {
            p.fill(bx, by, width, height, WHITE);
            p.type(value, bx + 2, by + 2, BLUE, width - 3, size);
        }
        if (by < top || by + height > bottom) return;
        if (p.hover(bx, by, width, height) || p.hover(x(a), y - 7, q(b - a), 14))
            p.box(bx, by, width, height, WHITE);
        Runnable edit =
                () -> {
                    if (d.button == 0) {
                        press();
                        return;
                    }
                    label = key;
                    focus = id;
                    d.menus.context(value.isEmpty() ? "加车次号" : "删车次号|改车次号", 105);
                };
        p.hit(bx, by, width, height, edit);
        p.hit(x(a), y - 7, q(b - a), 14, edit);
    }

    void legend(String layer, String name, int a, int y) {
        if (visible.contains(layer)) p.small(name, x(a), y, WHITE);
    }

    void lamp(int a, int y, boolean right, int color) {
        int x = x(a), ty = y + (right ? 1 : -1) * q(7);
        p.circle(x, ty, Math.max(2, q(3)), color);
        p.fill(x + (right ? 1 : -1) * q(7), ty - 5, 1, 11, color);
    }

    void signal(int a, int y, String name, boolean right) {
        lamp(a, y, right, RED);
        legend("进站信号机", name, a - 7, y + (right ? q(14) : -q(22)));
    }
}
