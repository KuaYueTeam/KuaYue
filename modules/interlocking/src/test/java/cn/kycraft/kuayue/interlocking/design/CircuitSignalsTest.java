package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest.*;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import java.util.*;
import org.junit.jupiter.api.Test;

class CircuitSignalsTest {
    @Test void linksReflectResolvedDefinitionInsteadOfNearbyHardware() throws Exception {
        var a=qinghe("清河",0,"");
        var src=configured(List.of(a),List.of(a.id()));
        new StationDiff(src).apply();
        var proposal=new DesignProposal(src);
        proposal.circuits(Station6502Test.standardPacks());
        var p=proposal.apply(src,proposal.steps);
        assertTrue(p.edits.instances.keySet().stream().noneMatch(id -> p.combinations.templateCode(id).equals("TD5")));
        assertTrue(p.pages().stream().noneMatch(page -> p.definition(page).type() == LogicGraph.Op.BIND));
        var connections=new CircuitSignals(p);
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
        var drawing=new DigitalLeads(connections.links,boxes,id->p.partTracks.getOrDefault(id,id),new RailGuide(layout,p.plan));
        for(var path:drawing.paths){
            String source=path.pair().from(),dest=path.pair().to();
            assertNotEquals(source,dest);
            if(all.containsKey(source))assertEquals(all.get(source).y()+25,path.start().y(),.001);
            if(all.containsKey(dest))assertEquals(all.get(dest).y()-25,path.end().y(),.001);
            seen.add(source);
            seen.add(dest);
        }
        assertTrue(connections.links.stream().anyMatch(l->p.panelElements.containsKey(l.from().owner())));
        assertTrue(connections.links.stream().anyMatch(l->p.panelElements.containsKey(l.to().owner())));
        assertTrue(connections.links.stream().anyMatch(l->p.edits.instances.containsKey(l.from().owner())
                &&p.edits.instances.containsKey(l.to().owner())));
        for(var c:DiagramData.connections(p)){
            seen.add(c.a().owner());
            seen.add(c.b().owner());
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
