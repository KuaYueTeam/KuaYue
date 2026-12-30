package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import static cn.kycraft.kuayue.interlocking.design.DesignProposal.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Analysis only publishes a preview. A fresh analysis follows an accepted edit. */
final class WorkbenchChangesView {
    private final InterlockingWorkbench ui;
    private DraftSurface target;
    private String area, desk;
    private DesignProposal proposal;
    private InterlockingProject reviewed;
    private Step selected;
    private InsertionPreview insertion;
    private String diagnostic="";
    private final Map<Step,Pt> hits=new LinkedHashMap<>();
    private final Map<Step,Double> radii=new HashMap<>();
    private long epoch;
    WorkbenchChangesView(InterlockingWorkbench ui){this.ui=ui;}
    void clear(){epoch++;proposal=null;reviewed=null;target=null;selected=null;insertion=null;hits.clear();radii.clear();diagnostic="";}
    void analyze(DraftSurface surface){
        clear();
        target=surface;
        long request=epoch;
        var project=ui.project();
        var standards=List.copyOf(ui.disk.library.builtin().values());
        String area=this.area=surface.area;
        desk=surface instanceof PanelDrawing panel?panel.panelId():null;
        if(desk!=null&&!area.equals(desk)){
            diagnostic="自动绘制仅适用于主盘，请切回主盘核对";
            ui.refresh();
            return;
        }
        var input=project.edits.copy();
        var sheets=project.available.stream().map(s->s.copy()).toList();
        CompletableFuture.supplyAsync(()->{
            var snapshot=new InterlockingProject(sheets,input);
            var plan=new DesignProposal(snapshot);
            if(surface.sheet==DraftTool.Sheet.PANEL)plan.panel(area,standards);else plan.circuits(standards);
            return plan;
        }).whenComplete((plan,error)->net.minecraft.client.Minecraft.getInstance().execute(()->{
            if(request!=epoch||project!=ui.project()||!matches(surface))return;
            if(error!=null){
                var reason=error.getCause()==null?error:error.getCause();
                diagnostic=Objects.toString(reason.getMessage(),reason.getClass().getSimpleName());
                ui.report(diagnostic);
            }else {
                proposal=plan;reviewed=project;
                if(surface instanceof CircuitDrawing drawing) drawing.previewChanges(plan.drawings.get(area));
            }
            ui.refresh();
        }));
    }
    private boolean matches(DraftSurface surface){
        return surface==target&&surface.tool==DraftTool.CHANGES&&area.equals(surface.area)
                &&(!(surface instanceof PanelDrawing panel)||Objects.equals(desk,panel.panelId()));
    }
    void present(DraftSurface surface,WorkbenchList out,WorkbenchList details){
        if(!matches(surface)){analyze(surface);ui.refresh();return;}
        if(proposal==null){out.note(diagnostic.isEmpty()?"正在核对…":diagnostic,diagnostic.isEmpty()?RAIL:RED);return;}
        if(proposal.steps.isEmpty()){out.note("未发现待处理变更",GREEN);return;}
        var removals=proposal.steps.stream().filter(s->s.type()==Change.REMOVE&&s.operation()!=null).toList();
        if(!removals.isEmpty())details.add("拆除可移除项  "+removals.size(),()->ui.confirm(
                "拆除列表中标为 − 的 "+removals.size()+" 项？","拆除",()->apply(removals)));
        var batch=proposal.steps.stream().filter(s->s.operation()!=null&&s.type()!=Change.REMOVE).toList();
        if(!batch.isEmpty())details.add("预览可采用项  "+batch.size(),()->ui.confirm(
                "采用已列出的 "+batch.size()+" 项变更？","采用",()->apply(batch)));
        if(selected!=null){
            var step=selected;
            details.note(step.text(),step.operation()==null?RED:GOLD);
            if(step.operation()!=null)details.add("采用此项",()->apply(List.of(step)));
            else if(insertion!=null){
                var plan=proposal;
                insertion.details(details,choice->{
                    verify(plan);
                    ui.disk.edit(plan.insert(plan.source,step,choice),null);
                });
            }
            else if(proposal.blockers.containsKey(step)){
                var page=proposal.blockers.get(step);
                details.add("查看引用接线",()->{
                    var ownerArea=ui.project().edits.generatedAreas.getOrDefault(page.owner(),area);
                    ui.navigate(DraftTool.Sheet.CIRCUIT,ownerArea,page.owner());
                    if(!page.member().isEmpty()&&ui.active instanceof CircuitDrawing d)d.follow(page.owner(),page.member());
                });
            }
            else details.add("手工处理",()->surface.choose(DraftTool.SELECT));
        }
        for(var s:proposal.steps)out.add(switch(s.type()){
            case ADD -> "＋ ";case REMOVE -> "－ ";case CONNECT -> "↔ ";case DECIDE -> "◇ ";
        }+s.text(),selected==s,()->pick(s));
    }
    private void verify(DesignProposal plan){
        ui.writable();
        if(plan!=proposal||reviewed!=ui.project()||!matches(ui.active))
            throw new IllegalStateException("图纸已改变，请重新核对");
    }
    private void apply(List<Step> steps){
        var plan=proposal;
        if(plan==null||steps.isEmpty())return;
        verify(plan);
        var next=plan.apply(plan.source,steps);
        ui.disk.edit(next,null);
    }
    private void pick(Step step){
        selected=step;
        insertion=null;
        if(proposal.choices.containsKey(step)){
            target.pickObject(step.target());
            insertion=new InsertionPreview(proposal,step,target);
            ui.refresh();
            return;
        }
        if(step.patch()!=null&&target instanceof CircuitDrawing d&&d.expand(step.patch())){
            d.pickObject("");
            return;
        }
        target.pickObject(step.target());
        var map=proposal.drawings.get(target.area);
        var pos=map==null?null:map.positions.get(step.target());
        if(pos==null)target.focusSelection();
        else target.restore(new DraftSurface.Camera(pos.x(),pos.y(),Math.max(.9,target.scale)));
    }
    boolean click(DraftSurface s,Pt at){
        if(matches(s)&&insertion!=null)return insertion.click(at);
        if(matches(s))for(var e:hits.entrySet())if(e.getValue().dist(at)<=radii.get(e.getKey())){
            var step=e.getKey();
            if(step==selected&&step.operation()!=null)apply(List.of(step));else pick(step);
            return true;
        }
        return false;
    }
    void overlay(DraftSurface s,Map<String,Pt> positions){
        if(!matches(s)||proposal==null)return;
        hits.clear();radii.clear();
        if(insertion!=null){insertion.draw();return;}
        var used=new HashSet<String>();
        var map=proposal.drawings.get(s.area);
        var steps=new ArrayList<>(proposal.steps);
        if(selected!=null){steps.remove(selected);steps.addFirst(selected);}
        for(var step:steps){
            if(step.patch()!=null&&s instanceof CircuitDrawing d){
                var point=d.showPatch(step.patch(),selected==step,step.type()==Change.REMOVE);
                if(point!=null){
                    hits.put(step,point);
                    double radius=Math.clamp(s.scale*.9,1,5);
                    radii.put(step,radius);
                    if(s.pointing()&&point.dist(new Pt(s.mx,s.my))<=radius)s.tag(point.add(0,15),step.text(),GOLD);
                }
                continue;
            }
            String id=step.target();
            if(!used.add(id))continue;
            var at=positions.get(id);
            if(at==null&&s instanceof CircuitDrawing d)at=d.panelPosition(id);
            if(at==null&&map!=null&&step.type()==Change.ADD)at=map.positions.get(id);
            if(at!=null&&map!=null&&s.scale<.2&&step!=selected&&step.type()==Change.CONNECT)continue;
            if(at==null){
                if(!id.equals(s.area)||s.sheet!=DraftTool.Sheet.PANEL)continue;
                at=new Pt(s.cx,s.cy);
            }
            var pt=s.screen(at).add(0,step.type()!=Change.ADD&&s instanceof CircuitDrawing?-20:0);
            if(pt.x()<0||pt.y()<0||pt.x()>s.width||pt.y()>s.height)continue;
            int r=step==selected?12:(int)Math.clamp(s.scale*23,4,12);
            if(step!=selected&&hits.values().stream().anyMatch(q->q.dist(pt)<r*2))continue;
            hits.put(step,pt);radii.put(step,r+1.);
            boolean hover=s.pointing()&&pt.dist(new Pt(s.mx,s.my))<=r+1;
            int c=switch(step.type()){case ADD->0xc060e19c;case REMOVE,DECIDE->RED;case CONNECT->GOLD;};
            if(step==selected||hover)s.dot(pt,r+1,0x77ffbb44);
            var corners=List.of(pt.add(-r,-r),pt.add(r,-r),pt.add(r,r),pt.add(-r,r));
            for(int i=0;i<4;i++)s.dashed(corners.get(i),corners.get((i+1)%4),c);
            int size=Math.max(2,r-3);
            int thick=r>6?3:1;
            if(step.type()==Change.DECIDE){
                var points=List.of(pt.add(-size,0),pt.add(0,-size),pt.add(size,0),pt.add(0,size));
                for(int i=0;i<4;i++)s.line(points.get(i),points.get((i+1)%4),thick,c);
            }
            if(step.type()==Change.REMOVE||step.type()==Change.ADD)s.line(pt.add(-size,0),pt.add(size,0),thick,c);
            if(step.type()==Change.ADD)s.line(pt.add(0,-size),pt.add(0,size),thick,c);
            if(hover)s.tag(pt.add(0,17),step.text(),c);
        }
    }
}
