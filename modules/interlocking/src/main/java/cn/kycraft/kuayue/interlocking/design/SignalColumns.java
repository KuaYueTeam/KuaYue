package cn.kycraft.kuayue.interlocking.design;

import java.util.*;
import java.util.function.IntFunction;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

/** Layout and names are local to the drawing. A reference is always resolved
 * by a logic output id, never by its caption or an electrical net name. */
final class SignalColumns {
    final Map<Integer,String> titles=new LinkedHashMap<>();
    final List<List<Integer>> columns=new ArrayList<>();
    final Map<Integer,Integer> levels=new LinkedHashMap<>();
    private final Set<Integer> assigned=new HashSet<>();
    private final LogicGraph graph;

    SignalColumns(LogicGraph graph,List<List<Integer>> branches,IntFunction<String> readName){
        this(graph,branches,readName,Set.of());
    }
    SignalColumns(LogicGraph graph,List<List<Integer>> branches,IntFunction<String> readName,Set<Integer> inline){
        this.graph=graph;
        var names=new HashMap<String,Integer>();
        for(var n:graph.nodes)if(!n.op.sink()){
            if(n.op==Op.READ){
                titles.put(n.id,readName.apply(n.id));
                for(int id:n.extra.keySet())titles.put(id,readName.apply(id));
            }else titles.put(n.id,switch(n.op){
                case TRUE -> "1";
                case FALSE -> "0";
                default -> n.op.title;
            });
        }
        assigned.addAll(inline);
        titles.values().forEach(v->names.merge(v,1,Integer::sum));
        titles.replaceAll((id,s)->names.get(s)>1?s+"·"+id:s);
        // Start in electrical reading order. Visit a shared source just once.
        // A broken contact on the first branch must not pull a surviving
        // pair apart. Prefer the most frequently repeated complete grouping.
        var frequency=new LinkedHashMap<List<Integer>,Integer>();
        for(var group:branches)if(group.size()>1)frequency.merge(group,1,Integer::sum);
        var pairs=new HashMap<Integer,List<Integer>>();
        for(var group:frequency.keySet())for(var id:group)
            pairs.merge(id,group,(a,b)->frequency.get(b)>frequency.get(a)?b:a);
        for(var branch:branches)for(var id:branch)collect(pairs.getOrDefault(id,branch));
        for(var n:graph.nodes)if(n.op!=Op.READ)collect(List.of(n.id));
        for(int id:titles.keySet())collect(List.of(id));
        // Keep the sockets of a multi-output reader in one physical column.
        var orderByReader=new LinkedHashMap<Integer,List<Integer>>();
        for (var column : columns) for(int pin:column) {
            var reader=graph.get(pin);
            if(!reader.extra.isEmpty())orderByReader.computeIfAbsent(reader.id,k->new ArrayList<>()).add(pin);
        }
        if(!orderByReader.isEmpty()){
            var original=List.copyOf(columns);
            columns.clear();
            for(var column:original){
                var single=new ArrayList<Integer>();
                for(int pin:column){
                    var reader=graph.get(pin);
                    if(reader.extra.isEmpty())single.add(pin);
                    else{
                        var group=orderByReader.remove(reader.id);
                        if(group!=null)columns.add(List.copyOf(group));
                    }
                }
                if(!single.isEmpty())columns.add(List.copyOf(single));
            }
        }
        if(!levels.isEmpty()){
            var places=LogicPlacement.arrange(graph);
            var order=levels.keySet().stream().sorted(Comparator.comparingInt(i->places.get(i).x())).toList();
            levels.clear();
            for(int id:order){
                int level=graph.get(id).sources.stream().mapToInt(src->levels.getOrDefault(src,0)).max().orElse(0);
                levels.put(id,level+1);
            }
        }
    }
    private void collect(List<Integer> group){
        var reads=new ArrayList<Integer>();
        var waiting=new ArrayDeque<Integer>();
        for(int id:group){
            if(!titles.containsKey(id)||!assigned.add(id))continue;
            if(graph.get(id).op==Op.READ)reads.add(id);
            else waiting.add(id);
        }
        if(!reads.isEmpty())columns.add(List.copyOf(reads));
        // An unfinished user drawing may be cyclic. Keep every gate visible.
        while(!waiting.isEmpty()){
            int id=waiting.remove();
            var n=graph.get(id);
            var inputs=new ArrayList<Integer>();
            for(int source:n.sources)if(titles.containsKey(source)&&assigned.add(source)){
                if(graph.get(source).op==Op.READ)inputs.add(source);
                else waiting.add(source);
            }
            // Distinct inputs on the same gate need separate outgoing lanes.
            for(int input:inputs)columns.add(List.of(input));
            levels.put(id,1);
        }
    }
    boolean reference(int id){
        var n=graph.get(id);
        if(n==null||!titles.containsKey(id))return false;
        return switch(n.op){
            case READ -> !CircuitBoard.isTap(n.state(id));
            case AND,OR,XOR,NOT,TRUE,FALSE -> true;
            default -> false;
        };
    }
}
