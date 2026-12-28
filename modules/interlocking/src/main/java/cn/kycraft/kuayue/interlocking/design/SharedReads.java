package cn.kycraft.kuayue.interlocking.design;

import java.util.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

/** Fan out the same input within one drawing. Stateful nodes, contact instances and
 * the two ends of an electrical path never participate in this operation. */
final class SharedReads {
    private SharedReads(){}
    private record Key(String target,String port,StateReader reader,String range,String combine,
                       boolean merged,String type,List<String> also){
        Key(Node node,String port){
            this(node.target,port,node.reader,node.range,node.combine,node.merged,node.outputType,
                    List.copyOf(node.also));
        }
    }
    static Map<Integer,Integer> aliases(LogicGraph graph){
        var first=new HashMap<Key,Integer>();
        var aliases=new HashMap<Integer,Integer>();
        for(var n:graph.nodes){
            if(n.op!=Op.READ)continue;
            record(first,aliases,n,n.id,n.port);
            n.extra.forEach((id,port)->record(first,aliases,n,id,port));
        }
        return aliases;
    }
    private static void record(Map<Key,Integer> first,Map<Integer,Integer> aliases,Node n,int pin,String name){
        if(name==null||name.isBlank())return;
        var other=first.putIfAbsent(new Key(n,name),pin);
        if(other!=null)aliases.put(pin,other);
    }
    static Map<Integer,Integer> combine(LogicGraph graph){
        var aliases=aliases(graph);
        if(!aliases.isEmpty())redirect(graph,aliases);
        devices(graph);
        return aliases;
    }

    /** One external reader per device and sampling scope. Port ids remain the wires' addresses. */
    private record Device(String target,StateReader reader,String range,String combine,
                          boolean merged,String type,List<String> also) {}
    private static void devices(LogicGraph graph){
        var devices=new LinkedHashMap<Device,Node>();
        for(var it=graph.nodes.iterator();it.hasNext();){
            var n=it.next();
            // Local relay contacts, terminal voltages and the two ends of a circuit are not equipment.
            if(n.op!=Op.READ||n.target.isBlank()||n.target.equals(CombinationTemplate.SELF)
                    ||n.port.isBlank()||CircuitBoard.isTap(n.port)||n.extra.values().stream().anyMatch(CircuitBoard::isTap))continue;
            var key=new Device(n.target,n.reader,n.range,n.combine,n.merged,n.outputType,List.copyOf(n.also));
            var first=devices.putIfAbsent(key,n);
            if(first==null)continue;
            first.extra.put(n.id,n.port);
            first.extra.putAll(n.extra);
            it.remove();
        }
    }

    private static void redirect(LogicGraph graph,Map<Integer,Integer> aliases){
        aliases.forEach((from, to) -> {
            var lead = graph.leads.remove(from);
            if (lead == Lead.WIRE) graph.leads.put(to, lead);
            else if (lead != null) graph.leads.putIfAbsent(to, lead);
        });
        // A repeated primary output may have additional, unique outputs. Move them
        // without changing their IDs, so all existing consumers still refer to them.
        var owners=new HashMap<Integer,Node>();
        for(var n:graph.nodes){
            if(n.op!=Op.READ)continue;
            n.extra.keySet().removeIf(aliases::containsKey);
            var retained=aliases.containsKey(n.id)?owners.get(aliases.get(n.id)):n;
            if(retained!=n)retained.extra.putAll(n.extra);
            owners.put(n.id,retained);
            n.extra.keySet().forEach(id->owners.put(id,retained));
        }
        graph.nodes.removeIf(n->aliases.containsKey(n.id));
        for(var n:graph.nodes)n.sources.replaceAll(id->aliases.getOrDefault(id,id));
    }
    static void combine(CircuitBoard.Circuit circuit){
        var aliases=combine(circuit.logic);
        if(aliases.isEmpty())return;
        circuit.wires.replaceAll(w->aliases.containsKey(w.control())
                ?new CircuitBoard.Wire(w.a(),w.b(),aliases.get(w.control()),w.inverted()):w);
        circuit.feeds.replaceAll(f->aliases.containsKey(f.source())
                ?new CircuitBoard.Feed(f.point(),aliases.get(f.source())):f);
    }
    static void combine(CombinationTemplate template){
        template.graphs.values().forEach(SharedReads::combine);
        template.board.circuits.values().forEach(SharedReads::combine);
    }
}
