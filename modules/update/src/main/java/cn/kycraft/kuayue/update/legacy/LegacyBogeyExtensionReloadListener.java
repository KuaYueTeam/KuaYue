package cn.kycraft.kuayue.update.legacy;

import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem.BogeyKey;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reload listener that reads KuaYue 1.0 {@code bogey_extension/*.json} datapack files
 * so their {@link LegacyBogeyAdditionalData} definitions can be upgraded and bound into 2.0 TDS at runtime.
 *
 * <p>Uses atomic immutable snapshot replacement so concurrent reads on the server thread
 * never observe a partially cleared/populated map during {@code /reload}.</p>
 */
public final class LegacyBogeyExtensionReloadListener implements ResourceManagerReloadListener {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String DIRECTORY = "bogey_extension";

    private volatile Map<BogeyKey, LegacyBogeyAdditionalData> loaded = Map.of();
    private final AtomicLong reloadGeneration = new AtomicLong(0L);
    private volatile @Nullable Runnable onReloaded;

    public void setOnReloaded(@Nullable Runnable onReloaded) {
        this.onReloaded = onReloaded;
    }

    @Override
    public void onResourceManagerReload(@NotNull ResourceManager resourceManager) {
        Map<BogeyKey, LegacyBogeyAdditionalData> next = new LinkedHashMap<>();
        Map<ResourceLocation, Resource> resources =
                resourceManager.listResources(DIRECTORY, rl -> rl.getPath().endsWith(".json"));
        for (Map.Entry<ResourceLocation, Resource> entry : resources.entrySet()) {
            try (Reader reader = entry.getValue().openAsReader()) {
                JsonElement element = JsonParser.parseReader(reader);
                if (!element.isJsonObject()) {
                    continue;
                }
                List<LegacyBogeyAdditionalData> parsed =
                        LegacyBogeyAdditionalData.fromExtensionJson(element.getAsJsonObject());
                for (LegacyBogeyAdditionalData data : parsed) {
                    next.put(new BogeyKey(data.styleId(), data.sizeId()), data);
                }
            } catch (JsonParseException | IOException e) {
                LOGGER.error("Failed to parse legacy bogey_extension resource {}", entry.getKey(), e);
            }
        }
        replaceLoaded(next);
        if (!next.isEmpty()) {
            LOGGER.info("Loaded {} legacy KuaYue 1.0 bogey_extension definitions for TDS upgrade (generation {}).",
                    next.size(), reloadGeneration.get());
        }
    }

    /**
     * Replaces the loaded definitions from parsed JSON objects (useful for programmatic reload and tests).
     */
    public void loadFromJsonObjects(Collection<JsonObject> objects) {
        Map<BogeyKey, LegacyBogeyAdditionalData> next = new LinkedHashMap<>();
        for (JsonObject obj : objects) {
            if (obj == null) {
                continue;
            }
            for (LegacyBogeyAdditionalData data : LegacyBogeyAdditionalData.fromExtensionJson(obj)) {
                next.put(new BogeyKey(data.styleId(), data.sizeId()), data);
            }
        }
        replaceLoaded(next);
    }

    /**
     * Clears all cached definitions (called on server stop to prevent cross-world leakage).
     */
    public void clear() {
        this.loaded = Map.of();
    }

    private void replaceLoaded(Map<BogeyKey, LegacyBogeyAdditionalData> next) {
        this.loaded = Collections.unmodifiableMap(new LinkedHashMap<>(next));
        reloadGeneration.incrementAndGet();
        Runnable callback = this.onReloaded;
        if (callback != null) {
            callback.run();
        }
    }

    public long reloadGeneration() {
        return reloadGeneration.get();
    }

    public @Nullable LegacyBogeyAdditionalData get(ResourceLocation styleId, ResourceLocation sizeId) {
        return loaded.get(new BogeyKey(styleId, sizeId));
    }

    public Map<BogeyKey, LegacyBogeyAdditionalData> getAll() {
        return loaded;
    }

    public Collection<LegacyBogeyAdditionalData> values() {
        return loaded.values();
    }

    public boolean isEmpty() {
        return loaded.isEmpty();
    }
}
