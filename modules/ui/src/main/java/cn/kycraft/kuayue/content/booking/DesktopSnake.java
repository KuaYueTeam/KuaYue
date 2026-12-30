package cn.kycraft.kuayue.content.booking;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.nbt.CompoundTag;

/** One running board per desktop, advanced locally only for a preview. */
public final class DesktopSnake {
    private static final int SNAKE_COLUMNS = 24, SNAKE_ROWS = 16;
    private record Cell(int x, int y) {
        Cell offset(Cell direction) { return new Cell(x + direction.x, y + direction.y); }
    }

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

    /** Begin with a stationary three-cell snake. */
    public DesktopSnake() { restart(); }

    /** Whether this board needs another scheduled tick. */
    public boolean moving() { return running && !finished; }

    /** Apply one key press without advancing time. */
    public void input(String key) {
        if (key.equals("restart")) { restart(); return; }
        if (key.equals("toggle")) {
            if (finished) restart();
            running = !running;
            if (running) started = true;
            return;
        }
        Cell turn = switch (key) {
            case "up" -> new Cell(0,-1);
            case "down" -> new Cell(0,1);
            case "left" -> new Cell(-1,0);
            case "right" -> new Cell(1,0);
            default -> null;
        };
        if (!finished && turn != null && (turn.x != -direction.x || turn.y != -direction.y)) nextDirection = turn;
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

    /** Advance one logical tick and report whether a new frame is due. */
    public boolean tick() {
        if (finished || !running || ++moveTicks < Math.max(2, 6 - score / 5)) return false;
        moveTicks = 0;
        direction = nextDirection;
        Cell head = snake.getFirst().offset(direction);
        boolean eats = head.equals(food);
        boolean hitsBody = snake.contains(head) && (eats || !head.equals(snake.getLast()));
        if (head.x < 0 || head.x >= SNAKE_COLUMNS || head.y < 0 || head.y >= SNAKE_ROWS || hitsBody) {
            finished = true;
            return true;
        }
        if (!eats) snake.removeLast();
        snake.addFirst(head);
        if (eats) {
            score++;
            placeFood();
        }
        return true;
    }

    /** Build an independent copy of the current display. */
    public CompoundTag view() {
        var tag = new CompoundTag();
        tag.putIntArray("Snake", snake.stream().mapToInt(c -> c.y * SNAKE_COLUMNS + c.x).toArray());
        tag.putInt("Food", food == null ? -1 : food.y * SNAKE_COLUMNS + food.x);
        tag.putInt("X", direction.x);
        tag.putInt("Y", direction.y);
        tag.putBoolean("Finished", finished);
        tag.putBoolean("Won", won);
        tag.putBoolean("Running", running);
        tag.putBoolean("Started", started);
        tag.putInt("Score", score);
        return tag;
    }
}
