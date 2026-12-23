package cn.kycraft.kuayue.client.ui;

import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import java.util.List;
import java.util.function.Supplier;

/** LDLib selector whose popup follows a transformed parent, including graph pan and zoom. */
public class AnchoredSelector<T> extends Selector<T> {
    private final Supplier<List<T>> values;

    public AnchoredSelector() {
        this(null);
    }

    public AnchoredSelector(Supplier<List<T>> values) {
        this.values = values;
        var selector = this;
        selector.dialog.addEventListener(
                UIEvents.LAYOUT_CHANGED,
                e -> {
                    if (e.target != selector.dialog) return;
                    e.stopImmediatePropagation();
                    var root = selector.dialog.getParent();
                    if (root == null) return;
                    var anchor =
                            root.worldToLocal(
                                    selector.getWorldMouse(
                                            selector.getPositionX(),
                                            selector.getPositionY() + selector.getSizeHeight()));
                    float width = Math.max(130, selector.getSizeWidth());
                    float x =
                            Math.clamp(
                                    anchor.x - root.getPositionX(),
                                    0f,
                                    Math.max(0, root.getSizeWidth() - width));
                    float height = selector.dialog.getSizeHeight();
                    float y = anchor.y - root.getPositionY();
                    if (y + height > root.getSizeHeight()) {
                        var top =
                                root.worldToLocal(
                                        selector.getWorldMouse(
                                                selector.getPositionX(), selector.getPositionY()));
                        y = Math.max(0, top.y - root.getPositionY() - height);
                    }
                    float top = y;
                    selector.dialog.layout(l -> l.left(x).top(top).width(width));
                });
    }

    @Override
    public void show() {
        if (values != null) setCandidates(values.get());
        super.show();
    }
}
