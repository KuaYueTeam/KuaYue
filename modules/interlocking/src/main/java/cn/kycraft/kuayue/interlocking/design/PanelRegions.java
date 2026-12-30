package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.PanelLayout.*;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import java.util.*;

/** A view over a desk. Expanding a card changes the visible endpoints, never the program. */
final class PanelRegions {
    static final int HEADER = 44, HALF = 106, HEIGHT = 19, PART_W = 49, PART_H = 32;
    record Desk(String key, String title, Td5Layout panel, PanelLayout layout, boolean closed,
                double left, double top, double right, double bottom) {
        String id() { return "desk/"+key; }
        Pt corner() { return new Pt(left,top); }
        Pt end() { return new Pt(right,bottom); }
        boolean contains(Pt pt) {
            return pt.x() >= left && pt.x() <= right && pt.y() >= top && pt.y() <= bottom;
        }
    }
    record Symbol(Desk desk, String unit, String title, List<String> parts, Pt at,
                  double width, double height, boolean open) {
        DigitalLeads.Box box(InterlockingProject p,String id) {
            if (!desk.closed && p.panelElements.containsKey(id))
                return new DigitalLeads.Box(at,width,height,height,false,InputCircuit.inputs(p,id),InputCircuit.outputs(p,id));
            return new DigitalLeads.Box(at,width,height,height,desk.closed);
        }
        boolean contains(Pt pt) {
            return Math.abs(pt.x()-at.x()) <= width+3 && Math.abs(pt.y()-at.y()) <= height+3;
        }
    }

    final SequencedMap<String,Desk> desks = new LinkedHashMap<>();
    final Map<String,Symbol> cards = new LinkedHashMap<>();
    final Map<String,String> visible = new HashMap<>();
    final Map<String,String> owners = new HashMap<>();

    PanelRegions(InterlockingProject p, String area, Set<String> closed, Set<String> folded) {
        p.edits.panels.forEach((key, panel) -> {
            var layout = p.edits.diagram.desks().get(key);
            if (!panel.area().equals(area) || layout == null) return;
            double left = layout.origin().x()-STEP/2., bottom = layout.origin().y()+ROW/2.;
            var columns = new TreeMap<Integer,List<String>>();
            layout.units().forEach((id, u) -> {
                columns.computeIfAbsent(u.seat().x(),k -> new ArrayList<>()).add(id);
                u.parts().forEach(part -> owners.put(part,id));
            });
            boolean collapsed = closed.contains(key);
            var headers = layout.headerRows();
            int rows = headers.values().stream().mapToInt(i -> i).max().orElse(0)+1;
            double top = bottom-HEADER-rows*ROW;
            if (collapsed) bottom = top+HEADER;
            double right = left+STEP*Math.max(3,layout.columns());
            String title = p.edits.diagram.panelTitles().getOrDefault(key,"主盘");
            var desk = new Desk(key,title,panel,layout,collapsed,left,
                    top,right,bottom);
            desks.put(desk.id(),desk);
            for (var cells : columns.values()) {
                cells.sort(Comparator.comparingInt(headers::get));
                int n = 0;
                for (var id : cells) {
                    var u = layout.units().get(id);
                    String name = u.grouped() ? u.title() : p.name(u.parts().getFirst());
                    double x = layout.origin().x()+u.seat().x()*STEP;
                    if (collapsed) {
                        double pitch = Math.min(30., (STEP-8.)/cells.size());
                        var anchor = new Pt(x+(n++-(cells.size()-1)*.5)*pitch,bottom-4);
                        cards.put(id,new Symbol(desk,id,name,u.parts(),anchor,pitch*.42,4,false));
                        u.parts().forEach(part -> visible.put(part,id));
                        continue;
                    }
                    Pt header = layout.position(id,headers.get(id));
                    boolean open = u.grouped() && !folded.contains(id);
                    if (open) {
                        int size = u.parts().size();
                        // A pair of lenses remains addressable even as the enclosing group moves.
                        for (int i=0; i<size; i++) {
                            String part = u.parts().get(i);
                            double dx = (i==size-1 && size%2==1) ? 0 : (i%2==0 ? -1 : 1)*STEP*.225;
                            var pt = header.add(dx,(1+i/2)*ROW-36);
                            cards.put(part,new Symbol(desk,id,p.name(part),List.of(part),pt,PART_W,PART_H,false));
                            visible.put(part,part);
                        }
                    } else u.parts().forEach(part -> visible.put(part,id));
                    cards.put(id,new Symbol(desk,id,name,u.parts(),header,
                            u.grouped()?HALF:PART_W,u.grouped()?HEIGHT:PART_H,open));
                }
            }
        });
    }

    String representative(String id) { return visible.getOrDefault(id,id); }

    String hit(Pt at) {
        for (var desk : desks.sequencedValues().reversed()) {
            if (!desk.contains(at)) continue;
            for (var entry : cards.entrySet())
                if (entry.getValue().desk == desk && entry.getValue().contains(at)) return entry.getKey();
            return at.y() <= desk.top+HEADER ? desk.id() : "";
        }
        return "";
    }


    PanelLayout moved(String id, double dx, double dy) {
        var desk = desks.get(id);
        if (desk != null) return desk.layout.translated((int)Math.round(dx),(int)Math.round(dy));
        var card = cards.get(id);
        return card.desk.layout.move(card.unit,(int)Math.round(dx/STEP),(int)Math.round(-dy/ROW));
    }
}
