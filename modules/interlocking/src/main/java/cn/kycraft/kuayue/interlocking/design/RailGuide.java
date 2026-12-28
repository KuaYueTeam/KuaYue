package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import java.util.*;
import static cn.kycraft.kuayue.interlocking.design.DiagramData.Anchor;

/** A drawing guide, never an electrical connection. Do not guess a path across an intermediate fork. */
final class RailGuide {
    private final StationArrangement drawing;
    private final InterlockingPlan plan;
    private final Map<String,List<String>> exits=new HashMap<>();
    private final Map<Pair,List<Pt>> cache=new HashMap<>();
    private record Pair(String from,String to){}
    private record Site(String vertex,String span,double t){}

    RailGuide(StationArrangement drawing,InterlockingPlan plan){
        this.drawing=drawing;this.plan=plan;
        for(String id:drawing.rails.keySet()){
            var ends=plan.ends.get(id);
            if(ends==null)continue;
            exits.computeIfAbsent(ends.a(),k->new ArrayList<>()).add(id);
            exits.computeIfAbsent(ends.b(),k->new ArrayList<>()).add(id);
        }
    }
    private Site site(Anchor anchor){
        if(anchor==null||anchor.dx()!=0||anchor.dy()!=0)return null;
        if(!anchor.span().isEmpty())return new Site("",anchor.span(),anchor.t());
        String vertex=plan.sites.get(anchor.device());
        return vertex==null?null:new Site(vertex,"",0);
    }
    List<Pt> between(String from,String to){
        return cache.computeIfAbsent(new Pair(from,to),pair->find(site(drawing.anchor(from)),site(drawing.anchor(to))));
    }
    private List<Pt> find(Site a,Site b){
        if(a==null||b==null||a.equals(b))return List.of();
        if(!a.span.isEmpty()&&a.span.equals(b.span))return section(drawing.rails.get(a.span),a.t,b.t);
        var candidates=new ArrayList<List<Pt>>();
        if(a.span.isEmpty()){
            for(String span:exits.getOrDefault(a.vertex,List.of()))
                walk(span,plan.ends.get(span).a().equals(a.vertex),b,0,candidates);
        }else{
            walk(a.span,true,b,a.t,candidates);
            walk(a.span,false,b,1-a.t,candidates);
        }
        return candidates.size()==1?candidates.getFirst():List.of();
    }
    private void walk(String span,boolean forward,Site target,double start,List<List<Pt>> result){
        var line=new ArrayList<Pt>();
        var visited=new HashSet<String>();
        while(visited.add(span)){
            var ends=plan.ends.get(span);
            var path=drawing.rails.get(span);
            if(ends==null||path==null)return;
            boolean last=span.equals(target.span);
            var segment=section(path,forward?start:1-start,last?target.t:forward?1:0);
            for(var pt:segment)append(line,pt);
            var v=forward?ends.b():ends.a();
            if(last||v.equals(target.vertex)){
                if(line.size()>1)result.add(line);
                return;
            }
            var choices=exits.get(v);
            if(choices==null||choices.size()!=2)return;
            span=choices.get(0).equals(span)?choices.get(1):choices.get(0);
            forward=plan.ends.get(span).a().equals(v);
            start=0;
        }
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
        double sign=line.getLast().x()>=line.getFirst().x()?1:-1;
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
            double scale=amount/Math.max(.5,1+prev.x()*next.x()+prev.y()*next.y());
            result.add(p.add((prev.x()+next.x())*scale,(prev.y()+next.y())*scale));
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
