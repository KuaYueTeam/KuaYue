package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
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
    private final Set<String> excluded=new LinkedHashSet<>();
    private final Set<String> replacedButtons=new HashSet<>();
    private final Map<Step,Page> connections=new IdentityHashMap<>();
    final Map<Step,Page> blockers=new IdentityHashMap<>();
    final Map<Step,List<CableInsertion>> choices=new LinkedHashMap<>();
    private InterlockingProject goalProject, previewProject;

    DesignProposal(InterlockingProject source){this.source=source;}
    private Step propose(Change kind,String id,String label,Consumer<InterlockingProject> op){
        var step=new Step(kind,id,label,op,null);
        steps.add(step);
        return step;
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
        // Check the accepted subset after all its additions. A preview may also contain
        // drawings the player hasn't accepted, or devices still waiting for a free slot.
        for(var s:selected){
            String issue=missing(p,s);
            if(issue!=null)throw new IllegalArgumentException(s.text()+"：请先补齐"+issue);
        }
        return p;
    }
    InterlockingProject insert(InterlockingProject current,Step step,CableInsertion choice){
        if(!choices.getOrDefault(step,List.of()).contains(choice))
            throw new IllegalArgumentException("插入位置已变化，请重新核对");
        var add=steps.stream().filter(s->s.type()==Change.ADD&&s.target().equals(step.target())).toList();
        var p=apply(current,add);
        for(var host:add)for(var link:p.edits.instances.get(host.target()).children().values())
            if(link.bound()&&!p.objects.containsKey(link.target()))
                throw new IllegalArgumentException("请先插入 "+goalProject.name(link.target()));
        choice.apply(p);
        p.normalize();
        return p;
    }

    InterlockingProject previewProject(){return previewProject==null?source:previewProject;}

    CircuitLeads previewLeads(String area,StationArrangement plot){
        var p=drawings.containsKey(area)?previewProject:source;
        return new CircuitLeads(p.bus,plot.positions,DiagramData.connections(p),plot);
    }

    private String missing(InterlockingProject p,Step step){
        if(step.type()==Change.CONNECT&&step.patch()!=null&&!DiagramData.valid(p.bus,step.patch()))
            return "两端的组合及端子";
        var page=connections.get(step);
        if(page==null)return null;
        if(!p.objects.containsKey(page.owner())
                ||p.definition(page)==null&&!p.combinations.inputs.containsKey(page.id()))
            return "接收组合或盘面元件";
        var graph=p.edits.graphs.get(page.id());
        if(graph==null)return null;
        for(var node:graph.nodes)if(node.op==LogicGraph.Op.READ){
            if(!p.objects.containsKey(node.target))return "读取对象 "+goalProject.name(node.target);
            var ports=p.visiblePorts(p.combinations.scope(page),node.target,node.range);
            for(String port:node.states())if(!ports.contains(port))
                return p.name(node.target)+" 的接点 "+goalProject.portName(node.target,port);
        }
        return null;
    }
    void panel(String area,Collection<CombinationTemplate.Pack> standards){
        var paper=source.sheets.stream().filter(s->s.id().toString().equals(area)).findFirst().orElseThrow();
        var letters=new LinkedHashMap<String,List<Integer>>();
        var target=Td5Layout.generate(paper,source.plan,source.edits.names,source.edits.paired,null,
                Station6502.blockModes(source,area),letters);
        // The desk and circuit views must agree if a replacement button already
        // feeds this receiver. A blank board can still be drawn before wiring.
        if(!standards.isEmpty()&&!source.edits.instances.isEmpty()&&!source.panelElements.isEmpty()
                &&target.elements().entrySet().stream()
                .anyMatch(e->e.getValue().role()==Td5Layout.Role.BUTTON&&!source.panelElements.containsKey(e.getKey()))){
            var desired=new DesignProposal(source).generate(standards);
            if(desired!=null)findReplacements(desired);
        }
        panel(target,PanelLayout.fresh(letters));
    }
    private void panel(Td5Layout generated,PanelLayout layout){
        String area=generated.area();
        var now=source.edits.panels.get(area);
        if(now==null||Collections.disjoint(replacedButtons,generated.elements().keySet())
                &&now.elements().isEmpty()&&now.labels().isEmpty()&&now.strips().isEmpty()
                &&now.cuts().isEmpty()&&now.junctions().isEmpty()&&!source.edits.diagram.panelTitles().containsKey(area)){
            propose(Change.ADD,area,"绘制 "+source.name(area)+" 主盘",p->{
                p.edits.panels.put(area,generated.copy());
                p.edits.diagram.desks().put(area,layout.stationLabels(area,0,generated.labels().size()));
                p.edits.diagram.panelParts().put(area,new LinkedHashSet<>(generated.elements().keySet()));
            });
            ready.addAll(generated.elements().keySet());
            return;
        }
        var desired=layout.columns()>0?layout:layout.arrange(source,area,generated,new StationArrangement(source,area));
        var offset=source.edits.diagram.desks().get(area).drawingOffset();
        var goal=new PanelBounds(-offset.x(),-offset.y(),generated.columns()-offset.x(),generated.rows()-offset.y()).apply(generated);
        var standard=source.edits.diagram.panelParts().getOrDefault(area,Set.of());
        boolean retiring=false;
        for(String id:standard){
            var present=now.elements().get(id);
            if(present==null||goal.elements().containsKey(id))continue;
            retiring=true;
            var use=panelUse(id);
            if(use!=null){
                var step=propose(Change.DECIDE,id,present.name()+" 尚接有 "+use.label()+"，请先处理接线",null);
                if(use.page()!=null)blockers.put(step,use.page());
            }
            else propose(Change.REMOVE,id,"拆除盘面元件  "+present.name(),p->{
                PanelBrush.erase(p,area,Set.of(id));
                p.edits.diagram.panelParts().get(area).remove(id);
            });
        }
        ready.addAll(now.elements().keySet());
        // A regenerated station may stretch whole columns. New coordinates cannot then
        // be superimposed on the old desk, even where an individual cell looks vacant.
        if(PanelReflow.needed(now,goal,standard)){
            if(retiring){
                question(area,source.name(area)+" 主盘需重排，请先处理待拆盘面元件");
                return;
            }
            try{
                var change=PanelReflow.plan(now,source.edits.diagram.desks().get(area),goal,desired,standard);
                propose(Change.CONNECT,area,"按站场重排 "+source.name(area)+" 主盘的标准元件、光带与标注",change::apply);
            }catch(IllegalArgumentException error){
                question(area,source.name(area)+" 主盘无法重排，"+error.getMessage());
            }
            return;
        }
        for(var entry:goal.elements().entrySet()){
            String id=entry.getKey();
            var e=entry.getValue();
            var present=now.elements().get(id);
            if(present!=null){
                if(!present.equals(e))question(id,"核对盘面元件  "+present.name()+" → "+e.name());
                continue;
            }
            if(replacedButtons.contains(id))continue;
            var fixtures=goal.fixtures().stream().filter(f->f.element().equals(id)).toList();
            var strips=goal.strips().stream().filter(s->s.element().equals(id)).toList();
            var conflict=now.strips().stream().filter(a->strips.stream().anyMatch(b->PanelReflow.overlap(a.path(),b.path()))).findFirst();
            if(conflict.isPresent()){
                String part=conflict.get().element();
                question(part,e.name()+" 与原光带 "+source.name(part)+" 重叠，请先调整原光带");
                continue;
            }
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
                p.edits.diagram.panelParts().computeIfAbsent(area,k->new LinkedHashSet<>()).add(id);
                var desks=p.edits.diagram.desks();
                desks.put(area,desks.get(area).include(id,desired,goal,b));
            });
        }
        decorations(area,desired,goal,now);
    }
    private record PanelUse(String label,Page page){}
    private PanelUse panelUse(String id){
        for(var e:source.edits.graphs.entrySet()){
            var page=Page.parse(e.getKey());
            if(id.equals(page.owner()))return new PanelUse(source.portName(id,page.member()),page);
            if(e.getValue().nodes.stream().anyMatch(n->n.op==LogicGraph.Op.READ&&id.equals(n.target)))
                return new PanelUse(source.name(page.owner())+" · "+source.portName(page.owner(),page.member()),page);
        }
        for(var e:source.edits.instances.entrySet())
            if(e.getValue().children().values().stream().anyMatch(l->id.equals(l.target())))
                return new PanelUse(source.name(e.getKey()),null);
        var refs=source.references(id,null);
        return refs.isEmpty()?null:new PanelUse(refs.getFirst().title(),null);
    }
    private void decorations(String area,PanelLayout desired,Td5Layout goal,Td5Layout now){
        var owned=new HashSet<Integer>();
        desired.lettering().values().forEach(owned::addAll);
        var labels=new ArrayList<Td5Layout.Label>();
        var junctions=new ArrayList<Td5Layout.Junction>();
        var cuts=new ArrayList<Td5Layout.Cut>();
        boolean conflict=false;
        for(int i=0;i<goal.labels().size();i++){
            var l=goal.labels().get(i);
            if(owned.contains(i)||now.labels().contains(l))continue;
            if(outside(l.pos(),now)||now.labels().stream().anyMatch(other->other.pos().equals(l.pos())))conflict=true;
            else labels.add(l);
        }
        for(var j:goal.junctions()){
            if(now.junctions().contains(j))continue;
            if(outside(j.pos(),now)||j.arcs().stream().flatMap(List::stream).anyMatch(pt->outside(pt,now))
                    ||j.exitTips().values().stream().anyMatch(pt->outside(pt,now))
                    ||now.junctions().stream().anyMatch(other->other.device().equals(j.device())||other.pos().equals(j.pos())))
                conflict=true;
            else junctions.add(j);
        }
        for(var c:goal.cuts()){
            if(now.cuts().contains(c))continue;
            if(outside(c.pos(),now)||now.cuts().stream().anyMatch(other->other.pos().equals(c.pos())))conflict=true;
            else cuts.add(c);
        }
        if(conflict)question(area,"核对盘面标注、岔形和绝缘节位置");
        if(!labels.isEmpty()||!junctions.isEmpty()||!cuts.isEmpty())
            propose(Change.ADD,area,"补入文字 "+labels.size()+"、岔形 "+junctions.size()+"、绝缘节 "+cuts.size(),p->{
                var b=p.edits.panels.get(area);
                int start=b.labels().size();
                b.labels().addAll(labels);
                p.edits.diagram.desks().computeIfPresent(area,(key,l)->l.stationLabels(area,start,b.labels().size()));
                b.junctions().addAll(junctions);
                b.cuts().addAll(cuts);
            });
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
        data.templates.putAll(old.templates);
        data.frog.putAll(old.frog);data.paired.putAll(old.paired);
        data.basic.putAll(old.basic);data.enemies.addAll(old.enemies);
        old.names.forEach((k,v)->{if(source.plan.devices.containsKey(k))data.names.put(k,v);});
        return new InterlockingProject(source.sheets,data);
    }
    // Compare with the old drawing while it still exists. A match only makes an
    // item eligible for a proposal; accepting the survey never applies that proposal.
    static void identifyStandardParts(InterlockingProject before, InterlockingProject.Edits candidate,
                                      Collection<CombinationTemplate.Pack> standards) {
        var old = before.edits;
        var record = candidate.diagram;
        if (standards.isEmpty() || old.instances.isEmpty()) return;
        if (record.origins().keySet().containsAll(old.instances.keySet())
                && record.graphOrigins().keySet().containsAll(old.graphs.keySet())
                && record.generatedCables().containsAll(old.diagram.cables())
                && record.panelParts().keySet().containsAll(old.panels.keySet())) return;

        InterlockingProject standard;
        try {
            standard = Station6502.generate(new DesignProposal(before).requirements(), standards).project();
        } catch (IllegalArgumentException unavailable) {
            // A station that could not be generated has no reliable reference.
            return;
        }
        var goal = standard.edits;
        goal.instances.forEach((id, instance) -> {
            if (!instance.equals(old.instances.get(id)) || record.origins().containsKey(id)) return;
            var board = old.boards.get(id);
            var original = goal.boards.get(id);
            if ((board == null) != (original == null) || board != null &&
                    !AuthoringCodec.BoardData.from(board).equals(AuthoringCodec.BoardData.from(original))) return;
            record.origins().put(id, standard.combinations.master(id));
        });
        goal.panels.forEach((area, panel) -> {
            var actual = old.panels.get(area);
            if (actual == null || record.panelParts().containsKey(area)) return;
            var matches = new LinkedHashSet<String>();
            panel.elements().forEach((id, element) -> {
                if (element.equals(actual.elements().get(id))) matches.add(id);
            });
            if (!matches.isEmpty()) record.panelParts().put(area, matches);
        });
        for (var key : goal.graphs.keySet()) {
            if (record.graphOrigins().containsKey(key) || !old.graphs.containsKey(key)) continue;
            var standardMark = mark(goal, key);
            if (standardMark.equals(mark(old, key))) record.graphOrigins().put(key, standardMark);
        }
        var expected = DiagramData.connections(standard);
        for (var wire : DiagramData.connections(before))
            if (expected.contains(wire) && record.origins().containsKey(wire.a().owner())
                    && record.origins().containsKey(wire.b().owner())) record.generatedCables().add(wire);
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
    private InterlockingProject generate(Collection<CombinationTemplate.Pack> standards){
        var input=requirements();
        while(true){
            try{return Station6502.generate(input,standards).project();}
            catch(Station6502.Problem problem){
                var device=input.plan.devices.get(problem.device);
                if(device==null||!input.plan.managedAreas.contains(device.area())
                        ||!excluded.add(device.area()))throw problem;
                question(problem.device,problem.getMessage());
                if(input.plan.managedAreas.size()==1)return null;
                // Rebuild through the same scope change as the station editor. Never propose
                // disconnecting a parked station because it is missing from the reduced goal.
                var scope=input.edits.station.managedAreas;
                scope.clear();
                for(var sheet:input.sheets)if(!excluded.contains(sheet.id().toString()))scope.add(sheet.id());
                input.normalize();
            }
        }
    }
    private boolean skipped(String owner){
        if(excluded.isEmpty())return false;
        var device=source.objects.get(owner);
        return excluded.contains(source.edits.generatedAreas.get(owner))
                ||device!=null&&excluded.contains(device.area());
    }
    // Compare the actual receiver, never infer a replacement by label or by proximity.
    private void findReplacements(InterlockingProject desired){
        desired.edits.graphs.forEach((key,expected)->{
            var actual=source.edits.graphs.get(key);
            if(actual==null||generated(key))return;
            for(var node:expected.nodes){
                if(node.op!=LogicGraph.Op.READ||source.panelElements.containsKey(node.target))continue;
                var button=desired.panelElements.get(node.target);
                if(button==null||button.role()!=Td5Layout.Role.BUTTON)continue;
                if(actual.nodes.stream().anyMatch(n->n.op==LogicGraph.Op.READ&&n.target.equals(node.target)))continue;
                if(actual.nodes.stream().anyMatch(n->n.op==LogicGraph.Op.READ&&n.port.equals(node.port)
                        &&source.panelElements.containsKey(n.target)
                        &&source.panelElements.get(n.target).role()==Td5Layout.Role.BUTTON))replacedButtons.add(node.target);
            }
        });
    }
    void circuits(Collection<CombinationTemplate.Pack> standards){
        var desired=generate(standards);
        if(desired==null)return;
        desired.normalize();
        DiagramData.freeze(desired);
        goalProject=desired;
        var goal=desired.edits;
        for(var sheet:desired.sheets){
            var area=sheet.id().toString();
            var layout=new StationArrangement(desired,area);
            layout.generated.forEach((id,seat)->{
                if(goal.instances.containsKey(id))
                    StationArrangement.persist(goal.diagram,id,layout.positions.get(id),seat);
            });
        }
        var original=source.edits;
        var seen=DiagramData.connections(source);
        var insertions=new ArrayList<Step>();
        findReplacements(desired);
        goal.panels.forEach((id,desk)->panel(desk,goal.diagram.desks().get(id)));
        retire(goal);
        ready.addAll(source.objects.keySet());
        var takeovers=new HashSet<String>();
        for(var entry:source.combinations.controllers.entrySet()){
            var output=new Page(entry.getKey(),"output");
            if(!desired.combinations.controlled(output))continue;
            var controller=desired.combinations.scope(output);
            if(!controller.equals(entry.getValue().owner())){
                takeovers.add(controller);
                question(output.owner(),source.name(output.owner())+" 已由 "+source.name(entry.getValue().owner())+" 接管");
            }
        }
        for(var path:original.graphs.keySet()){
            var output=Page.parse(path);
            if(!desired.combinations.controlled(output)||source.combinations.controlled(output))continue;
            var controller=desired.combinations.scope(output);
            takeovers.add(controller);
            question(output.owner(),source.name(output.owner())+" 已有手编输出，不能由 "+desired.name(controller)+" 接管");
        }
        for(var e:goal.instances.entrySet()){
            var id=e.getKey();
            if(takeovers.contains(id)){ready.remove(id);continue;}
            var inst=e.getValue();
            var current=original.instances.get(id);
            if(current!=null){
                if(!current.equals(inst)){
                    var changes=new ArrayList<String>();
                    boolean known=original.diagram.origins().containsKey(id)
                            &&current.template().equals(inst.template())&&current.children().keySet().equals(inst.children().keySet());
                    for(var role:inst.children().entrySet()){
                        var old=current.children().get(role.getKey());
                        if(old==null||old.equals(role.getValue()))continue;
                        String target=role.getValue().target();
                        if(old.bound()&&source.objects.containsKey(old.target())&&!source.plan.devices.containsKey(old.target())
                                &&!original.diagram.origins().containsKey(old.target())&&!source.panelElements.containsKey(old.target()))
                            known=false;
                        var spec=goal.templates.get(inst.template()).roles.get(role.getKey());
                        changes.add((spec==null?"接点":spec.name())+" "+(old.bound()?source.name(old.target()):"空")
                                +" → "+(target.isBlank()?"空":desired.name(target)));
                    }
                    String detail=source.name(id)+" · "+String.join("、",changes);
                    if(!known){
                        question(id,"核对组合接口  "+detail);
                        ready.remove(id);
                    }else insertions.add(propose(Change.CONNECT,id,"改接  "+detail,p->{
                        p.edits.instances.put(id,new CombinationTemplate.Instance(inst.template(),new LinkedHashMap<>(inst.children())));
                        p.edits.diagram.origins().put(id,desired.combinations.master(id));
                    }));
                }
                continue;
            }
            var master=desired.combinations.master(id);
            if(source.objects.containsKey(id)||!master.isBlank()&&original.instances.keySet().stream()
                    .anyMatch(k->!goal.instances.containsKey(k)&&source.combinations.master(k).equals(master)
                            &&source.combinations.templateCode(k).equals(desired.combinations.templateCode(id)))){
                question(id,"核对已有组合  "+desired.name(id));ready.remove(id);continue;
            }
            ready.add(id);
            insertions.add(propose(Change.ADD,id,"插入  "+desired.name(id),p->{
                var out=p.edits;
                if(!out.templates.containsKey(inst.template()))
                    CombinationTemplate.collect(inst.template(),goal.templates).templates()
                            .forEach((k,t)->out.templates.computeIfAbsent(k,ignore->t.copy()));
                out.groups.put(id,goal.groups.get(id));
                out.instances.put(id,new CombinationTemplate.Instance(inst.template(),new LinkedHashMap<>(inst.children())));
                out.diagram.explicit().add(id);out.diagram.basic().add(id);
                out.diagram.origins().put(id,master);
                if(goal.diagram.anchors().containsKey(id))out.diagram.anchors().put(id,goal.diagram.anchors().get(id));
                if(goal.diagram.positions().containsKey(id))out.diagram.positions().put(id,goal.diagram.positions().get(id));
                if(goal.generatedAreas.containsKey(id))out.generatedAreas.put(id,goal.generatedAreas.get(id));
                if(goal.boards.containsKey(id))out.boards.put(id,goal.boards.get(id).copy());
            }));
        }
        // Remove ineligible hosts to a fixed point. Two new combinations can refer
        // to one another, but a refused host must not strand its dependent units.
        boolean changed;
        do {
            changed=false;
            for(var it=insertions.iterator();it.hasNext();){
                var step=it.next();
                for(var link:goal.instances.get(step.target()).children().values()){
                    if(!goal.instances.containsKey(link.target())||ready.contains(link.target()))continue;
                    ready.remove(step.target());
                    waitFor(step,desired.name(link.target()));
                    it.remove();
                    changed=true;
                    break;
                }
            }
        }while(changed);
        cables(desired,seen);
        wiring(desired);
        preview(insertions,desired);
    }
    private void retire(InterlockingProject.Edits goal){
        var adjacent=new LinkedHashMap<String,Set<String>>();
        for(String id:source.edits.diagram.origins().keySet())
            if(!skipped(id)&&!goal.instances.containsKey(id)&&source.edits.instances.containsKey(id))
                adjacent.put(id,new LinkedHashSet<>());
        adjacent.forEach((id,neighbors)->{
            for(var link:source.edits.instances.get(id).children().values()){
                if(!adjacent.containsKey(link.target()))continue;
                neighbors.add(link.target());
                adjacent.get(link.target()).add(id);
            }
        });
        while(!adjacent.isEmpty()){
            String first=adjacent.keySet().iterator().next();
            var ids=new LinkedHashSet<String>();
            var pending=new ArrayDeque<String>();
            pending.add(first);
            while(!pending.isEmpty()){
                var id=pending.remove();
                if(ids.add(id))pending.addAll(adjacent.remove(id));
            }
            String label=String.join("、",ids.stream().map(source::name).toList());
            var blocker=DesignOperations.removalBlocker(source,ids);
            if(blocker!=null){
                var step=propose(Change.DECIDE,first,"拆除 "+label+" 前请处理 "+blocker.label(),null);
                if(blocker.page()!=null)blockers.put(step,blocker.page());
            }else propose(Change.REMOVE,first,"拆除  "+label,p->DesignOperations.removeGenerated(p,ids));
        }
    }
    private void waitFor(Step step,String name){
        steps.set(steps.indexOf(step),new Step(Change.DECIDE,step.target(),step.text()+" 等待 "+name,null,null));
        connections.remove(step);
    }
    // The grid dilates a whole station when a cell needs space. Reserve the proposed
    // seats alongside existing seats, including custom boxes and manually moved ones.
    private void preview(List<Step> insertions,InterlockingProject desired){
        if(insertions.isEmpty()&&connections.isEmpty())return;
        // A receiver can itself publish a contact used further downstream. Recheck
        // the proposed batch without deferred operations until all reads resolve.
        InterlockingProject projected;
        boolean changed;
        do {
            projected=new InterlockingProject(source.available,source.edits.copy());
            for(var step:steps)if(step.operation()!=null&&step.type()!=Change.REMOVE)
                step.operation().accept(projected);
            projected.normalize();
            changed=false;
            for(var step:List.copyOf(steps)){
                String issue=missing(projected,step);
                if(issue==null)continue;
                waitFor(step,issue);
                changed=true;
            }
        }while(changed);
        if(insertions.isEmpty())return;
        previewProject=projected;
        for(var sheet:desired.sheets){
            var area=sheet.id().toString();
            if(insertions.stream().anyMatch(s->area.equals(desired.edits.generatedAreas.get(s.target()))))
                drawings.put(area,new StationArrangement(projected,area));
        }
    }
    private void cables(InterlockingProject desired,Set<DiagramData.Cable> seen){
        var wanted=desired.edits.diagram.cables();
        for(var old:source.edits.diagram.generatedCables()){
            String a=old.a().owner(),b=old.b().owner();
            if(skipped(a)||skipped(b))continue;
            var redundant=new LinkedHashSet<String>();
            for(var wire:seen)if(old.sameEnds(wire))redundant.addAll(wire.fields());
            redundant.retainAll(old.fields());
            for(var wire:wanted)if(old.sameEnds(wire))redundant.removeAll(wire.fields());
            if(redundant.isEmpty())continue;
            var patch=new DiagramData.Cable(old.a(),old.b(),old.circuit(),redundant);
            var label="拆线  "+source.name(a)+" ↔ "+source.name(b)+" · "+old.circuit()+" "+String.join("、",redundant);
            steps.add(new Step(Change.REMOVE,a,label,p->DiagramData.disconnect(p,patch),patch));
        }
        var retained=new LinkedHashSet<>(seen);
        for(var step:steps)if(step.type()==Change.REMOVE&&step.patch()!=null)
            retained.removeIf(c->c.sameEnds(step.patch()));
        var runs=new CableInsertion.Runs(source,retained,wanted);
        runs.choices(desired,ready).forEach((id,options)->{
            var step=propose(Change.DECIDE,id,"选择插入点  "+desired.name(id)+" · "+options.getFirst().cut().circuit(),null);
            choices.put(step,options);
        });
        for(var cable:wanted){
            String a=cable.a().owner(),b=cable.b().owner();
            if(runs.satisfied(cable)||seen.contains(cable)||!ready.contains(a)||!ready.contains(b))continue;
            var missing=new LinkedHashSet<>(cable.fields());
            for(var link:seen)if(cable.sameEnds(link))missing.removeAll(link.fields());
            if(missing.isEmpty())continue;
            var occupied=new LinkedHashSet<String>();
            for(var link:seen){
                if(link.circuit().equals(cable.circuit())&&(link.touches(cable.a())||link.touches(cable.b())))
                    occupied.addAll(link.fields());
            }
            String text=desired.name(a)+" ↔ "+desired.name(b)+" · "+cable.circuit();
            if(missing.removeAll(occupied))question(a,"核对已占用端子  "+text);
            if(!missing.isEmpty()){
                var patch=new DiagramData.Cable(cable.a(),cable.b(),cable.circuit(),missing);
                String label=missing.size()==cable.fields().size()?text:text+" "+String.join("、",missing);
                steps.add(new Step(Change.CONNECT,a,label,p->p.edits.diagram.accept(patch),patch));
            }
        }
    }

    // Record the last accepted intent, not a blanket "manual" flag. Deleting a wire
    // still allows a suggestion to restore it. Edited logic is never silently replaced.
    private static String mark(InterlockingProject.Edits data,String key){
        var graph=data.graphs.get(key);
        return InterlockingPlan.key(CombinationTemplate.JSON.toJson(signature(graph))+"|"
                +new TreeMap<>(graph.leads)+"|"+data.definitions.get(key)+"|"
                +data.directionOutlets.get(key)+"|"+data.departureOutlets.get(key));
    }
    private boolean generated(String key){
        var original=source.edits;
        String accepted=original.diagram.graphOrigins().get(key);
        return accepted!=null&&accepted.equals(mark(original,key));
    }
    private void wiring(InterlockingProject desired){
        var goal=desired.edits;
        var original=source.edits;
        for(var e:goal.graphs.entrySet()){
            var key=e.getKey();
            var page=Page.parse(key);
            if(!ready.contains(page.owner()))continue;
            String label=desired.name(page.owner())+" · "+desired.portName(page.owner(),page.member());
            var old=original.graphs.get(key);
            if(old!=null){
                if(signature(old).equals(signature(e.getValue()))
                        && Objects.equals(goal.directionOutlets.get(key),original.directionOutlets.get(key))
                        && Objects.equals(goal.departureOutlets.get(key),original.departureOutlets.get(key)))continue;
                if(!generated(key)){question(page.owner(),"核对手编接线  "+label);continue;}
            }
            String missing=e.getValue().nodes.stream().filter(n->n.op==LogicGraph.Op.READ)
                    .map(n->n.target).filter(target->!ready.contains(target)).findFirst().orElse(null);
            if(missing!=null){
                // A replacement controller (e.g. DD instead of SDF) cannot take over
                // until the old one has gone. Offer to disconnect only its unchanged
                // generated readers, leaving their receiver definitions in place.
                if(old!=null && old.nodes.stream().anyMatch(n -> n.op==LogicGraph.Op.READ
                        && original.diagram.origins().containsKey(n.target)
                        && !goal.instances.containsKey(n.target) && !skipped(n.target))){
                    propose(Change.REMOVE,page.owner(),"断开旧接线  "+label+"，待接 "+desired.name(missing),p->{
                        p.edits.graphs.remove(key);
                        p.edits.diagram.graphOrigins().remove(key);
                        p.edits.directionOutlets.remove(key);
                        p.edits.departureOutlets.remove(key);
                    });
                    continue;
                }
                question(page.owner(),label+" 等待 "+desired.name(missing));
                continue;
            }
            var step=propose(Change.CONNECT,page.owner(),(old==null?"接入  ":"更新接线  ")+label,p->{
                var out=p.edits;
                if(goal.definitions.containsKey(key))out.definitions.put(key,goal.definitions.get(key));
                out.directionOutlets.remove(key);
                out.departureOutlets.remove(key);
                if(goal.directionOutlets.containsKey(key))out.directionOutlets.put(key,goal.directionOutlets.get(key));
                if(goal.departureOutlets.containsKey(key))out.departureOutlets.put(key,goal.departureOutlets.get(key));
                out.graphs.put(key,e.getValue().copy());
                out.diagram.graphOrigins().put(key,mark(out,key));
            });
            connections.put(step,page);
        }
        for(var key:original.diagram.graphOrigins().keySet()){
            if(goal.graphs.containsKey(key)||!original.graphs.containsKey(key))continue;
            var page=Page.parse(key);
            if(skipped(page.owner()))continue;
            String label=source.name(page.owner())+" · "+source.portName(page.owner(),page.member());
            if(!generated(key)||original.definitions.containsKey(key)&&!source.references(page.owner(),page.member()).isEmpty()){
                question(page.owner(),"原接线仍被引用或已编辑  "+label);continue;
            }
            propose(Change.REMOVE,page.owner(),"拆除接线  "+label,p->{
                var out=p.edits;
                out.graphs.remove(key);
                out.definitions.remove(key);
                out.directionOutlets.remove(key);
                out.departureOutlets.remove(key);
                out.diagram.graphOrigins().remove(key);
            });
        }
        goal.externalBindings.forEach((key,binding)->{
            var page=Page.parse(key);
            var owner=page.owner();
            var old=original.externalBindings.get(key);
            if(!ready.contains(owner)||binding.equals(old))return;
            String label=desired.name(owner)+" · "+desired.portName(owner,page.member());
            if(!binding.publish()&&original.graphs.containsKey(key)){
                question(owner,"接入外线会替换已有输入  "+label);return;
            }
            if(old!=null&&!TerminalPorts.generated(original,key,old)){
                question(owner,"核对外线  "+label);return;
            }
            var step=propose(Change.CONNECT,owner,(old==null?"外线  ":"改接本站端子  ")+label,
                    p->TerminalPorts.connectGenerated(p.edits,key,binding));
            connections.put(step,page);
        });
        original.externalBindings.forEach((key,old)->{
            var page=Page.parse(key);
            if(goal.externalBindings.containsKey(key)||skipped(page.owner()))return;
            String label=source.name(page.owner())+" · "+source.portName(page.owner(),page.member());
            if(!TerminalPorts.generated(original,key,old)){
                question(page.owner(),"核对原外线  "+label);return;
            }
            propose(Change.REMOVE,page.owner(),"拆除外线  "+label,p->{
                p.edits.externalBindings.remove(key);
                p.edits.diagram.externalOrigins().remove(key);
            });
        });
    }
}
