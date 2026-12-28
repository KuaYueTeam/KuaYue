package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import java.util.*;
import java.util.function.Function;

/** A fan of actual digital links between two visible symbols. Each link
 * retains its original field and editor page, even inside a closed group. */
final class DigitalLeads {
    record Box(Pt center,double radius,double top,double bottom){}
    record Pair(String from,String to){}
    record Path(Pair pair,List<CircuitSignals.Link> links,Map<Page,List<CircuitSignals.Link>> sources,List<Pt> points){
        boolean touches(String id){return !id.isEmpty()&&(pair.from.equals(id)||pair.to.equals(id));}
        Pt start(){return points.getFirst();}
        Pt end(){return points.getLast();}
    }
    final List<Path> paths=new ArrayList<>();
    private final Map<String,Box> boxes;

    DigitalLeads(Collection<CircuitSignals.Link> signals,Map<String,Box> boxes,Function<String,String> representative,RailGuide guide){
        this.boxes=boxes;
        var groups=new LinkedHashMap<Pair,List<CircuitSignals.Link>>();
        var incoming=new HashMap<String,List<String>>();
        var outgoing=new HashMap<String,List<String>>();
        var representatives=new HashMap<String,String>();
        for(var link:signals){
            String from=representatives.computeIfAbsent(link.from().owner(),representative);
            String to=representatives.computeIfAbsent(link.to().owner(),representative);
            if(from.equals(to)||!boxes.containsKey(from)&&!boxes.containsKey(to))continue;
            var pair=new Pair(from,to);
            var members=groups.computeIfAbsent(pair,k->new ArrayList<>());
            if(members.isEmpty()){
                incoming.computeIfAbsent(to,k->new ArrayList<>()).add(from);
            }
            members.add(link);
        }
        var order=Comparator.<String>comparingDouble(k->boxes.containsKey(k)?boxes.get(k).center.x():Double.POSITIVE_INFINITY)
                .thenComparingDouble(k->boxes.containsKey(k)?boxes.get(k).center.y():0).thenComparing(k->k);
        incoming.values().forEach(list->list.sort(order));
        var feeds = new LinkedHashMap<Set<Page>, List<Pair>>();
        var sources = new HashMap<Pair,Map<Page,List<CircuitSignals.Link>>>();
        var pairs = new ArrayList<>(groups.keySet());
        pairs.sort(Comparator.comparing(Pair::from, order).thenComparing(Pair::to, order));
        for (var pair : pairs) {
            var readers = new LinkedHashMap<Page,List<CircuitSignals.Link>>();
            for (var link : groups.get(pair)) readers.computeIfAbsent(link.from(), k -> new ArrayList<>()).add(link);
            readers.replaceAll((k,v) -> List.copyOf(v));
            sources.put(pair,Collections.unmodifiableMap(readers));
            feeds.computeIfAbsent(readers.keySet(), k -> new ArrayList<>()).add(pair);
        }
        // Only identical outputs can share a departure. Keep every receiving
        // page, even if a signal fans out again inside the receiving symbol.
        var lanes = new HashMap<Integer, BitSet>();
        record Run(RailGuide.Route route, int lane) {}
        var runs = new HashMap<Pair, Run>();
        var pinOwner = new HashMap<Pair,String>();
        int last = 0;
        for (var feed : feeds.values()) {
            var first = feed.getFirst();
            outgoing.computeIfAbsent(first.from,k->new ArrayList<>()).add(first.to);
            var edges = new HashSet<Integer>();
            for (var pair : feed) {
                pinOwner.put(pair, first.to);
                if (boxes.containsKey(pair.from) && boxes.containsKey(pair.to))
                    edges.addAll(guide.path(pair.from, pair.to).edges());
            }
            if (edges.isEmpty()) continue;
            var used = new BitSet();
            for (int edge : edges) used.or(lanes.computeIfAbsent(edge, k -> new BitSet()));
            int lane = used.nextClearBit(0);
            for (int edge : edges) lanes.get(edge).set(lane);
            last = Math.max(last, lane);
            for (var pair : feed) {
                if (!boxes.containsKey(pair.from) || !boxes.containsKey(pair.to)) continue;
                var route = guide.path(pair.from,pair.to);
                if (!route.points().isEmpty()) runs.put(pair,new Run(route,lane));
            }
        }
        // A busy throat must not push the outermost line onto the next track.
        // The pitch is shared so that a lane remains continuous through forks.
        double pitch = Math.min(4, 24. / Math.max(1, last));
        groups.forEach((pair,links)->{
            var start=pin(pair.from,outgoing.get(pair.from),pinOwner.get(pair),true);
            var end=pin(pair.to,incoming.get(pair.to),pair.from,false);
            List<Pt> line;
            if(start==null)line=List.of(end.add(0,-18),end);
            else if(end==null)line=List.of(start,start.add(0,18));
            else {
                var run = runs.get(pair);
                if (run == null) line = connect(start, end, boxes.get(pair.to));
                else line = along(run.route(), run.lane() * pitch, boxes.get(pair.from), start, boxes.get(pair.to), end);
            }
            paths.add(new Path(pair,List.copyOf(links),sources.get(pair),line));
        });
    }
    boolean visible(String id){return boxes.containsKey(id);}
    private Pt pin(String id,List<String> peers,String other,boolean output){
        var box=boxes.get(id);
        if(box==null)return null;
        double step=Math.min(10,2*box.radius/(peers.size()+1));
        double dx=(peers.indexOf(other)-(peers.size()-1)*.5)*step;
        return box.center.add(dx,output?box.bottom:-box.top);
    }
    // Keep the centre of the rail free for the terminal bundle. Pairs sharing any
    // part of their run need distinct lanes, including pairs travelling in reverse.
    private static List<Pt> along(RailGuide.Route route, double shift, Box from, Pt start, Box to, Pt end) {
        var line = RailGuide.offset(route.points(), -32 - shift);
        var result = new ArrayList<Pt>();
        // The first and last short leads belong to the symbol. Only the trunk
        // follows the station, including its diagonal and curved sections.
        var a = tail(from, start, 1, line.getFirst(), line.get(1));
        var b = tail(to, end, -1, line.getLast(), line.get(line.size() - 2));
        result.addAll(a);
        result.addAll(line.subList(1, line.size() - 1));
        result.addAll(b.reversed());
        return result;
    }

    private static List<Pt> tail(Box box, Pt pin, int direction, Pt at, Pt next) {
        double dx = next.x() - at.x();
        // If the parallel lane is behind this pin, turn outside the case first.
        var points = new ArrayList<Pt>();
        points.add(pin);
        double x = pin.x();
        if ((at.y() - pin.y()) * direction < 6) {
            x = box.center.x() + Math.copySign(box.radius + 6, dx);
            points.add(pin.add(0, direction * 6));
            points.add(new Pt(x, pin.y() + direction * 6));
        }
        double t = Math.abs(dx) < 1e-6 ? 0 : Math.clamp((x - at.x()) / dx, 0, .4);
        var foot = at.mix(next, t);
        if (Math.abs(x - foot.x()) > .001) points.add(new Pt(x, foot.y()));
        points.add(foot);
        return points;
    }

    private List<Pt> connect(Pt start,Pt end,Box destination){
        if(end.y()-start.y()>=8){
            double y=(start.y()+end.y())*.5;
            if(end.y()-start.y()>50)y=start.y()+7;
            return List.of(start,new Pt(start.x(),y),new Pt(end.x(),y),end);
        }
        double side=start.x()<end.x()?-1:1;
        double x=destination.center.x()+side*(destination.radius+7);
        double y1=start.y()+6,y2=end.y()-6;
        return List.of(start,new Pt(start.x(),y1),new Pt(x,y1),new Pt(x,y2),new Pt(end.x(),y2),end);
    }

    // A shared stroke represents all the taps on that run. Once the mouse
    // moves onto a branch, only that branch should be selected.
    List<Path> at(Pt pos,double radius){
        var closest=near(pos,radius);
        if(closest==null)return List.of();
        var result=new ArrayList<Path>();
        for(var path:paths){
            if(!path.start().equals(closest.start())||!path.sources.keySet().equals(closest.sources.keySet()))continue;
            if(path==closest||Math.abs(distance(path,pos)-distance(closest,pos))<.00001)result.add(path);
        }
        return result;
    }
    private static double distance(Path path,Pt pos){
        double d=Double.POSITIVE_INFINITY;
        var pts=path.points;
        for(int i=1;i<pts.size();i++)d=Math.min(d,pos.distanceToSegment(pts.get(i-1),pts.get(i)));
        return d;
    }

    Path near(Pt pos,double radius){
        Path found=null;
        for(var path:paths){
            double d=distance(path,pos);
            if(d<radius){radius=d;found=path;}
        }
        return found;
    }
}
