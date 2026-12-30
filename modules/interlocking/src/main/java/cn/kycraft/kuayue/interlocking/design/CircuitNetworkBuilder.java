package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.CircuitNetwork.Source;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;

/** Resolves authoring objects and reports invalid wiring before creating a network. */
final class CircuitNetworkBuilder {
    static CircuitNetwork build(BusModel model) {
        var network = new CircuitNetwork();
        model.boards.forEach(
                (owner, board) -> {
                    model.taps(owner).keySet().forEach(t -> network.terminal(new Page(owner, t)));
                    board.circuits.forEach(
                            (name, c) -> {
                                String label = model.p.name(owner) + " · " + name + " ";
                                for (String error : c.logic.errors())
                                    model.issues.add(label + error);
                                var used = c.connections();
                                for (var n : c.logic.nodes)
                                    if (n.op == Op.READ) {
                                        String target = model.target(owner, n.target);
                                        for (String port : n.reads(used))
                                            if (!model.p.objects.containsKey(target)
                                                    || !model.p
                                                            .visiblePorts(owner, target, n.range)
                                                            .contains(
                                                                    model.p.combinations.mapped(
                                                                            owner, n.target, port)))
                                                model.issues.add(
                                                        label + "#" + n.id + " 缺少读取对象或端口 " + port);
                                    }
                                for (var w : c.wires) {
                                    if (w.contact() && c.logic.get(w.control()) == null)
                                        model.issues.add(label + "接点未接控制");
                                    if (!network.join(
                                            new Page(owner, tap(name, w.a())),
                                            new Page(owner, tap(name, w.b())),
                                            w.contact()
                                                    ? new Source(owner, name, w.control())
                                                    : null,
                                            w.inverted())) model.issues.add(label + "导线端点缺失");
                                }
                                for (var f : c.feeds) {
                                    var at = new Page(owner, tap(name, f.point()));
                                    if (!network.contains(at) || c.logic.get(f.source()) == null)
                                        model.issues.add(label + "供电连接失效");
                                    else network.feed(at, new Source(owner, name, f.source()));
                                }
                            });
                });
        model.p.edits.diagram.wire(model, network);
        return network;
    }
}
