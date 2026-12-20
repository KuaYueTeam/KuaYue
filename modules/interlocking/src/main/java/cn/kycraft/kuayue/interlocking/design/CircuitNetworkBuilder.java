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
        model.neighbors.forEach(
                (e, other) -> {
                    String owner = e.owner(), peer = other.owner();
                    if (owner.compareTo(peer) > 0
                            || owner.equals(peer) && e.leg().compareTo(other.leg()) >= 0) return;
                    var here = model.mount(owner).terminal(e.leg());
                    var there = model.mount(peer).terminal(other.leg());
                    if (here == null || there == null) return;
                    model.p
                            .edits
                            .buses
                            .get(model.parents.get(owner))
                            .bundles
                            .forEach(
                                    (bundle, fields) -> {
                                        var required = GraphType.Bundle.bits(fields);
                                        for (var id : List.of(owner, peer)) {
                                            var board = model.board(id);
                                            if (board == null) return;
                                            var c = board.circuits.get(bundle);
                                            if (c == null
                                                    || !c.bundle
                                                    || !GraphType.Bundle.bits(c.fields)
                                                            .equals(required)) return;
                                        }
                                        for (var f : fields)
                                            network.join(
                                                    new Page(owner, tap(bundle, pin(here, f))),
                                                    new Page(peer, tap(bundle, pin(there, f))),
                                                    null,
                                                    false);
                                    });
                });
        return network;
    }
}
