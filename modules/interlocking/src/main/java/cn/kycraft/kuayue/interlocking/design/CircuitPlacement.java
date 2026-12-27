package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;

import java.util.*;

/** Find a free spot for a palette click, in the same coordinates as the copper drawing. */
final class CircuitPlacement {
    private CircuitPlacement() {}

    static int pinX(LogicGraph.Node n, int socket) {
        return n.x + (socket * 2 - n.sources.size() + 1) * 14;
    }

    private record Segment(int x1, int y1, int x2, int y2) {
        boolean crosses(int x, int y) {
            // Separating axes of the padded node box and the wire segment.
            if (x + 49 < Math.min(x1, x2) || x - 49 > Math.max(x1, x2)
                    || y + 21 < Math.min(y1, y2) || y - 21 > Math.max(y1, y2)) return false;
            double dx = (double) x2 - x1, dy = (double) y2 - y1;
            return Math.abs(dx * (y - (double) y1) - dy * (x - (double) x1))
                    <= 49 * Math.abs(dy) + 21 * Math.abs(dx);
        }
    }

    private static void digital(List<Segment> lines, LogicGraph.Node n, int x, int y) {
        if (n == null) return;
        int top = n.y + 14, bend = (top + y) / 2;
        lines.add(new Segment(n.x, top, n.x, bend));
        lines.add(new Segment(n.x, bend, x, bend));
        lines.add(new Segment(x, bend, x, y));
    }

    static Point free(Circuit c, Map<String, Point> ends, int x, int y, int halfWidth, int halfHeight) {
        var lines = new ArrayList<Segment>();
        for (var pt : ends.values()) lines.add(new Segment(pt.x(), pt.y(), pt.x(), pt.y()));
        for (var wire : c.wires) {
            var a = ends.get(wire.a());
            var b = ends.get(wire.b());
            if (a == null || b == null) continue;
            lines.add(new Segment(a.x(), a.y(), b.x(), b.y()));
            if (wire.contact()) {
                int midX = (a.x() + b.x()) / 2, midY = (a.y() + b.y()) / 2;
                lines.add(new Segment(midX, midY, midX, midY - 13));
                digital(lines, c.logic.get(wire.control()), midX, midY - 11);
            }
        }
        for (var f : c.feeds) {
            var to = ends.get(f.point());
            if (to != null) digital(lines, c.logic.get(f.source()), to.x(), to.y() - 3);
        }
        int bottom = y;
        for (var n : c.logic.nodes) {
            bottom = Math.max(bottom, n.y);
            for (int i = 0; i < n.sources.size(); ++i)
                digital(lines, c.logic.get(n.sources.get(i)), pinX(n, i), n.y - 14);
        }
        Point best = null;
        int score = Integer.MAX_VALUE;
        for (int j = 0; j <= 48; j++) {
            int dy = (j % 2 == 0 ? -1 : 1) * ((j + 1) / 2) * 12;
            for (int i = -16; i <= 16; ++i) {
                int dx = i * 16, px = x + dx, py = y + dy;
                int cost = dx * dx + dy * dy;
                if (Math.abs(dx) + 46 > halfWidth || Math.abs(dy) + 19 > halfHeight) cost += 1_000_000;
                if (cost >= score) continue;
                if (c.logic.nodes.stream().anyMatch(n -> Math.abs(px - n.x) < 96 && Math.abs(py - n.y) < 42)
                        || lines.stream().anyMatch(s -> s.crosses(px, py))) continue;
                if (cost == 0) return new Point(px, py);
                score = cost;
                best = new Point(px, py);
            }
        }
        if (best != null) return best;
        for (var pt : ends.values()) bottom = Math.max(bottom, pt.y());
        return new Point(x, bottom + 48);
    }
}
