package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.client.DeskPaint.*;
import static cn.kycraft.kuayue.time.RailwayClock.SECONDS_PER_SIM_SECOND;

import static org.lwjgl.glfw.GLFW.*;

import cn.kycraft.kuayue.content.scheduling.diagram.Timetable.Interval;

/** One value, edited as railway HH:MM:SS or as whole elapsed MM:SS at the normal game rate. */
final class PlanTimeField {
    private static final int REAL = 3;
    private static final int[] UNITS = {3600, 60, 1, 60, 1};
    private final boolean duration;
    private int seconds;
    private int part;
    private int first = -1, beforePair;
    private boolean advanced, selectAll;

    PlanTimeField(int railwaySeconds) {
        this(railwaySeconds, true);
    }

    PlanTimeField(int railwaySeconds, boolean duration) {
        this.duration = duration;
        seconds = railwaySeconds;
    }

    int[] cursor() {
        return new int[]{part, first, beforePair, advanced ? 1 : 0, selectAll ? 1 : 0};
    }

    void cursor(int[] value) {
        if (value.length != 5 || value[0] < 0 || value[0] >= (duration ? 5 : 3)
                || value[1] < -1 || value[1] > 9 || value[2] < 0 || value[2] > Interval.MAX) return;
        part = value[0];
        first = value[1];
        beforePair = value[2];
        advanced = value[3] != 0;
        selectAll = value[4] != 0;
    }

    void enter() {
        select(duration ? REAL : 0);
    }

    void click(boolean focused, int segment) {
        if (!duration || focused) select(segment);
        else enter();
    }

    int seconds() {
        return seconds;
    }

    int value(int i) {
        int clock = i < REAL ? seconds : seconds / SECONDS_PER_SIM_SECOND;
        return i == 0 || i == REAL ? clock / UNITS[i] : clock / UNITS[i] % 60;
    }

    private boolean real() {
        return part >= REAL;
    }

    void select(int i) {
        part = i;
        first = -1;
        advanced = selectAll = false;
    }

    private void move(int delta) {
        select(Math.clamp(part + delta, real() ? REAL : 0, real() ? 4 : 2));
    }

    void derive(int next) {
        set(next);
        select(0);
    }

    private void set(int next) {
        if (next < 0 || next > Interval.MAX) throw new IllegalArgumentException("时间超出范围");
        seconds = next;
    }

    private void replace(int n) {
        if (part != 0 && part != REAL && n >= 60)
            throw new IllegalArgumentException("分、秒请填 00 至 59");
        int scale = real() ? SECONDS_PER_SIM_SECOND : 1;
        // Merely focusing the shorter display must never quantize the timetable.
        set((seconds / scale + (n - value(part)) * UNITS[part]) * scale);
    }

    void character(int code) {
        if (code == ':' || code == '：' || code == '.') {
            if (!advanced) move(1);
            advanced = false;
            return;
        }
        int digit = Character.digit(code, 10);
        if (digit < 0) return;
        if (selectAll) {
            seconds = 0;
            select(real() ? REAL : 0);
        }
        advanced = false;
        if (first < 0) {
            beforePair = seconds;
            replace(digit);
            first = digit;
        } else {
            int pair = first * 10 + digit;
            first = -1;
            seconds = beforePair;
            replace(pair);
            if (part != 2 && part != 4) {
                move(1);
                advanced = true;
            }
        }
    }

    void key(int key, int mods) {
        switch (key) {
            case GLFW_KEY_LEFT -> move(-1);
            case GLFW_KEY_RIGHT -> move(1);
            case GLFW_KEY_HOME -> select(real() ? REAL : 0);
            case GLFW_KEY_END -> select(real() ? 4 : 2);
            case GLFW_KEY_UP, GLFW_KEY_DOWN -> {
                int delta = key == GLFW_KEY_UP ? 1 : -1;
                select(part);
                int n = value(part) + delta;
                replace(part == 0 || part == REAL ? Math.max(0, n) : Math.floorMod(n, 60));
            }
            case GLFW_KEY_A -> {
                if ((mods & GLFW_MOD_CONTROL) != 0) selectAll = true;
            }
            case GLFW_KEY_DELETE, GLFW_KEY_BACKSPACE -> {
                if (selectAll) {
                    seconds = 0;
                    select(real() ? REAL : 0);
                } else {
                    if (key == GLFW_KEY_BACKSPACE && advanced) move(-1);
                    replace(0);
                    select(part);
                }
            }
        }
    }

    void paste(String text) {
        text = text.strip().replace('：', ':').replace('.', ':');
        if (text.matches("[0-9]{4}|[0-9]{6}")) {
            text =
                    text.substring(0, 2)
                            + ":"
                            + text.substring(2, 4)
                            + (text.length() == 6 ? ":" + text.substring(4) : "");
        }
        if (!text.matches(
                real() ? "[0-9]{1,4}:[0-5]?[0-9]" : "[0-9]{1,4}:[0-5]?[0-9](:[0-5]?[0-9])?"))
            throw new IllegalArgumentException(real() ? "请粘贴现实分:秒" : "请粘贴铁路时:分:秒");
        var parts = text.split(":");
        int total = 0;
        for (int i = 0; i < parts.length; i++)
            total += Integer.parseInt(parts[i]) * UNITS[(real() ? REAL : 0) + i];
        set(real() ? total * SECONDS_PER_SIM_SECOND : total);
        select(real() ? REAL : 0);
    }

    void draw(DeskPaint p, int x, int y, int w, boolean focused, Runnable focus) {
        drawRow(p, x, y, w, 0, 3, focused, focus);
    }

    void drawPopup(DeskPaint p, int x, int lower, int w, Runnable focus) {
        if (!duration) return;
        p.bevel(x, lower, w, 29, false);
        p.center("现实", x + 2, lower, 33, 29, BLACK);
        p.hit(
                x,
                lower,
                w,
                29,
                () -> {
                    focus.run();
                    select(REAL);
                });
        drawRow(p, x + 35, lower + 3, w - 38, REAL, 2, true, focus);
    }

    private void drawRow(
            DeskPaint p,
            int x,
            int y,
            int width,
            int start,
            int count,
            boolean focused,
            Runnable focus) {
        p.well(x, y, width, 23, WHITE);
        for (int j = 0; j < count; j++) {
            int i = start + j;
            int left = x + 2 + (width - 4) * j / count;
            int right = x + 2 + (width - 4) * (j + 1) / count;
            boolean active = focused && (part == i || selectAll && real() == (start == REAL));
            if (j > 0) p.center(":", left - 5, y, 10, 22, BLACK);
            if (active) p.fill(left + 3, y + 3, right - left - 6, 15, NAVY);
            int n = value(i);
            p.center(
                    (n < 10 ? "0" : "") + n,
                    left + 2,
                    y,
                    right - left - 4,
                    22,
                    active ? WHITE : BLACK);
            p.fill(left + 4, y + 18, right - left - 8, active ? 2 : 1, active ? NAVY : GRAY);
            p.hit(
                    left,
                    y,
                    right - left,
                    23,
                    () -> {
                        focus.run();
                        click(focused, i);
                    });
        }
    }
}
