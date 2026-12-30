package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import java.util.*;
import static cn.kycraft.kuayue.interlocking.design.DiagramData.Anchor;

/** Routes ink on this sheet only. Survey vertex IDs, never crossings on the
 * screen, determine which edges meet. No train route or switch state is used. */
final class RailGuide {
    // A vertex is either a survey site (t == 0), or an interior cut on a span.
    private record Vertex(String key, double t) implements Comparable<Vertex> {
        @Override public int compareTo(Vertex v) {
            int c = key.compareTo(v.key);
            return c == 0 ? Double.compare(t, v.t) : c;
        }
    }
    private record Pair(Vertex from, Vertex to) {}
    private record Arc(Vertex from, Vertex to, int id, List<Pt> shape, double length) {}
    private record Step(Vertex vertex, double distance) {}
    record Route(List<Pt> points, List<Integer> edges) {
        private static final Route NONE = new Route(List.of(), List.of());
        Route reverse() { return new Route(points.reversed(), edges.reversed()); }
    }

    private final Map<String, Vertex> seats = new HashMap<>();
    private final Map<Vertex, List<Arc>> exits = new HashMap<>();
    private final Map<Pair, Route> cache = new HashMap<>();

    RailGuide(StationArrangement drawing, InterlockingPlan plan) {
        this(drawing.rails, plan, drawing.railAnchors());
    }

    RailGuide(Map<String, List<Pt>> rails, InterlockingPlan plan, Map<String, Anchor> anchors) {
        var cuts = new HashMap<String, NavigableSet<Double>>();
        anchors.forEach((id, seat) -> {
            if (seat.dx() != 0 || seat.dy() != 0) return;
            String span = seat.span();
            if (span.isEmpty()) {
                String site = plan.sites.get(seat.device());
                if (site != null) seats.put(id, new Vertex(site, 0));
            } else if (rails.containsKey(span) && plan.ends.containsKey(span)) {
                double t = Math.clamp(seat.t(), 0, 1);
                seats.put(id, vertex(plan, span, t));
                if (t > 0 && t < 1) cuts.computeIfAbsent(span, k -> new TreeSet<>()).add(t);
            }
        });
        // Split only the drawing at occupied positions. Keep distinct parallel
        // spans, even when both ends coincide. Both directions share a lane ID.
        int edge = 0;
        for (String span : new TreeSet<>(rails.keySet())) {
            if (!plan.ends.containsKey(span)) continue;
            var stops = cuts.computeIfAbsent(span, key -> new TreeSet<>());
            stops.add(1.);
            double start = 0;
            for (double stop : stops) {
                var a = vertex(plan, span, start);
                var b = vertex(plan, span, stop);
                var line = section(rails.get(span), start, stop);
                double length = 0;
                for (int i = 1; i < line.size(); i++) length += line.get(i-1).dist(line.get(i));
                exits.computeIfAbsent(a, k -> new ArrayList<>()).add(new Arc(a, b, edge, line, length));
                exits.computeIfAbsent(b, k -> new ArrayList<>()).add(new Arc(b, a, edge, line.reversed(), length));
                edge++;
                start = stop;
            }
        }
    }

    private static Vertex vertex(InterlockingPlan plan, String span, double t) {
        var ends = plan.ends.get(span);
        return t == 0 ? new Vertex(ends.a(), 0) : t == 1 ? new Vertex(ends.b(), 0) : new Vertex(span, t);
    }

    List<Pt> between(String from, String to) { return path(from, to).points(); }

    Route path(String from, String to) {
        var a = seats.get(from);
        var b = seats.get(to);
        if (a == null || b == null || a.equals(b)) return Route.NONE;
        // Canonical direction also makes ties stable over reload and reversal.
        boolean reverse = a.compareTo(b) > 0;
        var route = cache.computeIfAbsent(reverse ? new Pair(b, a) : new Pair(a, b), this::find);
        return reverse ? route.reverse() : route;
    }

    private Route find(Pair pair) {
        var best = new HashMap<Vertex, Double>();
        var previous = new HashMap<Vertex, Arc>();
        var queue = new PriorityQueue<>(Comparator.comparingDouble(Step::distance).thenComparing(Step::vertex));
        best.put(pair.from, 0.);
        queue.add(new Step(pair.from, 0));
        while (!queue.isEmpty()) {
            var step = queue.remove();
            if (step.distance > best.get(step.vertex)) continue;
            if (step.vertex.equals(pair.to)) break;
            for (var arc : exits.getOrDefault(step.vertex, List.of())) {
                double distance = step.distance + arc.length;
                if (distance >= best.getOrDefault(arc.to, Double.POSITIVE_INFINITY)) continue;
                best.put(arc.to, distance);
                previous.put(arc.to, arc);
                queue.add(new Step(arc.to, distance));
            }
        }
        if (!previous.containsKey(pair.to)) return Route.NONE;
        var chain = new ArrayDeque<Arc>();
        for (var v = pair.to; !v.equals(pair.from); ) {
            var arc = previous.get(v);
            chain.push(arc);
            v = arc.from;
        }
        var points = new ArrayList<Pt>();
        var edges = new ArrayList<Integer>();
        for (var arc : chain) {
            edges.add(arc.id);
            for (var pt : arc.shape) append(points, pt);
        }
        return points.size() < 2 ? Route.NONE : new Route(List.copyOf(points), List.copyOf(edges));
    }

    private static void append(List<Pt> out,Pt c){
        if(!out.isEmpty()&&out.getLast().dist(c)<1.e-5)return;
        if(out.size()>=2){
            Pt a=out.get(out.size()-2),b=out.getLast();
            double ux=b.x()-a.x(),uy=b.y()-a.y(),vx=c.x()-b.x(),vy=c.y()-b.y();
            if(ux*vx+uy*vy>=0&&Math.abs(ux*vy-uy*vx)<1.e-6*a.dist(c))out.removeLast();
        }
        out.add(c);
    }
    static List<Pt> section(List<Pt> points,double from,double to){
        if(from>to)return section(points,to,from).reversed();
        double total=0;
        for(int i=1;i<points.size();i++)total+=points.get(i-1).dist(points.get(i));
        var part=new ArrayList<Pt>();
        double pos=0;
        for(int i=1;i<points.size();i++){
            var a=points.get(i-1);var b=points.get(i);double length=a.dist(b);
            if(length<1.e-6)continue;
            if(pos+length>=from*total&&pos<=to*total){
                append(part,a.mix(b,Math.clamp((from*total-pos)/length,0,1)));
                append(part,a.mix(b,Math.clamp((to*total-pos)/length,0,1)));
            }
            pos+=length;
        }
        return part;
    }

    // Shift all parallel conductors by their own pitch. Intersect adjacent offset
    // segments at bends, limiting the miter at very sharp changes of heading.
    static List<Pt> offset(List<Pt> line,double amount){
        if(line.size()<2)return line;
        var result=new ArrayList<Pt>();
        var start = line.getFirst();
        var end = line.getLast();
        double sign = end.x() == start.x() ? Math.signum(end.y() - start.y()) : Math.signum(end.x() - start.x());
        if (sign == 0) sign = 1;
        var normals=sections(line);
        for(int i=0;i<line.size();i++){
            var n=normals.get(i);
            result.add(line.get(i).add(n.x()*amount*sign,n.y()*amount*sign));
        }
        return result;
    }

    // The two faces of a ribbon must meet on the same section at every corner.
    // Keep one normal per vertex, including the inside of a very sharp return.
    static List<Pt> sections(List<Pt> line) {
        if (line.size()<2) return List.of();
        var result = new ArrayList<Pt>(line.size());
        Pt prev = null;
        for (int i = 0; i < line.size(); i++) {
            var p = line.get(i);
            Pt next = prev;
            if (i + 1 < line.size()) {
                var q = line.get(i + 1);
                double length = Math.max(.00001, p.dist(q));
                next = new Pt((p.y() - q.y()) / length, (q.x() - p.x()) / length);
            }
            if (prev == null) prev = next;
            double divisor = Math.max(.25, 1 + prev.x() * next.x() + prev.y() * next.y());
            result.add(new Pt((prev.x() + next.x()) / divisor, (prev.y() + next.y()) / divisor));
            prev = next;
        }
        return result;
    }

    static List<Pt> route(List<Pt> guide, CircuitLeads.Pin first, CircuitLeads.Pin second) {
        var start = first.at();
        var end = second.at();
        if (guide.size() < 2) return List.of(start, end);
        // Fit the bundle once. A strand follows its own parallel through the
        // bend, right up to the horizontal entry into the terminal bank.
        var a = start.add(0, -first.offset());
        var b = end.add(0, -second.offset());
        var center = fit(guide, a, first.right() ? 1 : -1, b, second.right() ? 1 : -1);
        if (center.size() < 3) return List.of(start, end);
        if (first.offset() == 0 && second.offset() == 0) return center;
        var normals = sections(center);
        var path = new ArrayList<Pt>();
        path.add(start);
        double amount = first.right() ? first.offset() : -first.offset();
        for (int i = 1; i < center.size() - 1; i++) {
            var n = normals.get(i);
            append(path, center.get(i).add(amount * n.x(), amount * n.y()));
        }
        append(path, end);
        return path;
    }

    // Leave space for the outermost conductor and the socket marker.
    private static final double LEAD = 22;
    private static final double RETURN_PITCH = 36;

    private static List<Pt> fit(List<Pt> guide, Pt a, int left, Pt b, int right) {
        if (guide.size() == 2 && Math.abs(a.y()-b.y()) < .001) return List.of(a,b);
        // Orient a single knee from the horizontal track towards the diverging leg.
        if (guide.size() == 3) {
            if (Math.abs(guide.get(0).y() - guide.get(1).y()) < .001) {
                var knee = knee(guide,a,left,b,right);
                if (knee != null) return knee;
            } else if (Math.abs(guide.get(1).y() - guide.get(2).y()) < .001) {
                var knee = knee(guide.reversed(),b,right,a,left);
                if (knee != null) return knee.reversed();
            }
        }
        // Clip in the direction of each socket, not by a radius around the
        // survey vertex. A steep leg may still be behind the socket at that radius.
        var path = new ArrayList<Pt>();
        append(path,a);
        var p = departure(guide,a,left);
        var q = departure(guide.reversed(),b,right);
        if (guide.size() == 2 && p.dist(guide.getFirst()) + q.dist(guide.getLast()) >= guide.getFirst().dist(guide.getLast()))
            return List.of(a,b);
        append(path,p);
        for (int i=1; i<guide.size()-1; i++) append(path,guide.get(i));
        append(path,q);
        append(path,b);
        return path;
    }

    private static Pt departure(List<Pt> guide, Pt pin, int sign) {
        var p = guide.getFirst();
        var q = guide.get(1);
        double dx = q.x() - p.x();
        if (Math.abs(dx) < .001) return pin.add(sign*LEAD,0);
        double t = (pin.x() + sign*2*LEAD - p.x()) / dx;
        if (t <= 0 || t >= 1) return pin.add(sign*LEAD,0);
        return p.mix(q,t);
    }

    private static List<Pt> knee(List<Pt> guide, Pt a, int left, Pt b, int right) {
        var corner = guide.get(1);
        var last = guide.getLast();
        double dy = last.y() - corner.y();
        if (Math.abs(dy) < .001) return null;
        // On a scissors crossover the transposed arms come back on the same
        // track. Keep the two returns clear of each other and of the through run.
        boolean turn = left == right;
        double lift = turn ? Math.copySign(left > 0 ? 2*RETURN_PITCH : RETURN_PITCH, dy) : 0;
        var tip = b.add(right*LEAD,0);
        double y = a.y() + lift;
        var joint = new Pt(tip.x() + (y - tip.y()) * (last.x()-corner.x()) / dy, y);
        if ((joint.x()-a.x())*left < Math.abs(lift)+LEAD || (joint.x()-tip.x())*right < 12) return null;
        var path = new ArrayList<Pt>();
        append(path,a);
        if (turn) {
            append(path,a.add(left*LEAD,0));
            var shoulder=a.add(left*(LEAD+Math.abs(lift)),lift);
            append(path,shoulder);
            // Cut back both arms of a returning corner. Its theoretical apex
            // lies in the stack of symbols at the other turnout.
            double length=joint.dist(tip);
            double clearance=53+LEAD+left*(joint.x()-corner.x());
            double cut=Math.max(LEAD,clearance*length/Math.abs(tip.x()-joint.x()));
            cut=Math.min(cut,.45*Math.min(length,shoulder.dist(joint)));
            append(path,joint.add(-left*cut,0));
            append(path,joint.mix(tip,cut/length));
        } else append(path,joint);
        append(path,tip);
        append(path,b);
        return path;
    }
}
