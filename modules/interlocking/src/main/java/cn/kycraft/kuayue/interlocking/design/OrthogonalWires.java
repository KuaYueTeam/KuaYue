package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

/** Orthogonal routing inside one symbol. Overlap is allowed for branches of a single source.
 * A crossing never creates an electrical junction. */
final class OrthogonalWires {
    record Run(List<Pt> points) {
        Pt middle(){
            Pt best=points.getFirst();double length=0;
            for(int i=1;i<points.size();i++){
                var a=points.get(i-1);var b=points.get(i);
                double cost=a.dist(b)*(a.y()==b.y()?2:1);
                if(cost>length){length=cost;best=a.mix(b,.5);}
            }
            return best;
        }
        double distance(Pt at){
            double nearest=Double.MAX_VALUE;
            for(int i=1;i<points.size();i++){
                Pt a=points.get(i-1),b=points.get(i);
                double x=Math.clamp(at.x(),Math.min(a.x(),b.x()),Math.max(a.x(),b.x()));
                double y=Math.clamp(at.y(),Math.min(a.y(),b.y()),Math.max(a.y(),b.y()));
                nearest=Math.min(nearest,Math.hypot(at.x()-x,at.y()-y));
            }
            return nearest;
        }
    }
    private record Box(double x,double y,double w,double h){
        boolean contains(Pt p){return Math.abs(p.x()-x)<=w&&Math.abs(p.y()-y)<=h;}
    }
    private record Segment(boolean flat,double lane,double lo,double hi,Object net){}
    private final List<Box> blocked=new ArrayList<>();
    private final List<Segment> occupied=new ArrayList<>();
    void avoid(Pt center,double w,double h){blocked.add(new Box(center.x(),center.y(),w+2,h+2));}
    private static Segment segment(Pt a,Pt b,Object net){
        boolean flat=a.y()==b.y();
        double start=flat?a.x():a.y(),end=flat?b.x():b.y();
        return new Segment(flat,flat?a.y():a.x(),Math.min(start,end),Math.max(start,end),net);
    }
    private double cost(List<Pt> path,Object net,boolean horizontal){
        double score=3*path.size();
        for(int i=1;i<path.size();i++){
            var a=path.get(i-1);var b=path.get(i);
            var edge=segment(a,b,net);
            score+=edge.hi-edge.lo;
            if(i==1&&edge.flat!=horizontal)score+=12;
            for(var box:blocked){
                if(box.contains(path.getFirst())||box.contains(path.getLast()))continue;
                double x=edge.flat?box.x:box.y,y=edge.flat?box.y:box.x;
                if(Math.abs(edge.lane-y)<(edge.flat?box.h:box.w)
                        &&Math.max(edge.lo-x,x-edge.hi)<(edge.flat?box.w:box.h))score+=5000;
            }
            for(var used:occupied){
                if(edge.flat!=used.flat){
                    if(edge.lo<used.lane&&edge.hi>used.lane&&edge.lane>used.lo&&edge.lane<used.hi)score+=4;
                    continue;
                }
                double overlap=Math.min(edge.hi,used.hi)-Math.max(edge.lo,used.lo);
                if(overlap<=0||Math.abs(edge.lane-used.lane)>=2)continue;
                if(edge.net.equals(used.net))continue;
                score+=1000+overlap*8;
            }
        }
        return score;
    }
    private static List<Pt> elbow(Pt a,Pt b,boolean flat,double lane){
        var path=new ArrayList<Pt>();
        path.add(a);
        Pt p=flat?new Pt(lane,a.y()):new Pt(a.x(),lane);
        Pt q=flat?new Pt(lane,b.y()):new Pt(b.x(),lane);
        if(p.equals(q))return List.of(a,b);
        if(!a.equals(p))path.add(p);
        if(!q.equals(p)&&!q.equals(b))path.add(q);
        if(!b.equals(path.getLast()))path.add(b);
        return path;
    }
    /** Reserve the outward stubs so a backwards connection can turn
     * around the symbol without running back through its socket. */
    Run link(Pt from,Pt start,Pt end,Pt to,boolean horizontal,Object net){
        if(from==null||to==null)return null;
        var run=route(start,end,horizontal,net);
        var points=new ArrayList<Pt>();
        if(!from.equals(start))points.add(from);
        if(run==null)points.add(start);else points.addAll(run.points());
        if(!end.equals(to))points.add(to);
        return points.size()<2?null:new Run(points);
    }
    Run route(Pt a,Pt b,boolean horizontal,Object net){
        if(a==null||b==null||a.equals(b))return null;
        var best=List.<Pt>of();
        double low=Double.POSITIVE_INFINITY;
        for(boolean flat:List.of(horizontal,!horizontal)){
            double start=flat?a.x():a.y(),end=flat?b.x():b.y();
            double mid=(start+end)*.5;
            var lanes=new LinkedHashSet<Double>();
            lanes.add(mid);
            for(double d:new double[]{4,10,18,32}){
                lanes.add(mid+d);lanes.add(mid-d);
            }
            lanes.add(start);lanes.add(end);
            for(var box:blocked){
                if(lanes.size()>24)break;
                if(box.contains(a)||box.contains(b))continue;
                double x=flat?box.x:box.y,w=flat?box.w:box.h;
                if(x+w<Math.min(start,end)-10||x-w>Math.max(start,end)+10)continue;
                lanes.add(x-w-1);lanes.add(x+w+1);
            }
            for(double lane:lanes){
                if(start!=end&&(flat?a.y()==b.y():a.x()==b.x())&&lane!=mid)continue;
                var path=elbow(a,b,flat,lane);
                double score=cost(path,net,horizontal);
                if(score<low){best=path;low=score;}
            }
        }
        for(int i=1;i<best.size();i++)occupied.add(segment(best.get(i-1),best.get(i),net));
        return new Run(best);
    }
}
