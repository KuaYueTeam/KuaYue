package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DraftTool.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import net.minecraft.network.chat.Component;
import java.util.*;

final class PanelDrawing extends DraftSurface {
    private final Td5Renderer renderer=new Td5Renderer();
    private final Set<String> picked=new LinkedHashSet<>();
    private final List<PanelBrush> brushes=new ArrayList<>();
    private String key="";
    private static final int INITIAL_COLUMNS=24, INITIAL_ROWS=12;
    private Td5Layout board, preview;
    private PanelBounds occupied, previewBounds;
    private PanelBrush brush=PanelBrush.single(Role.BUTTON,Hue.GREEN);
    private boolean lettering;
    private BandStroke stroke;
    private final Map<String,Integer> lit=new HashMap<>();
    private int label=-1;
    private String pressed="";
    private final Map<String,Pt> positions=new LinkedHashMap<>();

    PanelDrawing(InterlockingWorkbench ui){
        super(ui,Sheet.PANEL);
        brushes.add(brush);brushes.add(PanelBrush.single(Role.LAMP,Hue.YELLOW));
        brushes.add(new PanelBrush("复示器",List.of(
            new PanelBrush.Part(0,0,Role.LAMP,Hue.RED,4,-6,false),
            new PanelBrush.Part(.25,0,Role.LAMP,Hue.GREEN,4,0,false))));
        brushes.add(PanelBrush.turnout());
        brushes.add(new PanelBrush("闭塞单元",List.of(
            new PanelBrush.Part(0,0,Role.BUTTON,Hue.GREEN,6,0,false),
            new PanelBrush.Part(.5,0,Role.BUTTON,Hue.RED,6,0,false),
            new PanelBrush.Part(1,0,Role.BUTTON,Hue.WHITE,6,0,false))));
    }
    void selectDesk(String area,String id){
        key=id;
        sheet(area);
        if(width>112&&height>68){frame();fit=false;}
    }
    private PanelLayout layout(){return project().edits.diagram.desks().get(key);}
    private void update(java.util.function.UnaryOperator<PanelLayout> operation){
        String desk=key;
        ui.edit(p->p.edits.diagram.desks().computeIfPresent(desk,(k,d)->operation.apply(d)),()->pickObject(selected));
    }
    private void pickPart(String id){
        super.pickObject(id);
        picked.clear();
        if(board!=null&&board.elements().containsKey(id))picked.add(id);
    }
    private void copySelection(String title){
        var at=positions.get(selected);
        var sample=PanelBrush.sample(board,picked,new XY(at.x()/WIDTH,at.y()/HEIGHT),layout(),title);
        brushes.add(sample);use(sample,false);
    }
    String panelId(){return key;}
    Td5Layout board(){return board;}
    static Td5Layout blank(String area,int w,int h){
        return new Td5Layout(area,w,h,new LinkedHashMap<>(),new ArrayList<>(),new ArrayList<>(),
                new ArrayList<>(),new ArrayList<>(),new ArrayList<>());
    }
    private String title(String id){return project().edits.diagram.panelTitles().getOrDefault(id,"主盘");}
    @Override void rebuild(){
        var panels=project().edits.panels;
        if(!panels.containsKey(key)||!panels.get(key).area().equals(area))key=area;
        board=panels.getOrDefault(key,blank(area,INITIAL_COLUMNS,INITIAL_ROWS));
        occupied=PanelBounds.occupied(board);
        previewBounds=null;
        preview=null;
        picked.retainAll(board.elements().keySet());
        positions.clear();
        board.fixtures().forEach(f->positions.put(f.element(),mm(f.pos())));
        board.strips().forEach(s->{if(!s.path().isEmpty())positions.put(s.element(),mm(s.path().get(s.path().size()/2)));});
        stroke=null; label=-1;
    }
    private Td5Layout write(InterlockingProject p){return p.edits.panels.computeIfAbsent(key,k->board.copy());}
    @Override void frame(){frame(List.of(new Pt(0,0),new Pt(board.columns()*WIDTH,board.rows()*HEIGHT)),2);}
    @Override void focusSelection(){
        if(!positions.containsKey(selected))for(var entry:project().edits.panels.entrySet()){
            if(entry.getValue().elements().containsKey(selected)){
                key=entry.getKey();area=entry.getValue().area();rebuild();pickObject(selected);break;
            }
        }
        var center=positions.get(selected);
        if(center!=null)restore(new Camera(center.x(),center.y(),Math.max(1,scale)));
    }
    @Override void pickObject(String id){
        pickPart(id);
        if(!picked.isEmpty()&&layout()!=null&&!ui.testing()){
            var unit=layout().units().get(layout().owner(id));
            if(unit!=null)picked.addAll(unit.parts());
        }
    }
    @Override void cancel(){super.cancel();stroke=null;lit.clear();pressed="";ui.refresh();}
    private static Pt mm(XY pt){return new Pt(pt.x()*WIDTH,pt.y()*HEIGHT);}
    private XY cell(Pt p){return BandStroke.target(board,new XY(p.x()/WIDTH,p.y()/HEIGHT),isShiftDown());}
    private String at(Pt pt){
        double best=Math.max(5/scale,5);
        String found="";
        for(var f:board.fixtures()){
            double d=mm(f.pos()).dist(pt);
            if(d<=Math.max(best,f.radius())){found=f.element();best=d;}
        }
        if(!found.isBlank())return found;
        for(var s:board.strips())for(int i=1;i<s.path().size();i++){
            double d=distance(pt,mm(s.path().get(i-1)),mm(s.path().get(i)));
            if(d<best){best=d;found=s.element();}
        }
        return found;
    }
    private PanelBounds.Edge edge(Pt at){
        if(at==null||tool!=SELECT||ui.testing())return null;
        return PanelBounds.hit(board,at,scale);
    }
    private static String dimensions(Td5Layout panel){
        return panel.columns()+" × "+panel.rows()+"   ·   "+PanelSurface.width(panel)+" × "+PanelSurface.height(panel)+" 方块";
    }
    private void border(PanelBounds box, PanelBounds.Edge side, Td5Layout panel){
        var a=screen(new Pt(box.left()*WIDTH-16,box.top()*HEIGHT-16));
        var b=screen(new Pt(box.right()*WIDTH+16,box.bottom()*HEIGHT+16));
        var m=a.mix(b,.5);
        int dx=side==null?0:side.x(), dy=side==null?0:side.y();
        if(dx!=0)line(new Pt(dx<0?a.x():b.x(),a.y()),new Pt(dx<0?a.x():b.x(),b.y()),2,GOLD);
        if(dy!=0)line(new Pt(a.x(),dy<0?a.y():b.y()),new Pt(b.x(),dy<0?a.y():b.y()),2,GOLD);
        for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++){
            if(i==0&&j==0)continue;
            var at=new Pt(i<0?a.x():i>0?b.x():m.x(),j<0?a.y():j>0?b.y():m.y());
            dot(at,3,PAPER);
            dot(at,2,dx==i&&dy==j?GOLD:TEXT);
        }
        if(side!=null){
            var caption=dimensions(panel);
            int r=fontWidth(caption)/2+5;
            int minX=width>2*r+34?r+34:r;
            tag(new Pt(Math.clamp(mx,minX,Math.max(minX,width-r)),my<20?my+16:my-14),caption,GOLD);
        }
    }
    @Override void paint(){
        var down=dragStart();
        var side=edge(down);
        var box=PanelBounds.current(board);
        var panel=board;
        if(side!=null){
            box=occupied.drag(board,side,down,mouse());
            if(!box.equals(previewBounds)){
                preview=box.apply(board);
                previewBounds=box;
            }
            panel=preview;
        }else if(down==null&&pointing())side=edge(mouse());
        var start=screen(new Pt(box.left()*WIDTH,box.top()*HEIGHT));
        var snapshot=ui.trial.snapshot();
        var lamps=snapshot!=null?snapshot.lights(project(),board):lit;
        var tip=tool==DRAW&&pointing()?cell(mouse()):null;
        g.pose().pushPose();
        try{
            g.pose().translate(start.x(),start.y(),0);
            g.pose().scale((float)scale,(float)scale,1);
            renderer.gridViewport(-start.x()/scale,-start.y()/scale,(width-start.x())/scale,(height-start.y())/scale);
            renderer.render(g,panel,(float)scale,true,false,false,selected,pressed,snapshot,lamps,null);
            if(stroke!=null)renderer.draft(g,stroke.points(),tip);
        }finally{g.pose().popPose();}
        if(tip!=null){
            Pt center=screen(mm(tip));
            if(brush!=null)for(var part:brush.parts()){
                if(part.role()==Role.BAND){
                    for(var path:part.strips()){
                        Pt prev=null;
                        for(var pt:path){
                            var now=screen(mm(PanelBrush.shift(pt,tip.x(),tip.y())));
                            if(prev!=null)line(prev,now,2,TEXT);
                            prev=now;
                        }
                    }
                    continue;
                }
                var loc=screen(mm(PanelBrush.shift(tip,part.x(),part.y())));
                int r=(int)Math.ceil(scale*part.radius());
                dot(loc,r+1,0xa0000000);
                dot(loc,r,switch(part.hue()){case RED->RED;case GREEN->GREEN;case WHITE->TEXT;case YELLOW->GOLD;});
            }else if(lettering)line(center.add(-15,0),center.add(15,0),1,BLUE);
            else dot(center,3,BLUE);
        }
        if(picked.size()>1){
            for(var id:picked)if(positions.containsKey(id)){
                var at=screen(positions.get(id));
                for(int x:List.of(-1,1))for(int y:List.of(-1,1)){
                    var corner=at.add(x*8*scale,y*8*scale);
                    line(corner,corner.add(-x*4,0),1,BLUE);line(corner,corner.add(0,-y*4),1,BLUE);
                }
            }
        }
        if(tool==ASSOCIATE){
            var el=board.elements().get(selected);
            if(el!=null&&positions.containsKey(selected))tag(screen(positions.get(selected)).add(0,-18),
                    project().objects.containsKey(el.source())?project().name(el.source()):el.name(),GOLD);
        }
        if(tool==SELECT&&!ui.testing())border(box,side,panel);
        if(tool==CHANGES)ui.changes.overlay(this,positions);
    }
    @Override boolean dragging(Pt p){return !ui.testing()&&tool==SELECT&&(edge(p)!=null||isShiftDown()||!at(p).isEmpty());}
    @Override void drag(Pt start,Pt end){
        var side=edge(start);
        if(side!=null){
            var box=occupied.drag(board,side,start,end);
            if(box.equals(PanelBounds.current(board)))return;
            String id=key;
            ui.edit(p->box.commit(p,id,board),()->{
                if(id.equals(key)){
                    cx-=box.left()*WIDTH;
                    cy-=box.top()*HEIGHT;
                }
            });
            return;
        }
        String item=at(start);
        if(item.isEmpty()){
            picked.clear();
            positions.forEach((id,v)->{
                if((v.x()-start.x())*(v.x()-end.x())<=0&&(v.y()-start.y())*(v.y()-end.y())<=0)picked.add(id);
            });
            super.pickObject(picked.isEmpty()?"":picked.iterator().next());return;
        }
        if(!picked.contains(item))pickObject(item);
        var ids=Set.copyOf(picked);
        double x=Math.round((end.x()-start.x())*4/WIDTH)/4d;
        double y=Math.round((end.y()-start.y())*4/HEIGHT)/4d;
        ui.edit(p->PanelBrush.move(p,key,ids,x,y));
    }
    @Override Runnable press(Pt pos){
        if(!ui.testing()||board==null)return null;
        String id=at(pos);
        var el=board.elements().get(id);
        if(el==null||el.role()!=Role.BUTTON||el.maintained())return null;
        pickObject(id);
        ui.trial.press(id,true);
        return ()->ui.trial.press(id,false);
    }
    @Override void click(Pt pos,boolean twice){
        if(tool==CHANGES&&ui.changes.click(this,screen(pos)))return;
        String id=at(pos);
        var el=board.elements().get(id);
        label=-1;
        if(id.isEmpty())for(int i=0;i<board.labels().size();i++)if(mm(board.labels().get(i).pos()).dist(pos)<10){label=i;break;}
        if(ui.testing()){
            pickObject(id);
            if(el!=null&&el.role()==Role.BUTTON&&el.maintained())ui.trial.input(t->t.toggleButton(id));
            return;
        }
        if(tool==DRAW){
            XY pt=cell(pos);
            if(pt==null)return;
            if(lettering){ui.prompt("文字","",s->ui.edit(p->write(p).labels().add(new Label(s,pt,9))));return;}
            if(brush==null){
                if(stroke==null)stroke=new BandStroke(board,"");
                stroke.append(pt);
                if(twice)enter();
                else ui.refresh();
            } else {
                var ids=new LinkedHashSet<String>();
                ui.edit(p->{write(p);ids.addAll(brush.stamp(p,key,pt));},()->{
                    pickObject(ids.iterator().next());picked.addAll(ids);
                });
            }
            return;
        }
        if(tool==SAMPLE&&el!=null){
            if(!picked.contains(id))pickObject(id);
            copySelection("采样");return;
        }
        if(tool==TEST_LAMP){
            if(el!=null)lit.compute(id,(k,v)->{if(v==null)return 1;if(v==1)return 2;if(v==2&&el.role()==Role.BAND)return 3;return null;});
            return;
        }
        if(isShiftDown()&&tool==SELECT&&!id.isEmpty()){
            if(!picked.add(id))picked.remove(id);
            super.pickObject(picked.isEmpty()?"":picked.iterator().next());
        } else if(twice&&tool==SELECT)pickPart(id);
        else pickObject(id);
        if(tool==ERASE)delete();
        if(tool==ASSOCIATE&&el!=null)ui.navigate(Sheet.CIRCUIT,area,id);
    }
    @Override void enter(){
        if(stroke==null||stroke.points().size()<2)return;
        var line=stroke;
        String[] id={""};
        ui.edit(p->id[0]=line.apply(write(p)),()->pickObject(id[0]));
    }
    boolean undoStroke(boolean forward){if(stroke==null)return false;stroke.step(forward);return true;}
    @Override void delete(){
        if(label>=0){
            int index=label;
            ui.edit(p->{
                write(p).labels().remove(index);
                p.edits.diagram.desks().computeIfPresent(key,(k,d)->d.withoutLabel(index));
            });return;
        }
        var keys=Set.copyOf(picked);
        if(!keys.isEmpty())ui.edit(p->PanelBrush.erase(p,key,keys),()->pickObject(""));
    }
    private void use(PanelBrush b,boolean text){brush=b;lettering=text;choose(DRAW);}
    private Td5Layout newSize(String sheet,String columns,String rows){
        int w,h;
        try {
            w=Integer.parseInt(columns.strip());
            h=Integer.parseInt(rows.strip());
        } catch(NumberFormatException invalid){return null;}
        if(w<1||h<1||w>PanelBounds.MAX_SIDE||h>PanelBounds.MAX_SIDE)return null;
        return blank(sheet,w,h);
    }
    private void newBoard(){
        ui.writable();
        var d=new SelectorDialog("新建控制台");
        d.overlay.layout(l->l.width(228));
        var name=new TextField().setText("人解盘",false);
        var columns=new TextField().setText(Integer.toString(INITIAL_COLUMNS),false);
        var rows=new TextField().setText(Integer.toString(INITIAL_ROWS),false);
        var size=label("",RAIL);
        var sheet=area;
        var create=ui.button("新建",()->{
            var panel=newSize(sheet,columns.getValue(),rows.getValue());
            if(panel==null)return;
            var caption=CircuitBoard.name(name.getValue());
            String id=project().edits.panels.containsKey(sheet)?CircuitBoard.key():sheet;
            ui.edit(p->{
                p.edits.diagram.panelTitles().put(id,caption);
                p.edits.panels.put(id,panel);
            },()->selectDesk(sheet,id));
            d.close();
        });
        Runnable update=()->{
            var panel=newSize(sheet,columns.getValue(),rows.getValue());
            size.setText(Component.literal(panel==null?"行列范围  1–"+PanelBounds.MAX_SIDE:
                    "控制盘方块   "+PanelSurface.width(panel)+" × "+PanelSurface.height(panel))
                    .withColor(panel==null?RED:RAIL));
            create.setActive(panel!=null&&!name.getValue().isBlank());
        };
        for(var input:List.of(name,columns,rows)){
            input.layout(l->l.flex(1).minWidth(0).height(17));
            input.setTextResponder(t->update.run());
        }
        d.addContent(row().layout(l->l.width(208)).addChildren(label("名称",TEXT).layout(l->l.width(35)),name));
        d.addContent(row().layout(l->l.width(208)).addChildren(label("列数",TEXT).layout(l->l.width(35)),
                columns,label("行数",TEXT).layout(l->l.width(35)),rows));
        d.addContent(size.layout(l->l.width(208)));
        d.addButton(create);
        d.addButton(ui.button("取消",d::close));
        update.run();
        d.show(ui);
    }
    @Override void options(UIElement bar){
        ui.option(bar,title(key)+" ▾",false,()->ui.choose("控制台",project().edits.panels.entrySet().stream()
                .filter(e->area.equals(e.getValue().area())).map(Map.Entry::getKey).toList(),this::title,
                id->selectDesk(area,id)));
        ui.option(bar,"＋",false,this::newBoard);
        if(tool==DRAW&&brush!=null&&brush.parts().size()==1&&brush.parts().getFirst().role()!=Role.BAND){
            var f=brush.parts().getFirst();
            for(var color:Hue.values())ui.option(bar,switch(color){case WHITE->"白";case RED->"红";case YELLOW->"黄";case GREEN->"绿";},
                    color==f.hue(),()->use(new PanelBrush(brush.title(),List.of(
                            new PanelBrush.Part(0,0,f.role(),color,f.radius(),f.post(),f.maintained()))),false));
        }
        if(stroke!=null)ui.option(bar,"完成光带",false,this::enter);
        if(tool==TEST_LAMP)ui.option(bar,"全盘试灯",false,()->board.elements().keySet().forEach(id->lit.put(id,1)));
    }
    @Override void palette(WorkbenchList out){
        UIElement row=out.bar();
        out.cell(row,"光带",tool==DRAW&&brush==null&&!lettering,()->use(null,false));
        out.cell(row,"文字",tool==DRAW&&lettering,()->use(null,true));
        int index=2;
        for(var b:brushes){
            if(index++%5==0)row=out.bar();
            out.cell(row,b.title(),tool==DRAW&&brush==b,()->use(b,false));
        }
    }
    @Override void share(net.minecraft.nbt.CompoundTag state){
        super.share(state);
        state.putString("desk",key);
        state.putString("parts",String.join(",",picked));
    }
    @Override void accept(net.minecraft.nbt.CompoundTag state){
        String desk=state.getString("desk");
        if(!desk.equals(key))selectDesk(state.getString("area"),desk);
        super.accept(state);
        picked.clear();
        for(var part:state.getString("parts").split(","))if(board.elements().containsKey(part))picked.add(part);
    }
    @Override void inspect(WorkbenchList out){
        String id=selected;
        Element el=board.elements().get(id);
        if(label>=0&&label<board.labels().size()){
            var old=board.labels().get(label);
            int index=label;
            out.add(old.text(),()->ui.prompt("文字",old.text(),s->ui.edit(p->
                    write(p).labels().set(index,new Label(s,old.pos(),old.size())))));
            out.add("移除文字",this::delete);
        }
        if(el==null)return;
        String owner=layout().owner(id);
        var unit=layout().units().get(owner);
        if(unit!=null&&unit.grouped()&&picked.size()==unit.parts().size()&&picked.containsAll(unit.parts())){
            out.heading(unit.title());
            for(String part:unit.parts())out.add(project().name(part),()->pickPart(part));
            out.add("组合名称",()->ui.prompt("组合名称",unit.title(),name->update(d->d.rename(owner,name))));
            out.add("创建独立副本",()->copySelection(unit.title()));
            out.add("定位到电路",()->ui.navigate(Sheet.CIRCUIT,area,owner));
            out.add("解散组合",()->update(d->d.dissolve(owner)));
            out.add("擦除",this::delete);
            return;
        }
        if(picked.size()>1){
            var ids=List.copyOf(picked);
            out.add("组合所选元件",()->ui.prompt("组合名称","操纵单元",name->update(d->d.group(ids,name))));
            out.add("创建独立副本",()->copySelection("副本"));
        }
        if(unit!=null&&unit.grouped())out.add("‹ "+unit.title(),()->pickObject(id));
        out.heading(el.name());
        out.add("名称",()->ui.prompt("名称",el.name(),s->ui.edit(p->write(p).elements().put(id,
                new Element(s,el.role(),el.source(),el.maintained())))));
        if(el.role()==Role.BUTTON)out.add("自保持",el.maintained(),()->ui.edit(p->write(p).elements().put(id,
                new Element(el.name(),el.role(),el.source(),!el.maintained()))));
        if(el.role()!=Role.BAND){
            var row=out.bar();
            for(var color:Hue.values())out.cell(row,switch(color){case WHITE->"白";case RED->"红";case YELLOW->"黄";case GREEN->"绿";},
                    board.fixtures().stream().anyMatch(f->f.element().equals(id)&&f.color()==color),
                    ()->ui.edit(p->write(p).fixtures().replaceAll(f->!f.element().equals(id)?f:
                            new Fixture(id,f.pos(),color,f.radius(),f.post()))));
        }
        if(project().objects.containsKey(el.source()))out.add(project().name(el.source()),()->ui.navigate(Sheet.STATION,area,el.source()));
        out.add("定位到电路",()->ui.navigate(Sheet.CIRCUIT,area,id));
        out.add("擦除",this::delete);
    }
}
