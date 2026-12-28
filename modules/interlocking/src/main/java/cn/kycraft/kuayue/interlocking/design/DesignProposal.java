package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import java.util.*;
import java.util.function.Consumer;

/** One analysis of a detached snapshot. Proposals hold no state across user edits. */
final class DesignProposal {
    enum Change { ADD, REMOVE, CONNECT, DECIDE }
    record Step(Change type,String target,String text,Consumer<InterlockingProject> operation,DiagramData.Cable patch) {}
    final List<Step> steps=new ArrayList<>();
    final InterlockingProject source;
    final Map<String,StationArrangement> drawings=new LinkedHashMap<>();
    private final Set<String> ready=new HashSet<>();

    DesignProposal(InterlockingProject source){this.source=source;}
    private void propose(Change kind,String id,String label,Consumer<InterlockingProject> op){
        steps.add(new Step(kind,id,label,op,null));
    }
    private void question(String id,String label){propose(Change.DECIDE,id,label,null);}
    InterlockingProject apply(InterlockingProject current,List<Step> selected){
        if(current!=source)throw new IllegalArgumentException("设计已更改，请重新核对");
        var p=new InterlockingProject(source.available,source.edits.copy());
        for(var s:selected){
            if(!steps.contains(s)||s.operation()==null)throw new IllegalArgumentException("请先确定具体改法");
            s.operation().accept(p);
        }
        p.normalize();
        for(var s:selected)if(s.patch()!=null&&!DiagramData.valid(p.bus,s.patch()))
            throw new IllegalArgumentException("请先补齐两端的组合及端子");
        return p;
    }
    void panel(String area){
        var paper=source.sheets.stream().filter(s->s.id().toString().equals(area)).findFirst().orElseThrow();
        var letters=new LinkedHashMap<String,List<Integer>>();
        var target=Td5Layout.generate(paper,source.plan,source.edits.names,source.edits.paired,null,
                Station6502.blockModes(source,area),letters);
        panel(target,PanelLayout.fresh(letters));
    }
    private void panel(Td5Layout generated,PanelLayout layout){
        String area=generated.area();
        var now=source.edits.panels.get(area);
        if(now==null||now.elements().isEmpty()&&now.labels().isEmpty()&&now.strips().isEmpty()
                &&now.cuts().isEmpty()&&now.junctions().isEmpty()&&!source.edits.diagram.panelTitles().containsKey(area)){
            propose(Change.ADD,area,"绘制 "+source.name(area)+" 主盘",p->{
                p.edits.panels.put(area,generated.copy());
                p.edits.diagram.desks().put(area,layout);
            });
            ready.addAll(generated.elements().keySet());
            return;
        }
        var desired=layout.columns()>0?layout:layout.arrange(source,area,generated,new StationArrangement(source,area));
        var offset=source.edits.diagram.desks().get(area).drawingOffset();
        var goal=new PanelBounds(-offset.x(),-offset.y(),generated.columns()-offset.x(),generated.rows()-offset.y()).apply(generated);
        ready.addAll(now.elements().keySet());
        for(var entry:goal.elements().entrySet()){
            String id=entry.getKey();
            var e=entry.getValue();
            if(now.elements().containsKey(id))continue;
            var fixtures=goal.fixtures().stream().filter(f->f.element().equals(id)).toList();
            var strips=goal.strips().stream().filter(s->s.element().equals(id)).toList();
            if(source.panelElements.containsKey(id)
                    ||desired.lettering().getOrDefault(id,List.of()).stream()
                            .anyMatch(i->outside(goal.labels().get(i).pos(),now))
                    ||fixtures.stream().anyMatch(f->
                    outside(f.pos(),now)||now.fixtures().stream().anyMatch(other->
                        Math.hypot((other.pos().x()-f.pos().x())*Td5Layout.WIDTH,
                                (other.pos().y()-f.pos().y())*Td5Layout.HEIGHT)<other.radius()+f.radius()))
                    ||strips.stream().flatMap(s->s.path().stream()).anyMatch(v->outside(v,now))){
                question(id,"选择格位  "+e.name()); continue;
            }
            ready.add(id);
            propose(Change.ADD,id,"补入  "+e.name(),p->{
                var b=p.edits.panels.get(area);
                b.elements().put(id,e);b.fixtures().addAll(fixtures);b.strips().addAll(strips);
                var desks=p.edits.diagram.desks();
                desks.put(area,desks.get(area).include(id,desired,goal,b));
            });
        }
    }
    private static boolean outside(Td5Layout.XY v,Td5Layout board){
        return v.x()<0||v.y()<0||v.x()>board.columns()||v.y()>board.rows();
    }
    private InterlockingProject requirements(){
        var data=new InterlockingProject.Edits();
        var old=source.edits;
        var s=old.station.copy();
        data.station.routes=s.routes;
        data.station.managedAreas.addAll(s.managedAreas);
        data.station.lines.putAll(s.lines); data.station.names.putAll(s.names);
        data.station.singles.addAll(s.singles);data.station.profiles.putAll(s.profiles);
        data.station.safetyTracks.addAll(s.safetyTracks);data.station.baseline.putAll(s.baseline);
        data.diagram.vertical().putAll(old.diagram.vertical());
        data.normal.putAll(old.normal);data.frog.putAll(old.frog);data.paired.putAll(old.paired);
        data.basic.putAll(old.basic);data.enemies.addAll(old.enemies);
        old.names.forEach((k,v)->{if(source.plan.devices.containsKey(k))data.names.put(k,v);});
        return new InterlockingProject(source.sheets,data);
    }
    private static AuthoringCodec.GraphData signature(LogicGraph graph){
        var value=graph.copy();
        value.leads.clear();
        for(var node:value.nodes){
            node.x=node.y=0;node.facing=0;
            node.rows.replaceAll(r->new LogicGraph.Rule("",r.band(),r.code()));
        }
        return AuthoringCodec.GraphData.from(value);
    }
    void circuits(Collection<CombinationTemplate.Pack> standards){
        var desired=Station6502.generate(requirements(),standards).project();
        desired.normalize();
        DiagramData.freeze(desired);
        var goal=desired.edits;
        for(var sheet:desired.sheets){
            var area=sheet.id().toString();
            var layout=new StationArrangement(desired,area);
            drawings.put(area,layout);
            layout.generated.forEach((id,seat)->{
                if(goal.instances.containsKey(id))
                    StationArrangement.persist(goal.diagram,id,layout.positions.get(id),seat);
            });
        }
        var original=source.edits;
        var seen=DiagramData.connections(source);
        goal.panels.forEach((id,desk)->panel(desk,goal.diagram.desks().get(id)));
        for(var entry:original.diagram.origins().entrySet()){
            var id=entry.getKey();
            if(goal.instances.containsKey(id)||!original.instances.containsKey(id))continue;
            var connected=seen.stream().anyMatch(c->c.involves(id))||
                    source.references(id,null).stream().anyMatch(r->!id.equals(r.page().owner()))||
                    original.instances.values().stream().anyMatch(i->i.children().values().stream().anyMatch(l->id.equals(l.target())));
            if(connected)question(id,"拆除前处理接线  "+source.name(id));
            else propose(Change.REMOVE,id,"拆除  "+source.name(id),p->{
                DesignOperations.removeGroup(p,id);
                p.edits.diagram.origins().remove(id);p.edits.diagram.explicit().remove(id);
            });
        }
        ready.addAll(source.objects.keySet());
        for(var e:goal.instances.entrySet()){
            var id=e.getKey();
            var inst=e.getValue();
            var current=original.instances.get(id);
            if(current!=null){
                if(!current.equals(inst))question(id,"核对组合接口  "+source.name(id));
                continue;
            }
            var master=desired.combinations.master(id);
            if(source.objects.containsKey(id)||!master.isBlank()&&original.instances.keySet().stream()
                    .anyMatch(k->source.combinations.master(k).equals(master))){
                question(id,"核对已有组合  "+desired.name(id));continue;
            }
            ready.add(id);
            propose(Change.ADD,id,"插入  "+desired.name(id),p->{
                var out=p.edits;
                goal.templates.forEach((k,t)->out.templates.computeIfAbsent(k,ignore->t.copy()));
                out.groups.put(id,goal.groups.get(id));
                out.instances.put(id,new CombinationTemplate.Instance(inst.template(),new LinkedHashMap<>(inst.children())));
                out.diagram.explicit().add(id);out.diagram.basic().add(id);
                out.diagram.origins().put(id,master);
                if(goal.diagram.anchors().containsKey(id))out.diagram.anchors().put(id,goal.diagram.anchors().get(id));
                if(goal.diagram.positions().containsKey(id))out.diagram.positions().put(id,goal.diagram.positions().get(id));
                if(goal.generatedAreas.containsKey(id))out.generatedAreas.put(id,goal.generatedAreas.get(id));
                if(goal.boards.containsKey(id))out.boards.put(id,goal.boards.get(id).copy());
            });
        }
        for(var cable:goal.diagram.cables()){
            String a=cable.a().owner(),b=cable.b().owner();
            if(seen.contains(cable)||!ready.contains(a)||!ready.contains(b))continue;
            var missing=new LinkedHashSet<>(cable.fields());
            for(var link:seen)if(cable.sameEnds(link))missing.removeAll(link.fields());
            if(missing.isEmpty())continue;
            var occupied=new LinkedHashSet<String>();
            for(var link:seen){
                if(link.circuit().equals(cable.circuit())&&(link.touches(cable.a())||link.touches(cable.b())))
                    occupied.addAll(link.fields());
            }
            String text=desired.name(a)+" ↔ "+desired.name(b)+" · "+cable.circuit();
            if(missing.removeAll(occupied))question(a,"选择插入点  "+text);
            if(!missing.isEmpty()){
                var patch=new DiagramData.Cable(cable.a(),cable.b(),cable.circuit(),missing);
                String label=missing.size()==cable.fields().size()?text:text+" "+String.join("、",missing);
                steps.add(new Step(Change.CONNECT,a,label,p->p.edits.diagram.update(patch,true),patch));
            }
        }
        for(var e:goal.graphs.entrySet()){
            var key=e.getKey();
            var page=InterlockingProject.Page.parse(key);
            if(!ready.contains(page.owner()))continue;
            var old=original.graphs.get(key);
            if(old!=null){
                if(!signature(old).equals(signature(e.getValue())))
                    question(page.owner(),"核对  "+desired.name(page.owner())+" · "+desired.portName(page.owner(),page.member()));
                continue;
            }
            propose(Change.CONNECT,page.owner(),"接入  "+desired.name(page.owner())+" · "+desired.portName(page.owner(),page.member()),p->{
                var out=p.edits;
                if(goal.definitions.containsKey(key))out.definitions.put(key,goal.definitions.get(key));
                if(goal.directionOutlets.containsKey(key))out.directionOutlets.put(key,goal.directionOutlets.get(key));
                if(goal.departureOutlets.containsKey(key))out.departureOutlets.put(key,goal.departureOutlets.get(key));
                out.graphs.put(key,e.getValue().copy());
            });
        }
        goal.externalBindings.forEach((key,binding)->{
            var owner=InterlockingProject.Page.parse(key).owner();
            if(ready.contains(owner)&&!original.externalBindings.containsKey(key))
                propose(Change.CONNECT,owner,"外线  "+desired.name(owner),p->p.edits.externalBindings.put(key,binding));
        });
    }
}
