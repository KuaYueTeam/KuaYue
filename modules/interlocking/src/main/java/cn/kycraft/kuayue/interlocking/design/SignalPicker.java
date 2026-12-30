package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;

import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.*;
import java.util.function.*;

/** Search in the clicked symbol, anchored to the click even on a scaled computer monitor. */
final class SignalPicker extends UIElement {
    static final SpriteTexture ICON = SpriteTexture.of("kuayue:textures/gui/interlocking/operations/pick_signal.png");
    private final TextField search = new TextField();
    private final WorkbenchList results;
    private final List<Button> rows = new ArrayList<>();
    private final List<String> matches = new ArrayList<>();
    private final Map<String, String> choices;
    private final Consumer<String> accept;
    private final Runnable cancel;
    private int selection;
    private final String kind;
    private Button more;

    static Button dropper(Runnable picked) {
        var b = control("", false, picked).noText().addPreIcon(ICON);
        b.layout(l -> l.width(17).height(17).paddingAll(1));
        b.style(s -> s.tooltips(Component.literal("拾取输出")));
        return b;
    }

    SignalPicker(CircuitDrawing view, String title, Map<String, String> choices,
                 String filter, Consumer<String> accept, Runnable cancel) {
        this(view,title,choices,filter,view.pickingInput()?"输入":"输出",accept,cancel);
    }

    SignalPicker(CircuitDrawing view, String title, Map<String, String> choices,
                 String filter, String kind, Consumer<String> accept, Runnable cancel) {
        this.choices = choices;
        this.kind = kind;
        this.accept = accept;
        this.cancel = cancel;
        var ui = view.ui;
        results = new WorkbenchList(ui);
        layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(0).top(0).widthPercent(100).heightPercent(100));
        addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button == 1 || e.target == this) {
                cancel.run();
                e.stopImmediatePropagation();
            }
        }, true);
        var point = ui.worldToLocal(view.getWorldMouse(view.getPositionX() + view.mx, view.getPositionY() + view.my));
        float w = Math.min(204, ui.getSizeWidth());
        float h = Math.min(158, ui.getSizeHeight());
        float x = view.pointing() ? Math.clamp(point.x - ui.getPositionX(), 0, ui.getSizeWidth() - w)
                : Math.max(0, ui.getSizeWidth() - w - 4);
        float y = view.pointing() ? Math.clamp(point.y - ui.getPositionY(), 0, ui.getSizeHeight() - h)
                : (ui.getSizeHeight() - h) / 2;
        var popup = new UIElement().layout(l -> l.positionType(TaffyPosition.ABSOLUTE)
                .left(x).top(y).width(w).height(h).paddingAll(2).gapAll(1));
        popup.style(s -> s.backgroundTexture(fill(0xff10151c)));
        popup.addChildren(label(title, GOLD), search.layout(l -> l.height(17).widthPercent(100)), results.list);
        addChild(popup);
        search.textFieldStyle(s -> s.placeholder(Component.literal("搜索"+kind)));
        search.setText(filter, false).setTextResponder(this::filter);
        addEventListener(UIEvents.KEY_DOWN, e -> {
            switch (e.keyCode) {
                case GLFW.GLFW_KEY_ESCAPE -> cancel.run();
                case GLFW.GLFW_KEY_DOWN -> highlight(selection + 1);
                case GLFW.GLFW_KEY_UP -> highlight(selection - 1);
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                    if (!matches.isEmpty()) accept.accept(matches.get(selection));
                }
                default -> {return;}
            }
            e.stopImmediatePropagation();
        }, true);
        ui.addChild(this);
        filter(filter);
        search.focus();
        search.setCursor(filter.length());
    }

    private void filter(String text) {
        results.clear();
        rows.clear();
        more = null;
        matches.clear();
        selection = 0;
        String[] words = text.strip().toLowerCase(Locale.ROOT).split("\\s+");
        choices.forEach((key, title) -> {
            String candidate = (title+" "+key).toLowerCase(Locale.ROOT);
            for(String word:words)if(!candidate.contains(word))return;
            matches.add(key);
        });
        appendRows();
        if (matches.isEmpty()) results.note("无匹配"+kind, RAIL);
        results.list.verticalScroller.setValue(0f);
    }

    // Search every contact, but don't build thousands of LDLib buttons on each keystroke.
    private void appendRows() {
        if(more!=null){results.list.removeScrollViewChild(more);more=null;}
        int end=Math.min(rows.size()+48,matches.size());
        while(rows.size()<end) {
            String key=matches.get(rows.size());
            var b = control(choices.get(key), rows.isEmpty(), () -> accept.accept(key));
            line(results.list, b, 17);
            rows.add(b);
        }
        if(end<matches.size()){
            more=control("更多 ↓",false,this::appendRows);
            line(results.list,more,17);
        }
    }

    private void highlight(int index) {
        if (rows.isEmpty()) return;
        WorkbenchWidgets.style(rows.get(selection), false);
        if(index>=rows.size()&&more!=null)appendRows();
        selection = Math.floorMod(index, rows.size());
        WorkbenchWidgets.style(rows.get(selection), true);
        results.list.scrollToChild(rows.get(selection));
    }
}
