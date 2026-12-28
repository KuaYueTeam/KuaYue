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
    private final boolean inputs;

    static Button dropper(Runnable picked) {
        var b = control("", false, picked).noText().addPreIcon(ICON);
        b.layout(l -> l.width(17).height(17).paddingAll(1));
        b.style(s -> s.tooltips(Component.literal("拾取输出")));
        return b;
    }

    SignalPicker(CircuitDrawing view, String title, Map<String, String> choices,
                 String filter, Consumer<String> accept, Runnable cancel) {
        this.choices = choices;
        this.inputs = view.pickingInput();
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
        search.textFieldStyle(s -> s.placeholder(Component.literal(inputs?"搜索输入":"搜索输出")));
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
        matches.clear();
        selection = 0;
        String query = text.strip().toLowerCase(Locale.ROOT);
        choices.forEach((key, title) -> {
            if (!(title + " " + key).toLowerCase(Locale.ROOT).contains(query)) return;
            var b = control(title, rows.isEmpty(), () -> accept.accept(key));
            line(results.list, b, 17);
            rows.add(b);
            matches.add(key);
        });
        if (matches.isEmpty()) results.note(inputs?"无匹配输入":"无匹配输出", RAIL);
        results.list.verticalScroller.setValue(0f);
    }

    private void highlight(int index) {
        if (rows.isEmpty()) return;
        WorkbenchWidgets.style(rows.get(selection), false);
        selection = Math.floorMod(index, rows.size());
        WorkbenchWidgets.style(rows.get(selection), true);
        results.list.scrollToChild(rows.get(selection));
    }
}
