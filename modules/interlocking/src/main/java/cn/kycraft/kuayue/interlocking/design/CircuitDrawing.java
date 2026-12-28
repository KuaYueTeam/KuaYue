package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import net.minecraft.nbt.CompoundTag;
import java.util.*;
import cn.kycraft.kuayue.interlocking.design.CircuitLeads.Jack;
import static cn.kycraft.kuayue.interlocking.design.DraftTool.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import static cn.kycraft.kuayue.interlocking.design.DiagramData.*;
import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;

/** The top sheet and its focused subcircuits share one camera stack, selection and tool strip. */
final class CircuitDrawing extends DraftSurface {
    final Map<String,Pt> positions=new LinkedHashMap<>();
    private CircuitLeads leads;
    private DigitalLeads digital;
    private final Set<DigitalLeads.Pair> selectedPairs=new LinkedHashSet<>();
    private CircuitSignals signals;
    private InterlockingProject signalSource;
    private CircuitLeads.Level unfolded;
    private Cable expanded;
    private final Set<String> movable=new HashSet<>();
    private final Set<String> folded=new HashSet<>();
    private Set<Cable> cables=Set.of();
    private final Map<String,List<String>> children=new LinkedHashMap<>();
    private StationArrangement plot,previewPlot;
    private final Set<String> freeScopes=new HashSet<>();
    private final Map<String,Pt> equipment=new LinkedHashMap<>();
    private final Map<String,Pt> fieldPorts=new HashMap<>();
    private Jack pending;
    private Page source;
    private Cable wire;
    private Pack stamp;
    private final Deque<Camera> parents=new ArrayDeque<>();
    private String scope="";
    private CircuitDetailView detail;
    private final Deque<CircuitDetailView> visits=new ArrayDeque<>();

    private record Picking(CircuitDetailView previous, Camera camera, String scope, String owner,
                           DraftTool tool, InterlockingProject project, java.util.function.Consumer<Page> accept) {}
    private Picking picking;
    private SignalPicker popup;
    private Page traceAttribute;

    void pickSignal(java.util.function.Consumer<Page> accept) {
        ui.writable();
        if(picking!=null)return;
        picking = new Picking(detail, camera(), scope, selected, tool, project(), accept);
        if(detail!=null)detail.hideFields();
        detail = null;
        tool = SELECT;
        scope = "";
        if(!parents.isEmpty()) restore(parents.getLast());
        rebuild();
        ui.refresh();
    }
    boolean isPicking(){return picking!=null;}
    private void finishPick(Page result) {
        var saved = picking;
        picking = null;
        if(popup!=null){popup.removeSelf();popup=null;}
        if(saved==null)return;
        detail = saved.previous;
        tool = saved.tool;
        scope = saved.scope;
        selected = saved.owner;
        restore(saved.camera);
        rebuild();
        ui.refresh();
        if(result!=null && saved.project==project())ui.attempt(()->saved.accept.accept(result));
    }
    void searchSignal(String filter,java.util.function.Consumer<Page> accept){
        if(filter.isBlank()||popup!=null)return;
        var p=project();
        var labels=new LinkedHashMap<String,String>();
        var candidates=new LinkedHashMap<String,Page>();
        String query=filter.strip().toLowerCase(Locale.ROOT);
        for(var owner:p.objects.keySet()){
            if(!p.combinations.visible(owner))continue;
            for(String port:InputCircuit.outputs(p,owner)){
                var src=new Page(owner,port);
                String title=p.name(owner)+"."+CircuitAttributes.title(p,src);
                var field=p.schema(owner).members().get(port);
                if(field!=null&&!title.contains(field.id()))title+=" · "+field.id();
                if(!(title+" "+port).toLowerCase(Locale.ROOT).contains(query))continue;
                candidates.put(src.id(),src);labels.put(src.id(),title);
            }
        }
        if(candidates.isEmpty()){ui.report("没有匹配的公开输出");return;}
        if(candidates.size()==1){accept.accept(candidates.values().iterator().next());return;}
        popup=new SignalPicker(this,"公开输出",labels,filter,key->{
            popup.removeSelf();popup=null;
            if(project()==p)ui.attempt(()->accept.accept(candidates.get(key)));
        },()->{popup.removeSelf();popup=null;});
    }
    void offer(String owner) {
        if(picking==null||owner.isEmpty()||popup!=null)return;
        var p=project();
        var labels = new LinkedHashMap<String,String>();
        for(var port:InputCircuit.outputs(p,owner)){
            String title=CircuitAttributes.title(p,new Page(owner,port));
            var field=p.schema(owner).members().get(port);
            if(field!=null&&!title.contains(field.id())&&!field.id().equals(title))
                title+="  ·  "+field.id();
            labels.put(port,title);
        }
        if(labels.isEmpty()){ui.report(p.name(owner)+" 无公开输出");return;}
        popup=new SignalPicker(this,p.name(owner),labels,"",key->finishPick(new Page(owner,key)),()->finishPick(null));
    }

    void trace(Page page){
        traceAttribute=page.equals(traceAttribute)?null:page;
        rebuild();ui.refresh();
    }

    private void attributes(WorkbenchList out,String id){
        var p=project();
        var pins=p.combinations.pins(id);
        int width=pins.values().stream().filter(pin->pin.attribute()&&!pin.hidden())
                .mapToInt(pin->fontWidth(pin.name())+5).max().orElse(0);
        pins.forEach((key,pin)->{
            if(pin.attribute()&&!pin.hidden())attribute(out,new Page(id,key),Math.min(86,Math.max(54,width)));
        });
        for(var e:p.edits.externalBindings.entrySet()){
            Page page=Page.parse(e.getKey());
            if(!page.owner().equals(id)||!p.combinations.receivesExternally(page))continue;
            var terminal=e.getValue().terminalDevice();
            String from=p.objects.containsKey(terminal)?p.name(terminal):"外线";
            var local=e.getValue().channel().local();
            out.add(field(page)+"   ← "+from+(local==null?"":" · "+local.port()),()->{
                if(positions.containsKey(terminal)){pickObject(terminal);focusSelection();}
            });
        }
    }
    private void attribute(WorkbenchList out,Page page,int labelWidth){
        var p=project();
        var value=CircuitAttributes.value(p,page);
        if(value.form()==CircuitAttributes.Form.EXTERNAL)return;
        var row=out.bar();
        var key=field(page);
        row.addChild(control(key,page.equals(traceAttribute),ui.action(()->trace(page)))
                .layout(l->l.width(labelWidth).flexShrink(1).minWidth(0)));
        String text=switch(value.form()){
            case CONSTANT,DEFAULT -> (value.level()?"☑":"☐")+(value.form()==CircuitAttributes.Form.DEFAULT?" 默认":"");
            case REFERENCE -> p.objects.containsKey(value.source().owner())?
                    p.name(value.source().owner())+"."+field(value.source()):"失效引用";
            default -> "(条件图)";
        };
        Runnable edit=()->follow(page.owner(),page.member());
        Runnable sample=()->pickSignal(src->ui.edit(q->CircuitAttributes.set(q,page,src,false)));
        row.addChild(control(text,false,ui.action(()->{
            switch(value.form()){
                case CONSTANT,DEFAULT -> ui.edit(q->CircuitAttributes.set(q,page,null,!value.level()));
                case REFERENCE -> sample.run();
                default -> edit.run();
            }
        })).layout(l->l.flex(1).minWidth(33)));
        var picker=SignalPicker.dropper(ui.action(sample));
        picker.setActive(value.simple());
        row.addChild(picker);
        row.addChild(control("图",!value.simple(),ui.action(edit)).layout(l->l.width(18)));
    }

    CircuitDrawing(InterlockingWorkbench ui){
        super(ui,Sheet.CIRCUIT);
        setFocusable(true);
        addEventListener(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.TICK,e->{
            if(detail!=null)detail.fields();
        });
    }
    private void root(){
        if(picking!=null)finishPick(null);
        if(!parents.isEmpty())restore(parents.getLast());
        if(detail!=null)detail.hideFields();
        parents.clear();visits.clear();scope="";detail=null;cancel();wire=null;selectedPairs.clear();expanded=null;unfolded=null;
    }
    @Override void sync(boolean opening){
        if(picking!=null)finishPick(null);
        if(popup!=null){popup.removeSelf();popup=null;}
        if(opening){traceAttribute=null;root();folded.clear();freeScopes.clear();stamp=null;}
        super.sync(opening);
    }
    @Override void sheet(String id){root();super.sheet(id);}
    @Override void choose(DraftTool t){
        if(previewPlot!=null){
            previewPlot=null;
            fit=true;
        }
        boolean showingAll=tool==TRACE;
        if(t==CHANGES){root();rebuild();}
        super.choose(t);
        if(t!=CHANGES&&showingAll!=(tool==TRACE))rebuild();
    }
    void flip(){if(detail!=null)detail.flip();}
    boolean inDetail(){return detail!=null;}
    @Override boolean scrollInside(double delta){return detail!=null&&detail.scroll(delta);}
    @Override void cancel(){super.cancel();if(picking!=null){finishPick(null);return;}pending=null;source=null;if(detail!=null)detail.cancel();}
    @Override void rebuild(){
        var p=project();
        if(!scope.isEmpty()&&!p.objects.containsKey(scope))root();
        if(detail!=null&&!detail.refresh())back();
        positions.clear();movable.clear();children.clear();
        var data=p.edits.diagram;
        cables=connections(p);
        if(wire!=null&&cables.stream().noneMatch(c->c.sameEnds(wire)&&c.fields().containsAll(wire.fields())))wire=null;
        previewPlot=null;
        plot=new StationArrangement(p,area);
        equipment.clear();
        if(scope.isEmpty()||!freeScopes.contains(scope)){
            plot.fixed.forEach((id,pt)->{
                var kind=p.plan.devices.get(id).kind();
                if(kind==Kind.STOCK||kind==Kind.JOINT)return;
                equipment.put(id,pt);
                positions.put(id,pt);
            });
        }
        data.groups().forEach((child,parent)->children.computeIfAbsent(parent,k->new ArrayList<>()).add(child));
        // The station is one drawing. A transparent parent never takes its children's seats.
        for(var e:plot.positions.entrySet()){
            String id=e.getKey();
            if(!p.objects.containsKey(id))continue;
            movable.add(id);
            if(!inside(id)||id.equals(scope))continue;
            if(children.containsKey(id)&&!collapsed(id)&&p.bus.board(id)==null&&p.fields(id).isEmpty())continue;
            positions.put(id,e.getValue());
        }
        leads=new CircuitLeads(p.bus,positions,cables,plot);
        if(signalSource!=p){
            signals=new CircuitSignals(p);
            signalSource=p;
        }
        var boxes=new LinkedHashMap<String,DigitalLeads.Box>();
        positions.forEach((id,pt)->{
            if(!equipment.containsKey(id))boxes.put(id,new DigitalLeads.Box(pt,p.panelElements.containsKey(id)?24:53,top(id),bottom(id)));
        });
        fieldPorts.clear();
        equipment.forEach((id,pt)->{
            var headroom=plot.headroom.get(id);
            var port=DigitalClearance.fieldPort(headroom==null?pt:pt.add(0,-headroom-17),boxes.values());
            fieldPorts.put(id,port);
            boxes.put(id,new DigitalLeads.Box(port,4,4,4));
        });
        digital=new DigitalLeads(signals.visible(p,traceAttribute,tool==TRACE),boxes,this::representative,leads.guide);
        selectedPairs.removeIf(pair->digital.paths.stream().noneMatch(path->path.pair().equals(pair)));
        if(expanded!=null&&(!positions.containsKey(expanded.a().owner())||!positions.containsKey(expanded.b().owner())))expanded=null;
        unfolded=expanded==null?null:leads.expand(expanded);
        if(pending!=null&&!level().pins.containsKey(pending))pending=null;
        if(source!=null&&!positions.containsKey(source.owner()))source=null;
    }
    private Pt fieldPort(String id,Pt pt){
        return fieldPorts.getOrDefault(id,pt);
    }
    private String representative(String id){
        var groups=project().edits.diagram.groups();
        var current=id;
        for(int i=0;i<=groups.size();i++){
            if(positions.containsKey(current))return current;
            if(!groups.containsKey(current))break;
            current=groups.get(current);
        }
        return project().partTracks.getOrDefault(id,id);
    }
    private CircuitLeads.Level level(){
        if(pending!=null)return unfolded!=null&&unfolded.pins.containsKey(pending)?unfolded:
                pending.single()?leads.singles:leads.bundles;
        if(scale>=CircuitLeads.DETAIL)return unfolded==null?leads.singles:unfolded;
        return leads.bundles;
    }
    private boolean collapsed(String id){
        return folded.contains(id)||project().edits.diagram.basic().contains(id);
    }
    private boolean inside(String id){
        var parents=project().edits.diagram.groups();
        int count=0;
        while(true){
            String parent=parents.getOrDefault(id,"");
            if(parent.equals(scope))return true;
            if(parent.isEmpty()||collapsed(parent)||++count>parents.size())return false;
            id=parent;
        }
    }
    void previewChanges(StationArrangement next){
        if(tool!=CHANGES||next==null||!movable.isEmpty())return;
        previewPlot=next;fit=true;
    }
    @Override void frame(){
        if(previewPlot!=null){
            var pts=new ArrayList<Pt>(previewPlot.positions.values());
            previewPlot.rails.values().forEach(pts::addAll);
            frame(pts,1);return;
        }
        if(detail!=null){detail.frame();return;}
        var points=new ArrayList<Pt>();
        if(scope.isEmpty())plot.rails.values().forEach(points::addAll);
        positions.forEach((id,pos)->{if(scope.isEmpty()||movable.contains(id))points.add(pos);});
        frame(points,1);
    }
    @Override void focusSelection(){
        if(detail!=null||!positions.containsKey(selected)&&!scope.isEmpty()){root();rebuild();}
        var at=positions.get(selected);
        if(at!=null)restore(new Camera(at.x(),at.y(),Math.max(.92,scale)));
    }
    private void back(){
        if(detail!=null)detail.hideFields();
        if(detail!=null&&!visits.isEmpty()){
            detail=visits.pop();selected=detail.owner;
            restore(parents.pop());cancel();rebuild();ui.refresh();return;
        }
        if(detail!=null)detail=null;
        else scope=project().edits.diagram.groups().getOrDefault(scope,"");
        if(!parents.isEmpty())restore(parents.pop());else fit=true;
        cancel();rebuild();ui.refresh();
    }
    void follow(String id,String member){
        var target=new Page(id,member);
        if(project().combinations.receivesExternally(target))return;
        if(project().definition(target)==null&&!project().combinations.inputs.containsKey(target.id()))return;
        if(detail!=null){
            if(detail.owner.equals(id)&&detail.member.equals(member))return;
            visits.push(detail);parents.push(camera());
        }
        open(id,member,"");
    }
    void components(WorkbenchList out,String id){
        members(out,id);
        var p=project();
        for(var m:p.fields(id))if(!m.key().startsWith("#"))
            out.add((m.state()?"◇  ":"   ")+CircuitAttributes.title(p,new Page(id,m.key())),
                    ()->follow(id,m.key()));
        for(String key:InputCircuit.inputs(p,id))out.add("■  "+p.portName(id,key),()->follow(id,key));
    }
    void members(WorkbenchList out,String id){
        if(!project().objects.containsKey(id))return;
        var row=out.bar();
        for(boolean state:List.of(true,false))out.cell(row,state?"＋ 状态":"＋ 逻辑",false,()->
            ui.prompt(state?"状态标识":"逻辑标识","",name->{
                var key=new String[1];
                ui.edit(q->key[0]=q.create(id,name,name,state).member(),()->follow(id,key[0]));
            }));

    }
    private void open(String id,String member,String circuit){
        var next=new CircuitDetailView(this,id,member,circuit);
        if(!next.refresh())return;
        if(detail==null)parents.push(camera());
        if(detail!=null)detail.hideFields();
        detail=next;selected=id;fit=width<=0||height<=0;
        if(!fit)detail.frame();
        choose(SELECT);
    }
    @Override void enter(){
        if(detail!=null||selected.isEmpty())return;
        if(children.containsKey(selected)){
            parents.push(camera());scope=selected;selected="";fit=true;rebuild();choose(SELECT);return;
        }
        var board=project().bus.board(selected);
        if(board!=null&&!board.circuits.isEmpty()){open(selected,"",board.circuits.keySet().iterator().next());return;}
        project().fields(selected).stream().findFirst().ifPresent(m->open(selected,m.key(),""));
    }
    @Override void options(UIElement row){
        if(picking!=null){ui.option(row,"取消拾取",true,this::cancel);return;}
        if(!scope.isEmpty()||detail!=null)
            ui.option(row,"‹ "+project().name(detail!=null?detail.owner:scope),false,this::back);
        if(detail!=null)detail.options(row);
        else if(tool==PLACE||tool==SELECT){
            ui.option(row,"站场吸附",!freeScopes.contains(scope),()->{
                if(!freeScopes.remove(scope))freeScopes.add(scope);
                rebuild();ui.refresh();
            });
            ui.option(row,"排列  "+direction(area)+" ▾",false,()->arrange(area));
            if(tool==PLACE)row.addChild(label(stamp==null?"新组合":stamp.main().name,TEXT));
        }
        else if(pending!=null)row.addChild(label(jackName(pending),BLUE));
        else if(source!=null)row.addChild(label(project().name(source.owner())+" · "+field(source),GOLD));
        if(detail==null&&expanded!=null)ui.option(row,"收起线束",false,()->{
            expanded=null;unfolded=null;wire=null;cancel();ui.refresh();
        });
    }
    private String direction(String id){
        var choice=project().edits.diagram.vertical().get(id);
        return choice==null?"自动":choice?"竖排":"横排";
    }
    private void arrange(String id){
        ui.choose("组合排列",List.of("自动","横排","竖排"),s->s,s->ui.edit(q->{
            var rules=q.edits.diagram.vertical();
            if(s.equals("自动"))rules.remove(id);else rules.put(id,s.equals("竖排"));
        },()->{if(id.equals(area))fit=true;else focusSelection();}));
    }
    private String socketName(Socket s){
        var board=project().bus.board(s.owner());
        var term=board==null?null:board.terminals.get(s.terminal());
        return project().name(s.owner())+" · "+(term==null?"?":term.name());
    }
    private String jackName(Jack jack){
        return socketName(jack.socket())+" · "+jack.circuit()+(jack.single()?" "+jack.field():"");
    }
    private String cableName(Cable c){
        return c.circuit()+" · "+(c.fields().size()==1?c.fields().iterator().next():c.fields().size()+" 根");
    }
    private String hit(Pt at){
        String found="";
        for(var e:positions.entrySet()){
            Pt c=e.getValue();
            if(equipment.containsKey(e.getKey())){
                if(c.dist(at)*scale<6||fieldPort(e.getKey(),c).dist(at)*scale<6)found=e.getKey();
                continue;
            }
            if(project().panelElements.containsKey(e.getKey())&&scale<.15)continue;
            if(Math.abs(c.x()-at.x())<=(project().panelElements.containsKey(e.getKey())?24:53)&&at.y()>=c.y()-top(e.getKey())&&at.y()<=c.y()+bottom(e.getKey()))found=e.getKey();
        }
        return found;
    }
    private Jack socket(Pt at){return level().socket(at,(level()!=leads.bundles?3:5)/scale);}
    private CircuitLeads.Path cable(Pt at){return level().closest(at,level()!=leads.bundles?2/scale:Math.max(3/scale,10));}
    private int top(String id){return Math.max(half(id),leads.banks.get(id).top());}
    private int bottom(String id){return Math.max(half(id),leads.banks.get(id).bottom());}
    private int half(String id){
        if(project().objects.get(id).kind()!=Kind.COMBINATION)return 13;
        return collapsed(id)?18:24;
    }
    void output(Pt at,boolean horizontal,int sign){
        int color=GOLD;
        int x=(int)Math.round(at.x()),y=(int)Math.round(at.y());
        for(int i=0;i<=5;i++){
            int d=(i-2)*sign,r=(5-i)*3/5;
            if(horizontal)g.fill(x+d,y-r,x+d+1,y+r+1,color);
            else g.fill(x-r,y+d,x+r+1,y+d+1,color);
        }
    }
    void analog(Pt at,int radius,boolean active){
        int x=(int)Math.round(at.x()),y=(int)Math.round(at.y());
        int color=active?TEXT:GOLD;
        for(int dy=-radius;dy<=radius;dy++){
            int dx=(int)Math.round(Math.sqrt(radius*radius-dy*dy));
            g.fill(x-dx,y+dy,x+dx+1,y+dy+1,color);
            if(Math.abs(dy)<radius)g.fill(x-dx+1,y+dy,x+dx,y+dy+1,PAPER);
        }
    }
    void box(Pt pos,double w,double h,String label,int color,boolean active){
        int x=(int)pos.x(),y=(int)pos.y(),dx=(int)Math.max(3,w*scale),dy=(int)Math.max(2,h*scale);
        g.fill(x-dx,y-dy,x+dx,y+dy,active?GOLD:color);
        g.fill(x-dx+1,y-dy+1,x+dx-1,y+dy-1,active?0xff44352a:0xff212c38);
        if(dy>=6&&dx>=14){
            String s=fitText(label,2*dx-4);
            text(pos,s,active?GOLD:TEXT);
        }
    }
    void lead(Pt a,Pt b,int color,boolean active){
        if(a==null||b==null)return;
        boolean shorten=a.dist(b)>240&&!active;
        line(a,b,active?2:1,shorten?0x66536579:color);
        if(shorten)for(var end:List.of(a,b)){
            var other=end==a?b:a;
            var tip=end.mix(other,22/a.dist(b));
            line(end,tip,1,color);
            var tail=tip.mix(end,.25);
            double x=(tip.y()-tail.y())*.55,y=(tail.x()-tip.x())*.55;
            line(tail.add(x,y),tip,1,color);line(tail.add(-x,-y),tip,1,color);
        }
    }
    @Override void paint(){
        if(detail!=null){detail.paint();return;}
        var p=project();
        if(!equipment.isEmpty()){
            var drawing=previewPlot==null?plot:previewPlot;
            for(var path:drawing.rails.values()){
                Pt prev=null;
                for(var vertex:path){
                    var pt=screen(vertex);
                    if(prev!=null){
                        boolean guide=tool==PLACE||dragStart()!=null||cables.isEmpty()||scale<.1;
                        line(prev,pt,guide?2:1,guide?0xff475e76:0xff283342);
                    }
                    prev=pt;
                }
            }
            for(var e:equipment.entrySet()){
                var id=e.getKey();
                var pos=screen(drawing.fixed.getOrDefault(id,e.getValue()));
                var kind=p.objects.get(id).kind();
                int color=selected.equals(id)?GOLD:RAIL;
                if(kind==Kind.TRACK){dot(pos,2,color);continue;}
                if(kind==Kind.SIGNAL){
                    line(pos.add(-2,-5),pos.add(-2,5),1,color);
                    dot(pos.add(2,0),2,color);
                }else if(kind==Kind.POINTS)dot(pos,3,color);
                else if(scale<.5)continue;
                var name=p.name(id).replace("号岔","").replace("号道岔","");
                if(scale>.16||kind==Kind.SIGNAL||kind==Kind.POINTS||id.equals(selected)){
                    var label=pos.add(0,-Math.max(14,scale*drawing.headroom.getOrDefault(id,36)+9));
                    if(previewPlot==null&&scale>=.32){
                        var port=screen(fieldPort(id,e.getValue()));
                        if(port.y()<pos.y())label=port.add(-fontWidth(name)*.5-9,0);
                    }
                    tag(label,name,id.equals(selected)?GOLD:TEXT);
                }
            }
        }
        var level=level();
        var hover=pointing()?socket(mouse()):null;
        var under=pointing()?hit(mouse()):"";
        var near=pointing()&&under.isEmpty()&&hover==null?cable(mouse()):null;
        var over=pointing()&&under.isEmpty()&&hover==null&&near==null&&scale>=.15?digital.at(mouse(),2.5/scale):List.<DigitalLeads.Path>of();
        var trace=new ArrayList<DigitalLeads.Path>();
        for(var path:digital.paths){
            if(over.contains(path)||selectedPairs.contains(path.pair())||path.touches(selected))trace.add(path);
            else paintDigital(path,false);
        }
        var hot=new ArrayList<CircuitLeads.Path>();
        for(var path:level.paths){
            if(path==near||path.matches(wire)||path.touches(hover)||tool==TRACE&&path.cable().involves(selected))
                hot.add(path);
            else paintLead(path,false);
        }
        for(var path:trace)paintDigital(path,true);
        for(var path:hot)paintLead(path,true);
        for(var entry:positions.entrySet()){
            if(equipment.containsKey(entry.getKey()))continue;
            var id=entry.getKey();var pos=screen(entry.getValue());
            if(pos.x()<-55*scale||pos.x()>width+55*scale||pos.y()<-bottom(id)*scale||pos.y()>height+top(id)*scale)continue;
            double h=(top(id)+bottom(id))*.5;
            pos=pos.add(0,(h-top(id))*scale);
            boolean panel=p.panelElements.containsKey(id),active=picking==null?id.equals(selected):under.equals(id);
            if(panel&&scale<.15&&!active)continue;
            String name=p.name(id);
            var inst=p.edits.instances.get(id);
            if(scale<.55&&inst!=null&&fontWidth(name)>106*scale-4){
                name=p.edits.templates.get(inst.template()).id;
                if(fontWidth(name)>106*scale-4)name=p.edits.templates.get(inst.template()).name;
            }
            if(scale<.13&&!panel){
                int dx=Math.max(2,(int)(52*scale)),dy=Math.max(2,(int)(h*scale));
                var board=p.bus.board(id);
                int tint=active?GOLD:board!=null&&board.needsBus()?BLUE:0xff657b95;
                g.fill((int)pos.x()-dx,(int)pos.y()-dy,(int)pos.x()+dx,(int)pos.y()+dy,tint);
                if(dx>=4)g.fill((int)pos.x()-dx+1,(int)pos.y()-dy+1,(int)pos.x()+dx-1,(int)pos.y()+dy-1,PAPER);
                continue;
            }
            box(pos,panel?24:53,h,name,panel?GREEN:BLUE,active);
            if((scale*h<6||scale*(panel?24:53)<14)&&scale>.12){
                var size=(float)Math.min(1,Math.min((scale*(panel?48:106)-3)/Math.max(1,fontWidth(name)),scale*h/5.8));
                if(size>.43f){
                    g.pose().pushPose();
                    g.pose().translate(pos.x(),pos.y(),0);
                    g.pose().scale(size,size,1);
                    text(new Pt(0,0),name,active?GOLD:TEXT);
                    g.pose().popPose();
                }
            }
            if(id.equals(selected)||tool==TRACE&&p.combinations.master(id).equals(selected)&&!selected.isEmpty()){
                var host=positions.get(p.combinations.master(id));
                if(host!=null&&host.dist(entry.getValue())>55)dashed(pos,screen(host),BLUE);
            }
        }
        if(scale>=.32){
            var drawnInputs=new HashSet<String>();
            var drawnOutputs=new HashSet<String>();
            for(var path:digital.paths){
                var pair=path.pair();
                if(digital.visible(pair.from())&&drawnOutputs.add(pair.from()))port(path.start(),true);
                if(digital.visible(pair.to())&&drawnInputs.add(pair.to()))port(path.end(),false);
            }
        }
        for(var e:level.pins.entrySet()){
            var jack=e.getKey();var pin=e.getValue();
            if(scale<.13&&tool!=CONNECT&&!jack.equals(hover))continue;
            var pt=screen(pin.at());
            if(pt.x()<-4||pt.x()>width+4||pt.y()<-5||pt.y()>height+5)continue;
            var active=jack.equals(hover)||jack.equals(pending);
            int color=active?GOLD:tint(pin.band());
            if(jack.single()){
                int x=(int)Math.round(pt.x()),y=(int)Math.round(pt.y());
                analog(pt,scale>=3.5?2:1,active);
                if(scale>=5.5){
                    String label=jack.field();
                    int w=fontWidth(label);
                    text(pt.add((pin.right()?-1:1)*(w*.5+5),0),label,color);
                }
            }else analog(pt,scale<.38?2:scale<.7?3:4,active);
        }
        if(pending!=null)line(screen(level.pins.get(pending).at()),new Pt(mx,my),1,GOLD);
        if(source!=null){
            var id=source.owner();
            var at=positions.get(id);
            var pin=equipment.containsKey(id)?fieldPort(id,at).add(0,4):at.add(0,bottom(id));
            line(screen(pin),new Pt(mx,my),1,GOLD);
            port(pin,true);
        }
        if(picking!=null){
            if(pointing()){
                SignalPicker.ICON.draw(g,mx,my,mx+3,my-16,16,16,0);
                if(!under.isEmpty())tag(new Pt(mx,my-25),p.name(under),GOLD);
            }
            return;
        }
        if(hover!=null&&scale>=.15)tag(new Pt(mx,my-12),jackName(hover),TEXT);
        else if(near!=null&&scale>=.15)tag(new Pt(mx,my-12),cableName(near.selection()),TEXT);
        else if(!over.isEmpty())tag(new Pt(mx,my-12),over.size()==1?pairName(over.getFirst()):
                p.name(over.getFirst().pair().from())+" → "+over.size()+" 处",TEXT);
        else if(pointing()&&tool!=PLACE&&dragStart()==null&&scale<.85&&!under.isEmpty())tag(new Pt(mx,my-12),p.name(under),TEXT);
        if(tool==CHANGES)ui.changes.overlay(this,positions);
        else if(pointing()&&!ui.testing())preview();
    }
    private void port(Pt at,boolean output){
        var pt=screen(at);
        if(pt.x()<-4||pt.y()<-4||pt.x()>width+4||pt.y()>height+4)return;
        if(output)output(pt,false,1);
        else dot(pt,scale<.6?1:2,GREEN);
    }
    private String pairName(DigitalLeads.Path path){
        var pair=path.pair();
        return project().name(pair.from())+" → "+project().name(pair.to())+"  "+path.sources().size();
    }
    private void paintDigital(DigitalLeads.Path path,boolean hot){
        var pts=path.points();
        int color=hot?GOLD:scale<.12?0xff233344:0xff3d5369;
        for(int i=1;i<pts.size();i++){
            var a=screen(pts.get(i-1));var b=screen(pts.get(i));
            if(a.dist(b)<.1)continue;
            if(hot&&path.sources().size()>1)line(a,b,4,0x44ffbe50);
            line(a,b,hot?2:1,color);
        }
    }
    private int tint(int band){
        return switch(band%3){case 0->0xff8ccced;case 1->0xff64ccac;default->0xffbbabeb;};
    }
    private void paintLead(CircuitLeads.Path path,boolean hot){
        int color=hot?GOLD:tint(path.band());
        boolean single=path.a().single()||path.cable().fields().size()==1;
        int w=single?(hot?2:1):Math.clamp((int)Math.round(scale*path.cable().fields().size()*1.35),2,36);
        int fill=single?color:color&0xffffff|(hot?0xaf000000:0x78000000);
        strip(path,0,w*.5,fill);
        if(w>=4){
            strip(path,-w*.5,.5,color);
            strip(path,w*.5,.5,color);
        }
    }
    // Both adjacent quads use the same pair of vertices. Separate rotated
    // rectangles would overlap on one edge and leave a notch on the other.
    private void strip(CircuitLeads.Path path,double offset,double half,int color){
        var pose=g.pose().last().pose();
        var vertices=g.bufferSource().getBuffer(net.minecraft.client.renderer.RenderType.gui());
        Pt prevL=null,prevR=null;
        for(int i=0;i<path.vertices().size();i++){
            var p=screen(path.vertices().get(i));var n=path.normals().get(i);
            var l=p.add(n.x()*(offset-half),n.y()*(offset-half));
            var r=p.add(n.x()*(offset+half),n.y()*(offset+half));
            if(prevL!=null){
                vertices.addVertex(pose,(float)prevL.x(),(float)prevL.y(),0).setColor(color);
                vertices.addVertex(pose,(float)prevR.x(),(float)prevR.y(),0).setColor(color);
                vertices.addVertex(pose,(float)r.x(),(float)r.y(),0).setColor(color);
                vertices.addVertex(pose,(float)l.x(),(float)l.y(),0).setColor(color);
            }
            prevL=l;prevR=r;
        }
    }
    private Anchor snap(Pt at,String moving){
        if(freeScopes.contains(scope))return null;
        var spec=tool==PLACE&&stamp!=null?stamp.main():null;
        var master=spec==null?null:spec.roles.get(spec.master);
        return plot.snap(at,scale,id->master==null||project().combinations.accepts(master,id),moving);
    }
    private void preview(){
        Pt start=dragStart();
        String moving=start==null||tool==PLACE?"":hit(start);
        if(tool!=PLACE&&(tool!=SELECT||!movable.contains(moving)))return;
        var at=moving.isEmpty()?mouse():positions.get(moving).add(mouse().x()-start.x(),mouse().y()-start.y());
        var anchor=snap(mouse(),moving);
        var pos=screen(anchor==null?at:plot.resolve(anchor));
        double dx=Math.max(13,53*scale),dy=Math.max(7,18*scale);
        int color=anchor==null?BLUE:GOLD;
        g.fill((int)(pos.x()-dx),(int)(pos.y()-dy),(int)(pos.x()+dx),(int)(pos.y()+dy),0x663a6382);
        for(int x:List.of(-1,1))for(int y:List.of(-1,1)){
            Pt corner=pos.add(x*dx,y*dy);
            line(corner,corner.add(-x*8,0),2,color);line(corner,corner.add(0,-y*6),2,color);
        }
        if(anchor!=null){
            var target=screen(plot.resolve(new Anchor(anchor.device(),anchor.span(),anchor.t(),0,0)));
            dashed(target,pos,GOLD);dot(target,3,GOLD);
            tag(pos.add(0,-dy-9),project().name(anchor.device()),GOLD);
        }
    }
    private boolean connectDigital(String id){
        if(id.isEmpty())return false;
        var from=source;
        if(from!=null&&id.equals(from.owner())){cancel();ui.refresh();return true;}
        var p=project();
        var keys=from==null?InputCircuit.outputs(p,id):InputCircuit.inputs(p,id);
        if(keys.isEmpty())return false;
        java.util.function.Consumer<String> select=key->{
            var pin=new Page(id,key);
            if(from==null){
                source=pin;
                pickObject(id);
                ui.refresh();
            }else{
                ui.edit(q->InputCircuit.connect(q,from,pin),()->{
                    source=null;
                    selected="";
                    selectedPairs.clear();selectedPairs.add(new DigitalLeads.Pair(from.owner(),id));
                    ui.refresh();
                });
            }
        };
        if(keys.size()==1)select.accept(keys.getFirst());
        else ui.choose(p.name(id)+(from==null?" · 输出":" · 输入"),keys,k->p.portName(id,k),select);
        return true;
    }
    @Override void click(Pt at,boolean twice){
        if(picking!=null){offer(hit(at));return;}
        if(detail!=null){detail.click(at,twice);return;}
        if(tool==CHANGES&&ui.changes.click(this,screen(at)))return;
        if(tool==PLACE){add(at);return;}
        if(tool==CONNECT){
            var next=source==null?socket(at):null;
            if(next!=null){
                if(pending==null)pending=next;
                else if(pending.equals(next))pending=null;
                else{
                    if(pending.single()&&!next.single())next=new Jack(next.socket(),next.circuit(),pending.field());
                    var link=pending.connect(next,project().bus);
                    ui.edit(q->DiagramData.connect(q,link));pending=null;
                }
                ui.refresh();return;
            }
        }
        var id=hit(at);
        if(tool==CONNECT&&pending==null&&connectDigital(id))return;
        var path=id.isEmpty()?cable(at):null;
        var signals=path==null&&id.isEmpty()&&scale>=.15?digital.at(at,2.5/scale):List.<DigitalLeads.Path>of();
        selectedPairs.clear();
        if(!signals.isEmpty()){
            selected="";wire=null;signals.forEach(signal->selectedPairs.add(signal.pair()));
            if(twice&&signals.size()==1&&signals.getFirst().links().size()==1)visit(signals.getFirst().links().getFirst());
            ui.refresh();
        }else if(path!=null){
            selected="";wire=path.selection();
            if(twice&&!path.a().single())expand(wire);
            ui.refresh();
        }else{
            pickObject(id);
            if(twice)enter();
        }
    }
    boolean expand(Cable c){
        var path=leads.bundles.trace(c,"");
        if(path==null)return false;
        expanded=c;unfolded=leads.expand(c);
        var middle=path.focus();
        restore(new Camera(middle.x(),middle.y(),Math.max(2.1,scale)));
        wire=null;
        return true;
    }
    Pt showPatch(Cable patch,boolean selected){
        boolean individual=level()!=leads.bundles&&expanded!=null&&expanded.sameEnds(patch);
        Collection<String> fields=individual?patch.fields():List.of("");
        Pt center=null;
        for(String field:fields){
            var path=level().trace(patch,field);
            if(path==null)continue;
            var vertices=path.vertices();
            for(int i=1;i<vertices.size();i++){
                var a=screen(vertices.get(i-1));var b=screen(vertices.get(i));
                if(selected)line(a,b,2,0x88ffbe50);
                dashed(a,b,GOLD);
            }
            if(center==null)center=screen(path.focus());
        }
        return center;
    }
    @Override void pickObject(String id){
        if(picking!=null){offer(id);return;}
        if(traceAttribute!=null&&!traceAttribute.owner().equals(id)){traceAttribute=null;rebuild();}
        if(detail!=null&&!detail.owner.equals(id))back();
        wire=null;selectedPairs.clear();super.pickObject(id);
    }
    static CircuitBoard.Point position(Pt pt){return new CircuitBoard.Point((int)Math.round(pt.x()),(int)Math.round(pt.y()));}
    @Override boolean dragging(Pt at){if(picking!=null)return false;return tool==PLACE&&detail==null||tool==SELECT&&!ui.testing()&&(detail!=null?detail.draggable(at):movable.contains(hit(at)));}
    @Override void drag(Pt from,Pt to){
        if(detail!=null){detail.drag(from,to);return;}
        if(tool==PLACE){add(to);return;}
        String id=hit(from);
        var pos=positions.get(id).add(to.x()-from.x(),to.y()-from.y());
        var anchor=snap(to,id);
        var point=anchor==null?pos:plot.resolve(anchor);
        ui.edit(q->StationArrangement.persist(q.edits.diagram,id,point,anchor),()->pickObject(id));
    }
    private void add(Pt pt){
        var pack=stamp;
        var anchor=snap(pt,"");
        var point=anchor==null?pt:plot.resolve(anchor);
        var created=new String[1];
        java.util.function.Consumer<String> apply=name->ui.edit(q->{
            String id=pack==null?q.addGroup(Kind.COMBINATION,CircuitBoard.name(name)):q.combinations.create(pack,"");
            if(pack!=null&&anchor!=null&&!pack.main().master.isEmpty())
                q.combinations.rebind(id,pack.main().master,new Link(anchor.device(),true));
            created[0]=id;
            var data=q.edits.diagram;
            data.attach(id,scope);StationArrangement.persist(data,id,point,anchor);data.explicit().add(id);
            q.edits.generatedAreas.put(id,area);
        },()->{pickObject(created[0]);choose(SELECT);});
        if(pack==null)ui.prompt("新组合","",apply);else apply.accept("");
    }
    @Override void delete(){
        if(detail!=null){detail.delete();return;}
        if(!selectedPairs.isEmpty())return;
        if(wire!=null){
            var c=wire;
            ui.edit(q->disconnect(q,c));return;
        }
        var id=selected;
        if(!project().edits.groups.containsKey(id)||!movable.contains(id))return;
        if(cables.stream().anyMatch(c->c.involves(id))||children.containsKey(id))
            throw new IllegalArgumentException("请先移出子组合、断开接线");
        ui.confirm("删除 "+project().name(id)+"？","删除",()->ui.edit(q->DesignOperations.removeGroup(q,id)));
    }
    @Override void palette(WorkbenchList out){
        if(detail!=null){detail.palette(out);return;}
        if(project().objects.containsKey(selected)&&project().objects.get(selected).kind()==Kind.COMBINATION&&tool==SELECT){
            components(out,selected);return;
        }
        if(tool==TRACE&&!selected.isEmpty()){
            for(var r:project().references(selected,null))out.add(r.title(),()->open(r.page().owner(),r.page().member(),""));
            return;
        }
        out.add("＋ 自定义组合",tool==PLACE&&stamp==null,()->{stamp=null;choose(PLACE);});
        var library=ui.disk.library;
        for(var entries:List.of(library.personal(),library.builtin(),library.exchange()))
            for(var pack:entries.values())out.add(pack.main().name,stamp==pack,()->{stamp=pack;choose(PLACE);});
    }
    private void visit(CircuitSignals.Link link){
        var page=link.drawing();
        if(CircuitBoard.isTap(page.member()))open(page.owner(),"",page.member().substring(1));
        else if(project().definition(page)!=null)open(page.owner(),page.member(),"");
    }
    private String field(InterlockingProject.Page page){
        return CircuitBoard.isTap(page.member())?page.member().substring(1):project().portName(page.owner(),page.member());
    }
    @Override void inspect(WorkbenchList out){
        if(detail!=null){detail.inspect(out);return;}
        if(!selectedPairs.isEmpty()){
            for(var path:digital.paths)if(selectedPairs.contains(path.pair())){
                out.heading(pairName(path));
                path.sources().forEach((source,uses)->{
                    if(uses.size()==1){
                        var link=uses.getFirst();
                        out.add(field(source)+" → "+field(link.to()),()->visit(link));
                    }else{
                        out.note(field(source),TEXT);
                        for(var link:uses)out.add("→ "+field(link.to()),()->visit(link));
                    }
                });
            }
            return;
        }
        if(wire!=null){
            var c=wire;
            out.heading(cableName(c));
            out.note(socketName(c.a()),TEXT);out.note(socketName(c.b()),TEXT);
            if(c.fields().size()>1)out.add("展开",()->{expand(c);ui.refresh();});
            out.add(c.fields().size()>1?"断开整束":"断开",this::delete);
            return;
        }
        var p=project();var id=selected;
        if(!p.objects.containsKey(id))return;
        out.heading(p.name(id));
        attributes(out,id);
        var seat=plot.anchor(id);
        var group=seat==null?id:seat.device();
        if(!area.equals(group)&&(seat!=null||equipment.containsKey(id)))
            out.add("此处排列  "+direction(group),()->arrange(group));
        if(movable.contains(id)&&p.edits.diagram.anchors().containsKey(id)){
            var anchor=p.edits.diagram.anchors().get(id);
            out.add("吸附  "+p.name(anchor.device())+"  ×",()->ui.edit(q->StationArrangement.persist(q.edits.diagram,id,plot.positions.get(id),null)));
        }
        if(p.objects.get(id).kind()==Kind.COMBINATION){
            boolean basic=p.edits.diagram.basic().contains(id);
            out.add("6502 基本组合",basic,()->ui.edit(q->{var flags=q.edits.diagram.basic();if(!flags.remove(id))flags.add(id);}));
            if(!basic)out.add(folded.contains(id)?"展开":"收起",()->{if(!folded.remove(id))folded.add(id);rebuild();ui.refresh();});
            if(children.containsKey(id))out.add("进入组合",this::enter);
            var parents=movable.stream().filter(k->!id.equals(k)&&p.objects.get(k).kind()==Kind.COMBINATION).toList();
            out.add("移入组合…",()->ui.choose("上级组合",parents,p::name,to->ui.edit(q->q.edits.diagram.attach(id,to))));
            if(!scope.isEmpty())out.add("移到上一级",()->ui.edit(q->q.edits.diagram.attach(id,q.edits.diagram.groups().getOrDefault(scope,""))));
            var inst=p.edits.instances.get(id);
            if(inst!=null)bindings(out,id,inst);
            out.add("＋ 继电器电路",()->ui.prompt("电路名称","",s->ui.edit(q->{
                CircuitDetailView.board(q,id).add(s,List.of("1"));
                q.edits.diagram.explicit().add(id);
            },()->open(id,"",s))));
        }
        var board=p.bus.board(id);
        if(board!=null)for(String s:board.circuits.keySet())out.add(s,()->open(id,"",s));
        if(p.objects.get(id).kind()!=Kind.COMBINATION)
            for(var m:p.fields(id))if(!m.key().startsWith("#"))out.add(m.name(),()->open(id,m.key(),""));
        if(p.plan.devices.containsKey(id))out.add("定位到站场",()->ui.navigate(Sheet.STATION,area,id));
        if(p.panelElements.containsKey(id))out.add("定位到控制台",()->ui.navigate(Sheet.PANEL,area,id));
    }
    private void bindings(WorkbenchList out,String id,Instance inst){
        var p=project();var template=p.edits.templates.get(inst.template());
        if(template==null)return;
        var pack=CombinationTemplate.collect(template.uuid,p.edits.templates);
        out.note("链接  "+template.name,BLUE);
        out.add("创建独立副本",()->ui.prompt("副本名称",template.name+" 副本",name->ui.edit(q->{
            var copy=pack.duplicate(name);
            q.combinations.install(copy,false);
            q.edits.instances.put(id,new Instance(copy.root(),new LinkedHashMap<>(inst.children())));
        })));
        var row=out.bar();
        out.cell(row,"存入库",false,()->ui.disk.store(pack,false));
        out.cell(row,"导出",false,()->ui.disk.store(pack,true));
        template.roles.forEach((key,r)->{
            var link=inst.children().getOrDefault(key,Link.pending());
            out.add(r.name()+"  "+(link.bound()?p.name(link.target()):"—"),()->{
                var pick=new ArrayList<>(p.combinations.candidates(id,key,false));pick.add("");
                ui.choose(r.name(),pick,k->k.isEmpty()?"断开":p.name(k),k->
                    ui.edit(q->q.combinations.rebind(id,key,k.isEmpty()?Link.pending():new Link(k,true))));
            });
        });
    }
    @Override void share(CompoundTag tag){
        super.share(tag);tag.putString("group",scope);
        if(detail!=null){tag.putString("member",detail.member);tag.putString("circuit",detail.circuit);}
    }
    @Override void accept(CompoundTag tag){
        var group=tag.getString("group");
        var member=tag.getString("member");var circuit=tag.getString("circuit");
        if(!scope.equals(group)){root();scope=group;rebuild();}
        if(detail!=null&&(!detail.member.equals(member)||!detail.circuit.equals(circuit)))back();
        String owner=tag.getString("selected");
        if((!member.isEmpty()||!circuit.isEmpty())&&project().objects.containsKey(owner)&&
                (detail==null||!detail.owner.equals(owner)))open(owner,member,circuit);
        super.accept(tag);
    }
}
