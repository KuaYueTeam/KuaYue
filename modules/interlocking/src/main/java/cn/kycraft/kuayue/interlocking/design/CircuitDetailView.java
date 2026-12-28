package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DraftSurface.*;
import static cn.kycraft.kuayue.interlocking.design.DraftTool.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.*;
import java.util.function.Consumer;

/** Electrical junctions and logic outputs deliberately use distinct addresses. */
final class CircuitDetailView {
    final CircuitDrawing view;
    final InterlockingWorkbench ui;
    final String owner,member,circuit;
    private final Page page;
    private LogicGraph graph;
    private Circuit boardCircuit;
    private TerminalJunctions terminals;
    private RelayPaneView pane;
    private int selectedOutput;
    private final Map<Integer,Pt> nodes=new LinkedHashMap<>();
    private final Map<Integer,Pt> outputs=new LinkedHashMap<>();
    record Input(int node,int index){}
    private final Map<Input,Pt> inputs=new LinkedHashMap<>();
    private final Map<String,Pt> points=new LinkedHashMap<>();
    private final Map<String,String> labels=new LinkedHashMap<>();
    private final Map<Object,OrthogonalWires.Run> routes=new LinkedHashMap<>();
    private final Map<Wire,OrthogonalWires.Run> controls=new LinkedHashMap<>();
    private final List<Integer> boundary=new ArrayList<>();
    private int width,height;
    private Camera camera;
    private Op brush=Op.READ;
    private int node,source;
    private Input input;
    private String junction="",origin="";
    private Wire wire;
    private boolean contact,invert;

    CircuitDetailView(CircuitDrawing view,String owner,String member,String circuit){
        this.view=view;this.ui=view.ui;this.owner=owner;this.member=member;this.circuit=circuit;
        page=new Page(owner,member);
    }
    static CircuitBoard board(InterlockingProject q,String id){
        if(q.edits.boards.containsKey(id))return q.edits.boards.get(id);
        var inst=q.edits.instances.get(id);
        return inst==null?q.bus.edit(id):q.edits.templates.get(inst.template()).board;
    }
    private InterlockingProject p(){return view.project();}
    boolean refresh(){
        var p=p();
        if(!p.objects.containsKey(owner))return false;
        if(!circuit.isEmpty()){
            var b=p.bus.board(owner);
            if(b==null||!b.circuits.containsKey(circuit))return false;
            boardCircuit=b.circuits.get(circuit).copy();
            SharedReads.combine(boardCircuit);
            terminals=new TerminalJunctions(b,boardCircuit);
            junction=terminals.point(junction);origin=terminals.point(origin);
            graph=boardCircuit.logic;
        }else{
            if(p.definition(page)==null)return false;
            graph=p.graph(page).copy();
            SharedReads.combine(graph);
        }
        if(graph.get(node)==null)node=0;
        if(graph.get(selectedOutput)==null)selectedOutput=0;
        if(input!=null&&(graph.get(input.node)==null||input.index>=graph.get(input.node).sources.size()))input=null;
        if(graph.get(source)==null)source=0;
        if(boardCircuit!=null&&!boardCircuit.wires.contains(wire))wire=null;
        nodes.clear();camera=null;boundary.clear();
        for(var n:graph.nodes)if(n.op==Op.READ){boundary.add(n.id);boundary.addAll(n.extra.keySet());}
        if(boardCircuit==null){
            var display=LogicPlacement.display(graph);
            for(var n:graph.nodes){
                var pos=display.getOrDefault(n.id,new LogicPlacement.Point(n.x,n.y));
                nodes.put(n.id,new Pt(pos.y(),pos.x()));
            }
        }else{
            int scroll=pane==null?0:pane.scroll;
            pane=new RelayPaneView(view,boardCircuit,terminals,this::shortName);
            pane.scroll=scroll;
        }
        return true;
    }
    private void modify(Consumer<LogicGraph> edit){
        ui.edit(q->{
            if(!circuit.isEmpty()){
                var c=board(q,owner).circuits.get(circuit);
                SharedReads.combine(c);
                edit.accept(c.logic);
            }
            else if(q.combinations.canEdit(page)){
                var g=q.graph(page).copy();SharedReads.combine(g);edit.accept(g);q.edits.graphs.put(page.id(),g);
            }else{
                var inst=q.edits.instances.get(owner);
                var def=inst==null?null:q.edits.templates.get(inst.template());
                var shared=def==null?null:def.graphs.get(new Page(CombinationTemplate.SELF,member).id());
                if(shared==null)throw new IllegalArgumentException("请在接管输出的组合中编辑");
                SharedReads.combine(shared);edit.accept(shared);
            }
        });
    }
    private void electric(Consumer<Circuit> edit){
        ui.edit(q->{
            var c=board(q,owner).circuits.get(circuit);
            SharedReads.combine(c);
            edit.accept(c);
        });
    }
    void cancel(){source=0;origin="";input=null;}
    void frame(){
        if(pane!=null){
            pane.scroll=0;
            camera=null;
            view.restore(new Camera(0,0,1));
            arrange();
            var bounds=new ArrayList<Pt>();
            bounds.add(pane.project(0,0));bounds.add(pane.project(RelayRows.WIDTH,pane.rows.height));
            for(var p:boardCircuit.points.values())bounds.add(pane.project(p.x(),p.y()));
            if(bounds.stream().anyMatch(a->Math.abs(a.x())>view.width*.5||Math.abs(a.y())>view.height*.5)){
                var xs=bounds.stream().mapToDouble(Pt::x).summaryStatistics();
                var ys=bounds.stream().mapToDouble(Pt::y).summaryStatistics();
                double zoom=Math.clamp(Math.min((view.width-128)/Math.max(1,xs.getMax()-xs.getMin()),
                        (view.height-pane.top-6)/Math.max(1,ys.getMax()-ys.getMin())),.005,1);
                view.restore(new Camera((xs.getMax()+xs.getMin())*.5-12/zoom,
                        (ys.getMax()+ys.getMin())*.5-pane.top*.5/zoom,zoom));
            }
            return;
        }
        var all=new ArrayList<Pt>();
        for(var n:graph.nodes)if(n.op!=Op.READ)all.add(nodes.get(n.id));
        view.frame(all,1.1);
    }
    void options(UIElement row){
        row.addChild(label(circuit.isEmpty()?p().portName(owner,member):circuit,BLUE));
        if(view.tool==PLACE)row.addChild(label(brush==null?"接点":brush.title,TEXT));
        if(boardCircuit!=null&&view.tool==CONNECT){
            ui.option(row,"导线",!contact,()->{contact=false;ui.refresh();});
            for(boolean rev:List.of(false,true))ui.option(row,rev?"后接点":"前接点",contact&&invert==rev,
                    ()->{contact=true;invert=rev;ui.refresh();});
        }
    }
    private void arrange(){
        if(view.width==width&&view.height==height&&view.camera().equals(camera))return;
        camera=view.camera();width=view.width;height=view.height;
        outputs.clear();inputs.clear();points.clear();labels.clear();
        if(pane!=null){arrangeEnds();route();return;}
        int columns=Math.max(1,Math.min(boundary.size(),(width-132)/13));
        for(int i=0;i<boundary.size();i++){
            int count=Math.min(columns,boundary.size()-i/columns*columns);
            double pitch=Math.max(1,width-132.)/count;
            outputs.put(boundary.get(i),new Pt(74+pitch*(i%columns+.5),16+18*(i/columns)));
        }
        for(var n:graph.nodes){
            if(n.op==Op.READ)continue;
            var center=nodes.get(n.id);
            for(int i=0;i<n.sources.size();i++)
                inputs.put(new Input(n.id,i),view.screen(center.add((i-(n.sources.size()-1)*.5)*16,-17)));
            if(!n.op.sink()){
                var ids=new ArrayList<Integer>();ids.add(n.id);ids.addAll(n.extra.keySet());
                for(int i=0;i<ids.size();i++)outputs.put(ids.get(i),view.screen(center.add((i-(ids.size()-1)*.5)*16,17)));
            }
        }
        route();
    }
    private String shortName(int id){
        var n=graph.get(id);
        var port=n.state(id);
        if(port==null||port.isEmpty())return "#"+id;
        var target=p().bus.target(owner,n.target);
        if(isTap(port)){
            var label=p().portName(target,port);
            return label.startsWith(circuit+" · ")?label.substring(circuit.length()+3):label;
        }
        var def=p().definition(new Page(target,port));
        if(def!=null)return fontWidth(def.id())>75?"#"+id:def.id();
        var name=p().portName(target,port);
        return name.length()>10?"#"+id:name;
    }
    boolean scroll(double delta){
        if(pane==null||!pane.scroll(delta))return false;
        camera=null;
        return true;
    }
    private void arrangeEnds(){
        pane.arrange(outputs,inputs);
        boardCircuit.points.forEach((k,pt)->points.put(k,view.screen(pane.project(pt.x(),pt.y()))));
        var board=p().bus.board(owner);
        for(var joint:terminals.joints.values()){
            var ends=joint.ends().stream().map(t->board.terminals.get(t).name()).toList();
            String text=String.join("·",ends);
            if(!joint.right())text=joint.field()+" "+text;
            labels.put(joint.point(),text);
            points.put(joint.point(),new Pt(joint.right()?width-49:74,pane.y(pane.rows.rows.get(joint.point()))));
        }
    }
    private void route(){
        routes.clear();controls.clear();
        var router=new OrthogonalWires();
        if(pane!=null){
            for(var w:terminals.visible){
                var run=router.route(point(w.a()),point(w.b()),true,terminals.point(w.a()));
                if(run==null)continue;
                routes.put(w,run);
                if(w.contact()){
                    pane.contacts.put(w,run.middle());
                    router.avoid(run.middle(),10,Math.min(4,pane.pitch()*.32));
                }
            }
            for(var w:terminals.visible)if(w.contact()&&routes.containsKey(w)&&!pane.signals.reference(w.control())){
                var end=routes.get(w).middle().add(0,-3);
                controls.put(w,router.route(outputs.get(w.control()),end,false,w.control()));
            }
            for(var f:boardCircuit.feeds){
                var at=point(f.point());
                if(at==null)continue;
                var start=outputs.get(f.source());
                if(pane.signals.reference(f.source())){
                    // Keep the actual feed into the net, reference only its digital input.
                    int sign=at.x()<width*.5?1:-1;
                    int r=fontWidth(pane.signals.titles.get(f.source()))/2;
                    pane.feeds.put(f,at.add(sign*(r+12),0));
                    start=at.add(sign*10,0);
                }
                routes.put(f,router.route(start,at,false,f.source()));
            }
        }
        var logic=new OrthogonalWires();
        if(pane!=null){
            pane.gates.forEach((id,pos)->logic.avoid(pos,pane.radii.get(id),7));
            pane.reads.forEach((id,pos)->logic.avoid(pos,pane.radii.get(id)-3,5));
        }else for(var n:graph.nodes)if(n.op!=Op.READ)
            logic.avoid(view.screen(nodes.get(n.id)),radius(n)*view.scale,17*view.scale);
        inputs.forEach((in,at)->{
            int src=graph.get(in.node).sources.get(in.index);
            if(src!=0)routes.put(in,pane==null?logic.route(outputs.get(src),at,false,src)
                    :pane.logicLink(logic,src,outputs.get(src),at));
        });
    }
    private void draw(OrthogonalWires.Run run,int color,boolean active){
        if(run==null)return;
        var pts=run.points();
        for(int i=1;i<pts.size();i++){
            var a=pts.get(i-1);var b=pts.get(i);
            if(pane==null&&pts.size()==2&&color==RAIL)view.lead(a,b,color,active);
            else view.line(a,b,active?2:1,active?GOLD:color);
        }
    }
    private Pt point(String id){return points.get(terminals.point(id));}
    private String description(TerminalJunctions.Joint joint){
        var board=p().bus.board(owner);
        var names=joint.ends().stream().map(t->board.terminals.get(t).name()).toList();
        return joint.field()+" · "+String.join("─",names);
    }
    private <T> T near(Map<T,Pt> points,Pt pos){
        T found=null;double distance=6;
        for(var e:points.entrySet()){
            double d=pos.dist(e.getValue());
            if(d<distance){distance=d;found=e.getKey();}
        }
        return found;
    }
    private int radius(Node n){return Math.max(40,Math.max(n.sources.size(),n.extra.size()+1)*8+4);}
    private int hit(Pt pos){
        if(pane!=null)return pane.gateAt(view.screen(pos));
        for(var n:graph.nodes){
            if(n.op==Op.READ)continue;
            var c=nodes.get(n.id);
            if(Math.abs(pos.x()-c.x())<=radius(n)&&Math.abs(pos.y()-c.y())<=17)return n.id;
        }
        return 0;
    }
    private Wire lineAt(Pt pos){
        if(pane!=null){
            if(pos.y()<pane.top)return null;
            var onContact=pane.contactAt(pos);
            if(onContact!=null)return onContact;
        }
        Wire closest=null;
        double distance=4;
        if(boardCircuit!=null)for(var w:terminals.visible){
            var run=routes.get(w);
            if(run==null)continue;
            double d=run.distance(pos);
            if(d<distance){distance=d;closest=w;}
        }
        return closest;
    }
    private String inputName(int output){
        var n=graph.get(output);
        var target=p().bus.target(owner,n.target);
        String port=n.state(output);
        var text=p().portName(target,port);
        return target.equals(owner)?text:p().name(target)+" · "+text;
    }
    private String name(Node n){
        if(n.op==Op.READ){
            String target=CombinationTemplate.SELF.equals(n.target)?owner:n.target;
            return target.equals(owner)?p().portName(target,n.port):p().name(target)+" · "+p().portName(target,n.port);
        }
        if(n.op.sink())return p().portName(owner,member);
        return n.op.title;
    }
    private Integer outputAt(Pt pos){
        if(pane!=null){
            if(pos.y()>=pane.top)return null;
            var pin=pane.readAt(pos);
            if(pin!=null)return pin;
        }
        return near(outputs,pos);
    }
    private String pointAt(Pt pos){
        return pane!=null&&pos.y()<pane.top?null:near(points,pos);
    }
    private void electricDrawing(int focus){
        pane.lanes();
        for(var w:terminals.visible)draw(routes.get(w),RAIL,w.equals(wire));
        for(var f:pane.feeds.keySet())draw(routes.get(f),BLUE,f.source()==focus);
        pane.contacts.forEach((w,at)->{
            boolean hot=w.control()==focus||w.equals(wire);
            var id=w.control();
            int color=hot?GOLD:graph.get(id)==null?RED:GREEN;
            String ref=pane.signals.reference(id)?pane.signals.titles.get(id):graph.get(id)==null?"?":"";
            int r=fontWidth(ref)/2;
            if(pane.pitch()<7||point(w.a()).dist(point(w.b()))<2*r+20){
                ref="";r=0;
            }
            var c=ref.isEmpty()?at:pane.symbol(w,at);
            int x=(int)Math.round(c.x()),y=(int)Math.round(c.y());
            view.g.fill(x-2,y-1,x+3,y+2,PAPER);
            for(int dx:List.of(-3,3))view.line(c.add(dx,-3),c.add(dx,4),1,color);
            if(w.inverted())view.line(c.add(-4,3),c.add(4,-3),1,color);
            if(!ref.isEmpty())refText(c.add(r+8,0),ref,hot?GOLD:TEXT);
        });
        pane.feeds.forEach((f,at)->{
            if(pane.pitch()>=7)refText(at,pane.signals.titles.get(f.source()),f.source()==focus?GOLD:BLUE);
        });
        points.forEach((id,at)->{
            var joint=terminals.joints.get(id);
            boolean active=id.equals(origin)||id.equals(junction);
            if(joint!=null){
                int sign=joint.right()?1:-1;
                String text=fitText(labels.get(id),joint.right()?39:35);
                if(pane.pitch()>=7||active)view.text(at.add(sign*(8+fontWidth(text)*.5),0),text,active?GOLD:TEXT);
                view.line(at,at.add(sign*5,0),1,RAIL);
            }
            view.dot(at,active?3:joint!=null||pane.pitch()>15?2:1,active?GOLD:GREEN);
        });
    }
    private void refText(Pt at,String title,int color){
        int x=(int)at.x(),y=(int)Math.round(at.y()),r=fontWidth(title)/2+2;
        view.g.fill(x-r,y-4,x+r,y+4,PAPER);
        view.text(at,title,color);
    }
    void paint(){
        arrange();
        var cursor=new Pt(view.mx,view.my);
        var nearOutput=view.pointing()?outputAt(cursor):null;
        int focus=nearOutput!=null?nearOutput:source!=0?source:selectedOutput!=0?selectedOutput:node;
        Wire over=null;Feed feed=null;
        if(pane!=null){
            if(view.pointing()){
                over=pane.contactAt(cursor);
                feed=pane.feedAt(cursor);
            }
            if(nearOutput==null&&source==0){
                if(feed!=null)focus=feed.source();
                else if(over!=null)focus=over.control();
                else if(wire!=null&&wire.contact())focus=wire.control();
                else if(view.pointing()&&pane.gateAt(cursor)!=0)focus=pane.gateAt(cursor);
            }
            electricDrawing(focus);
            pane.upper();
            for(var e:controls.entrySet()){
                var w=e.getKey();
                draw(e.getValue(),BLUE,w.control()==focus||w.equals(wire));
            }
            for(var f:boardCircuit.feeds)if(!pane.feeds.containsKey(f))
                draw(routes.get(f),BLUE,f.source()==focus);
        }
        if(pane!=null&&pane.top>0)view.context.enableScissor(0,0,width,pane.top);
        try{logicDrawing(focus);}finally{
            if(pane!=null&&pane.top>0)view.context.disableScissor();
        }
        if(!view.pointing())return;
        if(outputs.containsKey(source))view.line(outputs.get(source),cursor,1,GOLD);
        if(points.containsKey(origin))view.line(points.get(origin),cursor,1,GOLD);
        var nearPoint=pointAt(cursor);
        if(nearPoint!=null&&terminals.joints.containsKey(nearPoint)){
            var here=terminals.joints.get(nearPoint);
            hint(cursor,description(here));
            return;
        }
        var in=near(inputs,cursor);
        if(in!=null&&(pane==null||cursor.y()<pane.top))hint(cursor,graph.get(in.node).label(in.index));
        else if(nearOutput!=null||over!=null||feed!=null){
            var n=graph.get(focus);
            if(n!=null)hint(cursor,n.op==Op.READ?inputName(focus):pane==null?n.op.title:pane.signals.titles.get(focus));
        }else if(hit(view.mouse())!=0)hint(cursor,name(graph.get(hit(view.mouse()))));
    }
    private void hint(Pt cursor,String title){
        double r=fontWidth(title)*.5+5;
        if(pane!=null&&cursor.y()<pane.top&&pane.top>=46&&pane.readAt(cursor)!=null
                &&pane.gateAt(new Pt(cursor.x(),pane.top-10))==0){
            double x=Math.min(width-8-r,Math.max(35+r,cursor.x()));
            view.tag(new Pt(x,pane.top-10),title,GOLD);
            return;
        }
        if(pane!=null&&cursor.y()>=pane.top&&cursor.x()>90&&cursor.x()<width-75){
            int side=cursor.x()+2*r+30>width?-1:1;
            view.tag(cursor.add(side*(r+25),0),title,GOLD);
            return;
        }
        double x=Math.clamp(cursor.x(),Math.min(width*.5,r),Math.max(width*.5,width-r));
        view.tag(new Pt(x,cursor.y()<17?cursor.y()+13:cursor.y()-12),title,GOLD);
    }
    private void logicDrawing(int focus){
        inputs.forEach((in,at)->{
            int src=graph.get(in.node).sources.get(in.index);
            boolean active=src>0&&(in.node==focus||src==focus);
            draw(routes.get(in),RAIL,active);
        });
        if(pane!=null){
            pane.reads.forEach((id,at)->pane.drawNode(id,at,true,id==focus));
            pane.gates.forEach((id,at)->pane.drawNode(id,at,false,id==focus));
        }else for(var n:graph.nodes){
            if(n.op==Op.READ)continue;
            var pos=view.screen(nodes.get(n.id));
            view.box(pos,radius(n),17,name(n),n.op.sink()?GREEN:RAIL,node==n.id);
        }
        inputs.forEach((in,at)->view.dot(at,pane==null?3:2,in.equals(input)?GOLD:BLUE));
        int pitch=(width-132)/Math.max(1,boundary.size());
        for(int id:boundary){
            var at=outputs.get(id);
            var n=graph.get(id);var port=n.state(id);
            if(pane==null){
                var title=inputName(id);
                if(fontWidth(title)+3>pitch&&port.startsWith("@"))title=port.substring(1);
                if(fontWidth(title)+3<=pitch)view.tag(at.add(0,-10),title,id==focus?GOLD:TEXT);
                view.line(at,at.add(0,-5),1,BLUE);
            }
            if(ui.testing()){
                var value=ui.trial.read(p().bus.target(owner,n.target),port).label;
                view.tag(pane==null?at.add(0,12):at.add(-8,0),value,GOLD);
            }
        }
        outputs.forEach((id,at)->view.dot(at,pane!=null||graph.get(id).op==Op.READ?2:3,id==focus?GOLD:GREEN));
    }
    private void normalize(LogicGraph graph){
        for(var n:graph.nodes){
            var p=nodes.get(n.id);
            if(p!=null){n.x=(int)(boardCircuit==null?p.y():p.x());n.y=(int)(boardCircuit==null?p.x():p.y());}
        }
    }
    private void put(Pt at,Op op,String target,String port){
        if(op==Op.READ)for(var n:graph.nodes){
            if(n.op==op&&n.target.equals(target)&&n.port.equals(port)&&n.range.isEmpty()&&n.combine.isEmpty()
                    &&!n.merged&&n.reader==null&&n.also.isEmpty()&&n.extra.isEmpty()){
                node=n.id;
                view.choose(SELECT);
                return;
            }
        }
        modify(g->{normalize(g);g.add(op,target,port,(int)(boardCircuit==null?at.y():at.x()),(int)(boardCircuit==null?at.x():at.y()));});
    }
    private void read(Pt at){
        boolean linked=!circuit.isEmpty()?p().edits.instances.containsKey(owner)&&!p().edits.boards.containsKey(owner):!p().combinations.canEdit(page);
        var ids=new LinkedHashMap<String,String>();
        if(linked){
            ids.put(CombinationTemplate.SELF,owner);
            var inst=p().edits.instances.get(owner);
            if(inst!=null)inst.children().forEach((key,link)->{if(link.bound())ids.put(key,link.target());});
        }else for(String id:p().objects.keySet())ids.put(id,id);
        ui.choose("读取对象",ids.keySet(),k->p().name(ids.get(k)),k->{
            var id=ids.get(k);
            ui.choose("接点",p().visiblePorts(owner,id,""),key->p().portName(id,key),key->put(at,Op.READ,k,key));
        });
    }
    void click(Pt at){
        var pos=view.screen(at);
        arrange();
        var pin=pointAt(pos);var out=outputAt(pos);
        var in=pane!=null&&pos.y()>=pane.top?null:near(inputs,pos);
        if(pane!=null&&pos.y()>=pane.top){
            var f=pane.feedAt(pos);
            if(f!=null)pin=terminals.point(f.point());
        }
        var socket=pin;
        if(view.tool==PLACE){
            if(brush==null){
                if(pos.y()<pane.top)return;
                var line=lineAt(pos);var local=pane.unproject(at);
                electric(c->{if(line!=null){terminals.prepare(c,line);c.split(line,(int)local.x(),(int)local.y());}else c.point((int)local.x(),(int)local.y());});
            }else{
                var drop=pane==null?at:pos.y()<pane.top?pane.gatePosition(pos):new Pt(0,0);
                if(brush==Op.READ)read(drop);else put(drop,brush,"","");
            }
            return;
        }
        if(view.tool==CONNECT){
            if(out!=null){source=out;input=null;return;}
            if(in!=null&&source!=0){
                int v=source;
                modify(g->g.wire(v,g.get(in.node),in.index));cancel();return;
            }
            if(pin!=null){
                String a=origin;int v=source;
                if(a.isEmpty()&&(!contact&&v!=0)){electric(c->c.feeds.add(new Feed(socket,v)));cancel();}
                else if(a.isEmpty())origin=pin;
                else{
                    boolean rev=invert,controlled=contact;
                    if(!pin.equals(a))electric(c->{if(controlled)c.contact(a,socket,v==0?-1:v,rev);else c.connect(a,socket);});
                    cancel();
                }
                return;
            }
            var link=lineAt(pos);
            if(link!=null&&link.contact()&&source!=0){
                int v=source;
                electric(c->{c.wires.remove(link);c.contact(link.a(),link.b(),v,link.inverted());});
                cancel();return;
            }
        }
        selectedOutput=out==null?0:out;
        node=out!=null?graph.get(out).id:hit(at);junction=pin==null?"":pin;input=in;
        wire=node==0&&pin==null?lineAt(pos):null;
        ui.refresh();
    }
    boolean draggable(Pt at){
        if(hit(at)!=0)return true;
        String point=pointAt(view.screen(at));
        return point!=null&&!labels.containsKey(point);
    }
    void drag(Pt from,Pt to){
        int id=hit(from);
        if(id!=0&&pane!=null){
            var newPos=pane.gatePosition(view.screen(to));
            modify(g->{var n=g.get(id);n.x=(int)newPos.x();n.y=(int)newPos.y();});
        }else if(id!=0)modify(g->{normalize(g);var n=g.get(id);n.x+=(int)(boardCircuit==null?to.y()-from.y():to.x()-from.x());
            n.y+=(int)(boardCircuit==null?to.x()-from.x():to.y()-from.y());});
        else{
            String k=pointAt(view.screen(from));
            if(k!=null&&!labels.containsKey(k))electric(c->c.points.put(k,CircuitDrawing.position(pane.unproject(to))));
        }
    }
    void delete(){
        int id=node;var in=input;var link=wire;var k=junction;
        if(in!=null)modify(g->g.wire(0,g.get(in.node),in.index));
        else if(link!=null)electric(c->{terminals.prepare(c,link);c.wires.remove(link);});
        else if(!k.isEmpty()&&!labels.containsKey(k))electric(c->c.removePoint(k));
        else if(id!=0&&!graph.get(id).op.sink()){
            if(boardCircuit!=null)electric(c->c.removeNode(c.logic.get(id)));
            else modify(g->g.remove(g.get(id)));
        }
        cancel();
    }
    void palette(WorkbenchList out){
        var row=out.bar();
        for(var op:List.of(Op.READ,Op.AND,Op.OR,Op.NOT,Op.XOR,Op.TRUE,Op.FALSE))
            out.cell(row,op.title,brush==op&&view.tool==PLACE,()->{brush=op;view.choose(PLACE);});
        if(boardCircuit!=null)out.cell(row,"接点",brush==null&&view.tool==PLACE,()->{brush=null;view.choose(PLACE);});
        for(String e:graph.errors())out.note(e,RED);
    }
    private void delay(WorkbenchList out,Node n,boolean set){
        String title=set?"吸起延时":"落下延时";
        String old=Integer.toString(set?n.setDelayTicks:n.resetDelayTicks);
        out.add(title+"  "+old,()->ui.prompt(title+" (tick)",old,value->{
            int v=Integer.parseInt(value);if(v<0)throw new IllegalArgumentException("延时不得小于零");
            modify(g->{if(set)g.get(n.id).setDelayTicks=v;else g.get(n.id).resetDelayTicks=v;});
        }));
    }
    void inspect(WorkbenchList out){
        if(p().edits.instances.containsKey(owner)&&(boardCircuit!=null?!p().edits.boards.containsKey(owner):!p().combinations.canEdit(page)))
            out.note("链接定义  "+p().edits.templates.get(p().edits.instances.get(owner).template()).name,BLUE);
        if(wire!=null){
            var current=wire;
            if(current.contact()&&pane!=null&&graph.get(current.control())!=null){
                int id=current.control();
                var n=graph.get(id);
                out.add(n.op==Op.READ?inputName(id):pane.signals.titles.get(id),()->{
                    selectedOutput=id;node=n.id;wire=null;ui.refresh();
                });
                out.add("断开控制",()->electric(c->{
                    c.wires.remove(current);c.contact(current.a(),current.b(),-1,current.inverted());
                }));
            }
            if(current.contact())out.add(current.inverted()?"后接点":"前接点",()->electric(c->{
                c.wires.remove(current);c.contact(current.a(),current.b(),current.control(),!current.inverted());
            }));
            out.add("断开",this::delete);return;
        }
        if(!junction.isEmpty()&&boardCircuit!=null){
            var joint=terminals.joints.get(junction);
            if(joint!=null){
                out.heading(description(joint));
                var b=p().bus.board(owner);
                if(joint.ends().size()>1)for(var t:joint.ends()){
                    var leg=pin(t,joint.field());
                    out.add("分开 "+b.terminals.get(t).name(),()->electric(c->TerminalJunctions.separate(c,leg)));
                }
            }
            for(var f:boardCircuit.feeds)if(terminals.point(f.point()).equals(junction))
                out.add("断开馈电",()->electric(c->c.feeds.remove(f)));
            return;
        }
        var n=graph.get(node);
        if(n==null){out.heading(p().name(owner));return;}
        out.heading(n.op==Op.READ&&selectedOutput!=0?inputName(selectedOutput):name(n));
        if(n.op==Op.STATE){
            out.add("初始吸起",n.initial,()->modify(g->g.get(n.id).initial=!n.initial));
            out.add(n.conflict.label,()->ui.choose("同时动作",List.of(Conflict.values()),v->v.label,
                    v->modify(g->g.get(n.id).conflict=v)));
            delay(out,n,true);delay(out,n,false);
        }
        if(n.op.gate())out.add("＋ 输入",()->modify(g->g.get(n.id).addInput()));
        for(int i=0;i<n.sources.size();i++){
            int slot=i;
            var row=out.bar();
            out.cell(row,n.label(i),input!=null&&input.equals(new Input(n.id,i)),()->{
                input=new Input(n.id,slot);if(pane==null)view.restore(new Camera(nodes.get(n.id).x(),nodes.get(n.id).y(),1));ui.refresh();
            });
            if(n.sources.get(i)!=0)out.cell(row,"断开",false,()->modify(g->g.wire(0,g.get(n.id),slot)));
            if(n.op.rules()&&i>0)out.cell(row,"↑",false,()->modify(g->g.get(n.id).moveRow(slot,slot-1)));
            if(n.op.rules()||n.op.gate()&&n.sources.size()>n.op.inputs)
                out.cell(row,"－",false,()->modify(g->g.get(n.id).removeInput(slot)));
        }
        if(n.op==Op.LAMP)out.add("＋ 灯形",()->ui.choose("灯形",p().lamps(owner),s->s,s->modify(g->g.get(n.id).rule("",s,0))));
        if(n.op==Op.CODE)out.add("＋ 发码",()->ui.choose("行别",List.of("上行","下行"),s->s,b->
                ui.choose("机车码",DesignTemplates.CODES,s->s,s->modify(g->g.get(n.id).rule(b,s,0)))));
        if(n.op==Op.READ){
            var target=p().bus.target(owner,n.target);
            out.add("追溯  "+p().name(target),()->{view.pickObject(target);view.focusSelection();});
        }
        if(!n.op.sink())out.add("删除节点",this::delete);
    }
}
