package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.LkjMaintenance;

import net.minecraft.client.gui.GuiGraphics;

import java.time.Instant;
import cn.kycraft.kuayue.time.RailwayClock;
import java.time.format.DateTimeFormatter;
import java.util.function.BiConsumer;

/** Coordinates transcribed from the twelve approved 640 x 480 file-maintenance figures. */
final class LkjMaintenanceLayout {
    private static final float REFERENCE_SCALE = 800f / 640f;
    private static final int PAPER = 0xffffffff,
            CURSOR = 0xff00a8a8,
            RED = 0xffff5757,
            DARK = 0xff575757;
    private static final int[] BUTTON_Y = {72, 97, 172, 197, 222, 247, 272, 430};
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(RailwayClock.ZONE);

    static void draw(GuiGraphics g, LkjMaintenance.View v) {
        g.pose().pushPose();
        g.pose().scale(REFERENCE_SCALE, REFERENCE_SCALE, 1);
        try {
            background(g, v);
            if (v.transferVisible()) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 10);
                progress(g, v);
                g.pose().popPose();
            }
            if (!v.running() && !v.message().isEmpty()) {
                g.pose().pushPose();
                g.pose().translate(0, 0, 20);
                notice(g, v);
                g.pose().popPose();
            }
        } finally {
            g.pose().popPose();
        }
    }

    private static void background(GuiGraphics g, LkjMaintenance.View v) {
        fill(g, 0, 0, 640, 480, GRAY);
        rim(g, 1, 1, 638, 478, false);
        fill(g, 3, 3, 634, 19, BLUE);
        text(g, "系统文件维护", 10, 4, 16, PAPER);
        text(g, "DOS系统", 130, 4, 16, PAPER);
        text(g, "磁盘剩余空间:", 194, 4, 16, PAPER);
        text(g, "— KB", 310, 4, 16, PAPER);
        rim(g, 3, 24, 74, 433, true);
        control(g, "", 6, 26, 69, 21, false);
        String[] buttons = {
            "程序上传", "程序下载", "选择文件", "全部选择", "撤销选择", v.download() ? "擦除IC卡" : "删除文件", "开始转储", "返  回"
        };
        boolean showFocus = !v.choosingFiles() && !v.transferVisible() && v.message().isEmpty();
        for (int i = 0; i < buttons.length; i++)
            control(g, buttons[i], 6, BUTTON_Y[i], 69, 22, showFocus && v.focus() == i);
        pane(g, 79, 208, 263, 354);
        pane(g, 359, 488, 542, 634);
        int offset = Math.max(0, v.cursor() - 22);
        for (int index = offset; index < v.rows().size() && index < offset + 23; index++) {
            var row = v.rows().get(index);
            int y = 47 + (index - offset) * 17;
            boolean cursor = v.choosingFiles() && index == v.cursor();
            int color = cursor ? CURSOR : row.selected() ? BLUE : PAPER;
            int ink = cursor ? RED : row.selected() ? PAPER : BLACK;
            fill(g, 81, y, 273, 16, color);
            fit(g, row.name(), 88, y + 1, 117, 12, ink);
            String bytes = Integer.toString(row.size());
            text(g, bytes, 260 - textWidth(bytes, 12), y + 1, 12, ink);
            fit(g, DATE.format(Instant.ofEpochMilli(row.modified())), 265, y + 1, 88, 12, ink);
        }
        scrollbar(g);
        rim(g, 2, 458, 636, 20, true);
    }

    private static void pane(GuiGraphics g, int x, int sizeX, int dateX, int right) {
        fill(g, x, 25, right - x + 4, 416, PAPER);
        rim(g, x, 25, right - x + 4, 416, true);
        header(g, "文件", x + 2, 26, sizeX - x - 2);
        header(g, "大小", sizeX, 26, dateX - sizeX);
        header(g, "日期", dateX, 26, right - dateX);
        for (int row = 1; row <= 23; row++) fill(g, x + 2, 47 + row * 17, right - x - 2, 1, GRAY);
    }

    private static void header(GuiGraphics g, String label, int x, int y, int width) {
        control(g, "", x, y, width, 21, false);
        centered(g, label, x, y + 2, width, 16, BLACK);
    }

    private static void control(
            GuiGraphics g, String label, int x, int y, int width, int height, boolean focused) {
        fill(g, x, y, width, height, GRAY);
        fill(g, x, y, width, 2, PAPER);
        fill(g, x, y, 2, height, PAPER);
        fill(g, x + width - 2, y, 2, height, DARK);
        fill(g, x, y + height - 2, width, 2, DARK);
        if (focused) fill(g, x + 3, y + 2, width - 6, height - 5, 0xffa80000);
        centered(g, label, x + 2, y + (height - 16) / 2, width - 4, 16, focused ? CURSOR : BLACK);
    }

    private static void rim(GuiGraphics g, int x, int y, int width, int height, boolean inset) {
        int light = inset ? DARK : PAPER, dark = inset ? PAPER : DARK;
        fill(g, x, y, width, 2, light);
        fill(g, x, y, 2, height, light);
        fill(g, x + width - 2, y, 2, height, dark);
        fill(g, x, y + height - 2, width, 2, dark);
    }

    private static void dialogEdges(
            GuiGraphics g, int x, int y, int width, int height, int light, int dark) {
        fill(g, x, y, width - 1, 1, light);
        fill(g, x, y + 1, width - 2, 1, light);
        fill(g, x, y + 1, 1, height - 2, light);
        fill(g, x + 1, y + 2, 1, height - 4, light);
        fill(g, x + width - 1, y, 1, height, dark);
        fill(g, x + width - 2, y + 1, 1, height - 1, dark);
        fill(g, x, y + height - 1, width, 1, dark);
        fill(g, x + 1, y + height - 2, width - 1, 1, dark);
    }

    private static void dialogControl(
            GuiGraphics g, String label, int x, int y, int width, int height, boolean focused) {
        int light = focused ? RED : PAPER, dark = focused ? CURSOR : BLACK;
        fill(g, x, y, width, height, focused ? 0xffa80000 : GRAY);
        dialogEdges(g, x, y, width, height, light, dark);
        centered(g, label, x + 2, y + (height - 16) / 2, width - 4, 16, dark);
    }

    private static void attentionIcon(GuiGraphics g, int cx, int cy, int color) {
        // The approved figures share this 21-pixel circular pictogram; it is not body text.
        int[] spans = {
            7, 11, 13, 15, 17, 19, 19, 21, 21, 21, 21, 21, 21, 21, 19, 19, 17, 15, 13, 11, 7
        };
        for (int row = 0; row < spans.length; row++)
            fill(g, cx - spans[row] / 2, cy - 10 + row, spans[row], 1, color);
        fill(g, cx, cy - 5, 2, 1, BLACK);
        fill(g, cx - 1, cy - 4, 4, 5, BLACK);
        fill(g, cx, cy + 1, 2, 3, BLACK);
        fill(g, cx, cy + 5, 2, 1, BLACK);
        fill(g, cx - 1, cy + 6, 4, 1, BLACK);
        fill(g, cx, cy + 7, 2, 1, BLACK);
    }

    private static void scrollbar(GuiGraphics g) {
        // The reference only establishes this horizontal bar's appearance, not right-pane paging.
        fill(g, 79, 440, 558, 17, GRAY);
        rim(g, 79, 440, 558, 17, true);
        control(g, "", 81, 442, 14, 13, false);
        control(g, "", 621, 442, 14, 13, false);
        for (int i = 0; i < 4; i++) {
            fill(g, 86 + i, 447 - i, 1, 1 + 2 * i, BLUE);
            fill(g, 626 + i, 444 + i, 1, 7 - 2 * i, BLUE);
        }
        control(g, "", 96, 442, 103, 13, false);
    }

    private static void box(
            GuiGraphics g, String title, int x, int y, int width, int height, int face) {
        fill(g, x, y, width, height, face);
        dialogEdges(g, x, y, width, height, PAPER, title.equals("注意") ? BLACK : DARK);
        fill(g, x + 2, y + 2, width - 4, 18, BLUE);
        text(g, title, x + 3, y + 2, 16, title.equals("注意") ? GRAY : PAPER);
    }

    private static void progress(GuiGraphics g, LkjMaintenance.View v) {
        box(g, v.download() ? "正在下载" : "正在上传", 140, 131, 351, 200, 0xff808080);
        text(g, v.download() ? "当前下载文件" : "当前上传文件", 159, 160, 16, BLACK);
        fill(g, 260, 160, 112, 16, PAPER);
        fit(g, v.currentFile(), 260, 161, 111, 12, BLACK);
        text(g, "转储进度", 159, 211, 16, BLACK);
        progressBar(g, 240, 210, v.completed() / (double) Math.max(1, v.total()));
        text(g, "当前文件", 159, 247, 16, BLACK);
        progressBar(g, 240, 246, v.currentFileComplete() ? 1 : 0);
        text(g, "卡上空间", 159, 283, 16, BLACK);
        fill(g, 240, 282, 201, 17, PAPER);
        text(g, "— KB", 246, 284, 12, BLACK);
    }

    private static void progressBar(GuiGraphics g, int x, int y, double fraction) {
        fill(g, x, y, 201, 17, PAPER);
        fill(g, x, y, (int) Math.round(201 * Math.clamp(fraction, 0, 1)), 17, BLUE);
    }

    private static boolean extended(LkjMaintenance.View v) {
        return !v.confirmation()
                && !v.message().equals("转储成功！")
                && !v.message().equals("读卡错误！")
                && v.message().length() > 12;
    }

    private static void notice(GuiGraphics g, LkjMaintenance.View v) {
        if (extended(v)) {
            // Unrecorded game I/O failures use the same chrome, with room for the actual cause.
            box(g, "注意", 150, 175, 340, 150, GRAY);
            String text = v.message();
            int line = 0;
            while (!text.isEmpty() && line < 4) {
                int count = Math.min(23, text.length());
                fit(g, text.substring(0, count), 165, 203 + line * 18, 310, 14, RED);
                text = text.substring(count);
                line++;
            }
            dialogControl(g, "确定", 292, 290, 55, 26, false);
            return;
        }
        boolean confirmation = v.confirmation();
        boolean success = v.message().equals("转储成功！");
        boolean readError = v.message().equals("读卡错误！");
        boolean restart = confirmation && v.message().equals("重新启动？");
        int left = confirmation ? 220 : 200;
        box(g, "注意", left, 190, 201, 101, GRAY);
        if (confirmation || success || readError)
            attentionIcon(g, confirmation ? 265 : 245, 226, confirmation ? RED : 0xffff0040);
        int x = confirmation ? 290 : 270;
        fit(
                g,
                v.message(),
                x,
                221,
                confirmation ? 112 : 122,
                16,
                success ? 0xff004000 : restart ? 0xffff0000 : RED);
        if (confirmation) {
            dialogControl(g, "取消", 265, 255, 51, 31, !v.confirmAccept());
            dialogControl(g, "确定", 325, 255, 51, 31, v.confirmAccept());
        } else dialogControl(g, "确定", 275, 250, 56, 26, false);
    }

    static void click(float x, float y, LkjMaintenance.View v, BiConsumer<String, Integer> send) {
        x /= REFERENCE_SCALE;
        y /= REFERENCE_SCALE;
        if (v.running()) return; // No cancel button is drawn in the confirmed transfer figure.
        if (!v.message().isEmpty()) {
            if (v.confirmation()) {
                if (inside(x, y, 265, 255, 51, 31)) send.accept("confirm_choice", 0);
                if (inside(x, y, 325, 255, 51, 31)) send.accept("confirm_choice", 1);
            } else if (extended(v)
                    ? inside(x, y, 292, 290, 55, 26)
                    : inside(x, y, 275, 250, 56, 26)) send.accept("confirm", 0);
            return;
        }
        for (int i = 0; i < BUTTON_Y.length; i++)
            if (inside(x, y, 6, BUTTON_Y[i], 69, 22)) {
                send.accept("maint_action", i);
                return;
            }
        int offset = Math.max(0, v.cursor() - 22);
        for (int index = offset; index < v.rows().size() && index < offset + 23; index++)
            if (inside(x, y, 81, 47 + (index - offset) * 17, 273, 16)) {
                send.accept("row", index);
                return;
            }
    }
}
