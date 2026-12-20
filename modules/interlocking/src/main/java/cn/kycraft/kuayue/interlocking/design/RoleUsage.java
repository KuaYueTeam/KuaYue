package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;

/** Dependencies of a template role. Merely displaying a pin does not consume it. */
public final class RoleUsage {
    public record Use(String page, int node, String field, String action, int row) {}

    public final Set<String> reads = new LinkedHashSet<>(),
            drives = new LinkedHashSet<>(),
            lights = new LinkedHashSet<>();
    public final List<Use> references = new ArrayList<>();

    public static RoleUsage inspect(
            CombinationTemplate t, Map<String, LogicGraph> graphs, String role) {
        return inspect(graphs, t.board, role);
    }

    static RoleUsage inspect(Map<String, LogicGraph> graphs, CircuitBoard board, String role) {
        var use = new RoleUsage();
        graphs.forEach((path, g) -> use.inspect(role, path, g, g.connections()));
        board.circuits.forEach(
                (name, c) -> use.inspect(role, "%" + name, c.logic, c.connections()));
        return use;
    }

    private void inspect(String role, String page, LogicGraph graph, Set<Integer> used) {
        for (var n : graph.nodes) {
            if (n.op == Op.READ && role.equals(n.target))
                for (String field : n.reads(used)) {
                    reads.add(field);
                    references.add(new Use(page, n.id, field, "读", 0));
                }
            if (n.op == Op.BIND && n.port.equals(binding(role))) {
                for (int i = 0; i < n.bindings.size(); i++)
                    if (n.sources.get(i) != 0) {
                        drives.add(n.bindings.get(i));
                        references.add(new Use(page, n.id, n.bindings.get(i), "输入", i + 1));
                    }
            }
            if (n.op == Op.LAMP && role.equals(n.target)) {
                for (int i = 0; i < n.rows.size(); i++) {
                    var code = n.rows.get(i).code();
                    references.add(new Use(page, n.id, code, "点灯", i + 1));
                    if (!code.equals("灭"))
                        for (String token : code.split("[+]", -1))
                            lights.add(ObjectSchema.lens(token));
                }
            }
        }
    }

    public List<String> inferredLamps() {
        var ids = new LinkedHashSet<String>();
        for (String id : reads) if (ObjectSchema.isLens(id)) ids.add(id);
        for (String id : lights) if (ObjectSchema.isLens(id)) ids.add(id);
        return List.copyOf(ids);
    }

    boolean acceptsSignal(InterlockingProject p, String target) {
        var available = GraphType.Bundle.bits(p.inputs(target));
        var feedback =
                reads.stream().filter(k -> !k.startsWith("@") && !k.startsWith("#")).toList();
        return available.provides(GraphType.Bundle.bits(feedback))
                && (lights.isEmpty()
                        || !p.plan.external.contains(target)
                                && GraphType.Bundle.of(p.lamps(target), RailwayOutputs.LAMP_MODE)
                                        .provides(
                                                GraphType.Bundle.of(lights, RailwayOutputs.LAMP_MODE)));
    }
}
