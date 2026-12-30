package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.*;
import java.util.function.Consumer;

/** No live writes. A private program advances one beat at a time, inputs are applied between beats. */
final class WorkbenchTrial {
    private final InterlockingWorkbench ui;
    private final DesignTrialWorker worker=new DesignTrialWorker();
    private final Deque<Consumer<DesignTrial>> pending=new ArrayDeque<>();
    private final ArrayDeque<String> events=new ArrayDeque<>();
    private DesignTrial trial;
    private boolean running,once;
    boolean on;
    WorkbenchTrial(InterlockingWorkbench ui){this.ui=ui;}
    void stop(){
        running=false; once=false;on=false;
        pending.clear();trial=null;events.clear();
        ui.refresh();
    }
    private void start(){
        ui.writable();
        ui.surfaces().forEach(s->s.choose(DraftTool.SELECT));
        trial=new DesignTrial(ui.project());
        trial.prepareAxles();
        on=true;
        once=true;
        ui.refresh();
    }
    void controls(UIElement row){
        if(on){
            ui.option(row,running?"暂停":"连续",running,()->{running=!running;ui.refresh();});
            ui.option(row,"单步",false,()->{running=false;once=true;ui.refresh();});
            ui.option(row,"复位",false,()->{stop();start();});
        }
        ui.option(row,on?"结束试验":"试验",on,()->{if(on)stop();else start();});
    }
    DesignTrial.Snapshot snapshot(){return on?trial.snapshot():null;}
    LogicGraph.Value read(String id,String port){return on?trial.snapshot().get(id,port):UNKNOWN;}
    void input(Consumer<DesignTrial> change){if(on){pending.add(change);once=true;}}
    void press(String id,boolean down){input(t->t.button(id,down));}
    private void record(String message){
        if(events.size()>=120)events.removeLast();
        events.addFirst(trial.snapshot().step()+"   "+message);
    }
    void tick(){
        var result=worker.poll();
        if(!on)return;
        if(result!=null&&result.belongsTo(trial,ui.project())){
            if(result.error()!=null){running=false;ui.report(result.error().getMessage());return;}
            var step=result.step();
            if(step!=null){
                step.actions().forEach(this::record);
                step.conflicts().forEach(this::record);
                step.changedRequests().forEach(this::record);
            }
            if(!running||result.snapshot().step()%5==0)ui.refresh();
        }
        if(worker.occupied()||!running&&!once)return;
        ui.attempt(()->{
            if(!pending.isEmpty())pending.remove().accept(trial);
            once=!pending.isEmpty();
            worker.submit(trial,ui.project(),ui.disk.session.revision(),"",null);
        });
    }
    void log(WorkbenchList out){
        out.heading("第 "+trial.snapshot().step()+" 拍");
        for(String s:events)out.note(s,TEXT);
    }
    void inspect(WorkbenchList out,String id){
        var p=ui.project();
        var d=p.objects.get(id);
        if(d==null)return;
        out.heading(p.name(id));
        if(d.kind()==Kind.TRACK){
            var row=out.bar();
            out.cell(row,"占用",read(id,"占用")==ON,()->input(t->t.occupation(id,ON)));
            out.cell(row,"空闲",read(id,"空闲")==ON,()->input(t->t.occupation(id,OFF)));
            out.cell(row,"异常",read(id,"异常")==ON,()->input(t->t.occupation(id,UNKNOWN)));
        }
        if(d.kind()==Kind.POINTS){
            for(var pos:DesignTrial.Position.values()){
                String text=switch(pos){case NORMAL->"定位";case REVERSE->"反位";case MOVING->"转换中";case LOST->"失表";};
                out.add(text,()->input(t->t.position(id,pos)));
            }
            out.add("锁闭",()->input(t->t.lock(id,ON)));
            out.add("解锁",()->input(t->t.lock(id,OFF)));
        }
        if(d.kind()==Kind.SIGNAL){
            out.add("灭灯",()->input(t->t.signal(p,id,List.of())));
            for(var lamp:p.lamps(id))out.add(lamp,()->input(t->t.signal(p,id,List.of(lamp))));
        }
        var end=p.station.ends.get(id);
        if(end!=null&&end.terminalId()!=null){
            for(var other:p.station.ends.values())if(other.terminalId()!=null&&!other.terminalId().equals(end.terminalId()))
                out.add("试接 "+p.describe(other.gate()),()->input(t->t.connectTrial(end.terminalId(),other.terminalId())));
            out.add("断开试验外线",()->input(t->t.connectTrial(end.terminalId(),null)));
        }
        for(var pin:p.inputs(id)){
            var v=read(id,pin);
            out.add(pin+"   "+v.label,v==ON,()->input(t->t.set(id,pin,v==ON?OFF:ON)));
        }
        out.add("恢复现场模拟",()->input(t->t.restoreDevice(p,id)));
        for(var field:p.fields(id)){
            var page=new InterlockingProject.Page(id,field.key());
            var v=snapshot().current(p,page);
            long ticks=snapshot().remainingTicks(page);
            out.note(field.name()+"    "+v.label+(ticks>0?"   "+ticks+" 拍":""),v==ON?GREEN:RAIL);
        }
    }
}
