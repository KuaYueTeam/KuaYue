package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import java.util.*;
import java.util.function.Function;

/** A fan of actual digital links between two visible symbols. Each link
 * retains its original field and editor page, even inside a closed group. */
final class DigitalLeads {
    record Box(Pt center,double radius,double top,double bottom,boolean terminalBanks,
               List<String> inputs, List<String> outputs){
        Box(Pt center,double radius,double top,double bottom,boolean banks){
            this(center,radius,top,bottom,banks,List.of(),List.of());
        }
        Box(Pt center,double radius,double top,double bottom){this(center,radius,top,bottom,false);}
        List<String> ports(boolean output){return output?outputs:inputs;}
    }
    record Contact(Page page,boolean output) {}
    final Map<Contact,Pt> contacts=new LinkedHashMap<>();
    enum Side {
        TOP(0,-1), BOTTOM(0,1), LEFT(-1,0), RIGHT(1,0);
        final int dx,dy;
        Side(int dx,int dy){this.dx=dx;this.dy=dy;}
        Pt step(Pt pt,double length){return pt.add(dx*length,dy*length);}
        boolean horizontal(){return dx!=0;}
    }
    private record Socket(String owner, boolean output){}
    private final Map<Socket,Side> sides=new HashMap<>();
    // Vote once per visible neighbour, independent of the number and order of its contacts.
    // A nearby instrument should not face away from its relay because of a distant branch.
    private static final class Neighbours {
        double x,y;
        boolean rail;
        void add(Pt here,Pt there,boolean guided){
            rail|=guided;
            double w=1/Math.max(1,Math.pow(here.dist(there),1.5));
            x+=(there.x()-here.x())*w;
            y+=(there.y()-here.y())*w;
        }
        Side choose(boolean output,Box box){
            if(!rail&&!box.terminalBanks()&&Math.abs(x)>1.25*Math.abs(y))
                return x<0?Side.LEFT:Side.RIGHT;
            if(Math.abs(y)<1e-8)return output?Side.BOTTOM:Side.TOP;
            return y<0?Side.TOP:Side.BOTTOM;
        }
    }
    record Pair(String from,String to,String out,String in) {
        Pair(String from,String to){this(from,to,"","");}
    }
    record Path(Pair pair,List<CircuitSignals.Link> links,Map<Page,List<CircuitSignals.Link>> sources,List<Pt> points){
        boolean touches(String id){return !id.isEmpty()&&(pair.from.equals(id)||pair.to.equals(id));}
        boolean reads(Page receiver){
            for(var link:links)if(link.drawing().equals(receiver))return true;
            return false;
        }
        Pt start(){return points.getFirst();}
        Pt end(){return points.getLast();}
    }
    final List<Path> paths=new ArrayList<>();
    private final Map<String,Box> boxes;

    DigitalLeads(Collection<CircuitSignals.Link> signals,Map<String,Box> boxes,Function<String,String> representative,RailGuide guide){
        this(signals,boxes,representative,guide,List.of());
    }

    DigitalLeads(Collection<CircuitSignals.Link> signals,Map<String,Box> boxes,Function<String,String> representative,
                 RailGuide guide,Collection<CircuitSignals.Link> connections){
        this.boxes=boxes;
        var clearance=new DigitalClearance(boxes.values());
        var groups=new LinkedHashMap<Pair,List<CircuitSignals.Link>>();
        var representatives=new HashMap<String,String>();
        for(var link:signals){
            String from=representatives.computeIfAbsent(link.from().owner(),representative);
            String to=representatives.computeIfAbsent(link.to().owner(),representative);
            if(from.equals(to)||!boxes.containsKey(from)&&!boxes.containsKey(to))continue;
            var pair=pair(from,to,link.from(),link.to());
            groups.computeIfAbsent(pair,k->new ArrayList<>()).add(link);
        }
        var order=Comparator.<String>comparingDouble(k->boxes.containsKey(k)?boxes.get(k).center.x():Double.POSITIVE_INFINITY)
                .thenComparingDouble(k->boxes.containsKey(k)?boxes.get(k).center.y():0).thenComparing(k->k);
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
        // One connector per side. Only identical sets of signals share a running lane.
        var lanes = new HashMap<Integer, BitSet>();
        record Run(RailGuide.Route route, int lane, double band) {}
        var runs = new HashMap<Pair, Run>();
        int last = 0;
        for (var feed : feeds.values()) {
            var edges = new HashSet<Integer>();
            for (var pair : feed) {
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
                if (!route.points().isEmpty()) runs.put(pair,new Run(route,lane,clearance.band(route.points())));
            }
        }
        // A busy throat must not push the outermost line onto the next track.
        // The pitch is shared so that a lane remains continuous through forks.
        double pitch = Math.min(4, (double)DigitalClearance.BAND / Math.max(1, last));
        var neighbours=new LinkedHashMap<Socket,Neighbours>();
        // A panel contact faces its counterparts even when the reference isn't being
        // traced. Selecting the contact must not move it away from the pointer.
        var orientations=new LinkedHashSet<>(pairs);
        for(var link:connections){
            var a=boxes.get(link.from().owner());
            var b=boxes.get(link.to().owner());
            if((a==null||a.outputs.isEmpty())&&(b==null||b.inputs.isEmpty()))continue;
            String from=representatives.computeIfAbsent(link.from().owner(),representative);
            String to=representatives.computeIfAbsent(link.to().owner(),representative);
            if(!from.equals(to))orientations.add(pair(from,to,link.from(),link.to()));
        }
        for(var pair:orientations){
            var from=boxes.get(pair.from);
            var to=boxes.get(pair.to);
            if(from==null||to==null)continue;
            if(!pair.out.isEmpty()||groups.containsKey(pair))
                neighbours.computeIfAbsent(new Socket(pair.from,true),k->new Neighbours())
                    .add(from.center,to.center,runs.containsKey(pair));
            if(!pair.in.isEmpty()||groups.containsKey(pair))
                neighbours.computeIfAbsent(new Socket(pair.to,false),k->new Neighbours())
                    .add(to.center,from.center,runs.containsKey(pair));
        }
        neighbours.forEach((key,v)->sides.put(key,v.choose(key.output,boxes.get(key.owner))));
        boxes.forEach((id,box)->{
            if(box.outputs.isEmpty()&&box.inputs.isEmpty())return;
            var out=new Socket(id,true);
            var in=new Socket(id,false);
            if(side(id,true)==side(id,false)){
                boolean fixed=sides.containsKey(out);
                var keep=side(id,fixed);
                sides.put(fixed?in:out,switch(keep){
                    case TOP->Side.BOTTOM;case BOTTOM->Side.TOP;case LEFT->Side.RIGHT;case RIGHT->Side.LEFT;
                });
            }
            for(boolean output:List.of(false,true)){
                var ports=box.ports(output);
                var direction=side(id,output);
                var center=pin(id,output);
                double span=direction.horizontal()?Math.min(box.top,box.bottom):box.radius;
                double spacing=Math.min(24,(2*span-8)/Math.max(1,ports.size()));
                for(int i=0;i<ports.size();i++){
                    double offset=spacing*(i-(ports.size()-1)*.5);
                    var point=direction.horizontal()?center.add(0,offset):center.add(offset,0);
                    contacts.put(new Contact(new Page(id,ports.get(i)),output),point);
                }
            }
        });
        groups.forEach((pair,links)->{
            var start=pin(pair.from,true,pair.out);
            var end=pin(pair.to,false,pair.in);
            List<Pt> line;
            var out=side(pair.from,true);
            var in=side(pair.to,false);
            if(start==null)line=List.of(clearance.stub(end,in),end);
            else if(end==null)line=List.of(start,clearance.stub(start,out));
            else {
                var run = runs.get(pair);
                if (run == null) line = clearance.local(start,out,end,in);
                else {
                    double shift=run.band()+Math.copySign(run.lane()*pitch,run.band());
                    line=along(run.route(),shift,boxes.get(pair.from),start,boxes.get(pair.to),end);
                }
            }
            paths.add(new Path(pair,List.copyOf(links),sources.get(pair),clearance.clear(line,runs.containsKey(pair))));
        });
    }
    Pair pair(String from,String to,Page source,Page target){
        var a=boxes.get(from);
        var b=boxes.get(to);
        return new Pair(from,to,a!=null&&a.outputs.contains(source.member())?source.member():"",
                b!=null&&b.inputs.contains(target.member())?target.member():"");
    }
    Contact contact(Pt at,double radius){
        Contact found=null;
        for(var e:contacts.entrySet()){
            double d=e.getValue().dist(at);
            if(d<radius){found=e.getKey();radius=d;}
        }
        return found;
    }
    Pt pin(String id,boolean output,String member){
        if(!member.isEmpty()){
            var p=contacts.get(new Contact(new Page(id,member),output));
            if(p!=null)return p;
        }
        return pin(id,output);
    }
    boolean connected(String id){return sides.containsKey(new Socket(id,true))||sides.containsKey(new Socket(id,false));}
    boolean visible(String id){return boxes.containsKey(id);}
    Side side(String id,boolean output){
        return sides.getOrDefault(new Socket(id,output),output?Side.BOTTOM:Side.TOP);
    }
    Pt pin(String id,boolean output){
        var box=boxes.get(id);
        if(box==null)return null;
        var side=side(id,output);
        var pt=side.step(box.center,side.horizontal()?box.radius:side.dy>0?box.bottom:box.top);
        if(sides.get(new Socket(id,!output))!=side)return pt;
        // On a two-way link, input and output can face the same edge. Split across that
        // edge in opposite order at the far end, so both paths stay parallel.
        int sign=(output?1:-1)*(side.horizontal()?side.dx:side.dy);
        return side.horizontal()?pt.add(0,sign*Math.min(10,Math.min(box.top,box.bottom)*.55))
                :pt.add(sign*Math.min(12,box.radius*.6),0);
    }
    // Keep the centre of the rail free for the terminal bundle. Pairs sharing any
    // part of their run need distinct lanes, including pairs travelling in reverse.
    private static List<Pt> along(RailGuide.Route route, double shift, Box from, Pt start, Box to, Pt end) {
        var line = RailGuide.offset(route.points(), shift);
        var result = new ArrayList<Pt>();
        // The first and last short leads belong to the symbol. Only the trunk
        // follows the station, including its diagonal and curved sections.
        var a = tail(from, start, start.y()<from.center.y()?-1:1, line.getFirst(), line.get(1));
        var b = tail(to, end, end.y()<to.center.y()?-1:1, line.getLast(), line.get(line.size() - 2));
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
