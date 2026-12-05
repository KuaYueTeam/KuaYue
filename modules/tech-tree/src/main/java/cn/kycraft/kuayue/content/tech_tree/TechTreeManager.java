package cn.kycraft.kuayue.content.tech_tree;

import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Holds the linked tech tree graph populated by {@link cn.kycraft.kuayue.content.tech_tree.data.TechTreeReloadHandler}
 * during KasugaLibNext's data-driven reload cycle.
 */
public final class TechTreeManager {

    public static final String DIRECTORY = "tech_tree";
    public static final String FORMAT_VERSION = "1.0.0";

    private static final TechTreeManager INSTANCE = new TechTreeManager();

    private final Map<String, GroupData> staged = new LinkedHashMap<>();
    private final AtomicLong generation = new AtomicLong();
    private volatile Map<String, TechTreeGroup> groups = Map.of();
    private volatile Map<NodeLocation, TechTreeNode> nodes = Map.of();

    private TechTreeManager() {
    }

    public static TechTreeManager get() {
        return INSTANCE;
    }

    public Map<ResourceLocation, TechTreeGroup> groups() {
        Map<ResourceLocation, TechTreeGroup> out = new LinkedHashMap<>();
        groups.values().forEach(group -> out.put(group.id, group));
        return Collections.unmodifiableMap(out);
    }

    public Map<NodeLocation, TechTreeNode> nodes() {
        return nodes;
    }

    public @Nullable TechTreeGroup getGroup(ResourceLocation id) {
        return groups.get(id.toString());
    }

    public @Nullable TechTreeNode getNode(NodeLocation location) {
        return nodes.get(location);
    }

    /** Monotonically increasing generation number bumped on every datapack reload rebuild. */
    public long generation() {
        return generation.get();
    }

    /** Clears staged and live buckets at the start of a data-driven reload cycle. */
    public synchronized void clear() {
        staged.clear();
        this.groups = Map.of();
        this.nodes = Map.of();
    }

    /** Registers one surviving group definition during the reload register phase. */
    public synchronized void registerGroup(GroupData data) {
        staged.put(data.id.toString(), data);
    }

    /** Links all registered groups and binds node references after the reload register phase completes. */
    public synchronized void rebuildGraph() {
        Map<String, TechTreeGroup> builtGroups = new LinkedHashMap<>();
        Map<NodeLocation, TechTreeNode> builtNodes = new LinkedHashMap<>();
        staged.values().forEach(data -> {
            TechTreeGroup group = new TechTreeGroup(data);
            data.nodes.values().forEach(nodeData -> group.addNode(new TechTreeNode(group, nodeData)));
            builtGroups.put(data.id.toString(), group);
        });

        this.groups = builtGroups;
        this.nodes = builtNodes;
        builtGroups.values().forEach(group -> group.nodes().forEach((loc, node) -> builtNodes.put(loc, node)));

        builtGroups.values().forEach(TechTreeGroup::link);
        builtNodes.values().forEach(TechTreeNode::bind);
        generation.incrementAndGet();

        TechTreeSystem.logInfo("Loaded {} tech tree groups, {} nodes (generation {})",
                builtGroups.size(), builtNodes.size(), generation.get());
    }
}
