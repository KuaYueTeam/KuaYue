package cn.kycraft.kuayue.interlocking.design;

import java.util.*;
import static cn.kycraft.kuayue.interlocking.design.OrthogonalWires.Run;

/** One vertical drop per signal. Share branches only for the same output.
 * A crossing, including one with an electrical lead, is never a junction. */
final class RelayLeads {
    record Path(int id,Run run){}
    private record Span(int id,double left,double right,double y){}
    final List<Path> paths=new ArrayList<>();
    final Map<Integer,List<Pt>> junctions=new HashMap<>();
    private final Map<Integer,List<Pt>> targets=new LinkedHashMap<>();
    private final List<Span> lanes=new ArrayList<>();

    void add(int source,Pt at){
        if(source>0&&at!=null)targets.computeIfAbsent(source,k->new ArrayList<>()).add(at);
    }
    void avoid(Run run){
        if(run==null)return;
        for(int i=1;i<run.points().size();i++){
            var a=run.points().get(i-1);
            var b=run.points().get(i);
            if(a.y()==b.y())lanes.add(new Span(0,Math.min(a.x(),b.x()),Math.max(a.x(),b.x()),a.y()));
        }
    }
    private double branch(int id,double x,Pt to,double gap,int sign){
        double left=Math.min(x,to.x()),right=Math.max(x,to.x());
        double best=to.y()-sign*gap,score=Double.POSITIVE_INFINITY;
        for(int offset:new int[]{0,3,-3,6,-6,9,-9}){
            double y=to.y()-sign*gap+offset;
            if((to.y()-y)*sign<3)continue;
            double cost=Math.abs(offset);
            for(var lane:lanes){
                if(lane.id==id||lane.left>=right||lane.right<=left)continue;
                double distance=Math.abs(y-lane.y);
                if(distance<2.5)cost+=(2.5-distance)*100;
            }
            if(cost<score){score=cost;best=y;}
            if(cost==0)break;
        }
        lanes.add(new Span(id,left,right,best));
        return best;
    }
    void route(Map<Integer,Pt> outputs,Map<Integer,Pt> exits,double spacing){
        route(outputs,exits,spacing,Set.of());
    }
    void route(Map<Integer,Pt> outputs,Map<Integer,Pt> exits,double spacing,Set<Integer> lower){
        for(var entry:targets.entrySet()){
            int id=entry.getKey();
            int sign=lower.contains(id)?-1:1;
            Pt from=outputs.get(id),exit=exits.get(id);
            if(from==null||exit==null)continue;
            var joins=new LinkedHashSet<Pt>();
            double last=exit.y(),gap=Math.clamp(spacing*.48,3,7);
            var branches=new LinkedHashMap<Double,SortedSet<Double>>();
            for(var to:entry.getValue()){
                double y=branch(id,exit.x(),to,gap,sign);
                last=sign>0?Math.max(last,y):Math.min(last,y);
                branches.computeIfAbsent(y,k->new TreeSet<>()).add(to.x());
                paths.add(new Path(id,new Run(List.of(new Pt(to.x(),y),to))));
            }
            for(var row:branches.entrySet()){
                double y=row.getKey();
                var xs=row.getValue();
                double left=Math.min(exit.x(),xs.first()),right=Math.max(exit.x(),xs.last());
                if(left==right)continue;
                paths.add(new Path(id,new Run(List.of(new Pt(left,y),new Pt(right,y)))));
                for(double x:xs)if(x>left&&x<right)joins.add(new Pt(x,y));
                if((last-y)*sign>0||exit.x()>left&&exit.x()<right)joins.add(new Pt(exit.x(),y));
            }
            var corner=new Pt(from.x(),exit.y());
            paths.add(new Path(id,new Run(List.of(from,corner,exit,new Pt(exit.x(),last)))));
            junctions.put(id,List.copyOf(joins));
        }
    }
    int near(Pt p){
        double d=2.6;
        int id=0;
        for(var path:paths){
            double dist=path.run.distance(p);
            if(dist<d){d=dist;id=path.id;}
        }
        return id;
    }
}
