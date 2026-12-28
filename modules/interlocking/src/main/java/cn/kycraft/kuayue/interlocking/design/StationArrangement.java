package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import static cn.kycraft.kuayue.interlocking.design.DiagramData.*;
import java.util.*;
import java.util.function.Predicate;

/** Snap to actual surveyed devices or to a point on a specific branch. No circuit inference on move. */
final class StationArrangement {
    final Map<String,List<Pt>> rails=new LinkedHashMap<>();
    final Map<String,Pt> fixed=new LinkedHashMap<>();
    final Map<String,Pt> positions=new LinkedHashMap<>();
    final Set<String> above=new HashSet<>();
    final Map<String,Integer> headroom=new HashMap<>();
    final Map<String,Anchor> generated=new LinkedHashMap<>();
    private final Map<String,Pt> raw=new LinkedHashMap<>();
    private final Map<String,Anchor> attached=new LinkedHashMap<>();
    private final StationGrid grid=new StationGrid();
    private final InterlockingProject p;
    private final Map<String,Double> lengths=new LinkedHashMap<>();
    private final Map<String,String> longest=new LinkedHashMap<>();
    private final String area;
    private final double unit;
    private final StationPlot plot;
    private Pt scale(Pt pos){return new Pt(pos.x()*unit,pos.y()*unit);}
    private static double length(List<Pt> points){
        double v=0;
        for(int i=1;i<points.size();i++)v+=points.get(i-1).dist(points.get(i));
        return v;
    }
    StationArrangement(InterlockingProject p,String area){
        this.p=p;this.area=area;plot=new StationPlot(p.plan,area);
        var xs=plot.rails.values().stream().flatMap(List::stream).mapToDouble(Pt::x).summaryStatistics();
        unit=xs.getCount()==0?1:Math.max(1.,2160/Math.max(1,xs.getMax()-xs.getMin()));
        plot.rails.forEach((key,path)->{
            if(path.size()<2)return;
            var line=path.stream().map(this::scale).toList();
            rails.put(key,line);lengths.put(key,length(line));
            var track=p.plan.spans.get(key).track();
            longest.merge(track,key,(a,b)->lengths.get(a)>=lengths.get(b)?a:b);
        });
        for(var d:p.plan.devices.values()){
            if(!area.equals(d.area())||d.point()==null&&d.kind()!=Kind.TRACK)continue;
            switch(d.kind()){
                case POINTS,SIGNAL,JOINT,TERMINAL,AXLE_COUNTER,STOCK -> fixed.put(d.id(),scale(plot.project(d.point())));
                case TRACK -> {
                    var mid=at(longest.get(d.id()),.5);
                    if(mid!=null)fixed.put(d.id(),mid);
                }
                default -> {}
            }
        }
        var combos=new ArrayList<String>();
        for(var d:p.objects.values()){
            var id=d.id();
            if(d.kind()!=Kind.COMBINATION||!area.equals(p.edits.generatedAreas.getOrDefault(id,area)))continue;
            combos.add(id);
        }
        // Reserve explicit positions first. Presentation (including collapse state) never enters this pass.
        for(var id:combos)restore(id);
        for(var id:combos){
            if(positions.containsKey(id))continue;
            var target=reference(id);
            if(target!=null)put(id,target);
        }
        for(var id:combos){
            if(positions.containsKey(id))continue;
            var inst=p.edits.instances.get(id);
            var nearby=new ArrayList<Pt>();
            if(inst!=null)for(var e:inst.children().values()){
                Pt pos=positions.getOrDefault(e.target(),fixed.get(e.target()));
                if(pos!=null)nearby.add(pos);
            }
            // Zone and power equipment without a field host is local to its wired consumers.
            if(nearby.isEmpty())p.edits.instances.forEach((peer,instance)->{
                if(positions.containsKey(peer)&&instance.children().values().stream().anyMatch(l->l.target().equals(id)))
                    nearby.add(positions.get(peer));
            });
            double x=nearby.stream().mapToDouble(Pt::x).average().orElse(0);
            double y=nearby.stream().mapToDouble(Pt::y).average().orElse(0);
            var anchor=new Anchor(area,"",0,(int)x,(int)y);
            put(id,anchor);
        }
        p.edits.panels.values().forEach(panel->{
            if(!area.equals(panel.area()))return;
            panel.elements().forEach((id,e)->{
                if(restore(id))return;
                var src=e.source();
                if(!fixed.containsKey(src)){
                    var fixture=panel.fixtures().stream().filter(f->id.equals(f.element())).findFirst().orElse(null);
                    var strip=panel.strips().stream().filter(f->id.equals(f.element())&&!f.path().isEmpty()).findFirst().orElse(null);
                    if(fixture==null&&strip==null)return;
                    var pos=fixture!=null?fixture.pos():strip.path().get(strip.path().size()/2);
                    // Auxiliary controls retain their order on their own panel.
                    int x=(int)((pos.x()/panel.columns()-.5)*2160);
                    int y=(int)((pos.y()/panel.rows()-.5)*880);
                    put(id,new Anchor(area,"",0,x,y));
                }else put(id,new Anchor(src,"",0,0,0));
            });
        });
        raw.putAll(positions);
        var cells=new ArrayList<Pt>();
        fixed.forEach((id,pt)->{
            Kind kind=p.objects.get(id).kind();
            if(kind==Kind.POINTS||kind==Kind.SIGNAL){
                grid.reserve(pt);cells.add(pt);
            }
        });
        // Stable order in each cell, including after a save/load or a change of orientation.
        var order=throughOrder();
        var list=new ArrayList<>(attached.keySet());
        list.sort(Comparator.<String>comparingInt(id->p.panelElements.containsKey(id)?2:p.bus.board(id)==null?1:0)
                .thenComparingInt(id->p.bus.board(id)!=null&&!p.bus.board(id).terminals.isEmpty()?0:1)
                .thenComparingDouble(id->order.getOrDefault(id,0.))
                .thenComparing(id->id));
        for(String id:list){
            var pos=raw.get(id);
            // Auxiliary equipment has no surveyed location of its own. Give it a nearby
            // cell, so e.g. a button one pixel from a signal does not scale a whole station.
            var seat=attached.get(id);
            Pt at=pos;
            if(seat.device().equals(area)){
                var nearest=cells.stream().filter(c->Math.abs(c.x()-pos.x())<64&&Math.abs(c.y()-pos.y())<83)
                        .min(Comparator.<Pt>comparingDouble(pos::dist).thenComparingDouble(Pt::x).thenComparingDouble(Pt::y));
                at=nearest.orElse(pos);
            }
            cells.add(at);
            var bank=CircuitLeads.bank(p.bus.board(id),above.contains(id));
            if(!seat.device().equals(area)&&seat.span().isEmpty())
                headroom.merge(seat.device(),bank.top(),Math::max);
            grid.place(id,at,vertical(id),p.panelElements.containsKey(id),bank);
        }
        positions.putAll(grid.arrange());
        fixed.replaceAll((id,pt)->grid.center(pt));
        rails.replaceAll((span,line)->line.stream().map(grid::map).toList());
        rails.forEach((key,path)->lengths.put(key,length(path)));
    }
    // Only the first layout derives the order of a chain from external connections.
    // The recorded coordinates then keep the row stable while an author disconnects it.
    private Map<String,Double> throughOrder(){
        var adjacent=new HashMap<String,Set<String>>();
        for(var link:connections(p)){
            String a=link.a().owner(),b=link.b().owner();
            if(!raw.containsKey(a)||!raw.containsKey(b))continue;
            adjacent.computeIfAbsent(a,k->new HashSet<>()).add(b);
            adjacent.computeIfAbsent(b,k->new HashSet<>()).add(a);
        }
        var order=new HashMap<String,Double>();
        for(var id:adjacent.keySet()){
            var at=raw.get(id);
            var peer=adjacent.get(id).stream().map(raw::get).max(Comparator.comparingDouble(q->Math.abs(q.y()-at.y()))).orElseThrow();
            if(peer.y()<at.y()-.1)above.add(id);
            var saved=p.edits.diagram.positions().get(id);
            if(saved!=null){
                order.put(id,(double)saved.x()+saved.y());
                continue;
            }
            var todo=new ArrayDeque<String>();
            var visited=new HashSet<String>();todo.add(id);
            double rank=0;int depth=0;
            while(!todo.isEmpty()&&rank==0){
                depth++;
                for(int count=todo.size();count>0;count--){
                    var next=todo.remove();
                    if(!visited.add(next))continue;
                    for(var other:adjacent.get(next)){
                        var end=raw.get(other);
                        if(end.dist(at)<.001)todo.add(other);
                        else rank+=Math.signum(end.x()-at.x())/depth;
                    }
                }
            }
            order.put(id,rank);
        }
        return order;
    }
    boolean vertical(String id){
        var rules=p.edits.diagram.vertical();
        var anchor=attached.get(id);
        if(anchor!=null&&rules.containsKey(anchor.device()))return rules.get(anchor.device());
        if(rules.containsKey(area))return rules.get(area);
        // Through terminals follow the track. Local control and indication can share a column.
        var board=p.bus.board(id);
        return p.panelElements.containsKey(id)||p.edits.instances.containsKey(id)
                &&(board==null||!board.needsBus()||board.terminals.size()<2);
    }
    Anchor anchor(String id){return attached.get(id);}

    // A track symbol is drawn at the midpoint of its longest displayed span.
    // Resolve that exact position, even if the track contains several branches.
    Map<String, Anchor> railAnchors() {
        var seats = new LinkedHashMap<String, Anchor>();
        var terminals = new HashMap<String, String>();
        p.plan.signals.forEach((id, gate) -> {
            if (gate.terminal() != null) terminals.put(gate.terminal().id().toString(), id);
        });
        var marks = new HashMap<String, SurveyRails.Point>();
        p.plan.axlePoints.forEach((id, axle) -> marks.put(id, axle.point()));
        for (var sheet : p.sheets) if (area.equals(String.valueOf(sheet.id())))
            for (var stock : sheet.stocks()) if (!stock.pending() && stock.point() != null)
                marks.put(InterlockingPlan.key(area + "/stock/" + stock.id()), stock.point());

        attached.forEach((id, seat) -> {
            String device = seat.device();
            if (p.panelElements.containsKey(id) || device.equals(area) || seat.dx() != 0 || seat.dy() != 0) return;
            if (!seat.span().isEmpty() || p.plan.sites.containsKey(device)) seats.put(id, seat);
            else if (longest.containsKey(device)) seats.put(id, new Anchor(device, longest.get(device), .5, 0, 0));
            else if (terminals.containsKey(device)) seats.put(id, new Anchor(terminals.get(device), "", 0, 0, 0));
            else if (marks.containsKey(device)) {
                var point = onRail(device, marks.get(device));
                if (point != null) seats.put(id, point);
            }
        });
        return seats;
    }

    // Axle heads and stock marks are surveyed positions, not graph vertices.
    // Use their source rail and offset to disambiguate crossings before projecting.
    private Anchor onRail(String id, SurveyRails.Point mark) {
        for (var span : rails.keySet()) {
            var range = p.plan.spanRange(span);
            if (range == null || !range.rail().edge().equals(mark.edge())
                    || mark.at() < range.start() - SurveyRails.EPS || mark.at() > range.stop() + SurveyRails.EPS) continue;
            if (Math.abs(mark.at() - range.start()) <= SurveyRails.EPS) return new Anchor(id, span, 0, 0, 0);
            if (Math.abs(mark.at() - range.stop()) <= SurveyRails.EPS) return new Anchor(id, span, 1, 0, 0);
            var line = rails.get(span);
            double best = Double.POSITIVE_INFINITY, travelled = 0, along = 0;
            for (int i = 1; i < line.size(); i++) {
                var a = line.get(i - 1);
                var b = line.get(i);
                double t = fixed.get(id).projection(a, b);
                double distance = fixed.get(id).dist(a.mix(b, t));
                if (distance < best) {
                    best = distance;
                    along = travelled + t * a.dist(b);
                }
                travelled += a.dist(b);
            }
            if (travelled > 0) return new Anchor(id, span, along / travelled, 0, 0);
        }
        return null;
    }

    private boolean restore(String id){
        var data=p.edits.diagram;
        var seat=data.anchors().get(id);
        Pt pos=seat==null?null:resolve(seat);
        var old=data.positions().get(id);
        if(pos!=null)attached.put(id,seat);
        if(pos==null&&old!=null)pos=new Pt(old.x(),old.y());
        if(pos==null)return false;
        positions.put(id,pos);return true;
    }
    private Anchor reference(String id){
        var a=p.edits.diagram.origins().getOrDefault(id,p.combinations.master(id));
        if(p.bus.parents.containsKey(id)){
            var mount=p.bus.mount(id);
            if(mount!=null){
                a=mount.host;
                if(rails.containsKey(mount.site))return new Anchor(a,mount.site,.5,0,0);
                var leg=p.bus.topology.leg(mount.leg);
                if(leg!=null&&rails.containsKey(leg.span())){
                    var path=rails.get(leg.span());
                    var start=scale(plot.project(leg.at()));
                    double t=Math.min(.5,115./Math.max(1,lengths.get(leg.span())));
                    return new Anchor(a,leg.span(),start.dist(path.getFirst())<start.dist(path.getLast())?t:1-t,0,0);
                }
            }
        }
        if(fixed.containsKey(a))return new Anchor(a,"",0,0,0);
        var inst=p.edits.instances.get(id);
        if(inst!=null)for(var link:inst.children().values())
            if(fixed.containsKey(link.target()))return new Anchor(link.target(),"",0,0,0);
        return null;
    }
    private void put(String id,Anchor a){
        var pos=resolve(a);
        if(pos==null)return;
        attached.put(id,a);generated.put(id,a);positions.put(id,pos);
    }
    Pt at(String span,double t){
        var line=rails.get(span);if(line==null)return null;
        double amount=lengths.get(span)*Math.clamp(t,0,1);
        for(int i=1;i<line.size();i++){
            var a=line.get(i-1);var b=line.get(i);
            double len=a.dist(b);
            if(amount<=len&&len>0)return a.mix(b,amount/len);
            amount-=len;
        }
        return line.getLast();
    }
    Pt resolve(Anchor a){
        Pt pos=a.span().isEmpty()?area.equals(a.device())?new Pt(0,0):fixed.get(a.device()):at(a.span(),a.t());
        if(pos==null)return null;
        return area.equals(a.device())?grid.map(pos.add(a.dx(),a.dy())):pos.add(a.dx(),a.dy());
    }
    Anchor snap(Pt cursor,double scale,Predicate<String> allowed,String moving){
        Anchor best=null;
        double min=13/scale;
        for(var entry:fixed.entrySet()){
            var id=entry.getKey();
            if(!allowed.test(id))continue;
            var dist=entry.getValue().dist(cursor);
            if(dist>min)continue;
            if(dist==min&&best!=null&&p.objects.get(id).kind()!=Kind.POINTS&&p.objects.get(id).kind()!=Kind.SIGNAL)continue;
            best=new Anchor(id,"",0,0,0);min=dist;
        }
        if(best==null){
            min=9/scale;
            for(var entry:rails.entrySet()){
                String span=entry.getKey(),track=p.plan.spans.get(span).track();
                if(!allowed.test(track))continue;
                var line=entry.getValue();double offset=0;
                for(int i=1;i<line.size();i++){
                    Pt a=line.get(i-1),b=line.get(i);double len=a.dist(b);
                    if(len==0)continue;
                    double u=cursor.projection(a,b);
                    double dist=a.mix(b,u).dist(cursor);
                    if(dist<min&&lengths.get(span)>0){
                        min=dist;best=new Anchor(track,span,(offset+u*len)/lengths.get(span),0,0);
                    }
                    offset+=len;
                }
            }
        }
        return best;
    }
    static void persist(DiagramData data,String id,Pt point,Anchor a){
        if(a==null)data.anchors().remove(id);else data.anchors().put(id,a);
        data.positions().put(id,new CircuitBoard.Point((int)Math.round(point.x()),(int)Math.round(point.y())));
    }
}
