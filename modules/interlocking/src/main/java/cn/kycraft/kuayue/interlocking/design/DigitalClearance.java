package cn.kycraft.kuayue.interlocking.design;

import java.util.*;
import static cn.kycraft.kuayue.interlocking.design.DigitalLeads.*;

/** Space reserved around the actual symbols on one sheet, in drawing coordinates. */
final class DigitalClearance {
    private static final double EPS = 1e-6;
    static final int BAND = 24;
    private static final int PIN_GAP = 12;
    private final List<Frame> frames = new ArrayList<>();

    // Clearance is measured from the outside of the body, excluding its lead.
    private record Frame(double left, double top, double right, double bottom) {
        Frame(Box box) {
            this(box.center().x()-box.radius()-6, box.center().y()-box.top()-3,
                 box.center().x()+box.radius()+6, box.center().y()+box.bottom()+3);
        }

        boolean crosses(Pt a, Pt b) {
            if (Math.min(a.x(),b.x()) >= right-EPS || Math.max(a.x(),b.x()) <= left+EPS
                    || Math.min(a.y(),b.y()) >= bottom-EPS || Math.max(a.y(),b.y()) <= top+EPS) return false;
            if (a.x()==b.x() || a.y()==b.y()) return true;
            return entry(a,b)+entry(b,a)<1-EPS;
        }
        double entry(Pt a, Pt b) {
            double x = a.x()<left ? left : Math.min(a.x(),right);
            double y = a.y()<top ? top : Math.min(a.y(),bottom);
            return Math.max(x==a.x()?0:(x-a.x())/(b.x()-a.x()),y==a.y()?0:(y-a.y())/(b.y()-a.y()));
        }
        Pt edge(Pt a,Pt b) { return a.mix(b,entry(a,b)); }

        // Distance clockwise from the upper left corner.
        double position(Pt p) {
            if (Math.abs(p.y()-top)<EPS) return p.x()-left;
            if (Math.abs(p.x()-right)<EPS) return right-left+p.y()-top;
            if (Math.abs(p.y()-bottom)<EPS) return right-left+bottom-top+right-p.x();
            return 2*(right-left)+bottom-top+bottom-p.y();
        }
        void around(List<Pt> out,Pt a,Pt b) {
            double perimeter=2*(right-left+bottom-top);
            double first=position(a),last=position(b);
            double forward=(last-first+perimeter)%perimeter;
            boolean clockwise=forward<=perimeter*.5;
            int direction=clockwise?1:-1;
            var corners=List.of(new Pt(left,top),new Pt(right,top),new Pt(right,bottom),new Pt(left,bottom));
            var middle=new ArrayList<Pt>(3);
            for(var p:corners){
                double d=(direction*(position(p)-first)+perimeter)%perimeter;
                if(d>EPS&&d<(clockwise?forward:perimeter-forward)-EPS)middle.add(p);
            }
            middle.sort(Comparator.comparingDouble(p->(direction*(position(p)-first)+perimeter)%perimeter));
            append(out,a);
            for(var p:middle)append(out,p);
            append(out,b);
        }
    }

    DigitalClearance(Collection<Box> boxes) {
        for(var box:boxes)frames.add(new Frame(box));
    }

    // A fixed device and the combinations mounted on it can occupy the same
    // surveyed position. Keep the field I/O above the whole occupied stack.
    static final int FIELD_GAP=54;
    static Pt fieldPort(Pt at, Collection<Box> taken) {
        double y=at.y();
        for(boolean moved=true;moved;){
            moved=false;
            for(var box:taken){
                if(Math.abs(box.center().x()-at.x())>=box.radius()+28)continue;
                double top=box.center().y()-box.top();
                if(y>top-FIELD_GAP&&y<box.center().y()+box.bottom()+26){
                    y=top-FIELD_GAP;
                    moved=true;
                }
            }
        }
        return new Pt(at.x(),y);
    }

    // Lift or lower the whole parallel run together. Reserve the full lane
    // width so a taller case never squeezes several signals onto one stroke.
    double band(List<Pt> rail) {
        double above=space(rail,-1), below=space(rail,1);
        boolean reverse=rail.getFirst().x()>rail.getLast().x();
        return below+(reverse?0:32)<above+(reverse?32:0)?below:-above;
    }

    private double space(List<Pt> rail,int side) {
        double shift=32;
        double sign=rail.getFirst().x()>rail.getLast().x()?-side:side;
        for(boolean moved=true;moved;){
            moved=false;
            for(int i=1;i<rail.size();i++){
                var a=rail.get(i-1);var b=rail.get(i);
                if(Math.abs(a.y()-b.y())>EPS)continue;
                double d=Math.copySign(1,b.x()-a.x())*sign;
                for(var box:frames){
                    if(box.right<=Math.min(a.x(),b.x())||box.left>=Math.max(a.x(),b.x()))continue;
                    double near=d>0?box.top-a.y():a.y()-box.bottom;
                    double far=d>0?box.bottom-a.y():a.y()-box.top;
                    if(far+5>shift+EPS&&near-5<shift+BAND){
                        shift=far+5;
                        moved=true;
                    }
                }
            }
        }
        return shift;
    }

    private static void append(List<Pt> points, Pt p) {
        if(!points.isEmpty()&&points.getLast().dist(p)<EPS)return;
        if(points.size()>=2){
            var a=points.get(points.size()-2);var b=points.getLast();
            if(Math.abs((b.x()-a.x())*(p.y()-a.y())-(b.y()-a.y())*(p.x()-a.x()))<EPS){
                points.removeLast();
                if(a.dist(p)<EPS)return;
            }
        }
        points.add(p);
    }

    // Move a long run as a unit rather than making two new turns at every
    // button in a column. Corners not on the run are left on their own rails.
    private List<Pt> straighten(List<Pt> path) {
        if(path.size()<5)return path;
        var out=new ArrayList<Pt>();
        for(int i=0;i<path.size();i++){
            var a=path.get(i);
            append(out,a);
            if(i==0)continue;
            int until=i;
            while(until+1<path.size()-1){
                var u=path.get(until);var v=path.get(until+1);
                if(Math.abs(u.x()-v.x())>EPS&&Math.abs(u.y()-v.y())>EPS)break;
                until++;
            }
            for(int j=until;j>i+1;j--){
                var b=path.get(j);
                if(Math.abs(a.y()-b.y())<=EPS){
                    if(!horizontal(a,b))continue;
                }else if(Math.abs(a.x()-b.x())>EPS||!clear(a,b))continue;
                append(out,b);
                i=j;
                break;
            }
        }
        return out;
    }
    private boolean clear(Pt a,Pt b){
        for(var box:frames)if(box.crosses(a,b))return false;
        return true;
    }

    // A short lead can fit between adjacent pins. A through line needs
    // daylight beyond the port markers as well as beyond the case itself.
    private boolean horizontal(Pt a,Pt b){
        if(Math.abs(b.x()-a.x())<120)return clear(a,b);
        for(var box:frames){
            if(box.right<=Math.min(a.x(),b.x())||box.left>=Math.max(a.x(),b.x()))continue;
            if(box.crosses(a,b))return false;
            if(box.left<=Math.min(a.x(),b.x())||box.right>=Math.max(a.x(),b.x()))continue;
            if(a.y()>box.top-PIN_GAP&&a.y()<box.bottom+PIN_GAP)return false;
        }
        return true;
    }

    // A connection going off this sheet must end before the next symbol.
    Pt stub(Pt at,Side side) {
        double length=18;
        for(var box:frames){
            double gap;
            if(side.horizontal()){
                if(at.y()<=box.top||at.y()>=box.bottom)continue;
                gap=side.dx>0?box.left-at.x():at.x()-box.right;
            }else{
                if(at.x()<=box.left||at.x()>=box.right)continue;
                gap=side.dy>0?box.top-at.y():at.y()-box.bottom;
            }
            if(gap>0)length=Math.min(length,gap);
        }
        return side.step(at,length);
    }

    // Find the next parallel run with room for its whole length.
    private double lane(boolean flat, double a, double b, double at, int sign) {
        double min=Math.min(a,b),max=Math.max(a,b);
        for(boolean moved=true;moved;){
            moved=false;
            for(var box:frames){
                double start=flat?box.left:box.top,end=flat?box.right:box.bottom;
                if(end<=min||start>=max)continue;
                double lo=flat?box.top-PIN_GAP:box.left,hi=flat?box.bottom+PIN_GAP:box.right;
                if(lo>=at||hi<=at)continue;
                at=sign<0?lo:hi;
                moved=true;
            }
        }
        return at;
    }

    // Local connections have no station edge. Try one clear column first.
    // If the horizontal legs are blocked, try one clear row between the two
    // terminal stacks rather than walking around each intervening button.
    List<Pt> local(Pt start,Side out,Pt end,Side in) {
        var a=out.step(start,Math.min(12,start.dist(stub(start,out))));
        var b=in.step(end,Math.min(12,end.dist(stub(end,in))));
        if(out.horizontal()&&out.dx==-in.dx&&(b.x()-a.x())*out.dx>=0){
            double x=(a.x()+b.x())*.5;
            var l=new Pt(x,a.y());var r=new Pt(x,b.y());
            if(horizontal(a,l)&&clear(l,r)&&horizontal(r,b))return List.of(start,l,r,end);
        }
        if(!out.horizontal()&&out.dy==-in.dy&&(b.y()-a.y())*out.dy>=0){
            double y=(a.y()+b.y())*.5;
            var l=new Pt(a.x(),y);var r=new Pt(b.x(),y);
            if(clear(a,l)&&horizontal(l,r)&&clear(r,b))return List.of(start,l,r,end);
        }
        // Prefer a clear corridor to an arbitrary number of small detours.
        double best=Double.POSITIVE_INFINITY;
        List<Pt> path=null;
        int blocked=3;
        for(double x:new double[]{b.x(),a.x(),(a.x()+b.x())*.5}){
            for(int sign:new int[]{-1,1}){
                double column=lane(false,a.y(),b.y(),x,sign);
                var p=new Pt(column,a.y());var q=new Pt(column,b.y());
                int hits=(horizontal(a,p)?0:1)+(horizontal(b,q)?0:1);
                double cost=a.dist(p)+b.dist(q);
                if(hits<blocked||hits==blocked&&cost<best){
                    best=cost;
                    blocked=hits;
                    path=List.of(start,a,p,q,b,end);
                }
            }
        }
        if(blocked==0)return path;
        best=Double.POSITIVE_INFINITY;
        int side=a.x()<b.x()?1:-1;
        int obstructions=3;
        for(int from:new int[]{side,-side})for(int to:new int[]{-side,side}){
            double x1=lane(false,a.y()-56,a.y()+56,a.x(),from);
            double x2=lane(false,b.y()-56,b.y()+56,b.x(),to);
            var p=new Pt(x1,a.y());var q=new Pt(x2,b.y());
            if(!clear(a,p)||!clear(b,q))continue;
            for(double initial:new double[]{a.y(),b.y()}){
                for(int dir:new int[]{-1,1}){
                    double y=lane(true,x1,x2,initial,dir);
                    var r=new Pt(x1,y);var s=new Pt(x2,y);
                    double cost=a.dist(p)+r.dist(s)+b.dist(q)+p.dist(r)+q.dist(s)-Math.abs(a.y()-b.y());
                    int hits=(clear(p,r)?0:1)+(clear(s,q)?0:1);
                    if(hits<obstructions||hits==obstructions&&cost<best){
                        best=cost;
                        obstructions=hits;
                        path=List.of(start,a,p,r,s,q,b,end);
                    }
                }
            }
        }
        return path;
    }

    // The approach to a pin and oblique legs may still meet another symbol.
    // Replace only the clipped portion, keeping the rest on its original rail.
    List<Pt> clear(List<Pt> path,boolean guided) {
        for(var box:frames){
            for(int i=1;i<path.size();i++){
                var a=path.get(i-1);var b=path.get(i);
                if(!box.crosses(a,b))continue;
                var enter=box.edge(a,b);
                if(i==1&&enter.dist(a)<EPS)continue;
                int j=i;
                while(j<path.size()-1&&box.entry(path.get(j),path.get(j-1))==0
                        &&box.crosses(path.get(j),path.get(j+1)))j++;
                var exit=box.edge(path.get(j),path.get(j-1));
                if(j==path.size()-1&&exit.dist(path.getLast())<EPS)continue;
                var result=new ArrayList<Pt>(path.size()+4);
                for(int k=0;k<i;k++)append(result,path.get(k));
                box.around(result,enter,exit);
                i=result.size()-1;
                for(int k=j;k<path.size();k++)append(result,path.get(k));
                path=result;
            }
        }
        // A reserved lane is part of the drawing. A shortcut between the two tails
        // could silently move this wire into a different bundle's running lane.
        return guided ? path : straighten(path);
    }
}
