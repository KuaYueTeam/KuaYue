package cn.kycraft.kuayue.content.booking;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Volatile game boards on one desktop. Window lifetimes, not viewers, own them. */
final class DesktopGames {
    private UUID snakeWindow, mineWindow, active;
    private DesktopSnake snake;
    private KuaYueMinefield mine;

    void follow(CompoundTag desktop) {
        UUID nextSnake = null, nextMine = null;
        int[] layout = null;
        active = null;
        for (var tag : desktop.getList("Windows", Tag.TAG_COMPOUND)) {
            var window = (CompoundTag) tag;
            var mount = window.getUUID("Mount");
            switch (window.getString("Id")) {
                case "kuayue:snake" -> nextSnake = mount;
                case "kuayue:minefield" -> {
                    nextMine = mount;
                    layout = window.getCompound("Navigation").getIntArray("mine.layout");
                }
            }
            if (window.getBoolean("Active")) active = mount;
        }
        if (nextSnake == null) snake = null;
        else if (!nextSnake.equals(snakeWindow)) snake = new DesktopSnake();
        if (nextMine == null) mine = null;
        else if (!nextMine.equals(mineWindow)) {
            var initial = layout(layout);
            mine = new KuaYueMinefield(initial == null ? KuaYueMinefield.Difficulty.BEGINNER.layout() : initial);
        }
        snakeWindow = nextSnake;
        mineWindow = nextMine;
    }

    private static KuaYueMinefield.Layout layout(int[] args) {
        var options = KuaYueMinefield.Difficulty.values();
        if (args == null || args.length != 4 || args[0] < 0 || args[0] >= options.length) return null;
        var choice = options[args[0]];
        if (choice != KuaYueMinefield.Difficulty.CUSTOM) return choice.layout();
        try {
            return new KuaYueMinefield.Layout(choice, args[1], args[2], args[3]);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    boolean input(UUID mount, String key, int[] args) {
        if (!mount.equals(active)) return false;
        if (mount.equals(snakeWindow)) {
            snake.input(key);
            return true;
        }
        if (!mount.equals(mineWindow)) return false;
        if (key.equals("board")) {
            var board = layout(args);
            if (board == null) return false;
            mine = new KuaYueMinefield(board);
        } else if (key.equals("clearQuestions")) mine.clearQuestions();
        else {
            if (args.length != 2 || args[0] < 0 || args[0] >= mine.layout().columns() * mine.layout().rows())
                return false;
            switch (key) {
                case "mark" -> mine.mark(args[0], args[1] != 0);
                case "open" -> mine.reveal(args[0]);
                case "chord" -> mine.chord(args[0]);
                default -> { return false; }
            }
        }
        return true;
    }

    boolean running() { return snake != null && snakeWindow.equals(active) && snake.moving(); }

    boolean tick() { return running() && snake.tick(); }

    void write(CompoundTag target) {
        if (snake != null) target.put(snakeWindow.toString(), snake.view());
        if (mine != null) {
            var board = new CompoundTag();
            mine.write(board);
            target.put(mineWindow.toString(), board);
        }
    }
}
