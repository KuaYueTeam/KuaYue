package cn.kycraft.kuayue.interlocking.design;

import java.util.*;
import java.util.function.Function;

/** A fan of actual digital links between two visible symbols. Each link
 * retains its original field and editor page, even inside a closed group. */
final class DigitalLeads {
    record Box(Pt center,double radius,double top,double bottom){}
    record Pair(String from,String to){}
    record Path(Pair pair,List<CircuitSignals.Link> links,List<Pt> points){
        boolean touches(String id){return !id.isEmpty()&&(pair.from.equals(id)||pair.to.equals(id));}
        Pt start(){return points.getFirst();}
        Pt end(){return points.getLast();}
    }
    final List<Path> paths=new ArrayList<>();
    private final Map<String,Box> boxes;

    DigitalLeads(CircuitSignals signals,Map<String,Box> boxes,Function<String,String> representative){
        this.boxes=boxes;
        var groups=new LinkedHashMap<Pair,List<CircuitSignals.Link>>();
        var incoming=new HashMap<String,List<String>>();
        var outgoing=new HashMap<String,List<String>>();
        var representatives=new HashMap<String,String>();
        for(var link:signals.links){
            String from=representatives.computeIfAbsent(link.from().owner(),representative);
            String to=representatives.computeIfAbsent(link.to().owner(),representative);
            if(from.equals(to)||!boxes.containsKey(from)&&!boxes.containsKey(to))continue;
            var pair=new Pair(from,to);
            var members=groups.computeIfAbsent(pair,k->new ArrayList<>());
            if(members.isEmpty()){
                incoming.computeIfAbsent(to,k->new ArrayList<>()).add(from);
                outgoing.computeIfAbsent(from,k->new ArrayList<>()).add(to);
            }
            members.add(link);
        }
        var order=Comparator.<String>comparingDouble(k->boxes.containsKey(k)?boxes.get(k).center.x():Double.POSITIVE_INFINITY)
                .thenComparingDouble(k->boxes.containsKey(k)?boxes.get(k).center.y():0).thenComparing(k->k);
        incoming.values().forEach(list->list.sort(order));
        outgoing.values().forEach(list->list.sort(order));
        groups.forEach((pair,links)->{
            var start=pin(pair.from,outgoing.get(pair.from),pair.to,true);
            var end=pin(pair.to,incoming.get(pair.to),pair.from,false);
            List<Pt> line;
            if(start==null)line=List.of(end.add(0,-18),end);
            else if(end==null)line=List.of(start,start.add(0,18));
            else line=connect(start,end,boxes.get(pair.to));
            paths.add(new Path(pair,List.copyOf(links),line));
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

    Path near(Pt pos,double radius){
        Path found=null;
        for(var path:paths){
            var pts=path.points;
            for(int i=1;i<pts.size();i++){
                var a=pts.get(i-1);var b=pts.get(i);
                double dx=pos.x()-Math.clamp(pos.x(),Math.min(a.x(),b.x()),Math.max(a.x(),b.x()));
                double dy=pos.y()-Math.clamp(pos.y(),Math.min(a.y(),b.y()),Math.max(a.y(),b.y()));
                double d=dx*dx+dy*dy;
                if(d<radius*radius){radius=Math.sqrt(d);found=path;}
            }
        }
        return found;
    }
}
