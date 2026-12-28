package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

/** Digital connections are a projection of the authored readers and drivers.
 * Do not create a second set of editable connections apart from the program. */
final class CircuitSignals {
    enum Port { INPUT, RESULT, STATE, TAP }
    record Link(Page from,Page to,Page drawing,int node) {}
    final Set<Link> links=new LinkedHashSet<>();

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
                    link(new Page(scope,page.member()),page,page,out.id);
            }
        }
        p.edits.externalBindings.forEach((key,b)->{
            if(b.terminalDevice().isBlank())return;
            var local=Page.parse(key);
            var pin=new Page(b.terminalDevice(),local.member());
            if(b.publish())link(local,pin,local,0);
            if(b.subscribe()||p.combinations.receivesExternally(local))link(pin,local,local,0);
        });
    }

    private void collect(InterlockingProject p,String owner,Page drawing,LogicGraph g,Set<Integer> used,boolean circuit,Deque<Page> queue){
        var to=new Page(owner,drawing.member());
        for(var n:g.nodes){
            if(n.op!=Op.READ)continue;
            String target=circuit?p.bus.target(owner,n.target):n.target;
            if(!p.objects.containsKey(target))continue;
            for(String key:n.reads(used)){
                String port=circuit?p.combinations.mapped(owner,n.target,key):key;
                for(String source:p.grouped(n,port)?p.scope(target,n.range):List.of(target)){
                    var from=new Page(source,port);
                    link(from,to,drawing,n.id);
                    if(p.definition(from)!=null)queue.add(from);
                }
            }
        }
    }
    Set<Link> visible(InterlockingProject p, Page focus, boolean all) {
        if (all) return links;
        var result = new LinkedHashSet<Link>();
        for (var link : links) {
            if (!CircuitAttributes.attribute(p, link.drawing()) || link.drawing().equals(focus))
                result.add(link);
        }
        return result;
    }
    private void link(Page from,Page to,Page drawing,int node){
        if(!from.owner().equals(to.owner()))links.add(new Link(from,to,drawing,node));
    }
}
