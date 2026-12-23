package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.io.IOException;
import java.util.List;
import java.util.function.BiPredicate;

final class KuaYuePersonalization {
    private static final int X = 60, Y = 35, WIDTH = 360, HEIGHT = 290;
    private static final int LIST_X = X + 18, LIST_Y = Y + 68, LIST_WIDTH = 164;
    private static final int ROW_HEIGHT = 16, VISIBLE_ROWS = 8;
    private static final int TAB_Y = Y + 24, TAB_WIDTH = 79, TAB_HEIGHT = 18;
    private static final int IMAGES_X = X + 12, COLORS_X = X + 94;
    private static final int PAGE_Y = Y + 204, PAGE_WIDTH = 50, PAGE_HEIGHT = 19;
    private static final int PREV_X = LIST_X, NEXT_X = PREV_X + 54, REFRESH_X = NEXT_X + 54;
    private static final int PALETTE_X = LIST_X + 2, PALETTE_Y = LIST_Y + 5;
    private static final int COLOR_COLUMNS = 4, COLOR_SIZE = 34, COLOR_STEP_X = 40, COLOR_STEP_Y = 42;
    private static final int CLOSE_X = X + WIDTH - 16, CLOSE_Y = Y + 4;
    private static final int ACTION_Y = Y + 265, BUTTON_WIDTH = 65, BUTTON_HEIGHT = 19;
    private static final int OK_X = X + 142, CANCEL_X = OK_X + 71, APPLY_X = CANCEL_X + 71;

    private final KuaYueWallpapers wallpapers = KuaYueWallpapers.INSTANCE;
    private List<KuaYueWallpapers.Entry> entries = List.of();
    private KuaYueWallpapers.Entry applied;
    private KuaYueWallpapers.Entry draft;
    private KuaYueWallpapers.Picture preview;
    private boolean colors;
    private boolean reloadCustom;
    private int firstRow;
    private String error = "";

    void open() {
        applied = wallpapers.selected();
        draft = applied;
        preview = wallpapers.selectedPicture();
        colors = applied.solid();
        reloadCustom = false;
        firstRow = 0;
        refresh();
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(applied.id())) {
                firstRow = Math.min(i, lastFirstRow());
                break;
            }
        }
    }

    void close() {
        wallpapers.releasePreview();
        preview = null;
    }

    private void refresh() {
        error = "";
        try {
            entries = wallpapers.entries();
        } catch (IOException e) {
            entries = KuaYueWallpapers.builtins();
            error = "无法读取自定义壁纸目录。";
        }
        firstRow = Math.min(firstRow, lastFirstRow());
    }

    private void select(KuaYueWallpapers.Entry entry) {
        try {
            preview = wallpapers.preview(entry);
            draft = entry;
            reloadCustom = entry.file() != null && entry.id().equals(applied.id());
            error = "";
        } catch (IOException e) {
            error = "无法预览所选壁纸。";
        }
    }

    private boolean dirty() {
        return reloadCustom || !draft.id().equals(applied.id());
    }

    boolean apply() {
        if (!dirty()) return true;
        try {
            wallpapers.apply(draft);
            applied = draft;
            reloadCustom = false;
            error = "";
            return true;
        } catch (IOException e) {
            error = "无法应用所选壁纸。";
            return false;
        }
    }

    void paint(GuiGraphics g, Font font, BiPredicate<Integer, Integer> pressed) {
        TrsSkin.windowChrome(g, X, Y, WIDTH, HEIGHT);
        TrsSkin.modalTitleBar(g, X + 2, Y + 2, WIDTH - 4, 16);
        TrsSkin.textIn(g, font, "个性化", X + 8, Y + 2, 16, TrsSkin.WHITE);
        TrsSkin.closeButton(g, CLOSE_X, CLOSE_Y, 12, 11, pressed.test(CLOSE_X, CLOSE_Y));
        TrsSkin.raised(g, X + 10, Y + 45, WIDTH - 20, 190);
        paintTab(g, font, "图片壁纸", IMAGES_X, !colors, pressed.test(IMAGES_X, TAB_Y));
        paintTab(g, font, "纯色背景", COLORS_X, colors, pressed.test(COLORS_X, TAB_Y));

        if (colors) paintPalette(g, font);
        else paintWallpapers(g, font, pressed);
        paintPreview(g, font);

        if (!colors) {
            TrsSkin.text(g, font, "config/kuayueos2000/wallpapers（PNG / JPG）", LIST_X, Y + 240, TrsSkin.BLACK);
        }
        TrsSkin.text(g, font, error, LIST_X, Y + 252, TrsSkin.RED);
        TrsSkin.button(g, font, "确定", OK_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT,
                true, pressed.test(OK_X, ACTION_Y));
        TrsSkin.button(g, font, "取消", CANCEL_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT,
                true, pressed.test(CANCEL_X, ACTION_Y));
        TrsSkin.button(g, font, "应用", APPLY_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT,
                dirty(), pressed.test(APPLY_X, ACTION_Y));
    }

    private static void paintTab(GuiGraphics g, Font font, String label, int x, boolean active, boolean pressed) {
        TrsSkin.button(g, font, label, x, TAB_Y, TAB_WIDTH, TAB_HEIGHT, true, pressed);
        if (active) TrsSkin.hline(g, x + 2, TAB_Y + TAB_HEIGHT - 3, TAB_WIDTH - 4, TrsSkin.TEAL);
    }

    private void paintWallpapers(GuiGraphics g, Font font, BiPredicate<Integer, Integer> pressed) {
        TrsSkin.text(g, font, "桌面壁纸", LIST_X, Y + 54, TrsSkin.BLACK);
        TrsSkin.sunken(g, LIST_X - 2, LIST_Y - 2, LIST_WIDTH + 4, VISIBLE_ROWS * ROW_HEIGHT + 4);
        TrsSkin.rect(g, LIST_X, LIST_Y, LIST_WIDTH, VISIBLE_ROWS * ROW_HEIGHT, TrsSkin.WHITE);
        for (int row = 0; row < VISIBLE_ROWS && firstRow + row < entries.size(); row++) {
            var entry = entries.get(firstRow + row);
            int y = LIST_Y + row * ROW_HEIGHT;
            boolean selected = entry.id().equals(draft.id());
            if (selected) TrsSkin.rect(g, LIST_X, y, LIST_WIDTH, ROW_HEIGHT, TrsSkin.NAVY);
            TrsSkin.textIn(g, font, font.plainSubstrByWidth(entry.name(), LIST_WIDTH - 10),
                    LIST_X + 5, y, ROW_HEIGHT, selected ? TrsSkin.WHITE : TrsSkin.BLACK);
        }
        TrsSkin.button(g, font, "上一页", PREV_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT,
                firstRow > 0, pressed.test(PREV_X, PAGE_Y));
        TrsSkin.button(g, font, "下一页", NEXT_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT,
                firstRow < lastFirstRow(), pressed.test(NEXT_X, PAGE_Y));
        TrsSkin.button(g, font, "刷新", REFRESH_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT,
                true, pressed.test(REFRESH_X, PAGE_Y));
    }

    private void paintPalette(GuiGraphics g, Font font) {
        TrsSkin.text(g, font, "桌面颜色", LIST_X, Y + 54, TrsSkin.BLACK);
        var palette = KuaYueWallpapers.SOLID_COLORS;
        for (int i = 0; i < palette.size(); i++) {
            var entry = palette.get(i);
            int x = colorX(i), y = colorY(i);
            boolean selected = entry.id().equals(draft.id());
            TrsSkin.rect(g, x, y, COLOR_SIZE, COLOR_SIZE, TrsSkin.SILVER);
            TrsSkin.raised(g, x, y, COLOR_SIZE, COLOR_SIZE);
            TrsSkin.rect(g, x + 3, y + 3, COLOR_SIZE - 6, COLOR_SIZE - 6, entry.color());
            if (selected) {
                TrsSkin.outline(g, x, y, COLOR_SIZE, COLOR_SIZE, TrsSkin.NAVY);
                TrsSkin.outline(g, x + 2, y + 2, COLOR_SIZE - 4, COLOR_SIZE - 4, TrsSkin.WHITE);
            }
        }
    }

    private void paintPreview(GuiGraphics g, Font font) {
        int x = X + 200, y = Y + 69, width = 138, height = 106;
        TrsSkin.text(g, font, "桌面预览", x, Y + 54, TrsSkin.BLACK);
        TrsSkin.rect(g, x, y, width, height, TrsSkin.SILVER_LIGHT);
        TrsSkin.raised(g, x, y, width, height);
        TrsSkin.sunken(g, x + 6, y + 6, width - 12, height - 16);
        KuaYueWallpapers.paint(g, draft, preview, x + 8, y + 8, width - 16, height - 20);
        TrsSkin.rect(g, x + width - 12, y + height - 6, 4, 2, 0xFF366C47);
        TrsSkin.rect(g, x + 56, y + height, 26, 7, TrsSkin.SILVER_DARK);
        TrsSkin.rect(g, x + 39, y + height + 6, 60, 5, TrsSkin.SILVER_LIGHT);
        TrsSkin.raised(g, x + 39, y + height + 6, 60, 5);
        TrsSkin.textCentered(g, font, font.plainSubstrByWidth(draft.name(), width),
                x + width / 2, y + height + 18, TrsSkin.BLACK);
    }

    boolean contains(float x, float y) {
        return contains(x, y, X, Y, WIDTH, HEIGHT);
    }

    TrsSkin.ButtonPress click(float x, float y, Runnable close) {
        if (contains(x, y, CLOSE_X, CLOSE_Y, 12, 11))
            return new TrsSkin.ButtonPress(CLOSE_X, CLOSE_Y, 12, 11, close);
        if (contains(x, y, IMAGES_X, TAB_Y, TAB_WIDTH, TAB_HEIGHT))
            return new TrsSkin.ButtonPress(IMAGES_X, TAB_Y, TAB_WIDTH, TAB_HEIGHT, () -> colors = false);
        if (contains(x, y, COLORS_X, TAB_Y, TAB_WIDTH, TAB_HEIGHT))
            return new TrsSkin.ButtonPress(COLORS_X, TAB_Y, TAB_WIDTH, TAB_HEIGHT, () -> colors = true);
        if (contains(x, y, OK_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT))
            return new TrsSkin.ButtonPress(OK_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT, () -> {
                if (apply()) close.run();
            });
        if (contains(x, y, CANCEL_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT))
            return new TrsSkin.ButtonPress(CANCEL_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT, close);
        if (dirty() && contains(x, y, APPLY_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT))
            return new TrsSkin.ButtonPress(APPLY_X, ACTION_Y, BUTTON_WIDTH, BUTTON_HEIGHT, this::apply);

        if (colors) {
            var palette = KuaYueWallpapers.SOLID_COLORS;
            for (int i = 0; i < palette.size(); i++) {
                if (contains(x, y, colorX(i), colorY(i), COLOR_SIZE, COLOR_SIZE)) {
                    select(palette.get(i));
                    break;
                }
            }
            return null;
        }
        if (firstRow > 0 && contains(x, y, PREV_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT))
            return new TrsSkin.ButtonPress(PREV_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT, () -> scrollRows(-VISIBLE_ROWS));
        if (firstRow < lastFirstRow() && contains(x, y, NEXT_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT))
            return new TrsSkin.ButtonPress(NEXT_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT, () -> scrollRows(VISIBLE_ROWS));
        if (contains(x, y, REFRESH_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT))
            return new TrsSkin.ButtonPress(REFRESH_X, PAGE_Y, PAGE_WIDTH, PAGE_HEIGHT, this::refresh);
        if (contains(x, y, LIST_X, LIST_Y, LIST_WIDTH, VISIBLE_ROWS * ROW_HEIGHT)) {
            int index = firstRow + (int) (y - LIST_Y) / ROW_HEIGHT;
            if (index < entries.size()) select(entries.get(index));
        }
        return null;
    }

    void scroll(float x, float y, double vertical) {
        if (!colors && vertical != 0 && contains(x, y, LIST_X, LIST_Y, LIST_WIDTH, VISIBLE_ROWS * ROW_HEIGHT)) {
            scrollRows(vertical < 0 ? 3 : -3);
        }
    }

    private void scrollRows(int amount) {
        firstRow = Math.clamp(firstRow + amount, 0, lastFirstRow());
    }

    private int lastFirstRow() {
        return Math.max(0, entries.size() - VISIBLE_ROWS);
    }

    private static int colorX(int index) {
        return PALETTE_X + index % COLOR_COLUMNS * COLOR_STEP_X;
    }

    private static int colorY(int index) {
        return PALETTE_Y + index / COLOR_COLUMNS * COLOR_STEP_Y;
    }

    private static boolean contains(float x, float y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }
}
