package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import java.util.*;

/**
 * A local voltage read belongs to the point it samples. Follow that signal
 * through the gates which use it, without joining any electrical nets.
 * The original node and socket ids remain the only editable addresses.
 */
final class RelayFlow {
    record Stage(int id,List<String> points,boolean fromRight,int depth){}
    final Map<Integer,String> taps=new LinkedHashMap<>();
    final Map<Integer,Stage> gates=new LinkedHashMap<>();
    final Map<Integer,List<String>> destinations=new LinkedHashMap<>();
    final Set<Integer> inline=new HashSet<>();

    record Interval(double left,double right){
        boolean covers(double x){return x>left&&x<right;}
    }
    /** A vertical drop may pass behind a symbol in a crowded drawing.
     * Never move a gate onto another gate just to avoid a drop. */
    static double place(double x,int radius,double left,double right,List<Interval> occupied,Collection<Pt> drops){
        var options=new ArrayList<Double>();
        options.add(x);
        for(var slot:occupied){options.add(slot.left);options.add(slot.right);}
        for(var pt:drops){options.add(pt.x()-radius-5);options.add(pt.x()+radius+5);}
        double best=x,cost=Double.POSITIVE_INFINITY;
        for(double candidate:options){
            if(candidate<left+radius+6||candidate>right-radius-6)continue;
            if(occupied.stream().anyMatch(slot->slot.covers(candidate)))continue;
            double distance=Math.abs(candidate-x);
            if(drops.stream().anyMatch(pt->Math.abs(pt.x()-candidate)<radius+4))distance+=right-left;
            if(distance<cost){best=candidate;cost=distance;}
        }
        return best;
    }

    RelayFlow(Circuit c,TerminalJunctions ends,String owner,String circuit){
        String prefix=tap(circuit,"");
        for(var n:c.logic.nodes){
            if(n.op!=Op.READ||!(CombinationTemplate.SELF.equals(n.target)||owner.equals(n.target))
                    ||n.reader!=null||n.merged||!n.range.isEmpty()||!n.combine.isEmpty()||!n.also.isEmpty())continue;
            var ids=new ArrayList<>(n.extra.keySet());
            ids.add(n.id);
            for(int id:ids){
                String port=n.state(id);
                if(port==null||!port.startsWith(prefix))continue;
                var point=ends.point(port.substring(prefix.length()));
                if(ends.joints.containsKey(point)||c.points.containsKey(point))taps.put(id,point);
            }
        }
        if(taps.isEmpty())return;
        inline.addAll(taps.keySet());
        for(var f:c.feeds)
            destinations.computeIfAbsent(f.source(),k->new ArrayList<>()).add(ends.point(f.point()));
        var order=LogicPlacement.arrange(c.logic);
        var logic=c.logic.nodes.stream().filter(n->n.op.gate()||n.op==Op.NOT)
                .sorted(Comparator.comparingInt(n->order.get(n.id).x())).toList();
        var dependencies=new LinkedHashMap<Integer,Set<String>>();
        for(var n:logic){
            var sources=new LinkedHashSet<String>();
            for(int src:n.sources){
                if(taps.containsKey(src))sources.add(taps.get(src));
                else sources.addAll(dependencies.getOrDefault(src,Set.of()));
            }
            if(!sources.isEmpty())dependencies.put(n.id,sources);
        }
        var depth=new HashMap<Integer,Integer>();
        for(var n:logic.reversed()){
            if(!dependencies.containsKey(n.id))continue;
            int d=depth.getOrDefault(n.id,0);
            for(int src:n.sources)depth.merge(src,d+1,Math::max);
            var points=List.copyOf(dependencies.get(n.id));
            boolean right=points.stream().map(ends.joints::get).filter(Objects::nonNull)
                    .findFirst().map(TerminalJunctions.Joint::right).orElse(true);
            gates.put(n.id,new Stage(n.id,points,right,d));
            inline.add(n.id);
        }
    }
}
