package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.driving.data.LkjProjectEdits.*;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

import org.lwjgl.glfw.GLFW;

import java.util.*;
import java.util.function.*;

/** Fixed table rendering with local selection and viewport, driven by explicit view bindings. */
final class CompilerTable extends UIElement {
    record Binding(
            Supplier<List<Row>> rows,
            Supplier<Kind> kind,
            Supplier<String[]> headers,
            Function<Row, String> detailName,
            Function<Row, String> detailText,
            Function<Row, String[]> columns,
            BiConsumer<Integer, Boolean> clicked,
            IntConsumer select) {}

    private static final int[] COLUMNS = {13, 47, 123, 187, 263, 381, 465, 548};
    private final Binding binding;
    private final UIElement header = new UIElement();
    private int selected = -1, offset;

    CompilerTable(Binding binding) {
        this.binding = binding;
    }

    int selected() {
        return selected;
    }

    int offset() {
        return offset;
    }

    void clearSelection() {
        selected = -1;
    }

    void offset(int value) {
        offset = Math.clamp(value, 0, Math.max(0, binding.rows().get().size() - 31));
    }

    void select(int value) {
        int size = binding.rows().get().size();
        if (size == 0) {
            selected = -1;
            offset = 0;
            return;
        }
        selected = Math.clamp(value, 0, size - 1);
        if (selected < offset) offset = selected;
        else if (selected >= offset + 31) offset = selected - 30;
    }

    void visible(boolean visible) {
        setDisplay(visible);
        header.setDisplay(visible);
    }

    void mount(UIElement parent) {
        at(parent, header, 170, 98, 548, 20);
        paint(
                header,
                p -> {
                    p.frame(0, 0, 548, 20, false);
                    String[] titles = binding.headers().get();
                    for (int i = 0; i < 7; i++) {
                        p.fill(COLUMNS[i], 0, 1, 20, BLACK);
                        p.centerLarge(titles[i], COLUMNS[i], 2, COLUMNS[i + 1] - COLUMNS[i], BLUE);
                    }
                    p.line(0, 19, 548, BLACK);
                });
        at(parent, this, 170, 118, 548, 527);
        this.setFocusable(true);
        paint(
                this,
                p -> {
                    p.fill(0, 0, 548, 527, WHITE);
                    var rows = binding.rows().get();
                    for (int row = 0; row < 31 && row + offset < rows.size(); row++) {
                        int index = row + offset;
                        var data = rows.get(index);
                        int y = row * 17;
                        if (index == selected) p.fill(13, y, 535, 17, SELECT);
                        p.fill(0, y, 12, 17, FACE);
                        if (binding.kind().get() == null && data.kind() != Kind.SIGNAL) {
                            for (int col : new int[] {13, 47, 123, 548})
                                p.fill(col, y, 1, 17, GRID);
                            p.text(
                                    fit(binding.detailName().apply(data), 70),
                                    50,
                                    y + 2,
                                    index == selected
                                            ? WHITE
                                            : data.kind() == Kind.STATION ? BLUE : BLACK);
                            p.text(
                                    fit(binding.detailText().apply(data), 416),
                                    126,
                                    y + 2,
                                    index == selected ? WHITE : BLACK);
                        } else {
                            for (int col : COLUMNS) p.fill(col, y, 1, 17, GRID);
                            var columns = binding.columns().apply(data);
                            for (int col = 0; col < columns.length; col++)
                                p.centerLarge(
                                        columns[col],
                                        COLUMNS[col],
                                        y + 2,
                                        COLUMNS[col + 1] - COLUMNS[col],
                                        index == selected
                                                ? WHITE
                                                : data.kind() == Kind.SIGNAL ? 0xffff0000 : BLACK);
                        }
                        if (index == selected)
                            for (int i = 0; i < 5; i++)
                                p.fill(3 + i, y + 3 + i, 1, 11 - 2 * i, BLACK);
                        p.line(0, y + 16, 548, GRID);
                    }
                    p.fill(0, 0, 1, 527, BLACK);
                    p.fill(12, 0, 1, 527, BLACK);
                });
        this.setOverflowVisible(false);
        this.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    var mouse = this.getLocalMouse(e.x, e.y);
                    int index = (int) ((mouse.y - this.getPositionY()) / 17) + offset;
                    binding.clicked().accept(index, e.isShiftDown());
                    this.focus();
                    e.stopPropagation();
                });
        this.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_UP || e.keyCode == GLFW.GLFW_KEY_DOWN) {
                        binding.select()
                                .accept(selected + (e.keyCode == GLFW.GLFW_KEY_UP ? -1 : 1));
                        e.stopPropagation();
                    }
                });
        this.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    offset =
                            Math.clamp(
                                    offset + (e.deltaY > 0 ? -3 : 3),
                                    0,
                                    Math.max(0, binding.rows().get().size() - 31));
                    e.stopPropagation();
                });
    }

    @Override
    public void drawBackgroundTexture(GUIContext context) {
        context.graphics.flush();
        context.enableScissor(getPositionX(), getPositionY(), getSizeWidth(), getSizeHeight());
        try {
            super.drawBackgroundTexture(context);
            context.graphics.flush();
        } finally {
            context.disableScissor();
        }
    }
}
