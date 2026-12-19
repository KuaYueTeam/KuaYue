package cn.kycraft.kuayue.content.booking.client;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;
import java.util.random.RandomGenerator;

final class KuaYueMinefield {
    enum Difficulty {
        BEGINNER("初级", 9, 9, 10), INTERMEDIATE("中级", 16, 16, 40),
        EXPERT("高级", 30, 16, 99), CUSTOM("自定义", 0, 0, 0);

        final String label;
        final int columns, rows, mines;

        Difficulty(String label, int columns, int rows, int mines) {
            this.label = label;
            this.columns = columns;
            this.rows = rows;
            this.mines = mines;
        }

        Layout layout() { return new Layout(this, columns, rows, mines); }
    }

    record Layout(Difficulty difficulty, int columns, int rows, int mines) {
        Layout {
            if (columns < 9 || columns > 30 || rows < 9 || rows > 24 || mines < 10 || mines > maxMines(columns, rows)) {
                throw new IllegalArgumentException("无效的棋盘大小或雷数");
            }
        }
        static int maxMines(int columns, int rows) { return (columns - 1) * (rows - 1); }
    }

    enum Option {
        QUESTIONS("问号标记", true), COLORS("数字颜色", true), SOUNDS("游戏音效", false);

        final String label;
        final boolean defaultValue;
        Option(String label, boolean defaultValue) {
            this.label = label;
            this.defaultValue = defaultValue;
        }
    }

    enum Status { READY, PLAYING, WON, LOST }
    enum Cover { CLOSED, FLAGGED, QUESTION, OPEN }
    record BestTime(int seconds, String player) {}

    private final Layout layout;
    private final RandomGenerator random;
    private final LongSupplier clock;
    private final Cover[] cover;
    private final boolean[] mines;
    private final int[] counts;
    private Status status = Status.READY;
    private int flagCount;
    private int opened;
    private int detonated = -1;
    private long startTime;
    private int finalSeconds;

    KuaYueMinefield(Layout layout) {
        this(layout, ThreadLocalRandom.current(), System::nanoTime);
    }

    KuaYueMinefield(Layout layout, RandomGenerator random, LongSupplier clock) {
        this.layout = layout;
        this.random = random;
        this.clock = clock;
        int size = layout.columns() * layout.rows();
        cover = new Cover[size];
        Arrays.fill(cover, Cover.CLOSED);
        mines = new boolean[size];
        counts = new int[size];
    }

    Layout layout() { return layout; }
    Status status() { return status; }
    Cover cover(int cell) { return cover[cell]; }
    boolean mine(int cell) { return mines[cell]; }
    int adjacent(int cell) { return counts[cell]; }
    int detonated() { return detonated; }
    int remaining() { return layout.mines() - flagCount; }
    boolean finished() { return status == Status.WON || status == Status.LOST; }
    int seconds() { return status == Status.PLAYING ? elapsedSeconds() : finalSeconds; }

    private int elapsedSeconds() {
        return (int) Math.clamp((clock.getAsLong() - startTime) / 1_000_000_000L, 0, 999);
    }

    boolean neighboring(int first, int second) {
        int width = layout.columns();
        return first != second && Math.abs(first % width - second % width) <= 1
                && Math.abs(first / width - second / width) <= 1;
    }

    void mark(int cell, boolean questions) {
        if (finished()) return;
        switch (cover[cell]) {
            case CLOSED -> { cover[cell] = Cover.FLAGGED; flagCount++; }
            case FLAGGED -> { cover[cell] = questions ? Cover.QUESTION : Cover.CLOSED; flagCount--; }
            case QUESTION -> cover[cell] = Cover.CLOSED;
            case OPEN -> {}
        }
    }

    void clearQuestions() {
        for (int i = 0; i < cover.length; i++) if (cover[i] == Cover.QUESTION) cover[i] = Cover.CLOSED;
    }

    void reveal(int cell) {
        if (finished() || cover[cell] == Cover.FLAGGED || cover[cell] == Cover.OPEN) return;
        if (status == Status.READY) {
            placeMines(cell);
            startTime = clock.getAsLong();
            status = Status.PLAYING;
        }
        expose(cell);
        checkWin();
    }

    void chord(int cell) {
        if (status != Status.PLAYING || cover[cell] != Cover.OPEN || counts[cell] == 0) return;
        int[] neighbors = neighbors(cell);
        int flags = 0;
        for (int neighbor : neighbors) if (cover[neighbor] == Cover.FLAGGED) flags++;
        if (flags != counts[cell]) return;
        for (int neighbor : neighbors) {
            expose(neighbor);
            if (finished()) return;
        }
        checkWin();
    }

    private int[] neighbors(int cell) {
        int width = layout.columns();
        int column = cell % width, row = cell / width;
        int[] result = new int[8];
        int length = 0;
        for (int y = Math.max(0, row - 1); y <= Math.min(layout.rows() - 1, row + 1); y++) {
            for (int x = Math.max(0, column - 1); x <= Math.min(width - 1, column + 1); x++) {
                int candidate = y * width + x;
                if (candidate != cell) result[length++] = candidate;
            }
        }
        return Arrays.copyOf(result, length);
    }

    private void placeMines(int first) {
        int[] candidates = new int[cover.length - 1];
        int index = 0;
        for (int cell = 0; cell < cover.length; cell++) if (cell != first) candidates[index++] = cell;
        for (int i = 0; i < layout.mines(); i++) {
            int pick = random.nextInt(i, candidates.length);
            int mine = candidates[pick];
            candidates[pick] = candidates[i];
            mines[mine] = true;
            for (int neighbor : neighbors(mine)) counts[neighbor]++;
        }
    }

    private void expose(int cell) {
        if (cover[cell] == Cover.FLAGGED || cover[cell] == Cover.OPEN) return;
        if (mines[cell]) {
            detonated = cell;
            finalSeconds = elapsedSeconds();
            status = Status.LOST;
            return;
        }
        var empty = new ArrayDeque<Integer>();
        openSafeCell(cell, empty);
        while (!empty.isEmpty()) {
            for (int neighbor : neighbors(empty.removeFirst())) {
                if (cover[neighbor] == Cover.CLOSED || cover[neighbor] == Cover.QUESTION) openSafeCell(neighbor, empty);
            }
        }
    }

    private void openSafeCell(int cell, ArrayDeque<Integer> empty) {
        cover[cell] = Cover.OPEN;
        opened++;
        if (counts[cell] == 0) empty.addLast(cell);
    }

    private void checkWin() {
        if (status != Status.PLAYING || opened != cover.length - layout.mines()) return;
        finalSeconds = elapsedSeconds();
        status = Status.WON;
        for (int i = 0; i < cover.length; i++) if (mines[i]) cover[i] = Cover.FLAGGED;
        flagCount = layout.mines();
    }
}
