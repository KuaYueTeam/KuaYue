package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.CirSession;
import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.client.gui.GuiGraphics;

import java.util.*;
import java.util.function.BiConsumer;

/** NeoKuayue horizontal fascia; settings/menu typography follow Century Oriental V2.1 figures. */
public final class CirLayout {
    public static final float SCALE = 256f / 326;
    // The last key ends at y=237 in the original fascia. The wrapper supplies the outer padding.
    public static final int HEIGHT = (int) Math.ceil(237 * SCALE);

    private record Key(int x, int y, String label, String action, boolean dark, boolean danger) {}

    private static final List<Key> KEYS = keys();
    // V2.1 public manual figures 3.14–3.29. Preview palette, not measured firmware RGB.
    private static final int LCD = 0xff0000cc, SELECTED = 0xff00ff00;
    private static final int MENU_TEXT = 0xffffff00,
            HINT_TEXT = 0xff00ffff,
            ENTRY_TEXT = 0xffff00ff;
    // MC's glyphs stay unchanged. One body size for every row; never shrink individual labels.
    private static final float MENU_SIZE = 12, FOOTER_SIZE = 10.5f;
    private static final int ROW_HEIGHT = 20;
    // NeoKuayue's original standby palette, corroborated by railway operator photos.
    private static final int STATUS_BACKGROUND = 0xffcccccc, FUNCTION_BACKGROUND = 0xff0080ff;

    private static List<Key> keys() {
        var keys = new ArrayList<Key>();
        String[][] labels = {
            {"呼叫", "切换", "挂断", "", "紧急|呼叫", "报警", "主控", "复位"},
            {"1", "4|GHI", "7|PQRS", "*", "设置", "←", "查询", "打印"},
            {"2|ABC", "5|JKL", "8|TUV", "0", "↑", "确认|签收", "↓", "调车|请求"},
            {"3|DEF", "6|MNO", "9|WXYZ", "#", "界面", "→", "回格", "退出"}
        };
        String[][] actions = {
            {"call", "switch", "hangup", "", "emergency", "alarm", "master", "reset"},
            {"1", "4", "7", "star", "settings", "left", "query", "print"},
            {"2", "5", "8", "0", "up", "confirm", "down", "shunt"},
            {"3", "6", "9", "hash", "screen", "right", "backspace", "cancel"}
        };
        int[] xs = {230, 258, 282, 306};
        for (int c = 0; c < 4; c++)
            for (int r = 0; r < 8; r++)
                keys.add(
                        new Key(
                                xs[c],
                                35 + (r < 4 ? r * 24 : 100 + (r - 4) * 24),
                                labels[c][r],
                                actions[c][r],
                                c == 0 && r >= 6 || c == 2 && r == 5,
                                c == 0 && (r == 4 || r == 5)));
        for (int i = 0; i < 8; i++)
            keys.add(new Key(2 + i * 25, 195, "", "soft" + i, false, false));
        keys.add(new Key(90, 219, "列尾|排风", "tail", false, true));
        keys.add(new Key(127, 219, "列尾|消号", "tail", false, false));
        keys.add(new Key(152, 219, "列尾|确认", "tail", false, false));
        keys.add(new Key(177, 219, "风压|查询", "tail", false, false));
        return List.copyOf(keys);
    }

    public static void draw(GuiGraphics g, CirSession.View v) {
        draw(g, v, "");
    }

    static void draw(GuiGraphics g, CirSession.View v, String fault) {
        fill(g, 0, 0, 256, HEIGHT, 0xff28292c);
        g.pose().pushPose();
        g.pose().scale(SCALE, SCALE, 1);
        text(g, "CIR 操作显示终端", 3, 4, 17.5f, WHITE);
        border(g, 0, 34, 202, 152, BLACK);
        g.pose().pushPose();
        g.pose().translate(1, 35, 0);
        g.pose().scale(200f / 320, 150f / 240, 1);
        lcd(g, v, fault);
        g.pose().popPose();
        for (var k : KEYS) {
            keySkin(g, k);
            var lines = k.label.split("\\|");
            for (int i = 0; i < lines.length; i++)
                fit(
                        g,
                        lines[i],
                        k.x + 2,
                        k.y + (lines.length == 1 ? 5 : 2 + i * 8),
                        14,
                        lines.length == 1 ? 7 : 6,
                        k.dark || k.danger ? WHITE : BLACK);
        }
        g.pose().popPose();
    }

    public static void lcd(GuiGraphics g, CirSession.View v) {
        lcd(g, v, "");
    }

    private static void lcd(GuiGraphics g, CirSession.View v, String fault) {
        fill(g, 0, 0, 320, 240, BLACK);
        fill(g, 0, 0, 320, 222, LCD);
        if (!v.radio().power()) {
            fill(g, 0, 0, 320, 240, BLACK);
            return;
        }
        if (!v.message().isEmpty() || missingDepot(v)) {
            main(g, v, fault);
            return;
        }
        var entries = CirSession.entries(v.page());
        if (!entries.isEmpty()) {
            list(g, v, v.page(), v.focus());
        } else
            switch (v.page()) {
                case MAIN -> main(g, v, fault);
                case PASSWORD, REGISTRATION, DEREGISTRATION, TAIL_ID, LOCOMOTIVE, FORWARD_NUMBER ->
                        form(g, v);
                case SIGNAL -> signals(g, v);
                case STATUS -> radioStatus(g, v);
                case LINES -> lines(g, v);
                case RECORDS -> records(g, v);
                case DOCUMENT -> document(g, v);
                case VERSION -> {
                    text(g, "版本信息", 108, 2, MENU_SIZE, MENU_TEXT);
                    text(g, "1/2", 236, 2, MENU_SIZE, MENU_TEXT);
                    String[] units = {"主控单元:", "MMI1:", "MMI2:", "450M单元:", "LBJ单元:"};
                    for (int i = 0; i < units.length; i++) {
                        text(g, units[i], 30, 22 + i * 20, MENU_SIZE, MENU_TEXT);
                        text(g, "--", 103, 22 + i * 20, MENU_SIZE, MENU_TEXT);
                    }
                    footer(g, "[←][→]翻页, [退出]返回");
                }
                case QUERY -> {} // list above
                case DEPOT_ADDRESS -> depotAddress(g, v);
                case DEPOT_RESULT -> {
                    if (v.values().get(14).equals("0")) {
                        String[] names = {
                            "GSM-R语音单元模块工作状态",
                            "GSM-R通用数据模块工作状态",
                            "GPS单元",
                            "车次号数据采集单元",
                            "450M功能模块",
                            "800M功能模块",
                            "记录单元",
                            "MMI操作终端",
                            "电池"
                        };
                        border(g, 7, 7, 306, 192, BLACK);
                        fill(g, 8, 8, 304, 20, SELECTED);
                        for (int i = 0; i < names.length; i++) {
                            fit(
                                    g,
                                    names[i],
                                    11,
                                    11 + i * 21,
                                    242,
                                    MENU_SIZE,
                                    i == 0 ? WHITE : MENU_TEXT);
                            text(
                                    g,
                                    "(--)",
                                    264,
                                    11 + i * 21,
                                    MENU_SIZE,
                                    i == 0 ? WHITE : MENU_TEXT);
                        }
                        text(g, "“√”为检测成功,“×”为检测失败", 8, 204, MENU_SIZE, MENU_TEXT);
                        footer(g, "[↑][↓]选行, [确认]确认, [退出]返回");
                    }
                }
                case DIRECTORY, NETWORK, VBS, VGCS, ADJUST, SYSTEM_INFO -> {
                    text(
                            g,
                            v.page() == CirSession.Page.DIRECTORY ? "通信录:" : "设备信息:",
                            12,
                            2,
                            MENU_SIZE,
                            MENU_TEXT);
                    text(g, "未加载设备数据", 12, 22, MENU_SIZE, MENU_TEXT);
                    footer(g, "[退出]返回");
                }
                default -> {}
            }
    }

    private static void depotAddress(GuiGraphics g, CirSession.View v) {
        list(g, v, CirSession.Page.DEPOT, 0);
        text(g, "请输入或选择库检设", 8, 152, MENU_SIZE, MENU_TEXT);
        text(g, "备IP地址：", 8, 171, MENU_SIZE, MENU_TEXT);
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 4; col++) {
                int x = 140 + col * 44, y = 145 + row * 24;
                fill(g, x, y, 32, 21, row == 0 && col == v.focus() ? SELECTED : LCD);
                border(g, x, y, 32, 21, BLACK);
                fit(
                        g,
                        row == 0 ? v.values().get(10 + col) + (col == v.focus() ? "|" : "") : "--",
                        x + 2,
                        y + 4,
                        28,
                        MENU_SIZE,
                        MENU_TEXT);
                if (col < 3) text(g, ".", x + 34, y + 7, MENU_SIZE, MENU_TEXT);
            }
        footer(g, "[←][→]选段, [确认]确认, [退出]返回");
    }

    private static boolean missingDepot(CirSession.View v) {
        return v.page() == CirSession.Page.DEPOT_RESULT && !v.values().get(14).equals("0");
    }

    private static void main(GuiGraphics g, CirSession.View v, String fault) {
        // NeoKuayue OperationPanel uses a 200 x 150 canvas: body 6, soft keys 8.
        // Keep the same proportions on this 320 x 240 canvas; do not use menu sizes.
        float body = 9.6f;
        fill(g, 0, 0, 320, 32, FUNCTION_BACKGROUND);
        fill(g, 0, 32, 320, 24, STATUS_BACKGROUND);
        fill(g, 0, 56, 320, 104, BLACK);
        fill(g, 0, 160, 320, 40, STATUS_BACKGROUND);
        fill(g, 0, 200, 320, 40, FUNCTION_BACKGROUND);
        g.blit(
                net.minecraft.resources.ResourceLocation.parse(
                        "kuayue:textures/gui/lkj2000/devices.png"),
                6,
                6,
                13,
                19,
                128,
                101,
                14,
                27,
                256,
                256);
        text(g, "车次号:", 51, 11, body, WHITE);
        var radio = v.radio();
        fit(
                g,
                show(v.values().get(1)),
                90,
                11,
                50,
                body,
                radio.registration().isEmpty() ? BLACK : WHITE);
        text(g, "机车号:", 144, 11, body, WHITE);
        fit(
                g,
                show(v.values().get(2)),
                182,
                11,
                80,
                body,
                radio.efn().equals("--") ? BLACK : WHITE);
        if (radio.online()) text(g, "G", 275, 6, body, WHITE);
        text(g, "尾部风压: --", 51, 40, body, BLACK);
        text(g, "频率: --", 182, 40, body, BLACK);

        // The LBJ indication is independent of GSM-R registration.
        LkjDisplay.circle(g, 12, 67, 6, 0xffffff00);
        LkjDisplay.circle(g, 12, 67, 5, 0xff333333);
        text(g, "LBJ未连接", 26, 64, body, 0xffffff00);
        String clock = time();
        text(g, clock, 314 - textWidth(clock, body), 64, body, MENU_TEXT);
        // Century Oriental V2.1, main MMI alarm band. Keep status, clock, line and softkeys visible.
        String network = !radio.online() || radio.status().contains("冲突") ? radio.status() : "";
        if (!v.message().isEmpty() || missingDepot(v)) {
            String message = missingDepot(v) ? "未接入地面库检设备" : v.message();
            int color = switch (message) {
                case "签收回执已送达", "机车功能号已注册", "已保存，入网后注册", "列尾 ID 已保存，未进行网络注册" -> SELECTED;
                default -> 0xffff0000;
            };
            centered(g, message, 4, 94, 312, body, color);
            centered(g, missingDepot(v) ? "按“退出”键返回" : "按“确认”键返回", 4, 124, 312, body, MENU_TEXT);
        } else {
            if (!fault.isEmpty()) centered(g, fault, 4, 94, 312, body, 0xffff0000);
            if (!network.isEmpty()) centered(g, network, 4, fault.isEmpty() ? 94 : 109, 312, body, 0xffff0000);
        }
        text(g, v.values().get(9).equals("0") ? "自动" : "手动", 3, 144, body, MENU_TEXT);
        fit(g, v.values().get(3) + "  GSM-R", 34, 144, 272, body, SELECTED);
        if (radio.inbox().pending() > 0) fit(g, radio.inbox().latest(), 9, 174, 303, 11, BLACK);
        // V2.1 fig. 3.7(c). Station keys stay blank until the location service supplies them.
        String[] soft = {"调度", "", "", "车站", "", "车长", "邻站|组呼", "站内|组呼"};
        for (int i = 0; i < 8; i++) {
            border(g, i * 40, 200, 40, 40, STATUS_BACKGROUND);
            String[] parts = soft[i].split("\\|");
            for (int j = 0; j < parts.length; j++)
                centered(
                        g,
                        parts[j],
                        i * 40 + 2,
                        parts.length == 1 ? 214 : 206 + j * 14,
                        36,
                        12.8f,
                        WHITE);
        }
    }

    private static String show(String text) {
        return text.isEmpty() ? "--" : text;
    }

    private static void form(GuiGraphics g, CirSession.View v) {
        boolean settings =
                v.page() == CirSession.Page.PASSWORD
                        || v.page() == CirSession.Page.REGISTRATION
                        || v.page() == CirSession.Page.DEREGISTRATION
                        || v.page() == CirSession.Page.TAIL_ID;
        int focus =
                v.page() == CirSession.Page.PASSWORD
                        ? 6
                        : v.page() == CirSession.Page.TAIL_ID ? 5 : 0;
        var parent =
                settings
                        ? CirSession.Page.SETTINGS
                        : v.page() == CirSession.Page.FORWARD_NUMBER
                                ? CirSession.Page.MAINTENANCE_2
                                : CirSession.Page.MAINTENANCE;
        list(g, v, parent, settings ? focus : v.page() == CirSession.Page.FORWARD_NUMBER ? 5 : 0);
        // Inputs in the source sit on the bottom black prompt strip, not in a floating white form.
        fill(g, 0, 202, 320, 38, BLACK);
        if (v.page() == CirSession.Page.DEREGISTRATION) {
            fit(g, "当前车次号 " + v.values().get(1) + "，确认注销？", 11, 204, 297, MENU_SIZE, HINT_TEXT);
            footer(g, "[确认]确认, [退出]返回");
            return;
        }
        String prompt =
                switch (v.page()) {
                    case PASSWORD -> "请输入密码:";
                    case REGISTRATION -> "请输入车次号:";
                    case TAIL_ID -> "请输入列尾装置ID:";
                    case LOCOMOTIVE -> "请输入机车号:";
                    default -> "请输入前转号码:";
                };
        text(g, prompt, 11, 204, MENU_SIZE, HINT_TEXT);
        // The manual prints the password digits. This is a local preview, not an authentication
        // form.
        text(
                g,
                v.values().getFirst() + "|",
                12 + textWidth(prompt, MENU_SIZE),
                204,
                MENU_SIZE,
                ENTRY_TEXT);
        footer(
                g,
                v.page() == CirSession.Page.LOCOMOTIVE
                        ? "车型3位 编号1至5位  [确认]保存 [退出]返回"
                        : "[确认]确认, [回格]删除, [退出]返回");
    }

    private static String time() {
        return RailwayClock.displaySecond(RailwayClock.millis());
    }

    private static void lines(GuiGraphics g, CirSession.View v) {
        var r = v.radio();
        text(g, "线路选择:  GSM-R", 11, 2, MENU_SIZE, MENU_TEXT);
        text(
                g,
                (r.start() / 9 + 1) + "/" + Math.max(1, (r.count() + 8) / 9),
                243,
                2,
                MENU_SIZE,
                MENU_TEXT);
        if (r.channels().isEmpty()) text(g, "未发现线路", 11, 22, MENU_SIZE, MENU_TEXT);
        for (int i = 0; i < r.channels().size(); i++) {
            int y = 18 + i * ROW_HEIGHT;
            boolean active = v.focus() == r.start() + i;
            if (active) fill(g, 0, y, 320, ROW_HEIGHT, SELECTED);
            fit(
                    g,
                    (i + 1) + "、 " + r.channels().get(i),
                    11,
                    y + 2,
                    300,
                    MENU_SIZE,
                    active ? WHITE : MENU_TEXT);
        }
        footer(g, "[↑][↓]选行 [←][→]翻页 [确认]确认 [退出]返回");
    }

    private static void records(GuiGraphics g, CirSession.View v) {
        var box = v.radio().inbox();
        text(
                g,
                CirSession.QUERY.get(Integer.parseInt(v.values().get(8)))
                        + "   共 "
                        + box.total()
                        + " 条",
                9,
                4,
                MENU_SIZE,
                HINT_TEXT);
        if (box.rows().isEmpty()) centered(g, "暂无记录", 0, 106, 320, MENU_SIZE, WHITE);
        for (int i = 0; i < box.rows().size(); i++) {
            int y = 26 + i * 21;
            boolean active = v.focus() == i + box.start();
            if (active) fill(g, 4, y - 2, 312, 20, SELECTED);
            fit(g, box.rows().get(i), 8, y, 302, 11, active ? BLACK : MENU_TEXT);
        }
        footer(g, "[↑][↓]选择 [←][→]翻页 [确认]阅读 [退出]返回");
    }

    // V2.1 figs. 3.46–3.49. Keep the four-line header and the original brown text area.
    private static void document(GuiGraphics g, CirSession.View v) {
        var d = v.radio().inbox();
        fill(g, 0, 0, 320, 65, 0xff0000ff);
        fill(g, 0, 65, 320, 175, 0xff884400);
        text(g, "第 " + d.title() + " 号", 3, 2, MENU_SIZE, WHITE);
        text(
                g,
                CirSession.QUERY.get(Integer.parseInt(v.values().get(8))),
                151,
                2,
                MENU_SIZE,
                WHITE);
        fit(g, "发令人: " + d.author(), 3, 18, 132, MENU_SIZE, HINT_TEXT);
        fit(g, "发令处所: " + d.station(), 138, 18, 179, MENU_SIZE, HINT_TEXT);
        fit(g, "发布时间: " + d.date(), 3, 34, 222, MENU_SIZE, HINT_TEXT);
        text(
                g,
                d.state().equals("已签") ? "(已签收)" : "(未签收)",
                239,
                34,
                11,
                d.state().equals("已签") ? SELECTED : MENU_TEXT);
        fit(g, "车次: " + d.train() + "  机车号: " + show(d.engine()), 3, 50, 219, 11, WHITE);
        fit(g, "共" + d.pages() + "页 第" + d.page() + "页", 226, 50, 91, 11, WHITE);
        for (int i = 0; i < d.rows().size(); i++)
            fit(g, d.rows().get(i), 4, 70 + i * 18, 312, MENU_SIZE, WHITE);
    }

    private static void radioStatus(GuiGraphics g, CirSession.View v) {
        var r = v.radio();
        text(g, "状态查询:                  2/2", 11, 2, MENU_SIZE, MENU_TEXT);
        String[] keys = {"本机G网号", "车次功能号", "机车功能号", "牵引任务", "运行区段", "注册状态"};
        String[] values = {
            show(r.number()), r.tfn(), r.efn(), r.role(), v.values().get(3), r.status()
        };
        for (int i = 0; i < keys.length; i++) {
            text(g, (i + 1) + "、 " + keys[i], 11, 22 + i * ROW_HEIGHT, MENU_SIZE, MENU_TEXT);
            fit(g, values[i], 143, 22 + i * ROW_HEIGHT, 169, MENU_SIZE, MENU_TEXT);
        }
        footer(g, "[←][→]翻页, [退出]返回");
    }

    private static void signals(GuiGraphics g, CirSession.View v) {
        text(g, "状态查询:", 11, 2, MENU_SIZE, MENU_TEXT);
        String[] names = {
            "GSM-R语音接收电平:",
            "GSM-R数据接收电平:",
            "主机系统时间:",
            "记录单元时间:",
            "当前GRIS IP:",
            "本机IP:",
            "列尾IP:",
            "卫星定位单元:",
            "卫星定位信息:",
            "电池状态:"
        };
        for (int i = 0; i < names.length; i++) {
            text(g, (i + 1) + "、 " + names[i], 11, 22 + i * ROW_HEIGHT, MENU_SIZE, MENU_TEXT);
            text(
                    g,
                    switch (i) {
                        case 0 -> "-- dBm";
                        case 1 -> v.radio().online() ? "已入网" : "无覆盖";
                        case 2, 3 -> time();
                        default -> "--";
                    },
                    i < 2 ? 151 : 152,
                    22 + i * ROW_HEIGHT,
                    MENU_SIZE,
                    MENU_TEXT);
            if (i < 2) {
                int x = 211, y = 17 + i * ROW_HEIGHT;
                line(g, x, y, x + 16, y, HINT_TEXT);
                line(g, x, y, x + 8, y + 8, HINT_TEXT);
                line(g, x + 16, y, x + 8, y + 8, HINT_TEXT);
                line(g, x + 8, y, x + 8, y + 17, HINT_TEXT);
                // No received strength: leave the bars unlit rather than claiming a signal.
                for (int bar = 0; bar < 7; bar++)
                    fill(g, x + 18 + bar * 4, y + 16 - bar * 2, 2, 2 + bar * 2, 0xff555555);
            }
        }
        text(g, "1/2", 248, 2, MENU_SIZE, MENU_TEXT);
        footer(g, "[←][→]翻页, [退出]返回");
    }

    private static int listTop(CirSession.Page page) {
        return page == CirSession.Page.SETTINGS
                        || page == CirSession.Page.QUERY
                        || page == CirSession.Page.DEPOT
                ? 0
                : 18;
    }

    private static int listStep(CirSession.Page page) {
        return ROW_HEIGHT;
    }

    private static void footer(GuiGraphics g, String value) {
        // Constant size, also for long paging hints; no per-string auto-fitting.
        fill(g, 0, 222, 320, 18, BLACK);
        float x = Math.max(2, (320 - textWidth(value, FOOTER_SIZE)) / 2);
        text(g, value, x, 226, FOOTER_SIZE, HINT_TEXT);
    }

    private static void list(GuiGraphics g, CirSession.View v, CirSession.Page page, int focus) {
        var entries = CirSession.entries(page);
        int top = listTop(page);
        int bodyHeight =
                v.page() == CirSession.Page.LOCOMOTIVE || v.page() == CirSession.Page.FORWARD_NUMBER
                        ? 202
                        : page == CirSession.Page.SETTINGS ? 200 : 222;
        fill(g, 0, 0, 320, 240, BLACK);
        fill(g, 0, 0, 320, bodyHeight, LCD);
        String title =
                switch (page) {
                    case MAINTENANCE, MAINTENANCE_2, MAINTENANCE_3 -> "维护界面:";
                    case BUREAUS -> "线路选择:";
                    case TRACTION -> "请选择机车牵引任务状态:";
                    case FUNCTIONS -> "功能状态配置";
                    case END_NUMBER -> "请选择机车端号:";
                    default -> "";
                };
        if (!title.isEmpty()) text(g, title, 11, 2, MENU_SIZE, MENU_TEXT);
        if (CirSession.isMaintenance(page))
            text(g, (CirSession.maintenanceIndex(page) + 1) + "/3", 223, 2, MENU_SIZE, MENU_TEXT);
        for (int i = 0; i < entries.size(); i++) {
            int y = top + i * ROW_HEIGHT;
            if (y + ROW_HEIGHT > bodyHeight) break;
            boolean active = i == focus;
            if (active) fill(g, 0, y, 320, ROW_HEIGHT, SELECTED);
            int color = active ? WHITE : MENU_TEXT;
            String entry = entries.get(i);
            if (page == CirSession.Page.SETTINGS && i == 0 && !v.values().get(1).isEmpty())
                entry = "车次功能号注销";
            text(g, (i + 1) % 10 + "、 " + entry, 11, y + 2, MENU_SIZE, color);
            if (page == CirSession.Page.MAINTENANCE)
                text(
                        g,
                        i == 0 ? show(v.values().get(2)) : "--",
                        i == 0 ? 95 : 123,
                        y + 2,
                        MENU_SIZE,
                        color);
            if (page == CirSession.Page.MAINTENANCE_2 && (i < 3 || i == 4 || i == 9))
                text(g, "--", i < 2 ? 112 : 175, y + 2, MENU_SIZE, color);
            if (page == CirSession.Page.FUNCTIONS) text(g, "--", 181, y + 2, MENU_SIZE, color);
        }
        int adjust = (v.flags() >> 1) - 1;
        if (page == CirSession.Page.SETTINGS && adjust >= 0) {
            int count = adjust == 3 ? 8 : 4;
            int value = Integer.parseInt(v.values().get(adjust == 3 ? 4 : adjust == 4 ? 5 : 6));
            int y = top + adjust * ROW_HEIGHT;
            // Figure 3.19/3.20/3.29: black device symbol and hollow rising level bars.
            if (adjust == 8) {
                fill(g, 205, y + 4, 14, 10, BLACK);
                fill(g, 211, y + 14, 2, 3, BLACK);
                fill(g, 207, y + 17, 10, 1, BLACK);
            } else if (adjust == 4) {
                fill(g, 207, y + 3, 4, 14, BLACK);
                fill(g, 210, y + 3, 4, 4, BLACK);
                fill(g, 210, y + 13, 4, 4, BLACK);
            } else {
                border(g, 204, y + 7, 4, 6, BLACK);
                line(g, 208, y + 7, 213, y + 3, BLACK);
                line(g, 213, y + 3, 213, y + 17, BLACK);
                line(g, 213, y + 17, 208, y + 13, BLACK);
            }
            for (int i = 0; i < count; i++) {
                int x = 222 + i * 5, h = 3 + i * 2;
                fill(g, x, y + 18 - h, 4, h, i <= value ? 0xffff6600 : WHITE);
                border(g, x, y + 18 - h, 4, h, BLACK);
            }
        }
        // Embedded menus let the input/result page draw its own footer. Painting a black
        // rectangle over text is insufficient because MC batches text above the fills.
        if (v.page() != page) return;
        if (page == CirSession.Page.END_NUMBER)
            text(g, "当前机车端号:" + v.values().get(15), 46, 204, MENU_SIZE, HINT_TEXT);
        if (page == CirSession.Page.SETTINGS && adjust >= 0)
            footer(g, adjust == 8 ? "[←] [→]进行亮度调节, [退出]返回" : "[←] [→]进行音量调节, [退出]返回");
        else if (CirSession.isMaintenance(page))
            footer(
                    g,
                    "[←][→]翻页("
                            + (CirSession.maintenanceIndex(page) + 1)
                            + "/3),[↑][↓]选行,[确认]确认,[退出]返回");
        else footer(g, "[↑][↓]选行, [确认]确认, [退出]返回");
    }

    private static void keySkin(GuiGraphics g, Key k) {
        var texture =
                net.minecraft.resources.ResourceLocation.parse(
                        "kuayue:textures/gui/lkj2000/devices.png");
        int u = k.danger ? 128 : k.dark ? 144 : 136, v = k.dark ? 128 : 136;
        int[] src = {0, 3, 5, 8};
        float[] dst = {0, 2.25f, 15.75f, 18};
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 3; col++) {
                g.pose().pushPose();
                g.pose().translate(k.x + dst[col], k.y + dst[row], 0);
                g.pose().scale(dst[col + 1] - dst[col], dst[row + 1] - dst[row], 1);
                g.blit(
                        texture,
                        0,
                        0,
                        1,
                        1,
                        u + src[col],
                        v + src[row],
                        src[col + 1] - src[col],
                        src[row + 1] - src[row],
                        256,
                        256);
                g.pose().popPose();
            }
    }

    public static void click(
            float x, float y, CirSession.View v, BiConsumer<String, Integer> send) {
        x /= SCALE;
        y /= SCALE;
        for (var k : KEYS)
            if (inside(x, y, k.x, k.y, 18, 18) && !k.action.isEmpty()) {
                send.accept("cir_" + k.action, 0);
                return;
            }
        if (!inside(x, y, 1, 35, 200, 150)) return;
        if (!v.message().isEmpty()) {
            send.accept("cir_confirm", 0);
            return;
        }
        float lx = (x - 1) * 320 / 200, ly = (y - 35) * 240 / 150;
        if (v.page() == CirSession.Page.DEPOT_ADDRESS && ly >= 145 && ly < 166 && lx >= 140) {
            int col = (int) (lx - 140) / 44;
            if (col < 4) send.accept("cir_focus", col);
            return;
        }
        var entries = CirSession.entries(v.page());
        if (!entries.isEmpty()) {
            int top = listTop(v.page()), index = (int) ((ly - top) / listStep(v.page()));
            if (ly >= top && index >= 0 && index < entries.size()) {
                send.accept("cir_choose", index);
            }
        } else if (v.page() == CirSession.Page.LINES && ly >= 18 && ly < 18 + 9 * ROW_HEIGHT) {
            int row = (int) ((ly - 18) / ROW_HEIGHT);
            if (row < v.radio().channels().size())
                send.accept("cir_tune", v.radio().start() + row);
        } else if (v.page() == CirSession.Page.RECORDS && ly >= 24 && ly < 213) {
            var box = v.radio().inbox();
            int index = (int) ((ly - 24) / 21);
            if (index < box.rows().size()) send.accept("cir_record", box.start() + index);
        }
    }
}
