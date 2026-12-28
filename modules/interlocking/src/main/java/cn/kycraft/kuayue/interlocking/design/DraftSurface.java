package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import static cn.kycraft.kuayue.interlocking.design.DraftTool.*;

import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import java.util.*;

/** A view owns its camera, gesture and overlaid tool hit regions. All drawings use the same transform. */
abstract class DraftSurface extends UIElement {
    private static final EnumMap<DraftTool,SpriteTexture> textures = new EnumMap<>(DraftTool.class);
    record Camera(double x, double y, double scale) {}
    final InterlockingWorkbench ui;
    final Sheet sheet;
    String area = "", selected = "";
    DraftTool tool = SELECT;
    int width, height;
    int mx, my;
    double cx, cy, scale=1;
    boolean fit=true;
    private int button=-1;
    private Runnable release;
    private Pt down, last;
    private boolean moved, movingObject;
    private long previousClick;
    private Pt previous;
    private boolean inView;
    GuiGraphics g;
    GUIContext context;

    DraftSurface(InterlockingWorkbench ui, Sheet sheet) {
        this.ui=ui;
        this.sheet=sheet;
        layout(l -> l.flex(1).widthPercent(100).minHeight(0));
        addEventListener(UIEvents.MOUSE_DOWN,e -> {
            if (e.target!=this || project()==null) return;
            ui.activate(this);
            locate(e.x,e.y);
            var hit=toolAt();
            if (hit!=null) {
                if (e.button==0) ui.attempt(() -> choose(hit));
            } else if (e.button==1) ui.attempt(this::cancel);
            else if(e.button==0 && (release=press(mouse()))!=null){
                button=-1;
            }
            else {
                down=last=new Pt(mx,my);
                button=e.button;
                moved=movingObject=false;
            }
            e.stopPropagation();
        });
        addEventListener(UIEvents.MOUSE_MOVE,e -> {
            locate(e.x,e.y);
            if (button<0) return;
            var next=new Pt(mx,my);
            if (!moved && next.dist(down)>3) {
                moved=true;
                movingObject=button==0 && dragging(world(down));
            }
            if (moved && (button==2 || button==0 && !movingObject)) {
                cx-=(mx-last.x())/scale;
                cy-=(my-last.y())/scale;
            }
            last=next;
        });
        addEventListener(UIEvents.MOUSE_LEAVE,e -> { releasePress();button=-1; inView=false; });
        addEventListener(UIEvents.MOUSE_UP,e -> {
            if(e.button==0&&release!=null){releasePress();e.stopPropagation();return;}
            if (button!=e.button || button<0) return;
            locate(e.x,e.y);
            button=-1;
            if (e.button!=0) return;
            var end=new Pt(mx,my);
            if (moved) {
                if (movingObject) ui.attempt(() -> drag(world(down),world(end)));
            } else {
                long time=net.minecraft.Util.getMillis();
                boolean twice=previous!=null && previous.dist(end)<4 && time-previousClick<325;
                previousClick=twice?0:time;
                previous=end;
                ui.attempt(() -> click(world(end),twice));
            }
            e.stopPropagation();
        });
        addEventListener(UIEvents.MOUSE_WHEEL,e -> {
            locate(e.x,e.y);
            if(button==0 && movingObject){e.stopPropagation();return;}
            if(scrollInside(e.deltaY)){e.stopPropagation();return;}
            Pt anchor=mouse();
            scale=Math.max(.005, Math.min(16,scale*Math.pow(1.18,e.deltaY)));
            var after=mouse();
            cx+=anchor.x()-after.x();
            cy+=anchor.y()-after.y();
            e.stopPropagation();
        });
    }
    void locate(float x,float y) {
        var m=getLocalMouse(x,y);
        mx=Math.round(m.x-getPositionX());
        my=Math.round(m.y-getPositionY());
        inView=true;
    }
    boolean scrollInside(double delta){return false;}
    boolean pointing() { return inView && toolAt()==null && mx>=0 && my>=0 && mx<width && my<height; }
    InterlockingProject project(){ return ui.project(); }
    void choose(DraftTool next){
        if (!sheet.tools.contains(next) || ui.testing() && next!=TRACE && next!=SELECT) return;
        cancel();
        tool=next;
        previous=null;
        if(next==CHANGES) ui.changes.analyze(this);
        ui.refresh();
    }
    void sync(boolean opened){
        releasePress();
        button=-1;
        if(opened) { selected=""; area=""; fit=true; tool=SELECT; cancel(); }
        var p=project();
        if(p==null)return;
        if(area.isEmpty() || tool!=SCOPE && !p.plan.managedAreas.contains(area)) {
            area=p.sheets.isEmpty()?"":p.sheets.getFirst().id().toString();
            fit=true;
        }
        rebuild();
        if(!selected.isEmpty()&&!selectionExists(selected)) selected="";
    }
    boolean selectionExists(String id){return project().objects.containsKey(id);}
    void sheet(String id){
        cancel();
        area=id;
        selected="";
        fit=true;
        rebuild();
        ui.refresh();
    }
    void pickObject(String id){
        selected=id;
        ui.refresh();
    }
    // Return a release action to capture a momentary control instead of starting a canvas gesture.
    Runnable press(Pt at){return null;}
    void releasePress(){
        var up=release;
        release=null;
        if(up!=null)up.run();
    }
    void cancel(){releasePress();button=-1;}
    void rebuild(){}
    void options(UIElement row){}
    void palette(WorkbenchList out){}
    void inspect(WorkbenchList out){}
    void delete(){}
    void enter(){}
    void focusSelection(){}
    boolean dragging(Pt point){return false;}
    void drag(Pt a,Pt b){}
    Pt dragStart(){return moved&&button==0&&movingObject?world(down):null;}
    abstract void click(Pt p,boolean twice);
    abstract void paint();
    abstract void frame();
    Pt mouse(){ return world(new Pt(mx,my)); }
    Pt world(Pt pos){return new Pt(cx+(pos.x()-width*.5)/scale,cy+(pos.y()-height*.5)/scale);}
    Pt screen(Pt pos){return new Pt(width*.5+(pos.x()-cx)*scale,height*.5+(pos.y()-cy)*scale);}
    Camera camera(){return new Camera(cx,cy,scale);}
    void restore(Camera c){cx=c.x;cy=c.y;scale=c.scale;fit=false;}
    void frame(Collection<Pt> points,double maxScale){
        if(points.isEmpty()) {restore(new Camera(0,0,1)); return;}
        var xs=points.stream().mapToDouble(Pt::x).summaryStatistics();
        var ys=points.stream().mapToDouble(Pt::y).summaryStatistics();
        scale=Math.max(.005, Math.min(maxScale, Math.min((width-112)/Math.max(1,xs.getMax()-xs.getMin()),
                (height-68)/Math.max(1,ys.getMax()-ys.getMin()))));
        cx=(xs.getMax()+xs.getMin())/2-16/scale;
        cy=(ys.getMax()+ys.getMin())/2;
    }
    void share(CompoundTag tag) {
        tag.putString("sheet",sheet.name());tag.putString("tool",tool.name());
        tag.putString("area",area);tag.putString("selected",selected);
        tag.putDouble("x",cx);tag.putDouble("y",cy);tag.putDouble("z",scale);
    }
    void accept(CompoundTag tag) {
        if(!area.equals(tag.getString("area"))) sheet(tag.getString("area"));
        if(!tool.name().equals(tag.getString("tool"))) choose(valueOf(tag.getString("tool")));
        pickObject(tag.getString("selected"));
        double z=tag.getDouble("z");
        if (z>=.005&&z<=16) restore(new Camera(tag.getDouble("x"),tag.getDouble("y"),z));
    }

    // The strip is painted after the world pass inside this view's scissor. It consumes no dock.
    private int across() { return Math.max(1,(height-12)/22); }
    private int sx(int i){return 6+22*(i/across());}
    private int sy(int i){return 6+22*(i%across());}
    private List<DraftTool> available(){
        if(!ui.testing()) return sheet.tools;
        return sheet==Sheet.CIRCUIT ? List.of(SELECT,TRACE) : List.of(SELECT);
    }
    private DraftTool toolAt(){
        var tools=available();
        for(int i=0;i<tools.size();i++)
            if(mx>=sx(i)-1 && mx<=sx(i)+20 && my>=sy(i)-1 && my<=sy(i)+20) return tools.get(i);
        return null;
    }
    private void overlay(){
        var over=inView?toolAt():null;
        var tools=available();
        for(int i=0;i<tools.size();i++){
            var op=tools.get(i);
            int x=sx(i),y=sy(i);
            g.fill(x-1,y-1,x+21,y+21,0xcc11151b);
            g.fill(x,y,x+20,y+20,tool==op?0xff296990:over==op?0xff4d5466:0xff373844);
            textures.computeIfAbsent(op,k -> SpriteTexture.of("kuayue:textures/gui/interlocking/operations/"
                    +k.name().toLowerCase(Locale.ROOT)+".png")).draw(g,mx,my,x+2,y+2,16,16,0);
        }
        if(over!=null) tag(new Pt(sx(tools.indexOf(over))+28+fontWidth(over.title)/2.,sy(tools.indexOf(over))+10),over.title,TEXT);
    }
    static String fitText(String s,int width){return Minecraft.getInstance().font.plainSubstrByWidth(s,width);}
    static int fontWidth(String s){return Minecraft.getInstance().font.width(s);}
    void text(Pt at,String s,int color) {
        g.drawString(Minecraft.getInstance().font,s,(int)Math.round(at.x()-fontWidth(s)/2.0),(int)Math.round(at.y()-4),color,false);
    }
    void tag(Pt at,String s,int color){
        int x=(int)at.x(),y=(int)at.y(),r=fontWidth(s)/2+3;
        g.fill(x-r,y-6,x+r,y+6,0xef121721);
        text(at,s,color);
    }
    void dot(Pt pt,int r,int color) {
        int x=(int)Math.round(pt.x()),y=(int)Math.round(pt.y());
        g.fill(x-r,y-r,x+r+1,y+r+1,color);
    }
    static double distance(Pt p,Pt a,Pt b){
        double dx=b.x()-a.x(),dy=b.y()-a.y();
        double t=((p.x()-a.x())*dx+(p.y()-a.y())*dy)/Math.max(1.e-9,dx*dx+dy*dy);
        return p.dist(a.mix(b,Math.clamp(t,0,1)));
    }
    void line(Pt a,Pt b,int thick,int color){
        if(Math.max(a.x(),b.x())<-8||Math.min(a.x(),b.x())>width+8||Math.max(a.y(),b.y())<-8||Math.min(a.y(),b.y())>height+8)return;
        var pose=g.pose();
        pose.pushPose();
        pose.translate(a.x(),a.y(),0);
        pose.mulPose(com.mojang.math.Axis.ZP.rotation((float)Math.atan2(b.y()-a.y(),b.x()-a.x())));
        g.fill(0,-thick/2,(int)Math.ceil(a.dist(b)),thick-thick/2,color);
        pose.popPose();
    }
    void dashed(Pt a,Pt b,int color){
        double d=a.dist(b);
        for(double i=0;i<d;i+=Math.max(6,d/300))line(a.mix(b,i/d),a.mix(b,Math.min(1,(i+3)/d)),1,color);
    }
    @Override public void drawBackgroundTexture(GUIContext context) {
        width=(int)getSizeWidth(); height=(int)getSizeHeight();
        if(width<6||height<6)return;
        g=context.graphics;
        this.context=context;
        g.flush();
        float x=getPositionX(), y=getPositionY();
        context.enableScissor(x,y,width,height);
        g.pose().pushPose();
        try {
            g.pose().translate(x,y,0);
            g.fill(0,0,width,height,PAPER);
            if(project()!=null){
                if(fit){frame();fit=false;}
                paint();
                overlay();
            }
            g.flush();
        } finally {
            g.pose().popPose();
            context.disableScissor();
            g=null;
            this.context=null;
        }
    }
}
