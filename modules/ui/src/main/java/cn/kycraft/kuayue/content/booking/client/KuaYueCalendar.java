package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class KuaYueCalendar {
    private static final int WIDTH = 166, HEIGHT = 164;
    private static final int X = KuaYueDesktop.WIDTH - WIDTH - 3;
    private static final int Y = KuaYueDesktop.HEIGHT - KuaYueDesktop.TASKBAR_HEIGHT - HEIGHT - 2;
    private static final int CLOSE_X = X + WIDTH - 16, CLOSE_Y = Y + 4;
    private static final int PREV_X = X + 9, NEXT_X = X + WIDTH - 27, MONTH_Y = Y + 26;
    private static final int GRID_X = X + 9, GRID_Y = Y + 61, CELL_WIDTH = 21, CELL_HEIGHT = 12;
    private static final String[] WEEKDAYS = {"一", "二", "三", "四", "五", "六", "日"};
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy年M月", Locale.CHINA);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA);

    private YearMonth month = YearMonth.from(RailwayClock.date());

    void presentation(net.minecraft.nbt.CompoundTag view, boolean restore) {
        if (!restore) view.putString("month", month.toString());
        else {
            try { month = YearMonth.parse(view.getString("month")); }
            catch (java.time.DateTimeException invalid) { open(); }
        }
    }

    void open() {
        month = YearMonth.from(RailwayClock.date());
    }

    void paint(GuiGraphics g, Font font, TrsSkin.ButtonPress press, float x, float y) {
        var today = RailwayClock.date();
        TrsSkin.windowChrome(g, X, Y, WIDTH, HEIGHT);
        TrsSkin.titleBar(g, X + 2, Y + 2, WIDTH - 4, 16, true);
        TrsSkin.textIn(g, font, "日期和时间", X + 8, Y + 2, 16, TrsSkin.WHITE);
        TrsSkin.closeButton(g, CLOSE_X, CLOSE_Y, 12, 11,
                press != null && press.drawsPressed(CLOSE_X, CLOSE_Y, x, y));
        TrsSkin.button(g, font, "<", PREV_X, MONTH_Y, 18, 15, true,
                press != null && press.drawsPressed(PREV_X, MONTH_Y, x, y));
        TrsSkin.button(g, font, ">", NEXT_X, MONTH_Y, 18, 15, true,
                press != null && press.drawsPressed(NEXT_X, MONTH_Y, x, y));
        TrsSkin.textInCentered(g, font, month.format(MONTH), X + WIDTH / 2f, MONTH_Y, 15, TrsSkin.BLACK);

        TrsSkin.rect(g, GRID_X - 1, GRID_Y - 1, CELL_WIDTH * 7 + 2, CELL_HEIGHT * 6 + 2, TrsSkin.FIELD_BG);
        TrsSkin.sunken(g, GRID_X - 2, GRID_Y - 2, CELL_WIDTH * 7 + 4, CELL_HEIGHT * 6 + 4);
        for (int i = 0; i < WEEKDAYS.length; i++) {
            TrsSkin.textInCentered(g, font, WEEKDAYS[i], GRID_X + (i + 0.5f) * CELL_WIDTH,
                    GRID_Y - 15, 12, i < 5 ? TrsSkin.BLACK : TrsSkin.SILVER_DARKER);
        }
        int first = month.atDay(1).getDayOfWeek().getValue() - 1;
        for (int day = 1; day <= month.lengthOfMonth(); day++) {
            int cell = first + day - 1;
            int dayX = GRID_X + (cell % 7) * CELL_WIDTH;
            int dayY = GRID_Y + (cell / 7) * CELL_HEIGHT;
            boolean currentDay = day == today.getDayOfMonth() && month.equals(YearMonth.from(today));
            if (currentDay) TrsSkin.rect(g, dayX, dayY, CELL_WIDTH, CELL_HEIGHT, TrsSkin.NAVY);
            TrsSkin.textInCentered(g, font, Integer.toString(day), dayX + CELL_WIDTH / 2f,
                    dayY, CELL_HEIGHT, currentDay ? TrsSkin.WHITE : TrsSkin.BLACK);
        }
        TrsSkin.textInCentered(g, font, "今天 " + today.format(DATE), X + WIDTH / 2f,
                Y + 140, 15, TrsSkin.BLACK);
    }

    boolean contains(float x, float y) {
        return x >= X && x < X + WIDTH && y >= Y && y < Y + HEIGHT;
    }

    TrsSkin.ButtonPress click(float x, float y, Runnable close) {
        var button = new TrsSkin.ButtonPress(CLOSE_X, CLOSE_Y, 12, 11, close);
        if (button.contains(x, y)) return button;
        button = new TrsSkin.ButtonPress(PREV_X, MONTH_Y, 18, 15, () -> month = month.minusMonths(1));
        if (button.contains(x, y)) return button;
        button = new TrsSkin.ButtonPress(NEXT_X, MONTH_Y, 18, 15, () -> month = month.plusMonths(1));
        return button.contains(x, y) ? button : null;
    }
}
