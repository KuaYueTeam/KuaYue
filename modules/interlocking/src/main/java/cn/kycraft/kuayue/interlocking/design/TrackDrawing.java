package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DraftTool.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;
import cn.kycraft.kuayue.interlocking.design.StationRoutes.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.*;

/** Station geometry, hit testing and matrix selection all reference the original survey identifiers. */
final class TrackDrawing extends DraftSurface {
    private final Map<String,List<Pt>> rails=new LinkedHashMap<>();
    private final Map<String,Pt> markers=new LinkedHashMap<>();
    private final Map<Branch,Pt> tips=new LinkedHashMap<>();
    private final Map<String,Pt> labels=new LinkedHashMap<>();
    private InterlockingPlan plan;
    private StationRoutes routes;
    private String first="",hoverPath="";
    private Cell cell;
    private int column;
    private String destination="";
    private final Set<String> boxed=new LinkedHashSet<>();

    TrackDrawing(InterlockingWorkbench ui){super(ui,Sheet.STATION);}
    @Override void rebuild(){
        var p=project();
        plan=p.plan;
        if(!area.isEmpty() && !plan.managedAreas.contains(area)){
            var id=UUID.fromString(area);
            p.available.stream().filter(s->s.id().equals(id)).findFirst().ifPresent(
                    s->plan=InterlockingPlan.build(List.of(s),Set.of(id)));
        }
        routes=new StationRoutes(p,area);
        markers.clear(); rails.clear(); tips.clear(); labels.clear(); boxed.clear();
        if(!routes.starts.contains(first)&&!plan.arms.containsKey(first))first="";
        if(!routes.paths.containsKey(cell))cell=null;
        var plot=new StationPlot(plan,area);
        rails.putAll(plot.rails);
        for(var d:plan.devices.values())if(area.equals(d.area())&&d.point()!=null)switch(d.kind()){
            case SIGNAL,STOCK,POINTS,JOINT,TERMINAL,AXLE_COUNTER -> markers.put(d.id(),plot.project(d.point()));
            default -> {}
        }
        for(var b:routes.branches){
            var line=rails.get(b.span());
            var base=markers.get(b.point());
            if(base==null||line==null||line.isEmpty())continue;
            boolean forward=base.dist(line.getFirst())<base.dist(line.getLast());
            for(int i=0;i<line.size();i++){
                var pt=line.get(forward?i:line.size()-i-1);
                if(pt.dist(base)>.2)tips.put(b,pt);
                if(pt.dist(base)>12)break;
            }
        }
    }
    @Override void frame(){frame(rails.values().stream().flatMap(List::stream).toList(),12);}
    @Override void focusSelection(){
        var pt=markers.get(selected);
        if(pt!=null){restore(new Camera(pt.x(),pt.y(),Math.max(3,scale)));return;}
        var ids=project().spanIds(selected);
        if(!ids.isEmpty())frame(ids.stream().filter(rails::containsKey).flatMap(k->rails.get(k).stream()).toList(),10);
    }
    @Override void cancel(){
        super.cancel();
        first=""; destination="";cell=null;hoverPath="";boxed.clear();ui.refresh();
    }
    @Override void choose(DraftTool next){
        if(tool==SCOPE && !project().plan.managedAreas.contains(area) && !project().sheets.isEmpty())
            sheet(project().sheets.getFirst().id().toString());
        super.choose(next);
    }
    private boolean branchMode(){return tool==NORMAL||tool==GUARD||tool==FOLLOW;}
    private Pt tip(Branch branch){
        var start=screen(markers.get(branch.point()));
        var end=screen(tips.get(branch));
        double length=start.dist(end);
        return start.mix(end,Math.clamp(length,14,28)/Math.max(.01,length));
    }
    private boolean relevant(String id){
        var kind=plan.devices.get(id).kind();
        return switch(tool){
            case PAIR,NORMAL,FOLLOW,GUARD -> kind==Kind.POINTS;
            case SIGNAL -> kind==Kind.SIGNAL;
            case ROUTE -> routes.starts.contains(id)||routes.ends.contains(id)||kind==Kind.SIGNAL;
            case BLOCK -> project().station.ends.containsKey(id);
            case SECTION -> kind==Kind.JOINT;
            case SIDING -> kind==Kind.STOCK;
            default -> true;
        };
    }
    private String hit(Pt pos){
        String found="";
        double best=9;
        for(var e:markers.entrySet())if(relevant(e.getKey())){
            var at=screen(e.getValue());
            var name=labels.getOrDefault(e.getKey(),at);
            double d=Math.min(at.dist(pos),name.dist(pos));
            if(d<best){best=d;found=e.getKey();}
        }
        if(!found.isEmpty()||tool!=SECTION&&tool!=SELECT&&tool!=SIDING)return found;
        for(var e:rails.entrySet()){
            var path=e.getValue();
            for(int i=1;i<path.size();i++){
                double d=distance(pos,screen(path.get(i-1)),screen(path.get(i)));
                if(d<best){best=d;found=plan.spans.get(e.getKey()).track();}
            }
        }
        if(tool==SIDING)for(var d:plan.devices.values())if(d.kind()==Kind.STOCK&&
                plan.members.getOrDefault(d.id(),List.of()).contains(found))return d.id();
        return found;
    }
    private String currentRoute(){
        if(!hoverPath.isEmpty())return hoverPath;
        if(tool==ROUTE && !first.isEmpty() && pointing()){
            var match=routes.resolve(first,hit(new Pt(mx,my)));
            if(match!=null)return routes.first(match).id();
        }
        return plan.ways.containsKey(selected)?selected:"";
    }
    private void rail(String id,int color,int thick){
        var line=rails.get(id);
        if(line==null)return;
        for(int i=1;i<line.size();i++)line(screen(line.get(i-1)),screen(line.get(i)),thick,color);
    }
    @Override void paint(){
        var p=project();
        var route=currentRoute();
        var via=plan.ways.get(route);
        var spans=via==null?Set.<String>of():new HashSet<>(via.spans());
        var chosen=p.spanIds(selected);
        boolean subdued=tool!=SELECT&&tool!=SCOPE&&tool!=SECTION&&tool!=SIDING;
        for(var id:rails.keySet()){
            var track=plan.spans.get(id).track();
            boolean on=chosen.contains(id)||selected.equals(track);
            int color=on?GOLD:subdued?0xff3d4f61:RAIL;
            if(ui.testing()&&ui.trial.read(track,"占用")==LogicGraph.Value.ON)color=RED;
            rail(id,color,on?4:2);
        }
        for(String id:spans)rail(id,p.enabledRoutes.contains(route)?GREEN:GOLD,4);
        if(tool==PAIR){
            p.edits.paired.forEach((id,other)->{
                if(markers.containsKey(id)&&markers.containsKey(other)&&id.compareTo(other)<0)
                    dashed(screen(markers.get(id)),screen(markers.get(other)),id.equals(selected)||other.equals(selected)?GOLD:BLUE);
            });
            if(markers.containsKey(first)&&pointing())dashed(screen(markers.get(first)),new Pt(mx,my),GOLD);
        }
        if(branchMode()){
            var r=p.station.data.routes.get(route);
            for(var b:tips.keySet()){
                var start=screen(markers.get(b.point()));
                var end=tip(b);
                boolean normal=b.arm().equals(p.normal(b.point()));
                Boolean reverse=r==null?null:(tool==GUARD?r.guards():r.followers()).get(b.point());
                boolean on=tool==NORMAL?normal:reverse!=null&&reverse!=normal;
                int c=on?(tool==FOLLOW?BLUE:GOLD):RAIL;
                line(start,end,on?4:2,c);
                dot(end,on?3:2,c);
            }
        }
        labels.clear();
        var occupied=new ArrayList<Pt>();
        for(var ent:markers.entrySet()){
            String id=ent.getKey();
            var d=plan.devices.get(id);
            var pt=screen(ent.getValue());
            if(pt.x()<-24||pt.y()<-24||pt.x()>width+24||pt.y()>height+24)continue;
            boolean active=id.equals(selected)||id.equals(first)||boxed.contains(id);
            boolean hot=relevant(id);
            int c=active?GOLD:hot?TEXT:0xff536475;
            if(d.kind()==Kind.JOINT){
                if(tool==SECTION||tool==SELECT)line(pt.add(0,-5),pt.add(0,5),2,c);
                continue;
            }
            if(d.kind()==Kind.SIGNAL){
                if(ui.testing())c=ui.trial.read(id,"开放")==LogicGraph.Value.ON?GREEN:RED;
                line(pt.add(-2,-5),pt.add(-2,5),1,c);dot(pt.add(2,0),3,PAPER);dot(pt.add(2,0),2,c);
            } else if(d.kind()==Kind.POINTS){
                if(tool==PAIR && p.edits.paired.containsKey(id))c=active?GOLD:BLUE;
                dot(pt,3,PAPER);dot(pt,2,c);
            } else if(d.kind()!=Kind.STOCK)dot(pt,2,c);
            if(!hot&&!active)continue;
            String name=p.objects.containsKey(id)?p.name(id):d.title();
            if(d.kind()==Kind.POINTS)name=name.replace("号道岔","").replace("号岔","");
            if(tool==PAIR&&p.edits.paired.containsKey(id))name+="/"+p.name(p.edits.paired.get(id)).replace("号岔","");
            if(tool==ROUTE&&!first.isEmpty()&&routes.ends.contains(id)){
                int count=routes.count(new Cell(first,id));
                if(count>=0){name+="  "+count;c=count>0?GREEN:RAIL;}
                else if(!active)continue;
            }
            if(tool==BLOCK&&p.station.ends.containsKey(id))name+=" "+p.station.profile(id).equipment().title;
            if(tool==SIGNAL)name+="  "+String.join(" ",p.lamps(id));
            if(tool==SECTION)continue;
            Pt label=pt.add(0,d.kind()==Kind.STOCK?0:d.kind()==Kind.POINTS?12:-12);
            for(int pass=0;pass<4;pass++){
                boolean clash=false;
                for(Pt at:occupied)if(Math.abs(at.x()-label.x())<fontWidth(name)/2+12&&Math.abs(at.y()-label.y())<12){clash=true;break;}
                if(!clash)break;
                label=label.add(0,label.y()>pt.y()?13:-13);
            }
            if(Math.abs(label.y()-pt.y())>16)line(label,pt,1,0xff546277);
            occupied.add(label);labels.put(id,label);tag(label,name,c);
        }
        if(tool==SCOPE)tag(new Pt(width/2,24),ui.areaName(area)+(p.plan.managedAreas.contains(area)?" · 受管":" · 未纳入"),GOLD);
        if(tool==SECTION)for(var e:rails.entrySet())if(!e.getValue().isEmpty()){
            var line=e.getValue();
            var id=plan.spans.get(e.getKey()).track();
            if(!id.isBlank()&&screen(line.getFirst()).dist(screen(line.getLast()))>66)
                tag(screen(line.get(line.size()/2)),p.name(id),selected.equals(id)?GOLD:TEXT);
        }
    }
    @Override void click(Pt at,boolean twice){
        var pos=screen(at);
        String id=hit(pos);
        var p=project();
        if(tool==SCOPE){if(Math.abs(mx-width*.5)<65&&Math.abs(my-24)<10)scope(area);return;}
        if(branchMode()){
            for(var b:tips.keySet())if(tip(b).dist(pos)<7){
                branch(b.point(),b.arm());return;
            }
            if(tool!=NORMAL && plan.ways.containsKey(selected) && !id.isBlank()){
                String route=selected;
                ui.choose("要求岔位",List.of("定位","反位","解除"),s->s,s->flank(route,id,s.equals("解除")?null:s.equals("反位")));
                return;
            }
        }
        if(tool==PAIR){
            if(id.isEmpty()){cancel();return;}
            if(first.isEmpty()){
                pickObject(id);
                if(p.edits.paired.containsKey(id))unpair(id);
                else first=id;
            }else if(first.equals(id))cancel();
            else{
                var other=first;
                if(p.edits.paired.containsKey(id))throw new IllegalArgumentException("该道岔已经配对");
                ui.edit(q->q.bus.pair(other,id),()->{first="";pickObject(id);});
            }
            return;
        }
        if(tool==ROUTE){
            Cell pair=routes.resolve(first,id);
            if(pair!=null){pick(pair);return;}
            cell=null;first=routes.starts.contains(id)?id:"";
            destination=first.isEmpty()&&routes.ends.contains(id)?id:"";
        }
        pickObject(id);
    }
    private void unpair(String id){
        ui.confirm("解除 "+project().name(id)+" / "+project().name(project().edits.paired.get(id))+"？","解除",
                ()->ui.edit(p->p.bus.pair(id,"")));
    }
    private void branch(String id,String arm){
        if(tool==NORMAL)ui.edit(p->DesignOperations.setNormal(p,id,arm),()->pickObject(id));
        else flank(selected,id,!arm.equals(project().normal(id)));
    }
    private void flank(String route,String id,Boolean reverse){
        var role=tool==GUARD?DesignOperations.RoutePoints.GUARDS:DesignOperations.RoutePoints.FOLLOWERS;
        ui.edit(p->DesignOperations.routePoints(p,route,id,role,reverse));
    }
    private void scope(String key){
        ui.edit(p->{
            UUID id=UUID.fromString(key);
            var list=p.edits.station.managedAreas;
            if(!list.remove(id))list.add(id);
            if(list.isEmpty())throw new IllegalArgumentException("至少保留一幅受管图");
        });
    }
    private void pick(Cell pair){
        cell=pair;first=pair.from();destination=pair.to();
        var w=routes.first(cell);
        pickObject(w.id());
        if(routes.count(cell)==0&&routes.paths.get(cell).size()==1)ui.edit(p->DesignOperations.addRoute(p,w.id()));
    }
    @Override boolean dragging(Pt pt){return tool==SELECT && isShiftDown();}
    @Override void drag(Pt a,Pt b){
        boxed.clear();
        markers.forEach((k,v)->{
            if((v.x()-a.x())*(v.x()-b.x())<=0 && (v.y()-a.y())*(v.y()-b.y())<=0)boxed.add(k);
        });
        pickObject(boxed.isEmpty()?"":boxed.iterator().next());
    }
    @Override void delete(){
        if(project().enabledRoutes.contains(selected))ui.edit(p->DesignOperations.removeRoute(p,selected));
        else if(project().edits.paired.containsKey(selected))unpair(selected);
    }
    @Override void options(UIElement row){
        if(tool==GUARD||tool==FOLLOW)ui.option(row,plan.ways.containsKey(selected)?project().name(selected):"选进路",false,
                ()->ui.choose("进路",project().enabledRoutes,project()::name,this::pickObject));
        if(tool==ROUTE && !first.isEmpty())ui.option(row,project().name(first)+"  ×",false,this::cancel);
    }
    @Override void palette(WorkbenchList out){
        var p=project();
        if(tool==ROUTE){
            int n=Math.max(2,((int)out.list.getSizeWidth()-108)/49);
            var ends=List.copyOf(routes.ends);
            if(column>=ends.size())column=0;
            var head=out.bar();
            out.cell(head,"始端",false,this::cancel);
            if(column>0)out.cell(head,"‹",false,()->{column=Math.max(0,column-n);ui.refresh();});
            var subset=ends.subList(column,Math.min(column+n,ends.size()));
            for(String to:subset)out.cell(head,p.name(to),destination.equals(to),()->{cancel();destination=to;pickObject(to);});
            if(column+n<ends.size())out.cell(head,"›",false,()->{column+=n;ui.refresh();});
            for(String from:routes.starts){
                var bar=out.bar();
                out.cell(bar,p.name(from),from.equals(first),()->{cancel();first=from;pickObject(from);});
                if(column>0)out.cell(bar,"",false,()->{});
                for(String to:subset){
                    var pair=new Cell(from,to);
                    int count=routes.count(pair);
                    var b=control(count<0?"—":Integer.toString(count),pair.equals(cell),ui.action(()->pick(pair)));
                    b.setActive(count>=0);
                    b.text.setText(net.minecraft.network.chat.Component.literal(count<0?"—":""+count).withColor(count>0?GREEN:RAIL));
                    b.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_ENTER,e->{
                        var w=routes.first(pair);hoverPath=w==null?"":w.id();
                    });
                    b.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_LEAVE,e->hoverPath="");
                    bar.addChild(b.layout(l->l.flex(1).minWidth(0)));
                }
                if(column+n<ends.size())out.cell(bar,"",false,()->{});
            }
        } else if(tool==SCOPE) {
            for(var s:p.available){
                String key=s.id().toString();
                out.add((p.plan.managedAreas.contains(key)?"✓  ":"○  ")+s.name(),area.equals(key),()->sheet(key));
            }
        } else if(tool==GUARD||tool==FOLLOW){
            for(String id:p.enabledRoutes)if(p.plan.ways.get(id).area().equals(area))
                out.add(p.name(id),id.equals(selected),()->pickObject(id));
        } else for(var d:plan.devices.values()){
            if(!area.equals(d.area()))continue;
            var kind=switch(tool){case SIDING->Kind.STOCK;case SIGNAL,BLOCK->Kind.SIGNAL;case SECTION->Kind.TRACK;default->Kind.POINTS;};
            if(d.kind()!=kind||tool==BLOCK&&!p.station.ends.containsKey(d.id()))continue;
            var r=out.bar();
            out.cell(r,p.name(d.id()),d.id().equals(selected),()->{pickObject(d.id());focusSelection();});
            if(kind==Kind.POINTS)for(String arm:plan.arms.get(d.id()))
                out.cell(r,armName(d.id(),arm),p.normal(d.id()).equals(arm),()->ui.edit(q->DesignOperations.setNormal(q,d.id(),arm)));
            if(tool==BLOCK)out.cell(r,p.station.profile(d.id()).components(),false,()->pickObject(d.id()));
        }
    }
    private String armName(String id,String arm){
        return plan.machineSlots.containsKey(id)?project().bladeName(id,arm):"分支 "+(plan.arms.get(id).indexOf(arm)+1);
    }
    @Override void inspect(WorkbenchList out){
        var p=project();
        if(tool==SCOPE){
            out.heading(ui.areaName(area));
            out.add(p.plan.managedAreas.contains(area)?"移出管辖":"纳入管辖",()->scope(area));
            return;
        }
        if(cell!=null&&tool==ROUTE){
            out.heading(p.name(cell.from())+" → "+p.name(cell.to()));
            int index=0;
            for(var way:routes.paths.get(cell)){
                String id=way.id();
                var r=out.bar();
                out.cell(r,"经由 "+(++index)+" · "+Math.round(way.length())+" m",id.equals(selected),()->pickObject(id));
                boolean enabled=p.enabledRoutes.contains(id);
                out.cell(r,enabled?"移除":"增编",false,()->ui.edit(q->{
                    if(enabled)DesignOperations.removeRoute(q,id);else DesignOperations.addRoute(q,id);
                },()->pickObject(id)));
                r.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_ENTER,e->hoverPath=id);
                r.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_LEAVE,e->hoverPath="");
            }
        }
        if(boxed.size()>1)for(var id:boxed)out.add(p.name(id),()->pickObject(id));
        String id=selected;
        if(!p.objects.containsKey(id))return;
        out.heading(p.describe(id));
        if(p.enabledRoutes.contains(id)&&p.station.data.routes.containsKey(id)){
            var w=plan.ways.get(id);
            out.add(p.basic(id)?"基本进路":"设为基本进路",p.basic(id),()->ui.edit(q->q.makeBasic(id)));
            var bar=out.bar();
            out.cell(bar,"防护",tool==GUARD,()->choose(GUARD));
            out.cell(bar,"带动",tool==FOLLOW,()->choose(FOLLOW));
            var route=p.station.data.routes.get(id);
            var points=tool==FOLLOW?route.followers():route.guards();
            if(tool==FOLLOW||tool==GUARD)points.forEach((k,v)->out.add(p.name(k)+(v?" 反位":" 定位")+" ×",()->flank(id,k,null)));
            w.points().forEach((k,v)->out.note(p.name(k)+(v.equals(p.normal(k))?" 定":" 反"),TEXT));
            p.conflicts(id).forEach((k,v)->out.add(p.name(k)+"  "+String.join("、",v),()->pickObject(k)));
        }
        if(plan.arms.containsKey(id)){
            for(var a:plan.arms.get(id))out.add(armName(id,a),p.normal(id).equals(a),()->ui.edit(q->DesignOperations.setNormal(q,id,a)));
            if(p.edits.paired.containsKey(id))out.add("解除双动  "+p.name(p.edits.paired.get(id)),()->unpair(id));
        }
        if(p.station.ends.containsKey(id))new BlockProperties(ui,id).show(out);
        if(p.plan.signals.containsKey(id))out.note(String.join("  ",p.lamps(id)),TEXT);
        if(p.objects.get(id).kind()==Kind.TRACK)out.add("安全线",p.edits.station.safetyTracks.contains(id),()->ui.edit(q->{
            if(!q.edits.station.safetyTracks.remove(id))q.edits.station.safetyTracks.add(id);
        }));
        for(var member:p.members(id))out.add(p.name(member),()->pickObject(member));
        out.add("重命名",()->ui.prompt("名称",p.name(id),name->ui.edit(q->DesignOperations.rename(q,id,name))));
        out.add("查看电路",()->ui.navigate(Sheet.CIRCUIT,area,id));
    }
}
