package cn.kycraft.kuayue.content.tech_tree;

import cn.kycraft.kuayue.content.tech_tree.data.TechTreeSchema;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

/** Parsed but not yet linked definition of one tech tree group. */
public final class GroupData {

    public final String namespace;
    public final String identifier;
    public final ResourceLocation id;
    public final String nameKey;
    public final String descriptionKey;
    public final String icon;
    public final ResourceLocation cover;
    public final String rootNode;
    public final boolean initialVisibility;
    public final int requiredPercentage;
    public final HideRules hide;
    public final Map<String, NodeData> nodes = new LinkedHashMap<>();

    public GroupData(ResourceLocation id, TechTreeSchema.GroupSchema schema) {
        this.id = id;
        this.namespace = id.getNamespace();
        this.identifier = id.getPath();
        this.nameKey = schema.name != null ? schema.name : "";
        this.descriptionKey = schema.description != null ? schema.description : "";
        this.icon = schema.icon != null && !schema.icon.isEmpty() ? schema.icon : "minecraft:barrier";
        this.cover = schema.cover != null && !schema.cover.isEmpty() ? ResourceLocation.parse(schema.cover) : null;
        this.rootNode = schema.rootNode != null ? schema.rootNode : "";
        this.initialVisibility = schema.initialVisibility;
        this.requiredPercentage = schema.requiredPercentage();
        this.hide = schema.hide != null ? HideRules.fromSchema(schema.hide, this) : HideRules.NONE;

        if (schema.nodes != null) {
            for (Map.Entry<String, TechTreeSchema.NodeSchema> entry : schema.nodes.entrySet()) {
                if (entry.getValue() == null) continue;
                NodeData node = new NodeData(this, entry.getKey(), entry.getValue());
                nodes.put(node.identifier, node);
            }
        }
    }

    public NodeLocation location(String nodeName) {
        return new NodeLocation(namespace, identifier, nodeName);
    }

    public NodeLocation root() {
        return location(rootNode);
    }
}
