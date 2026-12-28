package cn.kycraft.kuayue.content.creative_tab;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * File-system helpers shared by the client and server sides of the creative tab's
 * quick-acquire Create schematic item.
 *
 * <p>The client writes packed blueprint bytes to Create's client schematic directory so the
 * schematic preview can render, while the server writes the same bytes to the uploading
 * player's directory under Create's uploaded schematic directory and creates the item stack
 * from that server-side file.</p>
 */
public final class CreativeSchematicFiles {

    private static final Logger LOGGER = LoggerFactory.getLogger(CreativeSchematicFiles.class);

    private CreativeSchematicFiles() {
    }

    /**
     * Sanitizes a player name into a single directory name below Create's uploaded schematic
     * directory. Falls back to {@code "player"} when no usable name is supplied.
     *
     * @param playerName the raw player profile name, or {@code null}
     * @return a non-empty directory name containing only {@code [A-Za-z0-9_.-]}
     */
    public static String sanitizeOwner(@Nullable String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return "player";
        }
        String sanitized = playerName.replaceAll("[^A-Za-z0-9_.-]", "_");
        return sanitized.isEmpty() ? "player" : sanitized;
    }

    /**
     * Normalizes a packed blueprint path into a relative schematic file name and rejects
     * absolute or parent-traversing paths.
     *
     * @param path relative blueprint path, stored with {@code /} separators
     * @return a normalized relative file name, or {@code null} when it is empty or contains an
     *         empty, {@code "."}, or {@code ".."} segment
     */
    @Nullable
    public static String normalizeFileName(@Nullable String path) {
        if (path == null) {
            return null;
        }
        String normalized = path.trim().replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.isEmpty()) {
            return null;
        }
        for (String segment : normalized.split("/")) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return null;
            }
        }
        return normalized;
    }

    /**
     * Writes {@code bytes} to {@code target} unless the file already contains the same bytes,
     * creating parent directories as needed. Refuses targets outside {@code base}.
     *
     * @param base   normalized root directory the target must stay inside
     * @param target normalized target file path
     * @param bytes  packed schematic bytes to write
     * @return {@code true} when the target already had identical bytes or was written
     *         successfully; {@code false} when the path was refused or writing failed
     */
    public static boolean writeIfNeeded(Path base, Path target, byte[] bytes) {
        if (!target.startsWith(base)) {
            LOGGER.warn("Refusing to write quick schematic outside {}: {}", base, target);
            return false;
        }
        try {
            if (Files.isRegularFile(target)
                    && Files.size(target) == bytes.length
                    && Arrays.equals(Files.readAllBytes(target), bytes)) {
                return true;
            }
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(target, bytes);
            return true;
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Unable to write quick schematic file {}", target, failure);
            return false;
        }
    }
}
