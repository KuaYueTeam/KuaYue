package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import java.util.*;
import java.util.function.Function;

/** Topology is bidirectional. Digital drives and contact controls never join two nets. */
final class CircuitNetwork {
    record Source(String owner, String circuit, int node) {}

    record Path(Page to, Source control, boolean inverted) {}

    private final Map<Page, List<Path>> edges = new LinkedHashMap<>();
    private final Map<Page, List<Source>> feeds = new LinkedHashMap<>();

    record Topology(Map<Page, List<Path>> edges, Map<Page, List<Source>> feeds) {
        Topology {
            edges = RelayPlan.lists(edges);
            feeds = RelayPlan.lists(feeds);
        }
    }

    private boolean frozen;

    Topology topology() {
        return new Topology(edges, feeds);
    }

    static CircuitNetwork frozen(Topology topology) {
        var network = new CircuitNetwork();
        network.edges.putAll(topology.edges());
        network.feeds.putAll(topology.feeds());
        network.frozen = true;
        return network;
    }

    private void editable() {
        if (frozen) throw new UnsupportedOperationException("Compiled topology is immutable");
    }

    void terminal(Page at) {
        editable();
        edges.computeIfAbsent(at, k -> new ArrayList<>());
    }

    boolean contains(Page at) {
        return edges.containsKey(at);
    }

    void feed(Page at, Source source) {
        editable();
        feeds.computeIfAbsent(at, k -> new ArrayList<>()).add(source);
    }

    boolean join(Page a, Page b, Source control, boolean inverted) {
        editable();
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
