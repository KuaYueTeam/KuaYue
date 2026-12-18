package cn.kycraft.kuayue.driving.card;

import static cn.kycraft.kuayue.driving.card.IckglPaint.*;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.Supplier;

/** Editable S71 data grid. Its single LDLib editor commits transactionally into the typed draft. */
final class NoticeGrid {
    static final int[] WIDTHS = {
        52, 60, 41, 70, 39, 51, 51, 86, 57, 59, 60, 66, 77, 48, 77, 43, 38, 39, 32, 33
    };
    private static final int HEADER = 56, ROW = 20;
    private final IckglLayout ui;
    private final int x, y, width, height;
    private final boolean readonly;
    private final Supplier<List<IckglNotice>> records;
    private final UIElement pane = new IckglLayout.Clipped();
    private TextField editor;
    private int selected, column, rowOffset, horizontalOffset;
    private boolean editing, committing;
    private String error = "";

    NoticeGrid(
            IckglLayout ui,
            int x,
            int y,
            int width,
            int height,
            boolean readonly,
            Supplier<List<IckglNotice>> records) {
        this.ui = ui;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.readonly = readonly;
        this.records = records;
    }

    void build() {
        IckglLayout.at(ui.content, pane, x, y, width - 17, height - 17);
        pane.setId("notice_grid");
        pane.setFocusable(true);
        ui.paint(pane, this::draw);
        pane.addEventListener(
                UIEvents.CLICK,
                e -> {
                    if (e.button != 0 || !commit()) {
                        e.stopPropagation();
                        return;
                    }
                    var point = pane.getLocalMouse(e.x, e.y);
                    float px = point.x - pane.getPositionX(), py = point.y - pane.getPositionY();
                    int row = (int) ((py - HEADER) / ROW) + rowOffset;
                    if (py >= HEADER && row >= 0 && row < records.get().size()) {
                        selected = row;
                        column = columnAt((int) px + horizontalOffset - 12);
                        pane.focus();
                        if (px >= 12 && !readonly && IckglNotice.editable(column)) beginEdit();
                    }
                    e.stopPropagation();
                });
        pane.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    if (commit()) {
                        int visible = Math.max(1, (height - HEADER - 17) / ROW);
                        rowOffset =
                                Math.clamp(
                                        rowOffset - (int) Math.signum(e.deltaY) * 3,
                                        0,
                                        Math.max(0, records.get().size() - visible));
                    }
                    e.stopPropagation();
                });
        pane.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    switch (e.keyCode) {
                        case GLFW.GLFW_KEY_UP -> move(-1);
                        case GLFW.GLFW_KEY_DOWN -> move(1);
                        case GLFW.GLFW_KEY_HOME -> move(-100000);
                        case GLFW.GLFW_KEY_END -> move(100000);
                        case GLFW.GLFW_KEY_ENTER -> editSelected();
                        default -> {
                            return;
                        }
                    }
                    e.stopPropagation();
                });
        editor = ui.input(ui.content, "notice_cell", "", x, y, 50, ROW);
        // Keep an absolute editor in the layout so first-click typing is valid immediately.
        editor.setVisible(false);
        editor.style(s -> s.zIndex(10));
        editor.textFieldStyle(s -> s.fontSize(12));
        editor.addEventListener(
                UIEvents.BLUR,
                e -> {
                    if (editing && !committing) commit();
                });
        editor.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                        commit();
                        e.stopPropagation();
                    }
                });
        var bottom = new UIElement();
        IckglLayout.at(ui.content, bottom, x, y + height - 17, width, 17);
        bottom.setAllowHitTest(false);
        ui.paint(
                bottom,
                p -> {
                    p.fill(0, 0, width, 17, FACE);
                    p.bevel(0, 0, width, 17, true);
                    p.fill(19 + horizontalOffset / 4, 2, 18, 13, 0xffd6e3f8);
                });
        scrollButton("grid_left", x, y + height - 17, 0, () -> scrollX(-60));
        scrollButton("grid_right", x + width - 34, y + height - 17, 1, () -> scrollX(60));
        var right = new UIElement();
        IckglLayout.at(ui.content, right, x + width - 17, y, 17, height);
        right.setAllowHitTest(false);
        ui.paint(
                right,
                p -> {
                    p.fill(0, 0, 17, height, FACE);
                    p.bevel(0, 0, 17, height, true);
                });
        scrollButton("grid_up", x + width - 17, y, 3, () -> move(-1));
        scrollButton("grid_down", x + width - 17, y + height - 34, 2, () -> move(1));
    }

    private void scrollButton(String id, int x, int y, int direction, Runnable action) {
        ui.button(ui.content, id, "", x, y, 17, 17, true, action)
                .style(
                        s ->
                                s.overlayTexture(
                                        ui.texture(
                                                p -> {
                                                    if (direction != 3)
                                                        p.triangle(5, 5, direction, 0xff4d6185);
                                                    else
                                                        for (int i = 0; i < 4; i++)
                                                            p.fill(
                                                                    8 - i,
                                                                    5 + i,
                                                                    1 + 2 * i,
                                                                    1,
                                                                    0xff4d6185);
                                                })));
    }

    private void scrollX(int delta) {
        if (!commit()) return;
        int total = 12;
        for (int w : WIDTHS) total += w;
        horizontalOffset =
                Math.clamp(horizontalOffset + delta, 0, Math.max(0, total - (width - 17)));
    }

    private void draw(IckglPaint original) {
        var p = new IckglPaint(original.g, 12);
        p.field(0, 0, width - 17, height - 17);
        p.fill(1, 1, width - 19, HEADER - 1, FACE);
        int[] edge = edges();
        int left = 12 - horizontalOffset;
        p.box(left, 0, edge[20] - left, HEADER + 1, BLACK);
        singleHeader(p, "命令号", edge[0], WIDTHS[0]);
        singleHeader(p, "线路号", edge[1], WIDTHS[1]);
        singleHeader(p, "行别", edge[2], WIDTHS[2]);
        groupHeader(p, "揭示类型", "类型", "时间", edge[3], WIDTHS[3], WIDTHS[4]);
        splitHeader(p, "起始公", "里标", edge[5], WIDTHS[5]);
        groupHeader(p, "起始公里标序号", "长链", "序号", edge[6], WIDTHS[6], WIDTHS[7]);
        splitHeader(p, "终止公", "里标", edge[8], WIDTHS[8]);
        groupHeader(p, "终止公里标序号", "长链", "序号", edge[9], WIDTHS[9], WIDTHS[10]);
        splitHeader(p, "限速长度", "（公里）", edge[11], WIDTHS[11]);
        groupHeader(p, "开始", "日期", "时间", edge[12], WIDTHS[12], WIDTHS[13]);
        groupHeader(p, "终止", "日期", "时间", edge[14], WIDTHS[14], WIDTHS[15]);
        groupHeader(p, "限速", "客车", "货车", edge[16], WIDTHS[16], WIDTHS[17]);
        splitHeader(p, "正/", "反向", edge[18], WIDTHS[18]);
        splitHeader(p, "主/", "三线", edge[19], WIDTHS[19]);
        var list = records.get();
        for (int visible = 0;
                visible <= (height - HEADER - 17) / ROW && rowOffset + visible < list.size();
                visible++) {
            int index = rowOffset + visible, ry = HEADER + visible * ROW;
            var values = list.get(index).cells();
            int color = readonly ? WHITE : index % 2 == 0 ? 0xff99ffcc : 0xffffcccc;
            p.fill(left, ry, edge[20] - left, ROW, color);
            for (int col = 0; col < WIDTHS.length; col++) {
                p.fill(edge[col], ry, 1, ROW, GRID);
                if (col == 0 || col == 1 || col == 5 || col == 7 || col == 8 || col == 10
                        || col == 11 || col == 16 || col == 17)
                    p.right(values.get(col), edge[col], ry + 3, WIDTHS[col], BLACK);
                else p.fit(values.get(col), edge[col] + 1, ry + 3, WIDTHS[col] - 2, BLACK);
            }
            p.line(left, ry + ROW - 1, edge[20] - left, GRID);
            if (index == selected) {
                p.triangle(3, ry + 6, 1, BLACK);
                if (!readonly) {
                    for (int dx = 1; dx < WIDTHS[column]; dx += 2) {
                        p.fill(edge[column] + dx, ry, 1, 1, BLACK);
                        p.fill(edge[column] + dx, ry + ROW - 1, 1, 1, BLACK);
                    }
                    for (int dy = 0; dy < ROW; dy += 2) {
                        p.fill(edge[column], ry + dy, 1, 1, BLACK);
                        p.fill(edge[column + 1] - 1, ry + dy, 1, 1, BLACK);
                    }
                }
            }
        }
        if (!error.isEmpty()) {
            p.fill(1, height - 39, width - 19, 22, 0xffffe4d9);
            p.fit(error, 5, height - 35, width - 27, 0xffa00000);
        }
    }

    private void singleHeader(IckglPaint p, String text, int x, int w) {
        p.fill(x, 0, 1, HEADER, BLACK);
        p.center(text, x, 23, w, BLACK);
    }

    private void splitHeader(IckglPaint p, String first, String second, int x, int w) {
        p.fill(x, 0, 1, HEADER, BLACK);
        p.center(first, x, 15, w, BLACK);
        p.center(second, x, 30, w, BLACK);
    }

    private void groupHeader(
            IckglPaint p, String title, String first, String second, int x, int a, int b) {
        p.fill(x, 0, 1, HEADER, BLACK);
        p.center(title, x, 9, a + b, BLACK);
        p.line(x, 30, a + b, BLACK);
        p.fill(x + a, 30, 1, HEADER - 30, BLACK);
        p.center(first, x, 37, a, BLACK);
        p.center(second, x + a, 37, b, BLACK);
    }

    private int[] edges() {
        int[] result = new int[21];
        result[0] = 12 - horizontalOffset;
        for (int i = 0; i < WIDTHS.length; i++) result[i + 1] = result[i] + WIDTHS[i];
        return result;
    }

    private int columnAt(int at) {
        for (int i = 0; i < WIDTHS.length; i++) {
            if (at < WIDTHS[i]) return i;
            at -= WIDTHS[i];
        }
        return WIDTHS.length - 1;
    }

    void editSelected() {
        if (commit() && !readonly && !records.get().isEmpty()) beginEdit();
    }

    private void beginEdit() {
        if (ui.session.busy() || !IckglNotice.editable(column)) return;
        int local = edges()[column];
        int ex = Math.max(0, local), ew = Math.min(local + WIDTHS[column], width - 17) - ex;
        if (ew < 8) return;
        editing = true;
        error = "";
        editor.layout(
                l ->
                        l.left(x + ex)
                                .top(y + HEADER + (selected - rowOffset) * ROW)
                                .width(ew)
                                .height(ROW));
        // Background follows the live cell size rather than the initial 50-pixel field width.
        ui.paint(
                editor,
                p -> {
                    p.fill(0, 0, ew, ROW, WHITE);
                    p.box(0, 0, ew, ROW, SELECT);
                });
        editor.setValue(records.get().get(selected).cells().get(column), false);
        editor.textFieldStyle(s -> s.textColor(BLACK));
        editor.setVisible(true);
        editor.setCursor(0);
        editor.focus();
    }

    boolean commit() {
        if (!editing || committing) return true;
        committing = true;
        try {
            ui.session.edit(selected, column, editor.getRawText());
            editing = false;
            editor.setVisible(false);
            error = "";
            return true;
        } catch (IllegalArgumentException | IllegalStateException failure) {
            error = failure.getMessage();
            editor.textFieldStyle(s -> s.textColor(0xffb00000));
            return false;
        } finally {
            committing = false;
        }
    }

    boolean cancelEdit() {
        if (!editing) return false;
        editing = false;
        editor.setVisible(false);
        error = "";
        pane.focus();
        return true;
    }

    void move(int amount) {
        if (!commit()) return;
        selected = Math.clamp(selected + amount, 0, Math.max(0, records.get().size() - 1));
        int visible = Math.max(1, (height - HEADER - 17) / ROW);
        rowOffset = Math.min(rowOffset, selected);
        if (selected >= rowOffset + visible) rowOffset = selected - visible + 1;
    }

    int selected() {
        return selected;
    }

    boolean invalid() {
        return !error.isEmpty();
    }
}
