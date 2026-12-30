package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest.*;
import static cn.kycraft.kuayue.interlocking.design.DiagramData.*;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import org.junit.jupiter.api.Test;
import java.util.*;

class WorkbenchTest {
    private InterlockingProject station() throws Exception {
        var a=qinghe("清河",0,"");
        var p=configured(List.of(a),List.of(a.id()));
        new StationDiff(p).apply();
        return p;
    }

    @Test void readerOffersLocalContactsFirstWithoutPublishingPrivateState() throws Exception {
        var p=station();
        var t=p.addGroup(Kind.COMBINATION,"T");
        var input=p.combinations.input(t,"P","按钮",false,false);
        var h=p.create(t,"H","上拍",true);
        var q=p.create(t,"Q","灯",true);
        p.change(h,"H","上拍",true);
        var other=p.addGroup(Kind.COMBINATION,"另一组");
        var foreign=p.create(other,"Q","灯",true);
        p.normalize();
        var reads=new CircuitContacts(p,t,false);
        var local=reads.local().stream().map(CircuitContacts.Contact::address).toList();
        assertTrue(local.containsAll(List.of(input,h,q)));
        var all=reads.all().stream().map(CircuitContacts.Contact::address).toList();
        assertEquals(local,all.subList(0,local.size()));
        assertTrue(all.contains(foreign));
        assertEquals(all.size(),new HashSet<>(all).size());
        assertFalse(new CircuitContacts(p,other,false).all().stream().anyMatch(c->c.address().equals(h)));
        assertTrue(reads.local().stream().anyMatch(c->c.title().contains("上拍")&&c.title().contains("H")));
    }

    @Test void directWiresRemainInputsAndCombineAtTheActualDestination() throws Exception {
        var p = station();
        String a = p.addGroup(Kind.COMBINATION, "甲"), b = p.addGroup(Kind.COMBINATION, "乙");
        var high = p.create(a, "on", "接通", false);
        var low = p.create(a, "off", "断开", false);
        for (var from : List.of(high, low)) {
            var g = new LogicGraph();
            var contact = g.add(from.equals(high) ? LogicGraph.Op.TRUE : LogicGraph.Op.FALSE, "", "", 0, 0);
            g.wire(contact.id, g.add(LogicGraph.Op.RESULT, from.owner(), from.member(), 220, 0), 0);
            p.edits.graphs.put(from.id(), g);
        }
        for (boolean all : List.of(true, false)) {
            var pin = p.combinations.input(b, all ? "both" : "either", all ? "串联" : "并联", all, false);
            InputCircuit.connect(p, high, pin);
            p.normalize();
            assertThrows(IllegalArgumentException.class, () -> InputCircuit.connect(p, high, pin));
            assertEquals(LogicGraph.Value.ON, new DesignTrial().current(p, pin));
            InputCircuit.connect(p, low, pin);
            p.normalize();
            var saved = DesignFiles.decode(DesignFiles.encodeProject(p));
            assertEquals(ObjectSchema.Access.INPUT, saved.schema(b).members().get(pin.member()).access());
            assertFalse(InputCircuit.outputs(saved, b).contains(pin.member()));
            assertEquals(LogicGraph.Value.of(!all), new DesignTrial().current(saved, pin));
            var leads = new CircuitSignals(saved).links.stream().filter(l -> l.to().equals(pin)).toList();
            assertEquals(2, leads.size());
            assertTrue(new CircuitSignals(saved).visible(null,false,List.of()).containsAll(leads));
            assertTrue(leads.stream().allMatch(l -> l.drawing().equals(pin)));
            assertTrue(saved.combinations.canEdit(pin));
        }
    }

    @Test void sameReaderKeepsSeparateWireAndAttributeAfterSaveAndDisconnect() throws Exception {
        var p = station();
        String a = p.addGroup(Kind.COMBINATION, "甲"), b = p.addGroup(Kind.COMBINATION, "乙");
        var ref = p.create(a, "ref", "引用", false);
        var wire = p.create(a, "wire", "直连", false);
        var second = p.create(a, "second", "另一根线", false);
        var pin = p.combinations.input(b, "input", "输入", false, false);
        CircuitAttributes.set(p, pin, ref, false);
        InputCircuit.connect(p, wire, pin);
        InputCircuit.connect(p, second, pin);
        p.normalize();
        var loaded = DesignFiles.decode(DesignFiles.encodeProject(p));
        var graph = loaded.graph(pin);
        assertEquals(1, graph.nodes.stream().filter(n->n.op==LogicGraph.Op.READ).count());
        var connections = new CircuitSignals(loaded);
        var visible = connections.visible(null,false,List.of()).stream().filter(l->pin.equals(l.to())).toList();
        assertEquals(List.of(wire,second),visible.stream().map(CircuitSignals.Link::from).toList());
        assertEquals(3,connections.visible(pin,false,List.of()).stream().filter(l->pin.equals(l.to())).count());
        var lead = visible.getFirst();
        assertEquals(wire.member(),graph.get(lead.node()).state(lead.node()));
        InputCircuit.disconnect(loaded,lead);
        InputCircuit.disconnect(loaded,visible.getLast());
        var single = DesignFiles.decode(DesignFiles.encodeProject(loaded));
        assertEquals(ref,CircuitAttributes.value(single,pin).source());
        assertFalse(new CircuitSignals(single).visible(null,false,List.of()).stream().anyMatch(l->l.to().equals(pin)));
    }

    @Test void stationHasNoChangeTool(){
        assertFalse(DraftTool.Sheet.STATION.tools.contains(DraftTool.CHANGES));
        assertTrue(DraftTool.Sheet.CIRCUIT.tools.contains(DraftTool.CHANGES));
        assertTrue(DraftTool.Sheet.PANEL.tools.contains(DraftTool.CHANGES));
    }

    @Test void typedCablesAndGroupsSurviveRepositionAndDisk() throws Exception {
        var p=station();
        String a=p.addGroup(Kind.COMBINATION,"甲"),b=p.addGroup(Kind.COMBINATION,"乙");
        var d=p.edits.diagram;
        d.attach(a,b);
        assertThrows(IllegalArgumentException.class,()->d.attach(b,a));
        for(String id:List.of(a,b)){
            var board=new CircuitBoard();
            board.terminal("left","A",false);board.terminal("right","B",true);
            board.add("T",List.of("1"));
            p.edits.boards.put(id,board);
            d.explicit().add(id);
        }
        p.normalize();
        var c=new Cable(new Socket(a,"right"),new Socket(b,"left"),"T",Set.of("1"));
        connect(p,c);connect(p,new Cable(c.b(),c.a(),c.circuit(),c.fields()));
        assertEquals(1,connections(p).size());
        d.positions().put(a,new CircuitBoard.Point(-300,200));
        var loaded=DesignFiles.decode(DesignFiles.encodeProject(p));
        assertEquals(d,loaded.edits.diagram);
        assertEquals(Set.of(c),connections(loaded));
        assertEquals(Set.of(),loaded.bus.issues);
        loaded.edits.diagram.cables().remove(c);
        loaded.normalize();
        assertTrue(connections(loaded).isEmpty());
    }

    private boolean joined(InterlockingProject project,Cable cable,String field){
        var a=cable.a();var b=cable.b();
        var start=new InterlockingProject.Page(a.owner(),CircuitBoard.tap(cable.circuit(),CircuitBoard.pin(a.terminal(),field)));
        var end=new InterlockingProject.Page(b.owner(),CircuitBoard.tap(cable.circuit(),CircuitBoard.pin(b.terminal(),field)));
        return project.bus.network.topology().edges().get(start).stream().anyMatch(path->path.to().equals(end));
    }

    @Test void crossoverWiresRemainParallelAndSelectableThroughBends(){
        var line=List.of(new Pt(0,0),new Pt(100,100),new Pt(130,130),new Pt(300,130));
        var cut=RailGuide.section(line,.1,.9);
        assertEquals(3,cut.size());
        assertEquals(cut.reversed(),RailGuide.section(line,.9,.1));
        var outside=RailGuide.offset(cut,12);
        var inside=RailGuide.offset(cut,-12);
        assertEquals(3,outside.size());
        for(int i=1;i<cut.size();i++){
            var a=cut.get(i-1);var b=cut.get(i);
            for(var path:List.of(outside,inside)){
                for(var point:List.of(path.get(i-1),path.get(i))){
                    var cross=(point.y()-a.y())*(b.x()-a.x())-(point.x()-a.x())*(b.y()-a.y());
                    assertEquals(path==outside?12:-12,cross/a.dist(b),.00001);
                }
            }
        }
    }

    @Test void commonLegsCanBeSeparatedAndRejoinedWithoutBypassingAContact(){
        var board=new CircuitBoard();
        for(String id:List.of("A","B","C"))board.terminal(id,id,!id.equals("A"));
        var c=board.add("试验",List.of("贯通","分支"));
        var taps=new TerminalJunctions(board,c);
        assertEquals(4,taps.joints.size());
        assertEquals(taps.point("B:贯通"),taps.point("C:贯通"));
        assertNotEquals(taps.point("A:贯通"),taps.point("C:贯通"));
        assertEquals(2,taps.visible.size());
        var lead=taps.visible.getFirst();
        taps.prepare(c,lead);c.wires.remove(lead);
        var split=new TerminalJunctions(board,c);
        assertEquals(split.point("B:贯通"),split.point("C:贯通"));
        assertEquals(1,split.visible.size());
        TerminalJunctions.separate(c,"B:分支");
        assertTrue(c.wires.stream().anyMatch(w->w.a().equals("A:分支")&&w.b().equals("C:分支")));
        c.contact("B:分支","A:分支",1,false);
        var gated=new TerminalJunctions(board,c);
        assertNotEquals(gated.point("B:分支"),gated.point("C:分支"));
        assertEquals(2,gated.visible.size());
        c.wires.removeIf(CircuitBoard.Wire::contact);
        c.connect("A:分支","B:分支");
        assertEquals(4,new TerminalJunctions(board,c).joints.size());
    }

    @Test void sharingAnInputKeepsEveryPhysicalContactAndDistinctReadScope(){
        var c=new CircuitBoard.Circuit();
        var g=c.logic;
        var first=g.add(LogicGraph.Op.READ,"self","@SJ",0,0);
        var other=g.add(LogicGraph.Op.READ,"self","@SJ",50,30);
        var distinct=g.add(LogicGraph.Op.READ,"self","@SJ",70,30);
        distinct.range="left";
        var lamp=g.add(LogicGraph.Op.AND,"","",0,0);
        g.wire(other.id,lamp,0);g.wire(distinct.id,lamp,1);
        c.contact("a","b",first.id,false);
        c.contact("c","d",other.id,true);
        c.feeds.add(new CircuitBoard.Feed("e",other.id));
        SharedReads.combine(c);
        assertEquals(3,g.nodes.size());
        assertEquals(List.of(first.id,distinct.id),lamp.sources);
        assertEquals(2,c.wires.size());
        assertEquals(new CircuitBoard.Wire("c","d",first.id,true),c.wires.getLast());
        assertEquals(first.id,c.feeds.getFirst().source());
        assertTrue(SharedReads.aliases(g).isEmpty());
    }

    @Test void parallelBranchesUseOneColumnButNeverShareTheirContactOrVoltage() throws Exception {
        var file=java.nio.file.Path.of("src/main/resources/data/kuayue/interlocking/templates/standard/dd.json");
        CombinationTemplate template;
        try(var reader=java.nio.file.Files.newBufferedReader(file)){template=TemplateLibrary.readTemplate(reader);}
        SharedReads.combine(template);
        var b=template.board;
        var c=b.circuits.get("十五线");
        var expected=List.copyOf(c.wires);
        var feeds=List.copyOf(c.feeds);
        RelayRows.arrange(b);
        var pins=new TerminalJunctions(b,c);
        var grid=new RelayRows(c,pins);
        assertEquals(c.points,grid.placements);
        var columns=new SignalColumns(c.logic,grid.groups,n->c.logic.get(n).state(n));
        var pair=columns.columns.stream().filter(group->group.stream()
                .anyMatch(id->"@DCJ".equals(c.logic.get(id).port))).findFirst().orElseThrow();
        assertEquals(List.of("@DCJ","@FCJ"),pair.stream().map(id->c.logic.get(id).port).toList());
        var first=c.wires.stream().filter(w->w.control()==pair.getFirst()).findFirst().orElseThrow();
        var other=c.wires.stream().filter(w->w.control()==pair.getLast()).findFirst().orElseThrow();
        assertEquals(c.points.get(first.a()).x(),c.points.get(other.a()).x());
        assertEquals(c.points.get(first.b()).x(),c.points.get(other.b()).x());
        assertEquals(grid.rows.get("B:05"),c.points.get(first.b()).y());
        assertEquals(grid.rows.get("C:05"),c.points.get(other.b()).y());
        assertNotEquals(grid.rows.get("B:05"),grid.rows.get("C:05"));
        assertEquals(expected,c.wires);
        assertEquals(feeds,c.feeds);
        var sources=columns.columns.stream().flatMap(List::stream).toList();
        assertEquals(sources.size(),new HashSet<>(sources).size());
        assertEquals(c.logic.nodes.stream().filter(n->n.op==LogicGraph.Op.READ).count(),sources.size());
        for(int id:sources)assertEquals(!CircuitBoard.isTap(c.logic.get(id).port),columns.reference(id));
        for(var f:feeds)assertTrue(columns.reference(f.source()));
        TerminalJunctions.separate(c,"C:01");
        var split=new RelayRows(c,new TerminalJunctions(b,c));
        assertEquals(grid.rows.get("C:15"),split.rows.get("C:15"));
    }

    @Test void seriesKeepTheirOrderAndParallelBranchesLineUpByStage(){
        var b=new CircuitBoard();
        b.terminal("A","A",false);b.terminal("B","B",true);b.terminal("C","C",true);
        var c=b.add("链",List.of("x"));
        c.wires.clear();
        for(String end:List.of("B","C")){
            String first=c.point(10,0),second=c.point(30,0),third=c.point(20,5);
            c.connect("A:x",first);
            c.contact(first,second,c.logic.add(LogicGraph.Op.READ,"self",end+"1",0,0).id,false);
            c.contact(second,third,c.logic.add(LogicGraph.Op.READ,"self",end+"2",0,0).id,true);
            c.connect(third,end+":x");
        }
        var layout=new RelayRows(c,new TerminalJunctions(b,c));
        assertEquals(List.of(List.of(1,3),List.of(2,4)),layout.groups);
        for(var w:c.wires)if(w.contact()){
            var a=layout.placements.get(w.a());
            var dest=layout.placements.get(w.b());
            assertTrue(a.x()<dest.x());
            assertEquals(a.y(),dest.y());
        }
        // An unrecognised branch must not trigger a partial rewrite of a free drawing.
        c.point(77,91);
        var old=Map.copyOf(c.points);
        RelayRows.arrange(b);
        assertEquals(old,c.points);
    }

    @Test void digitalLabelsDisambiguateOutputsButCannotReplaceRawTaps(){
        var g=new LogicGraph();
        var a=g.add(LogicGraph.Op.READ,"one","@N",0,0);
        var b=g.add(LogicGraph.Op.READ,"two","@N",0,0);
        int raw=g.addState(a,CircuitBoard.tap("main","B:02"));
        var gate=g.add(LogicGraph.Op.NOT,"","",0,0);
        g.wire(raw,gate,0);
        var cols=new SignalColumns(g,List.of(List.of(a.id,b.id),List.of(a.id)),id->"N");
        assertNotEquals(cols.titles.get(a.id),cols.titles.get(b.id));
        var partial=new SignalColumns(g,List.of(List.of(b.id),List.of(a.id,b.id)),id->"N");
        assertEquals(cols.columns,partial.columns);
        assertTrue(cols.reference(a.id));
        assertTrue(cols.reference(gate.id));
        assertFalse(cols.reference(raw));
        assertFalse(cols.reference(0));
        assertFalse(cols.reference(-1));
        assertFalse(cols.reference(9999));
    }

    @Test void orthogonalRoutesAvoidComponentsAndDistinguishParallelRuns(){
        var router=new OrthogonalWires();
        var start=new Pt(0,20);var end=new Pt(180,20);
        router.avoid(new Pt(90,20),23,12);
        var first=router.route(start,end,true,"a");
        var next=router.route(start.add(0,-1),end.add(0,-1),true,"b");
        for(var path:List.of(first,next)){
            for(int i=1;i<path.points().size();i++){
                Pt a=path.points().get(i-1),b=path.points().get(i);
                assertTrue(a.x()==b.x()||a.y()==b.y());
            }
            assertTrue(path.distance(new Pt(90,20))>12,path::toString);
            assertEquals(0,path.distance(path.middle()));
        }
        assertTrue(next.distance(first.middle())>=2);
    }

    @Test void partiallyOverlappingLogicInputsKeepUniqueOutputsAndSeparateReceivers(){
        var graph=new LogicGraph();
        var a=graph.add(LogicGraph.Op.READ,"host","定位",0,0);
        int reverse=graph.addState(a,"反位");
        var b=graph.add(LogicGraph.Op.READ,"host","反位",0,0);
        int locked=graph.addState(b,"锁闭");
        var c=graph.add(LogicGraph.Op.READ,"host","故障",0,0);
        int copy=graph.addState(c,"锁闭");
        var op=graph.add(LogicGraph.Op.AND,"","",0,0);
        graph.wire(b.id,op,0);graph.wire(copy,op,1);
        SharedReads.combine(graph);
        assertEquals(List.of(reverse,locked),op.sources);
        assertEquals("锁闭",graph.get(locked).state(locked));
        assertSame(a,graph.get(c.id));
        assertSame(a,graph.get(locked));
        assertEquals("故障",graph.get(c.id).state(c.id));
        assertEquals(1,graph.nodes.stream().filter(n->n.op==LogicGraph.Op.READ).count());
        assertEquals(2,op.sources.size());
        assertTrue(SharedReads.aliases(graph).isEmpty());
    }

    private int checkJunctions(CircuitBoard board){
        int combined=0;
        for(var c:board.circuits.values()){
            var pins=new TerminalJunctions(board,c);
            for(var f:c.fields)for(var t:board.terminals.entrySet()){
                var id=CircuitBoard.pin(t.getKey(),f);
                var joint=pins.joints.get(pins.point(id));
                assertEquals(t.getValue().right(),joint.right());
                assertEquals(f,joint.field());
                assertTrue(joint.ends().contains(t.getKey()));
                if(!id.equals(joint.point()))combined++;
            }
            assertEquals(c.wires.stream().filter(CircuitBoard.Wire::contact).toList(),
                    pins.visible.stream().filter(CircuitBoard.Wire::contact).toList());
        }
        return combined;
    }
    @Test void checkEveryBuiltinForDuplicateSourcesAndDistinctContacts() throws Exception {
        int merged=0,reads=0,checked=0;
        var root=java.nio.file.Path.of("src/main/resources/data/kuayue/interlocking/templates");
        List<java.nio.file.Path> paths;
        try(var files=java.nio.file.Files.walk(root)){
            paths=files.filter(path->path.toString().endsWith(".json")).sorted().toList();
        }
        for(var path:paths){
            CombinationTemplate t;
            try(var reader=java.nio.file.Files.newBufferedReader(path)){t=TemplateLibrary.readTemplate(reader);}
            merged+=checkJunctions(t.board);
            if(path.equals(root.resolve("standard/dd.json"))){
                var terminals=new TerminalJunctions(t.board,t.board.circuits.get("十五线"));
                assertEquals(terminals.point("B:01"),terminals.point("C:01"));
                assertNotEquals(terminals.point("A:01"),terminals.point("B:01"));
                assertNotEquals(terminals.point("B:05"),terminals.point("C:05"));
            }
            var all=new ArrayList<>(t.graphs.values());
            t.board.circuits.values().forEach(c->all.add(c.logic));
            for(var graph:all)reads+=SharedReads.aliases(graph).size();
            SharedReads.combine(t);
            if(path.startsWith(root.resolve("standard"))){
                RelayRows.arrange(t.board);
                for(var c:t.board.circuits.values()){
                    var layout=new RelayRows(c,new TerminalJunctions(t.board,c));
                    assertEquals(c.points.keySet(),layout.placements.keySet(),t.id);
                    assertEquals(c.points,layout.placements,t.id);
                    assertEquals(c.points.size(),new HashSet<>(c.points.values()).size(),t.id);
                }
            }
            for(var graph:all)assertTrue(SharedReads.aliases(graph).isEmpty(),t.id);
            for(var c:t.board.circuits.values()){
                for(var w:c.wires)if(w.control()>0)assertNotNull(c.logic.get(w.control()),t.id);
                for(var feed:c.feeds)assertNotNull(c.logic.get(feed.source()),t.id);
            }
            checked++;
        }
        assertTrue(checked>=32&&merged>0&&reads>0);
        System.out.println("Checked "+checked+" templates, "+merged+" same-side pins and "+reads+" duplicate read outputs");
    }

    @Test void twoBundlesCanBeInspectedAndEditedOneConductorAtATime() throws Exception {
        var p=station();
        var left=p.addGroup(Kind.COMBINATION,"甲");var right=p.addGroup(Kind.COMBINATION,"乙");
        for(var id:List.of(left,right)){
            var board=new CircuitBoard();
            board.terminal("l","A",false);board.terminal("r","B",true);
            for(String name:List.of("第一束","第二束"))board.add(name,List.of("一","二","三"));
            p.edits.boards.put(id,board);
            p.edits.diagram.explicit().add(id);
        }
        p.normalize();
        var a=new Socket(left,"r");var b=new Socket(right,"l");
        var first=new Cable(a,b,"第一束",Set.of("一","二","三"));
        var second=new Cable(a,b,"第二束",Set.of("一","二","三"));
        connect(p,first);connect(p,second);p.normalize();
        var positions=Map.of(left,new Pt(0,0),right,new Pt(180,0));
        var leads=new CircuitLeads(p.bus,positions,connections(p),null);
        assertEquals(2,leads.bundles.paths.size());
        assertEquals(6,leads.singles.paths.size());
        var partial=leads.expand(first);
        assertEquals(4,partial.paths.size());
        assertEquals(3,partial.paths.stream().filter(t->t.a().single()&&t.cable().equals(first)).count());
        assertEquals(1,partial.paths.stream().filter(t->!t.a().single()&&t.cable().equals(second)).count());
        for(var level:List.of(leads.bundles,leads.singles)){
            for(var path:level.paths){
                assertEquals(2,path.vertices().size());
                var start=path.vertices().getFirst();var end=path.vertices().getLast();
                assertEquals(start.y(),end.y());
                assertSame(path,level.closest(start.mix(end,.5),4));
                assertEquals(path.selection(),path.a().connect(path.b(),p.bus));
            }
        }
        var cut=first.only("二");
        disconnect(p,cut);
        var loaded=DesignFiles.decode(DesignFiles.encodeProject(p));
        assertFalse(joined(loaded,first,"二"));
        assertTrue(joined(loaded,first,"一"));
        assertTrue(joined(loaded,second,"二"));
        var next=new CircuitLeads(loaded.bus,positions,connections(loaded),null);
        assertEquals(5,next.singles.paths.size());
        assertEquals(leads.singles.pins,next.singles.pins);
        var src=new CircuitLeads.Jack(a,"第一束","二");
        assertThrows(IllegalArgumentException.class,()->src.connect(new CircuitLeads.Jack(b,"第二束","二"),loaded.bus));
        assertThrows(IllegalArgumentException.class,()->src.connect(new CircuitLeads.Jack(b,"第一束","三"),loaded.bus));
        connect(loaded,src.connect(new CircuitLeads.Jack(b,"第一束","二"),loaded.bus));
        loaded.normalize();
        assertEquals(Set.of(first,second),connections(loaded));
        assertTrue(joined(loaded,first,"二"));
        disconnect(loaded,first);loaded.normalize();
        assertFalse(joined(loaded,first,"二"));
        assertTrue(joined(loaded,second,"二"));
    }

    @Test void stationSnapUsesBranchGeometryAndIsIndependentOfGrouping() throws Exception {
        var p=station();
        var area=p.sheets.getFirst().id().toString();
        var plot=new StationArrangement(p,area);
        String turnout=p.plan.of(Kind.POINTS).iterator().next();
        Pt site=plot.fixed.get(turnout);
        var snap=plot.snap(site.add(2,1),1,turnout::equals,"");
        assertNotNull(snap);
        assertEquals(turnout,snap.device());
        assertEquals(site,plot.resolve(snap));
        assertNull(plot.snap(site.add(20,1),1,turnout::equals,""));
        assertNull(plot.snap(new Pt(50000,50000),1,v->true,""));
        var branches=new StationRoutes(p,area).branches.stream().filter(e->e.point().equals(turnout)).toList();
        assertTrue(branches.size()>=2);
        var distinct=new HashSet<String>();
        for(var b:branches){
            Pt pos=plot.at(b.span(),.35);
            String track=p.plan.spans.get(b.span()).track();
            var seat=plot.snap(pos,20,track::equals,"");
            assertNotNull(seat);
            assertEquals(b.span(),seat.span());
            assertTrue(plot.resolve(seat).dist(pos)<.01);
            distinct.add(seat.span());
        }
        assertTrue(distinct.size()>=2);
        String child=p.addGroup(Kind.COMBINATION,"岔控"),parent=p.addGroup(Kind.COMBINATION,"咽喉");
        StationArrangement.persist(p.edits.diagram,child,site,snap);
        p.edits.diagram.attach(child,parent);
        p.edits.diagram.basic().add(parent);
        var loaded=DesignFiles.decode(DesignFiles.encodeProject(p));
        var next=new StationArrangement(loaded,area);
        assertEquals(site,next.positions.get(child));
        loaded.edits.diagram.basic().clear();
        assertEquals(next.positions,new StationArrangement(loaded,area).positions);
        var free=new Pt(-171,88);
        StationArrangement.persist(loaded.edits.diagram,child,free,null);
        assertEquals(free,new StationArrangement(loaded,area).positions.get(child));
    }

    @Test void gridExpandsWholeColumnsAndRowsWithoutWrapping(){
        var grid=new StationGrid();
        var origin=new Pt(0,0);
        grid.place("a",origin,false,false);grid.place("b",origin,false,false);
        grid.place("c",origin,false,false);
        grid.place("aux",origin,true,false);
        grid.place("aux2",origin,true,false);
        grid.place("right",new Pt(14,0),false,false);
        grid.place("bottom",new Pt(0,20),false,false);
        grid.place("cross",new Pt(14,20),false,false);
        var at=grid.arrange();
        var zero=grid.map(origin);
        var delta=grid.map(new Pt(17,23));
        assertEquals((delta.x()-zero.x())/17,(delta.y()-zero.y())/23,1.e-9);
        assertEquals(at.get("a").y(),at.get("c").y());
        assertTrue(at.get("right").x()-at.get("c").x()>=120);
        assertEquals(at.get("right").x(),at.get("cross").x());
        assertEquals(at.get("bottom").y(),at.get("cross").y());
        assertEquals(at.get("aux").x(),at.get("aux2").x());
        assertTrue(at.get("bottom").y()-at.get("aux2").y()>=56);
    }

    @Test void previewEveryManualSpanAndOnlySpliceTheConfirmedBundle() throws Exception {
        var packs=Station6502Test.standardPacks();
        var p=Station6502.generate(station(),packs).project();
        var area=p.sheets.getFirst().id().toString();
        var all=connections(p);
        var id=p.edits.instances.keySet().stream().filter(k->p.bus.board(k)!=null
                &&p.bus.board(k).terminals.size()==2&&all.stream().filter(c->c.involves(k)).count()==2)
                .findFirst().orElseThrow();
        var pair=all.stream().filter(c->c.involves(id)).toList();
        var left=pair.getFirst();var right=pair.getLast();
        var start=left.a().owner().equals(id)?left.b():left.a();
        var end=right.a().owner().equals(id)?right.b():right.a();
        var old=new ArrayList<Cable>();
        for(var c:pair)disconnect(p,c);
        var at=start;
        for(var name:List.of("D","E")){
            var extra=p.addGroup(Kind.COMBINATION,name);
            p.edits.generatedAreas.put(extra,area);
            StationArrangement.persist(p.edits.diagram,extra,new Pt(0,100*old.size()),null);
            var board=p.bus.edit(extra);
            board.add(left.circuit(),List.copyOf(left.fields()));
            var keys=List.copyOf(board.terminals.keySet());
            old.add(new Cable(at,new Socket(extra,keys.getFirst()),left.circuit(),left.fields()));
            at=new Socket(extra,keys.getLast());
        }
        old.add(new Cable(at,end,left.circuit(),left.fields()));
        p.normalize();
        for(var c:old)connect(p,c);
        p.normalize();
        var before=DesignFiles.encodeProject(p);
        var proposal=new DesignProposal(p);proposal.circuits(packs);
        var step=proposal.choices.keySet().stream().filter(s->s.target().equals(id)).findFirst()
                .orElseThrow(()->new AssertionError(proposal.steps.stream().map(DesignProposal.Step::text).limit(10).toList()));
        var options=proposal.choices.get(step);
        assertEquals(3,options.size());
        var leads=proposal.previewLeads(area,new StationArrangement(p,area));
        for(var candidate:options){
            for(var wire:List.of(candidate.cut(),candidate.first(),candidate.second()))
                assertNotNull(leads.bundles.trace(wire,""),wire.toString());
            var result=proposal.insert(p,step,candidate);
            var expected=new HashSet<>(connections(p));
            assertTrue(expected.remove(candidate.cut()));
            expected.add(candidate.first());expected.add(candidate.second());
            assertEquals(expected,connections(result));
            assertEquals(before,DesignFiles.encodeProject(p));
            var again=new DesignProposal(result);again.circuits(packs);
            assertTrue(again.steps.isEmpty(),()->again.steps.stream().map(DesignProposal.Step::text).limit(8).toList().toString());
            assertThrows(IllegalArgumentException.class,()->proposal.insert(result,step,candidate));
        }
        // Repeat with the proposed host still absent. A confirmed preview adds it in the same edit.
        var pending=new InterlockingProject(p.available,p.edits.copy());
        pending.edits.instances.remove(id);
        pending.edits.groups.remove(id);
        pending.edits.diagram.basic().remove(id);
        pending.edits.diagram.explicit().remove(id);
        pending.normalize();
        var addition=new DesignProposal(pending);addition.circuits(packs);
        var choose=addition.choices.keySet().stream().filter(s->s.target().equals(id)).findFirst().orElseThrow();
        var middle=addition.choices.get(choose).get(1);
        var future=addition.previewLeads(area,addition.drawings.get(area)).bundles;
        assertNotNull(future.trace(middle.first(),""));
        assertNotNull(future.trace(middle.second(),""));
        var inserted=addition.insert(pending,choose,middle);
        assertTrue(inserted.edits.instances.containsKey(id));
        assertFalse(pending.edits.instances.containsKey(id));
        assertTrue(connections(inserted).containsAll(List.of(middle.first(),middle.second())));
        assertFalse(connections(inserted).contains(middle.cut()));

        var branch=new Cable(start,end,left.circuit(),left.fields());
        connect(p,branch);p.normalize();
        var split=new DesignProposal(p);split.circuits(packs);
        assertTrue(split.choices.isEmpty());
        disconnect(p,branch);
        disconnect(p,old.get(1).only(left.fields().iterator().next()));
        p.normalize();
        var partial=new DesignProposal(p);partial.circuits(packs);
        assertTrue(partial.choices.isEmpty());
    }

    @Test void brushSamplesHaveNoIdentityOrConnection(){
        var board=new Td5Layout("test",20,10,new LinkedHashMap<>(),new ArrayList<>(),new ArrayList<>(),
                new ArrayList<>(),new ArrayList<>(),new ArrayList<>());
        var brush=PanelBrush.single(Role.BUTTON,Hue.GREEN);
        var a=brush.stamp(board,new XY(1,1));
        var b=PanelBrush.sample(board,a,new XY(1,1)).stamp(board,new XY(2,1));
        assertTrue(Collections.disjoint(a,b));
        assertThrows(IllegalArgumentException.class,()->brush.stamp(board,new XY(2,1)));
        assertEquals(2,board.elements().size());
        PanelBrush.erase(board,b);assertEquals(a,board.elements().keySet());
    }

    @Test void acceptanceConvergesAndDisconnectIsOnlySuggested() throws Exception {
        var p=station();var packs=Station6502Test.standardPacks();
        var before=DesignFiles.encodeProject(p);
        var plan=new DesignProposal(p);plan.circuits(packs);
        assertEquals(before,DesignFiles.encodeProject(p));
        assertTrue(plan.steps.size()>10);
        var after=plan.apply(p,plan.steps);
        var direct=Station6502.generate(p,packs).project();
        assertEquals(direct.bus.network.topology(),after.bus.network.topology());
        for(var b:direct.bus.boards.values())for(var circuit:b.circuits.values())
            assertTrue(SharedReads.aliases(circuit.logic).isEmpty());
        for(var graph:direct.edits.graphs.values())assertTrue(SharedReads.aliases(graph).isEmpty());
        assertFalse(after.edits.diagram.cables().isEmpty());
        String area=p.sheets.getFirst().id().toString();
        var arranged=new StationArrangement(after,area);
        var desired=plan.drawings.get(area);
        for(var entry:after.bus.boards.entrySet()){
            checkJunctions(entry.getValue());
            for(var c:entry.getValue().circuits.values())assertTrue(SharedReads.aliases(c.logic).isEmpty(),entry.getKey());
        }
        for(var g:after.edits.graphs.values())assertTrue(SharedReads.aliases(g).isEmpty());
        for(var t:after.edits.templates.values())for(var g:t.graphs.values())assertTrue(SharedReads.aliases(g).isEmpty(),t.id);
        var survey=new StationPlot(p.plan,area);
        double factor=0,horizontal=0,diagonal=0;
        for(var span:arranged.rails.entrySet()){
            var base=survey.rails.get(span.getKey());
            for(int i=1;i<base.size();i++){
                var a=base.get(i-1);var b=base.get(i);
                var x=span.getValue().get(i-1);var y=span.getValue().get(i);
                if(a.dist(b)<.001)continue;
                if(factor==0)factor=x.dist(y)/a.dist(b);
                assertEquals(factor*(b.x()-a.x()),y.x()-x.x(),.0001);
                assertEquals(factor*(b.y()-a.y()),y.y()-x.y(),.0001);
                if(Math.abs(x.y()-y.y())<.001)horizontal+=x.dist(y);
                else diagonal+=x.dist(y);
            }
        }
        assertTrue(horizontal>diagonal&&diagonal>0);
        var points=new HashSet<String>();
        for(var id:after.edits.instances.keySet()){
            assertEquals(desired.positions.get(id),arranged.positions.get(id),after.name(id));
            var seat=after.edits.diagram.anchors().get(id);
            assertNotNull(seat);
            if(after.plan.of(Kind.POINTS).contains(seat.device()))points.add(seat.device());
        }
        assertTrue(points.containsAll(after.plan.of(Kind.POINTS)));
        var cables=connections(after);
        var guide=new RailGuide(arranged,after.plan);
        var leads=new CircuitLeads(after.bus,arranged.positions,cables,arranged);
        for(var level:List.of(leads.bundles,leads.singles))for(var path:level.paths){
            var pts=path.vertices();
            var start=level.pins.get(path.a());var end=level.pins.get(path.b());
            assertEquals(start.at(),pts.getFirst());
            assertEquals(end.at(),pts.getLast());
            assertTrue((pts.get(1).x()-start.at().x())*(start.right()?1:-1)>0,path::toString);
            assertTrue((pts.get(pts.size()-2).x()-end.at().x())*(end.right()?1:-1)>0,path::toString);
            if(start.right()==end.right()&&path.a().single()){
                assertEquals(-start.offset(),end.offset(),.0001,path::toString);
                assertEquals(start.at().y(),pts.get(1).y(),.0001);
                assertEquals(end.at().y(),pts.get(pts.size()-2).y(),.0001);
            }
        }
        int sloping=0;
        for(var path:leads.bundles.paths){
            var cable=path.cable();
            var route=guide.between(cable.a().owner(),cable.b().owner());
            if(route.isEmpty()||Math.abs(route.getFirst().y()-route.getLast().y())<10)continue;
            boolean follows=false;
            for(int i=1;i<path.vertices().size();i++){
                Pt a=path.vertices().get(i-1),b=path.vertices().get(i);
                if(Math.abs(a.x()-b.x())<5||Math.abs(a.y()-b.y())<5)continue;
                for(int k=1;k<route.size();k++){
                    var x=route.get(k-1);var y=route.get(k);
                    double cross=(y.y()-x.y())*(b.x()-a.x())-(y.x()-x.x())*(b.y()-a.y());
                    if(Math.abs(cross)<.00001)follows=true;
                }
            }
            assertTrue(follows,()->path+" / "+route);
            sloping++;
        }
        // Four distinct sloping runs used to be counted twice, once for each bundle.
        assertTrue(sloping>=4, "斜向线束 " + sloping);
        var pairs=new HashSet<List<Socket>>();
        for(var cable:cables){
            assertTrue(pairs.add(List.of(cable.a(),cable.b())));
            assertEquals("十五线",cable.circuit());
            assertEquals(new LinkedHashSet<>(CircuitBoard.fields(CircuitBoard.FIFTEEN)),cable.fields());
        }
        assertEquals(pairs.size(),leads.bundles.paths.size());
        assertEquals(15*pairs.size(),leads.singles.paths.size());
        int through=0,local=0;
        for(var id:after.edits.instances.keySet()){
            var board=after.bus.board(id);
            if(board!=null&&board.needsBus()&&board.terminals.size()>=2){
                assertFalse(arranged.vertical(id));through++;
            }else{assertTrue(arranged.vertical(id));local++;}
        }
        assertTrue(through>0&&local>0);
        after.edits.diagram.vertical().put(area,true);
        var column=new StationArrangement(after,area);
        assertTrue(after.edits.instances.keySet().stream().allMatch(column::vertical));
        var host=points.iterator().next();
        after.edits.diagram.vertical().put(host,false);
        var mixed=new StationArrangement(after,area);
        assertTrue(after.edits.instances.keySet().stream().anyMatch(id->host.equals(mixed.anchor(id).device())&&!mixed.vertical(id)));
        assertEquals(cables,connections(after));
        var check=after.check();
        assertTrue(check.isEmpty(),()->check.stream().limit(8).toList().toString());
        new RelayPlan(after);
        var opened=DesignFiles.decode(DesignFiles.encodeProject(after));
        assertEquals(after.edits.diagram.vertical(),opened.edits.diagram.vertical());
        var restored=new StationArrangement(opened,area);
        assertEquals(mixed.positions,restored.positions);
        var next=new DesignProposal(opened);next.circuits(packs);
        assertTrue(next.steps.isEmpty(),()->next.steps.stream().map(DesignProposal.Step::text).limit(8).toList().toString());
        var cable=opened.edits.diagram.cables().iterator().next();
        assertTrue(cable.fields().size()>1);
        var strand=cable.fields().iterator().next();
        disconnect(opened,cable.only(strand));opened.normalize();
        assertFalse(joined(opened,cable,strand));
        var partial=new DesignProposal(opened);partial.circuits(packs);
        assertEquals(1,partial.steps.size());
        assertTrue(partial.steps.getFirst().text().contains(strand));
        assertEquals(cable.only(strand),partial.steps.getFirst().patch());
        assertFalse(joined(opened,cable,strand));
        opened=partial.apply(opened,partial.steps);
        assertTrue(joined(opened,cable,strand));
        opened.edits.diagram.cables().remove(cable);
        opened.normalize();
        var repair=new DesignProposal(opened);repair.circuits(packs);
        assertEquals(1,repair.steps.size());
        assertFalse(connections(opened).contains(cable));
        assertTrue(connections(repair.apply(opened,repair.steps)).contains(cable));
    }
}
