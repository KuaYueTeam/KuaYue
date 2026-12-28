package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;

import java.util.*;

/** One strip per bundle field. The two banks have their own ordering. A split
 * uses successive rows, while the components along a branch stay in series. */
final class RelayRows {
    static final int WIDTH=480, STEP=40;
    final Map<String,Integer> rows=new LinkedHashMap<>();
    final List<Integer> breaks=new ArrayList<>();
    final List<List<Integer>> groups=new ArrayList<>();
    final Map<String,Point> placements=new HashMap<>();
    private final Map<String,List<Wire>> links=new LinkedHashMap<>();
    int height;

    RelayRows(Circuit c,TerminalJunctions ends){
        // Splitting a shared terminal on one field must not move the remaining fields.
        var rightEnds=new HashSet<String>();
        var leftEnds=new HashSet<String>();
        for(var j:ends.joints.values())(j.right()?rightEnds:leftEnds).addAll(j.ends());
        int count=Math.max(rightEnds.size(),leftEnds.size());
        for(var w:ends.visible){
            links.computeIfAbsent(ends.point(w.a()),k->new ArrayList<>()).add(w);
            links.computeIfAbsent(ends.point(w.b()),k->new ArrayList<>()).add(w);
        }
        for(var field:c.fields){
            var bank=ends.joints.values().stream().filter(j->j.field().equals(field)).toList();
            var left=bank.stream().filter(j->!j.right()).toList();
            var right=bank.stream().filter(TerminalJunctions.Joint::right).toList();
            for(var side:List.of(left,right))for(int i=0;i<side.size();i++)
                rows.put(side.get(i).point(),height+(count-side.size()+1+2*i)*STEP/2);
            height+=count*STEP;
            breaks.add(height);
        }
        var feeds=new HashMap<String,List<Integer>>();
        for(var f:c.feeds)feeds.computeIfAbsent(ends.point(f.point()),k->new ArrayList<>()).add(f.source());
        var visited=new HashSet<Wire>();
        var columns=new LinkedHashMap<String,Map<Integer,List<Integer>>>();
        for(var joint:ends.joints.values())for(var first:links.getOrDefault(joint.point(),List.of())){
            if(!visited.add(first))continue;
            var chain=new ArrayList<Wire>();
            var interior=new ArrayList<String>();
            var current=joint.point();
            var w=first;
            while(true){
                chain.add(w);
                current=ends.point(ends.point(w.a()).equals(current)?w.b():w.a());
                if(ends.joints.containsKey(current))break;
                interior.add(current);
                var incident=links.getOrDefault(current,List.of());
                if(incident.size()!=2)break;
                w=incident.get(0).equals(w)?incident.get(1):incident.get(0);
                if(!visited.add(w))break;
            }
            var other=ends.joints.get(current);
            if(other!=null&&(!joint.field().equals(other.field())||other.right()==joint.right()))continue;
            // Never infer the layout of an arbitrary internal mesh or a disconnected drawing.
            if(other==null&&links.get(current).size()!=1)continue;
            boolean backwards=joint.right();
            if(backwards){Collections.reverse(interior);Collections.reverse(chain);}
            int y=rows.get(joint.point());
            if(other!=null&&links.get(joint.point()).size()>links.get(current).size())y=rows.get(current);
            int start=backwards&&other==null?WIDTH/2:0;
            int stop=!backwards&&other==null?WIDTH/2:WIDTH;
            int slots=interior.size()+(other!=null?1:0);
            if(other!=null&&interior.size()==2&&chain.get(1).contact()){
                // Leave the whole contact rail available under the input columns.
                placements.put(interior.getFirst(),new Point(WIDTH/12,y));
                placements.put(interior.getLast(),new Point(WIDTH-WIDTH/12,y));
            }else if(other==null&&interior.size()==1){
                int edge=backwards?WIDTH:0;
                placements.put(interior.getFirst(),new Point((WIDTH/2+edge)/2,y));
            }else for(int i=0;i<interior.size();i++){
                int x=start+(stop-start)*(i+(start==0?1:0))/slots;
                placements.put(interior.get(i),new Point(x,y));
            }
            var controls=columns.computeIfAbsent(joint.field(),k->new LinkedHashMap<>());
            int index=0;
            for(var link:chain)if(link.control()>0)
                controls.computeIfAbsent(index++,k->new ArrayList<>()).add(link.control());
            for(var point:interior)for(int id:feeds.getOrDefault(point,List.of()))
                controls.computeIfAbsent(-1,k->new ArrayList<>()).add(id);
        }
        for(String field:c.fields)for(var ids:columns.getOrDefault(field,Map.of()).values())
            groups.add(List.copyOf(new LinkedHashSet<>(ids)));
    }

    /** Only for a new generated definition. Opening a project or moving a junction
     * must never snap a custom drawing back to the builtin arrangement. */
    static void arrange(CircuitBoard board){
        for(var c:board.circuits.values()){
            if(!c.bundle||c.points.isEmpty())continue;
            var layout=new RelayRows(c,new TerminalJunctions(board,c));
            if(layout.placements.keySet().equals(c.points.keySet()))c.points.putAll(layout.placements);
        }
    }
}
