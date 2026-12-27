package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Page;
import com.simibubi.create.content.schematics.SchematicItem;
import com.simibubi.create.foundation.utility.CreatePaths;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

/**
 * Lazily materializes the Create schematic item offered by the creative tab's quick-acquire
 * slot for one page.
 *
 * <p>Create's {@link SchematicItem} resolves its structure from the game's schematic
 * directory on the client and from the uploaded schematic directory on the server. Before the
 * item stack is created, the page's primary blueprint bytes are therefore written to both
 * locations so the item can be used in singleplayer as well as on the client side of a
 * multiplayer world. Files are only written when missing or when their size does not match the
 * packed blueprint.</p>
 */
final class SchematicQuickItem {

    private static final Logger LOGGER = LoggerFactory.getLogger(SchematicQuickItem.class);

    @Nullable
    private final String fileName;
    @Nullable
    private final byte[] bytes;
    private final String owner;
    private boolean filesWritten;
    private boolean failed;
    @Nullable
    private ItemStack stack;

    private SchematicQuickItem(@Nullable String fileName, @Nullable byte[] bytes, String owner) {
        this.fileName = fileName;
        this.bytes = bytes;
        this.owner = owner;
    }

    static SchematicQuickItem forPage(Page page, @Nullable String playerName) {
        String owner = sanitizeOwner(playerName);
        Optional<String> path = page.getPrimarySchematicPath();
        Optional<byte[]> data = path.isPresent()
                ? page.getPrimarySchematicBytes()
                : Optional.empty();
        if (path.isEmpty() || data.isEmpty()) {
            return new SchematicQuickItem(null, null, owner);
        }
        String fileName = normalizeFileName(path.get());
        if (fileName == null) {
            return new SchematicQuickItem(null, null, owner);
        }
        return new SchematicQuickItem(fileName, data.get(), owner);
    }

    /**
     * Returns the cached schematic item stack, writing the blueprint files and creating the
     * stack on first use. Returns {@code null} when the page has no usable blueprint.
     */
    @Nullable
    ItemStack get() {
        if (stack != null) {
            return stack;
        }
        if (failed || fileName == null || bytes == null) {
            return null;
        }
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        if (!filesWritten) {
            writeFiles(fileName, bytes, owner);
            filesWritten = true;
        }
        try {
            stack = SchematicItem.create(level, fileName, owner);
            if (stack.isEmpty()) {
                failed = true;
                stack = null;
            }
        } catch (RuntimeException failure) {
            LOGGER.warn("Unable to create quick schematic item for {}", fileName, failure);
            failed = true;
            return null;
        }
        return stack;
    }

    private static void writeFiles(String fileName, byte[] bytes, String owner) {
        Path clientBase = CreatePaths.SCHEMATICS_DIR.toAbsolutePath().normalize();
        writeIfNeeded(clientBase, clientBase.resolve(fileName).normalize(), bytes);
        Path uploadedBase = CreatePaths.UPLOADED_SCHEMATICS_DIR.toAbsolutePath().normalize();
        writeIfNeeded(
                uploadedBase,
                uploadedBase.resolve(owner).resolve(fileName).normalize(),
                bytes
        );
    }

    private static void writeIfNeeded(Path base, Path target, byte[] bytes) {
        if (!target.startsWith(base)) {
            LOGGER.warn("Refusing to write quick schematic outside {}: {}", base, target);
            return;
        }
        try {
            if (Files.isRegularFile(target)
                    && Files.size(target) == bytes.length
                    && Arrays.equals(Files.readAllBytes(target), bytes)) {
                return;
            }
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(target, bytes);
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Unable to write quick schematic file {}", target, failure);
        }
    }

    private static String sanitizeOwner(@Nullable String playerName) {
        if (playerName == null || playerName.isBlank()) {
            return "player";
        }
        String sanitized = playerName.replaceAll("[^A-Za-z0-9_.-]", "_");
        return sanitized.isEmpty() ? "player" : sanitized;
    }

    /**
     * Normalizes a packed blueprint path into a relative schematic file name and rejects
     * absolute or parent-traversing paths.
     */
    @Nullable
    private static String normalizeFileName(String path) {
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
}
