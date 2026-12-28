package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

/** The sign of a gate's output along its drawing axis (+down or +right).
 * Vote once per connected socket, using centres, never the previous socket
 * positions. This makes both ends of a link independent of traversal order. */
final class GateFacing {
    private final Map<Integer,Integer> votes=new HashMap<>();

    GateFacing(LogicGraph graph,Map<Integer,Double> positions){
        for(var n:graph.nodes){
            var to=positions.get(n.id);
            if(to==null)continue;
            for(int id:n.sources){
                var from=positions.get(id);
                if(from==null||id==0)continue;
                var sign=Double.compare(to,from);
                votes.merge(id,sign,Integer::sum);
                votes.merge(n.id,sign,Integer::sum);
            }
        }
    }
    void destination(int id,double from,double to){
        votes.merge(id,Double.compare(to,from),Integer::sum);
    }
    int direction(LogicGraph.Node n,int fallback){
        if(!n.canFlip())return fallback;
        if(n.facing!=0)return Integer.signum(n.facing);
        int sign=Integer.signum(votes.getOrDefault(n.id,0));
        return sign==0?fallback:sign;
    }
}
