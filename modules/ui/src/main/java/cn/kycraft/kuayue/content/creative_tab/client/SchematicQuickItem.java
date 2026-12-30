package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.kuayue.content.creative_tab.CreativeSchematicFiles;
import cn.kycraft.kuayue.content.creative_tab.CreativeTabNetwork;
import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Page;
import com.simibubi.create.foundation.utility.CreatePaths;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Client-side cache and request helper for the Create schematic item offered by the creative
 * tab's quick-acquire slot for one blueprint.
 *
 * <p>The item stack is created authoritatively on the server through
 * {@link CreativeTabNetwork}. The client first sends only the selected page and blueprint path
 * and does not write its local schematic copy before the server answers. If a local schematic
 * file already exists under the derived file name, the request also carries that file's SHA-256
 * hash so the server can skip blueprint transfer when its own blueprint matches. When the
 * server has the blueprint in its pack snapshot, it returns the schematic item stack together
 * with its own blueprint bytes unless the hash matched; the client then writes those bytes (or
 * reuses its existing local copy) in Create's client schematic directory. When the server does
 * not have the blueprint, it asks the client to upload its copy; the server stores the uploaded
 * bytes and creates the stack, and the client writes its local copy from the same uploaded
 * bytes. The server-created stack is cached per blueprint until the client level changes.</p>
 */
final class SchematicQuickItem {

    private static final Logger LOGGER = LoggerFactory.getLogger(SchematicQuickItem.class);
    private static final Map<Key, ItemStack> STACKS = new HashMap<>();
    private static final Map<Key, byte[]> PENDING = new HashMap<>();
    @Nullable
    private static WeakReference<Level> cachedLevel;

    static {
        CreativeTabNetwork.setClientResponseHandler(SchematicQuickItem::receive);
        CreativeTabNetwork.setClientUploadRequestHandler(SchematicQuickItem::receiveUploadRequest);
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
        byte[] bytes = data.get();
        if (bytes.length == 0 || bytes.length > CreativeTabNetwork.MAX_BLUEPRINT_BYTES) {
            return new SchematicQuickItem(null, null, null);
        }
        String fileName = CreativeSchematicFiles.quickSchematicFileName(
                page.getPackId(),
                page.getParcelId(),
                schematicPath,
                bytes
        );
        if (fileName == null) {
            return new SchematicQuickItem(null, null, null);
        }
        return new SchematicQuickItem(
                new Key(page.getPackId(), page.getParcelId(), schematicPath),
                fileName,
                bytes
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
     * Sends the request for this blueprint to the server if it is not cached or already pending.
     * When a local schematic file with the derived name already exists, its SHA-256 hash is sent
     * so the server can verify its own blueprint and skip transferring blueprint bytes. The
     * local client schematic copy is only written after the server either sends its own
     * blueprint bytes back or accepts the client's uploaded bytes.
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
        if (STACKS.containsKey(key) || PENDING.containsKey(key)) {
            return;
        }
        String localHash = localFileHash(fileName);
        PENDING.put(key, bytes);
        try {
            PacketDistributor.sendToServer(new CreativeTabNetwork.Request(
                    key.packId(),
                    key.parcelId(),
                    key.schematicPath(),
                    localHash
            ));
        } catch (RuntimeException failure) {
            PENDING.remove(key);
            LOGGER.warn(
                    "Unable to request quick schematic item for {}",
                    key.schematicPath(),
                    failure
            );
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
        byte[] ownBytes = PENDING.remove(key);
        if (stack == null || stack.isEmpty()) {
            return;
        }
        byte[] blueprint = response.blueprint();
        if (blueprint == null || blueprint.length == 0) {
            blueprint = ownBytes;
        }
        if (blueprint != null && blueprint.length > 0) {
            String fileName = CreativeSchematicFiles.quickSchematicFileName(
                    response.packId(),
                    response.parcelId(),
                    response.schematicPath(),
                    blueprint
            );
            if (fileName != null) {
                writeClientFile(key, stack, fileName, blueprint);
                return;
            }
        }
        STACKS.put(key, stack.copy());
    }

    private static void receiveUploadRequest(CreativeTabNetwork.UploadRequest request) {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        ensureLevel(level);
        Key key = new Key(request.packId(), request.parcelId(), request.schematicPath());
        byte[] bytes = PENDING.get(key);
        if (bytes == null) {
            return;
        }
        try {
            PacketDistributor.sendToServer(new CreativeTabNetwork.Upload(
                    key.packId(),
                    key.parcelId(),
                    key.schematicPath(),
                    bytes
            ));
        } catch (RuntimeException failure) {
            PENDING.remove(key);
            LOGGER.warn(
                    "Unable to upload quick schematic blueprint for {}",
                    key.schematicPath(),
                    failure
            );
        }
    }

    private static void ensureLevel(Level level) {
        Level previous = cachedLevel == null ? null : cachedLevel.get();
        if (previous != level) {
            STACKS.clear();
            PENDING.clear();
            cachedLevel = new WeakReference<>(level);
        }
    }

    private static void writeClientFile(Key key, ItemStack stack, String fileName, byte[] bytes) {
        Path clientBase = CreatePaths.SCHEMATICS_DIR.toAbsolutePath().normalize();
        boolean written = CreativeSchematicFiles.writeIfNeeded(
                clientBase,
                clientBase.resolve(fileName).normalize(),
                bytes
        );
        if (written) {
            STACKS.put(key, stack.copy());
            return;
        }
        // Do not cache the stack: the next click sends a new request so the server can
        // resend the blueprint bytes and the client can retry writing the local preview file.
        LOGGER.warn("Unable to write local quick schematic file {}; will retry on next request", fileName);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.player.displayClientMessage(
                    Component.translatable("gui.kuayue.creative_tab.quick_schematic_write_failed"),
                    false
            );
        }
    }

    private static String localFileHash(String fileName) {
        Path clientBase = CreatePaths.SCHEMATICS_DIR.toAbsolutePath().normalize();
        Path target = clientBase.resolve(fileName).normalize();
        if (!target.startsWith(clientBase) || !Files.isRegularFile(target)) {
            return "";
        }
        try {
            return CreativeSchematicFiles.sha256Hex(Files.readAllBytes(target));
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Unable to hash local quick schematic file {}", target, failure);
            return "";
        }
    }

    record Key(String packId, String parcelId, String schematicPath) {
    }
}
