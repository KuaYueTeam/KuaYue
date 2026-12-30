package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import java.util.*;

/** Rectangle in whole TD5 cells relative to the current top left. */
record PanelBounds(int left, int top, int right, int bottom) {
    // New hand-drawn grids are rendered interactively and materialized as blocks on installation.
    static final int MAX_SIDE = 1024;

    static PanelBounds current(Td5Layout board) {
        return new PanelBounds(0, 0, board.columns(), board.rows());
    }

    int columns() { return right - left; }
    int rows() { return bottom - top; }

    static PanelBounds occupied(Td5Layout board) {
        var x = new DoubleSummaryStatistics();
        var y = new DoubleSummaryStatistics();
        java.util.function.Consumer<XY> point = p -> { x.accept(p.x()); y.accept(p.y()); };
        for (var f : board.fixtures()) {
            x.accept(f.pos().x() + Math.min(-f.radius(), f.post()) / WIDTH);
            x.accept(f.pos().x() + Math.max(f.radius(), f.post()) / WIDTH);
            y.accept(f.pos().y() - f.radius() / HEIGHT);
            y.accept(f.pos().y() + f.radius() / HEIGHT);
        }
        board.strips().forEach(s -> s.path().forEach(point));
        for (var label : board.labels()) {
            double half = (label.size() == 6 ? 7.5 : 19.5) / WIDTH;
            x.accept(label.pos().x() - half);
            x.accept(label.pos().x() + half);
            y.accept(label.pos().y() - .2);
            y.accept(label.pos().y() + .2);
        }
        board.cuts().forEach(c -> point.accept(c.pos()));
        for (var j : board.junctions()) {
            point.accept(j.pos());
            j.arcs().forEach(a -> a.forEach(point));
            j.exitTips().values().forEach(point);
        }
        // An existing part may have its centre on the rim. Never enlarge the other sides.
        if (x.getCount() == 0) return new PanelBounds(board.columns(), board.rows(), 0, 0);
        return new PanelBounds(Math.max(0, (int)Math.floor(x.getMin())), Math.max(0, (int)Math.floor(y.getMin())),
                Math.min(board.columns(), (int)Math.ceil(x.getMax())), Math.min(board.rows(), (int)Math.ceil(y.getMax())));
    }

    record Edge(int x, int y) {}

    /** Only the metallic rim and the handles start a resize, even with parts in the outer cells. */
    static Edge hit(Td5Layout board, Pt p, double scale) {
        double width = board.columns() * WIDTH, height = board.rows() * HEIGHT;
        double pad = 16 + 4 / scale;
        if (p.x() < -pad || p.x() > width + pad || p.y() < -pad || p.y() > height + pad) return null;
        int x = p.x() < 0 ? -1 : p.x() > width ? 1 : 0;
        int y = p.y() < 0 ? -1 : p.y() > height ? 1 : 0;
        // At overview zoom the resize handles can extend into the outermost row of cells.
        boolean atX = Math.min(Math.abs(p.x()+16), Math.abs(p.x()-width-16)) * scale <= 4;
        boolean atY = Math.min(Math.abs(p.y()+16), Math.abs(p.y()-height-16)) * scale <= 4;
        if (x == 0 && atX && (atY || Math.abs(p.y()-height/2)*scale <= 4))
            x = p.x() < width / 2 ? -1 : 1;
        if (y == 0 && atY && (atX || Math.abs(p.x()-width/2)*scale <= 4))
            y = p.y() < height / 2 ? -1 : 1;
        if (x == 0 && y == 0) return null;
        return new Edge(x, y);
    }

    PanelBounds drag(Td5Layout board, Edge edge, Pt from, Pt to) {
        int w = board.columns(), h = board.rows();
        long dx = Math.round((to.x()-from.x()) / WIDTH), dy = Math.round((to.y()-from.y()) / HEIGHT);
        return new PanelBounds(
                edge.x < 0 ? Math.clamp(dx, Math.min(w - MAX_SIDE, 0), Math.min(w - 1, left)) : 0,
                edge.y < 0 ? Math.clamp(dy, Math.min(h - MAX_SIDE, 0), Math.min(h - 1, top)) : 0,
                edge.x > 0 ? Math.clamp(w + dx, Math.max(1, right), Math.max(w, MAX_SIDE)) : w,
                edge.y > 0 ? Math.clamp(h + dy, Math.max(1, bottom), Math.max(h, MAX_SIDE)) : h);
    }

    XY shift(XY p) { return new XY(p.x() - left, p.y() - top); }
    List<XY> shift(List<XY> path) { return path.stream().map(this::shift).toList(); }

    Td5Layout apply(Td5Layout board) {
        var resized = new Td5Layout(board.area(), columns(), rows(), board.elements(), board.strips(),
                board.fixtures(), board.labels(), board.junctions(), board.cuts());
        if (left == 0 && top == 0) return resized;
        // Translation affects geometry only. The element keys, letter indices and terminals stay put.
        var copy = resized.copy();
        copy.fixtures().replaceAll(f -> new Fixture(f.element(), shift(f.pos()), f.color(), f.radius(), f.post()));
        copy.strips().replaceAll(s -> new Strip(s.element(), s.track(), shift(s.path())));
        copy.labels().replaceAll(l -> new Label(l.text(), shift(l.pos()), l.size()));
        copy.cuts().replaceAll(c -> new Cut(shift(c.pos()), c.angle()));
        copy.junctions().replaceAll(j -> {
            var tips = new LinkedHashMap<Integer, XY>();
            j.exitTips().forEach((k, pos) -> tips.put(k, shift(pos)));
            return new Junction(j.device(), j.name(), shift(j.pos()), j.directions(),
                    j.arcs().stream().map(this::shift).toList(), tips);
        });
        return copy;
    }

    void commit(InterlockingProject p, String id, Td5Layout original) {
        var board = p.edits.panels.computeIfAbsent(id, key -> {
            p.edits.diagram.panelTitles().put(id, "主盘");
            return original.copy();
        });
        p.edits.panels.put(id, apply(board));
        p.edits.diagram.desks().computeIfPresent(id, (k,d) -> d.shiftDrawing(-left, -top));
    }
}
