package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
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
        var diagram = p.edits.diagram;
        if (DiagramData.connections(p).stream().anyMatch(c -> c.involves(id))
                || diagram.groups().containsValue(id))
            throw new IllegalArgumentException("请先移出子组合、断开接线");
        eraseGroup(p,id);
    }

    // Standard units such as LXZ and LXF refer back to each other. They may leave
    // together only after every connection to the rest of the drawing is clear.
    record Blocker(String label, Page page) {}

    static Blocker removalBlocker(InterlockingProject p, Set<String> ids) {
        var e = p.edits;
        for (String id : ids) {
            if (!e.instances.containsKey(id) || !e.diagram.origins().containsKey(id))
                return new Blocker("非生成组合 " + p.name(id), null);
            if (e.diagram.groups().containsValue(id)) return new Blocker("子组合 " + p.name(id), null);
            // Inherited role feeds (e.g. DY collecting requests) are recomputed
            // when their contributing unit leaves. Check the actual authored
            // connections below, plus circuit-board reads outside those pages.
            for (var ref : p.references(id,null))
                if (!ids.contains(ref.page().owner()) && ref.page().member().startsWith("%")) return new Blocker(ref.title(), ref.page());
        }
        for (var wire : DiagramData.connections(p))
            if (ids.contains(wire.a().owner()) || ids.contains(wire.b().owner()))
                return new Blocker(p.name(wire.a().owner()) + " ↔ " + p.name(wire.b().owner())
                        + " · " + wire.circuit(), null);
        for (var entry : e.instances.entrySet()) {
            var owner = entry.getKey();
            if (ids.contains(owner)) continue;
            for (var child : entry.getValue().children().entrySet()) {
                String target = child.getValue().target();
                if (!ids.contains(target)) continue;
                var role = e.templates.get(entry.getValue().template()).roles.get(child.getKey());
                return new Blocker(p.name(owner) + " · " + role.name() + " 仍引用 " + p.name(target),
                        new Page(owner, ""));
            }
        }
        for (var entry : e.graphs.entrySet()) {
            var page = Page.parse(entry.getKey());
            if (ids.contains(page.owner()) || entry.getValue().nodes.stream()
                    .anyMatch(n -> n.op == LogicGraph.Op.READ && ids.contains(n.target)))
                return new Blocker(p.name(page.owner()) + " · " + p.portName(page.owner(), page.member()), page);
        }
        for (var pages : List.of(e.externalBindings.keySet(), e.definitions.keySet(), e.inputs.keySet())) {
            for (var key : pages) {
                var page = Page.parse(key);
                if (ids.contains(page.owner()))
                    return new Blocker(p.name(page.owner()) + " · " + p.portName(page.owner(), page.member()), page);
            }
        }
        return null;
    }

    static void removeGenerated(InterlockingProject p, Set<String> ids) {
        var blocker = removalBlocker(p,ids);
        if (blocker != null) throw new IllegalArgumentException("请先处理 " + blocker.label());
        for (String id : ids) eraseGroup(p,id);
    }

    private static void eraseGroup(InterlockingProject p, String id) {
        var diagram = p.edits.diagram;
        diagram.groups().remove(id);
        diagram.positions().remove(id);
        diagram.anchors().remove(id);
        diagram.vertical().remove(id);
        diagram.basic().remove(id);
        diagram.explicit().remove(id);
        diagram.origins().remove(id);
        diagram.generatedCables().removeIf(c -> c.involves(id));
        diagram.graphOrigins().keySet().removeIf(k -> k.startsWith(id + "/"));
        diagram.externalOrigins().keySet().removeIf(k -> k.startsWith(id + "/"));
        p.edits.generatedAreas.remove(id);
        p.edits.instances.remove(id);
        p.edits.boards.remove(id);
        p.edits.detachedOutputs.remove(id);
        p.edits.buses.values().forEach(b -> b.children.remove(id));
        p.edits.inputs.keySet().removeIf(k -> k.startsWith(id + "/"));
        p.edits.externalBindings.keySet().removeIf(k -> k.startsWith(id + "/"));
        p.edits.groups.remove(id);
        p.edits.names.remove(id);
        p.edits.outputs.remove(id);
        p.edits.paired.entrySet().removeIf(e -> e.getKey().equals(id) || e.getValue().equals(id));
        p.edits.frog.remove(id);
        p.edits.removed.removeIf(page -> page.startsWith(id + "/"));
        p.edits.enemies.removeIf(pair -> pair.startsWith(id + "/") || pair.endsWith("/" + id));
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

    public static void removeTemplate(InterlockingProject p, String root) {
        if (!p.edits.templates.containsKey(root)) throw new IllegalArgumentException("模板已移除");
        if (p.edits.instances.values().stream().anyMatch(i -> i.template().equals(root))
                || p.edits.templates.values().stream()
                        .flatMap(t -> t.roles.values().stream())
                        .anyMatch(r -> r.template().equals(root)))
            throw new IllegalArgumentException("模板仍被引用");
        p.edits.templates.remove(root);
    }

    public static void refreshTemplateChild(InterlockingProject p, CombinationTemplate.Pack pack) {
        var draft = Objects.requireNonNull(p.edits.draft, "请先打开模板");
        var next = new LinkedHashMap<>(p.edits.templates);
        pack.checked()
                .templates()
                .forEach(
                        (id, template) -> {
                            if (id.equals(pack.root()) || !next.containsKey(id))
                                next.put(id, template.copy());
                        });
        next.put(draft.uuid, draft);
        var checked = CombinationTemplate.collect(draft.uuid, next);
        p.edits.templates.clear();
        checked.templates()
                .forEach(
                        (id, template) -> {
                            if (!id.equals(checked.root())) p.edits.templates.put(id, template);
                        });
    }

    public static void removeTemplateRole(InterlockingProject p, String role) {
        var draft = Objects.requireNonNull(p.edits.draft, "请先打开模板");
        if (!draft.roles.containsKey(role)) throw new IllegalArgumentException("角色已移除");
        draft.roles.remove(role);
        draft.samples.remove(role);
        if (draft.master.equals(role)) draft.master = "";
        draft.searches.remove(role);
        draft.opposite.remove(role);
        draft.interfaces.remove(role);
        if (draft.parentRole.equals(role)) draft.parentRole = "";
        p.edits.graphs.keySet().removeIf(path -> path.startsWith(role + "/"));
        p.edits.inputs.keySet().removeIf(path -> path.startsWith(role + "/"));
        p.edits.externalBindings.keySet().removeIf(path -> path.startsWith(role + "/"));
        p.edits.definitions.keySet().removeIf(path -> path.startsWith(role + "/"));
    }

    public enum RoutePoints {
        GUARDS,
        FOLLOWERS
    }

    public static void addRoute(InterlockingProject p, String route) {
        p.station.add(route);
    }

    public static void removeRoute(InterlockingProject p, String route) {
        if (!p.station.data.routes.containsKey(route)) throw new IllegalArgumentException("进路已移除");
        p.station.delete(route);
    }

    public static void routePoints(
            InterlockingProject p, String route, String points, RoutePoints role, Boolean reverse) {
        var way = p.plan.ways.get(route);
        var data = p.station.data.routes.get(route);
        if (way == null || data == null) throw new IllegalArgumentException("进路已移除");
        if (!p.plan.arms.containsKey(points) || way.points().containsKey(points))
            throw new IllegalArgumentException("请选择进路外道岔");
        data.guards().remove(points);
        data.followers().remove(points);
        if (reverse != null)
            (role == RoutePoints.GUARDS ? data.guards() : data.followers()).put(points, reverse);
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
