package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DiagramData.*;

import java.util.*;

/** Pin positions and hit paths for both zoom levels. Slots belong to the board, including unconnected pins. */
final class CircuitLeads {
    static final double DETAIL=1.55;
    private static final int PITCH=2, GAP=4;

    record Bank(int top,int bottom,int stride) {}
    static Bank bank(CircuitBoard board,boolean up){
        if(board==null||!board.needsBus())return new Bank(0,0,0);
        int stride=board.circuits.values().stream().filter(c->c.bundle)
                .mapToInt(c->PITCH*c.fields.size()+GAP).sum();
        int left=0,right=0;
        for(var t:board.terminals.values())if(t.right())right++;else left++;
        int top=Math.max(18,(stride+1)/2+2);
        int extended=top+Math.max(0,Math.max(left,right)-1)*stride;
        return up?new Bank(extended,top,stride):new Bank(top,extended,stride);
    }
    record Jack(Socket socket,String circuit,String field) {
        boolean single(){return !field.isEmpty();}
        boolean accepts(Jack b){
            return !socket.equals(b.socket)&&circuit.equals(b.circuit)&&field.equals(b.field);
        }
        Cable connect(Jack b,BusModel model){
            if(!accepts(b))throw new IllegalArgumentException("请连接同一电路的对应线号");
            var first=model.board(socket.owner()).circuits.get(circuit);
            var second=model.board(b.socket.owner()).circuits.get(circuit);
            if(!single()&&!compatible(first,second))throw new IllegalArgumentException("两束线号不一致，请放大后逐根连接");
            return new Cable(socket,b.socket,circuit,single()?Set.of(field):new LinkedHashSet<>(first.fields));
        }
    }
    record Pin(Pt at,boolean right,int band,double offset) {}
    record Path(Cable cable,Jack a,Jack b,List<Pt> vertices,List<Pt> normals,int band) {
        boolean touches(Jack jack){return a.equals(jack)||b.equals(jack);}
        boolean matches(Cable selection){
            return selection!=null&&cable.sameEnds(selection)
                    &&(!a.single()||selection.fields().contains(a.field));
        }
        Cable selection(){return a.single()?cable.only(a.field):cable;}
        Pt focus(){
            double longest=-1;
            Pt center=vertices.getFirst();
            for(int i=1;i<vertices.size();i++){
                var p=vertices.get(i-1);var q=vertices.get(i);
                if(p.dist(q)>longest){longest=p.dist(q);center=p.mix(q,.5);}
            }
            return center;
        }
    }
    final class Level {
        final Map<Jack,Pin> pins=new LinkedHashMap<>();
        final List<Path> paths=new ArrayList<>();
        Jack socket(Pt at,double radius){
            Jack closest=null;
            for(var e:pins.entrySet()){
                double d=e.getValue().at.dist(at);
                if(d<=radius){closest=e.getKey();radius=d;}
            }
            return closest;
        }
        Path closest(Pt at,double radius){
            Path closest=null;
            for(var path:paths){
                var pts=path.vertices;
                for(int i=1;i<pts.size();i++){
                    var a=pts.get(i-1);var b=pts.get(i);
                    double d=at.distanceToSegment(a,b);
                    if(d<=radius){radius=d;closest=path;}
                }
            }
            return closest;
        }
        void join(Cable cable,String field){
            var path=trace(cable,field);
            if(path!=null)paths.add(path);
        }
        Path trace(Cable cable,String field){
            var a=new Jack(cable.a(),cable.circuit(),field);
            var b=new Jack(cable.b(),cable.circuit(),field);
            var start=pins.get(a);var end=pins.get(b);
            if(start==null||end==null)return null;
            var track=guide==null?List.<Pt>of():guide.between(cable.a().owner(),cable.b().owner());
            var line=RailGuide.route(track,start,end);
            return new Path(cable,a,b,line,RailGuide.sections(line),start.band);
        }
    }
    final Level bundles=new Level(),singles=new Level();
    private final Map<Socket,Pt> peers=new HashMap<>();
    final RailGuide guide;
    // Expanding one run must not fan out the other arms of the turnout.
    Level expand(Cable focus){
        var level=new Level();
        var sockets=new HashSet<>(List.of(focus.a(),focus.b()));
        boolean changed;
        do{
            changed=false;
            for(var p:bundles.paths)if(focus.circuit().equals(p.cable.circuit())&&
                    (sockets.contains(p.cable.a())||sockets.contains(p.cable.b()))){
                changed|=sockets.add(p.cable.a());
                changed|=sockets.add(p.cable.b());
            }
        }while(changed);
        for(var src:List.of(bundles,singles)){
            src.pins.forEach((jack,pin)->{
                if((jack.circuit.equals(focus.circuit())&&sockets.contains(jack.socket))==jack.single())level.pins.put(jack,pin);
            });
            for(var p:src.paths)if(level.pins.containsKey(p.a)&&level.pins.containsKey(p.b))level.paths.add(p);
        }
        return level;
    }
    final Map<String,Bank> banks=new HashMap<>();

    CircuitLeads(BusModel model,Map<String,Pt> positions,Set<Cable> cables,StationArrangement drawing){
        guide=drawing==null?null:new RailGuide(drawing,model.p.plan);
        for(var c:cables){
            var a=positions.get(c.a().owner());var b=positions.get(c.b().owner());
            if(a==null||b==null)continue;
            var track = guide == null ? List.<Pt>of() : guide.between(c.a().owner(),c.b().owner());
            peers.putIfAbsent(c.a(), departure(track,a,b));
            peers.putIfAbsent(c.b(), departure(track.reversed(),b,a));
        }
        positions.forEach((id,at)->{
            var board=model.board(id);
            var bank=bank(board,drawing!=null&&drawing.above.contains(id));
            banks.put(id,bank);
            if(board!=null&&board.needsBus())place(id,at,board,bank);
        });
        // In a return both jacks face the same way. Reverse the displayed
        // row at the turning end so that individual strands never cross.
        var returning=new HashSet<Socket>();
        for(var c:cables){
            var a=bundles.pins.get(new Jack(c.a(),c.circuit(),""));
            var b=bundles.pins.get(new Jack(c.b(),c.circuit(),""));
            if(guide==null||a==null||b==null||a.right()!=b.right())continue;
            var track=guide.between(c.a().owner(),c.b().owner());
            if(track.size()!=3)continue;
            returning.add(Math.abs(track.getFirst().y()-track.get(1).y())<.001?c.b():c.a());
        }
        singles.pins.replaceAll((jack,pin)->{
            if(!returning.contains(jack.socket()))return pin;
            var mid=bundles.pins.get(new Jack(jack.socket(),jack.circuit(),""));
            double delta=2*(mid.offset()-pin.offset());
            return new Pin(pin.at().add(0,delta),pin.right(),pin.band(),pin.offset()+delta);
        });
        for(var c:cables){
            bundles.join(c,"");
            for(String f:c.fields())singles.join(c,f);
        }
    }

    // On a returning leg the far box can be on the opposite side of the
    // actual first edge. Face that edge, keeping the through row nearest centre.
    private static Pt departure(List<Pt> track, Pt at, Pt peer) {
        if (track.size() < 2) return peer;
        double dx = track.get(1).x() - track.getFirst().x();
        if (dx * (peer.x() - at.x()) >= 0) return peer;
        return new Pt(at.x() + dx, peer.y());
    }

    private void place(String id,Pt at,CircuitBoard board,Bank shape){
        // Mirror a whole symbol when the station runs the opposite way. Keep its through
        // terminal on the same baseline as its neighbour even on a three-leg turnout.
        int score=0;
        for(var t:board.terminals.entrySet()){
            var peer=peers.get(new Socket(id,t.getKey()));
            if(peer==null||Math.abs(peer.x()-at.x())<.1)continue;
            int weight=Math.abs(peer.y()-at.y())<.1?3:1;
            score+=((peer.x()>at.x())==t.getValue().right()?weight:-weight);
        }
        var sides=new LinkedHashMap<Socket,Boolean>();
        boolean facing=true;
        for(var t:board.terminals.entrySet()){
            var socket=new Socket(id,t.getKey());
            var peer=peers.get(socket);
            if(peer==null||Math.abs(peer.x()-at.x())<.1)facing=false;
            else sides.put(socket,peer.x()>at.x());
        }
        // At a turnout the two diverging ports can face opposite directions.
        int rightCount=Collections.frequency(sides.values(),true);
        int capacity=(shape.top+shape.bottom)/shape.stride;
        if(!facing||Math.max(rightCount,sides.size()-rightCount)>capacity){
            sides.clear();
            for(var t:board.terminals.entrySet())sides.put(new Socket(id,t.getKey()),t.getValue().right()!=(score<0));
        }
        for(boolean right:List.of(false,true)){
            var sockets=sides.keySet().stream().filter(s->sides.get(s)==right).sorted(Comparator.comparingDouble(s->{
                        var peer=peers.get(s);
                        return peer==null?Double.MAX_VALUE:Math.abs(peer.y()-at.y());
                    })).toList();
            for(int i=0;i<sockets.size();i++){
                var socket=sockets.get(i);
                double branch=(shape.top>shape.bottom?-i:i)*shape.stride;
                double top=-shape.stride*.5;
                int band=0;
                for(var e:board.circuits.entrySet()){
                    var c=e.getValue();
                    if(!c.bundle)continue;
                    double height=c.fields.size()*PITCH+GAP;
                    var center=at.add(right?53:-53,branch+top+height/2);
                    bundles.pins.put(new Jack(socket,e.getKey(),""),new Pin(center,right,band,top+height/2));
                    for(int j=0;j<c.fields.size();j++){
                        double offset=(j-(c.fields.size()-1)*.5)*PITCH;
                        singles.pins.put(new Jack(socket,e.getKey(),c.fields.get(j)),
                                new Pin(center.add(0,offset),right,band,top+height/2+offset));
                    }
                    top+=height;
                    band++;
                }
            }
        }
    }
}
