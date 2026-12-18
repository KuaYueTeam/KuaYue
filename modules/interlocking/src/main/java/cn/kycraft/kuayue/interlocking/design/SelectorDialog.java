package cn.kycraft.kuayue.interlocking.design;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Dialog;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import org.lwjgl.glfw.GLFW;

/** LDLib attaches dropdowns to the UI root. Their focus change must not discard a modal draft. */
final class SelectorDialog extends Dialog {
    SelectorDialog(String title) {
        setTitle(title);
        setAutoClose(false);
        addEventListener(
                UIEvents.KEY_DOWN,
                event -> {
                    if (event.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                        close();
                        event.stopPropagation();
                    }
                });
    }

    @Override
    public Dialog show(UIElement parent) {
        // Minecraft checks this flag before forwarding Escape to the focused widget.
        var screen = parent.getModularUI();
        boolean previous = screen.shouldCloseOnEsc();
        screen.shouldCloseOnEsc(false);
        setOnClose(() -> screen.shouldCloseOnEsc(previous));
        return super.show(parent);
    }

    <T> Selector<T> selector() {
        var field = new cn.kycraft.kuayue.client.ui.AnchoredSelector<T>();
        field.dialog.addEventListener(
                UIEvents.KEY_DOWN,
                event -> {
                    if (event.keyCode == GLFW.GLFW_KEY_ESCAPE) {
                        field.hide();
                        focus();
                        event.stopPropagation();
                    }
                });
        field.setOnValueChanged(value -> focus());
        return field;
    }
}
