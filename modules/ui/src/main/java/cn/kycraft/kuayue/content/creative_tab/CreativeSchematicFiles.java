package cn.kycraft.kuayue.content.creative_tab;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;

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
    private static final String QUICK_SCHEMATIC_PREFIX = "kuayue_";
    private static final int QUICK_SCHEMATIC_READABLE_LIMIT = 48;
    private static final int QUICK_SCHEMATIC_HASH_BYTES = 8;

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
     * Derives the file name used for both the client-side copy and the server-side uploaded
     * copy of a quick-acquire schematic. The name embeds the pack and parcel identity, the
     * sanitized blueprint path and a content hash, so blueprints that share a relative path
     * across packs or parcels, or a player's own schematic with the same original file name,
     * never map to the same file.
     *
     * @param packId       pack ID that owns the blueprint, or {@code null}
     * @param parcelId     parcel ID that owns the blueprint, or {@code null}
     * @param relativePath relative blueprint path, stored with {@code /} separators
     * @param bytes        packed schematic bytes that will be stored under this name
     * @return a single-segment file name ending in {@code ".nbt"}, or {@code null} when the
     *         path is invalid or does not name a {@code ".nbt"} blueprint
     */
    @Nullable
    public static String quickSchematicFileName(
            @Nullable String packId,
            @Nullable String parcelId,
            @Nullable String relativePath,
            byte[] bytes
    ) {
        String normalized = normalizeFileName(relativePath);
        if (normalized == null || !normalized.endsWith(".nbt")) {
            return null;
        }
        Objects.requireNonNull(bytes, "bytes");
        StringBuilder readable = new StringBuilder();
        appendNameSegment(readable, packId);
        appendNameSegment(readable, parcelId);
        appendNameSegment(readable, normalized.substring(0, normalized.length() - ".nbt".length()));
        if (readable.length() > QUICK_SCHEMATIC_READABLE_LIMIT) {
            readable.setLength(QUICK_SCHEMATIC_READABLE_LIMIT);
        }
        String hash = contentHash(bytes);
        if (readable.isEmpty()) {
            return QUICK_SCHEMATIC_PREFIX + hash + ".nbt";
        }
        return QUICK_SCHEMATIC_PREFIX + readable + "_" + hash + ".nbt";
    }

    private static void appendNameSegment(StringBuilder builder, @Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        if (!builder.isEmpty()) {
            builder.append('_');
        }
        String trimmed = raw.trim();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            boolean safe = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '-' || c == '_';
            builder.append(safe ? c : '_');
        }
    }

    /**
     * Computes the full lowercase hexadecimal SHA-256 digest of the supplied bytes, used to
     * verify that a locally stored blueprint matches the blueprint held by the other side.
     *
     * @param bytes blueprint bytes to hash
     * @return lowercase hexadecimal SHA-256 digest
     */
    public static String sha256Hex(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static String contentHash(byte[] bytes) {
        return sha256Hex(bytes).substring(0, QUICK_SCHEMATIC_HASH_BYTES * 2);
    }

    /**
     * Writes {@code bytes} to {@code target} only when no file exists there yet, creating
     * parent directories as needed. An existing file is never overwritten unless it already
     * contains exactly the same bytes. Refuses targets outside {@code base}.
     *
     * @param base   normalized root directory the target must stay inside
     * @param target normalized target file path
     * @param bytes  packed schematic bytes to write
     * @return {@code true} when the target already had identical bytes or was newly written;
     *         {@code false} when the path was refused, an existing file has different
     *         contents, or writing failed
     */
    public static boolean writeIfNeeded(Path base, Path target, byte[] bytes) {
        if (!target.startsWith(base)) {
            LOGGER.warn("Refusing to write quick schematic outside {}: {}", base, target);
            return false;
        }
        try {
            if (Files.exists(target)) {
                if (hasSameBytes(target, bytes)) {
                    return true;
                }
                LOGGER.warn("Refusing to overwrite existing schematic file {}", target);
                return false;
            }
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(target, bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return true;
        } catch (FileAlreadyExistsException race) {
            if (hasSameBytes(target, bytes)) {
                return true;
            }
            LOGGER.warn("Refusing to overwrite existing schematic file {}", target);
            return false;
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Unable to write quick schematic file {}", target, failure);
            return false;
        }
    }

    /**
     * Reads at most {@code maxBytes} bytes from {@code input} without ever buffering more than
     * {@code maxBytes + 1} bytes in memory. Used to bound compressed blueprint input before
     * handing it to the NBT decompressor.
     *
     * @param input    stream to read and close
     * @param maxBytes maximum accepted byte count
     * @return the read bytes, or {@code null} when the stream contains more than
     *         {@code maxBytes} bytes
     * @throws IOException when reading fails
     */
    @Nullable
    public static byte[] readBounded(InputStream input, int maxBytes) throws IOException {
        Objects.requireNonNull(input, "input");
        if (maxBytes < 0) {
            throw new IllegalArgumentException("maxBytes must not be negative");
        }
        byte[] bytes = input.readNBytes(maxBytes + 1);
        return bytes.length > maxBytes ? null : bytes;
    }

    /** Reads at most {@code maxBytes} bytes from {@code input}, closing it when done. */
    @Nullable
    public static byte[] readBoundedAndClose(InputStream input, int maxBytes) throws IOException {
        try (InputStream stream = input) {
            return readBounded(stream, maxBytes);
        }
    }

    private static boolean hasSameBytes(Path target, byte[] bytes) {
        try {
            return Files.isRegularFile(target)
                    && Files.size(target) == bytes.length
                    && Arrays.equals(Files.readAllBytes(target), bytes);
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }
}
