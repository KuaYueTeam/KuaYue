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
    private final Map<Integer,Integer> directions=new HashMap<>();
    private final Map<Integer,Pt> outputs=new LinkedHashMap<>();
    record Input(int node,int index){}
    private final Map<Input,Pt> inputs=new LinkedHashMap<>();
    private final Map<String,Pt> points=new LinkedHashMap<>();
    private final Map<String,String> labels=new LinkedHashMap<>();
    private final Map<Object,OrthogonalWires.Run> routes=new LinkedHashMap<>();
    private final Map<Wire,OrthogonalWires.Run> controls=new LinkedHashMap<>();
    private final List<Integer> boundary=new ArrayList<>();
    private final List<Node> readers=new ArrayList<>();
    private final Map<Integer,Double> pitchByPin=new HashMap<>();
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
        hideFields();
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
            var socket=p.combinations.inputs.get(page.id());
            if(p.definition(page)==null&&socket==null)return false;
            if(p.combinations.receivesExternally(page))return false;
            graph=editingGraph(p);
        }
        if(graph.get(node)==null)node=0;
        if(graph.get(selectedOutput)==null)selectedOutput=0;
        if(input!=null&&(graph.get(input.node)==null||input.index>=graph.get(input.node).sources.size()))input=null;
        if(graph.get(source)==null)source=0;
        if(boardCircuit!=null&&!boardCircuit.wires.contains(wire))wire=null;
        nodes.clear();camera=null;boundary.clear();readers.clear();
        for(var n:graph.nodes)if(n.op==Op.READ){
            readers.add(n);boundary.add(n.id);boundary.addAll(n.extra.keySet());
        }
        if(selectedOutput!=0&&graph.get(selectedOutput).op==Op.READ)node=graph.get(selectedOutput).id;
        if(boardCircuit==null){
            var display=LogicPlacement.display(graph);
            for(var n:graph.nodes){
                var pos=display.getOrDefault(n.id,new LogicPlacement.Point(n.x,n.y));
                nodes.put(n.id,new Pt(pos.y(),pos.x()));
            }
        }else{
            int scroll=pane==null?0:pane.scroll;
            int lowerScroll=pane==null?0:pane.lowerScroll;
            pane=new RelayPaneView(view,boardCircuit,terminals,this::shortName,owner,circuit);
            pane.scroll=scroll;pane.lowerScroll=lowerScroll;
        }
        return true;
    }
    private LogicGraph editingGraph(InterlockingProject p){
        var g=p.graph(page).copy();
        var socket=p.combinations.inputs.get(page.id());
        if(socket!=null&&socket.attribute()&&p.combinations.graph(page)==null)
            g.wire(g.add(socket.initial()?Op.TRUE:Op.FALSE,"","",10,40).id,g.output(),0);
        SharedReads.combine(g);
        return g;
    }

    private UIElement rack;
    private int fieldWidth;
    private boolean isCondition(){return CircuitAttributes.receiver(p(),page);}
    void hideFields(){
        if(rack!=null){rack.removeSelf();rack=null;}
        fieldWidth=0;
    }

    // A compact rack for small conditions. Large drawings keep their indexed sockets and
    // use the same editor on the selected output so adjacent controls never cover each other.
    private boolean inline(){
        return isCondition()&&!ui.testing()&&!readers.isEmpty()
                &&(view.width-132)/readers.size()>=92&&boundary.size()*14<=view.width-132;
    }
    void fields(){
        if(!inline()){hideFields();return;}
        if(fieldWidth==view.width)return;
        hideFields();
        fieldWidth=view.width;
        rack=WorkbenchWidgets.row();
        rack.layout(l->l.positionType(dev.vfyjxf.taffy.style.TaffyPosition.ABSOLUTE)
                .top(2).left(74).width(fieldWidth-132).height(18));
        for(var reader:readers){
            int id=reader.owns(selectedOutput)?selectedOutput:reader.id;
            var slot=WorkbenchWidgets.row().layout(l->l.flex(1).minWidth(0)
                    .justifyContent(dev.vfyjxf.taffy.style.AlignContent.CENTER));
            var cell=WorkbenchWidgets.row().layout(l->l.widthPercent(100).maxWidth(166));
            editor(cell,id);
            slot.addChild(cell);
            rack.addChild(slot);
        }
        view.addChild(rack);
    }

    private void editor(UIElement cell,int id){
        var n=graph.get(id);
        String initial=inputName(id);
        var field=WorkbenchWidgets.field(initial,s->{});
        field.layout(l->l.minWidth(0).flex(1));
        field.style(s->s.tooltips(net.minecraft.network.chat.Component.literal(initial)));
        field.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.KEY_DOWN,e->{
            if(e.keyCode==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){
                field.setText(initial,false);view.focus();
            }else if(e.keyCode==org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER||e.keyCode==org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER){
                String text=field.getValue().strip();
                field.setText(initial,false);
                if(!initial.equals(text))ui.attempt(()->view.searchSignal(text,src->retarget(id,src)));
            }else return;
            e.stopImmediatePropagation();
        },true);
        field.addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.BLUR,e->field.setText(initial,false));
        cell.addChildren(field,SignalPicker.dropper(ui.action(()->view.pickSignal(src->retarget(id,src)))));
    }
    private void retarget(int id,Page dest){
        modify(g->{
            var before=g.get(id);
            if(before==null||before.op!=Op.READ)throw new IllegalArgumentException("原接点已移除");
            int replacement=g.add(Op.READ,dest.owner(),dest.member(),before.x,before.y).id;
            g.leads.put(replacement,Lead.ATTRIBUTE);
            for(var n:g.nodes)n.sources.replaceAll(k->k==id?replacement:k);
            g.removeRead(id);
            selectedOutput=node=SharedReads.combine(g).getOrDefault(replacement,replacement);
        });
    }

    private void modify(Consumer<LogicGraph> edit){modifyGraph((p,g)->edit.accept(g));}
    private void modifyGraph(java.util.function.BiConsumer<InterlockingProject,LogicGraph> edit){
        ui.edit(q->{
            if(!circuit.isEmpty()){
                var c=board(q,owner).circuits.get(circuit);
                SharedReads.combine(c);
                edit.accept(q,c.logic);
                SharedReads.combine(c);
            }
            else if(q.combinations.canEdit(page)){
                var g=editingGraph(q);
                edit.accept(q,g);
                SharedReads.combine(g);
                if(member.startsWith("#") || CircuitAttributes.panelInput(q,page))InputCircuit.check(page,g);
                q.edits.graphs.put(page.id(),g);
            }else{
                var inst=q.edits.instances.get(owner);
                var def=inst==null?null:q.edits.templates.get(inst.template());
                var shared=def==null?null:def.graphs.get(new Page(CombinationTemplate.SELF,member).id());
                if(shared==null)throw new IllegalArgumentException("请在接管输出的组合中编辑");
                SharedReads.combine(shared);edit.accept(q,shared);SharedReads.combine(shared);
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
    void selectNode(int id){
        if(graph.get(id)==null)return;
        node=id;
        arrange();
        var at=nodes.get(id);
        if(at!=null)view.restore(new Camera(at.x(),at.y(),Math.max(1,view.scale)));
        ui.refresh();
    }
    void frame(){
        if(pane!=null){
            pane.scroll=pane.lowerScroll=0;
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
                        (pane.bottom-pane.top-6)/Math.max(1,ys.getMax()-ys.getMin())),.005,1);
                view.restore(new Camera((xs.getMax()+xs.getMin())*.5-12/zoom,
                        (ys.getMax()+ys.getMin())*.5-(pane.top+pane.bottom-view.height)*.5/zoom,zoom));
            }
            return;
        }
        var all=new ArrayList<Pt>();
        for(var n:graph.nodes)if(n.op!=Op.READ)all.add(nodes.get(n.id));
        view.frame(all,1.1);
    }
    void options(UIElement row){
        var title=circuit.isEmpty()?p().portName(owner,member):circuit;
        row.addChild(label(title,BLUE).layout(l->l.width(fontWidth(title)+9)));
        if(isCondition()&&p().edits.graphs.containsKey(page.id()))
            ui.option(row,"恢复默认",false,()->ui.edit(q->CircuitAttributes.reset(q,page)));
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
        pitchByPin.clear();
        int bankWidth=Math.max(1,width-132);
        int capacity=Math.max(1,bankWidth/13);
        int row=0;
        // The editable header belongs to the device. Its pins remain independent wire targets.
        for(int i=0;i<readers.size();){
            int end=i,used=0;
            while(end<readers.size()){
                int count=1+readers.get(end).extra.size();
                if(end!=i&&used+count>capacity)break;
                used+=count;end++;
            }
            double span=bankWidth/(double)(end-i);
            for(int j=i;j<end;j++){
                var reader=readers.get(j);
                var ids=new ArrayList<Integer>();ids.add(reader.id);ids.addAll(reader.extra.keySet());
                double x=74+span*(j-i+.5);
                int columns=Math.min(capacity,ids.size());
                double pitch=Math.min(86,span/columns);
                double top=(inline()?25:16)+row*35;
                for(int k=0;k<ids.size();k++){
                    int count=Math.min(columns,ids.size()-k/columns*columns);
                    var pt=new Pt(x+pitch*(k%columns-(count-1)*.5),top+(ids.size()>1?13:0)+k/columns*15);
                    outputs.put(ids.get(k),pt);
                    pitchByPin.put(ids.get(k),pitch);
                }
            }
            row+=Math.max(1,(used+capacity-1)/capacity);
            i=end;
        }
        var axis=new HashMap<Integer,Double>();
        nodes.forEach((id,at)->axis.put(id,at.y()));
        for(int id:boundary)axis.put(id,Double.NEGATIVE_INFINITY);
        var facing=new GateFacing(graph,axis);
        directions.clear();
        for(var n:graph.nodes){
            if(n.op==Op.READ)continue;
            int direction=facing.direction(n,1);
            directions.put(n.id,direction);
            var center=view.screen(nodes.get(n.id));
            for(int i=0;i<n.sources.size();i++)
                inputs.put(new Input(n.id,i),center.add((i-(n.sources.size()-1)*.5)*socketPitch(),-halfHeight()*direction));
            if(!n.op.sink()){
                var ids=new ArrayList<Integer>();ids.add(n.id);ids.addAll(n.extra.keySet());
                for(int i=0;i<ids.size();i++)outputs.put(ids.get(i),center.add((i-(ids.size()-1)*.5)*socketPitch(),halfHeight()*direction));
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
        if(def!=null){
            if(def.state())return "状态 "+def.id();
            return def.id().matches("[0-9]*[A-Z]+[0-9]*")?def.id():def.name();
        }
        var name=p().portName(target,port);
        return name.length()>10?"#"+id:name;
    }
    boolean scroll(double delta){
        if(pane==null||!pane.scroll(delta))return false;
        camera=null;
        return true;
    }
    private RelayLeads leads;
    private void arrangeEnds(){
        pane.arrange(outputs,inputs);
        boardCircuit.points.forEach((k,pt)->points.put(k,view.screen(pane.project(pt.x(),pt.y()))));
        pane.terminals(p().bus.board(owner),terminals,points);
        for(var joint:terminals.joints.values())labels.put(joint.point(),joint.field());
        pane.local(points,outputs,inputs);
    }
    private void route(){
        routes.clear();controls.clear();
        var router=new OrthogonalWires();
        if(pane!=null){
            leads=new RelayLeads();
            for(var w:terminals.visible){
                var run=router.route(point(w.a()),point(w.b()),true,terminals.point(w.a()));
                if(run==null)continue;
                routes.put(w,run);
                if(w.contact()){
                    var at=pane.contactPosition(w,run);
                    pane.contacts.put(w,at);
                    router.avoid(at,5,Math.min(4,pane.pitch()*.32));
                }
            }
            pane.avoidGates(router);
            pane.contacts.forEach((w,at)->{
                var end=at.add(0,pane.lower.contains(w.control())?2:-2);
                if(pane.flow.inline.contains(w.control()))
                    controls.put(w,pane.inlineLink(router,w.control(),outputs.get(w.control()),end,0));
                else leads.add(w.control(),end);
            });
            for(var f:boardCircuit.feeds){
                var at=point(f.point());
                if(at==null)continue;
                if(pane.flow.inline.contains(f.source()))
                    routes.put(f,pane.inlineLink(router,f.source(),outputs.get(f.source()),at,0));
                else leads.add(f.source(),at);
            }
        }
        var logic=new OrthogonalWires();
        if(pane!=null){
            pane.gates.forEach((id,pos)->logic.avoid(pos,pane.radii.get(id),7));
            pane.reads.forEach((id,pos)->logic.avoid(pos,pane.radii.get(id)-3,5));
        }else for(var n:graph.nodes)if(n.op!=Op.READ)
            logic.avoid(view.screen(nodes.get(n.id)),radius(n),halfHeight());
        inputs.forEach((in,at)->{
            int src=graph.get(in.node).sources.get(in.index);
            if(src==0)return;
            if(pane!=null&&pane.flow.inline.contains(in.node)){
                if(pane.flow.inline.contains(src))routes.put(in,pane.inlineLink(router,src,outputs.get(src),at,in.node));
                else leads.add(src,at);
            }else if(pane!=null)routes.put(in,pane.logicLink(logic,src,outputs.get(src),at,in.node));
            else if(outputs.containsKey(src)){
                var from=outputs.get(src);
                var start=from.add(0,6*directions.getOrDefault(src,1));
                var end=at.add(0,-6*directions.get(in.node));
                routes.put(in,logic.link(from,start,end,at,false,src));
            }
        });
        if(pane!=null){
            routes.values().forEach(leads::avoid);
            leads.route(outputs,pane.exits,pane.pitch(),pane.lower);
        }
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
    private double socketPitch(){return Math.max(10,16*view.scale);}
    private double halfHeight(){return Math.max(10,17*view.scale);}
    private double radius(Node n){
        double label=Math.max(20,Math.min(48,fontWidth(name(n))*.5+4));
        return Math.max(Math.max(label,40*view.scale),Math.max(n.sources.size(),n.extra.size()+1)*socketPitch()*.5+4);
    }
    private int hit(Pt pos){
        if(pane!=null)return pane.gateAt(view.screen(pos));
        pos=view.screen(pos);
        for(var n:graph.nodes){
            if(n.op==Op.READ)continue;
            var c=view.screen(nodes.get(n.id));
            if(Math.abs(pos.x()-c.x())<=radius(n)&&Math.abs(pos.y()-c.y())<=halfHeight())return n.id;
        }
        return 0;
    }
    private Wire lineAt(Pt pos){
        if(pane!=null){
            if(!pane.insideBoard(pos.y()))return null;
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
        if(n.op.sink())return (n.op==Op.STATE?"状态  ":"")+p().portName(owner,member);
        return n.op.title;
    }
    private Integer outputAt(Pt pos){
        if(pane!=null){
            var pin=pane.readAt(pos);
            if(pin!=null)return pin;
            if(pane.insideBoard(pos.y())){
                var out=near(outputs,pos);
                return out!=null&&pane.flow.inline.contains(out)?out:null;
            }
        }
        return near(outputs,pos);
    }
    private String pointAt(Pt pos){
        if(pane!=null){
            if(!pane.insideBoard(pos.y()))return null;
            var common=pane.joinedAt(pos,points);
            if(common!=null)return common;
        }
        return near(points,pos);
    }
    private boolean local(int id){return pane!=null&&pane.flow.inline.contains(id);}
    private void drop(){
        for(var path:leads.paths)draw(path.run(),0xff4e99b9,false);
        leads.junctions.forEach((id,list)->list.forEach(p->view.dot(p,1,BLUE)));
    }
    private void arrow(Pt at,int sign,int color){
        for(int dy:new int[]{-3,3})view.line(at.add(sign*4,dy),at,1,color);
    }
    private void electricDrawing(int focus){
        pane.lanes();
        pane.upper();
        pane.labels();
        drop();
        for(var w:terminals.visible)draw(routes.get(w),RAIL,w.equals(wire));
        controls.forEach((w,run)->draw(run,BLUE,w.control()==focus||w.equals(wire)));
        for(var f:boardCircuit.feeds){
            var at=point(f.point());
            if(at==null)continue;
            boolean hot=f.source()==focus;
            var run=routes.get(f);
            if(run!=null){
                draw(run,BLUE,hot);
                var pts=run.points();
                var prev=pts.get(pts.size()-2);
                if(prev.y()==at.y())arrow(at.add(prev.x()>at.x()?4:-4,0),prev.x()>at.x()?1:-1,hot?GOLD:BLUE);
            }else{
                int dir=pane.lower.contains(f.source())?1:-1;
                for(int dx:new int[]{-3,3})view.line(at.add(dx,dir*6),at.add(0,dir*2),1,hot?GOLD:BLUE);
            }
        }
        pane.contacts.forEach((w,at)->{
            boolean hot=w.control()==focus||w.equals(wire);
            int color=hot?GOLD:graph.get(w.control())==null?RED:GREEN;
            int x=(int)Math.round(at.x()),y=(int)Math.round(at.y());
            view.g.fill(x-2,y-1,x+3,y+2,PAPER);
            for(int dx:List.of(-3,3))view.line(at.add(dx,-3),at.add(dx,4),1,color);
            if(w.inverted())view.line(at.add(-4,3),at.add(4,-3),1,color);
            if(graph.get(w.control())==null)view.tag(at.add(11,0),"?",RED);
            else view.dot(at.add(0,pane.lower.contains(w.control())?3:-3),1,hot?GOLD:BLUE);
        });
        pane.flow.taps.forEach((id,pin)->{
            var at=point(pin);var out=outputs.get(id);
            if(at==null||out==null)return;
            int color=id==focus?GOLD:BLUE;
            view.line(at,out,1,color);
        });
        inputs.forEach((in,at)->{
            if(!local(in.node))return;
            int src=graph.get(in.node).sources.get(in.index);
            draw(routes.get(in),BLUE,in.node==focus||src!=0&&src==focus);
        });
        if(focus>0)for(var path:leads.paths)if(path.id()==focus)draw(path.run(),BLUE,true);
        pane.flow.taps.forEach((id,pin)->{
            var out=outputs.get(id);
            if(out!=null)view.output(out,true,point(pin).x()>out.x()?-1:1);
        });
        pane.localNodes(focus);
        inputs.forEach((in,at)->{if(local(in.node))view.dot(at,2,in.equals(input)?TEXT:GREEN);});
        for(int id:pane.flow.gates.keySet())view.output(outputs.get(id),true,pane.directions.get(id));
        points.forEach((id,at)->{
            var joint=terminals.joints.get(id);
            boolean active=id.equals(origin)||id.equals(junction);
            if(joint!=null){
                pane.commonPin(id,at,active?GOLD:GREEN);
                if(!joint.right()&&(pane.pitch()>=7||active)){
                    String text=fitText(labels.get(id),Math.max(13,(int)at.x()-39));
                    view.text(at.add(-8-fontWidth(text)*.5,0),text,active?GOLD:TEXT);
                }
            }
            if(joint!=null)view.analog(at,active?4:pane.pitch()<8?2:3,active);
            else view.dot(at,active?3:pane.pitch()>15?2:1,active?TEXT:GOLD);
        });
    }
    private int wireFocus(Pt pos){
        if(pane==null||!pane.insideBoard(pos.y()))return 0;
        var pin=pointAt(pos);
        if(pin!=null){
            for(var e:pane.flow.taps.entrySet())if(pin.equals(e.getValue()))return e.getKey();
            for(var f:boardCircuit.feeds)if(pin.equals(terminals.point(f.point())))return f.source();
        }
        for(var f:boardCircuit.feeds){
            var line=routes.get(f);
            if(line!=null&&line.distance(pos)<3)return f.source();
        }
        for(var in:inputs.keySet())if(local(in.node)){
            var line=routes.get(in);
            if(line!=null&&line.distance(pos)<3)return graph.get(in.node).sources.get(in.index);
        }
        return leads.near(pos);
    }
    void paint(){
        arrange();
        var cursor=new Pt(view.mx,view.my);
        var nearOutput=view.pointing()?outputAt(cursor):null;
        int focus=nearOutput!=null?nearOutput:source!=0?source:selectedOutput!=0?selectedOutput:node;
        Wire over=null;
        int trace=0;
        if(pane!=null){
            if(view.pointing()){
                over=pane.contactAt(cursor);
                trace=wireFocus(cursor);
            }
            if(nearOutput==null&&source==0){
                if(over!=null)focus=over.control();
                else if(view.pointing()&&pane.gateAt(cursor)!=0)focus=pane.gateAt(cursor);
                else if(trace>0)focus=trace;
                else if(wire!=null&&wire.contact())focus=wire.control();
            }
            electricDrawing(focus);
        }
        logicDrawing(focus);
        if(!view.pointing())return;
        if(outputs.containsKey(source))view.line(outputs.get(source),cursor,1,GOLD);
        if(points.containsKey(origin))view.line(points.get(origin),cursor,1,GOLD);
        var nearPoint=pointAt(cursor);
        if(nearPoint!=null&&terminals.joints.containsKey(nearPoint)){
            hint(cursor,description(terminals.joints.get(nearPoint)));
            return;
        }
        var in=near(inputs,cursor);
        if(in!=null)hint(cursor,graph.get(in.node).label(in.index));
        else if(nearOutput!=null||over!=null||trace>0){
            var n=graph.get(focus);
            if(n!=null)hint(cursor,n.op==Op.READ?inputName(focus):n.op.title);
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
            if(local(in.node))return;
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
            view.box(pos,radius(n)/view.scale,halfHeight()/view.scale,name(n),n.op.sink()?GOLD:RAIL,node==n.id);
            if(n.op.sink())view.output(pos.add(0,halfHeight()),false,1);
        }
        inputs.forEach((in,at)->{if(!local(in.node))view.dot(at,2,in.equals(input)?TEXT:GREEN);});
        if(pane==null)for(var reader:readers)drawReader(reader,focus);
        for(int id:boundary){
            if(local(id))continue;
            var at=outputs.get(id);
            var n=graph.get(id);var port=n.state(id);
            if(ui.testing()){
                var value=ui.trial.read(p().bus.target(owner,n.target),port).label;
                view.tag(pane==null?at.add(0,12):at.add(-8,0),value,GOLD);
            }
        }
        outputs.forEach((id,at)->{
            if(local(id))return;
            boolean side=pane!=null&&pane.reads.containsKey(id);
            int sign=side?pane.readDirection(id):direction(id);
            if(graph.get(id).op==Op.READ&&(!side||!pane.lower.contains(id))){
                if(CircuitBoard.isTap(graph.get(id).state(id)))view.analog(at,3,id==focus);
                else view.dot(at,2,GREEN);
            }else view.output(at,side,sign);
        });
    }
    private void drawReader(Node reader,int focus){
        var at=outputs.get(reader.id);
        var pitch=pitchByPin.get(reader.id);
        if(reader.extra.isEmpty()){
            var title=inputName(reader.id);
            if(fontWidth(title)+3>pitch&&reader.port.startsWith("@"))title=reader.port.substring(1);
            if(!inline()&&fontWidth(title)+3<=pitch)view.tag(at.add(0,-10),title,reader.id==focus?GOLD:TEXT);
            view.line(at,at.add(0,-5),1,BLUE);
            return;
        }
        var pins=new ArrayList<Integer>();pins.add(reader.id);pins.addAll(reader.extra.keySet());
        var right=pins.stream().map(outputs::get).mapToDouble(Pt::x).max().orElse(at.x());
        var center=(at.x()+right)*.5;
        int left=(int)(at.x()-pitch*.5+2),end=(int)(right+pitch*.5-2);
        int y=(int)at.y();
        boolean hot=reader.owns(focus);
        view.g.fill(left,y-15,end,y,hot?0xff493923:0xff222e3c);
        view.g.fill(left,y-1,end,y,hot?GOLD:BLUE);
        var target=p().bus.target(owner,reader.target);
        var name=p().name(target);
        if(!inline()&&fontWidth(name)+4<=end-left)view.tag(new Pt(center,y-23),name,hot?GOLD:TEXT);
        for(int id:pins){
            var label=p().portName(target,reader.state(id));
            if(fontWidth(label)+4>pitch)label=shortName(id);
            if(fontWidth(label)+4<=pitch)view.text(outputs.get(id).add(0,-9),label,focus==id?GOLD:TEXT);
        }
    }
    private void normalize(LogicGraph graph){
        for(var n:graph.nodes){
            var p=nodes.get(n.id);
            if(p!=null){n.x=(int)(boardCircuit==null?p.y():p.x());n.y=(int)(boardCircuit==null?p.x():p.y());}
        }
    }
    private void put(Pt at,Op op,String target,String port){
        if(op==Op.READ)for(var n:graph.nodes){
            if(n.op==op&&n.target.equals(target)&&n.states().contains(port)&&n.range.isEmpty()&&n.combine.isEmpty()
                    &&n.also.isEmpty()){
                node=n.id;
                selectedOutput=n.port.equals(port)?n.id:n.extra.entrySet().stream()
                        .filter(e->e.getValue().equals(port)).findFirst().orElseThrow().getKey();
                hideFields();
                view.choose(SELECT);
                return;
            }
        }
        modify(g->{
            normalize(g);
            var added=g.add(op,target,port,(int)(boardCircuit==null?at.y():at.x()),(int)(boardCircuit==null?at.x():at.y()));
            if(op==Op.READ&&isCondition())g.leads.put(added.id,Lead.ATTRIBUTE);
        });
    }
    private CircuitContacts contacts(){
        boolean linked=boardCircuit!=null
                ?p().edits.instances.containsKey(owner)&&!p().edits.boards.containsKey(owner)
                :!p().combinations.canEdit(page);
        return new CircuitContacts(p(),owner,linked);
    }
    private void read(Pt at){
        if(isCondition()){
            view.pickSignal(src->put(at,Op.READ,src.owner(),src.member()));
            return;
        }
        view.readContact(contacts().all(),src->put(at,Op.READ,src.owner(),src.member()));
    }
    private void inspectMember(int id){
        var n=graph.get(id);
        var target=p().bus.target(owner,n.target);
        var key=boardCircuit==null?n.state(id):p().combinations.mapped(owner,n.target,n.state(id));
        if(p().definition(new Page(target,key))!=null)view.follow(target,key);
    }
    void click(Pt at,boolean twice){
        var pos=view.screen(at);
        arrange();
        var pin=pointAt(pos);var out=outputAt(pos);
        var in=near(inputs,pos);
        var socket=pin;
        if(view.tool==PLACE){
            if(brush==null){
                if(!pane.insideBoard(pos.y()))return;
                var line=lineAt(pos);var local=pane.unproject(at);
                electric(c->{if(line!=null){terminals.prepare(c,line);c.split(line,(int)local.x(),(int)local.y());}else c.point((int)local.x(),(int)local.y());});
            }else{
                var drop=pane==null?at:pos.y()<pane.top?pane.gatePosition(pos,false):new Pt(0,0);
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
        if(twice&&out!=null&&graph.get(out).op==Op.READ){inspectMember(out);return;}
        selectedOutput=out==null?0:out;
        hideFields();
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
            var newPos=local(id)?pane.unproject(to):pane.gatePosition(view.screen(to),pane.lower.contains(id));
            modify(g->{var n=g.get(id);n.x=(int)newPos.x();n.y=(int)newPos.y();});
        }else if(id!=0)modify(g->{normalize(g);var n=g.get(id);n.x+=(int)(boardCircuit==null?to.y()-from.y():to.x()-from.x());
            n.y+=(int)(boardCircuit==null?to.x()-from.x():to.y()-from.y());});
        else{
            String k=pointAt(view.screen(from));
            if(k!=null&&!labels.containsKey(k))electric(c->c.points.put(k,CircuitDrawing.position(pane.unproject(to))));
        }
    }
    private int direction(int id){
        return (pane==null?directions:pane.directions).getOrDefault(id,1);
    }
    void flip(){
        int id=node;
        var selected=graph.get(id);
        if(selected==null||!selected.canFlip()||ui.testing())return;
        int sign=direction(id);
        modify(g->g.get(id).facing=-sign);
    }
    void delete(){
        int id=node;var in=input;var link=wire;var k=junction;
        if(in!=null)modify(g->g.wire(0,g.get(in.node),in.index));
        else if(link!=null)electric(c->{terminals.prepare(c,link);c.wires.remove(link);});
        else if(!k.isEmpty()&&!labels.containsKey(k))electric(c->c.removePoint(k));
        else if(id!=0&&!graph.get(id).op.sink()){
            if(graph.get(id).op==Op.READ&&selectedOutput!=0){
                int pin=selectedOutput;
                if(boardCircuit!=null)electric(c->c.removeRead(pin));
                else modify(g->g.removeRead(pin));
            }
            else if(boardCircuit!=null)electric(c->c.removeNode(c.logic.get(id)));
            else modify(g->g.remove(g.get(id)));
        }
        cancel();
    }
    void palette(WorkbenchList out){
        var row=out.bar();
        for(var op:List.of(Op.READ,Op.AND,Op.OR,Op.NOT,Op.XOR,Op.TRUE,Op.FALSE))
            out.cell(row,op.title,brush==op&&view.tool==PLACE,()->{brush=op;view.choose(PLACE);});
        if(boardCircuit!=null)out.cell(row,"接点",brush==null&&view.tool==PLACE,()->{brush=null;view.choose(PLACE);});
        if(!isCondition()){
            if(boardCircuit==null)localContacts(out);
            view.components(out,owner);
        }
        for(String e:graph.errors())out.note(e,RED);
    }
    private void localContacts(WorkbenchList out){
        var contacts=contacts().local();
        if(contacts.isEmpty())return;
        var row=out.bar();
        row.addChild(label("本组",BLUE).layout(l->l.width(28)));
        int remaining=Math.max(80,view.width-55);
        for(var item:contacts){
            int width=Math.clamp(fontWidth(item.name())+14,36,110);
            if(width+35>remaining){
                out.cell(row,"更多",false,()->view.readContact(contacts,
                        pin->put(new Pt(0,0),Op.READ,pin.owner(),pin.member())));
                break;
            }
            var pin=item.address();
            boolean present=readers.stream().anyMatch(n->n.target.equals(pin.owner())&&n.states().contains(pin.member()));
            row.addChild(control(item.name(),present,ui.action(()->put(new Pt(0,0),Op.READ,pin.owner(),pin.member())))
                    .layout(l->l.width(width)));
            remaining-=width+2;
        }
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
        if(!isCondition()&&n.op.sink()&&member.startsWith("@")&&p().definition(page)!=null){
            boolean visible=!p().definition(page).hidden();
            out.add("公开为输出",visible,()->ui.edit(q->CircuitAttributes.publish(q,page,!visible)));
        }
        if(!member.startsWith("#")&&(n.op.gate()||n.op==Op.NOT)
                &&p().objects.get(owner).kind()==cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.COMBINATION){
            out.add("公开为输出",()->ui.prompt("输出名称","",name->modifyGraph((q,g)->
                    CircuitAttributes.publishGate(q,page,g,circuit.isEmpty()?null:board(q,owner).circuits.get(circuit),n.id,name))));
        }
        if(n.op==Op.STATE){
            out.add("初始吸起",n.initial,()->modify(g->g.get(n.id).initial=!n.initial));
            out.add(n.conflict.label,()->ui.choose("同时动作",List.of(Conflict.values()),v->v.label,
                    v->modify(g->g.get(n.id).conflict=v)));
            delay(out,n,true);delay(out,n,false);
        }
        if(n.canFlip()){
            var row=out.bar();
            out.cell(row,"翻转  F",false,this::flip);
            out.cell(row,"自动",n.facing==0,()->{if(n.facing!=0&&!ui.testing())modify(g->g.get(n.id).facing=0);});
        }
        if(n.op.gate())out.add("＋ 输入",()->modify(g->g.get(n.id).addInput()));
        for(int i=0;i<n.sources.size();i++){
            int slot=i;
            var row=out.bar();
            out.cell(row,n.label(i),input!=null&&input.equals(new Input(n.id,i)),()->{
                input=new Input(n.id,slot);if(pane==null)view.restore(new Camera(nodes.get(n.id).x(),nodes.get(n.id).y(),1));ui.refresh();
            });
            if(!isCondition()&&p().objects.get(owner).kind()==cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.COMBINATION
                    && !member.startsWith("#") && !n.op.rules() && (boardCircuit!=null||!p().combinations.canEdit(page)
                        || CircuitAttributes.definition(p(),owner)==null))
                out.cell(row,"公开为属性",false,()->ui.prompt("属性名称","",name->modifyGraph((q,g)->
                        CircuitAttributes.expose(q,page,g,n.id,slot,name,n.sources.get(slot)!=0))));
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
            int pin=selectedOutput!=0?selectedOutput:n.id;
            var key=boardCircuit==null?n.state(pin):p().combinations.mapped(owner,n.target,n.state(pin));
            if(isCondition()&&!inline())editor(out.bar(),pin);
            var inputPage=new Page(target,key);
            var port=p().combinations.inputs.get(inputPage.id());
            if(port!=null&&owner.equals(target)&&!isCondition()){
                out.add("公开为输出",port.exported(),()->ui.edit(q->CircuitAttributes.publish(q,inputPage,!port.exported())));
                if(port.attribute())out.add("默认接通",port.initial(),()->ui.edit(q->
                        CircuitAttributes.define(q,inputPage,new CombinationTemplate.DigitalPort(
                                port.id(),port.name(),port.all(),!port.initial(),port.hidden(),true,port.exported()))));
                out.add(port.attribute()?"改为直接接线":"设为属性",port.attribute(),()->ui.edit(q->
                        CircuitAttributes.define(q,inputPage,new CombinationTemplate.DigitalPort(
                                port.id(),port.name(),port.all(),port.initial(),port.hidden(),
                                !port.attribute(),port.exported()))));
            }
            var field=p().definition(inputPage);
            if(field!=null&&owner.equals(target)&&key.startsWith("@")&&!isCondition())
                out.add("公开为输出",!field.hidden(),()->ui.edit(q->CircuitAttributes.publish(q,inputPage,field.hidden())));
            if(field!=null)out.add(field.state()?"打开状态":"打开逻辑",()->inspectMember(pin));
            out.add("追溯  "+p().name(target),()->{view.pickObject(target);view.focusSelection();});
        }
        if(!n.op.sink())out.add(n.op==Op.READ&&!n.extra.isEmpty()?"删除接点":"删除节点",this::delete);
    }
}
