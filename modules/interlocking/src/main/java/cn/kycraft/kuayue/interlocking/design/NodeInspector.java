package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;
import java.util.function.*;

final class NodeInspector {
    interface View {
        void label(String text);

        void button(String text, Runnable action);

        void choose(List<String> values, Consumer<String> changed);
    }

    record Context(
            InterlockingProject project,
            LogicGraph graph,
            Node node,
            InterlockingProject.Page page,
            Preview preview,
            DesignTrial trial,
            View view,
            Consumer<Runnable> edit,
            BiConsumer<String, String> test) {}

    private final Context context;
    private final View view;
    private final LogicGraph graph;
    private final InterlockingProject p;
    private final Node node;

    NodeInspector(Context context) {
        this.context = context;
        this.view = context.view();
        this.p = context.project();
        this.graph = context.graph();
        this.node = context.node();
    }

    void build() {
        var out = graph.output();
        String title = p.definition(context.page()).name();
        if (!context.preview().carrierCodes().isEmpty()) {
            view.label(title);
            context.preview()
                    .carrierCodes()
                    .forEach((band, code) -> view.label("载频 " + band + " · " + code));
        } else {
            view.label(title + " · " + context.preview().results().getOrDefault(out.id, "—"));
        }
        context.preview().lampModes().forEach((lamp, mode) -> view.label(lamp + "  " + mode));
        if (node != null && node.op == Op.READ) target();
    }

    private void target() {
        view.label(p.describe(node.target));
        if (node.op.sink()) return;
        var states = node.states();
        boolean group = states.stream().anyMatch(s -> p.grouped(node, s));
        var members = group ? p.scope(node.target, node.range) : List.<String>of();
        if (group) {
            view.label("共 " + members.size() + " 个成员");
            if (node.op == Op.READ) {
                for (String name : node.also)
                    view.button(
                            "移除 · " + name,
                            () -> context.edit().accept(() -> node.also.remove(name)));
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
                    view.label("同一成员还须满足");
                    view.choose(more, v -> context.edit().accept(() -> node.also.add(v)));
                }
            }
        }
        for (String state : states) if (!p.grouped(node, state)) switchInput(node.target, state);
        for (String member : members) {
            if (node.range.equals("仍持有的区段"))
                switchInput(
                        cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key(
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
        var snap = context.trial().snapshot();
        if (!p.inputs(id).contains(port) || p.derivedInput(id, port)) {
            var value =
                    p.readable(context.page().owner(), id, port)
                            ? snap.current(p, new InterlockingProject.Page(id, port))
                            : Value.UNKNOWN;
            view.label(p.portName(id, port) + " " + value.label);
            return;
        }
        view.button(
                "试验 " + snap.get(id, port).label + "  " + p.name(id) + " · " + port,
                () -> context.test().accept(id, port));
    }
}
