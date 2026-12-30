package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.CircuitBoard.Point;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout.Role;
import java.util.*;

/**
 * A desk has two drawings. The TD5 owns the parts and physical coordinates.
 * This drawing owns local electrical seats, plus the groups shared by both views.
 * Only actual TD5 element keys may be used in a circuit.
 */
record PanelLayout(Point origin, int columns, Map<String, Unit> units,
                   Map<String, List<Integer>> lettering, Point drawingOffset) {
    static final int STEP = 272, ROW = 114;

    record Unit(String title, List<String> parts, Point seat) {
        Unit {
            parts = List.copyOf(parts);
            if (parts.isEmpty()) throw new IllegalArgumentException("盘面组合不能为空");
        }
        Unit at(Point point) { return new Unit(title, parts, point); }
        boolean grouped() { return !title.isEmpty(); }
    }

    PanelLayout {
        if (drawingOffset == null) drawingOffset = new Point(0, 0);
        units = Collections.unmodifiableMap(new LinkedHashMap<>(units));
        var labels = new LinkedHashMap<String,List<Integer>>();
        lettering.forEach((id, indices) -> labels.put(id, List.copyOf(indices)));
        lettering = Collections.unmodifiableMap(labels);
    }

    static PanelLayout fresh(Map<String,List<Integer>> lettering) {
        return new PanelLayout(new Point(0, 0), 0, Map.of(), lettering, new Point(0, 0));
    }

    // Track station captions separately from element captions. Free text placed
    // by the player has no owner and survives a change to the station grid.
    PanelLayout stationLabels(String area, int start, int end) {
        var occupied = new HashSet<Integer>();
        lettering.values().forEach(occupied::addAll);
        var next = new LinkedHashMap<>(lettering);
        var labels = new ArrayList<>(lettering.getOrDefault(area, List.of()));
        for (int i = start; i < end; i++) if (!occupied.contains(i)) labels.add(i);
        if (!labels.isEmpty()) next.put(area, labels);
        return new PanelLayout(origin, columns, units, next, drawingOffset);
    }

    String owner(String part) {
        for (var e : units.entrySet()) if (e.getValue().parts.contains(part)) return e.getKey();
        return part;
    }

    static void normalize(InterlockingProject p) {
        var layouts = p.edits.diagram.desks();
        layouts.keySet().retainAll(p.edits.panels.keySet());
        var plots = new HashMap<String,StationArrangement>();
        p.edits.panels.forEach((id, desk) -> {
            if (!p.plan.managedAreas.contains(desk.area())) return;
            var data = layouts.getOrDefault(id, fresh(Map.of()));
            if (data.columns == 0) {
                var station = plots.computeIfAbsent(desk.area(), area -> new StationArrangement(p, area));
                data = data.arrange(p, id, desk, station);
            }
            layouts.put(id, data.reconcile(desk));
        });
    }

    // Reserve the station width once. A moved desk never follows a later topology change.
    PanelLayout arrange(InterlockingProject p, String id, Td5Layout desk, StationArrangement plot) {
        var bounds = new ArrayList<>(plot.fixed.values());
        bounds.addAll(plot.positions.values());
        var x = bounds.stream().mapToDouble(Pt::x).summaryStatistics();
        int top = (int)bounds.stream().mapToDouble(Pt::y).min().orElse(0) - 270;
        for (var e : p.edits.diagram.desks().entrySet()) {
            var other = p.edits.panels.get(e.getKey());
            if (id.equals(e.getKey()) || other == null || !desk.area().equals(other.area())) continue;
            var data = e.getValue();
            if (data.columns > 0) top = Math.min(top, data.origin.y() - data.fullRows()*ROW - 320);
        }
        int count = id.equals(desk.area()) && !desk.elements().isEmpty()
                ? Math.clamp((int)Math.ceil((x.getMax()-x.getMin()) / STEP) + 1, 6, 128) : 4;
        int left = (int)(x.getCount() == 0 ? 0 : (x.getMin()+x.getMax())/2) - (count-1)*STEP/2;
        var origin = new Point(left,top);
        var next = new LinkedHashMap<String,Unit>();
        var used = new HashSet<Point>();
        record Cluster(String key, String title, String host, List<String> parts) {}
        var groups = new LinkedHashMap<String,Cluster>();
        var tracks = new HashMap<String,Set<String>>();
        for (var s : desk.strips()) if (!s.track().isBlank())
            tracks.computeIfAbsent(s.element(), k -> new LinkedHashSet<>()).add(s.track());
        desk.elements().forEach((part,e) -> {
            String host = e.source(), group = "", title = "";
            if (!host.equals("manual")) {
                if (e.role() == Role.BAND) {
                    var refs = tracks.getOrDefault(part, Set.of());
                    if (refs.size() == 1) {
                        host = refs.iterator().next();
                        group = "band/" + host;
                        title = p.name(host) + " 光带";
                    }
                } else if (host.startsWith("block/")) {
                    group = host;
                    host = host.substring(6);
                    var gate = p.plan.signals.get(host);
                    title = p.edits.names.getOrDefault(host,gate==null?p.name(host):gate.number()) + " 闭塞";
                } else if (p.plan.signals.containsKey(host) || p.plan.arms.containsKey(host)) {
                    group = "control/" + host;
                    var ca = Td5Layout.elementId(desk.area(),host,"CA");
                    var labels = lettering.getOrDefault(ca,List.of());
                    String number = p.plan.signals.containsKey(host)
                            ? p.edits.names.getOrDefault(host,p.plan.signals.get(host).number())
                            : labels.isEmpty() ? p.name(host).replace("号道岔","").replace("号岔","")
                                    : desk.labels().get(labels.getFirst()).text();
                    title = number + " 操纵";
                }
            }
            String key = group.isEmpty() ? part : "unit/" + InterlockingPlan.key(id + "/" + group);
            groups.putIfAbsent(key, new Cluster(key,title,host,new ArrayList<>()));
            groups.get(key).parts.add(part);
        });
        // Place on the projection of the actual host, with the most local controls nearest the station.
        var ordered = new ArrayList<>(groups.values());
        ordered.sort(Comparator.comparingInt((Cluster group) -> plot.fixed.containsKey(group.host)
                ? group.title.isEmpty() ? 1 : 0 : 2)
                .thenComparingDouble(g -> plot.fixed.getOrDefault(g.host,new Pt(0,0)).x()).thenComparing(g -> p.name(g.parts.getFirst())).thenComparing(Cluster::key));
        for (var g : ordered) {
            var host = plot.fixed.get(g.host);
            int target = host == null ? -1 : Math.clamp(Math.round((host.x()-left)/STEP),0,count-1);
            var seat = vacant(used,count,target);
            next.put(g.key,new Unit(g.title,g.parts,seat));
        }
        return new PanelLayout(origin,count,next,lettering,drawingOffset);
    }

    PanelLayout shiftDrawing(int dx, int dy) {
        if (dx == 0 && dy == 0) return this;
        return new PanelLayout(origin,columns,units,lettering,new Point(drawingOffset.x()+dx,drawingOffset.y()+dy));
    }

    // Always reserve the space occupied by the children. Folding only changes visibility.
    Map<String,Integer> headerRows() {
        var rows = new LinkedHashMap<String,Integer>();
        var extra = new HashMap<Integer,Integer>();
        var order = new ArrayList<>(units.keySet());
        order.sort(Comparator.comparingInt(id -> units.get(id).seat.y()));
        for (var id : order) {
            var u = units.get(id);
            int levels = u.grouped() ? Math.ceilDiv(u.parts.size(),2) : 0;
            rows.put(id, u.seat.y()+extra.merge(u.seat.x(),levels,Integer::sum));
        }
        return rows;
    }

    int fullRows() { return headerRows().values().stream().mapToInt(i -> i).max().orElse(0)+1; }

    Pt position(String id, int row) {
        var u = units.get(id);
        return new Pt(origin.x()+u.seat.x()*STEP,origin.y()-row*ROW+(u.grouped()?36:0));
    }

    private static Point vacant(Set<Point> used, int width, int target) {
        for (int y = 0; ; y++) {
            if (target < 0) {
                for (int x = 0; x < width; x++) {
                    var pt = new Point(x,y);
                    if (used.add(pt)) return pt;
                }
            } else {
                for (int d : new int[]{0,-1,1,-2,2}) {
                    var pt = new Point(target+d,y);
                    if (pt.x() >= 0 && pt.x() < width && used.add(pt)) return pt;
                }
            }
        }
    }

    /** Only reconcile membership. Rewiring, renaming and moving cells have no effect. */
    private PanelLayout reconcile(Td5Layout desk) {
        var missing = new LinkedHashSet<>(desk.elements().keySet());
        var used = new HashSet<Point>();
        var next = new LinkedHashMap<String,Unit>();
        for (var e : units.entrySet()) {
            var u = e.getValue();
            var parts = u.parts.stream().filter(missing::remove).toList();
            if (parts.isEmpty()) continue;
            if (!used.add(u.seat)) throw new IllegalArgumentException("盘面组合重叠");
            next.put(e.getKey(), parts.size() == u.parts.size() ? u : new Unit(u.title,parts,u.seat));
        }
        for (var key : missing) {
            next.put(key,new Unit("",List.of(key),vacant(used,columns,-1)));
        }
        if (next.equals(units)) return this;
        var owned = new LinkedHashMap<>(lettering);
        owned.keySet().removeIf(id -> !id.equals(desk.area()) && !desk.elements().containsKey(id));
        return new PanelLayout(origin,columns,next,owned,drawingOffset);
    }

    /** Merge only the accepted part. Never reassemble a group the player split up. */
    PanelLayout include(String part, PanelLayout desired, Td5Layout source, Td5Layout board) {
        var next = new LinkedHashMap<>(units);
        var key = desired.owner(part);
        var spec = desired.units.get(key);
        if (spec != null && spec.grouped()) {
            var existing = units.get(key);
            if (existing != null) {
                var parts = spec.parts.stream().filter(id -> id.equals(part) || existing.parts.contains(id)).toList();
                next.put(key, new Unit(existing.title,parts,existing.seat));
            } else if (spec.parts.stream().noneMatch(id -> !id.equals(part) && board.elements().containsKey(id))) {
                var taken = new HashSet<Point>();
                units.values().forEach(u -> taken.add(u.seat));
                var seat = spec.seat.x() < columns && !taken.contains(spec.seat)
                        ? spec.seat : vacant(taken,columns,Math.min(columns-1,spec.seat.x()));
                next.put(key,new Unit(spec.title,List.of(part),seat));
            }
        }
        var owned = new LinkedHashMap<>(lettering);
        for (var index : desired.lettering.getOrDefault(part,List.of())) {
            owned.computeIfAbsent(part,k -> new ArrayList<>()).add(board.labels().size());
            board.labels().add(source.labels().get(index));
        }
        return new PanelLayout(origin,columns,next,owned,drawingOffset).reconcile(board);
    }

    PanelLayout translated(int dx, int dy) {
        return new PanelLayout(new Point(origin.x()+dx,origin.y()+dy),columns,units,lettering,drawingOffset);
    }

    PanelLayout move(String key, int dx, int dy) {
        var u = units.get(key);
        var seat = new Point(Math.clamp(u.seat.x()+dx,0,columns-1),Math.max(0,u.seat.y()+dy));
        var next = new LinkedHashMap<>(units);
        units.forEach((k,v) -> { if (v.seat.equals(seat)) next.put(k,v.at(u.seat)); });
        next.put(key,u.at(seat));
        return new PanelLayout(origin,columns,next,lettering,drawingOffset);
    }

    PanelLayout group(Collection<String> parts, String name) {
        var chosen = new LinkedHashSet<>(parts);
        if (chosen.size() < 2) throw new IllegalArgumentException("请选择多个元件");
        var next = new LinkedHashMap<String,Unit>();
        var used = new HashSet<Point>();
        Point first = null;
        for (var e : units.entrySet()) {
            var u = e.getValue();
            var left = u.parts.stream().filter(k -> !chosen.contains(k)).toList();
            if (left.isEmpty()) {
                if (first == null) first = u.seat;
            } else {
                next.put(e.getKey(),left.size()==u.parts.size() ? u : new Unit(u.title,left,u.seat));
                used.add(u.seat);
            }
        }
        next.put("unit/"+CircuitBoard.key(), new Unit(CircuitBoard.name(name), List.copyOf(chosen),
                first == null ? vacant(used,columns,-1) : first));
        return new PanelLayout(origin,columns,next,lettering,drawingOffset);
    }

    PanelLayout rename(String key,String title) {
        var next = new LinkedHashMap<>(units);
        var u = next.get(key);
        next.put(key,new Unit(CircuitBoard.name(title),u.parts,u.seat));
        return new PanelLayout(origin,columns,next,lettering,drawingOffset);
    }

    PanelLayout dissolve(String key) {
        var next = new LinkedHashMap<>(units);
        var u = next.remove(key);
        var used = new HashSet<Point>();
        next.values().forEach(v -> used.add(v.seat));
        for (var part : u.parts) {
            next.put(part,new Unit("",List.of(part),vacant(used,columns,u.seat.x())));
        }
        return new PanelLayout(origin,columns,next,lettering,drawingOffset);
    }

    PanelLayout withoutLabel(int index) {
        var next = new LinkedHashMap<String,List<Integer>>();
        lettering.forEach((k,l) -> next.put(k,l.stream().filter(i -> i != index)
                .map(i -> i > index ? i-1 : i).toList()));
        return new PanelLayout(origin,columns,units,next,drawingOffset);
    }
}
