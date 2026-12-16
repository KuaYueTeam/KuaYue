package cn.kycraft.kuayue.content.tech_tree.data;

import cn.kycraft.kuayue.content.tech_tree.GroupData;
import cn.kycraft.kuayue.content.tech_tree.TechTreeManager;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import cn.kycraft.lattice.registration.data_driven.json.DataJson;
import cn.kycraft.lattice.registration.data_driven.reload.Decoded;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data-driven JSON schema and decoder for tech tree group definitions ({@code "tech_trees"}).
 *
 * <p>Files under {@code data/<ns>/tech_tree/*.json} (or listed in {@code on_reload} manifests)
 * declare a top-level {@code "tech_trees"} array of {@link GroupSchema} entries. Decoding uses
 * KasugaLibNext's {@link DataJson#GSON} and reports shape violations via {@link Decoded#errors()}.</p>
 */
public final class TechTreeSchema {

    public static final String FIELD_TECH_TREES = "tech_trees";

    private TechTreeSchema() {
    }

    public static Decoded<GroupData> decode(JsonObject root) {
        if (root == null || !root.has(FIELD_TECH_TREES)) {
            return Decoded.empty();
        }
        JsonElement raw = root.get(FIELD_TECH_TREES);
        if (!raw.isJsonArray()) {
            return new Decoded<>(List.of(), List.of("Field '" + FIELD_TECH_TREES + "' must be a JSON array"));
        }

        FileSchema file;
        try {
            file = DataJson.GSON.fromJson(root, FileSchema.class);
        } catch (Exception e) {
            return new Decoded<>(List.of(), List.of("Malformed tech tree JSON: " + e.getMessage()));
        }

        List<Decoded.Entry<GroupData>> entries = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        List<GroupSchema> groups = file != null && file.techTrees != null ? file.techTrees : List.of();

        for (int i = 0; i < groups.size(); i++) {
            GroupSchema group = groups.get(i);
            String prefix = FIELD_TECH_TREES + "[" + i + "]";
            if (group == null) {
                errors.add(prefix + " must be a JSON object");
                continue;
            }
            if (group.version == null || !TechTreeManager.FORMAT_VERSION.equals(group.version)) {
                errors.add(prefix + ": expected version '" + TechTreeManager.FORMAT_VERSION
                        + "', found '" + group.version + "'");
                continue;
            }
            if (group.id == null || group.id.isBlank()) {
                errors.add(prefix + ": missing required field 'id'");
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(group.id);
            if (id == null) {
                errors.add(prefix + ": invalid ResourceLocation id '" + group.id + "'");
                continue;
            }
            if (group.cover != null && !group.cover.isBlank() && ResourceLocation.tryParse(group.cover) == null) {
                errors.add(prefix + " (" + id + "): invalid cover ResourceLocation '" + group.cover + "'");
                continue;
            }
            try {
                GroupData data = new GroupData(id, group);
                entries.add(new Decoded.Entry<>(id.toString(), data));
            } catch (Exception e) {
                errors.add(prefix + " (" + id + "): " + e.getMessage());
            }
        }
        return new Decoded<>(entries, errors);
    }

    public static final class FileSchema {
        @SerializedName(FIELD_TECH_TREES)
        public @Nullable List<GroupSchema> techTrees;
    }

    public static final class GroupSchema {
        public @Nullable String version;
        public @Nullable String id;
        public @Nullable String name;
        public @Nullable String description;
        public @Nullable String icon;
        public @Nullable String cover;
        @SerializedName("root_node")
        public @Nullable String rootNode;
        @SerializedName("initial_visibility")
        public boolean initialVisibility;
        @SerializedName("unlock_condition")
        public @Nullable JsonElement unlockCondition;
        @SerializedName("on_unlock")
        public @Nullable OnUnlockSchema onUnlock;
        public @Nullable HideSchema hide;
        public @Nullable Map<String, NodeSchema> nodes;

        public int requiredPercentage() {
            if (unlockCondition == null || unlockCondition.isJsonNull()) {
                return 100;
            }
            if (unlockCondition.isJsonObject()) {
                JsonObject obj = unlockCondition.getAsJsonObject();
                if (obj.has("percentage") && obj.get("percentage").isJsonPrimitive()) {
                    return (int) Math.ceil(obj.get("percentage").getAsDouble());
                }
            } else if (unlockCondition.isJsonPrimitive()) {
                return (int) Math.ceil(unlockCondition.getAsDouble());
            }
            return 100;
        }
    }

    public static final class NodeSchema {
        public @Nullable String name;
        public @Nullable String description;
        @SerializedName("on_unlock_description")
        public @Nullable String onUnlockDescription;
        public @Nullable String type;
        public @Nullable String logo;
        public int exp;
        public int level;
        public @Nullable HideSchema hide;
        @SerializedName("item_consume")
        public @Nullable Map<String, Integer> itemConsume;
        public @Nullable Map<String, Integer> blueprint;
        public @Nullable Map<String, Integer> item;
        @SerializedName("on_unlock")
        public @Nullable OnUnlockSchema onUnlock;
        @SerializedName("next_nodes")
        public @Nullable List<String> nextNodes;
        @SerializedName("next_groups")
        public @Nullable List<String> nextGroups;
    }

    public static final class OnUnlockSchema {
        public @Nullable String description;
        public @Nullable Map<String, Integer> item;
    }

    public static final class HideSchema {
        public @Nullable HideConditionSchema condition;
    }

    public static final class HideConditionSchema {
        @SerializedName("contains_namespaces")
        public @Nullable List<String> containsNamespaces;
        public @Nullable List<String> advancements;
        public @Nullable List<String> nodes;
    }

    public static Map<String, Integer> sanitizeCounts(@Nullable Map<String, Integer> raw) {
        if (raw == null || raw.isEmpty()) return Map.of();
        Map<String, Integer> out = new LinkedHashMap<>();
        raw.forEach((k, v) -> out.put(k, v != null ? v : 1));
        return out;
    }
}
