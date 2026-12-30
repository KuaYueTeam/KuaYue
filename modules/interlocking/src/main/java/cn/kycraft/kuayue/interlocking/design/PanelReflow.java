package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import java.util.*;

/** Move the surviving standard parts together when station columns change.
 * This operation cannot create or delete a single electrical endpoint. */
record PanelReflow(Td5Layout board, PanelLayout layout) {
    static boolean needed(Td5Layout now, Td5Layout goal, Set<String> standard) {
        var common = new HashSet<>(standard);
        common.retainAll(now.elements().keySet());
        common.retainAll(goal.elements().keySet());
        if (common.isEmpty()) return false;
        return common.stream().anyMatch(id -> !now.elements().get(id).name().equals(goal.elements().get(id).name()))
                || !new HashSet<>(now.strips().stream().filter(s -> common.contains(s.element())).toList())
                .equals(new HashSet<>(goal.strips().stream().filter(s -> common.contains(s.element())).toList()))
                || !new HashSet<>(now.fixtures().stream().filter(f -> common.contains(f.element())).toList())
                .equals(new HashSet<>(goal.fixtures().stream().filter(f -> common.contains(f.element())).toList()))
                || !goal.cuts().containsAll(now.cuts()) || !goal.junctions().containsAll(now.junctions());
    }

    static PanelReflow plan(Td5Layout now, PanelLayout current, Td5Layout goal, PanelLayout desired,
                            Set<String> standard) {
        var fixed = new HashSet<>(now.elements().keySet());
        fixed.removeAll(standard);
        var next = new Td5Layout(now.area(), Math.max(now.columns(),goal.columns()),
                Math.max(now.rows(),goal.rows()), new LinkedHashMap<>(now.elements()), new ArrayList<>(),
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>(goal.junctions()), new ArrayList<>(goal.cuts()));
        for (var id : standard) {
            var old = now.elements().get(id);
            if (old == null) continue;
            var target = goal.elements().get(id);
            if (target == null || target.role()!=old.role() || !target.source().equals(old.source())
                    || target.maintained()!=old.maintained())
                throw new IllegalArgumentException("请核对 "+old.name()+" 的接口");
            next.elements().put(id,target);
        }
        for (var f : goal.fixtures()) if (standard.contains(f.element()) && now.elements().containsKey(f.element()))
            next.fixtures().add(f);
        for (var s : goal.strips()) if (standard.contains(s.element()) && now.elements().containsKey(s.element()))
            next.strips().add(s);
        for (var f : now.fixtures()) if (fixed.contains(f.element())) {
            for (var other : next.fixtures()) if (!fixed.contains(other.element())
                    && Math.hypot((other.pos().x()-f.pos().x())*WIDTH,(other.pos().y()-f.pos().y())*HEIGHT)
                    < other.radius()+f.radius())
                throw new IllegalArgumentException(now.elements().get(f.element()).name()+" 占用了新格位");
            next.fixtures().add(f);
        }
        for (var s : now.strips()) if (fixed.contains(s.element())) {
            for (var other : next.strips()) if (!fixed.contains(other.element()) && overlap(s.path(),other.path()))
                throw new IllegalArgumentException(now.elements().get(s.element()).name()+" 与新光带重叠");
            next.strips().add(s);
        }
        var labels = new LinkedHashMap<String,List<Integer>>();
        var standardLabels = desired.stationLabels(now.area(), 0, goal.labels().size());
        copyLabels(goal, standardLabels, next, labels, false, fixed);
        copyLabels(now, current, next, labels, true, fixed);
        if (next.columns() > PanelBounds.MAX_SIDE || next.rows() > PanelBounds.MAX_SIDE)
            throw new IllegalArgumentException("超出盘面尺寸上限");
        for (var f : next.fixtures()) PanelBrush.bounds(next, f.pos());
        for (var s : next.strips()) for (var pt : s.path()) PanelBrush.bounds(next, pt);
        for (var l : next.labels()) PanelBrush.bounds(next, l.pos());
        for (var c : next.cuts()) PanelBrush.bounds(next, c.pos());
        for (var j : next.junctions()) {
            PanelBrush.bounds(next, j.pos());
            for (var arc : j.arcs()) for (var pt : arc) PanelBrush.bounds(next, pt);
            for (var pt : j.exitTips().values()) PanelBrush.bounds(next, pt);
        }
        return new PanelReflow(next, new PanelLayout(current.origin(), current.columns(), current.units(),
                labels, current.drawingOffset()));
    }

    private static void copyLabels(Td5Layout from, PanelLayout layout, Td5Layout to,
                                   Map<String,List<Integer>> indices, boolean custom, Set<String> fixed) {
        var owners = new HashMap<Integer,String>();
        layout.lettering().forEach((key, rows) -> rows.forEach(i -> owners.put(i, key)));
        for (int i=0; i<from.labels().size(); i++) {
            String id = owners.get(i);
            if (custom != (id == null || fixed.contains(id))) continue;
            if (id != null && !id.equals(to.area()) && !to.elements().containsKey(id)) continue;
            var label = from.labels().get(i);
            if (custom && to.labels().stream().anyMatch(l -> l.pos().equals(label.pos()))) {
                if (id == null && to.labels().contains(label)) continue;
                throw new IllegalArgumentException("文字「"+label.text()+"」占用了新格位");
            }
            if (id != null) indices.computeIfAbsent(id,k -> new ArrayList<>()).add(to.labels().size());
            to.labels().add(label);
        }
    }

    void apply(InterlockingProject p) {
        p.edits.panels.put(board.area(),board.copy());
        p.edits.diagram.desks().put(board.area(),layout);
    }

    // Endpoints and crossings are allowed. Only a shared length of rail is ambiguous.
    static boolean overlap(List<XY> a, List<XY> b) {
        double eps=1e-6;
        for (int i=1; i<a.size(); i++) {
            var start=a.get(i-1);
            double dx=a.get(i).x()-start.x(), dy=a.get(i).y()-start.y();
            double length=Math.hypot(dx,dy);
            if (length<eps) continue;
            dx/=length;
            dy/=length;
            for (int j=1; j<b.size(); j++) {
                double x=b.get(j-1).x()-start.x(), y=b.get(j-1).y()-start.y();
                double u=b.get(j).x()-start.x(), v=b.get(j).y()-start.y();
                if (Math.abs(x*dy-y*dx)>eps || Math.abs(u*dy-v*dx)>eps) continue;
                double lo=x*dx+y*dy, hi=u*dx+v*dy;
                if (Math.min(length,Math.max(lo,hi))-Math.max(0,Math.min(lo,hi))>eps) return true;
            }
        }
        return false;
    }
}
