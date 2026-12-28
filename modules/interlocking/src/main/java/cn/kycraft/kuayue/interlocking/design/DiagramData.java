package cn.kycraft.kuayue.interlocking.design;

import java.util.*;
import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;

/** Coordinates are presentation only. Cables name both physical terminal IDs regardless of layout. */
record DiagramData(Map<String,Point> positions, Map<String,String> groups,
                   Set<String> basic, Set<String> explicit, Set<Cable> cables,
                   Map<String,String> origins, Map<String,String> panelTitles, Map<String,Anchor> anchors, Map<String,Boolean> vertical,
                   Map<String,PanelLayout> desks, Map<String,String> graphOrigins,
                   Map<String,String> externalOrigins, Map<String,Set<String>> panelParts,
                   Set<Cable> generatedCables) {
    // A drawing anchor carries no I/O address. Many instances can refer to the same site.
    record Anchor(String device,String span,double t,int dx,int dy) {}
    record Socket(String owner,String terminal) {}
    // Store only conductors actually joined. A template gaining another field cannot wire it
    // behind the author's back. Each named circuit has its own independent connection.
    record Cable(Socket a, Socket b, String circuit, Set<String> fields) {
        Cable {
            if(circuit.isBlank()||fields.isEmpty())throw new IllegalArgumentException("未选择导线");
            fields=Collections.unmodifiableSet(new LinkedHashSet<>(fields));
            if(a.equals(b))throw new IllegalArgumentException("两个端子相同");
            if(a.owner().compareTo(b.owner())>0 || a.owner().equals(b.owner())&&a.terminal().compareTo(b.terminal())>0){
                var t=a;a=b;b=t;
            }
        }
        boolean sameEnds(Cable other){
            return a.equals(other.a)&&b.equals(other.b)&&circuit.equals(other.circuit);
        }
        Cable only(String field){
            if(!fields.contains(field))throw new IllegalArgumentException("导线不存在");
            return new Cable(a,b,circuit,Set.of(field));
        }
        boolean involves(String id){return a.owner().equals(id)||b.owner().equals(id);}
        boolean touches(Socket s){return a.equals(s)||b.equals(s);}
    }
    DiagramData(){
        this(new LinkedHashMap<>(),new LinkedHashMap<>(),new LinkedHashSet<>(),new LinkedHashSet<>(),
                new LinkedHashSet<>(),new LinkedHashMap<>(),new LinkedHashMap<>(),new LinkedHashMap<>(),new LinkedHashMap<>(),new LinkedHashMap<>(),
                new LinkedHashMap<>(),new LinkedHashMap<>(),new LinkedHashMap<>(),new LinkedHashSet<>());
    }
    void copyTo(DiagramData target){
        if(generatedCables!=null)target.generatedCables.addAll(generatedCables);
        if(graphOrigins!=null)target.graphOrigins.putAll(graphOrigins);
        if(externalOrigins!=null)target.externalOrigins.putAll(externalOrigins);
        if(panelParts!=null)panelParts.forEach((area,parts)->target.panelParts.put(area,new LinkedHashSet<>(parts)));
        if(desks!=null)target.desks.putAll(desks);
        if(vertical!=null)target.vertical.putAll(vertical);
        if(anchors!=null)target.anchors.putAll(anchors);
        target.positions.putAll(positions);target.groups.putAll(groups);
        target.basic.addAll(basic);target.explicit.addAll(explicit);target.cables.addAll(cables);
        target.origins.putAll(origins);target.panelTitles.putAll(panelTitles);
    }
    void attach(String child,String parent){
        var visited=new HashSet<String>();
        visited.add(child);
        for(String id=parent;id!=null&&!id.isBlank();id=groups.get(id))
            if(!visited.add(id))throw new IllegalArgumentException("组合不能包含自身");
        if(parent.isEmpty())groups.remove(child);else groups.put(child,parent);
    }
    static Set<Cable> connections(InterlockingProject p){
        var data=p.edits.diagram;
        var result=new LinkedHashSet<>(data.cables);
        p.bus.neighbors.forEach((a,b)->{
            if(a.owner().compareTo(b.owner())>0||data.explicit.contains(a.owner())||data.explicit.contains(b.owner()))return;
            var start=p.bus.mount(a.owner()).terminal(a.leg());
            var end=p.bus.mount(b.owner()).terminal(b.leg());
            if(start==null||end==null)return;
            var left=p.bus.board(a.owner());var right=p.bus.board(b.owner());
            if(left==null||right==null)return;
            p.edits.buses.get(p.bus.parents.get(a.owner())).bundles.forEach((name,fields)->{
                var first=left.circuits.get(name);var second=right.circuits.get(name);
                if(!compatible(first,second)||!new HashSet<>(first.fields).equals(new HashSet<>(fields)))return;
                result.add(new Cable(new Socket(a.owner(),start),new Socket(b.owner(),end),name,new LinkedHashSet<>(fields)));
            });
        });
        return result;
    }
    // Materialize generated adjacency exactly once. Moving a box never re-runs topology inference.
    static void freeze(InterlockingProject p){
        var data=p.edits.diagram;
        data.cables.addAll(connections(p));
        data.explicit.addAll(p.bus.parents.keySet());
    }
    static void connect(InterlockingProject p,Cable cable){
        if(!valid(p.bus,cable))throw new IllegalArgumentException("请连接同一电路的对应线号");
        freeze(p);
        p.edits.diagram.update(cable,true);
    }
    static void disconnect(InterlockingProject p,Cable cable){
        freeze(p);
        p.edits.diagram.update(cable,false);
    }
    void update(Cable change, boolean add){
        update(cables,change,add);
        if(!add)update(generatedCables,change,false);
    }
    void accept(Cable change){
        update(cables,change,true);
        update(generatedCables,change,true);
    }
    private static void update(Set<Cable> cables,Cable change,boolean add){
        var fields=new LinkedHashSet<String>();
        cables.removeIf(c->{
            if(!change.sameEnds(c))return false;
            fields.addAll(c.fields);
            return true;
        });
        if(add)fields.addAll(change.fields);else fields.removeAll(change.fields);
        if(!fields.isEmpty())cables.add(new Cable(change.a,change.b,change.circuit,fields));
    }
    static boolean valid(BusModel model,Cable cable){
        for(var side:List.of(cable.a,cable.b)){
            var board=model.board(side.owner());
            if(board==null||!board.terminals.containsKey(side.terminal()))return false;
            var c=board.circuits.get(cable.circuit);
            if(c==null||!c.bundle||!c.fields.containsAll(cable.fields))return false;
        }
        return true;
    }
    static boolean compatible(Circuit a,Circuit b){
        return a!=null&&b!=null&&a.bundle&&b.bundle&&new HashSet<>(a.fields).equals(new HashSet<>(b.fields));
    }
    void wire(BusModel model,CircuitNetwork net){
        for(var cable:connections(model.p)){
            var a=cable.a;var b=cable.b;
            if(!valid(model,cable)){
                model.issues.add(model.p.name(a.owner())+" 与 "+model.p.name(b.owner())+" 的 "+cable.circuit+" 端子或线号已失效");
                continue;
            }
            for(String field:cable.fields)net.join(
                    new InterlockingProject.Page(a.owner(),tap(cable.circuit,pin(a.terminal(),field))),
                    new InterlockingProject.Page(b.owner(),tap(cable.circuit,pin(b.terminal(),field))),null,false);
        }
    }
}
