package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.editor.CompilerLayout.chinese;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;

import cn.kycraft.kuayue.driving.data.LkjWorkspace;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import dev.vfyjxf.taffy.style.TaffyPosition;

import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Rendering primitives for the fixed-size compiler interface. */
final class CompilerWidgets {
    private CompilerWidgets() {}

    static void input(
            TextField field,
            String id,
            String value,
            int x,
            int y,
            int w,
            int h,
            UIElement parent) {
        field.setId(id);
        at(parent, field, x, y, w, h);
        field.setTextValidator(text -> text.length() <= LkjWorkspace.MAX_TEXT_LENGTH);
        String bounded =
                value == null
                        ? ""
                        : value.length() > LkjWorkspace.MAX_TEXT_LENGTH
                                ? value.substring(0, LkjWorkspace.MAX_TEXT_LENGTH)
                                : value;
        field.setValue(bounded, false);
        float[] alignedWidth = {-1};
        field.addEventListener(
                UIEvents.TICK,
                event -> {
                    // Remeasure even when the text is unchanged: default-font metrics can change
                    // when the player toggles Unicode fonts or reloads a resource pack.
                    float textWidth = textWidth(field.getRawText());
                    if (textWidth != alignedWidth[0]) {
                        field.layout(
                                l -> l.paddingLeft(Math.max(3, w - 3 - textWidth)).paddingRight(2));
                        alignedWidth[0] = textWidth;
                    }
                });

        // LDLib retains a previous horizontal scroll when a field becomes wider again.
        // Re-evaluate both ends after right-aligned padding changes, preserving the selection.
        field.addEventListener(
                UIEvents.LAYOUT_CHANGED,
                event -> {
                    int cursor = field.getCursorPos();
                    field.setCursor(0);
                    field.setCursor(cursor);
                });
        field.layout(l -> l.paddingHorizontal(3).paddingVertical(2));
        field.textFieldStyle(
                s ->
                        s.fontSize(FONT_SIZE)
                                .textColor(BLACK)
                                .textShadow(false)
                                .cursorColor(BLACK)
                                .focusOverlay(IGuiTexture.EMPTY));
        field.style(
                s ->
                        s.backgroundTexture(
                                texture(
                                        p -> {
                                            p.fill(0, 0, w, h, SHADOW);
                                            p.fill(1, 1, w - 2, h - 2, WHITE);
                                        })));
    }

    static void label(UIElement parent, String text, int x, int y, int color) {
        var label = new UIElement();
        at(parent, label, x, y, text.length() * 12 + 5, 16);
        label.setAllowHitTest(false);
        paint(label, p -> p.text(text, 0, 0, color));
    }

    static UIElement button(
            UIElement parent,
            String id,
            String text,
            int x,
            int y,
            int w,
            int h,
            boolean border,
            Runnable action) {
        var control = new UIElement();
        control.setId(id);
        at(parent, control, x, y, w, h);
        control.setFocusable(true);
        boolean[] pressed = {false};
        paint(
                control,
                p -> {
                    if (border || pressed[0]) p.frame(0, 0, w, h, pressed[0]);
                    p.center(
                            text,
                            pressed[0] ? 1 : 0,
                            (h - 12) / 2 + (pressed[0] ? 1 : 0),
                            w,
                            BLACK);
                });
        control.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0) {
                        pressed[0] = true;
                        control.focus();
                    }
                    e.stopPropagation();
                });
        control.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    pressed[0] = false;
                    e.stopPropagation();
                });
        control.addEventListener(UIEvents.MOUSE_LEAVE, e -> pressed[0] = false);
        control.addEventListener(
                UIEvents.CLICK,
                e -> {
                    if (e.button == 0) action.run();
                    e.stopPropagation();
                });
        control.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_SPACE) {
                        action.run();
                        e.stopPropagation();
                    }
                });
        return control;
    }

    static void at(UIElement parent, UIElement child, int x, int y, int w, int h) {
        child.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(x).top(y).width(w).height(h));
        parent.addChild(child);
    }

    static void paint(UIElement element, Consumer<CompilerPaint> draw) {
        element.style(s -> s.backgroundTexture(texture(draw)));
    }

    static IGuiTexture texture(Consumer<CompilerPaint> draw) {
        return (g, mx, my, x, y, w, h, tick) -> {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            draw.accept(new CompilerPaint(g));
            g.pose().popPose();
        };
    }

    static TextField input(UIElement parent, String id, String value, int x, int y, int w, int h) {
        var field = new TextField();
        input(field, id, value, x, y, w, h, parent);
        return field;
    }

    static UIElement button(
            UIElement parent, String id, String text, int x, int y, int w, int h, Runnable action) {
        return button(parent, id, text, x, y, w, h, true, action);
    }

    static String fit(String text, int width) {
        if (textWidth(text) <= width) return text;
        while (!text.isEmpty() && textWidth(text + "…") > width)
            text = text.substring(0, text.length() - 1);
        return text + "…";
    }

    static Supplier<String> choice(
            UIElement parent,
            String id,
            String value,
            List<String> options,
            int x,
            int y,
            int w,
            int h) {
        int[] index = {Math.max(0, options.indexOf(value))};
        var control =
                button(
                        parent,
                        id,
                        "",
                        x,
                        y,
                        w,
                        h,
                        () -> index[0] = (index[0] + 1) % options.size());
        paint(
                control,
                p -> {
                    p.frame(0, 0, w, h, false);
                    p.text(chinese(options.get(index[0])), 8, (h - 14) / 2, BLACK);
                    p.arrow(w - 16, h / 2, false, BLACK);
                });
        return () -> options.get(index[0]);
    }
}
