package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest.*;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import java.util.*;
import org.junit.jupiter.api.Test;

class CircuitSignalsTest {
    private static void assertOnEdge(Pt center,Pt pin) {
        assertEquals(1,Math.max(Math.abs(pin.x()-center.x())/50,Math.abs(pin.y()-center.y())/25),.001);
    }

    @Test void linksReflectResolvedDefinitionInsteadOfNearbyHardware() throws Exception {
        var a=qinghe("清河",0,"");
        var src=configured(List.of(a),List.of(a.id()));
        new StationDiff(src).apply();
        var proposal=new DesignProposal(src);
        proposal.circuits(Station6502Test.standardPacks());
        var p=proposal.apply(src,proposal.steps);
        assertTrue(p.edits.instances.keySet().stream().noneMatch(id -> p.combinations.templateCode(id).equals("TD5")));
        var connections=new CircuitSignals(p);
        var overview=connections.visible(null,false,List.of());
        assertTrue(overview.stream().anyMatch(l->l.to().member().equals("#mainLine")));
        assertTrue(overview.stream().anyMatch(l->l.to().member().equals("#adjacentA")));
        assertTrue(overview.stream().anyMatch(l->l.node()==0));
        assertTrue(overview.containsAll(connections.links.stream().filter(l->l.node()==0).toList()));
        var directions=connections.links.stream().filter(l->a.id().toString().equals(l.from().owner())
                &&l.to().member().equals("output")&&p.definition(l.drawing()).type()==LogicGraph.Op.CODE).toList();
        assertFalse(directions.isEmpty());
        assertTrue(Collections.disjoint(overview,directions));
        var routeReads=connections.links.stream().filter(l->{
            var m=p.definition(l.drawing());
            return m!=null && m.id().startsWith("routeActive_");
        }).toList();
        assertFalse(routeReads.isEmpty());
        assertTrue(Collections.disjoint(overview,routeReads));
        assertTrue(connections.visible(null,true,List.of()).containsAll(routeReads));
        var mains=new HashSet<String>();
        var departures=new HashSet<String>();
        var seenAdjacent=false;
        for(var link:connections.links){
            String from=link.from().owner(),to=link.to().owner(),port=link.to().member();
            if(port.equals("#mainLine")||port.equals("#mainExit")){
                assertTrue(Set.of("@N","@Rpos").contains(link.from().member()),link::toString);
                assertTrue(Set.of("DD","SDF").contains(p.combinations.templateCode(from)));
                String signal=p.combinations.master(to);
                String point=p.combinations.master(from);
                assertTrue(p.plan.ways.values().stream().anyMatch(w->w.from().equals(signal)
                        &&w.points().containsKey(point)),()->p.name(point)+" → "+p.name(signal));
                (port.equals("#mainLine")?mains:departures).add(to);
            }
            if(port.startsWith("#adjacent")&&link.from().member().equals("@occupied")){
                assertEquals("Q",p.combinations.templateCode(from));
                assertEquals("Q",p.combinations.templateCode(to));
                assertNotEquals(from,to);
                assertEquals(link.to(), link.drawing());
                var graph = p.graph(link.to());
                assertEquals(LogicGraph.Op.RESULT, graph.output().op);
                assertEquals(port, graph.output().port);
                assertEquals(from, graph.get(link.node()).target);
                seenAdjacent=true;
            }
        }
        assertTrue(seenAdjacent);
        assertFalse(mains.isEmpty());
        assertFalse(departures.isEmpty());
        var layout=new StationArrangement(p,a.id().toString());
        var all=new LinkedHashMap<>(layout.fixed);all.putAll(layout.positions);
        var seen=new HashSet<String>();
        var boxes=new LinkedHashMap<String,DigitalLeads.Box>();
        all.forEach((id,at)->boxes.put(id,new DigitalLeads.Box(at,50,25,25)));
        var panels=new PanelRegions(p,a.id().toString(),Set.of(),Set.of());
        panels.cards.forEach((id,card)->{if(!card.open())boxes.put(id,card.box(p,id));});
        var drawing=new DigitalLeads(connections.links,boxes,id->panels.representative(p.partTracks.getOrDefault(id,id)),new RailGuide(layout,p.plan));
        for(var path:drawing.paths){
            String source=path.pair().from(),dest=path.pair().to();
            assertNotEquals(source,dest);
            if(all.containsKey(source))assertOnEdge(all.get(source),path.start());
            if(all.containsKey(dest))assertOnEdge(all.get(dest),path.end());
            if(p.panelElements.containsKey(source))
                assertEquals(drawing.contacts.get(new DigitalLeads.Contact(path.links().getFirst().from(),true)),path.start());
            if(p.panelElements.containsKey(dest))
                assertEquals(drawing.contacts.get(new DigitalLeads.Contact(path.links().getFirst().to(),false)),path.end());
        }
        assertTrue(connections.links.stream().anyMatch(l->p.panelElements.containsKey(l.from().owner())));
        assertTrue(connections.links.stream().anyMatch(l->p.panelElements.containsKey(l.to().owner())));
        assertTrue(connections.links.stream().anyMatch(l->p.edits.instances.containsKey(l.from().owner())
                &&p.edits.instances.containsKey(l.to().owner())));
        for(var c:DiagramData.connections(p)){
            seen.add(c.a().owner());
            seen.add(c.b().owner());
        }
        for(var link:overview){
            seen.add(link.from().owner());
            seen.add(link.to().owner());
        }
        for(String id:p.edits.instances.keySet())assertTrue(seen.contains(id),p.name(id));

        var q=p.edits.instances.keySet().stream().filter(id->p.combinations.templateCode(id).equals("Q"))
                .findFirst().orElseThrow();
        var g=new LogicGraph();
        var result=g.add(LogicGraph.Op.READ,CombinationTemplate.SELF,"@white",0,0);
        var input=g.add(LogicGraph.Op.READ,CombinationTemplate.SELF,"#white",0,0);
        var state=g.add(LogicGraph.Op.READ,CombinationTemplate.SELF,"@QJJ",0,0);
        var tap=g.add(LogicGraph.Op.READ,CombinationTemplate.SELF,"%十五线:A:01",0,0);
        assertEquals(CircuitSignals.Port.RESULT,CircuitSignals.port(p,q,result,result.id));
        assertEquals(CircuitSignals.Port.INPUT,CircuitSignals.port(p,q,input,input.id));
        assertEquals(CircuitSignals.Port.STATE,CircuitSignals.port(p,q,state,state.id));
        assertEquals(CircuitSignals.Port.TAP,CircuitSignals.port(p,q,tap,tap.id));
    }
}
