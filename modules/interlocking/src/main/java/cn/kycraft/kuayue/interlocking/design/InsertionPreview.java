package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import static cn.kycraft.kuayue.interlocking.design.DiagramData.*;
import java.util.*;

/** A preview owns only geometry. Accepting the selected cut is a separate edit. */
final class InsertionPreview {
    private final Map<CableInsertion,Pt> centers=new LinkedHashMap<>();
    private final Map<Cable,CircuitLeads.Path> routes=new LinkedHashMap<>();
    private final DesignProposal plan;
    private final DraftSurface view;
    private CableInsertion selected;

    InsertionPreview(DesignProposal plan,DesignProposal.Step step,DraftSurface view){
        this.plan=plan;
        this.view=view;
        var plot=plan.drawings.get(view.area);
        if(plot==null)plot=new StationArrangement(plan.source,view.area);
        var level=plan.previewLeads(view.area,plot).bundles;
        var bounds=new ArrayList<Pt>();
        for(var option:plan.choices.get(step)){
            for(var c:List.of(option.cut(),option.first(),option.second())){
                var route=level.trace(c,"");
                if(route==null)continue;
                routes.put(c,route);
                bounds.addAll(route.vertices());
            }
            var cut=routes.get(option.cut());
            if(cut!=null)centers.put(option,cut.focus());
        }
        if(!bounds.isEmpty()){
            view.frame(bounds,2);
            view.fit=false;
        }
    }

    private String name(Socket s){
        var p=plan.source.objects.containsKey(s.owner())?plan.source:plan.previewProject();
        return p.name(s.owner())+"."+p.bus.board(s.owner()).terminals.get(s.terminal()).name();
    }
    private String label(Cable c){return name(c.a())+" ↔ "+name(c.b());}
    private void select(CableInsertion option){
        selected=option;
        view.ui.refresh();
    }
    void details(WorkbenchList out,java.util.function.Consumer<CableInsertion> apply){
        for(var option:centers.keySet())
            out.add(label(option.cut()),selected==option,()->select(option));
        if(selected!=null){
            var choice=selected;
            out.note("－ "+label(choice.cut()),RED);
            out.note("＋ "+label(choice.first()),GOLD);
            out.note("＋ "+label(choice.second()),GOLD);
            if(routes.containsKey(choice.first())&&routes.containsKey(choice.second()))
                out.add("确认插入",()->apply.accept(choice));
            else out.note("请先放置两端组合",RED);
        }
        if(centers.isEmpty())out.note("请在组合所在图幅查看",RAIL);
    }
    private CableInsertion hit(Pt point){
        CableInsertion best=null;
        double distance=12;
        for(var e:centers.entrySet()){
            double d=view.screen(e.getValue()).dist(point);
            if(d<distance){distance=d;best=e.getKey();}
        }
        return best;
    }
    boolean click(Pt point){
        var option=hit(point);
        if(option==null)return false;
        select(option);
        return true;
    }
    private void wire(Cable c,int color){
        var path=routes.get(c);
        if(path==null)return;
        var vertices=path.vertices();
        for(int i=1;i<vertices.size();i++){
            var a=view.screen(vertices.get(i-1));var b=view.screen(vertices.get(i));
            if(color==RED)view.dashed(a,b,color);
            else view.line(a,b,2,color);
        }
    }
    void draw(){
        if(selected!=null){
            wire(selected.cut(),RED);
            wire(selected.first(),GOLD);
            wire(selected.second(),GOLD);
        }
        var hover=view.pointing()?hit(new Pt(view.mx,view.my)):null;
        centers.forEach((option,pos)->{
            var at=view.screen(pos);
            if(option==selected||option==hover)view.dot(at,10,0x88ffbe50);
            for(int dx:List.of(-1,1))for(int dy:List.of(-1,1)){
                var corner=at.add(dx*9,dy*9);
                view.line(corner,corner.add(-5*dx,0),2,0xffffff44);
                view.line(corner,corner.add(0,-5*dy),2,0xffffff44);
            }
            if(option==hover)view.tag(at.add(0,18),label(option.cut()),GOLD);
        });
    }
}
