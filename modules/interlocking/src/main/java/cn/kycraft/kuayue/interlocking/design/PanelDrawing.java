package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DraftTool.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.*;

final class PanelDrawing extends DraftSurface {
    private final Td5Renderer renderer=new Td5Renderer();
    private final Set<String> picked=new LinkedHashSet<>();
    private final List<PanelBrush> brushes=new ArrayList<>();
    private String key="";
    private Td5Layout board;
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
        brushes.add(new PanelBrush("道岔单元",List.of(
            new PanelBrush.Part(0,0,Role.BUTTON,Hue.WHITE,6,0,false),
            new PanelBrush.Part(-.25,-.5,Role.LAMP,Hue.GREEN,4,0,false),
            new PanelBrush.Part(.25,-.5,Role.LAMP,Hue.YELLOW,4,0,false))));
        brushes.add(new PanelBrush("闭塞单元",List.of(
            new PanelBrush.Part(0,0,Role.BUTTON,Hue.GREEN,6,0,false),
            new PanelBrush.Part(.5,0,Role.BUTTON,Hue.RED,6,0,false),
            new PanelBrush.Part(1,0,Role.BUTTON,Hue.WHITE,6,0,false))));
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
        board=panels.getOrDefault(key,blank(area,24,12));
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
                key=entry.getKey();area=entry.getValue().area();rebuild();break;
            }
        }
        var center=positions.get(selected);
        if(center!=null)restore(new Camera(center.x(),center.y(),Math.max(1,scale)));
    }
    @Override void pickObject(String id){super.pickObject(id);picked.clear();if(board!=null&&board.elements().containsKey(id))picked.add(id);}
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
    @Override void paint(){
        var start=screen(new Pt(0,0));
        var snapshot=ui.trial.snapshot();
        var lamps=snapshot!=null?snapshot.lights(project(),board):lit;
        var tip=tool==DRAW&&pointing()?cell(mouse()):null;
        g.pose().pushPose();
        try{
            g.pose().translate(start.x(),start.y(),0);
            g.pose().scale((float)scale,(float)scale,1);
            renderer.render(g,board,(float)scale,true,false,false,selected,pressed,snapshot,lamps,null);
            if(stroke!=null)renderer.draft(g,stroke.points(),tip);
        }finally{g.pose().popPose();}
        if(tip!=null){
            Pt center=screen(mm(tip));
            if(brush!=null)for(var part:brush.parts()){
                var loc=screen(mm(PanelBrush.shift(tip,part.x(),part.y())));
                int r=(int)Math.ceil(scale*part.radius());
                dot(loc,r+1,0xa0000000);
                dot(loc,r,switch(part.hue()){case RED->RED;case GREEN->GREEN;case WHITE->TEXT;case YELLOW->GOLD;});
            }else if(lettering)line(center.add(-15,0),center.add(15,0),1,BLUE);
            else dot(center,3,BLUE);
        }
        if(picked.size()>1)for(var id:picked)if(positions.containsKey(id))dot(screen(positions.get(id)).add(0,-10),2,BLUE);
        if(tool==ASSOCIATE){
            var el=board.elements().get(selected);
            if(el!=null&&positions.containsKey(selected))tag(screen(positions.get(selected)).add(0,-18),
                    project().objects.containsKey(el.source())?project().name(el.source()):el.name(),GOLD);
        }
        if(tool==CHANGES)ui.changes.overlay(this,positions);
    }
    @Override boolean dragging(Pt p){return !ui.testing()&&tool==SELECT&&(isShiftDown()||!at(p).isEmpty());}
    @Override void drag(Pt start,Pt end){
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
        ui.edit(p->PanelBrush.move(write(p),ids,x,y));
    }
    @Override void click(Pt pos,boolean twice){
        if(tool==CHANGES&&ui.changes.click(this,screen(pos)))return;
        String id=at(pos);
        var el=board.elements().get(id);
        label=-1;
        if(id.isEmpty())for(int i=0;i<board.labels().size();i++)if(mm(board.labels().get(i).pos()).dist(pos)<10){label=i;break;}
        if(ui.testing()){
            pickObject(id);
            if(el!=null&&el.role()==Role.BUTTON){ui.trial.press(id,true);ui.trial.press(id,false);}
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
                ui.edit(p->ids.addAll(brush.stamp(write(p),pt)),()->{
                    pickObject(ids.iterator().next());picked.addAll(ids);
                });
            }
            return;
        }
        if(tool==SAMPLE&&el!=null){
            if(el.role()==Role.BAND){use(null,false);return;}
            var f=board.fixtures().stream().filter(it->it.element().equals(id)).findFirst().orElseThrow();
            var sample=PanelBrush.sample(board,picked.contains(id)?picked:Set.of(id),f.pos());
            brushes.add(sample);use(sample,false);return;
        }
        if(tool==TEST_LAMP){
            if(el!=null)lit.compute(id,(k,v)->{if(v==null)return 1;if(v==1)return 2;if(v==2&&el.role()==Role.BAND)return 3;return null;});
            return;
        }
        if(isShiftDown()&&tool==SELECT&&!id.isEmpty()){
            if(!picked.add(id))picked.remove(id);
            super.pickObject(picked.isEmpty()?"":picked.iterator().next());
        } else pickObject(id);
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
        if(label>=0){int index=label;ui.edit(p->write(p).labels().remove(index));return;}
        var keys=Set.copyOf(picked);
        if(!keys.isEmpty())ui.edit(p->PanelBrush.erase(write(p),keys),()->pickObject(""));
    }
    private void use(PanelBrush b,boolean text){brush=b;lettering=text;choose(DRAW);}
    private void newBoard(){
        ui.prompt("控制台名称","人解盘",name->{
            String id=project().edits.panels.containsKey(area)?CircuitBoard.key():area;
            ui.edit(p->{
                p.edits.diagram.panelTitles().put(id,CircuitBoard.name(name));
                p.edits.panels.put(id,blank(area,24,12));
            },()->{key=id;sheet(area);});
        });
    }
    @Override void options(UIElement bar){
        ui.option(bar,title(key)+" ▾",false,()->ui.choose("控制台",project().edits.panels.entrySet().stream()
                .filter(e->area.equals(e.getValue().area())).map(Map.Entry::getKey).toList(),this::title,
                id->{key=id;sheet(area);}));
        ui.option(bar,"＋",false,this::newBoard);
        if(tool==DRAW&&brush!=null&&brush.parts().size()==1){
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
        out.add("电路节点",()->ui.navigate(Sheet.CIRCUIT,area,id));
        out.add("擦除",this::delete);
    }
}
