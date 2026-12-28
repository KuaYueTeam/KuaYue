package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** The same survey projection is used on both sheets, including oblique and curved tracks. */
final class StationPlot {
    private final double originX,originZ,cos,sin;
    private double stretch=1;
    final Map<String,List<Pt>> rails=new LinkedHashMap<>();

    StationPlot(InterlockingPlan plan,String area){
        var spans=plan.spans.values().stream().filter(s->s.area().equals(area)).toList();
        var points=spans.stream().flatMap(s->s.line().stream()).toList();
        originX=points.stream().mapToDouble(v->v.x).average().orElse(0);
        originZ=points.stream().mapToDouble(v->v.z).average().orElse(0);
        double cross=0,delta=0;
        for(var pt:points){
            double x=pt.x-originX,z=pt.z-originZ;
            cross+=2*x*z;delta+=x*x-z*z;
        }
        double angle=Math.atan2(cross,delta)*.5;
        // A branch on one side biases the covariance axis. Prefer the prevailing straight
        // direction close to that axis, preserving true diagonal crossovers and curves.
        var directions=new TreeMap<Long,Double>();
        for(var span:spans){
            var line=span.line();
            for(int i=1;i<line.size();i++){
                var d=line.get(i).subtract(line.get(i-1));
                double len=Math.hypot(d.x,d.z);
                if(len<1e-6)continue;
                double diff=Math.IEEEremainder(Math.atan2(d.z,d.x)-angle,Math.PI);
                if(Math.abs(diff)<Math.PI/8)directions.merge(Math.round((angle+diff)*1e7),len,Double::sum);
            }
        }
        var strongest=directions.entrySet().stream().max(Map.Entry.comparingByValue());
        if(strongest.isPresent()&&strongest.get().getValue()*3>=directions.values().stream().mapToDouble(v->v).sum())
            angle=strongest.get().getKey()/1e7;
        cos=Math.cos(angle);sin=Math.sin(angle);
        var xs=points.stream().map(this::project).mapToDouble(Pt::x).summaryStatistics();
        var ys=points.stream().map(this::project).mapToDouble(Pt::y).summaryStatistics();
        if(!points.isEmpty())stretch=Math.clamp(.34*(xs.getMax()-xs.getMin())/Math.max(1,ys.getMax()-ys.getMin()),1,12);
        for(var s:spans)rails.put(s.id(),s.line().stream().map(this::project).toList());
    }
    Pt project(Vec3 v){
        double x=v.x-originX,z=v.z-originZ;
        return new Pt(x*cos+z*sin,(z*cos-x*sin)*stretch);
    }
}
