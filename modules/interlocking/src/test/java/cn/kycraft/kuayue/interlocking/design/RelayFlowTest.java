package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class RelayFlowTest {
    private CombinationTemplate template(String name) throws Exception {
        var path=Path.of("src/main/resources/data/kuayue/interlocking/templates/standard",name+".json");
        try(var reader=Files.newBufferedReader(path)){
            var t=TemplateLibrary.readTemplate(reader);
            SharedReads.combine(t);
            RelayRows.arrange(t.board);
            return t;
        }
    }

    @Test void readsAndGatesBelongToTheirElectricalRowsEvenOnReversedTurnouts() throws Exception {
        for(var kind:List.of("dd","sdz1","sdz2")){
            var t=template(kind);
            var c=t.board.circuits.get("十五线");
            var ids=c.logic.nodes.stream().map(n->n.id).toList();
            var points=Set.copyOf(c.points.keySet());
            var feeds=List.copyOf(c.feeds);
            for(boolean reverse:List.of(false,true)){
                if(reverse)Station6502.reverseSelection(t);
                assertEquals(ids,c.logic.nodes.stream().map(n->n.id).toList());
                assertEquals(points,c.points.keySet());
                assertEquals(feeds,c.feeds);
                var terminals=new TerminalJunctions(t.board,c);
                var rows=new RelayRows(c,terminals);
                var flow=new RelayFlow(c,terminals,"station","十五线");
                var top=new SignalColumns(c.logic,rows.groups,id->"n"+id,flow.inline);
                assertEquals(2,flow.gates.size());
                assertEquals(feeds.size()*2,flow.taps.size());
                assertTrue(top.columns.stream().flatMap(List::stream).noneMatch(flow.inline::contains));
                assertTrue(Collections.disjoint(top.levels.keySet(),flow.inline));
                for(var n:c.logic.nodes)if(n.op==Op.NOT)assertTrue(top.levels.containsKey(n.id));
                for(var f:feeds){
                    var gate=flow.gates.get(f.source());
                    assertTrue(gate.fromRight());
                    assertEquals(Op.OR,c.logic.get(f.source()).op);
                    var line=c.wires.stream().filter(w->f.point().equals(w.b())).findFirst().orElseThrow();
                    var field=line.a().substring(2);
                    assertEquals(reverse?1:0,Integer.parseInt(field)%2);
                    assertEquals(Set.of("B:"+field,"C:"+field),Set.copyOf(gate.points()));
                    assertEquals(rows.rows.get(line.a()),c.points.get(f.point()).y());
                    assertEquals(List.of(f.point()),flow.destinations.get(f.source()));
                    for(int index=0;index<8;index++){
                        boolean b=(index&1)!=0,cc=(index&2)!=0,fcj=(index&4)!=0;
                        var result=c.logic.evalNode(gate.id(),(n,port)->Value.of(
                                port.equals("@FCJContact")?fcj:port.endsWith("B:"+field)?b:port.endsWith("C:"+field)&&cc),
                                new HashMap<>());
                        assertEquals(Value.of(cc||b&&(kind.equals("dd")||!fcj)),result,kind+" "+field);
                    }
                }
            }
        }
    }

    @Test void autoDirectionFollowsConnectionsButManualOverrideSurvivesCopyAndReload(){
        var graph=new LogicGraph();
        var a=graph.add(Op.TRUE,"","",0,0);
        var b=graph.add(Op.FALSE,"","",0,0);
        var gate=graph.add(Op.OR,"","",0,0);
        var dest=graph.add(Op.NOT,"","",0,0);
        graph.wire(a.id,gate,0);graph.wire(b.id,gate,1);graph.wire(gate.id,dest,0);
        var forward=Map.of(a.id,0.,b.id,1.,gate.id,50.,dest.id,100.);
        var reverse=Map.of(a.id,100.,b.id,99.,gate.id,50.,dest.id,0.);
        assertEquals(1,new GateFacing(graph,forward).direction(gate,-1));
        assertEquals(-1,new GateFacing(graph,reverse).direction(gate,1));
        gate.facing=1;
        var loaded=AuthoringCodec.GraphData.from(graph.copy()).toModel();
        assertEquals(1,new GateFacing(loaded,reverse).direction(loaded.get(gate.id),-1));
        assertEquals(List.of(a.id,b.id),loaded.get(gate.id).sources);
        assertEquals(List.of(gate.id),loaded.get(dest.id).sources);
        loaded.get(gate.id).facing=0;
        assertEquals(-1,new GateFacing(loaded,reverse).direction(loaded.get(gate.id),1));
        loaded.wire(0,loaded.get(gate.id),0);loaded.wire(0,loaded.get(gate.id),1);
        assertEquals(-1,new GateFacing(loaded,reverse).direction(loaded.get(gate.id),1));
        loaded.wire(0,loaded.get(dest.id),0);
        assertEquals(1,new GateFacing(loaded,reverse).direction(loaded.get(gate.id),1));
    }

    @Test void aBackwardsLeadMustExitItsSocketBeforeGoingAroundTheGate(){
        var router=new OrthogonalWires();
        router.avoid(new Pt(50,50),12,7);
        var line=router.link(new Pt(62,50),new Pt(68,50),new Pt(0,50),new Pt(0,50),true,1);
        assertEquals(new Pt(68,50),line.points().get(1));
        assertTrue(line.distance(new Pt(50,50))>=9);
    }

    @Test void commonDigitalLeadBranchesAndCanBeTraced(){
        var links=new RelayLeads();
        links.add(1,new Pt(30,70));links.add(1,new Pt(30,105));
        links.add(2,new Pt(55,90));
        links.route(Map.of(1,new Pt(10,12),2,new Pt(50,12)),Map.of(1,new Pt(15,12),2,new Pt(55,12)),14);
        assertEquals(1,links.junctions.get(1).size());
        assertEquals(1,links.near(new Pt(15,50)));
        assertEquals(1,links.near(new Pt(30,68)));
        assertEquals(1,links.near(new Pt(30,102)));
        assertEquals(2,links.near(new Pt(55,50)));
        assertEquals(0,links.near(new Pt(40,50)));
    }

    @Test void independentFeedsMustNotShareTheLastStretchOfWire(){
        var leads=new RelayLeads();
        leads.avoid(new OrthogonalWires.Run(List.of(new Pt(0,88),new Pt(120,88))));
        leads.add(1,new Pt(10,100));leads.add(2,new Pt(40,100));
        leads.add(3,new Pt(10,120));leads.add(3,new Pt(40,120));
        var positions=Map.of(1,new Pt(80,0),2,new Pt(95,0),3,new Pt(105,0));
        leads.route(positions,positions,20);
        var a=leads.paths.stream().filter(p->p.id()==1).map(p->p.run().points())
                .filter(pts->pts.getFirst().x()!=pts.getLast().x()).findFirst().orElseThrow();
        var b=leads.paths.stream().filter(p->p.id()==2).map(p->p.run().points())
                .filter(pts->pts.getFirst().x()!=pts.getLast().x()).findFirst().orElseThrow();
        assertNotEquals(a.getFirst().y(),b.getFirst().y());
        assertEquals(1,leads.near(new Pt(60,a.getFirst().y())));
        assertEquals(2,leads.near(new Pt(60,b.getFirst().y())));
        assertEquals(List.of(new Pt(40,113)),leads.junctions.get(3));
    }

    @Test void repeatedTurnoutSignalReadsDoNotHideOtherOutputsOfTheSameNode(){
        var b=new CircuitBoard();
        b.terminal("A","A",false);b.terminal("B","B",true);
        var c=b.add("test",List.of("1"));
        var g=c.logic;
        var source=g.add(Op.READ,CombinationTemplate.SELF,"@DCJ",0,0);
        int local=g.addState(source,CircuitBoard.tap("test","B:1"));
        int external=g.addState(source,CircuitBoard.tap("other","B:1"));
        var flow=new RelayFlow(c,new TerminalJunctions(b,c),"station","test");
        var top=new SignalColumns(g,List.of(),id->"n"+id,flow.inline);
        assertEquals(Map.of(local,"B:1"),flow.taps);
        assertEquals(List.of(source.id,external),top.columns.stream().flatMap(List::stream).toList());
    }

    @Test void avoidingTheControlDropLeavesRoomForBothGateSockets(){
        var drops=List.of(new Pt(429,0),new Pt(463,0),new Pt(512,0));
        var occupied=List.of(new RelayFlow.Interval(368-50,368+50));
        double x=RelayFlow.place(448,16,80,750,occupied,drops);
        assertTrue(x>=418);
        assertTrue(drops.stream().noneMatch(p->Math.abs(p.x()-x)<20));
    }
}
