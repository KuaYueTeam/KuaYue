package cn.kycraft.kuayue.content.booking;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;
import java.util.random.RandomGenerator;

/** Minefield rules for a physical computer or an offline desktop preview. */
public final class KuaYueMinefield {
    /** Preset board sizes and the custom layout option. */
    public enum Difficulty {
        BEGINNER("初级", 9, 9, 10), INTERMEDIATE("中级", 16, 16, 40),
        EXPERT("高级", 30, 16, 99), CUSTOM("自定义", 0, 0, 0);

        public final String label;
        final int columns, rows, mines;

        Difficulty(String label, int columns, int rows, int mines) {
            this.label = label;
            this.columns = columns;
            this.rows = rows;
            this.mines = mines;
        }

        /** Build the preset layout. Custom boards supply their own dimensions. */
        public Layout layout() { return new Layout(this, columns, rows, mines); }
    }

    /** Validated dimensions and mine count for one board. */
    public record Layout(Difficulty difficulty, int columns, int rows, int mines) {
        public Layout {
            if (columns < 9 || columns > 30 || rows < 9 || rows > 24 || mines < 10 || mines > maxMines(columns, rows)) {
                throw new IllegalArgumentException("无效的棋盘大小或雷数");
            }
        }
        /** Upper bound for a custom board of the given size. */
        public static int maxMines(int columns, int rows) { return (columns - 1) * (rows - 1); }
    }

    /** Local display and input preferences. */
    public enum Option {
        QUESTIONS("问号标记", true), COLORS("数字颜色", true), SOUNDS("游戏音效", false);

        public final String label;
        public final boolean defaultValue;
        Option(String label, boolean defaultValue) {
            this.label = label;
            this.defaultValue = defaultValue;
        }
    }

    /** Lifecycle of a board, starting before the first reveal. */
    public enum Status { READY, PLAYING, WON, LOST }
    /** Visible state of one square. */
    public enum Cover { CLOSED, FLAGGED, QUESTION, OPEN }
    /** A local best time attributed to the player who completed the board. */
    public record BestTime(int seconds, String player) {}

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

    /** Create an unopened board. Mine placement is deferred until the first reveal. */
    public KuaYueMinefield(Layout layout) {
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

    /** Return this board’s dimensions and difficulty. */
    public Layout layout() { return layout; }
    /** Return the current play state. */
    public Status status() { return status; }
    /** Return the exposed cover state at a row-major cell index. */
    public Cover cover(int cell) { return cover[cell]; }
    /** Check for a mine. Display copies hide mine locations until the game ends. */
    public boolean mine(int cell) { return mines[cell]; }
    /** Return the adjacent mine count for a revealed cell. */
    public int adjacent(int cell) { return counts[cell]; }
    /** Return the triggering cell index or -1 if no mine exploded. */
    public int detonated() { return detonated; }
    /** Return the mine counter, including any excess flags. */
    public int remaining() { return layout.mines() - flagCount; }
    /** Return whether no more moves can be made. */
    public boolean finished() { return status == Status.WON || status == Status.LOST; }
    /** Return the elapsed seconds shown on the three-digit counter. */
    public int seconds() { return status == Status.PLAYING ? elapsedSeconds() : finalSeconds; }

    private int elapsedSeconds() {
        return (int) Math.clamp((clock.getAsLong() - startTime) / 1_000_000_000L, 0, 999);
    }

    /** Check whether distinct cells touch along an edge or corner. */
    public boolean neighboring(int first, int second) {
        int width = layout.columns();
        return first != second && Math.abs(first % width - second % width) <= 1
                && Math.abs(first / width - second / width) <= 1;
    }

    /** Cycle through flags and optional question marks on a covered cell. */
    public void mark(int cell, boolean questions) {
        if (finished()) return;
        switch (cover[cell]) {
            case CLOSED -> { cover[cell] = Cover.FLAGGED; flagCount++; }
            case FLAGGED -> { cover[cell] = questions ? Cover.QUESTION : Cover.CLOSED; flagCount--; }
            case QUESTION -> cover[cell] = Cover.CLOSED;
            case OPEN -> {}
        }
    }

    /** Remove question marks when that input option is disabled. */
    public void clearQuestions() {
        for (int i = 0; i < cover.length; i++) if (cover[i] == Cover.QUESTION) cover[i] = Cover.CLOSED;
    }

    /** Open a cell on a playable board, expanding connected blank areas. */
    public void reveal(int cell) {
        if (finished() || cover[cell] == Cover.FLAGGED || cover[cell] == Cover.OPEN) return;
        if (status == Status.READY) {
            placeMines(cell);
            startTime = clock.getAsLong();
            status = Status.PLAYING;
        }
        expose(cell);
        checkWin();
    }

    /** Open adjoining cells if the flag count matches this revealed number. */
    public void chord(int cell) {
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

    void write(net.minecraft.nbt.CompoundTag view) {
        view.putIntArray("Layout", new int[]{layout.difficulty().ordinal(), layout.columns(), layout.rows(), layout.mines()});
        view.putInt("Status", status.ordinal());
        view.putInt("Detonated", detonated);
        view.putInt("Elapsed", seconds());
        int[] shown = new int[cover.length];
        for (int i = 0; i < shown.length; i++) {
            shown[i] = cover[i].ordinal();
            if (cover[i] == Cover.OPEN) shown[i] |= counts[i] << 4;
            if (finished() && mines[i]) shown[i] |= 256;
        }
        view.putIntArray("Cells", shown);
    }

    /** Build a display copy from public cells only. No hidden mines are distributed during play. */
    public static KuaYueMinefield read(net.minecraft.nbt.CompoundTag view) {
        int[] dims = view.getIntArray("Layout");
        var game = new KuaYueMinefield(new Layout(Difficulty.values()[dims[0]], dims[1], dims[2], dims[3]));
        game.status = Status.values()[view.getInt("Status")];
        game.detonated = view.getInt("Detonated");
        game.finalSeconds = view.getInt("Elapsed");
        game.startTime = game.clock.getAsLong() - game.finalSeconds * 1_000_000_000L;
        int[] cells = view.getIntArray("Cells");
        for (int i = 0; i < cells.length; i++) {
            game.cover[i] = Cover.values()[cells[i] & 15];
            if (game.cover[i] == Cover.FLAGGED) game.flagCount++;
            game.counts[i] = (cells[i] >> 4) & 15;
            game.mines[i] = (cells[i] & 256) != 0;
        }
        return game;
    }
}
