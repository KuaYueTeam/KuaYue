package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.KuaYueMinefield;

import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/** Configuration for the simulated OS, shared by accounts in this Minecraft instance. */
final class KuaYueOsSettings {
    enum Feature {
        SOUNDS("系统音效", "播放 KuaYueOS 的登录、关机和操作提示音"),
        WALLPAPER("桌面壁纸", "显示个性化设置中选中的壁纸"),
        GAMES("内置游戏", "开放扫雷和贪吃蛇");

        final String label;
        final String description;

        Feature(String label, String description) {
            this.label = label;
            this.description = description;
        }
    }

    private static final class Instance {
        static final KuaYueOsSettings SETTINGS = new KuaYueOsSettings(Minecraft.getInstance().gameDirectory.toPath()
                .resolve("config/kuayueos2000/system.properties"));
    }

    static KuaYueOsSettings current() { return Instance.SETTINGS; }

    private final Path file;
    private Properties values = new Properties();

    KuaYueOsSettings(Path file) {
        this.file = file;
        if (!Files.exists(file)) return;
        try (var input = Files.newInputStream(file)) {
            var loaded = new Properties();
            loaded.load(input);
            values = loaded;
        } catch (IOException | IllegalArgumentException e) {
            System.getLogger(KuaYueOsSettings.class.getName()).log(System.Logger.Level.WARNING,
                    "Cannot read KuaYueOS settings", e);
        }
    }

    KuaYueBootMode bootMode() {
        try {
            return KuaYueBootMode.valueOf(values.getProperty("boot.mode", KuaYueBootMode.FAST.name()));
        } catch (IllegalArgumentException e) {
            return KuaYueBootMode.FAST;
        }
    }

    void setBootMode(KuaYueBootMode mode) throws IOException {
        set("boot.mode", mode.name());
    }

    /**
     * Optional override for testing the STOP screen, e.g. {@code boot.stop=BOOT_DEVICE} or
     * {@code boot.stop=7B} in {@code system.properties}. The next boot stops with that code and the
     * key stays in the file until it is removed.
     */
    KuaYueStopCode forcedStop() {
        String name = values.getProperty("boot.stop", "").trim();
        if (name.isEmpty()) return null;
        if ("any".equalsIgnoreCase(name)) {
            var codes = KuaYueStopCode.values();
            return codes[java.util.concurrent.ThreadLocalRandom.current().nextInt(codes.length)];
        }
        String upper = name.toUpperCase(java.util.Locale.ROOT);
        for (var code : KuaYueStopCode.values()) {
            if (code.name().equals(upper) || code.number.equalsIgnoreCase(name) || code.number.endsWith(upper)) {
                return code;
            }
        }
        System.getLogger(KuaYueOsSettings.class.getName()).log(System.Logger.Level.WARNING,
                "Unknown boot.stop value: " + name);
        return null;
    }

    boolean enabled(Feature feature) {
        return !"false".equalsIgnoreCase(values.getProperty("feature." + feature.name()));
    }

    void setEnabled(Feature feature, boolean enabled) throws IOException {
        set("feature." + feature.name(), Boolean.toString(enabled));
    }

    boolean installed(String programId) {
        return !"false".equalsIgnoreCase(values.getProperty("application." + programId));
    }

    void setInstalled(String programId, boolean installed) throws IOException {
        set("application." + programId, Boolean.toString(installed));
    }

    KuaYueMinefield.Layout minefieldLayout() {
        try {
            String[] fields = values.getProperty("minefield.board", "BEGINNER").split(",", -1);
            var difficulty = KuaYueMinefield.Difficulty.valueOf(fields[0]);
            if (difficulty != KuaYueMinefield.Difficulty.CUSTOM) return difficulty.layout();
            if (fields.length == 4) {
                return new KuaYueMinefield.Layout(difficulty, Integer.parseInt(fields[1]),
                        Integer.parseInt(fields[2]), Integer.parseInt(fields[3]));
            }
        } catch (IllegalArgumentException ignored) {
            // Keep the default board when an existing configuration is malformed.
        }
        return KuaYueMinefield.Difficulty.BEGINNER.layout();
    }

    void setMinefieldLayout(KuaYueMinefield.Layout board) throws IOException {
        set("minefield.board", board.difficulty() == KuaYueMinefield.Difficulty.CUSTOM
                ? "CUSTOM," + board.columns() + "," + board.rows() + "," + board.mines()
                : board.difficulty().name());
    }

    boolean minefieldOption(KuaYueMinefield.Option option) {
        return Boolean.parseBoolean(values.getProperty("minefield.option." + option.name(),
                Boolean.toString(option.defaultValue)));
    }

    void setMinefieldOption(KuaYueMinefield.Option option, boolean enabled) throws IOException {
        set("minefield.option." + option.name(), Boolean.toString(enabled));
    }

    KuaYueMinefield.BestTime minefieldBest(KuaYueMinefield.Difficulty difficulty) {
        String[] record = values.getProperty("minefield.best." + difficulty.name(), "").split(",", 2);
        if (record.length < 2) return null;
        try {
            int seconds = Integer.parseInt(record[0]);
            return seconds >= 0 && seconds <= 999 ? new KuaYueMinefield.BestTime(seconds, record[1]) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    void recordMinefieldBest(KuaYueMinefield.Difficulty difficulty, int seconds, String player) throws IOException {
        if (difficulty == KuaYueMinefield.Difficulty.CUSTOM) return;
        var best = minefieldBest(difficulty);
        if (best == null || seconds < best.seconds()) set("minefield.best." + difficulty.name(), seconds + "," + player);
    }

    private void set(String key, String value) throws IOException {
        if (value.equals(values.getProperty(key))) return;
        var next = new Properties();
        next.putAll(values);
        next.setProperty(key, value);
        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "system-", ".tmp");
        try {
            try (var output = Files.newOutputStream(temporary)) {
                next.store(output, "KuaYueOS2000");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            values = next;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
