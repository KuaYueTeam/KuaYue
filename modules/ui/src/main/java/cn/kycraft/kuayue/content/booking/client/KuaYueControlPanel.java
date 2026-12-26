package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Contents of the Control Panel window. The desktop owns the window and pointer capture. */
final class KuaYueControlPanel {
    private static final int LIST_X = 24;
    private static final int LIST_Y = 106;
    private static final int LIST_WIDTH = 432;
    private static final int ROW_HEIGHT = 19;
    private static final int VISIBLE_ROWS = 10;
    private static final int TILE_X = 151, TILE_Y = 81, TILE_WIDTH = 100, TILE_HEIGHT = 71;
    private static final int MODE_Y = 111, MODE_ROW = 31;
    private static final int FEATURE_Y = 114, FEATURE_ROW = 48;

    private enum Page {
        SYSTEM("系统设置", "computer", "选择开机和关机时长。"),
        FEATURES("功能开关", "control", "管理桌面功能和系统音效。"),
        PROGRAMS("软件管理", "programs", "安装或卸载本机软件。");

        final String title;
        final String icon;
        final String description;

        Page(String title, String icon, String description) {
            this.title = title;
            this.icon = icon;
            this.description = description;
        }
    }

    private record Button(String label, int x, int y, int width, int height, Runnable action) {
        TrsSkin.ButtonPress press(float px, float py) {
            if (action == null) return null;
            var press = new TrsSkin.ButtonPress(x, y, width, height, action);
            return press.contains(px, py) ? press : null;
        }
    }

    @FunctionalInterface
    private interface SettingChange { void apply() throws IOException; }

    private final KuaYueOsSession os;
    private final List<KuaYueOsSession.Program> programs;
    private Page page;
    private Page focused = Page.SYSTEM;
    private KuaYueBootMode bootChoice;
    private int topRow;
    private KuaYueOsSession.Program selected;
    private KuaYueOsSession.Program pendingUninstall;
    private String status = "";
    private boolean error;

    KuaYueControlPanel(KuaYueOsSession os) {
        this.os = os;
        programs = os.programs.stream().filter(KuaYueOsSession::canUninstall).toList();
    }

    void presentation(net.minecraft.nbt.CompoundTag view, boolean restore) {
        if (!restore) {
            view.putString("page", page == null ? "" : page.name());
            view.putString("focused", focused.name());
            view.putInt("row", topRow);
            view.putString("selected", selected == null ? "" : selected.id().toString());
            return;
        }
        // Applying preferences and confirming removal are explicit actions of a local user.
        var next = java.util.Arrays.stream(Page.values()).filter(p -> p.name().equals(view.getString("page")))
                .findFirst().orElse(null);
        if (page != next) {
            cancel();
            if (next == null) back();
            else open(next);
        }
        focused = java.util.Arrays.stream(Page.values()).filter(p -> p.name().equals(view.getString("focused")))
                .findFirst().orElse(Page.SYSTEM);
        topRow = Math.clamp(view.getInt("row"), 0, Math.max(0, programs.size() - VISIBLE_ROWS));
        selected = programs.stream().filter(p -> p.id().toString().equals(view.getString("selected"))).findFirst().orElse(null);
        if (pendingUninstall != selected) cancel();
    }

    void paint(GuiGraphics g, Font font, TrsSkin.ButtonPress press, float pointerX, float pointerY) {
        TrsSkin.rect(g, 11, 64, 458, 262, page == null ? TrsSkin.WHITE : TrsSkin.SILVER);
        TrsSkin.sunken(g, 11, 64, 458, 262);
        if (page == null) paintHome(g, font, pointerX, pointerY);
        else switch (page) {
            case SYSTEM -> paintSystem(g, font);
            case FEATURES -> paintFeatures(g, font);
            case PROGRAMS -> paintPrograms(g, font);
        }
        TrsSkin.sunken(g, 11, 331, 458, 17);
        String message = status.isEmpty() && page == null ? Page.values().length + " 个项目" : status;
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(message, 446), 16, 331, 17, error ? TrsSkin.RED : TrsSkin.BLACK);
        TrsSkin.textIn(g, font, page == null ? "控制面板" : "控制面板  ›  " + page.title,
                page == null ? 15 : 90, 29, 23, TrsSkin.BLACK);
        TrsSkin.hline(g, 11, 57, 458, TrsSkin.SILVER_DARK);
        TrsSkin.hline(g, 11, 58, 458, TrsSkin.WHITE);
        if (page != null) {
            for (var button : pageButtons()) paintButton(g, font, button, pendingUninstall == null ? press : null, pointerX, pointerY);
        }
        if (pendingUninstall != null) {
            TrsSkin.rect(g, 3, 20, 474, 337, 0x45000000);
            TrsSkin.windowChrome(g, 100, 119, 280, 117);
            TrsSkin.titleBar(g, 103, 122, 274, 17, true);
            TrsSkin.textIn(g, font, "卸载软件", 111, 122, 17, TrsSkin.WHITE);
            String title = font.plainSubstrByWidth(pendingUninstall.title(), 174);
            TrsSkin.text(g, font, "卸载「" + title + "」？", 112, 155, TrsSkin.BLACK);
            TrsSkin.text(g, font, "软件数据会保留，可在此重新安装。", 112, 174, TrsSkin.BLACK);
            for (var button : confirmationButtons()) paintButton(g, font, button, press, pointerX, pointerY);
        }
    }

    private void paintHome(GuiGraphics g, Font font, float pointerX, float pointerY) {
        TrsSkin.rect(g, 13, 66, 126, 258, 0xFFE1E9EC);
        TrsSkin.vline(g, 139, 66, 258, 0xFF9AAEB7);
        KuaYueDesktop.paintIcon(g, 24, 79, 28, "control");
        TrsSkin.text(g, font, "控制面板", 24, 117, 0xFF1C4155);
        TrsSkin.hline(g, 24, 133, 104, 0xFF9AAEB7);
        Page hovered = tileAt(pointerX, pointerY);
        Page detail = hovered == null ? focused : hovered;
        TrsSkin.text(g, font, detail.title, 24, 147, TrsSkin.BLACK);
        String firstLine = font.plainSubstrByWidth(detail.description, 104);
        TrsSkin.text(g, font, firstLine, 24, 165, TrsSkin.BLACK);
        TrsSkin.text(g, font, detail.description.substring(firstLine.length()), 24, 180, TrsSkin.BLACK);
        for (var item : Page.values()) {
            int x = TILE_X + item.ordinal() * TILE_WIDTH;
            if (item == hovered || item == focused) {
                TrsSkin.rect(g, x + 3, TILE_Y + 2, TILE_WIDTH - 6, TILE_HEIGHT - 4, 0xFFE5EEF3);
                TrsSkin.outline(g, x + 3, TILE_Y + 2, TILE_WIDTH - 6, TILE_HEIGHT - 4, 0xFF9DAFB9);
            }
            KuaYueDesktop.paintIcon(g, x + (TILE_WIDTH - 32) / 2, TILE_Y + 9, 32, item.icon);
            TrsSkin.textInCentered(g, font, item.title, x + TILE_WIDTH / 2f, TILE_Y + 47, 16, TrsSkin.BLACK);
        }
    }

    private void paintSystem(GuiGraphics g, Font font) {
        group(g, font, "启动与关机", 88, 170);
        TrsSkin.text(g, font, "启动模式", 36, 99, TrsSkin.BLACK);
        TrsSkin.textRight(g, font, "开机时间", 349, 99, TrsSkin.BLACK);
        TrsSkin.textRight(g, font, "关机时间", 430, 99, TrsSkin.BLACK);
        for (var mode : KuaYueBootMode.values()) {
            int y = MODE_Y + mode.ordinal() * MODE_ROW;
            TrsSkin.rect(g, 39, y + 8, 7, 9, TrsSkin.SILVER_DARK);
            TrsSkin.rect(g, 38, y + 9, 9, 7, TrsSkin.SILVER_DARK);
            TrsSkin.rect(g, 40, y + 9, 5, 7, TrsSkin.WHITE);
            TrsSkin.rect(g, 39, y + 10, 7, 5, TrsSkin.WHITE);
            if (mode == bootChoice) TrsSkin.rect(g, 41, y + 11, 3, 3, TrsSkin.NAVY);
            TrsSkin.textIn(g, font, mode.label, 55, y, 25, TrsSkin.BLACK);
            TrsSkin.textInRight(g, font, mode.seconds + " 秒", 349, y, 25, TrsSkin.BLACK);
            TrsSkin.textInRight(g, font, String.format(Locale.ROOT, "%.1f 秒", mode.shutdownTicks / 20.0),
                    430, y, 25, TrsSkin.BLACK);
        }
        TrsSkin.text(g, font, "开机时间计至登录界面。所选模式从下次开机起生效。", 36, 219, TrsSkin.BLACK);
        if (bootChoice == KuaYueBootMode.CLASSIC) {
            TrsSkin.text(g, font, "经典启动包含 BIOS、内存和启动设备自检。", 36, 237, TrsSkin.BLACK);
        }
    }

    private void paintFeatures(GuiGraphics g, Font font) {
        group(g, font, "系统功能", 88, 192);
        for (var feature : KuaYueOsSettings.Feature.values()) {
            int y = FEATURE_Y + feature.ordinal() * FEATURE_ROW;
            boolean enabled = os.settings.enabled(feature);
            TrsSkin.rect(g, 39, y + 2, 11, 11, TrsSkin.WHITE);
            TrsSkin.sunken(g, 38, y + 1, 13, 13);
            if (enabled) {
                TrsSkin.rect(g, 41, y + 7, 2, 2, TrsSkin.NAVY);
                for (int i = 0; i < 5; i++) TrsSkin.rect(g, 43 + i, y + 9 - i, 1, 2, TrsSkin.NAVY);
            }
            TrsSkin.text(g, font, feature.label, 58, y + 3, TrsSkin.BLACK);
            TrsSkin.text(g, font, feature.description, 58, y + 19, TrsSkin.SILVER_DARKER);
        }
    }

    private static void group(GuiGraphics g, Font font, String label, int top, int height) {
        TrsSkin.outline(g, 24, top, 432, height, TrsSkin.SILVER_DARK);
        TrsSkin.rect(g, 34, top - 5, font.width(label) + 8, 11, TrsSkin.SILVER);
        TrsSkin.text(g, font, label, 38, top - 4, TrsSkin.BLACK);
    }

    private void paintPrograms(GuiGraphics g, Font font) {
        TrsSkin.rect(g, LIST_X, LIST_Y, LIST_WIDTH, ROW_HEIGHT * VISIBLE_ROWS, TrsSkin.WHITE);
        TrsSkin.sunken(g, LIST_X - 1, 87, LIST_WIDTH + 2, 210);
        TrsSkin.raised(g, LIST_X, 88, 285, 18);
        TrsSkin.raised(g, LIST_X + 285, 88, LIST_WIDTH - 285, 18);
        TrsSkin.textIn(g, font, "软件名称", 33, 88, 18, TrsSkin.BLACK);
        TrsSkin.textIn(g, font, "状态", 318, 88, 18, TrsSkin.BLACK);
        for (int index = topRow; index < Math.min(topRow + VISIBLE_ROWS, programs.size()); index++) {
            var program = programs.get(index);
            int y = LIST_Y + (index - topRow) * ROW_HEIGHT;
            boolean highlighted = program.equals(selected);
            if (highlighted) TrsSkin.rect(g, LIST_X, y, LIST_WIDTH, ROW_HEIGHT, TrsSkin.NAVY);
            int color = highlighted ? TrsSkin.WHITE : TrsSkin.BLACK;
            KuaYueDesktop.programIcon(g, 32, y + 3, program.icon(), 13);
            TrsSkin.textIn(g, font, font.plainSubstrByWidth(program.title(), 246), 50, y, ROW_HEIGHT, color);
            String state = !os.installed(program) ? "已卸载" : !os.available(program) ? "功能已关闭"
                    : os.isOpen(program) ? "运行中" : "已安装";
            TrsSkin.textIn(g, font, state, 318, y, ROW_HEIGHT, color);
        }
    }

    private static void paintButton(GuiGraphics g, Font font, Button button, TrsSkin.ButtonPress press, float x, float y) {
        boolean down = press != null && press.drawsPressed(button.x(), button.y(), x, y);
        TrsSkin.button(g, font, button.label(), button.x(), button.y(), button.width(), button.height(),
                button.action() != null, down);
    }

    private List<Button> pageButtons() {
        var buttons = new ArrayList<Button>();
        buttons.add(new Button("返回", 12, 30, 65, 22, this::back));
        switch (page) {
            case SYSTEM -> buttons.add(new Button("应用", 366, 286, 90, 22,
                    bootChoice == os.settings.bootMode() ? null : this::applyBootMode));
            case FEATURES -> {}
            case PROGRAMS -> {
                buttons.add(new Button("上一页", 24, 300, 64, 20, topRow > 0 ? () -> scroll(-VISIBLE_ROWS) : null));
                buttons.add(new Button("下一页", 95, 300, 64, 20,
                        topRow + VISIBLE_ROWS < programs.size() ? () -> scroll(VISIBLE_ROWS) : null));
                boolean installed = selected != null && os.installed(selected);
                buttons.add(new Button(installed ? "卸载" : "安装", 366, 300, 90, 20, selected == null ? null : this::changeInstall));
            }
        }
        return buttons;
    }

    private List<Button> confirmationButtons() {
        return List.of(new Button("卸载", 201, 199, 76, 22, this::uninstall),
                new Button("取消", 284, 199, 76, 22, () -> pendingUninstall = null));
    }

    TrsSkin.ButtonPress press(float x, float y) {
        if (page == null) {
            var item = tileAt(x, y);
            return item == null ? null : new TrsSkin.ButtonPress(TILE_X + item.ordinal() * TILE_WIDTH,
                    TILE_Y, TILE_WIDTH, TILE_HEIGHT, () -> open(item));
        }
        for (var button : confirming() ? confirmationButtons() : pageButtons()) {
            var press = button.press(x, y);
            if (press != null) return press;
        }
        if (confirming()) {
            if (x < 100 || x >= 380 || y < 119 || y >= 236) KuaYueOsSound.DING.play();
            return null;
        }
        if (page == Page.SYSTEM) {
            for (var mode : KuaYueBootMode.values()) {
                var row = new TrsSkin.ButtonPress(36, MODE_Y + mode.ordinal() * MODE_ROW, 400, 25, () -> chooseBoot(mode));
                if (row.contains(x, y)) return row;
            }
        } else if (page == Page.FEATURES) {
            for (var feature : KuaYueOsSettings.Feature.values()) {
                var row = new TrsSkin.ButtonPress(36, FEATURE_Y + feature.ordinal() * FEATURE_ROW,
                        400, 34, () -> toggleFeature(feature));
                if (row.contains(x, y)) return row;
            }
        }
        if (page == Page.PROGRAMS && x >= LIST_X && x < LIST_X + LIST_WIDTH && y >= LIST_Y
                && y < LIST_Y + ROW_HEIGHT * VISIBLE_ROWS) {
            int row = (int) ((y - LIST_Y) / ROW_HEIGHT);
            if (topRow + row < programs.size()) {
                var program = programs.get(topRow + row);
                return new TrsSkin.ButtonPress(LIST_X, LIST_Y + row * ROW_HEIGHT, LIST_WIDTH, ROW_HEIGHT, () -> {
                    selected = program;
                    status = "";
                });
            }
        }
        return null;
    }

    private static Page tileAt(float x, float y) {
        if (x < TILE_X || x >= TILE_X + TILE_WIDTH * Page.values().length || y < TILE_Y || y >= TILE_Y + TILE_HEIGHT) return null;
        return Page.values()[(int) (x - TILE_X) / TILE_WIDTH];
    }

    private void open(Page item) {
        page = focused = item;
        if (item == Page.SYSTEM) bootChoice = os.settings.bootMode();
        status = "";
    }

    boolean back() {
        if (page == null) return false;
        page = null;
        status = "";
        return true;
    }

    boolean keyPressed(int key, int modifiers) {
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_BACKSPACE
                || key == GLFW.GLFW_KEY_LEFT && (modifiers & GLFW.GLFW_MOD_ALT) != 0) return back();
        if (page == null) {
            if (enter) open(focused);
            else if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
                var items = Page.values();
                focused = items[Math.floorMod(focused.ordinal() + (key == GLFW.GLFW_KEY_LEFT ? -1 : 1), items.length)];
            }
        } else if (page == Page.SYSTEM) {
            if (enter && bootChoice != os.settings.bootMode()) applyBootMode();
            else if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
                var modes = KuaYueBootMode.values();
                chooseBoot(modes[Math.floorMod(bootChoice.ordinal() + (key == GLFW.GLFW_KEY_UP ? -1 : 1), modes.length)]);
            }
        }
        return true;
    }

    private void chooseBoot(KuaYueBootMode mode) {
        bootChoice = mode;
        status = "";
    }

    private void applyBootMode() {
        apply(() -> os.settings.setBootMode(bootChoice), bootChoice.label + "将在下次开机时生效。");
    }

    private void toggleFeature(KuaYueOsSettings.Feature feature) {
        boolean enable = !os.settings.enabled(feature);
        apply(() -> os.setFeature(feature, enable), feature.label + (enable ? "已开启。" : "已关闭。"));
    }

    void scroll(int delta) {
        if (page == Page.PROGRAMS && pendingUninstall == null) {
            topRow = Math.clamp(topRow + delta, 0, Math.max(0, programs.size() - VISIBLE_ROWS));
        }
    }

    boolean confirming() { return pendingUninstall != null; }

    void cancel() { pendingUninstall = null; }

    private void changeInstall() {
        var program = selected;
        if (!os.installed(program)) {
            apply(() -> os.setInstalled(program, true), "已安装「" + program.title() + "」。");
        } else if (os.isOpen(program)) {
            reportError("请先关闭「" + program.title() + "」。");
        } else pendingUninstall = program;
    }

    void uninstall() {
        var program = pendingUninstall;
        pendingUninstall = null;
        if (program != null) apply(() -> os.setInstalled(program, false), "已卸载「" + program.title() + "」。");
    }

    private void apply(SettingChange action, String success) {
        try {
            action.apply();
            status = success;
            error = false;
        } catch (IOException e) {
            reportError("无法保存系统配置。");
        } catch (IllegalArgumentException e) {
            reportError(e.getMessage());
        }
    }

    private void reportError(String message) {
        status = message;
        error = true;
        KuaYueOsSound.CHORD.play();
    }
}
