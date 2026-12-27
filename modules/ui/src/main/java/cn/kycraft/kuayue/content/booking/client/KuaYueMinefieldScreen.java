package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.KuaYueMinefield;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static cn.kycraft.kuayue.content.booking.KuaYueMinefield.Cover.*;
import static cn.kycraft.kuayue.content.booking.KuaYueMinefield.Difficulty.*;
import static cn.kycraft.kuayue.content.booking.KuaYueMinefield.Option.*;

/**
 * 扫雷, drawn exactly like the Windows 2000 build: a menu bar, a sunken panel with two seven
 * segment counters and the yellow face button, and a grid of bevelled tiles.
 */
final class KuaYueMinefieldScreen extends Screen implements KuaYueOsSession.Window {
    private static final int MENU_Y = 20, MENU_HEIGHT = 17, GAME_X = 6, HELP_X = 70, MENU_WIDTH = 58;
    private static final int PANEL_Y = 38, PANEL_HEIGHT = 30;
    private static final int BOARD_Y = 72;
    private static final int LED_W = 40, LED_H = 22;
    private static final int FACE_SIZE = 24;
    private static final int TILE = 16;
    private static final int SEGMENTS[] = {0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F};
    private static final int LED_ON = 0xFFFF0000, LED_OFF = 0xFF3C0000;
    private static final int[] NUMBERS = {0, 0xFF0000FF, 0xFF008000, 0xFFFF0000, 0xFF000080,
            0xFF800000, 0xFF008080, 0xFF000000, 0xFF808080};
    private static final int SILVER = 0xFFC0C0C0, LIGHT = 0xFFFFFFFF, DARK = 0xFF808080;
    private static final ResourceLocation WORDMARK =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/os_kuayue_wordmark_black.png");
    private static final ResourceLocation BOOT_ART =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/os_boot_professional.png");
    private static final int LEFT = 1 << GLFW.GLFW_MOUSE_BUTTON_LEFT;
    private static final int RIGHT = 1 << GLFW.GLFW_MOUSE_BUTTON_RIGHT;
    private static final int MIDDLE = 1 << GLFW.GLFW_MOUSE_BUTTON_MIDDLE;

    private enum Menu { GAME, HELP }
    private enum Face { SMILE, WORRIED, DEAD, WON }
    private enum Dialog {
        CUSTOM_BOARD("自定义"), RECORDS("扫雷英雄榜"), HELP("扫雷玩法"), ABOUT("关于扫雷");

        final String title;
        Dialog(String title) { this.title = title; }
    }

    private final KuaYueOsSession os;
    private final KuaYueOsSession.Program program;
    private final KuaYueDesktop.WindowBounds bounds = new KuaYueDesktop.WindowBounds();
    @Override public KuaYueDesktop.WindowBounds windowBounds() { return bounds; }
    private final List<KuaYueTextField> custom = List.of(new KuaYueTextField(2), new KuaYueTextField(2), new KuaYueTextField(3));
    private KuaYueMinefield game;
    private KuaYueDesktop.Viewport laidOutViewport;
    private Menu menuKind;
    private MineMenu menu;
    private Dialog dialog;
    private int field;
    private String dialogError = "";
    private TrsSkin.ButtonPress dialogButton;
    private boolean facePressed, dragging;
    private double dragX, dragY;
    private int heldButtons;
    private int originCell = -1, pointerCell = -1;
    private boolean chording, chordReleased;
    private float pointerX, pointerY, dialogPointerX, dialogPointerY;

    KuaYueMinefieldScreen(KuaYueOsSession os, KuaYueOsSession.Program program) {
        super(Component.literal(program.title()));
        this.os = os;
        this.program = program;
        game = new KuaYueMinefield(os.settings.minefieldLayout());
    }

    @Override protected void init() {
        var viewport = viewport();
        if (!viewport.equals(laidOutViewport)) layoutWindow();
        clearCapture();
    }

    private KuaYueDesktop.Viewport viewport() { return KuaYueDesktop.viewport(width, height); }
    private int tile() {
        int byRows = (KuaYueDesktop.HEIGHT - KuaYueDesktop.TASKBAR_HEIGHT - BOARD_Y - 6) / game.layout().rows();
        int byColumns = (KuaYueDesktop.WIDTH - 40) / game.layout().columns();
        return Math.clamp(Math.min(TILE, Math.min(byRows, byColumns)), 9, TILE);
    }
    private int boardWidth() { return game.layout().columns() * tile(); }
    private int boardHeight() { return game.layout().rows() * tile(); }
    private int gameWidth() { return Math.max(174, boardWidth() + 30); }
    private int gameHeight() { return BOARD_Y + boardHeight() + 6; }
    private int boardX() { return (gameWidth() - boardWidth()) / 2; }
    private int faceX() { return (gameWidth() - FACE_SIZE) / 2; }
    private int faceY() { return PANEL_Y + (PANEL_HEIGHT - FACE_SIZE) / 2; }
    private int ledY() { return PANEL_Y + (PANEL_HEIGHT - LED_H) / 2; }

    private void layoutWindow() {
        laidOutViewport = viewport();
        bounds.layout(laidOutViewport, 0, 0, gameWidth(), gameHeight());
    }

    @Override public void presentation(net.minecraft.nbt.CompoundTag view, boolean restore) {
        if (!restore) {
            var layout = game.layout();
            view.putIntArray("mine.layout", new int[]{layout.difficulty().ordinal(), layout.columns(), layout.rows(), layout.mines()});
            view.putString("menu", menuKind == null ? "" : menuKind.name());
            view.putString("dialog", dialog == null ? "" : dialog.name());
            view.putInt("field", field);
            view.putString("error", dialogError);
        } else {
            var next = java.util.Arrays.stream(Dialog.values()).filter(d -> d.name().equals(view.getString("dialog")))
                    .findFirst().orElse(null);
            if (next != dialog) openDialog(next);
            var kind = java.util.Arrays.stream(Menu.values()).filter(m -> m.name().equals(view.getString("menu")))
                    .findFirst().orElse(null);
            if (kind == null || dialog != null) closeMenu();
            else if (menuKind != kind && font != null) openMenu(kind);
            field = Math.clamp(view.getInt("field"), 0, custom.size() - 1);
            dialogError = view.getString("error");
        }
        if (dialog == Dialog.CUSTOM_BOARD)
            for (int i = 0; i < custom.size(); i++) custom.get(i).presentation(view, "custom" + i, restore);
    }

    @Override public void board(net.minecraft.nbt.CompoundTag view) {
        var next = KuaYueMinefield.read(view);
        boolean resize = !game.layout().equals(next.layout());
        boolean finished = game.finished();
        game = next;
        if (resize) {
            clearCapture();
            layoutWindow();
        }
        if (view.getBoolean("Actor")) finish(finished);
    }

    private void restart(KuaYueMinefield.Layout layout) {
        boolean resize = !layout.equals(game.layout());
        if (os.physical()) os.gameInput(this, "board", layout.difficulty().ordinal(),
                layout.columns(), layout.rows(), layout.mines());
        else game = new KuaYueMinefield(layout);
        closeMenu();
        clearCapture();
        if (resize && !os.physical()) layoutWindow();
        if (!layout.equals(os.settings.minefieldLayout())) save(() -> os.settings.setMinefieldLayout(layout));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { os.close(program); }

    @Override public void removed() {
        closeMenu();
        clearCapture();
        super.removed();
    }

    @Override public boolean containsWindowPoint(double x, double y) {
        return bounds.ready() && inside(bounds.localX(x), bounds.localY(y), 0, 0, gameWidth(), gameHeight());
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        updatePointer(mouseX, mouseY);
        KuaYueDesktop.paintBehindWindow(g, font, width, height, os, program);
        paintWindow(g, true);
        if (menu == null && dialog == null) return;
        var viewport = viewport();
        viewport.clipWorkArea(g);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(viewport.x(), viewport.y(), 300);
        pose.scale(viewport.scale(), viewport.scale(), 1);
        if (menu != null) menu.paint(g, font);
        if (dialog != null) paintDialog(g);
        pose.popPose();
        g.disableScissor();
    }

    @Override public void paintWindow(GuiGraphics g, boolean active) {
        if (!bounds.ready()) return;
        viewport().clipWorkArea(g);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(bounds.x(), bounds.y(), active ? 200 : 0);
        pose.scale(bounds.scaleX(), bounds.scaleY(), 1);
        int w = gameWidth(), h = gameHeight();
        TrsSkin.windowChrome(g, 0, 0, w, h);
        TrsSkin.titleBar(g, 3, 3, w - 6, 17, active);
        paintMine(g, 13, 12, 4, TrsSkin.WHITE);
        TrsSkin.textIn(g, font, "扫雷", 22, 3, 17, TrsSkin.WHITE);
        TrsSkin.button(g, font, "−", w - 29, 6, 12, 11, true, false);
        TrsSkin.closeButton(g, w - 17, 6, 12, 11, false);
        paintMenuLabel(g, Menu.GAME, GAME_X, "游戏(G)");
        paintMenuLabel(g, Menu.HELP, HELP_X, "帮助(H)");
        paintPanel(g, active);
        paintBoard(g, active);
        pose.popPose();
        g.disableScissor();
    }

    private void paintMenuLabel(GuiGraphics g, Menu kind, int x, String label) {
        boolean selected = menuKind == kind;
        if (selected) TrsSkin.rect(g, x, MENU_Y, MENU_WIDTH, MENU_HEIGHT, TrsSkin.NAVY);
        TrsSkin.textIn(g, font, label, x + 6, MENU_Y, MENU_HEIGHT, selected ? TrsSkin.WHITE : TrsSkin.BLACK);
    }

    /** The sunken strip that holds both counters and the face button. */
    private void paintPanel(GuiGraphics g, boolean active) {
        int w = gameWidth();
        TrsSkin.sunken(g, 7, PANEL_Y, w - 14, PANEL_HEIGHT);
        TrsSkin.rect(g, 8, PANEL_Y + 1, w - 16, PANEL_HEIGHT - 2, SILVER);
        paintLed(g, 13, ledY(), game.remaining());
        paintLed(g, w - 13 - LED_W, ledY(), game.seconds());
        paintFace(g, faceX(), faceY(), face(active));
    }

    private Face face(boolean active) {
        if (game.status() == KuaYueMinefield.Status.LOST) return Face.DEAD;
        if (game.status() == KuaYueMinefield.Status.WON) return Face.WON;
        return active && (heldButtons != 0 || facePressed) ? Face.WORRIED : Face.SMILE;
    }

    /** Black counter plate with three red seven segment digits, as on the original. */
    private static void paintLed(GuiGraphics g, int x, int y, int value) {
        TrsSkin.rect(g, x, y, LED_W, LED_H, DARK);
        TrsSkin.rect(g, x + 1, y + 1, LED_W - 2, LED_H - 2, DARK);
        TrsSkin.rect(g, x + 1, y + 1, LED_W - 2, 1, 0xFF404040);
        TrsSkin.rect(g, x + 1, y + 1, 1, LED_H - 2, 0xFF404040);
        TrsSkin.rect(g, x + 2, y + 2, LED_W - 4, LED_H - 4, TrsSkin.BLACK);
        int digits = Math.clamp(Math.abs(value), 0, 999);
        int first = value < 0 ? 0x40 : SEGMENTS[digits / 100];
        paintDigit(g, x + 6, y + 3, first);
        paintDigit(g, x + 16, y + 3, SEGMENTS[digits / 10 % 10]);
        paintDigit(g, x + 26, y + 3, SEGMENTS[digits % 10]);
    }

    private static void paintDigit(GuiGraphics g, int x, int y, int segments) {
        boolean up = (segments & 0x01) != 0, ur = (segments & 0x02) != 0, lr = (segments & 0x04) != 0;
        boolean down = (segments & 0x08) != 0, ll = (segments & 0x10) != 0, ul = (segments & 0x20) != 0;
        boolean mid = (segments & 0x40) != 0;
        TrsSkin.rect(g, x + 2, y, 4, 2, up ? LED_ON : LED_OFF);
        TrsSkin.rect(g, x + 6, y + 2, 2, 4, ur ? LED_ON : LED_OFF);
        TrsSkin.rect(g, x + 6, y + 8, 2, 4, lr ? LED_ON : LED_OFF);
        TrsSkin.rect(g, x + 2, y + 12, 4, 2, down ? LED_ON : LED_OFF);
        TrsSkin.rect(g, x, y + 8, 2, 4, ll ? LED_ON : LED_OFF);
        TrsSkin.rect(g, x, y + 2, 2, 4, ul ? LED_ON : LED_OFF);
        TrsSkin.rect(g, x + 2, y + 6, 4, 2, mid ? LED_ON : LED_OFF);
    }

    /** The yellow face button: smile, worried while pressing, dead, and sunglasses on a win. */
    private static void paintFace(GuiGraphics g, int x, int y, Face state) {
        TrsSkin.rect(g, x, y, FACE_SIZE, FACE_SIZE, SILVER);
        if (state == Face.WORRIED && false) {
            TrsSkin.sunken(g, x, y, FACE_SIZE, FACE_SIZE);
        } else {
            TrsSkin.raised(g, x, y, FACE_SIZE, FACE_SIZE);
        }
        int cx = x + FACE_SIZE / 2, cy = y + FACE_SIZE / 2;
        disc(g, cx, cy, 8, TrsSkin.BLACK);
        disc(g, cx, cy, 7, 0xFFFFFF00);
        disc(g, cx - 3, cy - 3, 2, 0xFFFFEE44);
        if (state == Face.DEAD) {
            for (int i = -1; i <= 1; i++) {
                TrsSkin.rect(g, cx - 4 + i, cy - 3 + i, 1, 1, TrsSkin.BLACK);
                TrsSkin.rect(g, cx - 4 + i, cy - 1 - i, 1, 1, TrsSkin.BLACK);
                TrsSkin.rect(g, cx + 2 + i, cy - 3 + i, 1, 1, TrsSkin.BLACK);
                TrsSkin.rect(g, cx + 2 + i, cy - 1 - i, 1, 1, TrsSkin.BLACK);
            }
            TrsSkin.rect(g, cx - 3, cy + 4, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 2, cy + 3, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 1, cy + 3, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx, cy + 3, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 1, cy + 3, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 2, cy + 4, 1, 1, TrsSkin.BLACK);
        } else if (state == Face.WON) {
            TrsSkin.rect(g, cx - 5, cy - 4, 4, 2, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 1, cy - 4, 4, 2, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 1, cy - 4, 2, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 3, cy + 3, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 2, cy + 4, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 1, cy + 4, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx, cy + 4, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 1, cy + 4, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 2, cy + 3, 1, 1, TrsSkin.BLACK);
        } else if (state == Face.WORRIED) {
            TrsSkin.rect(g, cx - 4, cy - 3, 2, 2, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 3, cy - 3, 2, 2, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 1, cy + 4, 3, 2, TrsSkin.BLACK);
            TrsSkin.rect(g, cx, cy + 4, 1, 1, 0xFFFFFF00);
        } else {
            TrsSkin.rect(g, cx - 4, cy - 3, 2, 3, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 3, cy - 3, 2, 3, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 3, cy + 3, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 2, cy + 4, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx - 1, cy + 5, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx, cy + 5, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 1, cy + 4, 1, 1, TrsSkin.BLACK);
            TrsSkin.rect(g, cx + 2, cy + 3, 1, 1, TrsSkin.BLACK);
        }
    }

    private static void disc(GuiGraphics g, int cx, int cy, int radius, int argb) {
        for (int dy = -radius; dy <= radius; dy++) {
            int half = (int) Math.sqrt(radius * radius - dy * dy);
            TrsSkin.rect(g, cx - half, cy + dy, half * 2 + 1, 1, argb);
        }
    }

    private void paintBoard(GuiGraphics g, boolean active) {
        int tile = tile(), boardX = boardX(), columns = game.layout().columns();
        boolean useColors = os.settings.minefieldOption(COLORS);
        boolean lost = game.status() == KuaYueMinefield.Status.LOST;
        TrsSkin.rect(g, boardX - 3, BOARD_Y - 3, boardWidth() + 6, boardHeight() + 6, DARK);
        TrsSkin.rect(g, boardX - 2, BOARD_Y - 2, boardWidth() + 4, boardHeight() + 4, SILVER);
        TrsSkin.hline(g, boardX - 2, BOARD_Y - 2, boardWidth() + 4, DARK);
        TrsSkin.vline(g, boardX - 2, BOARD_Y - 2, boardHeight() + 4, DARK);
        for (int i = 0, cells = columns * game.layout().rows(); i < cells; i++) {
            int x = boardX + i % columns * tile, y = BOARD_Y + i / columns * tile;
            var cover = game.cover(i);
            boolean exploded = i == game.detonated();
            boolean showMine = lost && game.mine(i) && cover != FLAGGED;
            boolean wrongFlag = lost && !game.mine(i) && cover == FLAGGED;
            boolean pressed = active && heldButtons != 0 && !chordReleased && pointerCell >= 0 && cover != FLAGGED
                    && (chording ? game.cover(pointerCell) == OPEN && game.neighboring(pointerCell, i)
                    : (heldButtons & LEFT) != 0 && pointerCell == i);
            if (cover == OPEN || showMine || pressed) {
                TrsSkin.rect(g, x, y, tile, tile, exploded ? 0xFFFF0000 : SILVER);
                TrsSkin.hline(g, x, y, tile, 0xFF9A9A9A);
                TrsSkin.vline(g, x, y, tile, 0xFF9A9A9A);
            } else {
                TrsSkin.rect(g, x, y, tile, tile, SILVER);
                TrsSkin.hline(g, x, y, tile, LIGHT);
                TrsSkin.vline(g, x, y, tile, LIGHT);
                TrsSkin.hline(g, x, y + tile - 1, tile, DARK);
                TrsSkin.vline(g, x + tile - 1, y, tile, DARK);
            }
            if (showMine) paintMine(g, x + tile / 2, y + tile / 2, 5, TrsSkin.BLACK);
            else if (cover == FLAGGED) paintFlag(g, x + tile / 2, y + tile / 2, wrongFlag);
            else if (cover == QUESTION && !pressed)
                TrsSkin.textInCentered(g, font, "?", x + tile / 2f, y, tile, TrsSkin.BLACK);
            else if (cover == OPEN && game.adjacent(i) > 0) {
                int count = game.adjacent(i);
                TrsSkin.textInCentered(g, font, Integer.toString(count), x + tile / 2f, y, tile,
                        useColors ? NUMBERS[count] : TrsSkin.BLACK);
            }
        }
    }

    /** A round mine with eight spikes; radius 4 in the title bar, 5 on the board. */
    private static void paintMine(GuiGraphics g, int x, int y, int radius, int color) {
        disc(g, x, y, radius - 1, color);
        TrsSkin.vline(g, x, y - radius, radius * 2 + 1, color);
        TrsSkin.hline(g, x - radius, y, radius * 2 + 1, color);
        for (int i = -radius + 1; i <= radius - 1; i++) {
            if (Math.abs(i) > radius - 3) {
                TrsSkin.rect(g, x + i, y + i, 1, 1, color);
                TrsSkin.rect(g, x + i, y - i, 1, 1, color);
            }
        }
        TrsSkin.rect(g, x - 2, y - 2, 1, 1, LIGHT);
    }

    private static void paintFlag(GuiGraphics g, int x, int y, boolean wrong) {
        TrsSkin.vline(g, x + 2, y - 5, 9, TrsSkin.BLACK);
        TrsSkin.rect(g, x - 4, y + 4, 9, 1, TrsSkin.BLACK);
        TrsSkin.rect(g, x - 3, y + 3, 8, 1, TrsSkin.BLACK);
        for (int row = 0; row < 6; row++) {
            int width = 7 - row;
            if (width <= 0) break;
            TrsSkin.rect(g, x - 4, y - 5 + row, width, 1, wrong ? DARK : 0xFFFF0000);
        }
        if (wrong) {
            for (int i = -5; i <= 5; i++) {
                TrsSkin.rect(g, x + i, y + i, 1, 1, 0xFFFF0000);
                TrsSkin.rect(g, x + i, y - i, 1, 1, 0xFFFF0000);
            }
        }
    }

    private void openMenu(Menu kind) {
        closeMenu();
        menuKind = kind;
        var items = new ArrayList<MineMenu.Item>();
        if (kind == Menu.GAME) {
            items.add(MineMenu.item("开局(N)", "F2", () -> restart(game.layout())));
            items.add(MineMenu.separator());
            for (var difficulty : KuaYueMinefield.Difficulty.values()) {
                boolean current = difficulty == game.layout().difficulty();
                if (difficulty == CUSTOM) {
                    items.add(MineMenu.checked("自定义(C)…", current, this::openCustom));
                } else {
                    items.add(MineMenu.checked(difficulty.label + mnemonic(difficulty), current,
                            () -> restart(difficulty.layout())));
                }
            }
            items.add(MineMenu.separator());
            items.add(MineMenu.checked("标记(?)(M)", os.settings.minefieldOption(QUESTIONS), () -> toggle(QUESTIONS)));
            items.add(MineMenu.checked("颜色(L)", os.settings.minefieldOption(COLORS), () -> toggle(COLORS)));
            items.add(MineMenu.checked("声音(S)", os.settings.minefieldOption(SOUNDS), () -> toggle(SOUNDS)));
            items.add(MineMenu.separator());
            items.add(MineMenu.item("扫雷英雄榜(T)…", () -> openDialog(Dialog.RECORDS)));
            items.add(MineMenu.separator());
            items.add(MineMenu.item("退出(X)", this::onClose));
        } else {
            items.add(MineMenu.item("目录(C)", "F1", () -> openDialog(Dialog.HELP)));
            items.add(MineMenu.separator());
            items.add(MineMenu.item("关于扫雷(A)…", () -> openDialog(Dialog.ABOUT)));
        }
        var viewport = viewport();
        int x = kind == Menu.GAME ? GAME_X : HELP_X;
        menu = new MineMenu(font, (bounds.x() + x * bounds.scaleX() - viewport.x()) / viewport.scale(),
                (bounds.y() + (MENU_Y + MENU_HEIGHT) * bounds.scaleY() - viewport.y()) / viewport.scale(),
                KuaYueDesktop.HEIGHT - KuaYueDesktop.TASKBAR_HEIGHT, items);
    }

    private static String mnemonic(KuaYueMinefield.Difficulty difficulty) {
        return switch (difficulty) {
            case BEGINNER -> "(B)";
            case INTERMEDIATE -> "(I)";
            case EXPERT -> "(E)";
            case CUSTOM -> "(C)";
        };
    }

    private void closeMenu() {
        menu = null;
        menuKind = null;
    }

    private void toggle(KuaYueMinefield.Option option) {
        boolean enabled = !os.settings.minefieldOption(option);
        save(() -> {
            os.settings.setMinefieldOption(option, enabled);
            if (option == QUESTIONS && !enabled) {
                if (os.physical()) os.gameInput(this, "clearQuestions");
                else game.clearQuestions();
            }
        });
    }

    private void openDialog(Dialog next) {
        closeMenu();
        clearCapture();
        dialogError = "";
        dialog = next;
    }

    private void openCustom() {
        openDialog(Dialog.CUSTOM_BOARD);
        custom.get(0).set(Integer.toString(game.layout().rows()));
        custom.get(1).set(Integer.toString(game.layout().columns()));
        custom.get(2).set(Integer.toString(game.layout().mines()));
        field = 0;
        custom.getFirst().selectAll();
    }

    private void applyCustom() {
        try {
            int rows = Integer.parseInt(custom.get(0).value());
            int columns = Integer.parseInt(custom.get(1).value());
            int mines = Integer.parseInt(custom.get(2).value());
            if (rows < 9 || rows > 24 || columns < 9 || columns > 30) {
                dialogError = "高度须为 9-24，宽度须为 9-30。";
                return;
            }
            int max = KuaYueMinefield.Layout.maxMines(columns, rows);
            if (mines < 10 || mines > max) {
                dialogError = "当前棋盘的雷数范围为 10-" + max + "。";
                return;
            }
            dialog = null;
            restart(new KuaYueMinefield.Layout(CUSTOM, columns, rows, mines));
        } catch (NumberFormatException ignored) {
            dialogError = "请输入整数。";
        }
    }

    private int dialogWidth() { return dialog == Dialog.ABOUT ? 306 : 250; }

    private int dialogHeight() { return dialog == Dialog.ABOUT ? 214 : 152; }

    private void paintDialog(GuiGraphics g) {
        int w = dialogWidth(), h = dialogHeight();
        int x = (KuaYueDesktop.WIDTH - w) / 2, y = (KuaYueDesktop.HEIGHT - KuaYueDesktop.TASKBAR_HEIGHT - h) / 2;
        TrsSkin.windowChrome(g, x, y, w, h);
        TrsSkin.titleBar(g, x + 2, y + 2, w - 4, 16, true);
        TrsSkin.textIn(g, font, dialog.title, x + 8, y + 2, 16, TrsSkin.WHITE);
        TrsSkin.closeButton(g, x + w - 16, y + 4, 12, 11, dialogPressed(x + w - 16, y + 4));
        switch (dialog) {
            case CUSTOM_BOARD -> {
                var labels = List.of("高度(9-24)", "宽度(9-30)", "雷 数");
                for (int i = 0; i < labels.size(); i++) {
                    int fy = y + 32 + i * 24;
                    TrsSkin.textIn(g, font, labels.get(i), x + 18, fy, 18, TrsSkin.BLACK);
                    custom.get(i).paint(g, font, x + 100, fy, 77, 18, field == i);
                }
                TrsSkin.text(g, font, dialogError, x + 18, y + h - 44, 0xFFAA2F26);
                paintDialogButton(g, "取消", x + 172, y + h - 28);
                paintDialogButton(g, "确定", x + 110, y + h - 28);
            }
            case RECORDS -> {
                int row = y + 30;
                for (var difficulty : KuaYueMinefield.Difficulty.values()) {
                    if (difficulty == CUSTOM) continue;
                    var best = os.settings.minefieldBest(difficulty);
                    String value = best == null ? "999 秒" : best.seconds() + " 秒";
                    String who = best == null ? "-" : best.player();
                    TrsSkin.text(g, font, difficulty.label, x + 20, row, TrsSkin.NAVY);
                    TrsSkin.textRight(g, font, value, x + 150, row, TrsSkin.BLACK);
                    TrsSkin.text(g, font, font.plainSubstrByWidth(who, 70), x + 168, row, TrsSkin.BLACK);
                    row += 22;
                }
                paintDialogButton(g, "确定", x + 176, y + h - 28);
            }
            case HELP -> {
                paintDialogLines(g, x, y, List.of("左键翻开方格，右键标记地雷。",
                        "数字表示周围八格里的地雷数。",
                        "旗数相符时，在数字上同时按左右键",
                        "或按中键，即可翻开其余相邻格。",
                        "翻开所有安全格即可获胜。"));
                paintDialogButton(g, "确定", x + 176, y + h - 28);
            }
            case ABOUT -> {
                paintAbout(g, x, y, w);
                paintDialogButton(g, "确定", x + w - 74, y + h - 28);
            }
        }
    }

    /** Same banner as 关于 KuaYueOS2000: badge, wordmark and the KUAYUE mark on white. */
    private void paintAbout(GuiGraphics g, int x, int y, int w) {
        int bx = x + 3, by = y + 19, bw = w - 6, bh = 54;
        TrsSkin.rect(g, bx, by, bw, bh, TrsSkin.WHITE);
        TrsSkin.hline(g, bx, by, bw, DARK);
        TrsSkin.hline(g, bx, by + bh - 1, bw, DARK);
        g.blit(BOOT_ART, bx + 5, by + 5, 44, 44, 493, 56, 550, 534, 1536, 1024);
        int markHeight = 30, markWidth = Math.round(markHeight * 1168F / 198F);
        g.blit(BOOT_ART, bx + 58, by + 12, markWidth, markHeight, 185, 638, 1168, 198, 1536, 1024);
        g.blit(WORDMARK, bx + bw - 44, by + 4, 38, 10, 0, 0, 814, 223, 814, 223);
        int tx = x + 16;
        TrsSkin.text(g, font, "KuaYueOS2000 扫雷", tx, y + 78, TrsSkin.BLACK);
        TrsSkin.text(g, font, "版本 5.00 (内部版本号 2000: Service Pack 4)", tx, y + 96, TrsSkin.BLACK);
        TrsSkin.text(g, font, "版权所有 (C) 1999-2026 KuaYue Team", tx, y + 114, TrsSkin.SILVER_DARKER);
        TrsSkin.text(g, font, "本产品使用权属于：", tx, y + 136, TrsSkin.BLACK);
        TrsSkin.text(g, font, font.plainSubstrByWidth(os.user, w - 32), tx, y + 150, TrsSkin.BLACK);
        TrsSkin.hline(g, tx, y + 164, w - 32, DARK);
        TrsSkin.text(g, font, "KuaYueOS 的可用物理内存：", tx, y + 170, TrsSkin.BLACK);
        TrsSkin.textRight(g, font, "524,288 KB", x + w - 16, y + 170, TrsSkin.BLACK);
    }

    private void paintDialogLines(GuiGraphics g, int x, int y, List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            TrsSkin.text(g, font, font.plainSubstrByWidth(lines.get(i), 224), x + 16, y + 30 + i * 16, TrsSkin.BLACK);
        }
    }

    private void paintDialogButton(GuiGraphics g, String label, int x, int y) {
        TrsSkin.button(g, font, label, x, y, 57, 18, true, dialogPressed(x, y));
    }

    private boolean dialogPressed(int x, int y) {
        return dialogButton != null && dialogButton.drawsPressed(x, y, dialogPointerX, dialogPointerY);
    }

    private void clickDialog(int button) {
        float x = dialogPointerX, y = dialogPointerY;
        int w = dialogWidth(), h = dialogHeight();
        int dx = (KuaYueDesktop.WIDTH - w) / 2, dy = (KuaYueDesktop.HEIGHT - KuaYueDesktop.TASKBAR_HEIGHT - h) / 2;
        if (!inside(x, y, dx, dy, w, h)) {
            KuaYueOsSound.DING.play();
            return;
        }
        if (button != 0) return;
        if (captureDialog(x, y, dx + w - 16, dy + 4, 12, 11, () -> dialog = null)) return;
        switch (dialog) {
            case CUSTOM_BOARD -> {
                if (captureDialog(x, y, dx + 172, dy + h - 28, 57, 18, () -> dialog = null)) return;
                if (captureDialog(x, y, dx + 110, dy + h - 28, 57, 18, this::applyCustom)) return;
                for (int i = 0; i < custom.size(); i++) {
                    if (!inside(x, y, dx + 100, dy + 32 + i * 24, 77, 18)) continue;
                    field = i;
                    custom.get(i).click(font, x - dx - 104, 69);
                    break;
                }
            }
            case RECORDS, HELP -> captureDialog(x, y, dx + 176, dy + h - 28, 57, 18, () -> dialog = null);
            case ABOUT -> captureDialog(x, y, dx + w - 74, dy + h - 28, 57, 18, () -> dialog = null);
        }
    }

    private boolean captureDialog(float x, float y, int left, int top, int w, int h, Runnable action) {
        if (!inside(x, y, left, top, w, h)) return false;
        dialogButton = new TrsSkin.ButtonPress(left, top, w, h, action);
        return true;
    }

    private void updatePointer(double rawX, double rawY) {
        var viewport = viewport();
        if (bounds.ready()) {
            pointerX = bounds.localX(rawX);
            pointerY = bounds.localY(rawY);
        }
        dialogPointerX = (float) ((rawX - viewport.x()) / viewport.scale());
        dialogPointerY = (float) ((rawY - viewport.y()) / viewport.scale());
        pointerCell = viewport.insideWorkArea(rawX, rawY) && inside(pointerX, pointerY, boardX(), BOARD_Y, boardWidth(), boardHeight())
                ? (int) (pointerX - boardX()) / tile() + (int) (pointerY - BOARD_Y) / tile() * game.layout().columns()
                : -1;
    }

    private Menu menuAtPointer() {
        if (inside(pointerX, pointerY, GAME_X, MENU_Y, MENU_WIDTH, MENU_HEIGHT)) return Menu.GAME;
        if (inside(pointerX, pointerY, HELP_X, MENU_Y, MENU_WIDTH, MENU_HEIGHT)) return Menu.HELP;
        return null;
    }

    @Override public void mouseMoved(double x, double y) {
        updatePointer(x, y);
        if (menu != null) {
            var adjacent = menuAtPointer();
            if (adjacent != null && adjacent != menuKind) openMenu(adjacent);
            menu.hover(dialogPointerX, dialogPointerY);
        }
    }

    @Override public boolean mouseClicked(double rawX, double rawY, int button) {
        updatePointer(rawX, rawY);
        if (dialog != null) {
            if (dialogButton == null) clickDialog(button);
            return true;
        }
        if (menu != null) {
            var action = button == 0 ? menu.action(dialogPointerX, dialogPointerY) : null;
            closeMenu();
            if (action != null) action.run();
            return true;
        }
        if (dragging || facePressed) return true;
        if (heldButtons != 0 || pointerCell >= 0) {
            if (button >= 0 && button <= GLFW.GLFW_MOUSE_BUTTON_MIDDLE && !game.finished()) {
                if (heldButtons == 0) originCell = pointerCell;
                heldButtons |= 1 << button;
                chording |= (heldButtons & MIDDLE) != 0 || (heldButtons & (LEFT | RIGHT)) == (LEFT | RIGHT);
                os.clearShortcutClick();
            }
            return true;
        }
        var viewport = viewport();
        if (button == 0 && viewport.handleTaskbar(os, rawX, rawY)) return true;
        if (!viewport.insideWorkArea(rawX, rawY)) return true;
        if (!containsWindowPoint(rawX, rawY)) {
            if (button == 0) os.clickDesktop(viewport, rawX, rawY);
            else if (button == 1) os.desktopRightClick(viewport, rawX, rawY);
            return true;
        }
        os.clearShortcutClick();
        if (button != 0) return true;
        var header = menuAtPointer();
        if (header != null) openMenu(header);
        else if (inside(pointerX, pointerY, gameWidth() - 17, 6, 12, 11)) onClose();
        else if (inside(pointerX, pointerY, gameWidth() - 29, 6, 12, 11)) os.minimize(program);
        else if (inside(pointerX, pointerY, faceX(), faceY(), FACE_SIZE, FACE_SIZE)) facePressed = true;
        else if (inside(pointerX, pointerY, 3, 3, gameWidth() - 6, 17)) {
            dragging = true;
            dragX = rawX - bounds.x();
            dragY = rawY - bounds.y();
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        updatePointer(x, y);
        if (dialog == null && menu == null && heldButtons == 0
                && !os.dragShortcut(viewport(), x, y, button) && button == 0 && dragging) bounds.move(x - dragX, y - dragY);
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        updatePointer(x, y);
        if (button == 0 && dialogButton != null) {
            var pressed = dialogButton;
            dialogButton = null;
            if (pressed.contains(dialogPointerX, dialogPointerY)) pressed.action().run();
            return true;
        }
        if (button == 0 && facePressed) {
            facePressed = false;
            if (inside(pointerX, pointerY, faceX(), faceY(), FACE_SIZE, FACE_SIZE)) restart(game.layout());
            return true;
        }
        if (button >= 0 && button <= GLFW.GLFW_MOUSE_BUTTON_MIDDLE && (heldButtons & (1 << button)) != 0) {
            heldButtons &= ~(1 << button);
            if (!chordReleased) {
                if (pointerCell >= 0) releaseCell(button);
                chordReleased = chording;
            }
            if (heldButtons == 0) clearCapture();
            return true;
        }
        if (button == 0) dragging = false;
        return os.releaseShortcut(viewport(), x, y, button) || button == 0;
    }

    private void releaseCell(int button) {
        if (os.physical()) {
            if (chording || button == 0 || button == 1 && pointerCell == originCell)
                os.gameInput(this, chording ? "chord" : button == 0 ? "open" : "mark",
                        pointerCell, os.settings.minefieldOption(QUESTIONS) ? 1 : 0);
            return;
        }
        boolean finished = game.finished();
        if (chording) game.chord(pointerCell);
        else if (button == 0) game.reveal(pointerCell);
        else if (button == 1 && pointerCell == originCell) game.mark(pointerCell, os.settings.minefieldOption(QUESTIONS));
        finish(finished);
    }

    private void finish(boolean finished) {
        if (finished || !game.finished()) return;
        boolean won = game.status() == KuaYueMinefield.Status.WON;
        if (os.settings.minefieldOption(SOUNDS)) (won ? KuaYueOsSound.CHIMES : KuaYueOsSound.CHORD).play();
        if (won) save(() -> os.settings.recordMinefieldBest(game.layout().difficulty(), game.seconds(), os.user));
    }

    private void clearCapture() {
        heldButtons = 0;
        originCell = -1;
        chording = chordReleased = facePressed = dragging = false;
        dialogButton = null;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (dialog != null) {
            dialogButton = null;
            if (key == GLFW.GLFW_KEY_ESCAPE || enter && dialog != Dialog.CUSTOM_BOARD) dialog = null;
            else if (dialog == Dialog.CUSTOM_BOARD) {
                if (enter) applyCustom();
                else if (key == GLFW.GLFW_KEY_TAB) {
                    field = Math.floorMod(field + ((modifiers & GLFW.GLFW_MOD_SHIFT) == 0 ? 1 : -1), custom.size());
                    custom.get(field).selectAll();
                } else custom.get(field).keyPressed(minecraft, key, modifiers);
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_F2) restart(game.layout());
        else if (key == GLFW.GLFW_KEY_F1) openDialog(Dialog.HELP);
        else if ((modifiers & GLFW.GLFW_MOD_ALT) != 0 && (key == GLFW.GLFW_KEY_G || key == GLFW.GLFW_KEY_H)) {
            openMenu(key == GLFW.GLFW_KEY_G ? Menu.GAME : Menu.HELP);
        } else if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (menu != null) closeMenu();
            else if (!os.runShortcut(key, modifiers)) onClose();
        } else if (menu != null) {
            if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) menu.step(key == GLFW.GLFW_KEY_UP ? -1 : 1);
            else if (enter) {
                var action = menu.selectedAction();
                closeMenu();
                if (action != null) action.run();
            }
        } else os.runShortcut(key, modifiers);
        return true;
    }

    @Override public boolean charTyped(char codePoint, int modifiers) {
        if (dialog != Dialog.CUSTOM_BOARD) return false;
        if (codePoint >= '0' && codePoint <= '9') custom.get(field).insert(String.valueOf(codePoint));
        return true;
    }

    /** The original menu: a check column on the left and the accelerator on the right. */
    private static final class MineMenu {
        record Item(String label, String shortcut, boolean checked, boolean separator, Runnable action) { }

        static final int ROW = 15, SEPARATOR = 7;
        private final int x, y, width;
        private final List<Item> items;
        private int selected = -1;

        static Item item(String label, Runnable action) {
            return new Item(label, "", false, false, action);
        }

        static Item item(String label, String shortcut, Runnable action) {
            return new Item(label, shortcut, false, false, action);
        }

        static Item checked(String label, boolean checked, Runnable action) {
            return new Item(label, "", checked, false, action);
        }

        static Item separator() {
            return new Item("", "", false, true, null);
        }

        MineMenu(net.minecraft.client.gui.Font font, float x, float y, int bottom, List<Item> items) {
            this.items = List.copyOf(items);
            int widest = items.stream().mapToInt(entry -> font.width(entry.label()) + font.width(entry.shortcut())).max().orElse(0);
            width = Math.clamp(widest + 34, 104, 260);
            this.x = Math.clamp(Math.round(x), 0, KuaYueDesktop.WIDTH - width);
            this.y = Math.clamp(Math.round(y), 0, bottom - height() - 2);
        }

        private int height() {
            int total = 4;
            for (var entry : items) total += entry.separator() ? SEPARATOR : ROW;
            return total;
        }

        private int top(int index) {
            int top = y + 2;
            for (int i = 0; i < index; i++) top += items.get(i).separator() ? SEPARATOR : ROW;
            return top;
        }

        void paint(GuiGraphics graphics, net.minecraft.client.gui.Font font) {
            TrsSkin.rect(graphics, x, y, width, height(), SILVER);
            TrsSkin.raised(graphics, x, y, width, height());
            for (int index = 0; index < items.size(); index++) {
                var entry = items.get(index);
                int rowTop = top(index);
                if (entry.separator()) {
                    TrsSkin.hline(graphics, x + 3, rowTop + 3, width - 6, DARK);
                    TrsSkin.hline(graphics, x + 3, rowTop + 4, width - 6, LIGHT);
                    continue;
                }
                boolean highlight = selected == index && entry.action() != null;
                if (highlight) TrsSkin.rect(graphics, x + 2, rowTop, width - 4, ROW, TrsSkin.NAVY);
                int color = highlight ? TrsSkin.WHITE : TrsSkin.BLACK;
                if (entry.checked()) TrsSkin.textIn(graphics, font, "✓", x + 5, rowTop, ROW, color);
                TrsSkin.textIn(graphics, font, font.plainSubstrByWidth(entry.label(), width - 58), x + 16, rowTop, ROW, color);
                if (!entry.shortcut().isEmpty()) {
                    TrsSkin.textInRight(graphics, font, entry.shortcut(), x + width - 6, rowTop, ROW, color);
                }
            }
        }

        void hover(float mouseX, float mouseY) {
            selected = indexAt(mouseX, mouseY);
        }

        private int indexAt(float mouseX, float mouseY) {
            if (mouseX < x || mouseX >= x + width) return -1;
            for (int index = 0; index < items.size(); index++) {
                var entry = items.get(index);
                if (entry.separator()) continue;
                int rowTop = top(index);
                if (mouseY >= rowTop && mouseY < rowTop + ROW) return index;
            }
            return -1;
        }

        Runnable action(float mouseX, float mouseY) {
            hover(mouseX, mouseY);
            return selectedAction();
        }

        Runnable selectedAction() {
            return selected >= 0 ? items.get(selected).action() : null;
        }

        void step(int direction) {
            int next = selected < 0 && direction < 0 ? 0 : selected;
            for (int i = 0; i < items.size(); i++) {
                next = Math.floorMod(next + direction, items.size());
                if (items.get(next).separator() || items.get(next).action() == null) continue;
                selected = next;
                return;
            }
        }
    }

    @FunctionalInterface
    private interface SaveAction { void run() throws IOException; }

    private void save(SaveAction action) {
        try {
            action.run();
        } catch (IOException e) {
            System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "保存设置失败", e);
        }
    }

    private static boolean inside(float x, float y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }
}
