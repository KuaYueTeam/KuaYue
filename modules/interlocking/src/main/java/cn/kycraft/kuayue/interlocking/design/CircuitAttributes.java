package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;

/** Definition-owned sockets and instance-owned expressions. The drawing is the only stored value. */
final class CircuitAttributes {
    private CircuitAttributes() {}

    enum Form { DEFAULT, CONSTANT, REFERENCE, GRAPH, EXTERNAL }

    record Value(Form form, boolean level, Page source) {
        boolean simple() { return form != Form.GRAPH && form != Form.EXTERNAL; }
    }

    static boolean attribute(InterlockingProject p, Page page) {
        var pin = p.combinations.inputs.get(page.id());
        return pin == null ? panelInput(p, page) : pin.attribute();
    }

    static boolean panelInput(InterlockingProject p, Page page) {
        return p.panelElements.containsKey(page.owner()) && InputCircuit.inputs(p,page.owner()).contains(page.member());
    }

    /** Resolve a receiving socket per reader output. Desk connections default to references
     * in both directions. The connect tool can add individual wires to the same expression. */
    static Lead lead(InterlockingProject p, Page page, LogicGraph graph, int socket) {
        var pin = p.combinations.inputs.get(page.id());
        if (pin != null && (pin.hidden() || pin.attribute())) return Lead.ATTRIBUTE;
        var explicit = graph.leads.get(socket);
        if (explicit != null) return explicit;
        if (p.panelElements.containsKey(page.owner()) || p.panelElements.containsKey(graph.get(socket).target))
            return Lead.ATTRIBUTE;
        return InputCircuit.atTerminal(graph, socket) ? Lead.WIRE : Lead.ATTRIBUTE;
    }

    // A regular digital jack also accepts attribute references alongside explicit wires.
    static boolean receiver(InterlockingProject p, Page page) {
        var pin = p.combinations.inputs.get(page.id());
        if (pin == null) return panelInput(p,page);
        var external = p.edits.externalBindings.get(page.id());
        return !pin.hidden() && p.combinations.canEdit(page) && (external==null||external.publish()&&!external.subscribe());
    }

    static Value value(InterlockingProject p, Page page) {
        var pin = p.combinations.inputs.get(page.id());
        if (pin == null && !panelInput(p,page)) throw new IllegalArgumentException("无此输入接点");
        if (p.combinations.receivesExternally(page)) return new Value(Form.EXTERNAL, false, null);
        var g = p.combinations.graph(page);
        if (g == null || g.nodes.size() == 1 && g.output().sources.getFirst() == 0)
            return new Value(Form.DEFAULT, pin!=null && pin.initial(), null);
        var root = g.get(g.output().sources.getFirst());
        // A disconnected branch is still the player's work. Never replace it in a quick edit.
        if (root != null && g.nodes.size() == 2) {
            if (root.op == Op.FALSE || root.op == Op.TRUE)
                return new Value(Form.CONSTANT, root.op == Op.TRUE, null);
            if (root.op == Op.READ && root.range.isEmpty() && root.also.isEmpty()
                    && root.extra.isEmpty() && !root.merged && root.combine.isEmpty())
                return new Value(Form.REFERENCE, false, new Page(root.target, root.port));
        }
        return new Value(Form.GRAPH, false, null);
    }

    static void set(InterlockingProject p, Page page, Page source, boolean high) {
        if (!receiver(p,page) || !value(p, page).simple())
            throw new IllegalArgumentException("请在条件图内修改接线");
        if (source != null && !InputCircuit.outputs(p, source.owner()).contains(source.member()))
            throw new IllegalArgumentException("未公开的输出");
        var g = new LogicGraph();
        var n = source == null ? g.add(high ? Op.TRUE : Op.FALSE, "", "", 10, 40)
                : g.add(Op.READ, source.owner(), source.member(), 10, 40);
        if (source != null) g.leads.put(n.id, Lead.ATTRIBUTE);
        g.wire(n.id, g.add(Op.RESULT, page.owner(), page.member(), 220, 40), 0);
        p.edits.graphs.put(page.id(), g);
    }

    static void reset(InterlockingProject p, Page page) {
        if (!receiver(p,page) || p.combinations.receivesExternally(page))
            throw new IllegalArgumentException("该接点由外线提供");
        p.edits.graphs.remove(page.id());
    }

    static String title(InterlockingProject p, Page result) {
        var member = p.definition(result);
        String name = p.portName(result.owner(), result.member());
        if (member == null) return name;
        String id = member.id();
        for (String prefix : List.of("routeActive_", "routeCode_")) {
            if (!id.startsWith(prefix)) continue;
            String suffix = id.substring(prefix.length());
            for (var w : p.plan.ways.values())
                if (w.id().startsWith(suffix) && p.combinations.master(result.owner()).equals(w.from()))
                    return name + " · " + p.name(w.id()) + " (" + suffix + ")";
        }
        if (p.fields(result.owner()).stream().anyMatch(m -> !m.key().equals(member.key()) && m.name().equals(name)))
            return name + " · " + id;
        return name;
    }

    static CombinationTemplate definition(InterlockingProject p, String owner) {
        var instance = p.edits.instances.get(owner);
        return instance == null ? null : p.edits.templates.get(instance.template());
    }

    static void define(InterlockingProject p, Page page, DigitalPort port) {
        var t = definition(p, page.owner());
        if (t == null) {
            p.combinations.changeInput(page, port);
            return;
        }
        var path = new Page(SELF, page.member()).id();
        if (t.inputs.entrySet().stream().anyMatch(e -> !path.equals(e.getKey()) && e.getValue().id().equals(port.id()))
                || t.definitions.values().stream().anyMatch(m -> m.id().equals(port.id())))
            throw new IllegalArgumentException("端口名称重复");
        t.inputs.put(path, port);
    }

    static void publish(InterlockingProject p, Page page, boolean enabled) {
        var port = p.combinations.inputs.get(page.id());
        if (port != null) {
            define(p, page, new DigitalPort(port.id(), port.name(), port.all(), port.initial(),
                    port.hidden(), port.attribute(), enabled));
            return;
        }
        var m = p.definition(page);
        if (m == null || m.device()) throw new IllegalArgumentException("请选择数字输出");
        var t = definition(p, page.owner());
        if (t != null && !p.combinations.canEdit(page)) {
            t.definitions.put(new Page(SELF, m.key()).id(),
                    new Member(m.key(), m.id(), m.name(), m.type(), !enabled, m.relay()));
        } else p.change(page, m.id(), m.name(), !enabled);
    }

    /** Name the selected expression and feed its existing consumers from that same virtual result.
     * The replacement keeps the output id, including any contacts wired to a board gate. */
    static Page publishGate(InterlockingProject p, Page page, LogicGraph graph, CircuitBoard.Circuit board,
                            int node, String name) {
        var gate = graph.get(node);
        if (page.member().startsWith("#") || gate == null || !gate.op.gate() && gate.op != Op.NOT)
            throw new IllegalArgumentException("请选择组合内的逻辑门");
        if (name.isBlank() || name.contains("/") || name.equals("output")
                || p.fields(page.owner()).stream().anyMatch(m -> m.id().equals(name))
                || p.combinations.pins(page.owner()).values().stream().anyMatch(in -> in.id().equals(name)))
            throw new IllegalArgumentException("请填写唯一的输出名称");
        var template = definition(p, page.owner());
        boolean shared = template != null && (board == null
                ? !p.combinations.canEdit(page) : !p.edits.boards.containsKey(page.owner()));
        var key = "@" + UUID.randomUUID();
        var result = new Page(shared ? SELF : page.owner(), key);
        var incoming = new InputCircuit();
        incoming.add(graph, node);
        var expression = incoming.finish(result, false);
        for (var n : expression.nodes) {
            if (n.op != Op.READ) continue;
            if (n.states().stream().anyMatch(CircuitBoard::isTap))
                throw new IllegalArgumentException("请用数字接点引出信号");
            if (board != null && !shared) {
                n.port = p.combinations.mapped(page.owner(), n.target, n.port);
                n.extra.replaceAll((id, port) -> p.combinations.mapped(page.owner(), n.target, port));
                n.target = p.bus.target(page.owner(), n.target);
            }
        }
        var member = new Member(key, name, name, Op.RESULT, false, RelayKind.VIRTUAL);
        (shared ? template.definitions : p.edits.definitions).put(result.id(), member);
        (shared ? template.graphs : p.edits.graphs).put(result.id(), expression);
        graph.nodes.set(graph.nodes.indexOf(gate), new Node(node, Op.READ, result.owner(), key, gate.x, gate.y));

        // Only prune the moved predecessors. A shared reader, second branch or loose node stays put.
        var pending = new ArrayDeque<>(gate.sources);
        while (!pending.isEmpty()) {
            var old = graph.get(pending.remove());
            if (old == null) continue;
            var used = board == null ? graph.connections() : board.connections();
            if (used.contains(old.id) || old.extra.keySet().stream().anyMatch(used::contains)) continue;
            graph.nodes.remove(old);
            pending.addAll(old.sources);
        }
        return new Page(page.owner(), key);
    }

    /** The socket is created once on the definition. Preserve the existing branch when extending it. */
    static Page expose(InterlockingProject p, Page owner, LogicGraph graph, int node, int index,
                       String name, boolean initial) {
        if (owner.member().startsWith("#")) throw new IllegalArgumentException("不能在条件图内声明属性");
        var target = graph.get(node);
        var pin = new Page(owner.owner(), "#" + UUID.randomUUID());
        var port = new DigitalPort(name, name, true, initial, false, true, false);
        define(p, pin, port);
        String address = definition(p, owner.owner()) == null ? owner.owner() : SELF;
        int old = target.sources.get(index);
        var read = graph.add(Op.READ, address, pin.member(), target.x - 200, target.y + 140);
        int id = read.id;
        if (old != 0) {
            var gate = graph.add(Op.AND, "", "", target.x, target.y);
            graph.wire(old, gate, 0);
            graph.wire(id, gate, 1);
            target.x += 210;
            id = gate.id;
        }
        graph.wire(id, target, index);
        return pin;
    }
}
