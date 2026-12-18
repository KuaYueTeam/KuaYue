package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjWorkspacePackets.Operation.*;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.*;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.client.Minecraft;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Measured reconstruction of the one verified BZ main window; unknown dialogs stay unknown. */
final class CompilerLayout {
    static final int WIDTH = 1355, HEIGHT = 703;
    /** Compacted property form, leaving the bar's bottom band to the per-stock branch list. */
    private static final int FIELD_TOP = 8, FIELD_SLOT = 50, FIELD_ROWS = 7,
            FIELD_ROWS_END = FIELD_TOP + FIELD_ROWS * FIELD_SLOT,
            PAGER_Y = FIELD_ROWS_END + 4,
            SAVE_Y = PAGER_Y + 32,
            DOCK_Y = SAVE_Y + 38,
            DOCK_HEIGHT = 559 - DOCK_Y;
    private static final int TREE_ROW_HEIGHT = 16, TREE_CENTER_Y = 8;
    private static final int TREE_GUIDE = 0xff6d6d6d;
    private static final int[] COLUMNS = {13, 47, 123, 187, 263, 381, 465, 548};
    private final UIElement root = new UIElement(),
            desktop = new cn.kycraft.kuayue.driving.client.render.SupersampledPanel("compiler");
    private final UIElement tree = new ClippedPanel(),
            table = new ClippedPanel(),
            properties = new UIElement(),
            branchList = new ClippedPanel();
    private final UIElement dialog = new UIElement();
    private final TextField routeField = new TextField();
    private final Set<UUID> collapsed = new HashSet<>();
    private final CompilerRecordRequest recordRequest = new CompilerRecordRequest();
    private int route = 0, selected = -1, treeOffset, offset;
    private UUID routeId, journeyId;
    private Kind activeKind;
    private boolean checkPending, importPending, importSubmitted;
    private String localStatus = "", lastError = "";
    private boolean down, invalid, dialogVisible;
    private String searchKind = "线路坡度";
    /** Shift-clicked stock identities, kept in click order for one branch confirmation. */
    private final java.util.LinkedHashSet<UUID> selectedTracks = new java.util.LinkedHashSet<>();
    /** Per-stock scroll offset of the branch list panel. */
    private final java.util.Map<UUID, Integer> branchListOffset = new java.util.HashMap<>();
    private int branchListSelected = -1;
    /** Each reference control's own selection state, so callers can resync it after a resize. */
    private final java.util.Map<UIElement, Consumer<String>> selectionSetters = new java.util.IdentityHashMap<>();
    private UIElement searchPopup;
    private float scale = 1, offsetX, offsetY;

    CompilerLayout() {}

    UI build() {
        root.layout(l -> l.widthPercent(100).heightPercent(100));
        at(root, desktop, 0, 0, WIDTH, HEIGHT);
        desktop.setId("lkj_compiler");
        paint(desktop, this::background);
        menus();
        toolbar();
        branchEntry();
        tabs();
        tree();
        table();
        properties();
        branchListing();
        categories();
        dialog();
        refresh();
        return UI.of(
                root,
                List.of(),
                size -> {
                    scale = Math.min(size.width / (float) WIDTH, size.height / (float) HEIGHT);
                    offsetX = (size.width - WIDTH * scale) / 2;
                    offsetY = (size.height - HEIGHT * scale) / 2;
                    desktop.layout(l -> l.left(offsetX).top(offsetY));
                    desktop.transform(t -> t.pivot(0, 0).scale(scale));
                    return size;
                });
    }

    private void background(CompilerPaint p) {
        p.fill(0, 0, WIDTH, HEIGHT, FACE);
        p.fill(0, 0, WIDTH, 20, WHITE);
        p.fill(1306, 20, WIDTH - 1306, 19, WHITE);
        CompilerGlyphs.APPLICATION.draw(p, 0, 0);
        CompilerGlyphs.DOCUMENT.draw(p, 0, 21);
        p.text(
                "LKJ基础数据编制软件2000 版本"
                        + CompilerReference.VERSION
                        + " - ["
                        + project().name()
                        + "]"
                        + "",
                20,
                2,
                BLACK);
        p.line(0, 40, WIDTH, SHADOW);
        p.line(0, 41, WIDTH, WHITE);
        p.line(0, 72, WIDTH, SHADOW);
        p.line(0, 73, WIDTH, WHITE);
        p.frame(0, 74, 160, 623, true);
        p.fill(1, 76, 140, 618, WHITE);
        p.line(168, 657, WIDTH - 168, SHADOW);
        p.line(168, 658, WIDTH - 168, WHITE);
        p.fill(160, 74, 1, 623, WHITE);
        p.fill(165, 74, 1, 623, SHADOW);
        p.fill(740, 96, 1, 561, WHITE);
        p.line(0, 698, WIDTH, SHADOW);
        p.line(0, 699, WIDTH, WHITE);
        String result = status().split("\n", 2)[0];
        while (textWidth(result) > 470 && !result.isEmpty())
            result = result.substring(0, result.length() - 1);
        p.text(
                result,
                880,
                78,
                result.startsWith("操作失败") || result.startsWith("错误") ? 0xffb00000 : BLUE);
    }

    private void menus() {
        String[] labels = {
            "F文件", "Y用户设置", "E数据编辑", "S数据查找", "D数据显示", "V数据编译", "T数据导入", "W窗口", "H帮助"
        };
        int[] xs = {23, 75, 148, 221, 294, 367, 440, 512, 563};
        for (int i = 0; i < labels.length; i++) {
            String label = labels[i];
            button(
                    desktop,
                    "menu_" + i,
                    label,
                    xs[i],
                    21,
                    i >= 7 ? 48 : i == 0 ? 50 : 72,
                    19,
                    false,
                    () -> unavailable(label.substring(1)));
        }
        button(desktop, "minimize", "", 1226, 0, 45, 20, false, () -> unavailable("最小化"))
                .style(
                        style ->
                                style.overlayTexture(
                                        texture(p -> CompilerGlyphs.MINIMIZE.draw(p, 14, 1))));
        button(desktop, "maximize", "", 1271, 0, 44, 20, false, () -> unavailable("窗口尺寸"))
                .style(
                        style ->
                                style.overlayTexture(
                                        texture(p -> CompilerGlyphs.RESTORE.draw(p, 14, 1))));
        button(
                        desktop,
                        "close",
                        "",
                        1315,
                        0,
                        40,
                        20,
                        false,
                        () -> Minecraft.getInstance().screen.onClose())
                .style(
                        style ->
                                style.overlayTexture(
                                        texture(p -> CompilerGlyphs.CLOSE.draw(p, 17, 1))));
        String[] documentActions = {"最小化文档", "还原文档窗口", "关闭文档"};
        CompilerGlyphs.Glyph[] documentGlyphs = {
            CompilerGlyphs.DOCUMENT_MINIMIZE,
            CompilerGlyphs.DOCUMENT_RESTORE,
            CompilerGlyphs.DOCUMENT_CLOSE
        };
        for (int i = 0; i < documentGlyphs.length; i++) {
            int index = i;
            // The reference capture ends partway through the last MDI button.
            button(
                            desktop,
                            "document_window_" + i,
                            "",
                            1306 + 19 * i,
                            21,
                            i == 2 ? 11 : 18,
                            18,
                            false,
                            () -> unavailable(documentActions[index]))
                    .style(
                            style ->
                                    style.overlayTexture(
                                            texture(p -> documentGlyphs[index].draw(p, 0, 0))));
        }
    }

    private void toolbar() {
        String[] names = {"打开", "保存", "剪切", "复制", "粘贴"};
        int[] xs = {3, 28, 62, 92, 122};
        int[] glyphX = {3, 3, 4, 3, 4};
        CompilerGlyphs.Glyph[] glyphs = {
            CompilerGlyphs.OPEN,
            CompilerGlyphs.SAVE,
            CompilerGlyphs.CUT,
            CompilerGlyphs.COPY,
            CompilerGlyphs.PASTE
        };
        for (int i = 0; i < 5; i++) {
            final int icon = i;
            var control =
                    button(
                            desktop,
                            "tool_" + i,
                            "",
                            xs[i],
                            44,
                            22,
                            22,
                            false,
                            () -> unavailable(names[icon]));
            control.style(
                    s -> s.overlayTexture(texture(p -> glyphs[icon].draw(p, glyphX[icon], 3))));
        }
        var separators = new UIElement();
        at(desktop, separators, 0, 43, 150, 26);
        separators.setAllowHitTest(false);
        paint(
                separators,
                p -> {
                    p.fill(53, 1, 1, 24, SHADOW);
                    p.fill(54, 1, 1, 24, WHITE);
                });
        button(desktop, "delete", "删除", 154, 44, 32, 22, true, () -> unavailable("删除记录"));
        button(
                        desktop,
                        "undo",
                        "",
                        188,
                        44,
                        32,
                        22,
                        true,
                        () -> {
                            send(UNDO, null);
                        })
                .style(
                        style ->
                                style.overlayTexture(
                                        texture(p -> p.center("撤消", 0, 5, 32, BLACK))));
        label(desktop, "交路", 229, 48, BLACK);
        input(routeField, "route_number", "", 257, 45, 27, 20, desktop);
        routeField.setTextValidator(s -> s.matches("[0-9]{0,3}"));
        button(desktop, "route_up", "", 285, 45, 14, 10, true, () -> changeRoute(1))
                .style(s -> s.overlayTexture(texture(p -> p.arrow(3, 3, true, BLACK))));
        button(desktop, "route_down", "", 285, 55, 14, 10, true, () -> changeRoute(-1))
                .style(s -> s.overlayTexture(texture(p -> p.arrow(3, 3, false, BLACK))));
        var direction =
                button(
                        desktop,
                        "direction",
                        "",
                        302,
                        45,
                        52,
                        20,
                        true,
                        () -> selectJourney(journeyId, !down));
        direction.style(
                s ->
                        s.overlayTexture(
                                texture(
                                        p -> {
                                            p.fill(304 - 302, 2, 27, 15, SELECT);
                                            p.text(down ? "下行" : "上行", 3, 3, WHITE);
                                            p.arrow(41, 8, false, BLACK);
                                        })));
        button(
                desktop,
                "show_route",
                "显交路",
                357,
                44,
                61,
                23,
                true,
                () -> {
                    try {
                        selectRoute(Integer.parseInt(routeField.getValue()), down);
                    } catch (NumberFormatException ignored) {
                        routeField.setValue(Integer.toString(route), false);
                    }
                });
        button(desktop, "check_up", "上查错", 424, 44, 53, 23, true, () -> unavailable("上查错"));
        button(desktop, "check_down", "下查错", 479, 44, 55, 23, true, () -> unavailable("下查错"));
        var kind =
                button(
                        desktop,
                        "search_kind",
                        "",
                        546,
                        45,
                        95,
                        20,
                        true,
                        () -> searchPopup.setDisplay(!searchPopup.isDisplayed()));
        kind.style(
                s ->
                        s.overlayTexture(
                                texture(
                                        p -> {
                                            p.fill(2, 2, 50, 15, SELECT);
                                            p.text(searchKind, 3, 3, WHITE);
                                            p.arrow(83, 8, false, BLACK);
                                        })));
        button(desktop, "search_previous", "上查", 643, 44, 30, 23, true, () -> search(-1));
        button(desktop, "search_next", "下查", 675, 44, 30, 23, true, () -> search(1));
        searchPopup = new UIElement();
        at(desktop, searchPopup, 546, 65, 95, 200);
        searchPopup.style(s -> s.zIndex(50));
        String[] kinds = {"线路坡度", "区段限速", "股道信息", "车站信息", "坐标突变", "曲线", "桥梁", "隧道", "语音提示", "注释"};
        for (int i = 0; i < kinds.length; i++) {
            String value = kinds[i];
            button(
                    searchPopup,
                    "kind_" + i,
                    value,
                    0,
                    i * 20,
                    95,
                    20,
                    true,
                    () -> {
                        searchKind = value;
                        searchPopup.setDisplay(false);
                    });
        }
        searchPopup.setDisplay(false);

    }

    private void tabs() {
        String[] labels = {"基本信息", "限速信息", "标志信息", "站名站号表", "信号制式", "机务段", "曲线显示"};
        int x = 169;
        for (int i = 0; i < labels.length; i++) {
            String value = labels[i];
            int w = i == 3 ? 72 : i == 5 ? 48 : 59;
            button(
                    desktop,
                    "tab_" + i,
                    value,
                    x,
                    75,
                    w,
                    21,
                    true,
                    () -> {
                        if (recordRequest.pending()) return;
                        if (value.equals("信号制式") || value.equals("机务段")) {
                            message(value, "暂不可用。");
                            return;
                        }
                        activeKind =
                                switch (value) {
                                    case "限速信息" -> Kind.LIMIT;
                                    case "标志信息" -> Kind.SIGNAL;
                                    case "站名站号表" -> Kind.STATION;
                                    case "曲线显示" -> Kind.CURVE;
                                    default -> null;
                                };
                        selected = -1;
                        offset = 0;
                    });
            x += w;
        }
        button(desktop, "tmis", "TMIS站号", 685, 73, 65, 23, true, () -> unavailable("TMIS站号"));
        button(desktop, "track_number", "工务线路号", 781, 73, 81, 23, true, () -> unavailable("工务线路号"));
    }

    private record TreeLine(UUID journeyId, int route, int direction) {}

    private List<TreeLine> treeLines() {
        var lines = new ArrayList<TreeLine>();
        for (var item : project().journeys()) {
            lines.add(new TreeLine(item.id(), item.number(), -1));
            if (!collapsed.contains(item.id())) {
                lines.add(new TreeLine(item.id(), item.number(), 0));
                lines.add(new TreeLine(item.id(), item.number(), 1));
            }
        }
        return lines;
    }

    private void tree() {
        at(desktop, tree, 1, 77, 140, 616);
        tree.setFocusable(true);
        paint(
                tree,
                p -> {
                    p.fill(0, 0, 140, 616, WHITE);
                    var lines = treeLines();
                    treeOffset = Math.min(treeOffset, Math.max(0, lines.size() - 38));
                    for (int row = 0; row < 39 && row + treeOffset < lines.size(); row++) {
                        var item = lines.get(row + treeOffset);
                        int y = row * TREE_ROW_HEIGHT;
                        for (int dy = 0; dy < TREE_ROW_HEIGHT; dy += 2)
                            p.fill(8, y + dy, 1, 1, TREE_GUIDE);
                        if (item.direction >= 0) {
                            // Last child: the vertical guide ends exactly at its branch center.
                            int end = item.direction == 1 ? TREE_CENTER_Y + 1 : TREE_ROW_HEIGHT;
                            for (int dy = 0; dy < end; dy += 2)
                                p.fill(27, y + dy, 1, 1, TREE_GUIDE);
                            for (int dx = 29; dx < 38; dx += 2)
                                p.fill(dx, y + TREE_CENTER_Y, 1, 1, TREE_GUIDE);
                        } else {
                            for (int dx = 12; dx < 19; dx += 2)
                                p.fill(dx, y + TREE_CENTER_Y, 1, 1, TREE_GUIDE);
                            p.fill(4, y + 4, 9, 9, TREE_GUIDE);
                            p.fill(5, y + 5, 7, 7, WHITE);
                            p.line(6, y + TREE_CENTER_Y, 5, BLACK);
                            if (collapsed.contains(item.journeyId)) p.fill(8, y + 6, 1, 5, BLACK);
                        }
                        var glyph =
                                item.journeyId.equals(journeyId) && item.direction == (down ? 1 : 0)
                                        ? CompilerGlyphs.ACTIVE_BRANCH
                                        : CompilerGlyphs.BRANCH;
                        glyph.draw(p, item.direction < 0 ? 19 : 38, y);
                        p.text(
                                item.direction < 0
                                        ? item.route + "号交路"
                                        : item.direction == 0 ? "上行" : "下行",
                                item.direction < 0 ? 40 : 59,
                                y + 2,
                                BLACK);
                    }
                });
        tree.setOverflowVisible(false);
        tree.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    var mouse = tree.getLocalMouse(e.x, e.y);
                    int index =
                            (int) ((mouse.y - tree.getPositionY()) / TREE_ROW_HEIGHT) + treeOffset;
                    var lines = treeLines();
                    if (index >= 0 && index < lines.size()) {
                        var item = lines.get(index);
                        if (item.direction < 0) {
                            if (!collapsed.add(item.journeyId)) collapsed.remove(item.journeyId);
                        } else selectJourney(item.journeyId, item.direction == 1);
                    }
                    tree.focus();
                    e.stopPropagation();
                });
        tree.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    scrollTree(e.deltaY > 0 ? -3 : 3);
                    e.stopPropagation();
                });
        scrollbar(141, 77, 618, true);
    }

    private void table() {
        var header = new UIElement();
        at(desktop, header, 170, 98, 548, 20);
        paint(
                header,
                p -> {
                    p.frame(0, 0, 548, 20, false);
                    String[] titles = tableHeaders();
                    for (int i = 0; i < 7; i++) {
                        p.fill(COLUMNS[i], 0, 1, 20, BLACK);
                        p.centerLarge(titles[i], COLUMNS[i], 2, COLUMNS[i + 1] - COLUMNS[i], BLUE);
                    }
                    p.line(0, 19, 548, BLACK);
                });
        at(desktop, table, 170, 118, 548, 527);
        table.setFocusable(true);
        paint(
                table,
                p -> {
                    p.fill(0, 0, 548, 527, WHITE);
                    var rows = rows();
                    for (int row = 0; row < 31 && row + offset < rows.size(); row++) {
                        int index = row + offset;
                        var data = rows.get(index);
                        int y = row * 17;
                        if (index == selected) p.fill(13, y, 535, 17, SELECT);
                        p.fill(0, y, 12, 17, FACE);
                        if (activeKind == null && data.kind() != Kind.SIGNAL) {
                            for (int col : new int[] {13, 47, 123, 548})
                                p.fill(col, y, 1, 17, GRID);
                            p.text(detailName(data), 50, y + 2,
                                    index == selected ? WHITE : data.kind() == Kind.STATION ? BLUE : BLACK);
                            p.text(detailText(data), 126, y + 2, index == selected ? WHITE : BLACK);
                        } else {
                            for (int col : COLUMNS) p.fill(col, y, 1, 17, GRID);
                            var columns = tableValues(data);
                            for (int col = 0; col < columns.length; col++)
                                p.centerLarge(
                                        columns[col],
                                        COLUMNS[col],
                                        y + 2,
                                        COLUMNS[col + 1] - COLUMNS[col],
                                        index == selected ? WHITE : data.kind() == Kind.SIGNAL ? 0xffff0000 : BLACK);
                        }
                        if (index == selected)
                            for (int i = 0; i < 5; i++)
                                p.fill(3 + i, y + 3 + i, 1, 11 - 2 * i, BLACK);
                        p.line(0, y + 16, 548, GRID);
                    }
                    p.fill(0, 0, 1, 527, BLACK);
                    p.fill(12, 0, 1, 527, BLACK);
                });
        table.setOverflowVisible(false);
        table.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    var mouse = table.getLocalMouse(e.x, e.y);
                    int index = (int) ((mouse.y - table.getPositionY()) / 17) + offset;
                    var rows = rows();
                    var clicked = index >= 0 && index < rows.size() ? trackOf(rows.get(index)) : null;
                    // A plain stock click makes that stock the sole member, so a later Shift click
                    // extends from it. Shift toggles into the existing set without dropping the base.
                    var next = CompilerBranches.clickSelection(
                            List.copyOf(selectedTracks), clicked == null ? null : clicked.id(),
                            e.isShiftDown());
                    selectedTracks.clear();
                    selectedTracks.addAll(next);
                    selectRow(index);
                    table.focus();
                    e.stopPropagation();
                });
        table.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_UP || e.keyCode == GLFW.GLFW_KEY_DOWN) {
                        selectRow(selected + (e.keyCode == GLFW.GLFW_KEY_UP ? -1 : 1));
                        e.stopPropagation();
                    }
                });
        table.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    offset =
                            Math.clamp(
                                    offset + (e.deltaY > 0 ? -3 : 3),
                                    0,
                                    Math.max(0, rows().size() - 31));
                    e.stopPropagation();
                });
        scrollbar(719, 98, 559, false);
    }

    private void scrollbar(int x, int y, int height, boolean treeBar) {
        var bar = new UIElement();
        at(desktop, bar, x, y, 18, height);
        bar.setId(treeBar ? "tree_scrollbar" : "table_scrollbar");
        bar.setFocusable(true);
        int visible = treeBar ? 38 : 31;
        Supplier<CompilerScroll> geometry = () -> CompilerScroll.of(height,
                treeBar ? treeLines().size() : rows().size(), visible, treeBar ? treeOffset : offset);
        java.util.function.IntConsumer setOffset = value -> {
            if (treeBar) treeOffset = value;
            else offset = value;
        };
        boolean[] dragging = {false};
        float[] grab = {0};
        paint(
                bar,
                p -> {
                    p.fill(0, 0, 18, height, 0xfff5f5f5);
                    var scroll = geometry.get();
                    setOffset.accept(scroll.offset());
                    int arrow = scroll.maximum() == 0 ? 0xffb0b0b0 : 0xff606060;
                    p.arrow(5, 6, true, arrow);
                    p.arrow(5, height - 10, false, arrow);
                    p.fill(1, scroll.thumbTop(), 16, scroll.thumbHeight(), 0xffcdcdcd);
                });
        bar.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.button != 0) return;
            var scroll = geometry.get();
            float local = bar.getLocalMouse(e.x, e.y).y - bar.getPositionY();
            bar.focus();
            if (local < CompilerScroll.ARROW) setOffset.accept(scroll.move(-1));
            else if (local >= height - CompilerScroll.ARROW) setOffset.accept(scroll.move(1));
            else if (local >= scroll.thumbTop() && local < scroll.thumbTop() + scroll.thumbHeight()) {
                dragging[0] = scroll.maximum() > 0;
                grab[0] = local - scroll.thumbTop();
                if (dragging[0]) bar.startDrag(bar, IGuiTexture.EMPTY);
            } else setOffset.accept(scroll.move(local < scroll.thumbTop() ? -visible : visible));
            e.stopPropagation();
        });
        bar.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (!dragging[0]) return;
            float local = bar.getLocalMouse(e.x, e.y).y - bar.getPositionY();
            setOffset.accept(geometry.get().drag(local - grab[0]));
            e.stopPropagation();
        });
        bar.addEventListener(UIEvents.DRAG_END, e -> dragging[0] = false);
        bar.addEventListener(UIEvents.MOUSE_UP, e -> dragging[0] = false);
        bar.addEventListener(UIEvents.MOUSE_WHEEL, e -> {
            setOffset.accept(geometry.get().move(e.deltaY > 0 ? -3 : 3));
            e.stopPropagation();
        });
        bar.addEventListener(UIEvents.KEY_DOWN, e -> {
            var scroll = geometry.get();
            int next = switch (e.keyCode) {
                case GLFW.GLFW_KEY_HOME -> 0;
                case GLFW.GLFW_KEY_END -> scroll.maximum();
                case GLFW.GLFW_KEY_UP -> scroll.move(-1);
                case GLFW.GLFW_KEY_DOWN -> scroll.move(1);
                case GLFW.GLFW_KEY_PAGE_UP -> scroll.move(-visible);
                case GLFW.GLFW_KEY_PAGE_DOWN -> scroll.move(visible);
                default -> -1;
            };
            if (next >= 0) { setOffset.accept(next); e.stopPropagation(); }
        });
    }

    private void properties() {
        at(desktop, properties, 741, 98, 614, 559);
        label(properties, "请选择记录查看或编辑属性", 12, 12, SHADOW);
    }

    /**
     * The 支 button sits on the main window, not only inside the edit menu, so the branch workflow
     * is reachable while a stock is selected. Shift-selected stocks are the batch targets.
     */
    private void branchEntry() {
        // The 支 entry lives in the free bottom-right band, right of the category strip and below
        // the properties panel. It must not share a hit area with the tabs or any record control.
        button(desktop, "branch_entry", "支", 1010, 661, 34, 32, true, this::openBranchDialog);
        button(desktop, "branch_list_open", "支线列表", 1050, 661, 90, 32, true, this::focusBranchListing);
        button(desktop, "branch_tab", "支线", 1146, 661, 60, 32, true, this::openBranchDialog);
        label(desktop, "选中股道后可用", 1212, 669, BLUE);
    }

    /**
     * Per-stock branch list on the selected stock's right-hand area. Each row belongs to that one
     * stock and can be edited or deleted in place; the hidden 00 default is never shown.
     */
    /**
     * Per-stock branch list, docked in the right column below the compacted form. It owns its own
     * band (DOCK_Y..DOCK_Y+DOCK_HEIGHT), so it never covers the form fields, pagination, save or
     * delete, and it only appears for a stock-related selection.
     */
    private void branchListing() {
        at(desktop, branchList, 741, 98 + DOCK_Y, 614, DOCK_HEIGHT);
        branchList.setFocusable(true);
        branchList.setDisplay(false);
        paint(branchList, p -> {
            var stock = branchStock();
            int visible = branchVisibleRows();
            p.frame(0, 0, 596, DOCK_HEIGHT, true);
            p.fill(1, 1, 594, 18, 0xffe8e8e8);
            if (stock == null) {
                p.text("支线：选中股道后显示该股道支线", 6, 4, SHADOW);
                return;
            }
            var items = CompilerBranches.rows(project(), stock);
            p.text(fit("股道 " + stock.number() + " 道 " + stock.name() + " 支线", 470), 6, 4, BLACK);
            if (items.isEmpty()) {
                p.text("暂无支线；点「支」新增（00 本线记录隐藏）。", 6, 24, SHADOW);
                return;
            }
            int start = branchWindowStart(items.size(), stock);
            for (int slot = 0; slot < visible && start + slot < items.size(); slot++) {
                int index = start + slot;
                int y = 22 + slot * 24;
                if (index == branchListSelected) p.fill(3, y, 560, 22, SELECT);
                p.text(fit(CompilerBranches.rowText(project(), stock, items.get(index)), 470),
                        8, y + 3, index == branchListSelected ? WHITE : BLACK);
                p.text("改", 512, y + 3, index == branchListSelected ? WHITE : BLUE);
                p.text("删", 540, y + 3, index == branchListSelected ? WHITE : 0xffb00000);
            }
        });
        branchList.setOverflowVisible(false);
        branchList.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            var stock = branchStock();
            if (stock == null) return;
            var items = CompilerBranches.rows(project(), stock);
            int start = branchWindowStart(items.size(), stock);
            float localY = branchList.getLocalMouse(e.x, e.y).y - branchList.getPositionY();
            int slot = (int) ((localY - 22) / 24);
            if (slot < 0 || slot >= branchVisibleRows() || start + slot >= items.size()) return;
            var choice = items.get(start + slot);
            branchListSelected = start + slot;
            float localX = branchList.getLocalMouse(e.x, e.y).x - branchList.getPositionX();
            if (localX >= 532) {
                confirm("删除支线", "删除后检查会指出相关无效引用。",
                        () -> sendBranchEdit("delete", stock.id(), choice.id().toString()));
            } else {
                branchDialog(stock.id().toString(), choice.id().toString());
            }
            e.stopPropagation();
        });
        // A real scrollbar over this stock's own list, matching the table/tree bars.
        var bar = new UIElement();
        at(branchList, bar, 596, 20, 18, DOCK_HEIGHT - 22);
        bar.setId("branch_scrollbar");
        bar.setFocusable(true);
        boolean[] dragging = {false};
        float[] grab = {0};
        Supplier<CompilerScroll> geometry = () -> {
            var stock = branchStock();
            int total = stock == null ? 0 : CompilerBranches.rows(project(), stock).size();
            return CompilerScroll.of(DOCK_HEIGHT - 22, total, branchVisibleRows(),
                    stock == null ? 0 : branchListOffset.getOrDefault(stock.id(), 0));
        };
        java.util.function.IntConsumer setOffset = value -> {
            var stock = branchStock();
            if (stock != null) branchListOffset.put(stock.id(), value);
        };
        paint(bar, p -> {
            p.fill(0, 0, 18, DOCK_HEIGHT - 22, 0xfff5f5f5);
            var scroll = geometry.get();
            setOffset.accept(scroll.offset());
            int arrow = scroll.maximum() == 0 ? 0xffb0b0b0 : 0xff606060;
            p.arrow(5, 6, true, arrow);
            p.arrow(5, DOCK_HEIGHT - 32, false, arrow);
            p.fill(1, scroll.thumbTop(), 16, scroll.thumbHeight(), 0xffcdcdcd);
        });
        bar.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            var scroll = geometry.get();
            float local = bar.getLocalMouse(e.x, e.y).y - bar.getPositionY();
            if (local < CompilerScroll.ARROW) setOffset.accept(scroll.move(-1));
            else if (local >= DOCK_HEIGHT - 22 - CompilerScroll.ARROW) setOffset.accept(scroll.move(1));
            else if (local >= scroll.thumbTop() && local < scroll.thumbTop() + scroll.thumbHeight()) {
                dragging[0] = scroll.maximum() > 0;
                grab[0] = local - scroll.thumbTop();
                if (dragging[0]) bar.startDrag(bar, IGuiTexture.EMPTY);
            } else setOffset.accept(scroll.move(local < scroll.thumbTop() ? -branchVisibleRows() : branchVisibleRows()));
            e.stopPropagation();
        });
        bar.addEventListener(UIEvents.DRAG_SOURCE_UPDATE, e -> {
            if (!dragging[0]) return;
            float local = bar.getLocalMouse(e.x, e.y).y - bar.getPositionY();
            setOffset.accept(geometry.get().drag(local - grab[0]));
            e.stopPropagation();
        });
        bar.addEventListener(UIEvents.DRAG_END, e -> dragging[0] = false);
        bar.addEventListener(UIEvents.MOUSE_UP, e -> dragging[0] = false);
        bar.addEventListener(UIEvents.MOUSE_WHEEL, e -> {
            setOffset.accept(geometry.get().move(e.deltaY > 0 ? -1 : 1));
            e.stopPropagation();
        });
    }

    /** Focus the docked list for the selected stock instead of opening a separate window. */
    private void focusBranchListing() {
        if (branchStock() == null) {
            message("支线列表", "请先选中一条股道记录（或该股道的支线记录）。");
            return;
        }
        branchList.setDisplay(true);
        branchList.focus();
    }

    /** The stock whose independent list is docked; only stock-related selections qualify. */
    private LkjData.Track branchStock() {
        return selected >= 0 && selected < rows().size() ? trackOf(rows().get(selected)) : null;
    }

    /** Rows that fit the dock band without scrolling. */
    private static int branchVisibleRows() {
        return Math.max(1, (DOCK_HEIGHT - 24) / 24);
    }

    private int branchWindowStart(int size, LkjData.Track stock) {
        return CompilerBranches.windowStart(size, branchListOffset.getOrDefault(stock.id(), 0),
                branchVisibleRows());
    }

    private void categories() {
        String[] names = {
            "进出", "出", "进", "通", "预", "容", "分割", "2预", "车", "股", "股扩", "坡", "语", "突变", "区段", "曲",
            "桥", "隧", "道口", "分相", "地面", "支线", "交路", "调头", "标", "注释", "结束", "支扩", "点", "GPS", "预"
        };
        int[] ends = {
            203, 227, 251, 275, 298, 321, 352, 377, 398, 420, 454, 474, 498, 531, 563, 587, 611,
            635, 668, 698, 730, 760, 789, 820, 845, 877, 909, 936, 956, 980, 1004
        };
        int x = 170;
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            int width = ends[i] - x;
            button(
                            desktop,
                            "record_type_" + i,
                            "",
                            x,
                            661,
                            width,
                            32,
                            true,
                            () -> unavailable("记录类型：" + name))
                    .style(
                            s ->
                                    s.overlayTexture(
                                            texture(p -> p.centerLarge(name, 0, 7, width, BLACK))));
            x += width;
        }
    }

    private void dialog() {
        at(desktop, dialog, 0, 0, WIDTH, HEIGHT);
        dialog.style(s -> s.zIndex(100));
        dialog.setDisplay(false);
    }

    private void unavailable(String title) {
        if (recordRequest.pending()) return;
        switch (title) {
            case "文件" -> fileMenu();
            case "用户设置" -> message("用户设置", "工作盘输出目录请在文件菜单中设置。");
            case "打开" -> pathDialog("打开工程", path(), v -> send(OPEN, null, v));
            case "保存" -> send(SAVE, null);
            case "数据编译" -> compileMenu();
            case "上查错", "下查错" -> send(CHECK, null);
            case "数据导入" -> beginImport();
            case "数据编辑" -> editMenu();
            case "数据查找", "数据显示" -> message(title, "暂不可用。");
            case "删除记录" -> {
                if (selected >= 0 && selected < rows().size()) {
                    var row = rows().get(selected);
                    confirm(
                            "删除记录",
                            "删除后相关引用由检查定位。",
                            () -> send(DELETE, routeId, row.kind().name(), "" + row.index()));
                }
            }
            case "帮助" ->
                    message(
                            "编制流程",
                            "新建/打开 → 导入时选择线路与起止站 → 核对上下行记录 → 保存、检查、编译。\n"
                                    + "导入新增交路，保留工程其他交路；编译输出工程全部交路。\n"
                                    + "编译先保存当前快照，检查失败保留旧输出。\n"
                                    + "公里标单位km，位置/长度m，坡度‰，限速km/h。");
            default -> {
                if (title.startsWith("记录类型：")) {
                    String category = title.substring(5);
                    var kind = switch (category) {
                        case "出", "进", "通" -> Kind.SIGNAL;
                        case "车" -> Kind.STATION;
                        case "股" -> Kind.TRACK;
                        case "坡" -> Kind.GRADE;
                        case "突变" -> Kind.MILEAGE;
                        case "区段" -> Kind.LIMIT;
                        case "曲" -> Kind.CURVE;
                        case "桥", "隧", "道口" -> Kind.FACILITY;
                        case "分相" -> Kind.NEUTRAL;
                        case "支线" -> Kind.CONNECTION;
                        case "交路" -> Kind.ROUTE;
                        default -> null;
                    };
                    String subtype = switch (category) {
                        case "出" -> "EXIT";
                        case "进" -> "ENTRY";
                        case "通" -> "BLOCK";
                        case "桥" -> "BRIDGE";
                        case "隧" -> "TUNNEL";
                        case "道口" -> "CROSSING";
                        default -> "";
                    };
                    if (kind != null) newRecord(kind, subtype);
                    else message(title, "暂不可用。");
                } else message(title, "暂不可用。");
            }
        }
    }

    boolean dismissDialog() {
        if (!dialogVisible) return false;
        dialogVisible = false;
        dialog.setDisplay(false);
        return true;
    }

    private void selectRoute(int value, boolean down) {
        var matches = project().journeys().stream().filter(r -> r.number() == value).toList();
        if (matches.size() != 1) {
            if (matches.size() > 1) message("交路号重复", "请从交路树选择具体交路，并在数据编辑中修正重复号码。");
            return;
        }
        selectJourney(matches.getFirst().id(), down);
    }

    private void selectJourney(UUID id, boolean down) {
        if (recordRequest.pending()) return;
        var journey = project().journey(id).orElse(null);
        if (journey == null) return;
        journeyId = journey.id();
        route = journey.number();
        routeId = journey.routeId(down ? LkjData.LineDirection.DOWN : LkjData.LineDirection.UP);
        this.down = down;
        routeField.setValue(Integer.toString(route), false);
        selected = -1;
        offset = 0;
        selectedTracks.clear();
        properties.clearAllChildren();
        properties.setDisplay(true);
        if (routeId == null) label(properties, (down ? "下行" : "上行") + "资料尚未编制", 12, 12, SHADOW);
    }

    private void changeRoute(int delta) {
        int number = route;
        try {
            number = Integer.parseInt(routeField.getRawText());
        } catch (NumberFormatException ignored) {
            /* Restore the last usable route number. */
        }
        selectRoute(Math.max(0, Math.min(999, number + delta)), down);
    }

    private void selectRow(int value) {
        if (recordRequest.pending()) return;
        if (rows().isEmpty()) return;
        selected = Math.clamp(value, 0, rows().size() - 1);
        if (selected < offset) offset = selected;
        else if (selected >= offset + 31) offset = selected - 30;
        form(rows().get(selected));
        branchList.setDisplay(branchStock() != null);
    }

    private void search(int direction) {
        var rows = rows();
        for (int i = 1; i <= rows.size(); i++) {
            int at = Math.floorMod(selected + direction * i, rows.size());
            if (detailName(rows.get(at)).equals(searchKind)) {
                selectRow(at);
                offset = Math.max(0, at - 15);
                return;
            }
        }
    }

    private void scrollTree(int delta) {
        treeOffset = Math.clamp(treeOffset + delta, 0, Math.max(0, treeLines().size() - 38));
    }

    private static void input(
            TextField field,
            String id,
            String value,
            int x,
            int y,
            int w,
            int h,
            UIElement parent) {
        at(parent, field, x, y, w, h);
        field.setId(id);
        field.setValue(value, false);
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

    private static void label(UIElement parent, String text, int x, int y, int color) {
        var label = new UIElement();
        at(parent, label, x, y, text.length() * 12 + 5, 16);
        label.setAllowHitTest(false);
        paint(label, p -> p.text(text, 0, 0, color));
    }

    private static UIElement button(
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
        at(parent, control, x, y, w, h);
        control.setId(id);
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

    /** LDLib clips child contents, but a custom background texture needs its own clip. */
    private static final class ClippedPanel extends UIElement {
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

    private static void at(UIElement parent, UIElement child, int x, int y, int w, int h) {
        child.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(x).top(y).width(w).height(h));
        parent.addChild(child);
    }

    private static void paint(UIElement element, Consumer<CompilerPaint> draw) {
        element.style(s -> s.backgroundTexture(texture(draw)));
    }

    private static IGuiTexture texture(Consumer<CompilerPaint> draw) {
        return (g, mx, my, x, y, w, h, tick) -> {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            draw.accept(new CompilerPaint(g));
            g.pose().popPose();
        };
    }

    private LkjData.Project project() {
        return LkjWorkspaceClient.project;
    }

    private List<Row> rows() {
        return CompilerRows.ordered(project(), routeId, activeKind);
    }

    private LkjData.Route currentRoute() {
        return project().routes().stream().filter(r -> r.id().equals(routeId)).findFirst().orElse(null);
    }

    private String path() {
        return LkjWorkspaceClient.view == null
                ? "lkj/default/project.nbt"
                : LkjWorkspaceClient.view.projectPath();
    }

    private String directory() {
        return LkjWorkspaceClient.view == null
                ? "lkj/default/output"
                : LkjWorkspaceClient.view.directory();
    }

    private String status() {
        return !localStatus.isEmpty()
                ? localStatus
                : LkjWorkspaceClient.view == null ? "等待服务端" : LkjWorkspaceClient.view.status();
    }

    private void send(LkjWorkspacePackets.Operation op, UUID target, String... values) {
        if (recordRequest.pending()) return;
        localStatus = "";
        if (op == EDIT || op == DELETE || op == UNDO) {
            if (recordRequest.submit(() -> LkjWorkspaceClient.action(op, target, values))) {
                // Preserve the draft for a failed request, but withdraw its stale indices.
                properties.setDisplay(false);
                localStatus = "正在处理记录…";
            }
            return;
        }
        if (op == CHECK) checkPending = true;
        if (op == IMPORT) importSubmitted = true;
        LkjWorkspaceClient.action(op, target, values);
    }

    private void fileMenu() {
        var panel = modal("文件", 440, 300);
        button(panel, "file_new", "新建工程", 25, 45, 180, 32, this::newProject);
        button(
                panel,
                "file_open",
                "打开工程",
                230,
                45,
                180,
                32,
                () -> pathDialog("打开工程", path(), v -> send(OPEN, null, v)));
        button(
                panel,
                "file_save",
                "保存工程",
                25,
                95,
                180,
                32,
                () -> {
                    dismissDialog();
                    send(SAVE, null);
                });
        button(
                panel,
                "file_save_as",
                "另存工程",
                230,
                95,
                180,
                32,
                () -> pathDialog("保存工程", path(), v -> send(SAVE, null, v)));
        button(
                panel,
                "file_output",
                "输出目录",
                25,
                145,
                180,
                32,
                () -> pathDialog("盘内输出目录", directory(), v -> send(OUTPUT, null, v)));
        button(panel, "file_return", "返回", 230, 225, 180, 32, this::dismissDialog);
    }

    private void compileMenu() {
        var panel = modal("数据编译", 420, 230);
        button(
                panel,
                "menu_check",
                "检查工程",
                30,
                55,
                160,
                32,
                () -> {
                    dismissDialog();
                    send(CHECK, null);
                });
        button(
                panel,
                "menu_compile",
                "保存并编译",
                220,
                55,
                170,
                32,
                () -> {
                    dismissDialog();
                    send(COMPILE, null);
                });
        label(panel, "检查全部交路及其可选连接。", 25, 112, BLACK);
        label(panel, "编译先保存当前快照，错误保留旧输出。", 25, 137, BLACK);
        button(panel, "compile_return", "返回", 150, 175, 120, 30, this::dismissDialog);
    }

    private void editMenu() {
        var panel = modal("数据编辑", 510, 330);
        button(panel, "edit_journey", "当前交路属性", 25, 50, 220, 32, () -> {
            var routeRow = LkjProjectEdits.rows(project(), routeId).stream()
                    .filter(row -> row.kind() == Kind.ROUTE).findFirst();
            dismissDialog();
            routeRow.ifPresent(this::form);
        });
        button(panel, "edit_new_journey", "新增交路", 265, 50, 220, 32,
                () -> { dismissDialog(); newRecord(Kind.ROUTE); });
        button(panel, "edit_connection", "新增分支分区", 25, 105, 220, 32,
                () -> { dismissDialog(); newRecord(Kind.CONNECTION); });
        button(panel, "edit_choice", "新增支线/侧线选项", 265, 105, 220, 32,
                () -> { dismissDialog(); newRecord(Kind.CHOICE); });
        button(panel, "edit_correction", "新增校正点", 25, 160, 220, 32,
                () -> { dismissDialog(); newRecord(Kind.CORRECTION); });
        button(panel, "edit_combination", "支线与侧线组合", 265, 160, 220, 32,
                () -> { dismissDialog(); newRecord(Kind.COMBINATION); });
        // 支 entry: the confirmed branch target binds to every Shift-selected stock.
        button(panel, "edit_branch", "支线（支）", 25, 215, 460, 32,
                () -> { dismissDialog(); openBranchDialog(); });
        button(panel, "edit_return", "返回", 355, 278, 130, 32, this::dismissDialog);
    }

    private void newProject() {
        var panel = modal("新建工程", 570, 260);
        label(panel, "工程名称", 25, 52, BLACK);
        var name = input(panel, "project_name", "新建工程", 155, 45, 380, 28);
        label(panel, "盘内工程路径", 25, 104, BLACK);
        var path = input(panel, "project_path", path(), 155, 97, 380, 28);
        button(
                panel,
                "new_confirm",
                "新建",
                305,
                195,
                100,
                30,
                () -> {
                    send(NEW, null, name.getValue(), path.getValue());
                    dismissDialog();
                });
        button(panel, "new_cancel", "取消", 430, 195, 100, 30, this::dismissDialog);
    }

    private void pathDialog(String title, String current, Consumer<String> accept) {
        var panel = modal(title, 620, 210);
        label(panel, "工作盘内相对路径", 25, 50, BLACK);
        var field = input(panel, "path", current, 25, 78, 570, 30);
        button(
                panel,
                "path_confirm",
                "确定",
                350,
                150,
                110,
                30,
                () -> {
                    accept.accept(field.getValue());
                    dismissDialog();
                });
        button(panel, "path_cancel", "取消", 480, 150, 110, 30, this::dismissDialog);
    }

    private String stationNumber(UUID id) {
        return project().stations().stream()
                .filter(s -> s.id().equals(id))
                .map(s -> "" + s.number())
                .findFirst()
                .orElse("");
    }

    private static final class ImportDraft {
        String upLine = "", downLine = "", start = "", end = "", up = "", down = "", name = "";
    }

    private void beginImport() {
        importPending = true;
        send(IMPORT_OPTIONS, null);
    }

    private void importDialog(ImportDraft draft) {
        var options = LkjWorkspaceClient.view == null ? List.<cn.kycraft.kuayue.interlocking.survey.LkjSurveyImport.ImportOption>of()
                : LkjWorkspaceClient.view.importOptions();
        if (options.isEmpty()) {
            message("导入当前测绘文件", "没有可导入的完整路线。请先保存线路、车站及相连的上下行测绘资料。");
            return;
        }
        var panel = modal("导入当前测绘文件", 1000, 570);
        label(panel, "选择线路、起止站和上下行实际路线，建立一个新交路。", 24, 42, BLACK);
        label(panel, "上行线路", 24, 85, BLACK);
        label(panel, "下行线路", 510, 85, BLACK);
        var upLines = options.stream().filter(option -> option.direction() == LkjData.LineDirection.UP)
                .map(option -> new ReferenceOption(option.lineId().toString(), option.lineName())).distinct().toList();
        var downLines = options.stream().filter(option -> option.direction() == LkjData.LineDirection.DOWN)
                .map(option -> new ReferenceOption(option.lineId().toString(), option.lineName())).distinct().toList();
        referenceField(panel, "import_up_line", draft.upLine, upLines, 24, 106, 460, 27,
                value -> { draft.upLine = value; draft.start = draft.end = draft.up = draft.down = ""; importDialog(draft); });
        referenceField(panel, "import_down_line", draft.downLine, downLines, 510, 106, 460, 27,
                value -> { draft.downLine = value; draft.down = ""; importDialog(draft); });
        var upper = options.stream().filter(option -> option.direction() == LkjData.LineDirection.UP
                && option.lineId().toString().equals(draft.upLine)).toList();
        label(panel, "上行起始站", 24, 157, BLACK);
        label(panel, "上行终到站", 510, 157, BLACK);
        referenceField(panel, "import_start", draft.start,
                upper.stream().map(option -> new ReferenceOption(option.startStationId().toString(), option.startStationName())).distinct().toList(),
                24, 178, 460, 27,
                value -> { draft.start = value; draft.end = draft.up = draft.down = ""; importDialog(draft); });
        referenceField(panel, "import_end", draft.end,
                upper.stream().filter(option -> option.startStationId().toString().equals(draft.start))
                        .map(option -> new ReferenceOption(option.endStationId().toString(), option.endStationName())).distinct().toList(),
                510, 178, 460, 27,
                value -> { draft.end = value; draft.up = draft.down = ""; importDialog(draft); });
        label(panel, "上行路线", 24, 229, BLACK);
        label(panel, "下行路线（反向起止站）", 510, 229, BLACK);
        var upPaths = upper.stream().filter(option -> option.startStationId().toString().equals(draft.start)
                        && option.endStationId().toString().equals(draft.end))
                .map(option -> new ReferenceOption(option.id().toString(), option.pathName() + " · " + number(option.length()) + "m")).toList();
        var downPaths = options.stream().filter(option -> option.direction() == LkjData.LineDirection.DOWN
                        && option.lineId().toString().equals(draft.downLine)
                        && option.startStationId().toString().equals(draft.end) && option.endStationId().toString().equals(draft.start))
                .map(option -> new ReferenceOption(option.id().toString(), option.pathName() + " · " + number(option.length()) + "m")).toList();
        referenceField(panel, "import_up_path", draft.up, upPaths, 24, 250, 460, 27, value -> draft.up = value);
        referenceField(panel, "import_down_path", draft.down, downPaths, 510, 250, 460, 27, value -> draft.down = value);
        label(panel, "新交路名称", 24, 312, BLACK);
        var name = input(panel, "import_name", draft.name, 160, 305, 810, 28);
        name.addEventListener(UIEvents.TICK, event -> draft.name = name.getValue());
        label(panel, "两行分别读取所选实际路线，既有交路与人工编辑保留。", 24, 370, BLACK);
        label(panel, "编译时检查并导出工程全部交路，无需再次选择起止站。", 24, 398, BLACK);
        var error = new UIElement();
        at(panel, error, 24, 444, 940, 24);
        String[] problem = {""};
        paint(error, p -> p.text(problem[0], 0, 0, 0xffb00000));
        button(panel, "import_confirm", "建立交路", 710, 510, 120, 32, () -> {
            if (draft.up.isBlank() || draft.down.isBlank()) {
                problem[0] = "请选择上下行的完整路线。";
                return;
            }
            send(IMPORT, null, draft.up, draft.down, name.getValue());
            dismissDialog();
        });
        button(panel, "import_cancel", "取消", 850, 510, 120, 32, this::dismissDialog);
    }

    private record ReferenceOption(String id, String label) {}

    private Supplier<String> referenceField(
            UIElement parent, String id, String value, List<ReferenceOption> options,
            int x, int y, int w, int h) {
        return referenceField(parent, id, value, options, x, y, w, h, ignored -> {});
    }

    /** Filtering changes the candidate list; only picking an explicit object changes the value. */
    private Supplier<String> referenceField(
            UIElement parent, String id, String value, List<ReferenceOption> options,
            int x, int y, int w, int h, Consumer<String> changed) {
        String[] selectedId = {value};
        var popup = new UIElement();
        int popupHeight = 204;
        at(parent, popup, x, y + h, w, popupHeight);
        popup.style(style -> style.zIndex(60));
        paint(popup, p -> p.frame(0, 0, w, popupHeight, false));
        var filter = input(popup, id + "_filter", "", 4, 4, w - 8, 25);
        var results = new UIElement();
        at(popup, results, 3, 33, w - 6, 168);
        int[] page = {0};
        String[] previous = {null};
        Runnable redraw = () -> {
            results.clearAllChildren();
            String query = filter.getValue().strip().toLowerCase(java.util.Locale.ROOT);
            var matches = options.stream().filter(option -> option.label().toLowerCase(java.util.Locale.ROOT).contains(query)).toList();
            page[0] = Math.clamp(page[0], 0, Math.max(0, matches.size() - 7));
            for (int i = 0; i < 7 && page[0] + i < matches.size(); i++) {
                var option = matches.get(page[0] + i);
                button(results, id + "_option_" + i, fit(option.label(), w - 14), 0, i * 24, w - 6, 24, false,
                        () -> {
                            selectedId[0] = option.id();
                            popup.setDisplay(false);
                            changed.accept(option.id());
                        });
            }
            if (matches.isEmpty()) label(results, "没有匹配对象", 5, 5, SHADOW);
        };
        filter.addEventListener(UIEvents.TICK, event -> {
            if (!filter.getValue().equals(previous[0])) {
                previous[0] = filter.getValue();
                page[0] = 0;
                redraw.run();
            }
        });
        results.addEventListener(UIEvents.MOUSE_WHEEL, event -> {
            page[0] += event.deltaY > 0 ? -3 : 3;
            redraw.run();
            event.stopPropagation();
        });
        var control = button(parent, id, "", x, y, w, h, () -> {
            popup.setDisplay(!popup.isDisplayed());
            if (popup.isDisplayed()) { redraw.run(); filter.focus(); }
        });
        paint(control, p -> {
            p.frame(0, 0, w, h, true);
            String text = options.stream().filter(option -> option.id().equals(selectedId[0]))
                    .map(ReferenceOption::label).findFirst()
                    .orElse(selectedId[0].isBlank() ? "请选择…" : "引用已失效，请重新选择");
            p.text(fit(text, w - 25), 5, (h - 14) / 2, BLACK);
            p.arrow(w - 17, h / 2, false, BLACK);
        });
        popup.setDisplay(false);
        // The control owns its selection state, so a caller that recomputes the candidate list must
        // be able to push the resolved identity back in; returning only a getter left it stale.
        control.setId(id);
        selectionSetters.put(control, next -> {
            selectedId[0] = next == null ? "" : next;
            if (popup.isDisplayed()) redraw.run();
        });
        return () -> selectedId[0];
    }

    private UIElement referenceControl(UIElement parent, String id) {
        for (var child : parent.getChildren()) if (id.equals(child.getId())) return child;
        return null;
    }

    /** Push a resolved identity into a reference control without reopening its popup. */
    private void setReference(UIElement control, String value) {
        var setter = selectionSetters.get(control);
        if (setter != null) setter.accept(value);
    }

    private static String fit(String text, int width) {
        if (textWidth(text) <= width) return text;
        while (!text.isEmpty() && textWidth(text + "…") > width) text = text.substring(0, text.length() - 1);
        return text + "…";
    }

    private String signalLabel(UUID id) {
        var current = currentRoute();
        if (current == null || id == null) return "未关联";
        return current.signals().stream().filter(signal -> signal.id().equals(id))
                .map(CompilerLayout::signalDescription)
                .findFirst().orElse("引用已失效");
    }

    private static String signalDescription(LkjData.Signal signal) {
        return signal.number() + " · " + chinese(signal.kind().name()) + " · " + number(signal.at())
                + "m · " + signal.id().toString().substring(0, 8);
    }

    private String signalLabel(String id) {
        try { return signalLabel(UUID.fromString(id)); }
        catch (IllegalArgumentException ignored) { return "未关联"; }
    }

    private String choiceLabel(String id) {
        var current = currentRoute();
        if (current == null) return "未关联";
        return current.connections().stream().flatMap(connection -> connection.choices().stream())
                .filter(choice -> choice.id().toString().equals(id)).map(choice -> choice.number() + " " + choice.name())
                .findFirst().orElse("未关联");
    }

    private String routeLabel(String id) {
        return project().routes().stream().filter(target -> target.id().toString().equals(id))
                .map(target -> project().journeyFor(target.id()).map(journey -> journey.number() + "号交路 ").orElse("")
                        + (target.lineDirection() == LkjData.LineDirection.UP ? "上行 " : "下行 ") + target.name())
                .findFirst().orElse("未关联");
    }

    private String trackLabel(String id) {
        for (var route : project().routes())
            for (var track : route.tracks())
                if (track.id().toString().equals(id)) return track.number() + "道 " + track.name();
        return "股道引用已失效";
    }

    private LkjData.Track track(String id) {
        for (var route : project().routes())
            for (var track : route.tracks())
                if (track.id().toString().equals(id)) return track;
        return null;
    }

    /** The stock a record row describes or belongs to, for Shift selection and the 支 button. */
    private LkjData.Track trackOf(Row row) {
        var current = currentRoute();
        if (current == null) return null;
        if (row.kind() == Kind.TRACK && row.index() >= 0 && row.index() < current.tracks().size())
            return current.tracks().get(row.index());
        if (row.kind() == Kind.BRANCH) return track(row.values().getFirst());
        return null;
    }

    /** The 支 button acts on the Shift-selected stocks, or on the currently selected record. */
    private void openBranchDialog() {
        var selectedRow = selected >= 0 && selected < rows().size() ? rows().get(selected) : null;
        var fallback = selectedRow == null ? null : trackOf(selectedRow);
        if (selectedTracks.isEmpty() && fallback == null) {
            message("支线配置", "请先选中一条股道记录，或用 Shift 多选股道后再进入支线。");
            return;
        }
        // A single selected stock edits its own branch row when one is highlighted; otherwise the
        // dialog adds a new target that binds to every Shift-selected stock at once.
        if (selectedTracks.size() <= 1) {
            String trackId = selectedTracks.isEmpty()
                    ? fallback.id().toString()
                    : selectedTracks.getFirst().toString();
            String choiceId =
                    selectedRow != null && selectedRow.kind() == Kind.BRANCH
                            && selectedRow.values().getFirst().equals(trackId)
                            ? selectedRow.values().get(1) : "";
            branchDialog(trackId, choiceId);
            return;
        }
        branchDialog(selectedTracks.getFirst().toString(), "");
    }

    /**
     * The 支 dialog. Shift-selected stocks each receive the same confirmed target in one atomic
     * request; every stock keeps its own branch list afterwards.
     */
    private void branchDialog(String trackId, String choiceId) {
        var track = track(trackId);
        var panel = modal(choiceId.isBlank() ? "新增支线" : "编辑支线", 940, 510);
        if (track == null) {
            label(panel, "请先在股道记录中选择一条股道。", 25, 60, BLACK);
            button(panel, "branch_return", "返回", 400, 400, 120, 32, this::dismissDialog);
            return;
        }
        var current = choiceId.isBlank()
                ? null
                : LkjBranchEdits.positive(project(), track.id()).stream()
                        .filter(choice -> choice.id().toString().equals(choiceId))
                        .findFirst()
                        .orElse(null);
        var target = current == null ? null : project().route(current.routeId()).orElse(null);
        String[] number = {current == null ? "" : Integer.toString(current.number())};
        String[] journey = {
            target == null
                    ? ""
                    : project().journeyFor(target.id())
                            .map(j -> Integer.toString(j.number()))
                            .orElseGet(() -> Integer.toString(target.number()))
        };
        String[] direction = {target == null ? (down ? "DOWN" : "UP") : target.lineDirection().name()};
        String[] signal = {current == null ? "" : signalIdOf(current, track)};
        var stocks = branchSelection(track);
        label(panel, "来源股道：" + stocks.stream().map(id -> trackLabel(id.toString()))
                .collect(java.util.stream.Collectors.joining("、")), 24, 38, BLACK);
        label(panel, "支线号（正数；00 本线记录由软件自动保留，不在此填写）", 24, 78, BLACK);
        var numberField = input(panel, "branch_number", number[0], 620, 72, 120, 26);
        numberField.setTextValidator(text -> text.matches("[0-9]{1,4}"));
        // Cross-stock repeats are only a hint, shown right under the number as it is typed.
        var hint = new UIElement();
        at(panel, hint, 24, 98, 880, 18);
        String[] hintText = {""};
        paint(hint, p -> p.text(hintText[0], 0, 0, 0xffa06000));
        label(panel, "目标交路号", 24, 124, BLACK);
        var journeyField = input(panel, "branch_journey", journey[0], 620, 118, 120, 26);
        journeyField.setTextValidator(text -> text.matches("[0-9]{0,3}"));
        label(panel, "目标行别（默认当前行别，可切换）", 24, 170, BLACK);
        var directionField = choice(panel, "branch_direction", direction[0], List.of("DOWN", "UP"),
                620, 164, 120, 26);
        label(panel, "目标出站信号机", 24, 216, BLACK);
        var candidates = new ArrayList<ReferenceOption>();
        var signalField = referenceField(panel, "branch_signal", signal[0], candidates,
                620, 210, 300, 26, value -> signal[0] = value);
        var problem = new UIElement();
        at(panel, problem, 24, 384, 880, 30);
        String[] message = {""};
        paint(problem, p -> p.text(message[0], 0, 0, 0xffb00000));
        // Candidate changes keep a still-valid choice, otherwise default only from the source
        // stock's unique same-named target, and clear when several share that name.
        String[] previous = {null};
        panel.addEventListener(UIEvents.TICK, event -> {
            number[0] = numberField.getValue();
            journey[0] = journeyField.getValue();
            direction[0] = directionField.get();
            signal[0] = signalField.get();
            int typed = -1;
            try {
                typed = Integer.parseInt(number[0].strip());
            } catch (RuntimeException notANumber) {
                /* reported on confirm */
            }
            hintText[0] = CompilerBranches.numberHint(project(), track, number[0]);
            String key = journey[0] + "/" + direction[0] + "/" + track.id();
            if (key.equals(previous[0])) return;
            previous[0] = key;
            var resolved = new ArrayList<CompilerBranches.Candidate>();
            int wanted = -1;
            LkjData.LineDirection line = null;
            try {
                wanted = Integer.parseInt(journey[0].strip());
                line = LkjData.LineDirection.valueOf(direction[0]);
                resolved.addAll(CompilerBranches.candidates(project(), track, wanted, line));
            } catch (RuntimeException ignored) {
                /* Invalid input keeps the list empty and is reported on confirm. */
            }
            // The displayed popup reads this live list, so replacing its contents is enough to
            // refresh the visible candidates without rebuilding the control.
            candidates.clear();
            for (var option : resolved) candidates.add(new ReferenceOption(option.id(), option.label()));
            // A still-present choice wins; otherwise only the unique same-named target defaults,
            // and several identical names (even at one coordinate) stay blank for an explicit pick.
            var implicit = line == null
                    ? java.util.Optional.<LkjData.Signal>empty()
                    : LkjBranches.implicitTarget(project(), track, wanted, line);
            String chosen = CompilerBranches.nextSelection(signal[0], resolved, implicit);
            if (!chosen.equals(signal[0])) {
                signal[0] = chosen;
                var control = referenceControl(panel, "branch_signal");
                if (control != null) setReference(control, chosen);
            }
        });
        label(panel, "同名信号机多于一个时不自动选择，必须手动指定。", 24, 262, BLUE);
        label(panel, "目标必须是目标交路上的出站信号机，并与来源股道同站。", 24, 288, BLUE);
        label(panel, "确认后一次绑定到全部选中股道；各股道之后可逐行编辑。", 24, 314, BLUE);
        button(panel, "branch_confirm", "确定", 680, 440, 110, 32, () -> {
            number[0] = numberField.getValue();
            journey[0] = journeyField.getValue();
            direction[0] = directionField.get();
            signal[0] = signalField.get();
            LkjBranchEdits.Draft draft;
            try {
                draft = new LkjBranchEdits.Draft(number[0], journey[0], direction[0],
                        signal[0].isBlank() ? null : UUID.fromString(signal[0]));
            } catch (IllegalArgumentException invalid) {
                message[0] = "目标出站信号机引用无效";
                return;
            }
            var result = choiceId.isBlank()
                    ? LkjBranchEdits.apply(project(), routeId, stocks, draft)
                    : LkjBranchEdits.update(project(), routeId, track.id(),
                            UUID.fromString(choiceId), draft);
            if (!result.accepted()) {
                message[0] = result.problem();
                return;
            }
            dismissDialog();
            sendBranch(choiceId.isBlank() ? "apply" : "update", stocks, choiceId, draft);
        });
        button(panel, "branch_cancel", "取消", 800, 440, 110, 32, this::dismissDialog);
    }

    /** Shift-selected stocks, or only this stock when the dialog was opened for one row. */
    private List<UUID> branchSelection(LkjData.Track fallback) {
        var chosen = new ArrayList<UUID>();
        for (var id : selectedTracks)
            if (track(id.toString()) != null && !chosen.contains(id)) chosen.add(id);
        if (chosen.isEmpty()) chosen.add(fallback.id());
        return List.copyOf(chosen);
    }

    private String signalIdOf(LkjData.Choice choice, LkjData.Track track) {
        var target = project().route(choice.routeId()).orElse(null);
        if (target == null) return "";
        var candidates = LkjBranches.at(target, track.stationId(), choice.entryAt());
        return LkjBranches.named(candidates, choice.name())
                .or(() -> candidates.size() == 1
                        ? java.util.Optional.of(candidates.getFirst())
                        : java.util.Optional.empty())
                .map(signal -> signal.id().toString())
                .orElse("");
    }

    /** Delete one row of one stock's own list through the branch protocol. */
    private void sendBranchEdit(String action, UUID trackId, String choiceId) {
        if (recordRequest.pending()) return;
        localStatus = "";
        if (recordRequest.submit(() -> LkjWorkspaceClient.action(BRANCH, routeId,
                action, trackId.toString(), choiceId, "", "", "", ""))) {
            properties.setDisplay(false);
            branchListSelected = -1;
            localStatus = "正在处理记录…";
        }
    }

    /**
     * One request carries every selected stock, so the server either applies the whole batch or
     * refuses it; the compiler never sees a partially configured selection.
     */
    private void sendBranch(String action, List<UUID> tracks, String choiceId, LkjBranchEdits.Draft draft) {
        if (recordRequest.pending()) return;
        localStatus = "";
        var ids = tracks.stream().map(UUID::toString).collect(java.util.stream.Collectors.joining(","));
        if (recordRequest.submit(() -> LkjWorkspaceClient.action(BRANCH, routeId,
                action, ids, choiceId, draft.number(), draft.journey(), draft.direction(),
                draft.signalId() == null ? "" : draft.signalId().toString()))) {
            properties.setDisplay(false);
            localStatus = "正在处理记录…";
        }
    }

    private List<ReferenceOption> references(Row row, int field, List<String> values) {
        Kind kind = row.kind();
        var current = currentRoute();
        if (current == null) return List.of();
        if (kind == Kind.TRACK && field == 5 && row.index() >= 0) {
            var track = current.tracks().get(row.index());
            var path = project().route(track.pathRouteId()).orElse(current);
            return path.signals().stream().filter(signal -> signal.kind() == LkjData.SignalKind.EXIT)
                    .filter(signal -> signal.direction() == path.direction())
                    .filter(signal -> values.getFirst().equals(String.valueOf(signal.stationId())))
                    .map(signal -> new ReferenceOption(signal.id().toString(), signalDescription(signal))).toList();
        }
        if (kind == Kind.CORRECTION && field == 0 || kind == Kind.CONNECTION && field < 2
                || kind == Kind.COMBINATION && field == 0
                || kind == Kind.TRACK && field >= 4 && field <= 6) {
            return current.signals().stream()
                    .filter(signal -> signal.direction() == current.direction())
                    .filter(signal -> kind != Kind.TRACK
                            || values.getFirst().equals(String.valueOf(signal.stationId())))
                    .filter(signal -> kind != Kind.TRACK || field == 4 && signal.kind() == LkjData.SignalKind.ENTRY
                            || field != 4 && signal.kind() == LkjData.SignalKind.EXIT)
                    .map(signal -> new ReferenceOption(signal.id().toString(), signalDescription(signal))).toList();
        }
        if (kind == Kind.SIGNAL && field == 4 || kind == Kind.TRACK && field == 0 || kind == Kind.BOUNDARY && field == 0) {
            var choices = new ArrayList<ReferenceOption>();
            choices.add(new ReferenceOption("", "未关联车站"));
            for (var station : project().stations()) choices.add(new ReferenceOption(station.id().toString(),
                    station.number() + " · " + station.name() + " · " + station.id().toString().substring(0, 8)));
            return choices;
        }
        if ((kind == Kind.CHOICE || kind == Kind.COMBINATION) && field == 3) {
            return project().routes().stream().map(target -> new ReferenceOption(target.id().toString(),
                    project().journeyFor(target.id()).map(journey -> journey.number() + "号交路 " + journey.name()).orElse(target.name())
                            + " · " + (target.lineDirection() == LkjData.LineDirection.UP ? "上行" : "下行")
                            + " · " + target.name() + " · " + number(target.length()) + "m")).toList();
        }
        if (kind == Kind.COMBINATION && (field == 1 || field == 2)) {
            var wanted = field == 1 ? LkjData.ChoiceKind.BRANCH : LkjData.ChoiceKind.SIDING;
            return current.connections().stream()
                    .filter(connection -> connection.switchSignalId().toString().equals(values.getFirst()) && connection.kind() == wanted)
                    .flatMap(connection -> connection.choices().stream())
                    .map(option -> new ReferenceOption(option.id().toString(), option.number() + " · " + option.name()
                            + " · " + option.id().toString().substring(0, 8))).toList();
        }
        if (kind == Kind.CHOICE && field == 0) {
            var choices = new ArrayList<ReferenceOption>();
            for (int i = 0; i < current.connections().size(); i++) {
                var connection = current.connections().get(i);
                choices.add(new ReferenceOption("" + (i + 1), signalLabel(connection.previousSignalId()) + " → " + signalLabel(connection.switchSignalId())));
            }
            return choices;
        }
        return List.of();
    }

    private void newRecord(Kind kind) {
        newRecord(kind, "");
    }

    private void newRecord(Kind kind, String subtype) {
        if (recordRequest.pending()) return;
        selected = -1;
        offset = 0;
        var values = new ArrayList<String>(Collections.nCopies(kind.fields.size(), ""));
        for (int i = 0; i < kind.fields.size(); i++) {
            String f = kind.fields.get(i);
            if (f.contains("FORWARD")) values.set(i, currentRoute() == null ? "FORWARD" : currentRoute().direction().name());
            if (f.contains("true/false")) values.set(i, "false");
        }
        if (kind == Kind.SIGNAL) values.set(1, "BLOCK");
        if (kind == Kind.CONNECTION) {
            values.set(2, "BRANCH");
            values.set(3, "0");
        }
        if (kind == Kind.FACILITY) values.set(0, "TUNNEL");
        if (kind == Kind.MILEAGE) values.set(3, "1");
        if (!subtype.isBlank()) values.set(kind == Kind.SIGNAL ? 1 : 0, subtype);
        form(new Row(kind, -1, "新增 " + kind.label, values));
    }

    private void form(Row row) {
        if (row.kind() == Kind.FACILITY && row.index() >= 0) {
            facilityForm(row);
            return;
        }
        // A branch row edits its own target through the branch dialog; the 00 record is hidden
        // and therefore never reaches this form.
        if (row.kind() == Kind.BRANCH) {
            branchForm(row);
            return;
        }
        form(row, row.values(), 0);
    }

    private void branchForm(Row row) {
        properties.clearAllChildren();
        var values = row.values();
        label(properties, "支线记录", 12, 12, BLACK);
        label(properties, fit(values.get(7), 570), 12, 34, BLUE);
        label(properties, "来源股道：" + trackLabel(values.get(0)), 12, 66, BLACK);
        label(properties, "支线号：" + values.get(2) + "　目标交路 " + values.get(3)
                + "　" + (values.get(4).equals("UP") ? "上行" : "下行"), 12, 90, BLACK);
        button(properties, "record_apply", "编辑支线", 230, SAVE_Y, 140, 30,
                () -> branchDialog(values.get(0), values.get(1)));
        button(properties, "record_delete", "删除支线", 395, SAVE_Y, 140, 30,
                () -> confirm("删除支线", "删除后检查会指出相关无效引用。",
                        this::sendBranchDelete));

    }

    private void sendBranchDelete() {
        if (recordRequest.pending()) return;
        var selectedRow = selected >= 0 && selected < rows().size() ? rows().get(selected) : null;
        if (selectedRow == null || selectedRow.kind() != Kind.BRANCH) return;
        var values = selectedRow.values();
        localStatus = "";
        if (recordRequest.submit(() -> LkjWorkspaceClient.action(BRANCH, routeId, "delete",
                values.get(0), values.get(1), "", "", "", ""))) {
            properties.setDisplay(false);
            localStatus = "正在处理记录…";
        }
    }

    private void facilityForm(Row row) {
        properties.clearAllChildren();
        var current = currentRoute();
        if (current == null) return;
        var values = row.values();
        String name = chinese(values.getFirst());
        boolean forward = current.direction() == LkjData.Direction.FORWARD;
        double from = Double.parseDouble(values.get(forward ? 2 : 3)), to = Double.parseDouble(values.get(forward ? 3 : 2));
        boolean mappedFrom = Double.isFinite(current.kilometre(from));
        boolean mappedTo = Double.isFinite(current.kilometre(to));
        String initialFrom = mappedFrom ? kilometre(number(from)) : number(from);
        String initialTo = mappedTo ? kilometre(number(to)) : number(to);
        String initialDistance = passedDistance(row);
        label(properties, name + "起点" + (mappedFrom ? "公里标" : "位置(m)"), 12, 12, BLACK);
        var start = input(properties, "facility_start", initialFrom, 25, 31, 75, 20);
        label(properties, name + "终点" + (mappedTo ? "公里标" : "位置(m)"), 12, 61, BLACK);
        var end = input(properties, "facility_end", initialTo, 25, 78, 75, 20);
        label(properties, "起点越过信号机距离", 12, 119, BLUE);
        var distance = input(properties, "facility_distance", initialDistance, 134, 117, 48, 20);
        button(properties, "record_apply", "保存记录", 230, 430, 140, 32, () -> {
            try {
                double startAt = start.getValue().equals(initialFrom) ? from
                        : mappedFrom ? CompilerRows.positionAtKilometre(current, Double.parseDouble(start.getValue()))
                        : Double.parseDouble(start.getValue());
                if (!distance.getValue().equals(initialDistance)) {
                    double byDistance = from + current.direction().sign()
                            * (Double.parseDouble(distance.getValue()) - Double.parseDouble(initialDistance));
                    if (!start.getValue().equals(initialFrom) && Math.abs(startAt - byDistance) > 0.001)
                        throw new IllegalArgumentException("起点与越过距离不一致，请核对。");
                    startAt = byDistance;
                }
                double endAt = end.getValue().equals(initialTo) ? to
                        : mappedTo ? CompilerRows.positionAtKilometre(current, Double.parseDouble(end.getValue()))
                        : Double.parseDouble(end.getValue());
                if (!Double.isFinite(startAt) || !Double.isFinite(endAt))
                    throw new IllegalArgumentException("位置必须为有效数值。");
                send(EDIT, routeId, row.kind().name(), "" + row.index(), values.get(0), values.get(1),
                        number(forward ? startAt : endAt), number(forward ? endAt : startAt));
            } catch (IllegalArgumentException exception) {
                message("记录未保存", exception instanceof NumberFormatException ? "请输入有效数值。" : exception.getMessage());
            }
        });
        button(properties, "record_delete", "删除记录", 395, 430, 140, 32,
                () -> confirm("删除记录", "删除后检查会指出相关无效引用。",
                        () -> send(DELETE, routeId, row.kind().name(), "" + row.index())));
    }

    private void form(Row row, List<String> values, int page) {
        properties.clearAllChildren();
        var formPanel = new UIElement();
        at(properties, formPanel, 0, 0, 614, FIELD_ROWS_END);
        var fields = new ArrayList<Supplier<String>>();
        for (var value : values) fields.add(() -> value);
        List<Integer> order = row.kind() == Kind.TRACK
                ? List.of(1, 9, 10, 11, 4, 5, 6, 0, 2, 7, 8, 12, 13, 3)
                : java.util.stream.IntStream.range(0, values.size()).boxed().toList();
        int perPage = 7;
        for (int slot = 0; slot < perPage && page * perPage + slot < order.size(); slot++) {
            int i = order.get(page * perPage + slot);
            var group = new UIElement();
            at(formPanel, group, 0, FIELD_TOP + slot * FIELD_SLOT, 610, FIELD_SLOT);
            var options = choices(row.kind(), i);
            String labelText = fieldLabel(row.kind(), i);
            label(group, labelText, 12, 0, BLACK);
            if ((row.kind() == Kind.CHOICE || row.kind() == Kind.COMBINATION) && i == 5) {
                label(group, "采用目标径路的经过方向", 25, 20, BLUE);
                continue;
            }
            if (row.kind() == Kind.TRACK && i == 3) {
                label(group, values.get(i).equals("true") ? "正线" : "侧线", 25, 20, BLUE);
                continue;
            }
            if (isReference(row.kind(), i)) {
                fields.set(i, referenceField(group, "record_field_" + i, values.get(i), references(row, i, values), 25, 18, 510, 24,
                        value -> {
                            if (row.kind() == Kind.COMBINATION && i == 0) {
                                var changed = new ArrayList<String>();
                                fields.forEach(field -> changed.add(field.get()));
                                changed.set(0, value);
                                changed.set(1, "");
                                changed.set(2, "");
                                form(row, changed, page);
                            }
                        }));
            } else if (options.isEmpty()) {
                var field = input(group, "record_field_" + i, values.get(i), 25, 18,
                        row.kind() == Kind.SIGNAL && i == 0 || row.kind() == Kind.STATION && i == 1 ? 260 : 180, 24);
                fields.set(i, field::getValue);
            } else {
                fields.set(i, choice(group, "record_field_" + i, values.get(i), options, 25, 18, 180, 24));
            }
            if (row.kind() == Kind.SIGNAL && i == 4) {
                formPanel.addEventListener(UIEvents.TICK, event -> group.setDisplay(!fields.get(1).get().equals("BLOCK")));
            }
        }
        Supplier<List<String>> edited = () -> {
            var current = new ArrayList<String>();
            fields.forEach(field -> current.add(field.get()));
            if (row.kind() == Kind.SIGNAL && current.get(1).equals("BLOCK")) current.set(4, "");
            if (row.kind() == Kind.CHOICE || row.kind() == Kind.COMBINATION) {
                project().routes().stream().filter(target -> target.id().toString().equals(current.get(3)))
                        .findFirst().ifPresent(target -> current.set(5, target.direction().name()));
            }
            return current;
        };
        if (row.kind() == Kind.TRACK && row.index() >= 0) {
            var track = currentRoute().tracks().get(row.index());
            label(properties, fit("股道位置所属径路：" + routeLabel(String.valueOf(track.pathRouteId())), 570), 14, FIELD_ROWS_END, SHADOW);
        }
        if (order.size() > perPage) {
            label(properties, "股道属性 " + (page + 1) + "/" + ((order.size() + perPage - 1) / perPage), 14, PAGER_Y + 6, BLUE);
            if (page > 0) button(properties, "properties_previous", "上一页", 240, PAGER_Y, 100, 26,
                    () -> form(row, edited.get(), page - 1));
            if ((page + 1) * perPage < order.size()) button(properties, "properties_next", "下一页", 355, PAGER_Y, 100, 26,
                    () -> form(row, edited.get(), page + 1));
        }
        button(properties, "record_apply", "保存记录", 230, SAVE_Y, 140, 30, () -> {
            var args = new ArrayList<String>();
            args.add(row.kind().name());
            args.add("" + row.index());
            args.addAll(edited.get());
            send(EDIT, routeId, args.toArray(String[]::new));
        });
        if (row.index() >= 0) button(properties, "record_delete", "删除记录", 395, SAVE_Y, 140, 30,
                () -> confirm("删除记录", "删除后检查会指出相关无效引用。",
                        () -> send(DELETE, routeId, row.kind().name(), "" + row.index())));

    }

    private static boolean isReference(Kind kind, int field) {
        return kind == Kind.CORRECTION && field == 0 || kind == Kind.CONNECTION && field < 2
                || kind == Kind.TRACK && (field == 0 || field >= 4 && field <= 6)
                || kind == Kind.SIGNAL && field == 4 || kind == Kind.BOUNDARY && field == 0
                || kind == Kind.CHOICE && (field == 0 || field == 3)
                || kind == Kind.COMBINATION && field < 4;
    }

    private static String fieldLabel(Kind kind, int field) {
        if (kind == Kind.CORRECTION && field == 0) return "关联信号机";
        if (kind == Kind.CONNECTION && field == 0) return "前一信号机";
        if (kind == Kind.CONNECTION && field == 1) return "切换信号机";
        if (kind == Kind.CHOICE && field == 0) return "所属分区";
        if ((kind == Kind.CHOICE || kind == Kind.COMBINATION) && field == 3) return "接入径路";
        if (kind == Kind.COMBINATION && field == 0) return "切换信号机";
        if (kind == Kind.COMBINATION && field == 1) return "支线选项";
        if (kind == Kind.COMBINATION && field == 2) return "侧线选项";
        if (kind == Kind.SIGNAL && field == 4 || kind == Kind.BOUNDARY && field == 0) return "所属车站";
        if (kind == Kind.TRACK) return new String[] {"所属车站", "股道号", "股道名称", "当前径路",
                "进站信号机", "股道出站信号机", "正线出站信号机", "进岔位置(m)", "出岔位置(m)",
                "进岔距离(m)", "出岔距离(m)", "修正距离(m)", "股道起点(m)", "股道终点(m)"}[field];
        String label = kind.fields.get(field);
        int bracket = label.indexOf('(');
        return bracket >= 0 && !choices(kind, field).isEmpty() ? label.substring(0, bracket) : label;
    }

    private static List<String> choices(Kind kind, int field) {
        String label = kind.fields.get(field);
        if (label.contains("FORWARD")) return List.of("FORWARD", "REVERSE");
        if (label.contains("true/false")) return List.of("false", "true");
        if (label.contains("ENTRY/EXIT")) return List.of("ENTRY", "EXIT", "BLOCK", "CHAIN");
        if (label.contains("CROSSING/BRIDGE")) return List.of("CROSSING", "BRIDGE", "TUNNEL");
        if (label.contains("BRANCH/SIDING")) return List.of("BRANCH", "SIDING");
        if (kind == Kind.MILEAGE && field == 3) return List.of("1", "-1");
        return List.of();
    }

    private static String chinese(String value) {
        return switch (value) {
            case "FORWARD" -> "正向";
            case "REVERSE" -> "反向";
            case "ENTRY" -> "进站";
            case "EXIT" -> "出站";
            case "BLOCK" -> "通过";
            case "CHAIN" -> "连锁";
            case "CROSSING" -> "道口";
            case "BRIDGE" -> "桥梁";
            case "TUNNEL" -> "隧道";
            case "BRANCH" -> "支线";
            case "SIDING" -> "侧线";
            case "true" -> "是";
            case "false" -> "否";
            case "1" -> "递增";
            case "-1" -> "递减";
            default -> value;
        };
    }

    private static Supplier<String> choice(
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

    private String[] tableHeaders() {
        if (activeKind == null || activeKind == Kind.SIGNAL)
            return new String[] {"站号", "站名", "类型", "编号", "制式", "公里标", "距离"};
        return switch (activeKind) {
            case ROUTE -> new String[] {"交路", "名称", "方向", "", "", "长度(m)", ""};
            case STATION -> new String[] {"站号", "站名", "类型", "", "", "中心(m)", "基准(m)"};
            case TRACK -> new String[] {"股道", "名称", "类型", "进岔(m)", "出岔(m)", "修正(m)", ""};
            case GRADE -> new String[] {"序号", "类型", "起点(m)", "终点(m)", "坡度", "单位", ""};
            case LIMIT -> new String[] {"序号", "类型", "起点(m)", "终点(m)", "限速", "单位", ""};
            case MILEAGE -> new String[] {"序号", "类型", "起点(m)", "终点(m)", "方向", "公里标", ""};
            case BOUNDARY -> new String[] {"序号", "站号", "类型", "方向", "", "位置(m)", ""};
            case NEUTRAL -> new String[] {"序号", "类型", "方向", "", "起点(m)", "终点(m)", "提示(m)"};
            case CURVE -> new String[] {"序号", "类型", "起点(m)", "终点(m)", "方向", "半径(m)", ""};
            case FACILITY -> new String[] {"序号", "名称", "类型", "", "", "起点(m)", "终点(m)"};
            case CORRECTION -> new String[] {"序号", "信号", "类型", "方向", "自动", "位置(m)", ""};
            case CONNECTION -> new String[] {"序号", "前机", "后机", "类型", "默认", "", ""};
            case CHOICE -> new String[] {"分区", "名称", "类型", "号码", "方向", "接入(m)", "交路"};
            case COMBINATION -> new String[] {"序号", "切换信号", "支线", "侧线", "方向", "接入(m)", "径路"};
            case BRANCH -> new String[] {"支线号", "来源股道", "类型", "目标行别", "", "支线目标", ""};
            default -> throw new IllegalStateException();
        };
    }

    private String kilometre(String position) {
        double at = Double.parseDouble(position);
        double km =
                project().routes().stream()
                        .filter(r -> r.id().equals(routeId))
                        .findFirst()
                        .orElseThrow()
                        .kilometre(at);
        return Double.isFinite(km) ? String.format(java.util.Locale.ROOT, "%.3f", km) : "未编制";
    }

    private static String known(String value) {
        if (value.isBlank()) return "未编制";
        // Table summaries fit the original row. Editing and serialization keep the source text.
        try {
            return new java.math.BigDecimal(value).setScale(3, java.math.RoundingMode.HALF_UP)
                    .stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ignored) {
            return value;
        }
    }

    private static String number(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private String signalDistance(Row row) {
        var current = currentRoute();
        if (current == null) return "";
        double at = CompilerRows.position(current, row);
        return current.signals().stream()
                .filter(signal -> signal.direction() == current.direction())
                .mapToDouble(signal -> current.direction().sign() * signal.at())
                .filter(next -> next > at)
                .min().stream().mapToObj(next -> number(next - at)).findFirst().orElse("");
    }

    private String passedDistance(Row row) {
        var current = currentRoute();
        if (current == null) return "";
        double origin = current.direction() == LkjData.Direction.FORWARD ? 0 : -current.length();
        for (var value : CompilerRows.ordered(project(), routeId, null)) {
            if (value.equals(row)) break;
            if (value.kind() == Kind.SIGNAL) origin = CompilerRows.position(current, value);
        }
        double position = CompilerRows.position(current, row);
        return Double.isFinite(position) ? number(position - origin) : "未编制";
    }

    private static String detailName(Row row) {
        return switch (row.kind()) {
            case STATION -> "车站信息";
            case TRACK -> "股道信息";
            case MILEAGE -> "坐标突变";
            case LIMIT -> "区段限速";
            case GRADE -> "线路坡度";
            case CURVE -> "曲线";
            case FACILITY -> chinese(row.values().getFirst());
            default -> row.kind().label;
        };
    }

    private String detailRange(String from, String to) {
        return "范围[" + kilometre(from) + "－" + kilometre(to) + "]";
    }

    private String detailText(Row row) {
        var values = row.values();
        String distance = "  越过距离：" + passedDistance(row);
        return switch (row.kind()) {
            case STATION -> stationDetail(row);
            case GRADE -> "坡度(" + values.get(2) + "‰，"
                    + number(Double.parseDouble(values.get(1)) - Double.parseDouble(values.get(0))) + "m)" + distance;
            case LIMIT -> detailRange(values.get(0), values.get(1)) + "  限速：" + values.get(2) + "km/h" + distance;
            case CURVE -> detailRange(values.get(0), values.get(1)) + "  半径：" + values.get(2) + "m  "
                    + (values.get(3).equals("true") ? "右曲线" : "左曲线") + distance;
            case FACILITY -> detailRange(values.get(2), values.get(3)) + distance;
            case TRACK -> values.get(1) + "道  道岔距离[进：" + known(values.get(9)) + " 出：" + known(values.get(10)) + "]  修正距离：" + known(values.get(11));
            case MILEAGE -> "新标：" + values.get(2) + "  趋势：" + chinese(values.get(3)) + distance;
            case CORRECTION -> "关联：" + signalLabel(values.get(0)) + "  自动校正：" + chinese(values.get(3)) + distance;
            case CONNECTION -> signalLabel(values.get(0)) + " → " + signalLabel(values.get(1)) + "  " + chinese(values.get(2));
            case CHOICE -> values.get(1) + "号 " + values.get(2) + " → " + routeLabel(values.get(3));
            case COMBINATION -> "支线：" + choiceLabel(values.get(1)) + "  侧线：" + choiceLabel(values.get(2)) + " → " + routeLabel(values.get(3));
            // The left record list shows the agreed branch wording; the 00 continuation is hidden.
            case BRANCH -> values.get(7);
            default -> String.join("  ", values.stream().map(CompilerLayout::chinese).toList());
        };
    }

    private String stationDetail(Row row) {
        var current = currentRoute();
        if (current == null) return "";
        UUID station = current.stations().get(row.index()).stationId();
        var tracks = current.tracks().stream().filter(track -> track.mainLine() && station.equals(track.stationId())).toList();
        String exit = tracks.size() == 1 && tracks.getFirst().exitDistance() != null
                ? number(tracks.getFirst().exitDistance()) : "未编制";
        return "车站中心：" + passedDistance(row) + "  出岔距离：" + exit
                + "  出岔类型：[未编制]  调车限速：未编制";
    }

    private String[] tableValues(Row row) {
        var v = row.values();
        String n = "" + (row.index() + 1);
        return switch (row.kind()) {
            case ROUTE ->
                    new String[] {v.get(0), v.get(1), chinese(v.get(3)), "", "", v.get(2), ""};
            case STATION ->
                    activeKind == null
                            ? new String[] {
                                v.get(0), v.get(1), "站中心", "", "", kilometre(v.get(2)), v.get(2)
                            }
                            : new String[] {v.get(0), v.get(1), "站中心", "", "", v.get(2), v.get(3)};
            case SIGNAL ->
                    new String[] {
                        project().stations().stream().filter(st -> st.id().toString().equals(v.get(4))).map(st -> "" + st.number()).findFirst().orElse(""),
                        project().stations().stream()
                                .filter(st -> st.id().toString().equals(v.get(4)))
                                .map(LkjData.Station::name)
                                .findFirst()
                                .orElse(""),
                        chinese(v.get(1)),
                        v.get(0),
                        "未编制",
                        kilometre(v.get(3)),
                        signalDistance(row)
                    };
            case TRACK -> new String[] {v.get(1), v.get(2), "股道", known(v.get(9)), known(v.get(10)), known(v.get(11)), ""};
            case GRADE -> new String[] {n, "坡段", v.get(0), v.get(1), v.get(2), "‰", ""};
            case LIMIT -> new String[] {n, "限速", v.get(0), v.get(1), v.get(2), "km/h", ""};
            case MILEAGE ->
                    new String[] {
                        n,
                        "里程",
                        v.get(0),
                        v.get(1),
                        v.get(3).equals("1") ? "递增" : "递减",
                        v.get(2),
                        ""
                    };
            case BOUNDARY -> new String[] {n, v.get(0), "站界", chinese(v.get(1)), "", v.get(2), ""};
            case NEUTRAL ->
                    new String[] {
                        n,
                        "分相",
                        chinese(v.get(0)),
                        "",
                        v.get(1).isEmpty() ? "未编制" : v.get(1),
                        v.get(2).isEmpty() ? "未编制" : v.get(2),
                        v.get(3)
                    };
            case CURVE ->
                    new String[] {
                        n,
                        "平面曲线",
                        v.get(0),
                        v.get(1),
                        v.get(3).equals("true") ? "右曲线" : "左曲线",
                        v.get(2),
                        ""
                    };
            case FACILITY ->
                    new String[] {n, v.get(1), chinese(v.get(0)), "", "", v.get(2), v.get(3)};
            case CORRECTION ->
                    new String[] {
                        n, signalLabel(v.get(0)), "校正点", chinese(v.get(2)), chinese(v.get(3)), v.get(1), ""
                    };
            case CONNECTION ->
                    new String[] {n, signalLabel(v.get(0)), signalLabel(v.get(1)), chinese(v.get(2)), v.get(3), "", ""};
            case COMBINATION -> new String[] {n, signalLabel(v.get(0)), choiceLabel(v.get(1)), choiceLabel(v.get(2)), chinese(v.get(5)), v.get(4), routeLabel(v.get(3))};
            case CHOICE ->
                    new String[] {
                        v.get(0), v.get(2), "可选连接", v.get(1), chinese(v.get(5)), v.get(4), routeLabel(v.get(3))
                    };
            case BRANCH ->
                    new String[] {v.get(2), trackLabel(v.get(0)), "支线", chinese(v.get(4)), "", v.get(7), ""};
        };
    }

    private UIElement modal(String title, int width, int height) {
        dialog.clearAllChildren();
        dialog.setDisplay(true);
        dialogVisible = true;
        var panel = new UIElement();
        at(dialog, panel, (WIDTH - width) / 2, (HEIGHT - height) / 2, width, height);
        paint(
                panel,
                p -> {
                    p.frame(0, 0, width, height, false);
                    p.fill(3, 3, width - 6, 24, 0xff000080);
                    p.text(title, 12, 7, WHITE);
                });
        dialog.addEventListener(UIEvents.MOUSE_DOWN, e -> e.stopPropagation());
        return panel;
    }

    private void confirm(String title, String text, Runnable accept) {
        var panel = modal(title, 800, 200);
        label(panel, text, 20, 58, BLACK);
        button(panel, "confirm_cancel", "取消", 530, 145, 110, 30, this::dismissDialog);
        button(
                panel,
                "confirm_ok",
                "确定",
                660,
                145,
                110,
                30,
                () -> {
                    dismissDialog();
                    accept.run();
                });
    }

    private void message(String title, String text) {
        var panel = modal(title, 1100, 580);
        String[] lines = text.split("\n");
        for (int i = 0; i < Math.min(lines.length, 24); i++) {
            String line = lines[i];
            while (textWidth(line) > 1055 && line.length() > 1)
                line = line.substring(0, line.length() - 1);
            label(panel, line, 20, 42 + i * 20, BLACK);
        }
        button(panel, "message_ok", "确定", 950, 530, 120, 30, this::dismissDialog);
    }

    void refresh() {
        if (LkjWorkspaceClient.view != null && recordRequest.accept(LkjWorkspaceClient.view.sequence())) {
            localStatus = "";
            properties.setDisplay(true);
        }
        String state = status();
        if (checkPending) {
            checkPending = false;
            message("检查结果", state);
        }
        if (!state.equals(lastError)
                && (state.startsWith("操作失败")
                        || state.startsWith("编译失败")
                        || state.startsWith("错误 "))) {
            lastError = state;
            message("操作结果", state);
        }
        if (state.startsWith("记录已更新") || state.startsWith("记录已删除") || state.startsWith("已撤销")) {
            selected = -1;
            properties.clearAllChildren();
            label(properties, "请选择记录查看或编辑属性", 12, 12, SHADOW);
        }
        if (importSubmitted) {
            importSubmitted = false;
            if (state.startsWith("已新增") && !project().journeys().isEmpty())
                selectJourney(project().journeys().getLast().id(), false);
        }
        if (project().journeys().isEmpty()) {
            routeId = null;
            journeyId = null;
            route = 0;
            down = false;
            selected = -1;
            offset = 0;
            routeField.setValue("", false);
            properties.clearAllChildren();
            label(properties, "尚无交路，可从测绘文件导入。", 12, 12, SHADOW);
        } else if (routeId == null || project().routes().stream().noneMatch(r -> r.id().equals(routeId))) {
            if (!project().journeys().isEmpty()) {
                var journey = project().journey(journeyId).orElse(project().journeys().getFirst());
                boolean known = project().journey(journeyId).isPresent();
                selectJourney(journey.id(), known ? down : journey.upRouteId() == null);
            }
        } else {
            project().journeyFor(routeId).ifPresent(journey -> {
                journeyId = journey.id();
                route = journey.number();
                down = routeId.equals(journey.downRouteId());
                routeField.setValue("" + route, false);
            });
        }
        if (importPending) {
            importPending = false;
            if (!state.startsWith("操作失败")) importDialog(new ImportDraft());
        }
        offset = Math.min(offset, Math.max(0, rows().size() - 31));
    }

    private static TextField input(
            UIElement parent, String id, String value, int x, int y, int w, int h) {
        var field = new TextField();
        input(field, id, value, x, y, w, h, parent);
        return field;
    }

    private static UIElement button(
            UIElement parent, String id, String text, int x, int y, int w, int h, Runnable action) {
        return button(parent, id, text, x, y, w, h, true, action);
    }

    // Reference coordinates also used by the opt-in native client fixture.
    double screenX(double x) {
        return offsetX + scale * x;
    }

    double screenY(double y) {
        return offsetY + scale * y;
    }

    int selectedRow() {
        return selected;
    }

    int treeOffset() {
        return treeOffset;
    }

    int route() {
        return route;
    }

    CompilerDraft draft() {
        return new CompilerDraft();
    }

    boolean invalid() {
        return invalid;
    }
}
