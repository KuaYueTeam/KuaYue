package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DraftSurface.fontWidth;
import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import java.util.*;
import java.util.function.IntFunction;

/** The upper drawing has its own compact node grid. The lower drawing uses
 * editable circuit coordinates. Only logical results cross as references. */
final class RelayPaneView {
    final RelayRows rows;
    final SignalColumns signals;
    final Map<Integer,Pt> gates=new LinkedHashMap<>(), reads=new LinkedHashMap<>();
    final Map<Integer,Integer> radii=new HashMap<>();
    final Map<Wire,Pt> contacts=new LinkedHashMap<>();
    final Map<Feed,Pt> feeds=new LinkedHashMap<>();
    private final Circuit c;
    private final CircuitDrawing view;
    private double xScale,yScale,offsetX,offsetY;
    int scroll;
    private int maxScroll;
    private final Set<Integer> leftSockets=new HashSet<>();
    int top;
    RelayPaneView(CircuitDrawing view,Circuit c,TerminalJunctions terminals,IntFunction<String> names){
        this.view=view;
        this.c=c;
        rows=new RelayRows(c,terminals);
        signals=new SignalColumns(c.logic,rows.groups,names);
    }
    boolean scroll(double delta){
        if(view.my>=top)return false;
        scroll=Math.clamp(scroll-(int)Math.round(delta*14),0,maxScroll);
        return true;
    }

    void arrange(Map<Integer,Pt> outputs,Map<CircuitDetailView.Input,Pt> inputs){
        leftSockets.clear();
        reads.clear();gates.clear();radii.clear();feeds.clear();contacts.clear();
        int left=34,right=Math.max(left+50,view.width-7);
        // Reserve the actual caption width for each column. One long name
        // must neither wrap every group nor be renamed only at one end.
        int[] cells=new int[signals.columns.size()];
        for(int i=0;i<cells.length;i++){
            int span=signals.columns.get(i).stream().mapToInt(id->fontWidth(signals.titles.get(id))).max().orElse(0);
            cells[i]=Math.min(right-left,Math.max(44,span+25));
        }
        int y=0;
        for(int i=0;i<cells.length;){
            int end=i,total=0;
            while(end<cells.length&&total+cells[end]<=right-left)total+=cells[end++];
            var band=signals.columns.subList(i,end);
            int depth=band.stream().mapToInt(List::size).max().orElse(1);
            double gap=(right-left-total)/(double)band.size();
            double cursor=left;
            for(int j=i;j<end;j++){
                var column=signals.columns.get(j);
                double step=cells[j]+gap;
                int x=(int)(cursor+step*.5);
                cursor+=step;
                for(int k=0;k<column.size();k++){
                    int id=column.get(k);
                    if(k==0&&column.size()>1&&signals.levels.keySet().stream()
                            .anyMatch(g->c.logic.get(g).sources.contains(id)))leftSockets.add(id);
                    reads.put(id,new Pt(x,y+8+13*k));
                    radii.put(id,(int)(step*.5)-6);
                }
            }
            y+=depth*13+3;
            i=end;
        }
        int extent=y;
        for(var entry:signals.levels.entrySet()){
            int id=entry.getKey();
            var n=c.logic.get(id);
            int r=Math.max(18,Math.max(fontWidth(signals.titles.get(id))/2+5,n.sources.size()*6+2));
            var mean=n.sources.stream().map(s->reads.getOrDefault(s,gates.get(s))).filter(Objects::nonNull)
                    .mapToDouble(Pt::x).average().orElse(left+r+2);
            var at=new Pt(Math.max(left+r,Math.min(right-r,mean)),y+15+28*(entry.getValue()-1));
            if(n.x!=0||n.y!=0)at=new Pt(Math.max(left+r,Math.min(right-r,n.x)),Math.max(y+15,n.y));
            if(n.x==0&&n.y==0){
                while(overlap(at,r)){
                    at=at.add(r*2+6,0);
                    if(at.x()+r>right)at=new Pt(left+r,at.y()+23);
                }
            }
            radii.put(id,r);
            gates.put(id,at);
            extent=Math.max(extent,(int)at.y()+13);
        }
        top=Math.min(Math.max(28,view.height*2/5),extent)+(extent==0?0:2);
        maxScroll=Math.max(0,extent+2-top);
        scroll=Math.min(scroll,maxScroll);
        reads.replaceAll((id,pt)->pt.add(0,-scroll));
        gates.replaceAll((id,pt)->pt.add(0,-scroll));
        reads.forEach((id,at)->outputs.put(id,at.add((leftSockets.contains(id)?-1:1)*(radii.get(id)-2),0)));
        gates.forEach((id,at)->{
            var n=c.logic.get(id);
            for(int i=0;i<n.sources.size();i++)inputs.put(new CircuitDetailView.Input(id,i),
                    at.add((i-(n.sources.size()-1)*.5)*12,-7));
            outputs.put(id,at.add(0,7));
        });
        // In a symbol, columns and rows are separate units. Changing the
        // camera keeps mouse placement and drawing inverse to each other.
        int bottom=Math.max(1,view.height-top-5);
        xScale=Math.max(1,view.width-128.)/RelayRows.WIDTH;
        yScale=rows.height==0?1:(double)bottom/rows.height;
        offsetX=76-view.width*.5;
        offsetY=top+2-view.height*.5;
    }

    private boolean overlap(Pt at,int r){
        for(var e:gates.entrySet())if(Math.abs(at.y()-e.getValue().y())<22
                &&Math.abs(at.x()-e.getValue().x())<r+radii.get(e.getKey())+5)return true;
        return false;
    }
    OrthogonalWires.Run logicLink(OrthogonalWires router,int id,Pt from,Pt to){
        if(from==null)return null;
        // Exit clear of the source before turning, and always enter the
        // receiving gate from above. No segment runs behind its own label.
        var start=reads.containsKey(id)?from.add(leftSockets.contains(id)?-5:5,0):from.add(0,4);
        var end=to.add(0,-4);
        var path=router.route(start,end,false,id);
        var pts=new ArrayList<Pt>();
        pts.add(from);
        if(path==null)pts.add(start);else pts.addAll(path.points());
        pts.add(to);
        return new OrthogonalWires.Run(pts);
    }
    Pt gatePosition(Pt pos){return pos.add(0,scroll);}
    Pt project(double x,double y){return new Pt(offsetX+x*xScale,offsetY+y*yScale);}
    Pt unproject(Pt at){return new Pt((at.x()-offsetX)/xScale,(at.y()-offsetY)/yScale);}
    double pitch(){return yScale*RelayRows.STEP*view.scale;}
    double y(int row){return view.screen(project(0,row)).y();}
    int gateAt(Pt pos){
        if(pos.y()>=top)return 0;
        for(var e:gates.entrySet())if(inside(pos,e.getValue(),radii.get(e.getKey()),7))return e.getKey();
        return 0;
    }
    Integer readAt(Pt pos){
        if(pos.y()>=top)return null;
        for(var e:reads.entrySet())if(inside(pos,e.getValue(),radii.get(e.getKey()),6))return e.getKey();
        return null;
    }
    boolean inside(Pt pos,Pt center,int rx,int ry){
        return Math.abs(pos.x()-center.x())<=rx&&Math.abs(pos.y()-center.y())<=ry;
    }
    Pt symbol(Wire wire,Pt at){
        if(wire.control()>0&&!signals.reference(wire.control())||pitch()<7)return at;
        return at.add(-Math.min(18,Math.max(0,view.width/28)),0);
    }
    Wire contactAt(Pt pos){
        if(pos.y()<top)return null;
        for(var e:contacts.entrySet()){
            int id=e.getKey().control();
            int span=signals.reference(id)&&pitch()>=7?fontWidth(signals.titles.get(id))+9:id<0?14:6;
            var at=symbol(e.getKey(),e.getValue());
            if(pos.x()>=at.x()-5&&pos.x()<=at.x()+span
                    &&Math.abs(pos.y()-at.y())<=Math.clamp(pitch()*.48,2,5))return e.getKey();
        }
        return null;
    }
    Feed feedAt(Pt pos){
        if(pos.y()<top)return null;
        for(var e:feeds.entrySet())if(inside(pos,e.getValue(),fontWidth(signals.titles.get(e.getKey().source()))/2+2,5))
            return e.getKey();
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
        if(maxScroll>0){
            int start=scroll*top/(top+maxScroll);
            view.g.fill(view.width-3,start,view.width-1,start+top*top/(top+maxScroll),RAIL);
        }
    }
    void drawNode(int id,Pt at,boolean read,boolean hot){
        int x=(int)at.x(),y=(int)at.y(),r=radii.get(id),h=read?6:7;
        int color=hot?GOLD:read?TEXT:BLUE;
        if(!read)view.g.fill(x-r,y-h,x+r,y+h+1,color);
        view.g.fill(x-r+1,y-h+1,x+r-1,y+h,hot?0xff493923:read?0xff222e3c:0xff172838);
        var name=signals.titles.get(id);
        int span=2*r-(read?11:5);
        view.text(at.add(read?leftSockets.contains(id)?3:-3:0,0),fontWidth(name)<=span?name:"#"+id,color);
    }
}
