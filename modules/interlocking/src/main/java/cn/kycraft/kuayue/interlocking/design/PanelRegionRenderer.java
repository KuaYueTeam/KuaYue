package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import static cn.kycraft.kuayue.interlocking.design.DraftSurface.*;
import static cn.kycraft.kuayue.interlocking.design.PanelRegions.*;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import java.util.*;

/** The desk has a continuous back plate. Cards use the actual lamp and key colours. */
final class PanelRegionRenderer {
    private static final int EDGE=0xff56b9b3, FACE=0xff213d40;
    private final CircuitDrawing view;
    private final PanelRegions regions;
    private final Map<String,Td5Layout.Fixture> parts=new HashMap<>();

    PanelRegionRenderer(CircuitDrawing view,PanelRegions regions){
        this.view=view;
        this.regions=regions;
        for(var desk:regions.desks.values())for(var f:desk.panel().fixtures())parts.put(f.element(),f);
    }

    void backplates(){
        for(var d:regions.desks.values()){
            var a=view.screen(d.corner());
            var b=view.screen(d.end());
            if(b.x()<0||b.y()<0||a.x()>view.width||a.y()>view.height)continue;
            int x=(int)a.x(), y=(int)a.y(), r=(int)b.x(), h=(int)b.y();
            int edge=d.id().equals(view.selected)?GOLD:EDGE;
            view.g.fill(x,y,r,h,0x82234746);
            outline(a,b,edge);
            if(!d.closed())for(var e:regions.cards.entrySet()){
                var card=e.getValue();
                if(!card.open()||card.desk()!=d)continue;
                var at=card.at();
                var start=view.screen(at.add(-HALF-12,-HEIGHT-5));
                var end=view.screen(at.add(HALF+12,Math.ceilDiv(card.parts().size(),2)*PanelLayout.ROW+6));
                view.g.fill((int)start.x(),(int)start.y(),(int)end.x(),(int)end.y(),0xff192a33);
                outline(start,end,0xff427f83);
            }
        }
    }

    void outline(Pt a,Pt b,int edge){
        int x=(int)a.x(),y=(int)a.y(),r=(int)b.x(),h=(int)b.y();
        view.g.fill(x,y,r,y+1,edge);
        view.g.fill(x,h-1,r,h,edge);
        view.g.fill(x,y,x+1,h,edge);
        view.g.fill(r-1,y,r,h,edge);
    }

    private record Caption(String title,Pt center,int width) {
        boolean contains(Pt pt){
            return Math.abs(pt.y()-center.y())<=7&&Math.abs(pt.x()-center.x())<=width*.5+3;
        }
        double left(){return center.x()-width*.5;}
    }

    private Caption caption(Desk d){
        var a=view.screen(d.corner());
        String title=(d.closed()?"▸  ":"▾  ")+"TD5  "+view.project().name(d.panel().area())+" · "+d.title();
        int width=fontWidth(title), h=(int)(HEADER*view.scale);
        double left=Math.clamp((int)a.x()+8,36,Math.max(36,view.width-width-8));
        return new Caption(title,new Pt(left+width*.5,(int)a.y()+(h>=14?h*.5:-7)),width);
    }

    String titleAt(Pt pt){
        for(var desk:regions.desks.sequencedValues().reversed()){
            if(view.screen(desk.end()).x()<0||view.screen(desk.corner()).x()>view.width)continue;
            if(caption(desk).contains(pt))return desk.id();
        }
        return "";
    }

    boolean atToggle(Desk d,Pt pt){
        var label=caption(d);
        return pt.x()<=label.left()+14 && (label.contains(pt)||pt.x()>=view.screen(d.corner()).x());
    }

    void cards(String selection){
        for(var d:regions.desks.values()){
            var a=view.screen(d.corner());
            var b=view.screen(d.end());
            if(b.x()<0||b.y()<-13||a.x()>view.width||a.y()>view.height)continue;
            int x=(int)a.x(), y=(int)a.y(), r=(int)b.x();
            int edge=d.id().equals(selection)?GOLD:EDGE;
            int h=(int)(HEADER*view.scale);
            view.g.fill(x,y,r,y+Math.max(2,h),0xff26504f);
            view.g.fill(x,y,r,y+1,edge);
            var label=caption(d);
            if(h>=14)view.text(label.center(),label.title(),edge==GOLD?GOLD:TEXT);
            else view.tag(label.center(),label.title(),edge);
        }
        for(var e:regions.cards.entrySet()){
            var id=e.getKey();
            var card=e.getValue();
            var at=view.screen(card.at());
            double w=card.width()*view.scale,h=card.height()*view.scale;
            if(at.x()<-w||at.x()>view.width+w||at.y()<-h||at.y()>view.height+h)continue;
            boolean active=id.equals(selection);
            int tint=active?GOLD:EDGE;
            int x=(int)at.x(),y=(int)at.y();
            if(card.desk().closed()){
                view.dot(at,active?3:1,tint);
                continue;
            }
            int dx=Math.max(2,(int)w),dy=Math.max(2,(int)h);
            boolean group=id.equals(card.unit())&&card.desk().layout().units().get(id).grouped();
            int face=active?0xe9483a25:group?FACE:0xc01b2632;
            view.g.fill(x-dx,y-dy,x+dx,y+dy,face);
            outline(new Pt(x-dx,y-dy),new Pt(x+dx,y+dy),active||group?tint:0xff578180);
            if(dx<10||dy<6)continue;
            if(group){
                if(dx>18)view.text(new Pt(x+dx-8,y),card.open()?"▾":"▸",tint);
                view.text(at.add(-3,0),fitText(card.title(),2*dx-22),active?GOLD:TEXT);
            }else{
                int r=Math.clamp(Math.round(view.scale*9),2,Math.max(2,(dy-10)/2));
                int center=dy>=16 ? y-6 : y;
                glyph(card,x,center,r);
                if(dy>=16){
                    String name=card.title();
                    String[] words=name.split(" ");
                    if(words.length>=4&&words[0].equals("岔区"))name=words[1]+" · "+words[2]+" "+words[3];
                    view.text(new Pt(x,center+r+8),fitText(name,dx*2-10),active?GOLD:TEXT);
                }
            }
        }
    }

    private void disk(int x,int y,int radius,int color){
        for(int row=-radius;row<=radius;row++){
            int dx=(int)Math.round(Math.sqrt(radius*radius-row*row));
            view.g.fill(x-dx,y+row,x+dx+1,y+row+1,color);
        }
    }

    private void glyph(Symbol card,int x,int y,int r){
        var id=card.parts().getFirst();
        var f=parts.get(id);
        if(f==null){
            int w=Math.max(2,r/3);
            view.g.fill(x-2*r,y-w,x+2*r,y+w,0xaaafbfc9);
            view.g.fill(x-1,y-w,x+1,y+w,PAPER);
            return;
        }
        boolean button=card.desk().panel().elements().get(id).role()==Td5Layout.Role.BUTTON;
        int color=switch(f.color()){
            case GREEN->0xbb49d893;case RED->0xdde05456;case WHITE->0xccf4f4e5;case YELLOW->0xccefc85b;
        };
        int rim=button?Math.max(1,r/3):1;
        if(!button)r=Math.max(2,r*2/3);
        if(f.post()!=0){
            int x2=x+(int)Math.copySign(r*2.4,f.post());
            view.g.fill(x2-1,y-r,x2+1,y+r,TEXT);
            view.g.fill(Math.min(x,x2),y-1,Math.max(x,x2),y+1,TEXT);
        }
        disk(x,y,r+rim,button?0xff10161a:0xffc8cccf);
        disk(x,y,r,button?0xff54565b:0xff1a2d33);
        disk(x,y,Math.max(1,r-1),color);
        if(r>=5)disk(x-r/3,y-r/3,r/3,0x50ffffff);
    }
}
