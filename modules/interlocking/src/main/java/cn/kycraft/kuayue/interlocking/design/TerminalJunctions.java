package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import java.util.*;

/** The editable junctions are the actual permanent connections, independent of relay state.
 * Individual sockets remain addresses for attaching a lead or separating a branch. */
final class TerminalJunctions {
    record Joint(String point, String field, List<String> ends, boolean right) {}
    final Map<String,Joint> joints=new LinkedHashMap<>();
    final List<Wire> visible=new ArrayList<>();
    private final Map<Wire,List<Wire>> parallel=new HashMap<>();
    private final Map<String,String> aliases=new HashMap<>();
    private final Map<String,Set<String>> links=new HashMap<>();

    private TerminalJunctions(Circuit circuit){
        for(var w:circuit.wires)if(!w.contact()){
            links.computeIfAbsent(w.a(),k->new HashSet<>()).add(w.b());
            links.computeIfAbsent(w.b(),k->new HashSet<>()).add(w.a());
        }
    }
    TerminalJunctions(CircuitBoard board,Circuit circuit){
        this(circuit);
        for(var name:circuit.fields)for(var terminal:board.terminals.keySet()){
            String source=pin(terminal,name);
            if(aliases.containsKey(source))continue;
            var connected=connected(source);
            boolean right=board.terminals.get(terminal).right();
            var ends=board.terminals.keySet().stream()
                    .filter(t->board.terminals.get(t).right()==right&&connected.contains(pin(t,name))).toList();
            var joint=new Joint(source,name,ends,right);
            joints.put(source,joint);
            for(var t:ends)aliases.put(pin(t,name),source);
        }
        // Only identical plain leads may share a stroke. Each contact still exists,
        // even when its control is also read by another contact.
        var first=new HashMap<Set<String>,Wire>();
        for(var w:circuit.wires){
            if(w.contact()){visible.add(w);continue;}
            var a=point(w.a());var b=point(w.b());
            if(a.equals(b))continue;
            var other=first.putIfAbsent(Set.of(a,b),w);
            if(other==null)visible.add(w);
            else parallel.computeIfAbsent(other,k->new ArrayList<>()).add(w);
        }
    }
    /** Expose the common branch before cutting/inserting in a displayed shared lead. */
    void prepare(Circuit c,Wire lead){
        var rest=parallel.get(lead);
        if(rest==null)return;
        for(var w:rest)c.wires.remove(w);
        for(var t:List.of(point(lead.a()),point(lead.b()))){
            var joint=joints.get(t);
            if(joint==null||joint.ends().size()<2)continue;
            var connected=new TerminalJunctions(c).connected(t);
            for(var leg:joint.ends()){
                var id=pin(leg,joint.field());
                if(!connected.contains(id))c.connect(t,id);
            }
        }
    }
    String point(String id){return aliases.getOrDefault(id,id);}
    private Set<String> connected(String start){
        var found=new HashSet<String>();
        var todo=new ArrayDeque<String>();
        todo.add(start);
        while(!todo.isEmpty()){
            String id=todo.remove();
            if(found.add(id))todo.addAll(links.getOrDefault(id,Set.of()));
        }
        return found;
    }

    /** Separate just one leg. If it was the centre of a star, the other legs still share the joint. */
    static void separate(Circuit c,String pin){
        var neighbours=new LinkedHashSet<String>();
        c.wires.removeIf(w->{
            if(w.contact())return false;
            if(w.a().equals(pin))neighbours.add(w.b());
            else if(w.b().equals(pin))neighbours.add(w.a());
            else return false;
            return true;
        });
        String first=null;
        for(var n:neighbours){
            if(first==null)first=n;
            else if(!new TerminalJunctions(c).connected(first).contains(n))c.connect(first,n);
        }
    }
}
