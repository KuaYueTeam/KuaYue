package cn.kycraft.kuayue.content.tech_tree;

import cn.kycraft.kuayue.content.tech_tree.data.TechTreeSchema;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parsed definition of a single node. Item ids stay strings until the registry is available. */
public final class NodeData {

    public final GroupData group;
    public final String identifier;
    public final String nameKey;
    public final String descriptionKey;
    public final String unlockDescriptionKey;
    public final NodeType type;
    public final String logo;
    public final int exp;
    public final int level;
    public final boolean hidden;
    public final HideRules hide;
    public final Map<String, Integer> consume = new LinkedHashMap<>();
    public final Map<String, Integer> blueprints = new LinkedHashMap<>();
    public final Map<String, Integer> rewards = new LinkedHashMap<>();
    public final List<NodeLocation> nextNodes = new ArrayList<>();
    public final List<NodeLocation> prevNodes = new ArrayList<>();
    public final List<ResourceLocation> nextGroups = new ArrayList<>();

    public NodeData(GroupData group, String identifier, TechTreeSchema.NodeSchema schema) {
        this.group = group;
        this.identifier = identifier;
        this.nameKey = schema.name != null ? schema.name : identifier;
        this.descriptionKey = schema.description != null ? schema.description : "";
        this.unlockDescriptionKey = schema.onUnlockDescription != null ? schema.onUnlockDescription : "";
        this.type = NodeType.byName(schema.type != null ? schema.type : "plain");
        this.logo = schema.logo != null && !schema.logo.isEmpty() ? schema.logo : "minecraft:barrier";
        this.exp = schema.exp;
        this.level = schema.level;
        this.hidden = schema.hide != null;
        this.hide = hidden ? HideRules.fromSchema(schema.hide, group) : HideRules.NONE;

        consume.putAll(TechTreeSchema.sanitizeCounts(schema.itemConsume));
        blueprints.putAll(TechTreeSchema.sanitizeCounts(schema.blueprint));

        rewards.putAll(TechTreeSchema.sanitizeCounts(schema.item));
        if (schema.onUnlock != null) {
            rewards.putAll(TechTreeSchema.sanitizeCounts(schema.onUnlock.item));
        }

        if (schema.nextNodes != null) {
            for (String next : schema.nextNodes) {
                nextNodes.add(NodeLocation.parse(group.namespace, group.identifier, next));
            }
        }
        if (schema.nextGroups != null) {
            for (String next : schema.nextGroups) {
                nextGroups.add(ResourceLocation.parse(next));
            }
        }
    }

    public NodeLocation location() {
        return group.location(identifier);
    }
}
