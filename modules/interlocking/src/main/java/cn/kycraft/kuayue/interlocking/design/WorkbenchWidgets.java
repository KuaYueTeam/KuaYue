package cn.kycraft.kuayue.interlocking.design;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.network.chat.Component;
import java.util.function.Consumer;

final class WorkbenchWidgets {
    static final int PAPER = 0xff171d26, RAIL = 0xff8193a7, TEXT = 0xffdce4ee,
            GOLD = 0xffffbe50, GREEN = 0xff60e19c, RED = 0xffff6c6c, BLUE = 0xff6bd5ff;
    static ColorRectTexture fill(int rgb) { return new ColorRectTexture(rgb); }
    static UIElement row() {
        return new UIElement().layout(s -> s.flexDirection(FlexDirection.ROW).height(18).gapAll(2).flexShrink(0));
    }
    static TextElement label(String text, int color) {
        var out = new Label().setText(Component.literal(text).withColor(color));
        out.layout(l -> l.height(16).paddingTop(3).paddingLeft(3).flexShrink(0));
        return out;
    }
    static void style(Button b, boolean active) {
        b.buttonStyle(s -> s.baseTexture(fill(active ? 0xff296990 : 0xff353945))
                .hoverTexture(fill(active ? 0xff357fa0 : 0xff50586b)).pressedTexture(fill(0xff205674)));
    }
    static Button control(String text, boolean active, Runnable run) {
        var b = new Button().setText(Component.literal(text).withColor(active ? 0xffffff : TEXT))
                .setOnClick(e -> { if (e.button == 0) run.run(); });
        b.layout(l -> l.height(17).paddingAll(0).flexShrink(0));
        b.textStyle(s -> s.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        b.text.layout(l -> l.minWidth(0).flex(1));
        style(b,active);
        return b;
    }
    static UIElement line(ScrollerView list, UIElement child, int height) {
        child.layout(l -> l.widthPercent(100).height(height).flexShrink(0));
        list.addScrollViewChild(child);
        return child;
    }
    static TextField field(String initial, Consumer<String> change) {
        var t = new TextField().setText(initial, false);
        t.layout(l -> l.height(17).widthPercent(100));
        t.setTextResponder(change);
        return t;
    }
}
