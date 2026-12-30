package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignProposal.Change.*;
import static cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.survey.*;
import java.util.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DesignProposalTest {
    private static List<CombinationTemplate.Pack> standards;
    private static InterlockingProject station, complete;
    private static String area;

    @BeforeAll static void setup() throws Exception {
        standards=Station6502Test.standardPacks();
        var paper=qinghe("清河",0,"");
        station=configured(List.of(paper),List.of(paper.id()));
        new StationDiff(station).apply();
        area=paper.id().toString();
        complete=batch(analyze(station));
    }

    private static InterlockingProject reopen(InterlockingProject p){
        return DesignFiles.workspace(DesignFiles.encodeProject(p));
    }

    private static DesignProposal analyze(InterlockingProject p){
        var plan=new DesignProposal(p);
        plan.circuits(standards);
        return plan;
    }

    private static InterlockingProject batch(DesignProposal plan){
        return plan.apply(plan.source,plan.steps.stream().filter(s->s.operation()!=null&&s.type()!=REMOVE).toList());
    }

    private static void clean(InterlockingProject p){
        assertEquals(List.of(),p.check());
        var field=DesignFiles.decode(DesignFiles.encodeProject(p));
        assertEquals(List.of(),analyze(field).steps.stream().map(DesignProposal.Step::text).toList());
    }

    @Test void oneCombinationThenBatchIncludesAllRolesAndRejectsPrematureConnections(){
        var plan=analyze(station);
        var link=plan.steps.stream().filter(s->s.text().contains("SDF 4 · 右端复示")).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class,()->plan.apply(station,List.of(link)));
        assertTrue(station.edits.graphs.isEmpty());
        var first=plan.steps.stream().filter(s->s.text().equals("插入  LXZ X")).findFirst().orElseThrow();
        var p=reopen(plan.apply(station,List.of(first)));
        var next=analyze(p);
        assertEquals(plan.drawings.get(area).positions,next.drawings.get(area).positions);
        assertEquals(plan.drawings.get(area).rails,next.drawings.get(area).rails);
        var done=batch(next);
        assertEquals(complete.edits.instances,done.edits.instances);
        assertEquals(complete.edits.graphs.keySet(),done.edits.graphs.keySet());
        clean(done);
    }

    @Test void handWrittenRedIsStillTheEffectiveOutputAfterBatch(){
        var p=reopen(station);
        var x=p.plan.signals.entrySet().stream().filter(e->e.getValue().number().equals("X")).findFirst().orElseThrow().getKey();
        var page=new Page(x,"output");
        var g=new LogicGraph();
        var yes=g.add(LogicGraph.Op.TRUE,"","",0,0);
        g.add(LogicGraph.Op.LAMP,x,"output",200,0).rule("","H",yes.id);
        p.edits.graphs.put(page.id(),g);
        var plan=analyze(reopen(p));
        assertTrue(plan.steps.stream().anyMatch(s->s.type()==DECIDE&&s.target().equals(x)));
        var done=reopen(batch(plan));
        assertFalse(done.combinations.controlled(page));
        var trial=new DesignTrial(done);
        AutomaticBlockTest.press(done,trial,"X");
        AutomaticBlockTest.press(done,trial,"S3");
        for(int i=0;i<155;i++)trial.advance(done,"",null);
        assertEquals(LogicGraph.Value.ON,trial.get(x,"H"));
        assertEquals(LogicGraph.Value.OFF,trial.get(x,"开放"));
    }

    @Test void localTemplateWithStandardIdCannotChangeGeneratedRelayContacts(){
        var p=reopen(station);
        var pack=standards.stream().filter(t->t.root().equals(
                cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key("bench/6502-v2/Q"))).findFirst().orElseThrow();
        var id=pack.root();
        var instance=p.combinations.create(pack,"");
        var c=p.edits.templates.get(id).board.circuits.get("十五线");
        var wire=c.wires.stream().filter(w->w.a().equals("A:07")).findFirst().orElseThrow();
        c.wires.remove(wire);
        c.contact(wire.a(),wire.b(),wire.control(),!wire.inverted());
        p.normalize();
        DesignOperations.removeGroup(p,instance);
        var done=batch(analyze(reopen(p)));
        assertTrue(done.edits.templates.containsKey(id));
        assertTrue(done.edits.instances.values().stream().noneMatch(i->id.equals(i.template())));
        assertEquals(complete.edits.instances.size(),done.edits.instances.size());
        clean(done);
    }

    @Test void deletingAFollowerOffersExplicitRemovalAndProtectsUserChanges(){
        var p=reopen(complete);
        var route=p.enabledRoutes.stream().filter(id->p.name(id).equals("接车 XF → S3")).findFirst().orElseThrow();
        var turn=p.plan.of(Kind.POINTS).stream().filter(id->p.name(id).equals("5号岔")).findFirst().orElseThrow();
        var followers=DesignOperations.RoutePoints.FOLLOWERS;
        DesignOperations.routePoints(p,route,turn,followers,true);
        p.normalize();
        var after=reopen(batch(analyze(p)));
        var key=after.edits.graphs.keySet().stream().filter(k->!p.edits.graphs.containsKey(k)).findFirst().orElseThrow();
        DesignOperations.routePoints(after,route,turn,followers,null);
        after.normalize();
        var remove=analyze(reopen(after));
        assertEquals(List.of(REMOVE),remove.steps.stream().map(DesignProposal.Step::type).toList());
        assertTrue(batch(remove).edits.graphs.containsKey(key));
        clean(remove.apply(remove.source,remove.steps));
        var graph=after.edits.graphs.get(key);
        graph.add(LogicGraph.Op.FALSE,"","",0,0);
        var review=analyze(reopen(after));
        assertEquals(List.of(DECIDE),review.steps.stream().map(DesignProposal.Step::type).toList());
        assertTrue(batch(review).edits.graphs.containsKey(key));
    }

    @Test void replacingATerminalRewiresOnlyThatStationEndAfterApproval(){
        var next=complete.available.getFirst().copy();
        CorridorFixtures.wire(next,"XF",null);
        var p=new InterlockingProject(List.of(next),complete.edits.copy());
        new StationDiff(p).apply();
        assertThrows(IllegalArgumentException.class,()->DesignFiles.decode(DesignFiles.encodeProject(p)));
        var plan=analyze(reopen(p));
        assertEquals(13,plan.steps.size());
        assertTrue(plan.steps.stream().allMatch(s->s.type()==CONNECT));
        assertEquals(complete.edits.externalBindings,plan.source.edits.externalBindings);
        var done=batch(plan);
        assertEquals(13,done.edits.externalBindings.entrySet().stream().filter(e->
                !e.getValue().equals(complete.edits.externalBindings.get(e.getKey()))).count());
        clean(done);
    }

    @Test void failingStationCannotHideRepairOrCauseRemovalInAnotherStation() throws Exception {
        var a=qinghe("甲站",0,"A_");
        var b=qinghe("乙站",300,"B_");
        var start=configured(List.of(a,b),List.of(a.id(),b.id()));
        new StationDiff(start).apply();
        var both=batch(analyze(start));
        var strand=both.edits.diagram.cables().stream()
                .filter(c->a.id().toString().equals(both.edits.generatedAreas.get(c.a().owner())))
                .findFirst().orElseThrow().only("01");
        DiagramData.disconnect(both,strand);
        var next=b.copy();
        CorridorFixtures.removeTerminal(next,"B_XF");
        var p=new InterlockingProject(List.of(a,next),both.edits.copy());
        new StationDiff(p).apply();
        var plan=analyze(p);
        assertEquals(2,plan.steps.size());
        assertTrue(plan.steps.stream().anyMatch(s->s.type()==DECIDE&&s.text().contains("B_XF")));
        assertTrue(plan.steps.stream().anyMatch(s->s.type()==CONNECT&&strand.equals(s.patch())));
        var again=analyze(reopen(batch(plan)));
        assertEquals(List.of(DECIDE),again.steps.stream().map(DesignProposal.Step::type).toList());
    }

    @Test void anExistingBlankDeskAlsoGetsTheJunctionsCutsAndLettering(){
        var p=reopen(station);
        var goal=complete.edits.panels.get(area);
        var blank=new Td5Layout(area,goal.columns(),goal.rows(),new LinkedHashMap<>(),new ArrayList<>(),
                new ArrayList<>(),new ArrayList<>(),new ArrayList<>(),new ArrayList<>());
        p.edits.panels.put(area,blank);
        p.edits.diagram.panelTitles().put(area,"主盘");
        p.normalize();
        var plan=new DesignProposal(p);
        plan.panel(area,standards);
        var desk=batch(plan);
        var actual=desk.edits.panels.get(area);
        assertEquals(goal.elements(),actual.elements());
        assertEquals(goal.cuts(),actual.cuts());
        assertEquals(goal.junctions(),actual.junctions());
        assertEquals(goal.labels().size(),actual.labels().size());
        assertTrue(actual.labels().containsAll(goal.labels()));
        clean(batch(analyze(desk)));
    }

    @Test void aReplacementButtonWiredByAttributeIsNotDuplicatedByBatch(){
        var p=reopen(complete);
        var old=p.panelElements.entrySet().stream().filter(e->e.getValue().name().equals("X LA")).findFirst().orElseThrow().getKey();
        var button=PanelBrush.single(Td5Layout.Role.BUTTON,Td5Layout.Hue.GREEN)
                .stamp(p,area,new Td5Layout.XY(.5,.5)).iterator().next();
        p.normalize();
        var input=p.references(old,null).getFirst().page();
        CircuitAttributes.set(p,input,new Page(button,"按下"),false);
        p.normalize();
        PanelBrush.erase(p,area,Set.of(old));
        var plan=analyze(reopen(p));
        assertTrue(plan.steps.stream().noneMatch(s->s.operation()!=null));
        var done=batch(plan);
        assertFalse(done.panelElements.containsKey(old));
        assertEquals(new Page(button,"按下"),CircuitAttributes.value(done,input).source());
        var desk=new DesignProposal(done);
        desk.panel(area,standards);
        assertTrue(desk.steps.stream().noneMatch(s->s.target().equals(old)));
    }

    @Test void occupiedCellDoesNotCreateAReaderOfAMissingButton(){
        var panel=new DesignProposal(station);
        panel.panel(area,standards);
        var p=batch(panel);
        var board=p.edits.panels.get(area);
        var button=board.fixtures().stream().filter(f->board.elements().get(f.element()).name().equals("X LA"))
                .findFirst().orElseThrow();
        PanelBrush.erase(p,area,Set.of(button.element()));
        PanelBrush.single(Td5Layout.Role.LAMP,Td5Layout.Hue.YELLOW).stamp(p,area,button.pos());
        var plan=analyze(reopen(p));
        assertTrue(plan.steps.stream().anyMatch(s->s.type()==DECIDE&&s.target().equals(button.element())));
        var done=batch(plan);
        assertTrue(done.references(button.element(),null).isEmpty());
        assertFalse(done.panelElements.containsKey(button.element()));
        assertEquals(List.of(),done.check());
    }

    @Test void cableRemovalOnlyOffersTheStandardFieldsStillPresent(){
        var p=reopen(complete);
        var wire=p.edits.diagram.cables().iterator().next();
        var another=p.edits.diagram.cables().stream().filter(c->!c.involves(wire.a().owner())
                &&!c.involves(wire.b().owner())).findFirst().orElseThrow();
        var obsolete=new DiagramData.Cable(wire.a(),another.b(),wire.circuit(),Set.of("01","02"));
        p.edits.diagram.accept(obsolete);
        DiagramData.disconnect(p,obsolete.only("02"));
        DiagramData.connect(p,obsolete.only("02"));
        var review=analyze(reopen(p));
        var step=review.steps.getFirst();
        assertEquals(REMOVE,step.type());
        assertEquals(obsolete.only("01"),step.patch());
        assertTrue(batch(review).edits.diagram.cables().contains(obsolete));
        var done=review.apply(review.source,List.of(step));
        assertTrue(done.edits.diagram.cables().contains(obsolete.only("02")));
        assertTrue(analyze(reopen(done)).steps.isEmpty());
    }
}
