package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;

final class WorkbenchList {
    final InterlockingWorkbench ui;
    final ScrollerView list=new ScrollerView();
    WorkbenchList(InterlockingWorkbench ui){
        this.ui=ui;
        list.layout(l->l.widthPercent(100).flex(1).minHeight(0));
        list.viewPort.style(s -> s.backgroundTexture(fill(0xff242933)));
    }
    void clear(){list.clearAllScrollViewChildren();}
    void heading(String title){note(title,GOLD);}
    void note(String text,int color){line(list,label(text,color),16);}
    void add(String text,Runnable onClick){add(text,false,onClick);}
    void add(String text,boolean active,Runnable onClick){
        line(list,control(text,active,()->ui.attempt(onClick)),17);
    }
    UIElement bar(){return line(list,row(),19);}
    void cell(UIElement row,String s,boolean active,Runnable onClick) {
        row.addChild(control(s,active,()->ui.attempt(onClick)).layout(l->l.flex(1).minWidth(0)));
    }
}
