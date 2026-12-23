package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.*;
import cn.kycraft.kuayue.driving.card.IckglNotice;

import net.minecraft.client.gui.GuiGraphics;

import java.util.function.BiConsumer;

/** Classic LKJ figures 2.34–2.40. The two sequence columns have different origins. */
final class LkjNoticeLayout {
    private static final int YELLOW = 0xfffcfc54;
    private static final int TIP_BLUE = 0xff000070;

    private static String range(IckglNotice n, String separator) {
        return n.start().display() + separator + n.end().display();
    }

    static void tips(GuiGraphics g, LkjNoticePanel.Screen screen, LkjSettings settings) {
        if (screen.tips().isEmpty()) return;
        int y = 80;
        for (int i = 0; i < screen.tips().size(); i++) {
            var row = screen.tips().get(i);
            var n = row.notice();
            fill(g, 528, y, 218, 50, TIP_BLUE);
            border(g, 528, y, 218, 50, WHITE);
            text(g, (i + 1) + ">", 537, y + 4, 19, WHITE);
            if (n.kind() == IckglNotice.Kind.LIMIT) {
                var speed =
                        settings.get(LkjSettings.Field.CATEGORY).equals("1")
                                ? n.freightSpeed()
                                : n.passengerSpeed();
                centered(g, "" + speed, 568, y + 4, 36, 19, 0xfffc0000);
                fit(g, "Km/h", 608, y + 4, 46, 19, WHITE);
                centered(g, "" + row.distance(), 659, y + 4, 54, 19, YELLOW);
                text(g, "m", 719, y + 4, 18, WHITE);
            } else
                fit(g, n.text().isEmpty() ? n.kind().label : n.text(), 566, y + 4, 172, 19, YELLOW);
            fit(g, range(n, " - "), 566, y + 26, 174, 19, WHITE);
            y += 50;
        }
        y += 2;
        fill(g, 528, y, 218, 27, TIP_BLUE);
        border(g, 528, y, 218, 27, WHITE);
        fit(g, "揭示解锁：转储＋序号", 533, y + 4, 207, 19, YELLOW);
    }

    static void rows(GuiGraphics g, LkjNoticePanel.Screen screen, int[] x) {
        if (screen.details()) {
            String[] labels = {"序号", "命令号", "行别", "揭示类型及内容", "正反向", "取消命令号", "客限", "货限"};
            for (int i = 0; i < 8; i++) {
                bevel(g, x[i], 31, x[i + 1] - x[i], 27, false);
                fill(g, x[i] + 2, 33, x[i + 1] - x[i] - 4, 23, GRAY);
                centered(g, labels[i], x[i] + 3, 34, x[i + 1] - x[i] - 6, 20, BLACK);
            }
        }
        for (int i = 0; i < screen.rows().size(); i++) {
            var row = screen.rows().get(i);
            var n = row.notice();
            var c = n.cells();
            int y = 60 + i * 22;
            boolean selected = i == screen.selected(), released = !row.cancelled().isEmpty();
            int bg = selected ? BLUE : released ? SELECT : row.passed() ? 0xff00a800 : WHITE;
            int fg = selected ? WHITE : released ? YELLOW : BLACK;
            fill(g, 3, y, 788, 21, bg);
            String[] values = {
                "" + row.number(),
                row.name(),
                n.direction() == IckglNotice.Direction.BOTH ? "上下" : c.get(2),
                range(n, "~"),
                c.get(12).substring(3) + "~" + c.get(14).substring(3),
                c.get(13) + "~" + c.get(15),
                n.kind() == IckglNotice.Kind.LIMIT ? c.get(16) : "",
                n.kind() == IckglNotice.Kind.LIMIT ? c.get(17) : ""
            };
            if (n.kind() != IckglNotice.Kind.LIMIT)
                values[3] = n.text().isEmpty() ? n.kind().label : n.text();
            if (screen.details()) {
                values[1] = "" + n.command();
                values[3] = n.kind().label + " " + n.text();
                values[4] = c.get(18);
                values[5] = row.cancelled();
            }
            for (int col = 0; col < 8; col++) {
                if (col == 0 || col >= 6)
                    centered(g, values[col], x[col] + 2, y + 1, x[col + 1] - x[col] - 4, 18, fg);
                else fit(g, values[col], x[col] + 3, y + 1, x[col + 1] - x[col] - 6, 18, fg);
            }
        }
    }

    static void dialog(GuiGraphics g, LkjDisplayData.View cab) {
        var v = cab.panels().notices();
        if (v.mode() == LkjNoticePanel.Mode.NONE) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 8);
        switch (v.mode()) {
            case CHOOSE -> {
                window(g, "揭示解锁", 274, 126, 215, 76);
                LkjDisplay.circle(g, 312, 174, 13, 0xffff0054);
                text(g, "!", 309, 163, 20, BLACK);
                fit(g, "按揭示序号1-" + v.tips().size(), 339, 165, 144, 19, 0xff005400);
            }
            case ORDER -> {
                var chosen =
                        v.rows().isEmpty()
                                ? v.tips().stream().skip(Math.max(0, v.serial() - 1)).findFirst()
                                : v.rows().stream()
                                        .filter(r -> r.number() == v.serial())
                                        .findFirst();
                String title =
                        chosen.map(
                                        l ->
                                                l.notice().kind() == IckglNotice.Kind.LIMIT
                                                        ? "取消临时慢行"
                                                        : "取消" + l.notice().kind().label)
                                .orElse("取消运行揭示");
                window(g, title, 262, 200, 264, 193);
                text(g, "前发调度命令：", 274, 238, 19, BLACK);
                fit(g, "" + v.order(), 422, 238, 92, 20, BLUE);
                text(g, "揭示序号：", 274, 272, 19, BLACK);
                text(g, "" + v.serial(), 422, 272, 20, BLUE);
                fill(g, 274, 302, 238, 2, WHITE);
                text(g, "取消调度命令：", 274, 314, 19, BLACK);
                input(g, v.input(), 419, 311, 89, 29, v.field() == 0);
                button(g, "取消", 376, 354, 51, 30, v.field() == 1);
                button(g, "确定", 451, 354, 51, 30, v.field() == 2);
            }
            case FILTER -> {
                window(g, "揭示筛选", 245, 172, 310, 218);
                String[] choices = {"全部揭示", "临时限速", "提示类揭示", "乘降所揭示"};
                for (int i = 0; i < 4; i++)
                    button(g, i + " " + choices[i], 284, 214 + i * 40, 232, 30, i == v.field());
            }
            case SENDING -> {
                int y = 264;
                fill(g, 266, y, 246, 134, WHITE);
                fill(g, 266, y, 241, 129, BLUE);
                centered(g, "正在发送揭示", 266, y + 20, 241, 21, WHITE);
                centered(g, "请稍候…", 266, y + 48, 241, 21, WHITE);
                fill(g, 324, y + 81, 123, 21, WHITE);
                fill(g, 324, y + 81, 123 * v.progress() / 12, 21, 0xff00a800);
            }
            case COUNT, CHECK -> {
                int y = 264;
                window(g, "提示", 260, y, 280, 135);
                centered(
                        g,
                        v.mode() == LkjNoticePanel.Mode.COUNT ? "共 " + v.count() + " 条揭示" : "请查询揭示",
                        272,
                        y + 46,
                        256,
                        22,
                        BLACK);
                button(g, "确定", 365, y + 91, 70, 29, true);
            }
            default -> {}
        }
        g.pose().popPose();
    }

    static boolean click(
            float x, float y, LkjNoticePanel.Screen screen, BiConsumer<String, Integer> send) {
        switch (screen.mode()) {
            case ORDER -> {
                if (inside(x, y, 419, 311, 89, 29)) send.accept("panel_focus", 0);
                if (inside(x, y, 376, 354, 51, 30)) send.accept("cancel", 0);
                if (inside(x, y, 451, 354, 51, 30)) send.accept("panel_focus", 3);
            }
            case COUNT, CHECK -> send.accept("confirm", 0);
            case FILTER -> {
                for (int i = 0; i < 4; i++)
                    if (inside(x, y, 284, 214 + i * 40, 232, 30)) send.accept("" + i, 0);
            }
            case CHOOSE -> {
                for (int i = 0; i < screen.tips().size(); i++)
                    if (inside(x, y, 528, 80 + i * 50, 218, 50)) send.accept("" + (i + 1), 0);
            }
            case NONE -> {
                return false;
            }
            default -> {}
        }
        return true;
    }
}
