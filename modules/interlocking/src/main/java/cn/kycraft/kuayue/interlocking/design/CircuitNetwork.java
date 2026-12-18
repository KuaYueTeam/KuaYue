package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;
import java.util.function.Function;

/** Topology is bidirectional. Digital drives and contact controls never join two nets. */
final class CircuitNetwork {
    record Source(String owner, String circuit, int node) {}

    private record Path(Page to, Source control, boolean inverted) {}

    private final Map<Page, List<Path>> edges = new LinkedHashMap<>();
    private final Map<Page, List<Source>> feeds = new LinkedHashMap<>();

    CircuitNetwork(BusModel model) {
        model.boards.forEach(
                (owner, board) -> {
                    model.taps(owner)
                            .keySet()
                            .forEach(t -> edges.put(new Page(owner, t), new ArrayList<>()));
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
                                    if (!join(
                                            new Page(owner, tap(name, w.a())),
                                            new Page(owner, tap(name, w.b())),
                                            w.contact()
                                                    ? new Source(owner, name, w.control())
                                                    : null,
                                            w.inverted())) model.issues.add(label + "导线端点缺失");
                                }
                                for (var f : c.feeds) {
                                    var at = new Page(owner, tap(name, f.point()));
                                    if (!edges.containsKey(at) || c.logic.get(f.source()) == null)
                                        model.issues.add(label + "供电连接失效");
                                    else
                                        feeds.computeIfAbsent(at, k -> new ArrayList<>())
                                                .add(new Source(owner, name, f.source()));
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
                                            join(
                                                    new Page(owner, tap(bundle, pin(here, f))),
                                                    new Page(peer, tap(bundle, pin(there, f))),
                                                    null,
                                                    false);
                                    });
                });
    }

    private boolean join(Page a, Page b, Source control, boolean inverted) {
        if (!edges.containsKey(a) || !edges.containsKey(b)) return false;
        edges.get(a).add(new Path(b, control, inverted));
        edges.get(b).add(new Path(a, control, inverted));
        return true;
    }

    Set<Source> sources() {
        var result = new LinkedHashSet<Source>();
        feeds.values().forEach(result::addAll);
        for (var paths : edges.values())
            for (var path : paths) if (path.control != null) result.add(path.control);
        return result;
    }

    // A possibly closed contact can turn a 1 into ?, never a proven 0 into 1.
    Value solve(Page start, Function<Source, Value> digital, Map<Page, Value> memo) {
        return solve(start, digital, memo, owner -> true);
    }

    Value solve(
            Page start,
            Function<Source, Value> digital,
            Map<Page, Value> memo,
            java.util.function.Predicate<String> connected) {
        if (!edges.containsKey(start) || !connected.test(start.owner())) return Value.UNKNOWN;
        var reach = new HashMap<Page, Boolean>();
        var queue = new ArrayDeque<Page>();
        queue.add(start);
        reach.put(start, true);
        Value result = Value.OFF;
        while (!queue.isEmpty()) {
            var at = queue.removeFirst();
            boolean sure = reach.get(at);
            for (var source : feeds.getOrDefault(at, List.of())) {
                var v = digital.apply(source);
                if (sure && v == Value.ON) result = Value.ON;
                else if (v != Value.OFF && result == Value.OFF) result = Value.UNKNOWN;
            }
            for (var path : edges.get(at)) {
                if (!connected.test(path.to.owner())) continue;
                var pos = path.control == null ? Value.ON : digital.apply(path.control);
                if (path.inverted) pos = pos.inverse();
                if (pos == Value.OFF) continue;
                boolean certain = sure && pos == Value.ON;
                var old = reach.get(path.to);
                if (old == null || !old && certain) {
                    reach.put(path.to, certain);
                    queue.addLast(path.to);
                }
            }
        }
        for (var e : reach.entrySet()) if (e.getValue()) memo.put(e.getKey(), result);
        return result;
    }
}
