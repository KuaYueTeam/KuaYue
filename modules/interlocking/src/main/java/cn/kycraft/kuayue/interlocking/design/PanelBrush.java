package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import java.util.*;

/** A brush contains no device IDs, terminals or wires. All dimensions are local to the first hit. */
record PanelBrush(String title,List<Part> parts) {
    record Part(double x,double y,Role role,Hue hue,double radius,double post,boolean maintained) {}
    static PanelBrush single(Role role,Hue color){
        return new PanelBrush(role==Role.BUTTON?"按钮":"表示灯",
                List.of(new Part(0,0,role,color,role==Role.BUTTON?6:4,0,false)));
    }
    static PanelBrush sample(Td5Layout p,Set<String> ids,XY origin){
        var parts=new ArrayList<Part>();
        for(var f:p.fixtures())if(ids.contains(f.element())){
            var e=p.elements().get(f.element());
            parts.add(new Part(f.pos().x()-origin.x(),f.pos().y()-origin.y(),e.role(),f.color(),f.radius(),f.post(),e.maintained()));
        }
        if(parts.isEmpty())throw new IllegalArgumentException("请选择按钮或灯位");
        return new PanelBrush("采样",List.copyOf(parts));
    }
    static XY shift(XY a,double x,double y){return new XY(a.x()+x,a.y()+y);}
    static void bounds(Td5Layout b,XY p){
        if(p.x()<0||p.y()<0||p.x()>b.columns()||p.y()>b.rows())throw new IllegalArgumentException("超出盘面");
    }
    Set<String> stamp(Td5Layout board,XY anchor){
        var ids=new LinkedHashSet<String>();
        for(var part:parts){
            var pos=shift(anchor,part.x,part.y);
            bounds(board,pos);
            if(board.fixtures().stream().anyMatch(f->Math.hypot((pos.x()-f.pos().x())*WIDTH,(pos.y()-f.pos().y())*HEIGHT)<part.radius+f.radius()))
                throw new IllegalArgumentException("格位已有元件");
        }
        for(var part:parts){
            String id=UUID.randomUUID().toString();
            board.elements().put(id,new Element(title+(board.elements().size()+1),part.role,"manual",part.maintained));
            board.fixtures().add(new Fixture(id,shift(anchor,part.x,part.y),part.hue,part.radius,part.post));
            ids.add(id);
        }
        return ids;
    }
    static void erase(Td5Layout b,Set<String> keys){
        b.fixtures().removeIf(f->keys.contains(f.element()));
        b.strips().removeIf(s->keys.contains(s.element()));
        keys.forEach(b.elements()::remove);
    }
    static void move(Td5Layout b,Set<String> ids,double x,double y){
        var shifted=new ArrayList<Fixture>();
        var strips=new ArrayList<Strip>();
        for(var f:b.fixtures()){
            if(!ids.contains(f.element())){shifted.add(f);continue;}
            var pos=shift(f.pos(),x,y);
            bounds(b,pos);
            shifted.add(new Fixture(f.element(),pos,f.color(),f.radius(),f.post()));
        }
        for(var s:b.strips()){
            if(!ids.contains(s.element())){strips.add(s);continue;}
            var path=s.path().stream().map(p->shift(p,x,y)).toList();
            path.forEach(p->bounds(b,p));
            strips.add(new Strip(s.element(),s.track(),path));
        }
        b.fixtures().clear(); b.fixtures().addAll(shifted);
        b.strips().clear(); b.strips().addAll(strips);
    }
}
