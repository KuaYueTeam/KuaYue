package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout.XY;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import java.util.*;
import org.junit.jupiter.api.*;

class PanelLayoutTest {
    private static InterlockingProject base;
    private static String area;
    private static String ca, dd, seven;

    @BeforeAll static void generate() throws Exception {
        var sheet=qinghe("清河",0,"");
        area=sheet.id().toString();
        var source=configured(List.of(sheet),List.of(sheet.id()));
        new StationDiff(source).apply();
        base=Station6502.generate(source,Station6502Test.standardPacks()).project();
        ca=id("5 CA");dd=id("DD 5");seven=id("DD 7");
    }

    private static String id(String name) {
        return base.objects.keySet().stream().filter(id->name.equals(base.name(id))).findFirst().orElseThrow();
    }
    private static InterlockingProject reopen(InterlockingProject p) {
        return DesignFiles.decode(DesignFiles.encodeProject(p));
    }
    private static PanelLayout layout(InterlockingProject p) {return p.edits.diagram.desks().get(area);}
    private static PanelRegions view(InterlockingProject p) {return new PanelRegions(p,area,Set.of(),Set.of());}
    private static Set<Page> loads(InterlockingProject p,Page from) {
        var pages=new HashSet<Page>();
        for(var link:new CircuitSignals(p).links)if(from.equals(link.from()))pages.add(link.to());
        return pages;
    }
    @Test void aDisconnectedControlKeepsBothPositionsAndCanFeedSeveralCombinations() {
        var p=reopen(base);
        var press=new Page(ca,"按下");
        var five=new Page(dd,"#CA");
        var other=new Page(seven,"#CA");
        var before=view(p).cards.get(ca).at();
        var panel=p.edits.panels.get(area).copy();
        assertEquals(Set.of(five),loads(p,press));
        var lead=new CircuitSignals(p).links.stream().filter(l->l.from().equals(press)).findFirst().orElseThrow();
        InputCircuit.disconnect(p,lead);
        p=reopen(p);
        assertTrue(loads(p,press).isEmpty());
        assertEquals(before,view(p).cards.get(ca).at());
        assertEquals(panel,p.edits.panels.get(area));
        InputCircuit.connect(p,press,other);
        p=reopen(p);
        assertEquals(Set.of(other),loads(p,press));
        assertEquals(Set.of(other),loads(p,new Page(id("7 CA"),"按下")));
        InputCircuit.connect(p,press,five);
        p=reopen(p);
        assertEquals(Set.of(five,other),loads(p,press));
        assertEquals(before,view(p).cards.get(ca).at());
        assertEquals(panel,p.edits.panels.get(area));
        assertEquals(layout(base),layout(p));
        assertEquals(1,layout(p).units().values().stream().filter(u->u.parts().contains(ca)).count());
    }

    @Test void physicalBrushAndDrawingAreIndependent() {
        var p=reopen(base);
        var station=new StationArrangement(p,area);
        var control=layout(p).units().get(layout(p).owner(ca));
        assertEquals("5 操纵",control.title());
        assertEquals(Set.of(ca,id("5 定表"),id("5 反表"),id("5 单锁")),Set.copyOf(control.parts()));
        var main=p.edits.panels.get(area);
        var target=new Td5Layout(area,25,12,new LinkedHashMap<>(),new ArrayList<>(),new ArrayList<>(),
                new ArrayList<>(),new ArrayList<>(),new ArrayList<>());
        String aux=CircuitBoard.key();
        p.edits.panels.put(aux,target);
        p.edits.diagram.panelTitles().put(aux,"人解盘");
        p.normalize();
        var brush=PanelBrush.turnout();
        var parts=brush.stamp(p,aux,new XY(3,4));
        String button=parts.iterator().next();
        p.normalize();
        var data=p.edits.diagram.desks().get(aux);
        var rendered=view(p);
        assertEquals(2,rendered.desks.size());
        assertEquals(4,data.columns());
        assertTrue(rendered.desks.get("desk/"+aux).bottom()<rendered.desks.get("desk/"+area).top());
        assertTrue(rendered.cards.get(button).at().y()>rendered.cards.get(parts.stream()
                .filter(k->target.elements().get(k).name().equals("定表")).findFirst().orElseThrow()).at().y());
        assertEquals(4,data.units().get(data.owner(button)).parts().size());
        assertEquals(1,parts.stream().filter(k->target.elements().get(k).maintained()).count());
        var at=rendered.cards.get(button).at();
        var label=target.labels().getFirst();
        PanelBrush.move(p,aux,parts,1,2);
        assertEquals(PanelBrush.shift(label.pos(),1,2),target.labels().getFirst().pos());
        assertEquals(at,view(p).cards.get(button).at());
        var snapshot=target.copy();
        p.edits.diagram.desks().put(aux,data.translated(317,-234).move(data.owner(button),1,0));
        p=reopen(p);
        assertEquals(at.add(317+PanelLayout.STEP,-234),view(p).cards.get(button).at());
        assertEquals(snapshot,p.edits.panels.get(aux));
        assertEquals(main,p.edits.panels.get(area));
        assertEquals(station.positions,new StationArrangement(p,area).positions);
        assertEquals(station.rails,new StationArrangement(p,area).rails);
        var current=p.edits.diagram.desks().get(aux);
        var copy=PanelBrush.sample(snapshot,parts,new XY(4,6),current,"副本");
        var fresh=copy.stamp(p,aux,new XY(11,6));
        assertTrue(Collections.disjoint(parts,fresh));
        assertEquals(parts.size(),fresh.size());
        PanelBrush.erase(p,aux,parts);
        p=reopen(p);
        assertEquals(fresh,p.edits.panels.get(aux).elements().keySet());
        assertEquals(1,p.edits.panels.get(aux).labels().size());
        assertEquals(List.of(0),p.edits.diagram.desks().get(aux).lettering().get(fresh.iterator().next()));
    }
    @Test void panelReferencesAreAttributesFromEitherEndAndTraceIndividually(){
        var p=reopen(base);
        var input=new Page(dd,"#CA");
        var press=new Page(ca,"按下");
        var lamp=new Page(id("5 定表"),"点亮");
        var driver=new Page(seven,"@showR");
        assertTrue(CircuitAttributes.receiver(p,input));
        assertTrue(CircuitAttributes.receiver(p,lamp));
        assertTrue(CircuitAttributes.attribute(p,lamp));
        for(var page:List.of(lamp,input)){
            var graph=p.graph(page);
            assertEquals(LogicGraph.Lead.ATTRIBUTE,CircuitAttributes.lead(p,page,graph,graph.output().sources.getFirst()));
        }
        assertFalse(CircuitAttributes.receiver(p,press));
        var before=new CircuitSignals(p);
        var panelIds=p.panelElements.keySet();
        assertTrue(before.visible(null,false,List.of()).stream().noneMatch(l->
                panelIds.contains(l.from().owner())||panelIds.contains(l.to().owner())));
        assertTrue(before.visible(null,false,List.of(ca)).stream().anyMatch(l->l.from().equals(press)&&l.to().equals(input)));
        assertEquals(press,CircuitAttributes.value(p,input).source());
        CircuitAttributes.set(p,lamp,driver,false);
        CircuitAttributes.set(p,input,new Page(id("7 CA"),"按下"),false);
        p=reopen(p);
        assertEquals(driver,CircuitAttributes.value(p,lamp).source());
        assertEquals(id("7 CA"),CircuitAttributes.value(p,input).source().owner());
        var wiring=new CircuitSignals(p);
        var visible=wiring.visible(null,false,List.of());
        assertFalse(visible.stream().anyMatch(l->l.to().equals(input)||l.to().equals(lamp)));
        var focused=wiring.visible(lamp,false,List.of());
        assertTrue(focused.stream().anyMatch(l->l.from().equals(driver)&&l.to().equals(lamp)));
        assertFalse(focused.stream().anyMatch(l->l.to().equals(input)));
        assertTrue(wiring.visible(input,false,List.of()).stream().anyMatch(l->l.to().equals(input)&&l.from().owner().equals(id("7 CA"))));
        assertFalse(wiring.links.stream().anyMatch(l->l.from().equals(press)));
        var project=p;
        assertThrows(IllegalArgumentException.class,()->CircuitAttributes.set(project,press,driver,false));
        var alarm=new Page(id("5 单锁"),"点亮");
        assertEquals(CircuitAttributes.Form.GRAPH,CircuitAttributes.value(project,alarm).form());
        assertThrows(IllegalArgumentException.class,()->CircuitAttributes.set(project,alarm,driver,false));
        assertTrue(p.panelElements.keySet().stream().flatMap(k->project.fields(k).stream()).noneMatch(InterlockingProject.Member::state));
        assertEquals(2,p.edits.definitions.values().stream().filter(m->m.id().equals("DSJ")).count());
        p.edits.definitions.forEach((key,m)->{
            if(!m.id().equals("DSJ"))return;
            var page=Page.parse(key);
            assertEquals("F",project.combinations.templateCode(page.owner()));
            assertEquals(60,project.graph(page).output().setDelayTicks);
        });
    }

    @Test void unplugOneBranchWithoutAffectingTheOriginalRead(){
        var p=reopen(base);
        var target=new Page(seven,"#CA");
        var first=new Page(id("7 CA"),"按下");
        var extra=new Page(ca,"按下");
        InputCircuit.connect(p,extra,target);
        p=reopen(p);
        assertEquals(CircuitAttributes.Form.GRAPH,CircuitAttributes.value(p,target).form());
        var wiring=new CircuitSignals(p);
        var visible=wiring.visible(null,false,List.of());
        var wire=visible.stream().filter(l->l.from().equals(extra)&&l.to().equals(target)).findFirst().orElseThrow();
        assertFalse(visible.stream().anyMatch(l->l.from().equals(first)&&l.to().equals(target)));
        assertEquals(2,wiring.visible(target,false,List.of()).stream().filter(l->l.to().equals(target)).count());
        InputCircuit.disconnect(p,wire);
        p=reopen(p);
        assertEquals(first,CircuitAttributes.value(p,target).source());
        assertEquals(Set.of(new Page(dd,"#CA")),loads(p,extra));
        assertEquals(Set.of(target),loads(p,first));
        assertFalse(new CircuitSignals(p).visible(null,false,List.of()).stream().anyMatch(l->l.to().equals(target)));
    }

    @Test void tracingAnIndicatorLeavesItsPickTargetsInPlace(){
        var p=reopen(base);
        var lamp=id("5 定表");
        var light=new Page(lamp,"点亮");
        var wiring=new CircuitSignals(p);
        var regions=view(p);
        var card=regions.cards.get(lamp);
        var boxes=Map.of(lamp,card.box(p,lamp),dd,new DigitalLeads.Box(card.at().add(0,400),53,24,24,true));
        var guide=new RailGuide(Map.of(),p.plan,Map.of());
        var idle=new DigitalLeads(Set.of(),boxes,regions::representative,guide,wiring.links);
        var active=new DigitalLeads(wiring.visible(light,false,List.of()),boxes,regions::representative,guide,wiring.links);
        assertEquals(idle.contacts,active.contacts);
        var path=active.paths.stream().filter(r->r.pair().to().equals(lamp)).findFirst().orElseThrow();
        assertTrue(path.reads(light));
        assertFalse(path.reads(new Page(dd,"#CA")));
        assertEquals(idle.contacts.get(new DigitalLeads.Contact(light,false)),path.end());
        assertEquals(DigitalLeads.Side.BOTTOM,idle.side(lamp,false));
    }

    @Test void samplingAndUndoKeepTheActualIndicatorSource(){
        var p=reopen(base);
        var lamp=new Page(id("5 定表"),"点亮");
        var original=new Page(dd,"@showD");
        var sampled=new Page(id("5 单锁"),"按下");
        var before=DesignFiles.encodeProject(p);
        assertEquals(original,CircuitAttributes.value(p,lamp).source());
        CircuitAttributes.set(p,lamp,sampled,false);
        var after=reopen(p);
        assertEquals(sampled,CircuitAttributes.value(after,lamp).source());
        assertFalse(loads(after,original).contains(lamp));
        assertTrue(loads(after,sampled).contains(lamp));
        var restored=DesignFiles.decode(before);
        assertEquals(original,CircuitAttributes.value(restored,lamp).source());
        assertTrue(loads(restored,original).contains(lamp));
        assertFalse(loads(restored,sampled).contains(lamp));
    }

    @Test void draggingACornerTranslatesAllPhysicalCoordinatesWithoutRewiring(){
        var p=reopen(base);
        var b=p.edits.panels.get(area);
        var old=layout(p);
        var card=view(p).cards.get(ca);
        var start=new Pt(-15,-15);
        var edge=PanelBounds.hit(b,start,.8);
        assertEquals(new PanelBounds.Edge(-1,-1),edge);
        var box=PanelBounds.occupied(b).drag(b,edge,start,start.add(-3*Td5Layout.WIDTH,-2*Td5Layout.HEIGHT));
        assertEquals(new PanelBounds(-3,-2,b.columns(),b.rows()),box);
        box.commit(p,area,b);
        p=reopen(p);
        var changed=p.edits.panels.get(area);
        assertEquals(b.columns()+3,changed.columns());
        assertEquals(b.rows()+2,changed.rows());
        assertEquals(old.units(),layout(p).units());
        assertEquals(old.lettering(),layout(p).lettering());
        assertEquals(card.at(),view(p).cards.get(ca).at());
        assertEquals(new CircuitBoard.Point(3,2),layout(p).drawingOffset());
        assertEquals(Set.of(new Page(dd,"#CA")),loads(p,new Page(ca,"按下")));
        assertFalse(b.junctions().isEmpty());
        assertFalse(b.strips().isEmpty());
        for(int i=0;i<b.junctions().size();i++){
            var from=b.junctions().get(i);
            var to=changed.junctions().get(i);
            assertEquals(box.shift(from.pos()),to.pos());
            assertEquals(from.arcs().stream().map(box::shift).toList(),to.arcs());
            from.exitTips().forEach((key,at)->assertEquals(box.shift(at),to.exitTips().get(key)));
        }
        for(int i=0;i<b.cuts().size();i++)assertEquals(box.shift(b.cuts().get(i).pos()),changed.cuts().get(i).pos());
        for(int i=0;i<b.labels().size();i++)assertEquals(box.shift(b.labels().get(i).pos()),changed.labels().get(i).pos());
        for(int i=0;i<b.fixtures().size();i++)assertEquals(box.shift(b.fixtures().get(i).pos()),changed.fixtures().get(i).pos());
        for(int i=0;i<b.strips().size();i++)assertEquals(box.shift(b.strips().get(i).path()),changed.strips().get(i).path());
        assertTrue(p.check().isEmpty());
        var back=PanelBounds.occupied(changed).drag(changed,edge,start,start.add(126,64));
        back.commit(p,area,changed);
        assertEquals(old,layout(reopen(p)));
    }

    @Test void blankPanelRimsSnapToWholeCellsAndStopAtContent(){
        var b=new Td5Layout(area,17,9,new LinkedHashMap<>(),new ArrayList<>(),new ArrayList<>(),
                new ArrayList<>(),new ArrayList<>(),new ArrayList<>());
        var origin=new Pt(0,0);
        var corner=new Pt(17*42+10,9*32+10);
        assertNull(PanelBounds.hit(b,new Pt(11,11),1));
        assertNull(PanelBounds.hit(b,new Pt(-50,-50),1));
        assertEquals(new PanelBounds.Edge(0,-1),PanelBounds.hit(b,new Pt(45,-8),1));
        var edge=PanelBounds.hit(b,corner,1);
        assertEquals(edge,PanelBounds.hit(b,new Pt(17*42+23,9*32+21),.46));
        assertEquals(edge,PanelBounds.hit(b,new Pt(17*42-2,9*32-2),.15));
        assertEquals(new PanelBounds.Edge(1,0),PanelBounds.hit(b,new Pt(17*42-2,9*16),.15));
        var empty=PanelBounds.occupied(b);
        assertEquals(new PanelBounds(0,0,1,1),empty.drag(b,edge,corner,origin));
        assertEquals(new PanelBounds(0,0,19,10),empty.drag(b,edge,corner,corner.add(79,28)));
        PanelBrush.turnout().stamp(b,new XY(8,4));
        var occupied=PanelBounds.occupied(b);
        assertEquals(new PanelBounds(0,0,9,6),occupied.drag(b,edge,corner,origin));
        assertEquals(new PanelBounds(7,2,17,9),occupied.drag(b,new PanelBounds.Edge(-1,-1),origin,corner));
        assertEquals(new PanelBounds(0,0,9,9),occupied.drag(b,new PanelBounds.Edge(1,0),corner,origin));
    }

    @Test void restoringAButtonUsesTheShiftedOriginAndKeepsItsLetterAndGroup() throws Exception {
        var p=reopen(base);
        var b=p.edits.panels.get(area);
        var shift=new PanelBounds(-6,-3,b.columns(),b.rows());
        var button=b.fixtures().stream().filter(f->ca.equals(f.element())).findFirst().orElseThrow();
        var label=b.labels().get(layout(p).lettering().get(ca).getFirst());
        var owner=layout(p).owner(ca);
        var disconnected=new CircuitSignals(p).links.stream()
                .filter(l->l.from().equals(new Page(ca,"按下"))).findFirst().orElseThrow();
        InputCircuit.disconnect(p,disconnected);
        shift.commit(p,area,b);
        PanelBrush.erase(p,area,Set.of(ca));
        p=reopen(p);
        var proposal=new DesignProposal(p);
        proposal.panel(area,Station6502Test.standardPacks());
        var restore=proposal.steps.stream().filter(s->s.target().equals(ca)).findFirst().orElseThrow();
        p=reopen(proposal.apply(p,List.of(restore)));
        var panel=p.edits.panels.get(area);
        assertEquals(owner,layout(p).owner(ca));
        assertEquals(shift.shift(button.pos()),panel.fixtures().stream().filter(f->ca.equals(f.element())).findFirst().orElseThrow().pos());
        var replacement=panel.labels().get(layout(p).lettering().get(ca).getFirst());
        assertEquals(shift.shift(label.pos()),replacement.pos());
        assertEquals(label.text(),replacement.text());
        assertTrue(loads(p,new Page(ca,"按下")).isEmpty());
    }

    @Test void collapseAndDissolveKeepTheSameElectricalEnds(){
        var p=reopen(base);
        var group=layout(p).owner(ca);
        var opened=view(p);
        var closed=new PanelRegions(p,area,Set.of(area),Set.of());
        var folded=new PanelRegions(p,area,Set.of(),Set.of(group));
        assertEquals(opened.cards.get(group).at(),folded.cards.get(group).at());
        assertEquals(opened.desks.get("desk/"+area).corner(),closed.desks.get("desk/"+area).corner());
        for(var entry:folded.cards.entrySet())
            assertEquals(opened.cards.get(entry.getKey()).at(),entry.getValue().at());
        assertEquals(ca,opened.representative(ca));
        assertEquals(group,folded.representative(ca));
        assertEquals(group,closed.representative(ca));
        assertEquals(ca,opened.hit(opened.cards.get(ca).at()));
        assertEquals(group,closed.hit(closed.cards.get(group).at()));
        var source=new Page(ca,"按下");
        var target=new Page(dd,"#CA");
        var signal=new CircuitSignals(p).links.stream().filter(l->l.from().equals(source)&&l.to().equals(target)).findFirst().orElseThrow();
        for(var visible:List.of(opened,closed,folded)){
            var name=visible.representative(ca);
            var card=visible.cards.get(name);
            var boxes=Map.of(name,card.box(p,name),dd,new DigitalLeads.Box(new Pt(0,140),53,24,24,true));
            var leads=new DigitalLeads(Set.of(signal),boxes,visible::representative,new RailGuide(Map.of(),p.plan,Map.of()));
            assertEquals(List.of(signal),leads.paths.getFirst().links());
            assertEquals(name,leads.paths.getFirst().pair().from());
            if(visible==opened){
                assertEquals(8,leads.contacts.size());
                assertEquals(leads.contacts.size(),new HashSet<>(leads.contacts.values()).size());
                leads.contacts.forEach((pin,at)->assertEquals(pin,leads.contact(at,4)));
                assertEquals(source,leads.contact(leads.paths.getFirst().start(),2).page());
            }
        }
        var parts=layout(p).units().get(group).parts();
        p.edits.diagram.desks().put(area,layout(p).dissolve(group));
        p=reopen(p);
        for(var part:parts)assertEquals(part,layout(p).owner(part));
        p.edits.diagram.desks().put(area,layout(p).group(parts,"本地操纵"));
        p=reopen(p);
        assertEquals("本地操纵",layout(p).units().get(layout(p).owner(ca)).title());
        assertEquals(Set.of(target),loads(p,source));
    }
}
