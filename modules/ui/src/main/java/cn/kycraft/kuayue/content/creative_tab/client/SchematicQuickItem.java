package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.kuayue.content.creative_tab.CreativeSchematicFiles;
import cn.kycraft.kuayue.content.creative_tab.CreativeTabNetwork;
import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Page;
import com.simibubi.create.foundation.utility.CreatePaths;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Client-side cache and request helper for the Create schematic item offered by the creative
 * tab's quick-acquire slot for one blueprint.
 *
 * <p>The item stack is created authoritatively on the server through
 * {@link CreativeTabNetwork}: the client sends the selected page and blueprint path, and the
 * server writes the uploaded schematic file and returns the schematic item stack. The client
 * only writes its own local copy under Create's client schematic directory so the schematic
 * renders and previews normally, and caches the server-created stack per blueprint until the
 * client level changes.</p>
 */
final class SchematicQuickItem {

    private static final Logger LOGGER = LoggerFactory.getLogger(SchematicQuickItem.class);
    private static final Map<Key, ItemStack> STACKS = new HashMap<>();
    private static final Set<Key> REQUESTED = new HashSet<>();
    @Nullable
    private static WeakReference<Level> cachedLevel;

    static {
        CreativeTabNetwork.setClientResponseHandler(SchematicQuickItem::receive);
    }

    @Nullable
    private final Key key;
    @Nullable
    private final String fileName;
    @Nullable
    private final byte[] bytes;

    private SchematicQuickItem(@Nullable Key key, @Nullable String fileName, @Nullable byte[] bytes) {
        this.key = key;
        this.fileName = fileName;
        this.bytes = bytes;
    }

    static SchematicQuickItem forPage(Page page, @Nullable String schematicPath) {
        if (schematicPath == null) {
            return new SchematicQuickItem(null, null, null);
        }
        Optional<byte[]> data = page.getSchematicBytes(schematicPath);
        if (data.isEmpty()) {
            return new SchematicQuickItem(null, null, null);
        }
        String fileName = CreativeSchematicFiles.normalizeFileName(schematicPath);
        if (fileName == null) {
            return new SchematicQuickItem(null, null, null);
        }
        return new SchematicQuickItem(
                new Key(page.getPackId(), page.getParcelId(), schematicPath),
                fileName,
                data.get()
        );
    }

    @Nullable
    Key key() {
        return key;
    }

    boolean matches(@Nullable Key other) {
        return other != null && Objects.equals(key, other);
    }

    /**
     * Requests the server-created schematic item stack for this blueprint if it is not cached
     * yet. The local client schematic copy is written when the request is first sent.
     */
    void request() {
        if (key == null || fileName == null || bytes == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Level level = minecraft.level;
        if (level == null || minecraft.player == null || minecraft.getConnection() == null) {
            return;
        }
        ensureLevel(level);
        if (STACKS.containsKey(key) || !REQUESTED.add(key)) {
            return;
        }
        writeClientFile(fileName, bytes);
        try {
            PacketDistributor.sendToServer(
                    new CreativeTabNetwork.Request(key.packId(), key.parcelId(), key.schematicPath())
            );
        } catch (RuntimeException failure) {
            REQUESTED.remove(key);
            LOGGER.warn("Unable to request quick schematic item for {}", fileName, failure);
        }
    }

    /**
     * Returns the cached server-created schematic item stack, or {@code null} while the request
     * is still in flight or when this page blueprint is unusable. Never creates an item locally
     * or sends a request by itself.
     */
    @Nullable
    ItemStack cachedStack() {
        if (key == null) {
            return null;
        }
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        ensureLevel(level);
        ItemStack stack = STACKS.get(key);
        return stack == null || stack.isEmpty() ? null : stack;
    }

    private static void receive(CreativeTabNetwork.Response response) {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        ensureLevel(level);
        Key key = new Key(response.packId(), response.parcelId(), response.schematicPath());
        ItemStack stack = response.stack();
        if (stack == null || stack.isEmpty()) {
            REQUESTED.remove(key);
            return;
        }
        STACKS.put(key, stack.copy());
    }

    private static void ensureLevel(Level level) {
        Level previous = cachedLevel == null ? null : cachedLevel.get();
        if (previous != level) {
            STACKS.clear();
            REQUESTED.clear();
            cachedLevel = new WeakReference<>(level);
        }
    }

    private static void writeClientFile(String fileName, byte[] bytes) {
        Path clientBase = CreatePaths.SCHEMATICS_DIR.toAbsolutePath().normalize();
        CreativeSchematicFiles.writeIfNeeded(
                clientBase,
                clientBase.resolve(fileName).normalize(),
                bytes
        );
    }

    record Key(String packId, String parcelId, String schematicPath) {
    }
}
