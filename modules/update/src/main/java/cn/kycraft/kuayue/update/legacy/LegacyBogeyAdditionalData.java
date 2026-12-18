package cn.kycraft.kuayue.update.legacy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Snapshot parser for KuaYue 1.0 (NeoKuayue) {@code BogeyAdditionalData}
 * (both NBT form and {@code bogey_extension/*.json} datapack form).
 */
public record LegacyBogeyAdditionalData(
        ResourceLocation styleId,
        ResourceLocation sizeId,
        int axleCount,
        float maxWeightPerAxle
) {
    public static final int DEFAULT_AXLE_COUNT = 2;
    public static final float DEFAULT_MAX_WEIGHT_PER_AXLE = Float.MAX_VALUE;

    public LegacyBogeyAdditionalData {
        axleCount = axleCount < 1 ? DEFAULT_AXLE_COUNT : axleCount;
        maxWeightPerAxle = maxWeightPerAxle <= 0f ? DEFAULT_MAX_WEIGHT_PER_AXLE : maxWeightPerAxle;
    }

    public float maxWeight() {
        return maxWeightPerAxle * (float) axleCount;
    }

    public static @Nullable LegacyBogeyAdditionalData fromTag(CompoundTag tag) {
        ResourceLocation style = ResourceLocation.tryParse(tag.getString("style"));
        ResourceLocation size = ResourceLocation.tryParse(tag.getString("size"));
        if (style == null || size == null) {
            return null;
        }
        int axleCount = tag.getInt("axle_count");
        float maxWeightPerAxle = tag.getFloat("max_weight_per_axle");
        return new LegacyBogeyAdditionalData(style, size, axleCount, maxWeightPerAxle);
    }

    public CompoundTag toLegacyTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("style", styleId.toString());
        tag.putString("size", sizeId.toString());
        tag.putInt("axle_count", axleCount);
        tag.putFloat("max_weight_per_axle", maxWeightPerAxle);
        return tag;
    }

    /**
     * Parses a KuaYue 1.0 {@code bogey_extension/*.json} root object:
     * {@code { "<styleId>": { "<sizeId>": { "axle_count": 2, "max_weight_per_axle": 25.0 } } }}.
     */
    public static List<LegacyBogeyAdditionalData> fromExtensionJson(JsonObject root) {
        List<LegacyBogeyAdditionalData> result = new ArrayList<>();
        for (Map.Entry<String, JsonElement> styleEntry : root.entrySet()) {
            if (!styleEntry.getValue().isJsonObject()) {
                continue;
            }
            ResourceLocation styleId = ResourceLocation.tryParse(styleEntry.getKey());
            if (styleId == null) {
                continue;
            }
            JsonObject sizeMap = styleEntry.getValue().getAsJsonObject();
            for (Map.Entry<String, JsonElement> sizeEntry : sizeMap.entrySet()) {
                if (!sizeEntry.getValue().isJsonObject()) {
                    continue;
                }
                ResourceLocation sizeId = ResourceLocation.tryParse(sizeEntry.getKey());
                if (sizeId == null) {
                    continue;
                }
                JsonObject props = sizeEntry.getValue().getAsJsonObject();
                int axleCount = props.has("axle_count") ? props.get("axle_count").getAsInt() : DEFAULT_AXLE_COUNT;
                float maxWeightPerAxle = props.has("max_weight_per_axle")
                        ? props.get("max_weight_per_axle").getAsFloat()
                        : DEFAULT_MAX_WEIGHT_PER_AXLE;
                result.add(new LegacyBogeyAdditionalData(styleId, sizeId, axleCount, maxWeightPerAxle));
            }
        }
        return result;
    }
}
