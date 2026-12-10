package cn.kycraft.kuayue.update.legacy;

import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem.BogeyKey;
import com.google.gson.JsonElement;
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

/**
 * Reload listener that reads KuaYue 1.0 {@code bogey_extension/*.json} datapack files
 * so their {@link LegacyBogeyAdditionalData} definitions can be upgraded into 2.0 TDS.
 */
public final class LegacyBogeyExtensionReloadListener implements ResourceManagerReloadListener {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String DIRECTORY = "bogey_extension";

    private final Map<BogeyKey, LegacyBogeyAdditionalData> loaded = new LinkedHashMap<>();

    @Override
    public void onResourceManagerReload(@NotNull ResourceManager resourceManager) {
        loaded.clear();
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
                    loaded.put(new BogeyKey(data.styleId(), data.sizeId()), data);
                }
            } catch (JsonParseException | IOException e) {
                LOGGER.error("Failed to parse legacy bogey_extension resource {}", entry.getKey(), e);
            }
        }
        if (!loaded.isEmpty()) {
            LOGGER.info("Loaded {} legacy KuaYue 1.0 bogey_extension definitions for TDS upgrade.", loaded.size());
        }
    }

    public @Nullable LegacyBogeyAdditionalData get(ResourceLocation styleId, ResourceLocation sizeId) {
        return loaded.get(new BogeyKey(styleId, sizeId));
    }

    public Map<BogeyKey, LegacyBogeyAdditionalData> getAll() {
        return Collections.unmodifiableMap(loaded);
    }

    public Collection<LegacyBogeyAdditionalData> values() {
        return Collections.unmodifiableCollection(loaded.values());
    }

    public boolean isEmpty() {
        return loaded.isEmpty();
    }
}
