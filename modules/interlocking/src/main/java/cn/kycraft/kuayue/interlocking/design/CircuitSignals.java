package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

/** Trace every dependency, but draw only the wiring between exposed sockets on the overview.
 * Both views are projections of the same receiving expressions. */
final class CircuitSignals {
    enum Port { INPUT, RESULT, STATE, TAP }
    record Link(Page from,Page to,Page drawing,int node) {}
    final Set<Link> links=new LinkedHashSet<>();
    private final Set<Link> wires=new LinkedHashSet<>();

    static Port port(InterlockingProject p,String owner,Node read,int id){
        String target=p.bus.target(owner,read.target);
        String key=p.combinations.mapped(owner,read.target,read.state(id));
        if(CircuitBoard.isTap(key))return Port.TAP;
        if(!target.equals(owner)||key.startsWith("#"))return Port.INPUT;
        var field=p.definition(new Page(owner,key));
        if(field==null)return Port.INPUT;
        return field.state()?Port.STATE:field.type()==Op.RESULT?Port.RESULT:Port.INPUT;
    }

    CircuitSignals(InterlockingProject p){
        var queue=new ArrayDeque<Page>();
        // Unused virtual defaults for all possible routes are not installed
        // wiring. Follow a default only if a real drawing actually reads it.
        for(var page:p.pages()){
            var m=p.definition(page);
            if(m.device()||!p.combinations.origin(page).equals("默认")||m.type()==Op.RESULT&&
                    m.relayKind(p.combinations.templateCode(page.owner()),p.graph(page).output()).physical())queue.add(page);
        }
        p.bus.boards.forEach((owner,b)->b.circuits.forEach((name,c)->
                collect(p,owner,new Page(owner,"%"+name),c.logic,c.connections(),true,queue)));
        var seen=new HashSet<Page>();
        while(!queue.isEmpty()){
            var page=queue.remove();
            if(!seen.add(page)||p.definition(page)==null||p.combinations.placeholder(page)
                    ||p.combinations.receivesExternally(page))continue;
            var scope=p.combinations.scope(page);
            var graph=p.graph(page);
            collect(p,scope,page,graph,graph.connections(),false,queue);
            if(!scope.equals(page.owner())){
                var out=graph.output();
                if(out!=null&&out.sources.stream().anyMatch(id->id!=0))
                    link(new Page(scope,page.member()),page,page,out.id,true);
            }
        }
        p.edits.externalBindings.forEach((key,b)->{
            if(b.terminalDevice().isBlank())return;
            var local=Page.parse(key);
            var pin=new Page(b.terminalDevice(),local.member());
            if(b.publish())link(local,pin,local,0,true);
            if(b.subscribe()||p.combinations.receivesExternally(local))link(pin,local,local,0,true);
        });
    }

    private void collect(InterlockingProject p, String owner, Page drawing, LogicGraph g, Set<Integer> used,
                         boolean circuit, Deque<Page> queue) {
        var to = new Page(owner, drawing.member());
        for (var n : g.nodes) {
            if (n.op != Op.READ) continue;
            String target = circuit ? p.bus.target(owner, n.target) : n.target;
            if (!p.objects.containsKey(target)) continue;
            n.forEachRead(used, (socket, key) -> {
                String port = circuit ? p.combinations.mapped(owner, n.target, key) : key;
                for (String source : p.grouped(n, port) ? p.scope(target, n.range) : List.of(target)) {
                    var from = new Page(source, port);
                    if (p.definition(from) != null) queue.add(from);
                    if (source.equals(owner)) continue;
                    var wire = !circuit && isWire(p, g, drawing, from, to, socket);
                    link(from, to, drawing, socket, wire);
                }
            });
        }
    }

    private static boolean isWire(InterlockingProject p, LogicGraph g, Page drawing, Page from, Page to, int socket) {
        if (p.combinations.inputs.containsKey(drawing.id()) || p.panelElements.containsKey(drawing.owner()))
            return CircuitAttributes.lead(p, drawing, g, socket) == Lead.WIRE;
        if (p.panelElements.containsKey(from.owner())) return false;

        // Show the driver and the actual field feedback. A condition used by a local
        // output (e.g. direction inside a code rule) isn't a separate station wire.
        var result = p.definition(drawing);
        if (result != null && result.device())
            return !drawing.equals(to) || g.output().sources.contains(socket);
        if (!from.owner().equals(p.combinations.master(to.owner()))) return false;
        var field = p.schema(from.owner()).members().get(from.member());
        return field != null && field.access() == ObjectSchema.Access.FEEDBACK;
    }

    Set<Link> visible(Page focus, boolean all, Collection<String> parts) {
        if (all) return links;
        if (focus == null && parts.isEmpty()) return wires;
        var result = new LinkedHashSet<>(wires);
        for (var link : links)
            if (focus != null ? link.drawing().equals(focus)
                    : parts.contains(link.from().owner()) || parts.contains(link.to().owner())) result.add(link);
        return result;
    }
    private void link(Page from,Page to,Page drawing,int node,boolean wire){
        if(from.owner().equals(to.owner()))return;
        var link=new Link(from,to,drawing,node);
        links.add(link);
        if(wire)wires.add(link);
    }
}
