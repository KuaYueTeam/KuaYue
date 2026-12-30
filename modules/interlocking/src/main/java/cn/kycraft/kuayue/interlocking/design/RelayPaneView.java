package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DraftSurface.*;
import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import java.util.*;
import java.util.function.IntFunction;

/** The upper drawing has its own compact node grid. The lower drawing uses
 * editable circuit coordinates. Voltage reads stay at their actual taps. */
final class RelayPaneView {
    final RelayRows rows;
    final SignalColumns signals;
    final Map<Integer,Pt> gates=new LinkedHashMap<>(), reads=new LinkedHashMap<>();
    final Map<Integer,Integer> radii=new HashMap<>();
    final Map<Wire,Pt> contacts=new LinkedHashMap<>();
    final RelayFlow flow;
    private final TerminalJunctions terminals;
    private final int leftCount,rightCount;
    private final Circuit c;
    private final CircuitDrawing view;
    private final String owner;
    private final Map<Integer,String> deviceHeaders=new HashMap<>();
    private double xScale,yScale,offsetX,offsetY;
    int scroll;
    private int maxScroll;
    final Map<Integer,Integer> directions=new HashMap<>();
    private final Set<Integer> leftSockets=new HashSet<>();
    final Set<Integer> lower=new HashSet<>();
    final Map<Integer,CircuitSignals.Port> portTypes=new HashMap<>();
    int top,bottom,lowerScroll;
    private int lowerMax;
    RelayPaneView(CircuitDrawing view,Circuit c,TerminalJunctions terminals,IntFunction<String> names,String owner,String circuit){
        this.view=view;
        this.owner=owner;
        this.terminals=terminals;
        this.c=c;
        rows=new RelayRows(c,terminals);
        flow=new RelayFlow(c,terminals,owner,circuit);
        signals=new SignalColumns(c.logic,rows.groups,names,flow.inline);
        for(var column:signals.columns)for(int id:column){
            var type=CircuitSignals.port(view.project(),owner,c.logic.get(id),id);
            portTypes.put(id,type);
            if(type==CircuitSignals.Port.RESULT||type==CircuitSignals.Port.STATE)lower.add(id);
        }
        for(int id:signals.levels.keySet()){
            var sources=c.logic.get(id).sources.stream().filter(i->i!=0).toList();
            if(!sources.isEmpty()&&sources.stream().allMatch(lower::contains))lower.add(id);
        }
        leftCount=(int)terminals.joints.values().stream().filter(j->!j.right()).flatMap(j->j.ends().stream()).distinct().count();
        rightCount=(int)terminals.joints.values().stream().filter(TerminalJunctions.Joint::right).flatMap(j->j.ends().stream()).distinct().count();
    }
    boolean scroll(double delta){
        if(view.my>=bottom&&lowerMax>0){
            lowerScroll=Math.clamp(lowerScroll-(int)Math.round(delta*14),0,lowerMax);
            return true;
        }
        if(view.my>=top||maxScroll==0)return false;
        scroll=Math.clamp(scroll-(int)Math.round(delta*14),0,maxScroll);
        return true;
    }

    void arrange(Map<Integer,Pt> outputs,Map<CircuitDetailView.Input,Pt> inputs){
        leftSockets.clear();directions.clear();
        deviceHeaders.clear();
        reads.clear();gates.clear();radii.clear();exits.clear();contacts.clear();
        leftEdge=60+Math.max(0,leftCount-1)*24;
        rightEdge=view.width-18-Math.max(0,rightCount-1)*24;
        top=arrangeBank(false);
        bottom=view.height-arrangeBank(true);
        reads.forEach((id,at)->outputs.put(id,at.add((leftSockets.contains(id)?-1:1)*(radii.get(id)-2),0)));
        var axis=new HashMap<Integer,Double>();
        reads.forEach((id,at)->axis.put(id,at.y()));
        gates.forEach((id,at)->axis.put(id,at.y()));
        var facing=new GateFacing(c.logic,axis);
        gates.forEach((id,at)->{
            var n=c.logic.get(id);
            int sign=facing.direction(n,lower.contains(id)?-1:1);
            directions.put(id,sign);
            for(int i=0;i<n.sources.size();i++)inputs.put(new CircuitDetailView.Input(id,i),
                    at.add((i-(n.sources.size()-1)*.5)*12,-7*sign));
            outputs.put(id,at.add(0,7*sign));
        });
        // In a symbol, columns and rows are separate units. Changing the
        // camera keeps mouse placement and drawing inverse to each other.
        reads.forEach((id,at)->exits.put(id,outputs.get(id).add(leftSockets.contains(id)?-5:5,0)));
        gates.forEach((id,at)->exits.put(id,(directions.get(id)>0)!=lower.contains(id)?outputs.get(id):at.add(radii.get(id)+5,directions.get(id)*12)));
        strip=rows.height>0?13:0;
        int available=Math.max(1,bottom-top-strip-5);
        xScale=Math.max(1,rightEdge-leftEdge)/RelayRows.WIDTH;
        yScale=rows.height==0?1:(double)available/rows.height;
        offsetX=leftEdge-view.width*.5;
        offsetY=top+strip+2-view.height*.5;
    }

    private int arrangeBank(boolean below){
        var columns=signals.columns.stream().map(group->group.stream().filter(id->lower.contains(id)==below).toList())
                .filter(column->!column.isEmpty()).toList();
        int margin=Math.max(0,(rightEdge-leftEdge)/13);
        int left=leftEdge+margin,right=Math.max(left+60,rightEdge-margin);
        if(columns.size()*58>right-left){left=36;right=Math.max(left+60,view.width-8);}
        // Reserve the actual caption width for each column. One long name
        // must neither wrap every group nor be renamed only at one end.
        int[] cells=new int[columns.size()];
        for(int i=0;i<cells.length;i++){
            int span=columns.get(i).stream().mapToInt(id->fontWidth(signals.titles.get(id))).max().orElse(0);
            var first=columns.get(i).getFirst();
            var reader=c.logic.get(first);
            if(!reader.extra.isEmpty()&&columns.get(i).size()>1){
                var p=view.project();
                var name=p.name(p.bus.target(owner,reader.target));
                deviceHeaders.put(first,name);
                span=Math.max(span,fontWidth(name));
            }
            cells[i]=Math.min(right-left,Math.max(44,span+25));
        }
        int y=0;
        for(int i=0;i<cells.length;){
            int end=i,total=0;
            while(end<cells.length&&total+cells[end]<=right-left)total+=cells[end++];
            var band=columns.subList(i,end);
            int depth=band.stream().mapToInt(col->col.size()+(deviceHeaders.containsKey(col.getFirst())?1:0)).max().orElse(1);
            double gap=(right-left-total)/(double)band.size();
            double cursor=left;
            for(int j=i;j<end;j++){
                var column=columns.get(j);
                double step=cells[j]+gap;
                int x=(int)(cursor+step*.5);
                cursor+=step;
                for(int k=0;k<column.size();k++){
                    int id=column.get(k);
                    if(k%2==0&&column.size()>1)leftSockets.add(id);
                    int offset=deviceHeaders.containsKey(column.getFirst())?13:0;
                    reads.put(id,new Pt(x,y+offset+8+13*k));
                    radii.put(id,Math.min((int)(step*.5)-6,Math.max(15,cells[j]/2-5)));
                }
            }
            y+=depth*13+3;
            i=end;
        }
        int extent=y;
        for(var entry:signals.levels.entrySet()){
            int id=entry.getKey();
            if(lower.contains(id)!=below)continue;
            var n=c.logic.get(id);
            int r=Math.max(18,Math.max(fontWidth(signals.titles.get(id))/2+5,n.sources.size()*6+2));
            var mean=n.sources.stream().map(s->reads.getOrDefault(s,gates.get(s))).filter(Objects::nonNull)
                    .mapToDouble(Pt::x).average().orElse(left+r+2);
            var at=new Pt(Math.max(left+r,Math.min(right-r,mean)),y+15+28*(entry.getValue()-1));
            if(n.x!=0||n.y!=0)at=new Pt(Math.max(left+r,Math.min(right-r,n.x)),Math.max(y+15,n.y));
            if(n.x==0&&n.y==0){
                while(overlap(at,r,below)){
                    at=at.add(r*2+6,0);
                    if(at.x()+r>right)at=new Pt(left+r,at.y()+23);
                }
            }
            radii.put(id,r);
            gates.put(id,at);
            extent=Math.max(extent,(int)at.y()+13);
        }
        int size=extent==0?0:Math.min(Math.max(20,view.height/3),extent+2);
        int max=Math.max(0,extent+2-size);
        if(below)lowerScroll=Math.min(lowerScroll,lowerMax=max);
        else scroll=Math.min(scroll,maxScroll=max);
        for(var map:List.of(reads,gates))map.replaceAll((id,pt)->lower.contains(id)!=below?pt:
                below?new Pt(pt.x(),view.height-pt.y()+lowerScroll):pt.add(0,-scroll));
        return size;
    }
    boolean insideBoard(double y){return y>=top+strip&&y<bottom;}

    private final Map<Integer,Pt> localGates=new LinkedHashMap<>();
    final Map<Integer,Pt> exits=new LinkedHashMap<>();
    private final Map<String,Double> columns=new LinkedHashMap<>();
    private final Map<String,Double> headings=new LinkedHashMap<>();
    private final Map<String,Double> common=new LinkedHashMap<>();
    int strip;
    private int leftEdge,rightEdge;

    void terminals(CircuitBoard b,TerminalJunctions pins,Map<String,Pt> points){
        columns.clear();headings.clear();common.clear();
        for(boolean right:List.of(false,true)){
            var bank=b.terminals.entrySet().stream().filter(e->e.getValue().right()==right).toList();
            for(int i=0;i<bank.size();i++){
                var e=bank.get(i);
                double x=right?rightEdge+i*24:leftEdge-(bank.size()-i-1)*24;
                columns.put(e.getKey(),x);
                headings.put(e.getValue().name(),x);
            }
        }
        for(var joint:pins.joints.values()){
            var xs=joint.ends().stream().mapToDouble(columns::get).summaryStatistics();
            points.put(joint.point(),new Pt((xs.getMin()+xs.getMax())*.5,y(rows.rows.get(joint.point()))));
            if(xs.getCount()>1)common.put(joint.point(),(xs.getMax()-xs.getMin())*.5);
        }
    }
    String joinedAt(Pt cursor,Map<String,Pt> points){
        for(var e:common.entrySet())if(inside(cursor,points.get(e.getKey()),e.getValue().intValue()+3,4))return e.getKey();
        return null;
    }
    void commonPin(String pin,Pt at,int color){
        var half=common.get(pin);
        if(half==null)return;
        view.line(at.add(-half,0),at.add(half,0),2,color);
        for(double dx:new double[]{-half,half})view.line(at.add(dx,-2),at.add(dx,3),1,color);
    }
    void labels(){
        if(strip<=0)return;
        view.g.fill(30,top,view.width,top+strip,0xff19202c);
        headings.forEach((name,x)->view.text(new Pt(x,top+strip*.5),fitText(name,22),BLUE));
    }

    private double column(String pin){
        var terminal=terminals.joints.get(pin);
        if(terminal!=null)return terminal.right()?RelayRows.WIDTH:0;
        return c.points.get(pin).x();
    }
    void local(Map<String,Pt> points,Map<Integer,Pt> outputs,Map<CircuitDetailView.Input,Pt> inputs){
        localGates.clear();
        var axis=new HashMap<Integer,Double>();
        flow.taps.forEach((id,pin)->{
            var at=points.get(pin);
            if(at!=null){
                axis.put(id,column(pin));
                outputs.put(id,at.add(column(pin)>RelayRows.WIDTH*.5?-11:11,0));
            }
        });
        for(var stage:flow.gates.values()){
            int id=stage.id();
            var gate=c.logic.get(id);
            var limits=stage.points().stream().map(points::get).filter(Objects::nonNull).mapToDouble(Pt::y).summaryStatistics();
            double center=(limits.getMin()+limits.getMax())*.5;
            var targets=flow.destinations.getOrDefault(id,List.of());
            if(targets.size()==1&&points.containsKey(targets.getFirst()))center=points.get(targets.getFirst()).y();
            int sign=stage.fromRight()?1:-1;
            double column=RelayRows.WIDTH*(.5+sign*.32*(1-Math.pow(.48,stage.depth())));
            double x=view.screen(project(column,0)).x();
            int r=fontWidth(gate.op.title)/2+7;
            int up=(int)gate.sources.stream().filter(s->s>0&&!flow.inline.contains(s)).count();
            r=Math.max(r,up*6+2);
            // A drop from an unrelated source should pass alongside the gate.
            boolean placed=gate.x!=0||gate.y!=0;
            var at=placed?view.screen(project(gate.x,gate.y)):new Pt(freeColumn(x,center,r),center);
            localGates.put(id,at);
            radii.put(id,r);
            axis.put(id,placed?gate.x:column);
        }
        var facing=new GateFacing(c.logic,axis);
        for(var stage:flow.gates.values()){
            int id=stage.id();
            var at=localGates.get(id);
            for(var pin:flow.destinations.getOrDefault(id,List.of()))
                if(points.containsKey(pin))facing.destination(id,axis.get(id),column(pin));
            int direction=facing.direction(c.logic.get(id),stage.fromRight()?-1:1);
            directions.put(id,direction);
            outputs.put(id,at.add(direction*radii.get(id),0));
        }
        localGates.forEach((id,at)->{
            var n=c.logic.get(id);
            var side=new ArrayList<Integer>();
            var above=new ArrayList<Integer>();
            for(int i=0;i<n.sources.size();i++){
                int src=n.sources.get(i);
                if(src==0||flow.inline.contains(src))side.add(i);else above.add(i);
            }
            // Keep socket ordinals intact even when the author's input order
            // runs from the lower terminal to the upper one.
            if(!n.sources.contains(0))side.sort(Comparator.comparingDouble(i->outputs.getOrDefault(n.sources.get(i),at).y()));
            double dx=-directions.get(id)*radii.get(id);
            double step=Math.clamp(pitch(),5,10);
            for(int i=0;i<side.size();i++)inputs.put(new CircuitDetailView.Input(id,side.get(i)),
                    at.add(dx,(i-(side.size()-1)*.5)*step));
            for(int i=0;i<above.size();i++)inputs.put(new CircuitDetailView.Input(id,above.get(i)),
                    at.add((i-(above.size()-1)*.5)*12,lower.contains(n.sources.get(above.get(i)))?7:-7));
        });
    }
    private double freeColumn(double x,double y,int radius){
        if(x<leftEdge||x>rightEdge)return x;
        var occupied=new ArrayList<RelayFlow.Interval>();
        localGates.forEach((id,at)->{
            if(Math.abs(at.y()-y)<19){
                // Space for the two socket stubs plus a visible straight lead.
                double span=radius+radii.get(id)+18;
                occupied.add(new RelayFlow.Interval(at.x()-span,at.x()+span));
            }
        });
        return RelayFlow.place(x,radius,leftEdge,rightEdge,occupied,exits.values());
    }
    Pt contactPosition(Wire w,OrthogonalWires.Run run){
        var at=run.middle();
        var source=reads.getOrDefault(w.control(),gates.get(w.control()));
        if(source==null)return at;
        // Separate a continuing vertical trunk from the controlled contact.
        if(gates.containsKey(w.control()))source=source.add(10,0);
        var pts=run.points();
        double span=0;
        for(int i=1;i<pts.size();i++){
            var a=pts.get(i-1);var b=pts.get(i);
            if(a.y()!=b.y()||a.dist(b)<24||a.dist(b)<=span)continue;
            span=a.dist(b);
            at=new Pt(Math.clamp(source.x(),Math.min(a.x(),b.x())+11,Math.max(a.x(),b.x())-11),a.y());
        }
        return at;
    }
    void localNodes(int focus){
        localGates.forEach((id,at)->{
            int r=radii.get(id),x=(int)Math.round(at.x()),y=(int)Math.round(at.y());
            int color=id==focus?GOLD:BLUE;
            view.g.fill(x-r,y-7,x+r,y+8,color);
            view.g.fill(x-r+1,y-6,x+r-1,y+7,0xff14232e);
            view.text(at,c.logic.get(id).op.title,color);
        });
    }


    private boolean overlap(Pt at,int r,boolean below){
        for(var e:gates.entrySet())if(lower.contains(e.getKey())==below&&Math.abs(at.y()-e.getValue().y())<22
                &&Math.abs(at.x()-e.getValue().x())<r+radii.get(e.getKey())+5)return true;
        return false;
    }
    int readDirection(int id){return leftSockets.contains(id)?-1:1;}
    void avoidGates(OrthogonalWires router){
        localGates.forEach((id,at)->router.avoid(at,radii.get(id),7));
    }
    OrthogonalWires.Run inlineLink(OrthogonalWires router,int id,Pt from,Pt to,int target){
        if(from==null||to==null)return null;
        var start=from.add(6*directions.getOrDefault(id,0),0);
        var end=to.add(-5*directions.getOrDefault(target,0),0);
        return router.link(from,start,end,to,true,id);
    }
    OrthogonalWires.Run logicLink(OrthogonalWires router,int id,Pt from,Pt to,int target){
        if(from==null)return null;
        var start=reads.containsKey(id)?exits.get(id):from.add(0,5*directions.get(id));
        var end=to.add(0,-4*directions.get(target));
        return router.link(from,start,end,to,false,id);
    }
    Pt gatePosition(Pt pos,boolean below){return below?new Pt(pos.x(),view.height-pos.y()+lowerScroll):pos.add(0,scroll);}
    Pt project(double x,double y){return new Pt(offsetX+x*xScale,offsetY+y*yScale);}
    Pt unproject(Pt at){return new Pt((at.x()-offsetX)/xScale,(at.y()-offsetY)/yScale);}
    double pitch(){return yScale*RelayRows.STEP*view.scale;}
    double y(int row){return view.screen(project(0,row)).y();}
    int gateAt(Pt pos){
        if(pos.y()>=top&&pos.y()<bottom){
            for(var e:localGates.entrySet())if(inside(pos,e.getValue(),radii.get(e.getKey()),7))return e.getKey();
            return 0;
        }
        for(var e:gates.entrySet())if(inside(pos,e.getValue(),radii.get(e.getKey()),7))return e.getKey();
        return 0;
    }
    Integer readAt(Pt pos){
        if(pos.y()>=top&&pos.y()<bottom)return null;
        for(var e:reads.entrySet())if(inside(pos,e.getValue(),radii.get(e.getKey()),6))return e.getKey();
        return null;
    }
    boolean inside(Pt pos,Pt center,int rx,int ry){
        return Math.abs(pos.x()-center.x())<=rx&&Math.abs(pos.y()-center.y())<=ry;
    }
    Wire contactAt(Pt pos){
        if(!insideBoard(pos.y()))return null;
        for(var e:contacts.entrySet())if(inside(pos,e.getValue(),6,(int)Math.clamp(pitch()*.48,2,5)))return e.getKey();
        return null;
    }
    void lanes(){
        int y=(int)Math.round(y(0));
        for(int i=0;i<rows.breaks.size();i++){
            int next=(int)Math.round(y(rows.breaks.get(i)));
            if(i%2==0)view.g.fill(32,y,view.width,next,0xff1e2733);
            y=next;
        }
    }
    void upper(){
        view.g.fill(0,0,view.width,top,0xff101721);
        if(top>0)view.g.fill(0,top-1,view.width,top,0xff445368);
        if(bottom<view.height){
            view.g.fill(0,bottom,view.width,view.height,0xff101721);
            view.g.fill(0,bottom,view.width,bottom+1,0xff445368);
            if(lowerMax>0){
                int h=view.height-bottom;
                int end=view.height-lowerScroll*h/(h+lowerMax);
                view.g.fill(view.width-3,end-h*h/(h+lowerMax),view.width-1,end,RAIL);
            }
        }
        if(maxScroll>0){
            int start=scroll*top/(top+maxScroll);
            view.g.fill(view.width-3,start,view.width-1,start+top*top/(top+maxScroll),RAIL);
        }
    }
    void drawNode(int id,Pt at,boolean read,boolean hot){
        int x=(int)at.x(),y=(int)at.y(),r=radii.get(id),h=read?6:7;
        int color=hot?GOLD:read?TEXT:BLUE;
        if(read&&deviceHeaders.containsKey(id)){
            int d=lower.contains(id)?13:-13;
            view.g.fill(x-r,y+d-h,x+r,y+d+h+1,0xff364250);
            view.text(at.add(0,d),deviceHeaders.get(id),GOLD);
        }
        if(read&&!c.logic.get(id).extra.isEmpty())view.g.fill(x-r,y-h,x+r,y+h+1,0xff364250);
        if(!read)view.g.fill(x-r,y-h,x+r,y+h+1,color);
        view.g.fill(x-r+1,y-h+1,x+r-1,y+h,hot?0xff493923:read?0xff222e3c:0xff172838);
        var name=read?signals.titles.get(id):c.logic.get(id).op.title;
        int span=2*r-(read?11:5);
        view.text(at.add(read?leftSockets.contains(id)?3:-3:0,0),fontWidth(name)<=span?name:"#"+id,color);
    }
}
