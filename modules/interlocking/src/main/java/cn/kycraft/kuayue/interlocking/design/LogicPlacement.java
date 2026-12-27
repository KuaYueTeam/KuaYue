package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.LogicGraph.Node;
import java.util.*;

/** A view of a logic page, independent of the electrical graph and of LDLib. */
final class LogicPlacement {
    private LogicPlacement() {}

    record Point(int x, int y) {
        void move(Node n) {
            n.x = x;
            n.y = y;
        }
    }

    // Some supplied packs append all new contacts at (0,0). Do not rewrite a template
    // or create an undo entry simply because someone followed a reference to it.
    static Map<Integer, Point> display(LogicGraph graph) {
        var occupied = new HashSet<Point>();
        for (var n : graph.nodes)
            if (!occupied.add(new Point(n.x, n.y))) return arrange(graph);
        return Map.of();
    }

    static int width(Node node) {
        return switch (node.op) {
            case READ, STATE, BIND, POINTS, OUTPUT, CODE, LAMP -> 204;
            default -> 150;
        };
    }

    static int height(Node node) {
        return Math.max(DesignTemplates.height(node) + 20, 56 + 18 * node.sources.size());
    }

    // Work from the inputs towards the sinks. Native order breaks ties between rows.
    // A page may be unfinished or cyclic while it is being authored.
    static Map<Integer, Point> arrange(LogicGraph graph) {
        var pins = new HashMap<Integer, Node>();
        var pending = new LinkedHashMap<Node, Integer>();
        var children = new HashMap<Node, List<Node>>();
        var columns = new HashMap<Node, Integer>();
        for (var node : graph.nodes) {
            pins.put(node.id, node);
            node.extra.keySet().forEach(pin -> pins.put(pin, node));
        }
        var ready = new ArrayDeque<Node>();
        for (var node : graph.nodes) {
            int count = 0;
            for (int pin : node.sources) {
                Node source = pins.get(Math.abs(pin));
                if (source == null || source == node) continue;
                children.computeIfAbsent(source, k -> new ArrayList<>()).add(node);
                count++;
            }
            if (count == 0) ready.add(node);
            pending.put(node, count);
        }
        var result = new LinkedHashMap<Integer, Point>();
        var floors = new HashMap<Integer, Integer>();
        while (!pending.isEmpty()) {
            if (ready.isEmpty()) ready.add(pending.keySet().iterator().next());
            var node = ready.remove();
            pending.remove(node);
            int column = columns.getOrDefault(node, 0);
            var centers = new IntSummaryStatistics();
            for (int pin : node.sources) {
                var source = pins.get(Math.abs(pin));
                if (source != null && result.containsKey(source.id))
                    centers.accept(result.get(source.id).y + height(source) / 2);
            }
            int y = floors.getOrDefault(column, 16);
            if (centers.getCount() > 0)
                y = Math.max(y, (centers.getMin() + centers.getMax() - height(node)) / 2);
            result.put(node.id, new Point(16 + 249 * column, y));
            floors.put(column, y + height(node) + 18);
            for (var child : children.getOrDefault(node, List.of())) {
                if (!pending.containsKey(child)) continue;
                columns.merge(child, column + 1, Math::max);
                if (pending.merge(child, -1, Integer::sum) == 0) ready.add(child);
            }
        }
        return result;
    }
}
