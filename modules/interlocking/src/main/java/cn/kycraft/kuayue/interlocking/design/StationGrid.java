package cn.kycraft.kuayue.interlocking.design;

import java.util.*;

/** One set of column and row boundaries per sheet. A cell grows in one direction only. */
final class StationGrid {
    private static final double GAP=28;
    // A single dilation for the entire diagram. Bending a branch or changing an angle
    // just to enlarge one cell would invalidate the survey reference.
    private double factor=1;
    private record Item(String id,int width,int top,int bottom){int height(){return top+bottom;}}
    private static final class Cell {
        final List<Item> along=new ArrayList<>(),across=new ArrayList<>();
        Pt origin;
        int width,above,below;
        void measure(){
            int mainWidth=along.stream().mapToInt(Item::width).sum();
            int mainTop=along.stream().mapToInt(Item::top).max().orElse(0);
            int mainBottom=along.stream().mapToInt(Item::bottom).max().orElse(0);
            int sideWidth=across.stream().mapToInt(Item::width).max().orElse(0);
            int sideHeight=across.stream().mapToInt(Item::height).sum();
            width=Math.max(mainWidth,sideWidth);
            above=along.isEmpty()?sideHeight/2:mainTop;
            below=mainTop+mainBottom+sideHeight-above;
        }
    }
    private final Map<Pt,Cell> cells=new LinkedHashMap<>();
    private static Pt key(Pt pos){
        return new Pt(Math.rint(pos.x()*1000)/1000,Math.rint(pos.y()*1000)/1000);
    }
    void reserve(Pt at){cells.computeIfAbsent(key(at),k->new Cell());}

    void place(String id,Pt center,boolean vertical,boolean small){
        place(id,center,vertical,small,CircuitLeads.bank(null,false));
    }
    void place(String id,Pt center,boolean vertical,boolean small,CircuitLeads.Bank bank){
        var cell=cells.computeIfAbsent(key(center),ignore->new Cell());
        if(cell.origin==null)cell.origin=center;
        var item=small?new Item(id,57,16,17):new Item(id,142,Math.max(39,bank.top()+16),Math.max(39,bank.bottom()+16));
        (vertical?cell.across:cell.along).add(item);
    }
    Map<String,Pt> arrange(){
        var entries=new ArrayList<>(cells.entrySet());
        for(var cell:cells.values())cell.measure();
        // Two rectangles are separated as soon as *either* axis clears. This also handles
        // two different slopes crossing the same row without introducing a bend.
        for(int i=0;i<entries.size();i++){
            var e=entries.get(i);
            var a=e.getKey();var first=e.getValue();
            for(int j=0;j<i;j++){
                var f=entries.get(j);
                var b=f.getKey();var second=f.getValue();
                double width=(Math.max(24,first.width)+Math.max(24,second.width))*.5+GAP;
                double height=a.y()<b.y()?first.below+second.above:second.below+first.above;
                double sx=width/Math.abs(a.x()-b.x());
                double sy=(Math.max(20,height)+GAP)/Math.abs(a.y()-b.y());
                factor=Math.max(factor,Math.min(sx,sy));
            }
        }
        var result=new LinkedHashMap<String,Pt>();
        cells.forEach((key,cell)->{
            var mid=map(cell.origin==null?key:cell.origin);
            double dx=-cell.along.stream().mapToInt(Item::width).sum()*.5;
            for(var item:cell.along){
                result.put(item.id,mid.add(dx+item.width*.5,0));
                dx+=item.width;
            }
            double dy=cell.along.isEmpty()?-cell.above:cell.along.stream().mapToInt(Item::bottom).max().orElseThrow();
            for(var item:cell.across){
                result.put(item.id,mid.add(0,dy+item.top));
                dy+=item.height();
            }
        });
        return result;
    }
    Pt center(Pt p){return map(p);}
    Pt map(Pt p){return new Pt(p.x()*factor,p.y()*factor);}
}
