package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.*;

import net.minecraft.client.gui.GuiGraphics;

import java.util.function.BiConsumer;

/** TYX-II V1.2 figures 18–36, drawn at the manual's 800 × 600 coordinate space. */
final class LkjPanelLayout {
    private static final String[] CLOCK = {"年", "月", "日", "时", "分", "秒"};

    static void drawNative(GuiGraphics g, LkjDisplayData.View cab) {
        var v = cab.panels();
        if (v.page() == LkjPanels.Page.NONE && v.notices().mode() == LkjNoticePanel.Mode.NONE)
            return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 10);
        switch (v.page()) {
            case CURRENT_NOTICE, NOTICES -> notices(g, v);
            case CONDITIONS -> conditions(g);
            case STATUS -> status(g);
            case MAINTENANCE, MAINTENANCE_QUERY -> maintenance(g, v);
            case SETTINGS_QUERY -> {} // Original parameter form is reused by CabLayout.
            case TESTS, NEEDLE, MILEAGE -> {
                conditions(g);
                window(g, "库内测试", 187, 188, 350, 240);
                text(g, "请选择试验项目：", 203, 218, 20, BLUE);
                for (int i = 0; i < 10; i++)
                    button(
                            g,
                            LkjPanels.TEST_LABELS[i],
                            202 + i % 2 * 164,
                            248 + i / 2 * 31,
                            143,
                            28,
                            v.focus() == i);
                fill(g, 204, 312, 139, 24, GRAY);
                fit(g, LkjPanels.TEST_LABELS[4], 206, 314, 135, 20, SHADOW);
                if (v.page() != LkjPanels.Page.TESTS) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 5);
                    window(g, "注意", 250, 238, 276, 128);
                    fill(g, 270, 280, 22, 22, SELECT);
                    text(g, "!", 277, 279, 22, 0xfffcfc54);
                    text(
                            g,
                            v.page() == LkjPanels.Page.NEEDLE ? "双针表输出试验" : "里程计试验",
                            303,
                            283,
                            22,
                            0xfffc54fc);
                    button(g, "退出", 333, 322, 49, 32, true);
                    button(g, "启停", 394, 322, 49, 32, false);
                    g.pose().popPose();
                }
            }
            case KEYBOARD -> keyboard(g, v);
            case FILES, CARD_FILES -> files(g, v, false);
            case SYSTEM_FILES -> files(g, v, true);
            case SYSTEM_PASSWORD, MAINTENANCE_PASSWORD -> password(g, v);
            case CLOCK -> clock(g, v);
            case ROUTE -> route(g, v);
            case MESSAGE -> {}
            default -> {}
        }
        LkjNoticeLayout.dialog(g, cab);
        if (!v.message().isEmpty()) alarm(g, v.message());
        g.pose().popPose();
    }

    private static void notices(GuiGraphics g, LkjPanels.View v) {
        window(g, v.page() == LkjPanels.Page.NOTICES ? "全部揭示查询" : "当前揭示查询", 0, 0, 800, 600);
        text(g, "共有揭示[", 376, 4, 22, WHITE);
        fill(g, 469, 3, 69, 23, 0xff00a800);
        text(g, "" + v.notices().count(), 484, 4, 22, WHITE);
        text(g, "]条", 539, 4, 22, WHITE);
        String[] labels = {"序号", "工务线路名", "行别", "位置", "起止日期", "起止时间", "客限", "货限"};
        int[] xs = {4, 51, 176, 225, 458, 574, 688, 741, 795};
        fill(g, 2, 59, 790, 440, WHITE);
        for (int i = 0; i < 8; i++) {
            bevel(g, xs[i], 31, xs[i + 1] - xs[i], 27, false);
            centered(g, labels[i], xs[i] + 3, 34, xs[i + 1] - xs[i] - 6, 20, BLACK);
        }
        for (int y = 59; y <= 499; y += 22) fill(g, 2, y, 790, 1, SHADOW);
        LkjNoticeLayout.rows(g, v.notices(), xs);
        scroll(g, 2, 512, 790);
        String[] actions = {"6 下页", "5 上页", "4 筛选", "3 解锁", "2 切换", "1 选择", "0 返回"};
        for (int i = 0; i < 7; i++)
            button(
                    g,
                    actions[i],
                    105 + i * 92,
                    538,
                    86,
                    29,
                    v.notices().mode() == LkjNoticePanel.Mode.NONE
                            && i == 6 - v.notices().button());
        fill(g, 50, 574, 110, 21, WHITE);
        text(g, "正常揭示", 57, 575, 20, BLACK);
        fill(g, 162, 574, 110, 21, SELECT);
        text(g, "已解除揭示", 166, 575, 20, 0xfffcfc54);
        fill(g, 300, 574, 110, 21, 0xff00a800);
        text(g, "已通过揭示", 304, 575, 20, BLACK);
    }

    private static void scroll(GuiGraphics g, int x, int y, int w) {
        fill(g, x, y, w, 21, GRAY);
        bevel(g, x, y, w, 21, true);
        bevel(g, x, y, 14, 21, false);
        bevel(g, x + w - 14, y, 14, 21, false);
        bevel(g, x + 14, y, 63, 21, false);
        for (int i = 0; i < 7; i++) {
            fill(g, x + 3 + i, y + 10 - i, 1, 1 + 2 * i, BLUE);
            fill(g, x + w - 4 - i, y + 10 - i, 1, 1 + 2 * i, BLUE);
        }
    }

    private static void conditions(GuiGraphics g) {
        int x = 560, y = 81;
        fill(g, x, y, 188, 200, BLUE);
        border(g, x, y, 188, 200, WHITE);
        String[] names = {"柴油机转速", "列车管压力", "制动缸压力", "均衡风缸1", "均衡风缸2"};
        for (int i = 0; i < 5; i++) {
            text(g, names[i], x + 3, y + 3 + i * 24, 20, WHITE);
            text(g, "--", x + 150, y + 3 + i * 24, 20, WHITE);
        }
        text(g, "工况", x + 3, y + 123, 20, WHITE);
        for (int i = 0; i < 3; i++) {
            fill(g, x + 44 + i * 47, y + 123, 46, 24, GRAY);
            border(g, x + 44 + i * 47, y + 123, 46, 24, WHITE);
            fit(g, new String[] {"方向", "非零", "牵引"}[i], x + 45 + i * 47, y + 125, 44, 20, SHADOW);
        }
        text(g, "过机校正", x + 3, y + 150, 20, WHITE);
        border(g, x + 91, y + 149, 45, 24, WHITE);
        border(g, x + 136, y + 149, 46, 24, WHITE);
        text(g, "通道速度", x + 3, y + 176, 20, WHITE);
        for (int i = 0; i < 3; i++)
            centered(g, "--", x + 93 + i * 30, y + 176, 29, 17, WHITE);
    }

    private static void maintenance(GuiGraphics g, LkjPanels.View v) {
        boolean edit = v.page() == LkjPanels.Page.MAINTENANCE;
        group(g, edit ? "检修参数设定" : "检修参数查询", 112, 112, 576, 377);
        for (int i = 0; i < 12; i++) {
            int x = i < 6 ? 150 : 381, y = 174 + i % 6 * 30, ix = i < 6 ? 233 : 483;
            fit(g, LkjPanels.MAINTENANCE_LABELS[i], x, y + 2, ix - x - 3, 20, BLACK);
            input(g, value(v, i), ix, y, i == 3 ? 73 : 94, 26, edit && v.focus() == i);
            if (i == 3) LkjDisplay.arrow(g, ix + 73, y, 21, 26);
        }
        fit(g, "0自动 1手动", 150, 359, 112, 19, BLACK);
        input(g, value(v, 12), 265, 355, 42, 26, edit && v.focus() == 12);
        fit(g, v.values().getLast(), 381, 359, 250, 19, BLACK);
        fit(g, "加速度", 150, 387, 80, 19, BLACK);
        fit(g, "制动减速度", 381, 387, 100, 19, BLACK);
        input(g, value(v, 13), 233, 383, 94, 26, edit && v.focus() == 13);
        input(g, value(v, 14), 483, 383, 94, 26, edit && v.focus() == 14);
        fit(g, "过节校正(m)", 150, 414, 81, 19, BLACK);
        fit(g, "手动校正(m)", 381, 414, 100, 19, BLACK);
        input(g, windowValue(v, 16, LkjConfig.automaticWindowMeters()), 233, 410, 94, 26, edit && v.focus() == 16);
        input(g, windowValue(v, 17, LkjConfig.manualWindowMeters()), 483, 410, 94, 26, edit && v.focus() == 17);
        fit(g, "单位 0.01 m/s²", 150, 441, 155, 19, BLACK);
        fit(g, "最少相同路数", 310, 441, 120, 19, BLACK);
        input(g, value(v, 15), 433, 438, 85, 26, edit && v.focus() == 15);
        if (edit) {
            button(g, "取消", 530, 438, 62, 26, false);
            button(g, "确定", 605, 438, 62, 26, true);
        }
    }

    private static void clock(GuiGraphics g, LkjPanels.View v) {
        group(g, "日期时间设定", 75, 112, 650, 402);
        int[] xs = {85, 272, 516};
        for (int i = 0; i < 6; i++) {
            int x = xs[i % 3], y = 175 + i / 3 * 30;
            input(g, value(v, i), x, y, 100, 26, v.focus() == i);
            text(g, CLOCK[i], x + 102, y + 3, 20, BLACK);
        }
        button(g, "取消", 361, 434, 62, 26, false);
        button(g, "确定", 429, 434, 62, 26, true);
    }

    private static void password(GuiGraphics g, LkjPanels.View v) {
        window(
                g,
                v.page() == LkjPanels.Page.SYSTEM_PASSWORD ? "系统维护" : "检修参数设定",
                276,
                238,
                248,
                125);
        text(g, "请输入密码:", 300, 265, 20, BLACK);
        input(g, "*".repeat(v.values().getFirst().length()), 376, 291, 57, 25, true);
        button(g, "确认", 377, 322, 56, 31, true);
    }

    private static void route(GuiGraphics g, LkjPanels.View v) {
        boolean combined = v.flags() == 3;
        window(
                g,
                "输入进路号",
                275,
                220,
                v.flags() == 1 ? 247 : 251,
                combined ? 186 : v.flags() == 1 ? 153 : 156);
        for (int i = 0; i < v.values().size(); i++) {
            boolean siding = combined ? i == 0 : v.flags() == 1;
            int x = combined ? 415 : 350, y = combined ? 248 + i * 55 : 277;
            text(
                    g,
                    siding ? "请输入侧线号:" : "请输入支线号:",
                    combined ? 280 : 311,
                    combined ? 266 + i * 55 : 247,
                    20,
                    siding ? BLUE : SELECT);
            int width = combined ? 90 : 105;
            fill(g, x, y, width, 52, INPUT);
            bevel(g, x, y, width, 52, true);
            String shown = v.values().get(i).isEmpty() ? "0" : v.values().get(i);
            float size = 48 * Math.min(1, (width - 6) / Math.max(1, textWidth(shown, 48)));
            if (v.focus() == i)
                fill(g, x + 3, y + 2, (int) Math.ceil(textWidth(shown, size)), 48, BLACK);
            text(g, shown, x + 3, y + 3, size, siding ? 0xff00a800 : 0xfffc0000);
        }
        button(g, "确定", 370, combined ? 368 : 336, 66, 28, false);
    }

    private static void files(GuiGraphics g, LkjPanels.View v, boolean system) {
        fill(g, 0, 0, 800, 600, GRAY);
        bevel(g, 0, 0, 800, 600, false);
        fill(g, 2, 2, 796, 26, BLUE);
        text(
                g,
                system
                        ? "系统文件维护－" + (v.flags() == 0 ? "程序上传" : "程序下载")
                        : "文件转储－" + (v.page() == LkjPanels.Page.FILES ? "主机文件" : "卡上文件"),
                6,
                4,
                22,
                WHITE);
        if (system) text(g, "剩余存储空间：--", 540, 5, 19, WHITE);
        int left = system ? 98 : 5,
                split = system ? 448 : 402,
                w = system ? 345 : 393,
                h = system ? 520 : 462;
        for (int col = 0; col < 2; col++) {
            int x = col == 0 ? left : split;
            fill(g, x, 30, w, h, WHITE);
            border(g, x, 30, w, h, BLACK);
            fill(g, x, 32, w, 25, GRAY);
            String[] labels =
                    system
                            ? new String[] {"文件", "大小", "日期"}
                            : new String[] {"文件", "车次", "司机", "大小", "生成时间"};
            int[] offsets =
                    system ? new int[] {0, 145, 222, 345} : new int[] {0, 43, 118, 195, 276, 393};
            for (int i = 0; i < labels.length; i++) {
                centered(
                        g,
                        labels[i],
                        x + offsets[i] + 3,
                        35,
                        offsets[i + 1] - offsets[i] - 6,
                        20,
                        BLACK);
                fill(g, x + offsets[i], 32, 2, 25, WHITE);
            }
            for (int y = 57; y < 30 + h; y += 22) fill(g, x, y, w, 2, 0xffaaaaaa);
        }
        int scrollY = system ? 552 : 496;
        scroll(g, left, scrollY, w);
        scroll(g, split, scrollY, w);
        if (system) {
            String[] a = {"程序上传", "程序下载", "选择文件", "全部选择", "撤销选择", "删除文件", "开始转储", "返回"};
            int[] ys = {90, 120, 212, 244, 276, 308, 340, 536};
            for (int i = 0; i < a.length; i++)
                button(g, a[i], 6, ys[i], 87, 27, i == (v.flags() == 0 ? 0 : 1));
        } else {
            String[] a = {"1选择文件", "2选择未转", "3全部选择", "4撤销选择", "6开始转储", "7无线转储", "8卡上文件", "0返回"};
            for (int i = 0; i < 8; i++)
                button(g, a[i], 202 + i % 4 * 112, 531 + i / 4 * 34, 100, 28, i == 0);
        }
    }

    private static void status(GuiGraphics g) {
        window(g, "系统信息查询", 43, 80, 707, 500);
        border(g, 49, 128, 692, 243, SHADOW);
        border(g, 50, 129, 692, 243, WHITE);
        fill(g, 62, 113, 84, 25, GRAY);
        text(g, "系统状态", 65, 115, 20, BLACK);
        String[] names = {"黑匣子", "显示器状态", "警惕按钮", "地面数据", "监控软件", "双紧急制动", "监控版本", "数据版本", "彩显版本"};
        for (int i = 0; i < names.length; i++) {
            text(g, names[i], 50, 143 + i * 25, 20, BLACK);
            fill(g, 162, 140 + i * 25, i < 6 ? 50 : 103, 23, 0xffc0c0c0);
            text(g, "--", 166, 143 + i * 25, 19, BLACK);
        }
        String[] boards = {
            "电源", "数字量输入", "数字量输出", "扩展通信", "模拟量输入输出", "通信", "地面信息处理", "监控主机", "监控主机", "地面信息处理",
            "通信", "模拟量输入输出", "扩展通信", "数字量输出", "数字量输入", "电源"
        };
        bevel(g, 282, 137, 423, 231, false);
        border(g, 285, 140, 417, 225, 0xff00a8a8);
        for (int i = 0; i < 16; i++) {
            int x = 290 + i * 25;
            fill(g, x, 147, 24, 211, 0xffcccccc);
            border(g, x, 147, 24, 211, WHITE);
            fill(g, x + 6, 151, 12, 9, BLUE);
            LkjDisplay.circle(g, x + 12, 174, 4, SHADOW);
            for (int c = 0; c < boards[i].length(); c++)
                text(g, "" + boards[i].charAt(c), x + 2, 182 + c * 20, 20, BLACK);
            text(g, i < 8 ? "A" : "B", x + 5, 326, 18, BLACK);
            fill(g, x + 6, 343, 12, 10, BLUE);
        }
        int[] xs = {49, 130, 269, 357, 448, 640}, ws = {79, 136, 86, 88, 157, 105};
        for (int i = 0; i < 6; i++) border(g, xs[i], 382, ws[i], i == 5 ? 105 : 192, BLACK);
        text(g, "管压", 54, 385, 20, BLACK);
        for (int i = 0; i < 4; i++) text(g, i + ": --", 54, 411 + i * 22, 18, BLACK);
        text(g, "速度", 54, 494, 20, BLACK);
        for (int i = 0; i < 3; i++) text(g, i + ": --", 54, 517 + i * 18, 17, BLACK);
        String[] analog = {"原边电压", "原边电流", "原边功率", "柴速", "加速度", "自检电压", "路局代号", "分局代号", "线路代号"};
        for (int i = 0; i < analog.length; i++) {
            text(g, analog[i], 134, 385 + i * 20, 19, BLACK);
            text(g, "--", 241, 385 + i * 20, 17, BLACK);
        }
        text(g, "模入自检", 271, 385, 19, BLACK);
        text(g, "通道状态", 359, 385, 19, BLACK);
        String[] channels = {"功率A", "柴速A", "速度2A", "速度1A", "速度0A", "里程计A", "最高表A", "实速表A"};
        for (int i = 0; i < 8; i++) {
            fill(g, 272, 408 + i * 20, 80, 18, 0xffcccccc);
            fit(
                    g,
                    new String[] {"加速度计", "原边电流", "原边电压", "自检电压", "备用压力", "均衡风缸", "调缸压力", "列车管压"}
                            [i],
                    273,
                    409 + i * 20,
                    79,
                    18,
                    BLACK);
            fit(g, channels[i], 360, 409 + i * 20, 81, 18, BLACK);
        }
        text(g, "主机自检", 450, 385, 19, BLACK);
        text(g, "A  B", 549, 385, 19, BLACK);
        String[] checks = {"程序ROM", "数据ROM", "RAM", "CPURAM", "同步通讯", "CAN通讯", "日历时钟"};
        for (int i = 0; i < checks.length; i++) {
            text(g, checks[i], 452, 409 + i * 22, 18, BLACK);
            for (int c = 0; c < 2; c++) {
                fill(g, 532 + c * 31, 405 + i * 22, 30, 20, 0xffcccccc);
                border(g, 532 + c * 31, 405 + i * 22, 30, 20, SHADOW);
            }
        }
        text(g, "扩展设备", 643, 385, 20, BLACK);
        text(g, "未接入", 650, 418, 20, BLACK);
        String[] buttons = {"1无线", "2版本", "0返回", "3标识"};
        for (int i = 0; i < 4; i++)
            button(g, buttons[i], 618 + i % 2 * 65, 508 + i / 2 * 33, 62, 27, i == 2);
    }

    private static void keyboard(GuiGraphics g, LkjPanels.View v) {
        fill(g, 0, 0, 800, 600, GRAY);
        fill(g, 41, 30, 726, 489, BLACK);
        fill(g, 3, 2, 794, 27, BLUE);
        text(g, "键盘检测", 6, 4, 22, WHITE);
        text(g, "键盘检测注意事项：", 45, 34, 21, WHITE);
        text(g, "1、按压确认键，终止或退出检测；", 77, 68, 21, WHITE);
        text(g, "2、所有按键均按压一次，才产生检测正常记录。", 77, 96, 21, WHITE);
        fill(g, 16, 526, 770, 69, BLACK);
        String[] labels = {
            "警惕", "解锁", "缓解", "向前", "调车", "车位", "进路", "定标", "向后", "开车", "校正", "出库", "巡检", "查询",
            "上键", "转储", "设定", "左键", "下键", "右键", "确认"
        };
        for (int i = 0; i < labels.length; i++) {
            int x, y, w = 64, h = 27;
            if (i == 0) {
                x = 24;
                y = 532;
                h = 58;
            } else if (i < 3) {
                x = 92;
                y = i == 1 ? 532 : 563;
            } else if (i < 13) {
                int n = i - 3;
                x = 160 + n % 5 * 68;
                y = 532 + n / 5 * 31;
            } else {
                int n = i - 13;
                x = 500 + n % 4 * 68;
                y = 532 + n / 4 * 31;
            }
            fill(g, x, y, w, h, i < 20 && (v.flags() & (1 << i)) != 0 ? 0xfffc5400 : 0xff00a800);
            border(g, x, y, w, h, WHITE);
            text(g, labels[i], x + 10, y + (h - 20) / 2, 20, WHITE);
        }
        for (int i = 0; i < 2; i++) {
            fill(g, 547, 454 + i * 30, 62, 29, SHADOW);
            border(g, 547, 454 + i * 30, 62, 29, WHITE);
            text(g, i == 0 ? "常开" : "常闭", 560, 458 + i * 30, 20, WHITE);
        }
        LkjDisplay.circle(g, 639, 482, 25, WHITE);
        LkjDisplay.circle(g, 639, 482, 24, SHADOW);
        text(g, "副台", 619, 473, 20, WHITE);
    }

    private static String value(LkjPanels.View v, int index) {
        return v.values().get(index).isEmpty() ? "--" : v.values().get(index);
    }

    private static String windowValue(LkjPanels.View v, int index, double serverDefault) {
        if (!v.values().get(index).isEmpty() || (v.page() == LkjPanels.Page.MAINTENANCE && v.focus() == index))
            return value(v, index);
        return java.math.BigDecimal.valueOf(serverDefault).stripTrailingZeros().toPlainString();
    }

    static void clickNative(
            float x, float y, LkjDisplayData.View cab, BiConsumer<String, Integer> send) {
        var v = cab.panels();
        if (!v.message().isEmpty()) {
            send.accept("confirm", 0);
            return;
        }
        if (LkjNoticeLayout.click(x, y, v.notices(), send)) return;
        switch (v.page()) {
            case MAINTENANCE, MAINTENANCE_QUERY -> {
                for (int i = 0; i < 12; i++)
                    if (inside(x, y, (i < 6 ? 233 : 483), 174 + i % 6 * 30, 94, 26)) {
                        send.accept("panel_focus", i);
                        return;
                    }
                if (v.page() == LkjPanels.Page.MAINTENANCE) {
                    if (inside(x, y, 265, 355, 42, 26)) send.accept("panel_focus", 12);
                    if (inside(x, y, 233, 383, 94, 26)) send.accept("panel_focus", 13);
                    if (inside(x, y, 483, 383, 94, 26)) send.accept("panel_focus", 14);
                    if (inside(x, y, 233, 410, 94, 26)) send.accept("panel_focus", 16);
                    if (inside(x, y, 483, 410, 94, 26)) send.accept("panel_focus", 17);
                    if (inside(x, y, 433, 438, 85, 26)) send.accept("panel_focus", 15);
                    if (inside(x, y, 530, 438, 62, 26)) send.accept("cancel", 0);
                    if (inside(x, y, 605, 438, 62, 26)) send.accept("confirm", 0);
                }
            }
            case CLOCK -> {
                for (int i = 0; i < 6; i++)
                    if (inside(x, y, new int[] {85, 272, 516}[i % 3], 175 + i / 3 * 30, 100, 26)) {
                        send.accept("panel_focus", i);
                        return;
                    }
                if (inside(x, y, 361, 434, 62, 26)) send.accept("cancel", 0);
                if (inside(x, y, 429, 434, 62, 26)) send.accept("confirm", 0);
            }
            case SYSTEM_PASSWORD, MAINTENANCE_PASSWORD -> {
                if (inside(x, y, 377, 322, 56, 31)) send.accept("confirm", 0);
            }
            case ROUTE -> {
                if (inside(x, y, 370, v.flags() == 3 ? 368 : 336, 66, 28))
                    send.accept("confirm", 0);
                else
                    for (int i = 0; i < v.values().size(); i++)
                        if (inside(
                                x,
                                y,
                                v.flags() == 3 ? 415 : 350,
                                v.flags() == 3 ? 248 + i * 55 : 277,
                                v.flags() == 3 ? 90 : 105,
                                52)) send.accept("panel_focus", i);
            }
            case TESTS -> {
                for (int i = 0; i < 10; i++)
                    if (inside(x, y, 202 + i % 2 * 164, 248 + i / 2 * 31, 143, 28))
                        send.accept("" + (i + 1) % 10, 0);
            }
            case NEEDLE, MILEAGE -> {
                if (inside(x, y, 333, 322, 49, 32)) send.accept("cancel", 0);
                if (inside(x, y, 394, 322, 49, 32)) send.accept("confirm", 0);
            }
            case CURRENT_NOTICE, NOTICES -> {
                if (inside(x, y, 2, 59, 790, 440)) send.accept("panel_focus", (int) (y - 59) / 22);
                for (int i = 0; i < 7; i++)
                    if (inside(x, y, 105 + i * 92, 538, 86, 29)) send.accept("" + (6 - i), 0);
            }
            case FILES, CARD_FILES -> {
                for (int i = 0; i < 8; i++)
                    if (inside(x, y, 202 + i % 4 * 112, 531 + i / 4 * 34, 100, 28))
                        send.accept(new String[] {"1", "2", "3", "4", "6", "7", "8", "0"}[i], 0);
            }
            case SYSTEM_FILES -> {
                int[] ys = {90, 120, 212, 244, 276, 308, 340, 536};
                for (int i = 0; i < 8; i++)
                    if (inside(x, y, 6, ys[i], 87, 27)) send.accept(i == 7 ? "0" : "" + (i + 1), 0);
            }
            case STATUS -> {
                for (int i = 0; i < 4; i++)
                    if (inside(x, y, 618 + i % 2 * 65, 508 + i / 2 * 33, 62, 27))
                        send.accept(new String[] {"1", "2", "0", "3"}[i], 0);
            }
            case KEYBOARD -> {} // Only the physical keys participate in the keyboard test.
            default -> send.accept("cancel", 0);
        }
    }
}
