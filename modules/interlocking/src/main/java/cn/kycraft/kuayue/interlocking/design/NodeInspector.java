package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;

final class NodeInspector {
    private final DesignLayout ui;
    private final LogicGraph graph;
    private final InterlockingProject p;
    private final Node node;

    NodeInspector(DesignLayout ui) {
        this.ui = ui;
        this.p = ui.project;
        this.graph = ui.graph;
        this.node = ui.node;
    }

    void build() {
        var out = graph.output();
        String title = p.definition(ui.page).name();
        if (!ui.preview.carrierCodes().isEmpty()) {
            ui.label(title);
            ui.preview
                    .carrierCodes()
                    .forEach((band, code) -> ui.label("载频 " + band + " · " + code));
        } else {
            ui.label(title + " · " + ui.preview.results().getOrDefault(out.id, "—"));
        }
        ui.preview.lampModes().forEach((lamp, mode) -> ui.label(lamp + "  " + mode));
        if (node != null && node.op == Op.READ) target();
    }

    private void target() {
        ui.label(p.describe(node.target));
        if (node.op.sink()) return;
        var states = node.states();
        boolean group = states.stream().anyMatch(s -> p.grouped(node, s));
        var members = group ? p.scope(node.target, node.range) : List.<String>of();
        if (group) {
            ui.label("共 " + members.size() + " 个成员");
            if (node.op == Op.READ) {
                for (String name : node.also)
                    ui.button("移除 · " + name, () -> ui.graphEdit(() -> node.also.remove(name)));
                var more =
                        p.readPorts(node.target, node.range).stream()
                                .filter(
                                        v ->
                                                !states.contains(v)
                                                        && !node.also.contains(v)
                                                        && !members.isEmpty()
                                                        && members.stream()
                                                                .allMatch(
                                                                        m ->
                                                                                p.ports(m)
                                                                                        .contains(
                                                                                                v)))
                                .toList();
                if (!more.isEmpty()) {
                    ui.label("同一成员还须满足");
                    ui.choose(more, "", v -> ui.graphEdit(() -> node.also.add(v)));
                }
            }
        }
        for (String state : states) if (!p.grouped(node, state)) switchInput(node.target, state);
        for (String member : members) {
            if (node.range.equals("仍持有的区段"))
                switchInput(
                        cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.key(
                                "part/"
                                        + p.partWays.getOrDefault(node.target, node.target)
                                        + "/"
                                        + member),
                        "持有");
            for (String state : states) if (p.grouped(node, state)) switchInput(member, state);
            for (String name : node.also) switchInput(member, name);
        }
    }

    private void switchInput(String id, String port) {
        if (!p.inputs(id).contains(port) || p.derivedInput(id, port)) {
            var value =
                    p.readable(ui.page.owner(), id, port)
                            ? ui.trial.current(p, new InterlockingProject.Page(id, port))
                            : Value.UNKNOWN;
            ui.label(p.portName(id, port) + " " + value.label);
            return;
        }
        ui.button(
                "试验 " + ui.trial.get(id, port).label + "  " + p.name(id) + " · " + port,
                () -> ui.test(id, port));
    }
}
