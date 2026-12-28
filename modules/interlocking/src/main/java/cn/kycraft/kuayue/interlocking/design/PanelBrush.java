package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import java.util.*;

/** Relative geometry only. A new impression never inherits live pin addresses. */
record PanelBrush(String title, List<Part> parts, List<Caption> labels) {
    record Part(double x,double y,Role role,Hue hue,double radius,double post,boolean maintained,
                String name,List<List<XY>> strips) {
        Part(double x,double y,Role role,Hue hue,double radius,double post,boolean maintained) {
            this(x,y,role,hue,radius,post,maintained,"",List.of());
        }
    }
    record Caption(int owner,Label label) {}
    PanelBrush(String title,List<Part> parts) { this(title,parts,List.of()); }

    static PanelBrush single(Role role,Hue color){
        return new PanelBrush(role==Role.BUTTON?"按钮":"表示灯",
                List.of(new Part(0,0,role,color,role==Role.BUTTON?6:4,0,false)));
    }
    static PanelBrush turnout(){
        return new PanelBrush("道岔单元",List.of(
                new Part(0,0,Role.BUTTON,Hue.WHITE,6,0,false,"CA",List.of()),
                new Part(0,1,Role.BUTTON,Hue.RED,6,0,true,"单锁",List.of()),
                new Part(-.16,-.8,Role.LAMP,Hue.GREEN,2.5,0,false,"定表",List.of()),
                new Part(.16,-.8,Role.LAMP,Hue.YELLOW,2.5,0,false,"反表",List.of())),
                List.of(new Caption(0,new Label("道岔",new XY(0,-1.24),8))));
    }

    static PanelBrush sample(Td5Layout p,Set<String> ids,XY origin) {
        return sample(p,ids,origin,PanelLayout.fresh(Map.of()),"采样");
    }
    static PanelBrush sample(Td5Layout p,Set<String> ids,XY origin,PanelLayout layout,String title){
        var parts=new ArrayList<Part>();
        var captions=new ArrayList<Caption>();
        for(String id:ids){
            var e=p.elements().get(id);
            if(e==null)continue;
            for(int index:layout.lettering().getOrDefault(id,List.of())){
                var l=p.labels().get(index);
                captions.add(new Caption(parts.size(),new Label(l.text(),shift(l.pos(),-origin.x(),-origin.y()),l.size())));
            }
            if(e.role()==Role.BAND){
                var paths=p.strips().stream().filter(s->s.element().equals(id))
                        .map(s->s.path().stream().map(pt->shift(pt,-origin.x(),-origin.y())).toList()).toList();
                parts.add(new Part(0,0,Role.BAND,Hue.WHITE,0,0,false,e.name(),paths));
            }else{
                var f=p.fixtures().stream().filter(v->v.element().equals(id)).findFirst().orElseThrow();
                parts.add(new Part(f.pos().x()-origin.x(),f.pos().y()-origin.y(),e.role(),f.color(),
                        f.radius(),f.post(),e.maintained(),e.name(),List.of()));
            }
        }
        if(parts.isEmpty())throw new IllegalArgumentException("请选择盘面元件");
        return new PanelBrush(title,List.copyOf(parts),List.copyOf(captions));
    }

    static XY shift(XY a,double x,double y){return new XY(a.x()+x,a.y()+y);}
    static void bounds(Td5Layout b,XY p){
        if(p.x()<0||p.y()<0||p.x()>b.columns()||p.y()>b.rows())throw new IllegalArgumentException("超出盘面");
    }

    Set<String> stamp(Td5Layout board,XY anchor){
        var ids=new LinkedHashSet<String>();
        for(var part:parts){
            if(part.role==Role.BAND){
                for(var path:part.strips)for(var pt:path)bounds(board,shift(pt,anchor.x(),anchor.y()));
                continue;
            }
            var pos=shift(anchor,part.x,part.y);
            bounds(board,pos);
            if(board.fixtures().stream().anyMatch(f->Math.hypot((pos.x()-f.pos().x())*WIDTH,(pos.y()-f.pos().y())*HEIGHT)<part.radius+f.radius()))
                throw new IllegalArgumentException("格位已有元件");
        }
        for(var caption:labels)bounds(board,shift(caption.label.pos(),anchor.x(),anchor.y()));
        for(var part:parts){
            String id=UUID.randomUUID().toString();
            String name=part.name.isEmpty()?title+(board.elements().size()+1):part.name;
            board.elements().put(id,new Element(name,part.role,"manual",part.maintained));
            if(part.role==Role.BAND){
                for(var path:part.strips)board.strips().add(new Strip(id,"",
                        path.stream().map(pt->shift(pt,anchor.x(),anchor.y())).toList()));
            }else board.fixtures().add(new Fixture(id,shift(anchor,part.x,part.y),part.hue,part.radius,part.post));
            ids.add(id);
        }
        for(var caption:labels){
            var l=caption.label;
            board.labels().add(new Label(l.text(),shift(l.pos(),anchor.x(),anchor.y()),l.size()));
        }
        return ids;
    }
    Set<String> stamp(InterlockingProject p,String key,XY anchor){
        var board=p.edits.panels.get(key);
        if(!p.edits.diagram.desks().containsKey(key))PanelLayout.normalize(p);
        var layout=p.edits.diagram.desks().get(key);
        int index=board.labels().size();
        var ids=stamp(board,anchor);
        var order=List.copyOf(ids);
        var owned=new LinkedHashMap<>(layout.lettering());
        for(var caption:labels)owned.computeIfAbsent(order.get(caption.owner),k->new ArrayList<>()).add(index++);
        var next=new PanelLayout(layout.origin(),layout.columns(),layout.units(),owned,layout.drawingOffset());
        if (ids.size()>1) {
            var indices=new ArrayList<Integer>();
            for (int i=0;i<parts.size();i++) indices.add(i);
            indices.sort(Comparator.comparingDouble((Integer i)->parts.get(i).y).thenComparingDouble(i->parts.get(i).x));
            next=next.group(indices.stream().map(order::get).toList(),title);
        }
        p.edits.diagram.desks().put(key,next);
        return ids;
    }
    static void erase(Td5Layout b,Set<String> keys){
        b.fixtures().removeIf(f->keys.contains(f.element()));
        b.strips().removeIf(s->keys.contains(s.element()));
        keys.forEach(b.elements()::remove);
    }
    static void erase(InterlockingProject p,String key,Set<String> ids){
        var board=p.edits.panels.get(key);
        var layout=p.edits.diagram.desks().get(key);
        for(var part:ids)if(p.references(part,null).stream().anyMatch(ref->!ids.contains(ref.page().owner())))
            throw new IllegalArgumentException("请先断开 "+p.name(part)+" 的接线");
        var remove=new TreeSet<Integer>(Comparator.reverseOrder());
        for(String id:ids)remove.addAll(layout.lettering().getOrDefault(id,List.of()));
        for(int index:remove){
            board.labels().remove(index);
            layout=layout.withoutLabel(index);
        }
        p.edits.diagram.desks().put(key,layout);
        erase(board,ids);
        p.edits.graphs.keySet().removeIf(name->ids.contains(InterlockingProject.Page.parse(name).owner()));
        p.edits.definitions.keySet().removeIf(name->ids.contains(InterlockingProject.Page.parse(name).owner()));
        ids.forEach(p.edits.names::remove);
    }
    static void move(InterlockingProject p,String key,Set<String> ids,double x,double y){
        var board=p.edits.panels.get(key);
        var layout=p.edits.diagram.desks().get(key);
        move(board,ids,x,y);
        for(String id:ids)for(int n:layout.lettering().getOrDefault(id,List.of())){
            var l=board.labels().get(n);
            var pos=shift(l.pos(),x,y);
            bounds(board,pos);
            board.labels().set(n,new Label(l.text(),pos,l.size()));
        }
    }
    static void move(Td5Layout b,Set<String> ids,double x,double y){
        var shifted=new ArrayList<Fixture>();
        var strips=new ArrayList<Strip>();
        for(var f:b.fixtures()){
            if(!ids.contains(f.element())){shifted.add(f);continue;}
            var pos=shift(f.pos(),x,y);
            bounds(b,pos);
            if(b.fixtures().stream().anyMatch(other->!ids.contains(other.element())
                    &&Math.hypot((pos.x()-other.pos().x())*WIDTH,(pos.y()-other.pos().y())*HEIGHT)<f.radius()+other.radius()))
                throw new IllegalArgumentException("格位已有元件");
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
