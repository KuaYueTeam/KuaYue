package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;

final class DesktopGameScreen extends Screen implements KuaYueOsSession.Window {
    private static final int W = 306;
    private static final int H = 267;
    private static final int SNAKE_COLUMNS = 24;
    private static final int SNAKE_ROWS = 16;
    private static final int SNAKE_TILE = 11;
    private static final int BOARD_WIDTH = SNAKE_COLUMNS * SNAKE_TILE;
    private static final int BOARD_HEIGHT = SNAKE_ROWS * SNAKE_TILE;
    private static final int BOARD_X = (W - BOARD_WIDTH) / 2;
    private static final int BOARD_Y = 65;
    private static final int LCD_INK = 0xFF263821;
    private static final int BODY_SHADOW = 0xFF2D462B;
    private static final int BODY_LIGHT = 0xFF53704A;
    private static final int CONTROLS_Y = 32, CONTROL_HEIGHT = 20;
    private static final int PLAY_X = 161, PLAY_WIDTH = 69, RESET_X = 235, RESET_WIDTH = 50;

    private record Cell(int x, int y) {
        Cell offset(Cell direction) { return new Cell(x + direction.x, y + direction.y); }
    }

    private final KuaYueOsSession os;
    private final KuaYueOsSession.Program program;
    private final KuaYueDesktop.WindowBounds bounds = new KuaYueDesktop.WindowBounds();
    private KuaYueDesktop.Viewport layout;
    private final ArrayDeque<Cell> snake = new ArrayDeque<>();
    private boolean finished;
    private boolean won;
    private boolean running;
    private boolean started;
    private int moveTicks;
    private int score;
    private Cell food;
    private Cell direction;
    private Cell nextDirection;
    private boolean dragging;
    private TrsSkin.ButtonPress press;
    private float pointerX, pointerY;
    private double dragX;
    private double dragY;

    DesktopGameScreen(KuaYueOsSession os, KuaYueOsSession.Program program) {
        super(Component.literal(program.title()));
        this.os = os;
        this.program = program;
        restart();
    }

    private void restart() {
        finished = won = running = started = false;
        moveTicks = score = 0;
        snake.clear();
        for (int x = 8; x >= 6; x--) snake.addLast(new Cell(x, 8));
        direction = nextDirection = new Cell(1, 0);
        placeFood();
    }

    private void placeFood() {
        var free = new ArrayList<Cell>();
        for (int y = 0; y < SNAKE_ROWS; y++) {
            for (int x = 0; x < SNAKE_COLUMNS; x++) {
                var cell = new Cell(x, y);
                if (!snake.contains(cell)) free.add(cell);
            }
        }
        if (free.isEmpty()) {
            finished = won = true;
            food = null;
        } else food = free.get(ThreadLocalRandom.current().nextInt(free.size()));
    }

    @Override public void tick() {
        if (finished || !running || ++moveTicks < Math.max(2, 6 - score / 5)) return;
        moveTicks = 0;
        direction = nextDirection;
        Cell head = snake.getFirst().offset(direction);
        boolean eats = head.equals(food);
        boolean hitsBody = snake.contains(head) && (eats || !head.equals(snake.getLast()));
        if (head.x < 0 || head.x >= SNAKE_COLUMNS || head.y < 0 || head.y >= SNAKE_ROWS || hitsBody) {
            finished = true;
            return;
        }
        if (!eats) snake.removeLast();
        snake.addFirst(head);
        if (eats) {
            score++;
            placeFood();
        }
    }

    @Override protected void init() {
        dragging = false;
        press = null;
        var viewport = viewport();
        if (!viewport.equals(layout)) {
            layout = viewport;
            bounds.layout(viewport, 0, 0, W, H);
        }
    }

    private KuaYueDesktop.Viewport viewport() { return KuaYueDesktop.viewport(width, height); }

    private float windowScale() {
        if (!bounds.maximized()) return bounds.scaleX();
        return layout.scale() * Math.min(KuaYueDesktop.WIDTH / (float) W,
                (KuaYueDesktop.HEIGHT - KuaYueDesktop.TASKBAR_HEIGHT) / (float) H);
    }

    private float windowX() {
        return bounds.maximized()
                ? layout.x() + Math.max(0, KuaYueDesktop.WIDTH * layout.scale() - W * windowScale()) / 2
                : bounds.x();
    }

    private float windowY() {
        return bounds.maximized()
                ? layout.y() + Math.max(0, (KuaYueDesktop.HEIGHT - KuaYueDesktop.TASKBAR_HEIGHT) * layout.scale() - H * windowScale()) / 2
                : bounds.y();
    }

    private float localX(double x) { return (float) ((x - windowX()) / windowScale()); }
    private float localY(double y) { return (float) ((y - windowY()) / windowScale()); }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() { os.close(program); }

    @Override public boolean containsWindowPoint(double x, double y) {
        return bounds.ready() && inside(localX(x), localY(y), 0, 0, W, H);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        KuaYueDesktop.paintBehindWindow(g, font, width, height, os, program);
        pointerX = localX(mouseX);
        pointerY = localY(mouseY);
        paintWindow(g, true);
    }

    @Override public void paintWindow(GuiGraphics g, boolean active) {
        if (!bounds.ready()) return;
        viewport().clipWorkArea(g);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(windowX(), windowY(), active ? 200 : 0);
        pose.scale(windowScale(), windowScale(), 1);
        TrsSkin.windowChrome(g, 0, 0, W, H);
        TrsSkin.titleBar(g, 3, 3, W - 6, 17, active);
        paintTitleIcon(g);
        TrsSkin.textIn(g, font, program.title(), 24, 3, 17, TrsSkin.WHITE);
        KuaYueDesktop.paintWindowButtons(g, font, W, bounds.maximized());
        TrsSkin.closeButton(g, W - 17, 6, 12, 11, false);
        paintDashboard(g, active);
        paintSnake(g);
        TrsSkin.textCentered(g, font, "方向键 / WASD 移动     空格开始或暂停", W / 2f, 251, TrsSkin.SILVER_DARKER);
        pose.popPose();
        g.disableScissor();
    }

    private static void paintTitleIcon(GuiGraphics g) {
        TrsSkin.rect(g, 8, 6, 12, 11, BODY_SHADOW);
        TrsSkin.outline(g, 8, 6, 12, 11, 0xFFAEC49A);
        int green = 0xFFBBD68F;
        TrsSkin.hline(g, 10, 13, 6, green);
        TrsSkin.vline(g, 15, 9, 5, green);
        TrsSkin.hline(g, 15, 9, 3, green);
    }

    private void paintDashboard(GuiGraphics g, boolean active) {
        TrsSkin.sunken(g, BOARD_X - 1, 29, 131, 26);
        TrsSkin.rect(g, BOARD_X, 30, 129, 24, 0xFF34442F);
        TrsSkin.textIn(g, font, "得分", BOARD_X + 8, 30, 24, 0xFFAFC69F);
        TrsSkin.textInRight(g, font, Integer.toString(score), BOARD_X + 117, 30, 24, 0xFFE6F4CA);
        TrsSkin.button(g, font, finished ? "再来一局" : running ? "暂停" : started ? "继续" : "开始",
                PLAY_X, CONTROLS_Y, PLAY_WIDTH, CONTROL_HEIGHT, true, pressed(active, PLAY_X));
        TrsSkin.button(g, font, "重开", RESET_X, CONTROLS_Y, RESET_WIDTH, CONTROL_HEIGHT,
                true, pressed(active, RESET_X));
    }

    private boolean pressed(boolean active, int x) {
        return active && press != null && press.drawsPressed(x, CONTROLS_Y, pointerX, pointerY);
    }

    private void paintSnake(GuiGraphics g) {
        TrsSkin.sunken(g, BOARD_X - 4, BOARD_Y - 4, BOARD_WIDTH + 8, BOARD_HEIGHT + 8);
        TrsSkin.outline(g, BOARD_X - 2, BOARD_Y - 2, BOARD_WIDTH + 4, BOARD_HEIGHT + 4, 0xFF708165);
        TrsSkin.rect(g, BOARD_X, BOARD_Y, BOARD_WIDTH, BOARD_HEIGHT, 0xFFD3DEAD);
        for (int row = 0; row < SNAKE_ROWS; row++) {
            for (int col = 0; col < SNAKE_COLUMNS; col++) {
                TrsSkin.rect(g, BOARD_X + col * SNAKE_TILE + 5, BOARD_Y + row * SNAKE_TILE + 5, 1, 1, 0xFFBAC899);
            }
        }
        Cell previous = null;
        for (Cell cell : snake) {
            if (previous != null) paintJoint(g, previous, cell);
            paintSegment(g, cell);
            previous = cell;
        }
        paintEyes(g);
        if (food != null) paintFood(g, food);
        if (finished || !running) paintStatus(g);
    }

    private static int cellX(Cell cell) { return BOARD_X + cell.x * SNAKE_TILE; }
    private static int cellY(Cell cell) { return BOARD_Y + cell.y * SNAKE_TILE; }

    private static void paintJoint(GuiGraphics g, Cell first, Cell second) {
        int x = Math.min(cellX(first), cellX(second)), y = Math.min(cellY(first), cellY(second));
        if (first.y == second.y) TrsSkin.rect(g, x + SNAKE_TILE - 4, y + 3, 8, 5, BODY_SHADOW);
        else TrsSkin.rect(g, x + 3, y + SNAKE_TILE - 4, 5, 8, BODY_SHADOW);
    }

    private void paintSegment(GuiGraphics g, Cell cell) {
        int x = cellX(cell), y = cellY(cell);
        int inset = cell.equals(snake.getFirst()) ? 1 : cell.equals(snake.getLast()) ? 3 : 2;
        int size = SNAKE_TILE - inset * 2;
        TrsSkin.rect(g, x + inset, y + inset, size, size, BODY_SHADOW);
        TrsSkin.rect(g, x + inset + 1, y + inset + 1, size - 2, size - 2, BODY_LIGHT);
    }

    private void paintEyes(GuiGraphics g) {
        int x = cellX(snake.getFirst()) + 5 + direction.x * 2;
        int y = cellY(snake.getFirst()) + 5 + direction.y * 2;
        int dx = direction.y * 2, dy = direction.x * 2;
        TrsSkin.rect(g, x - dx, y - dy, 1, 1, 0xFFF4F5DC);
        TrsSkin.rect(g, x + dx, y + dy, 1, 1, 0xFFF4F5DC);
    }

    private static void paintFood(GuiGraphics g, Cell cell) {
        int x = cellX(cell), y = cellY(cell);
        TrsSkin.rect(g, x + 5, y + 1, 1, 3, BODY_SHADOW);
        TrsSkin.rect(g, x + 6, y + 1, 2, 1, BODY_LIGHT);
        TrsSkin.rect(g, x + 2, y + 4, 7, 4, 0xFF8D3F29);
        TrsSkin.rect(g, x + 3, y + 3, 5, 6, 0xFF8D3F29);
        TrsSkin.rect(g, x + 3, y + 4, 4, 3, 0xFFD48249);
        TrsSkin.rect(g, x + 3, y + 4, 1, 1, 0xFFF7D18C);
    }

    private void paintStatus(GuiGraphics g) {
        int top = BOARD_Y + 19, left = (W - 144) / 2;
        TrsSkin.rect(g, left, top, 144, 35, 0xFFF0F1CB);
        TrsSkin.outline(g, left, top, 144, 35, 0xFF687954);
        TrsSkin.textInCentered(g, font, finished ? (won ? "棋盘已填满" : "游戏结束") : started ? "已暂停" : "准备开始",
                W / 2f, top + 2, 15, LCD_INK);
        TrsSkin.textInCentered(g, font, finished ? "点击「再来一局」" : "按空格键",
                W / 2f, top + 17, 14, LCD_INK);
    }

    private void playOrPause() {
        if (finished) restart();
        running = !running;
        if (running) started = true;
    }

    @Override public boolean mouseClicked(double rawX, double rawY, int button) {
        if (press != null) return true;
        var viewport = viewport();
        if (button == 0 && viewport.handleTaskbar(os, rawX, rawY)) return true;
        if (button == 1 && os.desktopRightClick(viewport, rawX, rawY)) return true;
        if (!viewport.insideWorkArea(rawX, rawY)) return true;
        if (!containsWindowPoint(rawX, rawY)) {
            if (button == 0) os.clickDesktop(viewport, rawX, rawY);
            return true;
        }
        os.clearShortcutClick();
        float x = localX(rawX);
        float y = localY(rawY);
        if (button == 0) {
            if (inside(x, y, W - 17, 6, 12, 11)) onClose();
            else if (inside(x, y, W - 41, 6, 12, 11)) os.minimize(program);
            else if (inside(x, y, W - 29, 6, 12, 11)) bounds.toggleMaximized();
            else if (inside(x, y, PLAY_X, CONTROLS_Y, PLAY_WIDTH, CONTROL_HEIGHT))
                press = new TrsSkin.ButtonPress(PLAY_X, CONTROLS_Y, PLAY_WIDTH, CONTROL_HEIGHT, this::playOrPause);
            else if (inside(x, y, RESET_X, CONTROLS_Y, RESET_WIDTH, CONTROL_HEIGHT))
                press = new TrsSkin.ButtonPress(RESET_X, CONTROLS_Y, RESET_WIDTH, CONTROL_HEIGHT, this::restart);
            else if (!bounds.maximized() && inside(x, y, 3, 3, W - 6, 17)) {
                dragging = true;
                dragX = rawX - bounds.x();
                dragY = rawY - bounds.y();
            }
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (!os.dragShortcut(viewport(), x, y, button) && button == 0 && dragging) bounds.move(x - dragX, y - dragY);
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == 0 && press != null) {
            var buttonPress = press;
            press = null;
            if (buttonPress.contains(localX(x), localY(y))) buttonPress.action().run();
            return true;
        }
        if (button == 0) dragging = false;
        return os.releaseShortcut(viewport(), x, y, button) || button == 0;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (os.runShortcut(key, mods)) return true;
        if (key == GLFW.GLFW_KEY_ESCAPE) onClose();
        else if (key == GLFW.GLFW_KEY_SPACE && !finished) playOrPause();
        else if (!finished) {
            Cell turn = switch (key) {
                case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W -> new Cell(0, -1);
                case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S -> new Cell(0, 1);
                case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A -> new Cell(-1, 0);
                case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D -> new Cell(1, 0);
                default -> null;
            };
            if (turn != null && (turn.x != -direction.x || turn.y != -direction.y)) nextDirection = turn;
        }
        return true;
    }

    private static boolean inside(float x, float y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }
}
