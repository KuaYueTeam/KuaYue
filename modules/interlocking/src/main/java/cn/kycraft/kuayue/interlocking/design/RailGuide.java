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
        Pt prev=null;
        for(int i=0;i<line.size();i++){
            var p=line.get(i);
            Pt next=prev;
            if(i+1<line.size()){
                var q=line.get(i+1);
                double k=sign/Math.max(.00001,p.dist(q));
                next=new Pt((p.y()-q.y())*k,(q.x()-p.x())*k);
            }
            if(prev==null)prev=next;
            double divisor = 1 + prev.x() * next.x() + prev.y() * next.y();
            if (divisor < .5) {
                // Across a sharp fork, bevel the corner instead of bending both arms.
                append(result, p.add(prev.x() * amount, prev.y() * amount));
                append(result, p.add(next.x() * amount, next.y() * amount));
            } else {
                double scale = amount / divisor;
                result.add(p.add((prev.x()+next.x())*scale,(prev.y()+next.y())*scale));
            }
            prev=next;
        }
        return result;
    }

    static List<Pt> route(List<Pt> guide,CircuitLeads.Pin first,CircuitLeads.Pin second){
        Pt a=first.at(),b=second.at();
        if(guide.size()<2||Math.abs(a.y()-b.y())<.0001&&guide.size()==2
                &&Math.abs(guide.getFirst().y()-guide.getLast().y())<.0001)return List.of(a,b);
        double length=0;
        for(int i=1;i<guide.size();i++)length+=guide.get(i-1).dist(guide.get(i));
        if(length<1)return List.of(a,b);
        double from=Math.min(.32,(a.add(0,-first.offset()).dist(guide.getFirst())+16)/length);
        double to=Math.min(.32,(b.add(0,-second.offset()).dist(guide.getLast())+16)/length);
        var center=section(guide,from,1-to);
        var result=new ArrayList<Pt>();
        append(result,a);
        for(var point:offset(center,first.offset()))append(result,point);
        append(result,b);
        return result;
    }
}
