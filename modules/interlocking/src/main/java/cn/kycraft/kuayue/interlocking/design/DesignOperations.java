package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

/** Domain editing rules shared by graphical and headless callers. */
public final class DesignOperations {
    private DesignOperations() {}

    public static void rename(InterlockingProject project, String id, String name) {
        requireObject(project, id);
        name = name.strip();
        if (name.isEmpty() || name.length() > 48)
            throw new IllegalArgumentException("请填写 1–48 字的名称");
        project.edits.names.put(id, name);
    }

    public static void removeGroup(InterlockingProject p, String id) {
        requireObject(p, id);
        if (!p.edits.groups.containsKey(id) && !p.edits.instances.containsKey(id))
            throw new IllegalArgumentException("只能删除自建分组或组合");
        if (p.edits.instances.values().stream()
                .anyMatch(
                        i ->
                                i.children().values().stream()
                                        .anyMatch(c -> c.target().equals(id) && !c.search())))
            throw new IllegalArgumentException("请先更换组合中的引用");
        if (p.references(id, null).stream().anyMatch(ref -> !ref.page().owner().equals(id)))
            throw new IllegalArgumentException("请先移除逻辑或接线中的引用");
        p.edits.instances.remove(id);
        p.edits.boards.remove(id);
        p.edits.detachedOutputs.remove(id);
        p.edits.buses.values().forEach(b -> b.children.remove(id));
        p.edits.inputs.keySet().removeIf(k -> k.startsWith(id + "/"));
        p.edits.groups.remove(id);
        p.edits.names.remove(id);
        p.edits.definitions.keySet().removeIf(k -> k.startsWith(id + "/"));
        p.edits.graphs.keySet().removeIf(k -> k.startsWith(id + "/"));
        p.edits.placement.remove(id);
        p.edits.ids.remove(id);
        p.edits.directionOutlets.keySet().removeIf(k -> k.startsWith(id + "/"));
        p.edits.departureOutlets.keySet().removeIf(k -> k.startsWith(id + "/"));
        p.edits.groups.values().forEach(group -> group.members().remove(id));
    }

    public static void connect(
            InterlockingProject project,
            InterlockingProject.Page page,
            int nodeId,
            int input,
            int source) {
        requireEditablePage(project, page);
        var graph = project.graph(page);
        var node = graph.get(nodeId);
        if (node == null || input < 0 || input >= node.sources.size())
            throw new IllegalArgumentException("无此输入端口");
        if (source != 0 && graph.nodes.stream().noneMatch(n -> n.owns(source) && !n.op.sink()))
            throw new IllegalArgumentException("无此输出端口");
        graph.wire(source, node, input);
        project.edits.graphs.put(page.id(), graph);
        project.refreshSchema(page.owner());
    }

    /** Replace a view's complete wiring through the same port and cycle checks as single edits. */
    public static void rewire(
            InterlockingProject project,
            InterlockingProject.Page page,
            Map<Integer, List<Integer>> sources) {
        requireEditablePage(project, page);
        var graph = project.graph(page);
        if (sources.size() != graph.nodes.size()
                || graph.nodes.stream()
                        .anyMatch(
                                n ->
                                        !sources.containsKey(n.id)
                                                || sources.get(n.id).size() != n.sources.size()))
            throw new IllegalArgumentException("节点或输入端口已变化");
        var previous = new LinkedHashMap<LogicGraph.Node, List<Integer>>();
        graph.nodes.forEach(
                n -> {
                    previous.put(n, List.copyOf(n.sources));
                    Collections.fill(n.sources, 0);
                });
        try {
            for (var node : graph.nodes)
                for (int input = 0; input < node.sources.size(); input++)
                    graph.wire(sources.get(node.id).get(input), node, input);
        } catch (RuntimeException failure) {
            previous.forEach(
                    (node, values) -> {
                        node.sources.clear();
                        node.sources.addAll(values);
                    });
            throw failure;
        }
        project.edits.graphs.put(page.id(), graph);
        project.refreshSchema(page.owner());
    }

    private static void requireEditablePage(
            InterlockingProject project, InterlockingProject.Page page) {
        requireObject(project, page.owner());
        if (project.definition(page) == null) throw new IllegalArgumentException("成员已失效");
        if (!project.combinations.canEdit(page) || project.plan.external.contains(page.owner()))
            throw new IllegalArgumentException("逻辑图只读");
    }

    private static void requireObject(InterlockingProject p, String id) {
        if (!p.objects.containsKey(id)) throw new IllegalArgumentException("对象已失效");
    }
}
