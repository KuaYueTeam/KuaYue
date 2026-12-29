package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjWorkspace.Operation.*;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.*;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.client.ui.ComputerSkin;
import cn.kycraft.kuayue.driving.client.OfficeIcon;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.*;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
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
    private static final int FIELD_TOP = 8,
            FIELD_SLOT = 50,
            FIELD_ROWS = 7,
            FIELD_ROWS_END = FIELD_TOP + FIELD_ROWS * FIELD_SLOT,
            PAGER_Y = FIELD_ROWS_END + 4,
            SAVE_Y = PAGER_Y + 32,
            DOCK_Y = SAVE_Y + 38,
            DOCK_HEIGHT = 559 - DOCK_Y;

    private static final int TREE_ROW_HEIGHT = 16, TREE_CENTER_Y = 8;
    private static final int TREE_GUIDE = 0xff6d6d6d;
    private final UIElement root = new UIElement(),
            desktop = new cn.kycraft.kuayue.client.ui.SupersampledPanel("compiler");
    private final UIElement tree = new ClippedPanel(),
            properties = new UIElement(),
            branchList = new ClippedPanel();
    private final CompilerTable table =
            new CompilerTable(
                    new CompilerTable.Binding(
                            this::rows,
                            () -> this.activeKind,
                            this::tableHeaders,
                            CompilerLayout::detailName,
                            this::detailText,
                            this::tableValues,
                            this::tableClicked,
                            this::selectRow));
    private final CompilerDialogs dialogs = new CompilerDialogs();
    private final TextField routeField = new TextField();
    private final Set<UUID> collapsed = new HashSet<>();
    private final CompilerRecordRequest recordRequest = new CompilerRecordRequest();
    private int route = 0, treeOffset;
    private UUID routeId, journeyId;
    private Kind activeKind;
    private long renderedOperation = -1;
    private String localStatus = "";
    private boolean down, invalid;
    private String searchKind = I18n.get("screen.kuayue.compiler.track_gradient");

    /** Shift-clicked stock identities, kept in click order for one branch confirmation. */
    private final java.util.LinkedHashSet<UUID> selectedTracks = new java.util.LinkedHashSet<>();

    /** Per-stock scroll offset of the branch list panel. */
    private final java.util.Map<UUID, Integer> branchListOffset = new java.util.HashMap<>();

    private int branchListSelected = -1;
    private UIElement searchPopup;
    private float scale = 1, offsetX, offsetY;

    private final LkjWorkspaceClient workspace;

    CompilerLayout(LkjWorkspaceClient workspace) {
        this.workspace = workspace;
    }

    UI build() {
        cn.kycraft.kuayue.spi.ui.SharedPanel.bind(net.minecraft.client.Minecraft.getInstance().player, root, () -> workspace.view != null && !recordRequest.pending(), () -> {
            var v = new net.minecraft.nbt.CompoundTag();
            v.putString("journey", journeyId == null ? "" : journeyId.toString());
            v.putBoolean("down", down);
            v.putInt("kind", activeKind == null ? -1 : activeKind.ordinal());
            v.putInt("row", table.selected());
            v.putInt("offset", table.offset());
            v.putInt("tree", treeOffset);
            var folds = new net.minecraft.nbt.ListTag();
            collapsed.stream().sorted().forEach(id -> folds.add(net.minecraft.nbt.StringTag.valueOf(id.toString())));
            v.put("collapsed", folds);
            return v;
        }, v -> {
            String target = v.getString("journey");
            if (!target.isEmpty() && (!target.equals(String.valueOf(journeyId)) || down != v.getBoolean("down")))
                project().journeys().stream().filter(j -> j.id().toString().equals(target)).findFirst()
                        .ifPresent(j -> selectJourney(j.id(), v.getBoolean("down")));
            int kind = v.getInt("kind");
            Kind next = kind < 0 || kind >= Kind.values().length ? null : Kind.values()[kind];
            if (next != null && !Set.of(Kind.LIMIT, Kind.STATION, Kind.SIGNAL, Kind.CURVE).contains(next)) return;
            if (next != activeKind) {
                activeKind = next;
                table.clearSelection();
            }
            int i = v.getInt("row");
            if (i != table.selected()) {
                if (i < 0) table.clearSelection();
                else if (i < rows().size()) selectRow(i);
            }
            table.offset(v.getInt("offset"));
            treeOffset = Math.clamp(v.getInt("tree"), 0, Math.max(0, treeLines().size() - 38));
            var ids = new HashSet<String>();
            for (var entry : v.getList("collapsed", net.minecraft.nbt.Tag.TAG_STRING)) ids.add(entry.getAsString());
            collapsed.clear();
            for (var j : project().journeys()) if (ids.contains(j.id().toString())) collapsed.add(j.id());
        });
        root.layout(l -> l.widthPercent(100).heightPercent(100));
        desktop.setId("lkj_compiler");
        at(root, desktop, 0, 0, WIDTH, HEIGHT);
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
                    var screen = ComputerSkin.Monitor.fit(size.width, size.height, WIDTH, HEIGHT, false);
                    scale = screen.scale();
                    offsetX = screen.x();
                    offsetY = screen.y();
                    paint(root, p -> screen.draw(p.g));
                    desktop.layout(l -> l.left(offsetX).top(offsetY));
                    desktop.transform(t -> t.pivot(0, 0).scale(scale));
                    return size;
                });
    }

    private void background(CompilerPaint p) {
        p.fill(0, 0, WIDTH, HEIGHT, FACE);
        p.titleBar(1, 1, WIDTH - 2, 19);
        OfficeIcon.APPLICATION.draw(p.g, 2, 2);
        OfficeIcon.DOCUMENT.draw(p.g, 2, 22);
        p.text(
                I18n.get("screen.kuayue.compiler.lkj_basic_data_editor_2000_version")
                        + CompilerReference.VERSION
                        + " - ["
                        + project().name()
                        + "]"
                        + "",
                22,
                4,
                WHITE);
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
                workspace.view != null && workspace.view.failed() ? 0xffb00000 : BLUE);
    }

    private void menus() {
        String[] labels = {
            I18n.get("screen.kuayue.compiler.f_file"),
            I18n.get("screen.kuayue.compiler.y_preferences"),
            I18n.get("screen.kuayue.compiler.e_edit_data"),
            I18n.get("screen.kuayue.compiler.s_find_data"),
            I18n.get("screen.kuayue.compiler.d_view_data"),
            I18n.get("screen.kuayue.compiler.v_compile_data"),
            I18n.get("screen.kuayue.compiler.t_import_data"),
            I18n.get("screen.kuayue.compiler.w_window"),
            I18n.get("screen.kuayue.compiler.h_help")
        };
        int[] xs = {23, 75, 148, 221, 294, 367, 440, 512, 563};
        for (int i = 0; i < labels.length; i++) {
            String label = labels[i];
            int menuIndex = i;
            button(
                    desktop,
                    "menu_" + i,
                    label,
                    xs[i],
                    21,
                    i >= 7 ? 48 : i == 0 ? 50 : 72,
                    19,
                    false,
                    () -> menuAction(menuIndex, label));
        }
        OfficeIcon[] buttons = {OfficeIcon.MINIMIZE, OfficeIcon.RESTORE, OfficeIcon.CLOSE};
        for (int i = 0; i < buttons.length; i++) {
            int index = i;
            button(desktop, new String[]{"minimize","maximize","close"}[i], "",
                    WIDTH - 59 + i * 19, 2, 17, 17, true, () -> {
                        if (index == 2) Minecraft.getInstance().screen.onClose();
                        else unavailable(I18n.get("screen.kuayue.compiler." + (index == 0 ? "minimize" : "window_size")));
                    }).style(style -> style.overlayTexture(texture(p -> buttons[index].draw(p.g, 1, 1))));
        }
        String[] documentActions = {
            I18n.get("screen.kuayue.compiler.minimize_document"),
            I18n.get("screen.kuayue.compiler.restore_document_window"),
            I18n.get("screen.kuayue.compiler.close_document")
        };
        OfficeIcon[] documentGlyphs = {
            OfficeIcon.MINIMIZE,
            OfficeIcon.RESTORE,
            OfficeIcon.CLOSE
        };
        for (int i = 0; i < documentGlyphs.length; i++) {
            int index = i;
            button(
                            desktop,
                            "document_window_" + i,
                            "",
                            1297 + 19 * i,
                            21,
                            18,
                            18,
                            true,
                            () -> unavailable(documentActions[index]))
                    .style(
                            style ->
                                    style.overlayTexture(
                                            texture(p -> documentGlyphs[index].draw(p.g, 1, 1))));
        }
    }

    private void toolbar() {
        String[] names = {
            I18n.get("screen.kuayue.compiler.open"),
            I18n.get("screen.kuayue.compiler.save"),
            I18n.get("screen.kuayue.compiler.cut"),
            I18n.get("screen.kuayue.compiler.copy"),
            I18n.get("screen.kuayue.compiler.paste")
        };
        int[] xs = {3, 28, 62, 92, 122};
        int[] glyphX = {3, 3, 4, 3, 4};
        OfficeIcon[] glyphs = {
            OfficeIcon.OPEN,
            OfficeIcon.SAVE,
            OfficeIcon.CUT,
            OfficeIcon.COPY,
            OfficeIcon.PASTE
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
                            () -> {
                                if (icon == 0)
                                    pathDialog(
                                            I18n.get("screen.kuayue.compiler.open_project"),
                                            path(),
                                            v -> send(OPEN, null, v));
                                else if (icon == 1) send(SAVE, null);
                                else unavailable(names[icon]);
                            });
            control.style(
                    s -> s.overlayTexture(texture(p -> glyphs[icon].draw(p.g, glyphX[icon], 3))));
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
        button(
                desktop,
                "delete",
                I18n.get("screen.kuayue.compiler.delete"),
                154,
                44,
                32,
                22,
                true,
                this::deleteSelected);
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
                                        texture(
                                                p ->
                                                        p.center(
                                                                I18n.get(
                                                                        "screen.kuayue.compiler.undo"),
                                                                0,
                                                                5,
                                                                32,
                                                                BLACK))));
        label(desktop, I18n.get("screen.kuayue.compiler.journey"), 229, 48, BLACK);
        input(routeField, "route_number", "", 257, 45, 27, 20, desktop);
        routeField.setTextValidator(s -> s.matches("[0-9]{0,8}"));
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
                                            p.text(
                                                    down
                                                            ? I18n.get(
                                                                    "screen.kuayue.compiler.down")
                                                            : I18n.get("screen.kuayue.compiler.up"),
                                                    3,
                                                    3,
                                                    WHITE);
                                            p.arrow(41, 8, false, BLACK);
                                        })));
        button(
                desktop,
                "show_route",
                I18n.get("screen.kuayue.compiler.show_journey"),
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
        button(
                desktop,
                "check_up",
                I18n.get("screen.kuayue.compiler.check_up"),
                424,
                44,
                53,
                23,
                true,
                () -> send(CHECK, null));
        button(
                desktop,
                "check_down",
                I18n.get("screen.kuayue.compiler.check_down"),
                479,
                44,
                55,
                23,
                true,
                () -> send(CHECK, null));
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
        button(
                desktop,
                "search_previous",
                I18n.get("screen.kuayue.compiler.previous"),
                643,
                44,
                30,
                23,
                true,
                () -> search(-1));
        button(
                desktop,
                "search_next",
                I18n.get("screen.kuayue.compiler.next"),
                675,
                44,
                30,
                23,
                true,
                () -> search(1));
        searchPopup = new UIElement();
        at(desktop, searchPopup, 546, 65, 95, 200);
        searchPopup.style(s -> s.zIndex(50));
        String[] kinds = {
            I18n.get("screen.kuayue.compiler.track_gradient"),
            I18n.get("screen.kuayue.compiler.speed_restriction"),
            I18n.get("screen.kuayue.compiler.track_information"),
            I18n.get("screen.kuayue.compiler.station_information"),
            I18n.get("screen.kuayue.compiler.mileage_change"),
            I18n.get("screen.kuayue.compiler.curve"),
            I18n.get("screen.kuayue.compiler.bridge"),
            I18n.get("screen.kuayue.compiler.tunnel"),
            I18n.get("screen.kuayue.compiler.voice_prompt"),
            I18n.get("screen.kuayue.compiler.comment")
        };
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
        String[] labels = {
            I18n.get("screen.kuayue.compiler.basic_information"),
            I18n.get("screen.kuayue.compiler.speed_restrictions"),
            I18n.get("screen.kuayue.compiler.signals"),
            I18n.get("screen.kuayue.compiler.station_codes"),
            I18n.get("screen.kuayue.compiler.signalling_system"),
            I18n.get("screen.kuayue.compiler.locomotive_depot"),
            I18n.get("screen.kuayue.compiler.curve_view")
        };
        int x = 169;
        for (int i = 0; i < labels.length; i++) {
            String value = labels[i];
            int tabIndex = i;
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
                        if (tabIndex == 4 || tabIndex == 5) {
                            message(
                                    value,
                                    I18n.get("screen.kuayue.compiler.is_currently_unavailable"));
                            return;
                        }
                        activeKind =
                                switch (tabIndex) {
                                    case 1 -> Kind.LIMIT;
                                    case 2 -> Kind.SIGNAL;
                                    case 3 -> Kind.STATION;
                                    case 6 -> Kind.CURVE;
                                    default -> null;
                                };
                        table.clearSelection();
                        table.offset(0);
                    });
            x += w;
        }
        button(
                desktop,
                "tmis",
                I18n.get("screen.kuayue.compiler.tmis_station_code"),
                685,
                73,
                65,
                23,
                true,
                () -> unavailable(I18n.get("screen.kuayue.compiler.tmis_station_code")));
        button(
                desktop,
                "track_number",
                I18n.get("screen.kuayue.compiler.engineering_line_code"),
                781,
                73,
                81,
                23,
                true,
                () -> unavailable(I18n.get("screen.kuayue.compiler.engineering_line_code")));
    }

    private record TreeLine(UUID journeyId, UUID normalId, int direction, String text, boolean last) {}

    private List<TreeLine> treeLines() {
        var lines = new ArrayList<TreeLine>();
        for (var item : project().journeys()) {
            if (item.reverse()) continue;
            var reverse = project().reverseOf(item.id()).filter(j -> !j.inactive()).orElse(null);
            String heading = item.number() + I18n.get("screen.kuayue.compiler.journey_53");
            if (reverse != null)
                heading += I18n.get("screen.kuayue.compiler.reverse_pair", reverse.number());
            lines.add(new TreeLine(item.id(), item.id(), -1, heading, false));
            if (collapsed.contains(item.id())) continue;
            addEntries(lines, item, item.id(), reverse == null);
            if (reverse != null) addEntries(lines, reverse, item.id(), true);
        }
        return lines;
    }

    private static void addEntries(List<TreeLine> lines, LkjData.Journey item, UUID normal, boolean last) {
        for (int i = 0; i < 2; i++) {
            var text = I18n.get("screen.kuayue.compiler." + (i == 0 ? "up" : "down"));
            if (item.reverse()) text = I18n.get("screen.kuayue.compiler.reverse_entry", text);
            lines.add(new TreeLine(item.id(), normal, i, text, last && i == 1));
        }
    }

    private void journeyNumbers(UUID normalId) {
        if (workspace.view == null || recordRequest.pending()) return;
        var normal = project().journey(normalId).orElseThrow();
        var pair = project().reverseOf(normalId).orElse(null);
        long revision = workspace.view.revision();
        var panel = modal(I18n.get("screen.kuayue.compiler.current_journey_properties"), 410, 210);
        label(panel, I18n.get("screen.kuayue.compiler.normal_number"), 24, 52, BLACK);
        var number = input(panel, "journey_number", Integer.toString(normal.number()), 200, 45, 180, 28);
        label(panel, I18n.get("screen.kuayue.compiler.reverse_number"), 24, 91, BLACK);
        var reverse = input(panel, "journey_reverse_number",
                pair == null || pair.inactive() ? "" : Integer.toString(pair.number()), 200, 84, 180, 28);
        reverse.setActive(pair != null);
        label(panel, I18n.get("screen.kuayue.compiler." + (pair == null ? "no_pair" : "blank_pair")),
                24, 126, SHADOW);
        button(panel, "journey_numbers_ok", I18n.get("screen.kuayue.compiler.ok"), 170, 164, 100, 28, () -> {
            if (recordRequest.submit(() -> workspace.renumber(normalId, revision,
                    number.getValue().strip(), reverse.getValue().strip()))) {
                localStatus = "";
                dismissDialog();
            }
        });
        button(panel, "journey_numbers_cancel", I18n.get("screen.kuayue.compiler.cancel"),
                280, 164, 100, 28, this::dismissDialog);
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
                            int end = item.last ? TREE_CENTER_Y + 1 : TREE_ROW_HEIGHT;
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
                                        ? OfficeIcon.ACTIVE_BRANCH
                                        : OfficeIcon.BRANCH;
                        glyph.draw(p.g, item.direction < 0 ? 19 : 38, y);
                        int left = item.direction < 0 ? 40 : 59;
                        if (CompilerPaint.textWidth(item.text) > 139 - left)
                            p.center(item.text, left, y + 2, 140 - left, BLACK);
                        else p.text(item.text, left, y + 2, BLACK);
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
                        if (e.button == 1) journeyNumbers(item.normalId);
                        else if (e.button != 0) return;
                        else if (item.direction < 0) {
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
        table.mount(desktop);
        scrollbar(719, 98, 559, false);
    }

    private void tableClicked(int index, boolean shift) {
        var rows = rows();
        var clicked = index >= 0 && index < rows.size() ? trackOf(rows.get(index)) : null;
        var next =
                CompilerBranches.clickSelection(
                        List.copyOf(selectedTracks), clicked == null ? null : clicked.id(), shift);
        selectedTracks.clear();
        selectedTracks.addAll(next);
        selectRow(index);
    }

    private void scrollbar(int x, int y, int height, boolean treeBar) {
        var bar = new UIElement();
        bar.setId(treeBar ? "tree_scrollbar" : "table_scrollbar");
        at(desktop, bar, x, y, 18, height);
        bar.setFocusable(true);
        int visible = treeBar ? 38 : 31;
        Supplier<CompilerScroll> geometry =
                () ->
                        CompilerScroll.of(
                                height,
                                treeBar ? treeLines().size() : rows().size(),
                                visible,
                                treeBar ? treeOffset : table.offset());
        java.util.function.IntConsumer setOffset =
                value -> {
                    if (treeBar) treeOffset = value;
                    else table.offset(value);
                };
        boolean[] dragging = {false};
        float[] grab = {0};
        paint(
                bar,
                p -> {
                    var scroll = geometry.get();
                    setOffset.accept(scroll.offset());
                    p.scrollbar(height, scroll);
                });
        bar.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0) return;
                    var scroll = geometry.get();
                    float local = bar.getLocalMouse(e.x, e.y).y - bar.getPositionY();
                    bar.focus();
                    if (local < CompilerScroll.ARROW) setOffset.accept(scroll.move(-1));
                    else if (local >= height - CompilerScroll.ARROW)
                        setOffset.accept(scroll.move(1));
                    else if (local >= scroll.thumbTop()
                            && local < scroll.thumbTop() + scroll.thumbHeight()) {
                        dragging[0] = scroll.maximum() > 0;
                        grab[0] = local - scroll.thumbTop();
                        if (dragging[0]) bar.startDrag(bar, IGuiTexture.EMPTY);
                    } else
                        setOffset.accept(
                                scroll.move(local < scroll.thumbTop() ? -visible : visible));
                    e.stopPropagation();
                });
        bar.addEventListener(
                UIEvents.DRAG_SOURCE_UPDATE,
                e -> {
                    if (!dragging[0]) return;
                    float local = bar.getLocalMouse(e.x, e.y).y - bar.getPositionY();
                    setOffset.accept(geometry.get().drag(local - grab[0]));
                    e.stopPropagation();
                });
        bar.addEventListener(UIEvents.DRAG_END, e -> dragging[0] = false);
        bar.addEventListener(UIEvents.MOUSE_UP, e -> dragging[0] = false);
        bar.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    setOffset.accept(geometry.get().move(e.deltaY > 0 ? -3 : 3));
                    e.stopPropagation();
                });
        bar.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    var scroll = geometry.get();
                    int next =
                            switch (e.keyCode) {
                                case GLFW.GLFW_KEY_HOME -> 0;
                                case GLFW.GLFW_KEY_END -> scroll.maximum();
                                case GLFW.GLFW_KEY_UP -> scroll.move(-1);
                                case GLFW.GLFW_KEY_DOWN -> scroll.move(1);
                                case GLFW.GLFW_KEY_PAGE_UP -> scroll.move(-visible);
                                case GLFW.GLFW_KEY_PAGE_DOWN -> scroll.move(visible);
                                default -> -1;
                            };
                    if (next >= 0) {
                        setOffset.accept(next);
                        e.stopPropagation();
                    }
                });
    }

    private void properties() {
        at(desktop, properties, 741, 98, 614, 559);
        label(
                properties,
                I18n.get("screen.kuayue.compiler.select_a_record_to_view_or_edit_its_properties"),
                12,
                12,
                SHADOW);
    }

    /**
     * The 支 button sits on the main window, not only inside the edit menu, so the branch workflow
     * is reachable while a stock is table.selected(). Shift-selected stocks are the batch targets.
     */
    private void branchEntry() {
        // The 支 entry lives in the free bottom-right band, right of the category strip and below
        // the properties panel. It must not share a hit area with the tabs or any record control.
        button(
                desktop,
                "branch_entry",
                I18n.get("screen.kuayue.compiler.br"),
                1010,
                661,
                34,
                32,
                true,
                this::openBranchDialog);
        button(
                desktop,
                "branch_list_open",
                I18n.get("screen.kuayue.compiler.branch_list"),
                1050,
                661,
                90,
                32,
                true,
                this::focusBranchListing);
        button(
                desktop,
                "branch_tab",
                I18n.get("screen.kuayue.compiler.branch"),
                1146,
                661,
                60,
                32,
                true,
                this::openBranchDialog);
        label(desktop, I18n.get("screen.kuayue.compiler.select_a_track_first"), 1212, 669, BLUE);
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
        paint(
                branchList,
                p -> {
                    var stock = branchStock();
                    int visible = branchVisibleRows();
                    p.frame(0, 0, 596, DOCK_HEIGHT, true);
                    p.fill(1, 1, 594, 18, 0xffe8e8e8);
                    if (stock == null) {
                        p.text(
                                I18n.get(
                                        "screen.kuayue.compiler.branch_list_for_the_selected_track"),
                                6,
                                4,
                                SHADOW);
                        return;
                    }
                    var items = CompilerBranches.rows(project(), stock);
                    p.text(
                            fit(
                                    I18n.get("screen.kuayue.compiler.track")
                                            + stock.number()
                                            + I18n.get("screen.kuayue.compiler.track_61")
                                            + stock.name()
                                            + I18n.get("screen.kuayue.compiler.branches"),
                                    470),
                            6,
                            4,
                            BLACK);
                    if (items.isEmpty()) {
                        p.text(
                                I18n.get(
                                        "screen.kuayue.compiler.no_branches_click_br_to_add_one_the_00_main_line_record_is_hidde"),
                                6,
                                24,
                                SHADOW);
                        return;
                    }
                    int start = branchWindowStart(items.size(), stock);
                    for (int slot = 0; slot < visible && start + slot < items.size(); slot++) {
                        int index = start + slot;
                        int y = 22 + slot * 24;
                        if (index == branchListSelected) p.fill(3, y, 560, 22, SELECT);
                        p.text(
                                fit(
                                        CompilerBranches.rowText(
                                                project(), stock, items.get(index)),
                                        470),
                                8,
                                y + 3,
                                index == branchListSelected ? WHITE : BLACK);
                        p.text(
                                I18n.get("screen.kuayue.compiler.edit"),
                                512,
                                y + 3,
                                index == branchListSelected ? WHITE : BLUE);
                        p.text(
                                I18n.get("screen.kuayue.compiler.del"),
                                540,
                                y + 3,
                                index == branchListSelected ? WHITE : 0xffb00000);
                    }
                });
        branchList.setOverflowVisible(false);
        branchList.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    var stock = branchStock();
                    if (stock == null) return;
                    var items = CompilerBranches.rows(project(), stock);
                    int start = branchWindowStart(items.size(), stock);
                    float localY = branchList.getLocalMouse(e.x, e.y).y - branchList.getPositionY();
                    int slot = (int) ((localY - 22) / 24);
                    if (slot < 0 || slot >= branchVisibleRows() || start + slot >= items.size())
                        return;
                    var choice = items.get(start + slot);
                    branchListSelected = start + slot;
                    float localX = branchList.getLocalMouse(e.x, e.y).x - branchList.getPositionX();
                    if (localX >= 532) {
                        long revision = workspace.view.revision();
                        UUID route = routeId;
                        confirm(
                                I18n.get("screen.kuayue.compiler.delete_branch"),
                                I18n.get(
                                        "screen.kuayue.compiler.validation_will_report_references_affected_by_this_deletion"),
                                () -> sendBranchEdit(route, revision, stock.id(), choice.id()));
                    } else {
                        branchDialog(stock.id().toString(), choice.id().toString());
                    }
                    e.stopPropagation();
                });
        // A real scrollbar over this stock's own list, matching the table/tree bars.
        var bar = new UIElement();
        bar.setId("branch_scrollbar");
        at(branchList, bar, 596, 20, 18, DOCK_HEIGHT - 22);
        bar.setFocusable(true);
        boolean[] dragging = {false};
        float[] grab = {0};
        Supplier<CompilerScroll> geometry =
                () -> {
                    var stock = branchStock();
                    int total = stock == null ? 0 : CompilerBranches.rows(project(), stock).size();
                    return CompilerScroll.of(
                            DOCK_HEIGHT - 22,
                            total,
                            branchVisibleRows(),
                            stock == null ? 0 : branchListOffset.getOrDefault(stock.id(), 0));
                };
        java.util.function.IntConsumer setOffset =
                value -> {
                    var stock = branchStock();
                    if (stock != null) branchListOffset.put(stock.id(), value);
                };
        paint(
                bar,
                p -> {
                    var scroll = geometry.get();
                    setOffset.accept(scroll.offset());
                    p.scrollbar(DOCK_HEIGHT - 22, scroll);
                });
        bar.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    var scroll = geometry.get();
                    float local = bar.getLocalMouse(e.x, e.y).y - bar.getPositionY();
                    if (local < CompilerScroll.ARROW) setOffset.accept(scroll.move(-1));
                    else if (local >= DOCK_HEIGHT - 22 - CompilerScroll.ARROW)
                        setOffset.accept(scroll.move(1));
                    else if (local >= scroll.thumbTop()
                            && local < scroll.thumbTop() + scroll.thumbHeight()) {
                        dragging[0] = scroll.maximum() > 0;
                        grab[0] = local - scroll.thumbTop();
                        if (dragging[0]) bar.startDrag(bar, IGuiTexture.EMPTY);
                    } else
                        setOffset.accept(
                                scroll.move(
                                        local < scroll.thumbTop()
                                                ? -branchVisibleRows()
                                                : branchVisibleRows()));
                    e.stopPropagation();
                });
        bar.addEventListener(
                UIEvents.DRAG_SOURCE_UPDATE,
                e -> {
                    if (!dragging[0]) return;
                    float local = bar.getLocalMouse(e.x, e.y).y - bar.getPositionY();
                    setOffset.accept(geometry.get().drag(local - grab[0]));
                    e.stopPropagation();
                });
        bar.addEventListener(UIEvents.DRAG_END, e -> dragging[0] = false);
        bar.addEventListener(UIEvents.MOUSE_UP, e -> dragging[0] = false);
        bar.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    setOffset.accept(geometry.get().move(e.deltaY > 0 ? -1 : 1));
                    e.stopPropagation();
                });
    }

    /** Focus the docked list for the selected stock instead of opening a separate window. */
    private void focusBranchListing() {
        if (branchStock() == null) {
            message(
                    I18n.get("screen.kuayue.compiler.branch_list"),
                    I18n.get(
                            "screen.kuayue.compiler.select_a_track_record_or_one_of_its_branch_records_first"));
            return;
        }
        branchList.setDisplay(true);
        branchList.focus();
    }

    /** The stock whose independent list is docked; only stock-related selections qualify. */
    private LkjData.Track branchStock() {
        return table.selected() >= 0 && table.selected() < rows().size()
                ? trackOf(rows().get(table.selected()))
                : null;
    }

    /** Rows that fit the dock band without scrolling. */
    private static int branchVisibleRows() {
        return Math.max(1, (DOCK_HEIGHT - 24) / 24);
    }

    private int branchWindowStart(int size, LkjData.Track stock) {
        return CompilerBranches.windowStart(
                size, branchListOffset.getOrDefault(stock.id(), 0), branchVisibleRows());
    }

    private void categories() {
        String[] names = {
            I18n.get("screen.kuayue.compiler.in_out"),
            I18n.get("screen.kuayue.compiler.out"),
            I18n.get("screen.kuayue.compiler.in"),
            I18n.get("screen.kuayue.compiler.block"),
            I18n.get("screen.kuayue.compiler.adv"),
            I18n.get("screen.kuayue.compiler.perm"),
            I18n.get("screen.kuayue.compiler.split"),
            I18n.get("screen.kuayue.compiler.2adv"),
            I18n.get("screen.kuayue.compiler.stn"),
            I18n.get("screen.kuayue.compiler.trk"),
            I18n.get("screen.kuayue.compiler.trk_79"),
            I18n.get("screen.kuayue.compiler.grad"),
            I18n.get("screen.kuayue.compiler.voice"),
            I18n.get("screen.kuayue.compiler.mileage"),
            I18n.get("screen.kuayue.compiler.speed"),
            I18n.get("screen.kuayue.compiler.curve_84"),
            I18n.get("screen.kuayue.compiler.brg"),
            I18n.get("screen.kuayue.compiler.tun"),
            I18n.get("screen.kuayue.compiler.crossing"),
            I18n.get("screen.kuayue.compiler.neutral"),
            I18n.get("screen.kuayue.compiler.ground"),
            I18n.get("screen.kuayue.compiler.branch"),
            I18n.get("screen.kuayue.compiler.journey"),
            I18n.get("screen.kuayue.compiler.reverse"),
            I18n.get("screen.kuayue.compiler.mark"),
            I18n.get("screen.kuayue.compiler.comment"),
            I18n.get("screen.kuayue.compiler.end"),
            I18n.get("screen.kuayue.compiler.br_93"),
            I18n.get("screen.kuayue.compiler.point"),
            "GPS",
            I18n.get("screen.kuayue.compiler.adv")
        };
        int[] ends = {
            203, 227, 251, 275, 298, 321, 352, 377, 398, 420, 454, 474, 498, 531, 563, 587, 611,
            635, 668, 698, 730, 760, 789, 820, 845, 877, 909, 936, 956, 980, 1004
        };
        int x = 170;
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            int categoryIndex = i;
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
                            () -> categoryAction(categoryIndex, name))
                    .style(
                            s ->
                                    s.overlayTexture(
                                            texture(p -> p.centerLarge(name, 0, 7, width, BLACK))));
            x += width;
        }
    }

    private void dialog() {
        dialogs.mount(desktop);
    }

    private void unavailable(String title) {
        message(title, I18n.get("screen.kuayue.compiler.is_currently_unavailable"));
    }

    private void deleteSelected() {
        if (recordRequest.pending() || table.selected() < 0 || table.selected() >= rows().size())
            return;
        var row = rows().get(table.selected());
        var target = workspace.target(routeId, row);
        boolean paired = row.kind() == Kind.ROUTE && project().reverseOf(journeyId).isPresent();
        confirm(
                I18n.get("screen.kuayue.compiler.delete_record"),
                I18n.get(paired ? "screen.kuayue.compiler.delete_pair_path"
                        : "screen.kuayue.compiler.validation_will_locate_references_affected_by_this_deletion"),
                () -> sendRecord(DELETE, target, java.util.Map.of()));
    }

    private void menuAction(int index, String title) {
        if (recordRequest.pending()) return;
        switch (index) {
            case 0 -> fileMenu();
            case 1 ->
                    message(
                            title,
                            I18n.get(
                                    "screen.kuayue.compiler.set_the_work_disk_output_directory_in_the_file_menu"));
            case 2 -> editMenu();
            case 5 -> compileMenu();
            case 6 -> beginImport();
            case 8 ->
                    message(
                            I18n.get("screen.kuayue.compiler.editing_workflow"),
                            I18n.get(
                                            "screen.kuayue.compiler.new_open_choose_a_line_and_endpoints_during_import_review_both_d")
                                    + I18n.get(
                                            "screen.kuayue.compiler.import_adds_a_journey_and_preserves_existing_journeys_compilatio")
                                    + I18n.get(
                                            "screen.kuayue.compiler.compilation_saves_the_current_snapshot_first_and_keeps_previous_")
                                    + I18n.get(
                                            "screen.kuayue.compiler.units_are_km_for_mileage_m_for_position_and_length_for_gradient_"));
            default -> unavailable(title);
        }
    }

    private void categoryAction(int index, String title) {
        if (recordRequest.pending()) return;
        var kind =
                switch (index) {
                    case 1, 2, 3 -> Kind.SIGNAL;
                    case 8 -> Kind.STATION;
                    case 9 -> Kind.TRACK;
                    case 11 -> Kind.GRADE;
                    case 13 -> Kind.MILEAGE;
                    case 14 -> Kind.LIMIT;
                    case 15 -> Kind.CURVE;
                    case 16, 17, 18 -> Kind.FACILITY;
                    case 19 -> Kind.NEUTRAL;
                    case 21 -> Kind.CONNECTION;
                    case 22 -> Kind.ROUTE;
                    default -> null;
                };
        String subtype =
                switch (index) {
                    case 1 -> "EXIT";
                    case 2 -> "ENTRY";
                    case 3 -> "BLOCK";
                    case 16 -> "BRIDGE";
                    case 17 -> "TUNNEL";
                    case 18 -> "CROSSING";
                    default -> "";
                };
        if (kind != null) newRecord(kind, subtype);
        else unavailable(title);
    }

    boolean dismissDialog() {
        return dialogs.dismiss();
    }

    private void selectRoute(int value, boolean down) {
        var matches = project().journeys().stream().filter(r -> !r.inactive() && r.number() == value).toList();
        if (matches.size() != 1) {
            if (matches.size() > 1)
                message(
                        I18n.get("screen.kuayue.compiler.duplicate_journey_number"),
                        I18n.get(
                                "screen.kuayue.compiler.select_the_journey_in_the_tree_and_correct_its_duplicate_number_"));
            return;
        }
        selectJourney(matches.getFirst().id(), down);
    }

    private void selectJourney(UUID id, boolean down) {
        if (recordRequest.pending()) return;
        var journey = project().journey(id).orElse(null);
        if (journey == null) return;
        if (journey.inactive()) journey = project().journey(journey.reverseOf()).orElseThrow();
        journeyId = journey.id();
        route = journey.number();
        routeId = journey.routeId(down ? LkjData.LineDirection.DOWN : LkjData.LineDirection.UP);
        this.down = down;
        routeField.setValue(Integer.toString(route), false);
        table.clearSelection();
        table.offset(0);
        selectedTracks.clear();
        properties.clearAllChildren();
        properties.setDisplay(true);
        if (routeId == null)
            label(
                    properties,
                    (down
                                    ? I18n.get("screen.kuayue.compiler.down")
                                    : I18n.get("screen.kuayue.compiler.up"))
                            + I18n.get("screen.kuayue.compiler.data_has_not_been_prepared"),
                    12,
                    12,
                    SHADOW);
    }

    private void changeRoute(int delta) {
        int number = route;
        try {
            number = Integer.parseInt(routeField.getRawText());
        } catch (NumberFormatException ignored) {
            /* Restore the last usable route number. */
        }
        selectRoute(Math.max(0, Math.min(99_999_999, number + delta)), down);
    }

    private void selectRow(int value) {
        if (recordRequest.pending()) return;
        if (rows().isEmpty()) return;
        table.select(value);
        form(rows().get(table.selected()));
        branchList.setDisplay(branchStock() != null);
    }

    private void search(int direction) {
        var rows = rows();
        for (int i = 1; i <= rows.size(); i++) {
            int at = Math.floorMod(table.selected() + direction * i, rows.size());
            if (detailName(rows.get(at)).equals(searchKind)) {
                selectRow(at);
                table.offset(Math.max(0, at - 15));
                return;
            }
        }
    }

    private void scrollTree(int delta) {
        treeOffset = Math.clamp(treeOffset + delta, 0, Math.max(0, treeLines().size() - 38));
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

    private LkjData.Project project() {
        return workspace.project;
    }

    private List<Row> rows() {
        return CompilerRows.ordered(project(), routeId, activeKind);
    }

    private LkjData.Route currentRoute() {
        return project().routes().stream()
                .filter(r -> r.id().equals(routeId))
                .findFirst()
                .orElse(null);
    }

    private String path() {
        return workspace.view == null ? "lkj/default/project.nbt" : workspace.view.projectPath();
    }

    private String directory() {
        return workspace.view == null ? "lkj/default/output" : workspace.view.directory();
    }

    private String status() {
        return !localStatus.isEmpty()
                ? localStatus
                : workspace.view == null
                        ? I18n.get("screen.kuayue.compiler.waiting_for_the_server")
                        : workspace.view.status().getString();
    }

    private void sendRecord(
            LkjWorkspace.Operation operation,
            LkjWorkspaceClient.Target target,
            java.util.Map<String, String> fields) {
        if (recordRequest.pending()) return;
        localStatus = "";
        try {
            if (recordRequest.submit(() -> workspace.change(operation, target, fields))) {
                properties.setDisplay(false);
                localStatus = I18n.get("screen.kuayue.compiler.processing_record");
            }
        } catch (IllegalArgumentException invalid) {
            localStatus = LkjWorkspace.failureText(invalid).getString();
        }
    }

    private void send(LkjWorkspace.Operation op, UUID target, String... values) {
        if (recordRequest.pending()) return;
        localStatus = "";
        try {
            if (op == EDIT || op == DELETE || op == UNDO) {
                if (recordRequest.submit(() -> workspace.action(op, target, values))) {
                    // Preserve the draft for a failed request, but withdraw its stale indices.
                    properties.setDisplay(false);
                    localStatus = I18n.get("screen.kuayue.compiler.processing_record");
                }
                return;
            }
            workspace.action(op, target, values);
        } catch (IllegalArgumentException invalid) {
            localStatus = LkjWorkspace.failureText(invalid).getString();
        }
    }

    private void fileMenu() {
        var panel = modal(I18n.get("screen.kuayue.compiler.file"), 440, 300);
        button(
                panel,
                "file_new",
                I18n.get("screen.kuayue.compiler.new_project"),
                25,
                45,
                180,
                32,
                this::newProject);
        button(
                panel,
                "file_open",
                I18n.get("screen.kuayue.compiler.open_project"),
                230,
                45,
                180,
                32,
                () ->
                        pathDialog(
                                I18n.get("screen.kuayue.compiler.open_project"),
                                path(),
                                v -> send(OPEN, null, v)));
        button(
                panel,
                "file_save",
                I18n.get("screen.kuayue.compiler.save_project"),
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
                I18n.get("screen.kuayue.compiler.save_project_as"),
                230,
                95,
                180,
                32,
                () ->
                        pathDialog(
                                I18n.get("screen.kuayue.compiler.save_project"),
                                path(),
                                v -> send(SAVE, null, v)));
        button(
                panel,
                "file_output",
                I18n.get("screen.kuayue.compiler.output_directory"),
                25,
                145,
                180,
                32,
                () ->
                        pathDialog(
                                I18n.get(
                                        "screen.kuayue.compiler.output_directory_on_the_work_disk"),
                                directory(),
                                v -> send(OUTPUT, null, v)));
        button(
                panel,
                "file_return",
                I18n.get("screen.kuayue.compiler.back"),
                230,
                225,
                180,
                32,
                this::dismissDialog);
    }

    private void compileMenu() {
        var panel = modal(I18n.get("screen.kuayue.compiler.compile_data"), 420, 230);
        button(
                panel,
                "menu_check",
                I18n.get("screen.kuayue.compiler.validate_project"),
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
                I18n.get("screen.kuayue.compiler.save_and_compile"),
                220,
                55,
                170,
                32,
                () -> {
                    dismissDialog();
                    send(COMPILE, null);
                });
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.validate_every_journey_and_its_optional_connections"),
                25,
                112,
                BLACK);
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.save_the_current_snapshot_before_compiling_keep_previous_output_"),
                25,
                137,
                BLACK);
        button(
                panel,
                "compile_return",
                I18n.get("screen.kuayue.compiler.back"),
                150,
                175,
                120,
                30,
                this::dismissDialog);
    }

    private void editMenu() {
        var panel = modal(I18n.get("screen.kuayue.compiler.edit_data"), 510, 330);
        button(
                panel,
                "edit_journey",
                I18n.get("screen.kuayue.compiler.current_journey_properties"),
                25,
                50,
                220,
                32,
                () -> {
                    var routeRow =
                            LkjProjectEdits.rows(project(), routeId).stream()
                                    .filter(row -> row.kind() == Kind.ROUTE)
                                    .findFirst();
                    dismissDialog();
                    routeRow.ifPresent(this::form);
                });
        button(
                panel,
                "edit_new_journey",
                I18n.get("screen.kuayue.compiler.add_journey"),
                265,
                50,
                220,
                32,
                () -> {
                    dismissDialog();
                    newRecord(Kind.ROUTE);
                });
        button(
                panel,
                "edit_connection",
                I18n.get("screen.kuayue.compiler.add_branch_section"),
                25,
                105,
                220,
                32,
                () -> {
                    dismissDialog();
                    newRecord(Kind.CONNECTION);
                });
        button(
                panel,
                "edit_choice",
                I18n.get("screen.kuayue.compiler.add_branch_siding_option"),
                265,
                105,
                220,
                32,
                () -> {
                    dismissDialog();
                    newRecord(Kind.CHOICE);
                });
        button(
                panel,
                "edit_correction",
                I18n.get("screen.kuayue.compiler.add_correction_point"),
                25,
                160,
                220,
                32,
                () -> {
                    dismissDialog();
                    newRecord(Kind.CORRECTION);
                });
        button(
                panel,
                "edit_combination",
                I18n.get("screen.kuayue.compiler.branch_and_siding_combinations"),
                265,
                160,
                220,
                32,
                () -> {
                    dismissDialog();
                    newRecord(Kind.COMBINATION);
                });
        // 支 entry: the confirmed branch target binds to every Shift-selected stock.
        button(
                panel,
                "edit_branch",
                I18n.get("screen.kuayue.compiler.branch_br"),
                25,
                215,
                460,
                32,
                () -> {
                    dismissDialog();
                    openBranchDialog();
                });
        button(
                panel,
                "edit_return",
                I18n.get("screen.kuayue.compiler.back"),
                355,
                278,
                130,
                32,
                this::dismissDialog);
    }

    private void newProject() {
        var panel = modal(I18n.get("screen.kuayue.compiler.new_project"), 570, 260);
        label(panel, I18n.get("screen.kuayue.compiler.project_name"), 25, 52, BLACK);
        var name =
                input(
                        panel,
                        "project_name",
                        I18n.get("screen.kuayue.compiler.new_project"),
                        155,
                        45,
                        380,
                        28);
        label(
                panel,
                I18n.get("screen.kuayue.compiler.project_path_on_the_work_disk"),
                25,
                104,
                BLACK);
        var path = input(panel, "project_path", path(), 155, 97, 380, 28);
        button(
                panel,
                "new_confirm",
                I18n.get("screen.kuayue.compiler.create"),
                305,
                195,
                100,
                30,
                () -> {
                    send(NEW, null, name.getValue(), path.getValue());
                    dismissDialog();
                });
        button(
                panel,
                "new_cancel",
                I18n.get("screen.kuayue.compiler.cancel"),
                430,
                195,
                100,
                30,
                this::dismissDialog);
    }

    private void pathDialog(String title, String current, Consumer<String> accept) {
        var panel = modal(title, 620, 210);
        label(
                panel,
                I18n.get("screen.kuayue.compiler.relative_path_on_the_work_disk"),
                25,
                50,
                BLACK);
        var field = input(panel, "path", current, 25, 78, 570, 30);
        button(
                panel,
                "path_confirm",
                I18n.get("screen.kuayue.compiler.ok"),
                350,
                150,
                110,
                30,
                () -> {
                    accept.accept(field.getValue());
                    dismissDialog();
                });
        button(
                panel,
                "path_cancel",
                I18n.get("screen.kuayue.compiler.cancel"),
                480,
                150,
                110,
                30,
                this::dismissDialog);
    }

    private String stationNumber(UUID id) {
        return project().stations().stream()
                .filter(s -> s.id().equals(id))
                .map(s -> "" + s.number())
                .findFirst()
                .orElse("");
    }

    private final class ImportDraft {
        final long revision = workspace.view.revision();
        final UUID normal = project().journey(journeyId)
                .map(j -> j.reverse() ? j.reverseOf() : j.id()).orElse(null);
        String upLine = "", downLine = "", start = "", end = "", up = "", down = "", name = "";
    }

    private void beginImport() {
        send(SURVEY_LIBRARY, null);
    }

    private void importDialog(ImportDraft draft) {
        var options =
                workspace.view == null
                        ? List.<cn.kycraft.kuayue.driving.survey.LkjSurveyImport.ImportOption>of()
                        : workspace.view.importOptions();
        if (options.isEmpty()) {
            message(
                    I18n.get("screen.kuayue.compiler.import_the_bound_survey_document"),
                    I18n.get(
                            "screen.kuayue.compiler.no_complete_routes_are_available_save_the_line_stations_and_conn"));
            return;
        }
        var panel =
                modal(
                        I18n.get("screen.kuayue.compiler.import_the_bound_survey_document"),
                        1000,
                        570);
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.choose_lines_endpoints_and_actual_routes_in_both_directions_to_c"),
                24,
                42,
                BLACK);
        label(panel, I18n.get("screen.kuayue.compiler.up_line"), 24, 85, BLACK);
        label(panel, I18n.get("screen.kuayue.compiler.down_line"), 510, 85, BLACK);
        var upLines =
                options.stream()
                        .filter(option -> option.direction() == LkjData.LineDirection.UP)
                        .map(
                                option ->
                                        new CompilerReferencePicker.Option(
                                                option.lineId().toString(), option.lineName()))
                        .distinct()
                        .toList();
        var downLines =
                options.stream()
                        .filter(option -> option.direction() == LkjData.LineDirection.DOWN)
                        .map(
                                option ->
                                        new CompilerReferencePicker.Option(
                                                option.lineId().toString(), option.lineName()))
                        .distinct()
                        .toList();
        referenceField(
                panel,
                "import_up_line",
                draft.upLine,
                upLines,
                24,
                106,
                460,
                27,
                value -> {
                    draft.upLine = value;
                    draft.start = draft.end = draft.up = draft.down = "";
                    importDialog(draft);
                });
        referenceField(
                panel,
                "import_down_line",
                draft.downLine,
                downLines,
                510,
                106,
                460,
                27,
                value -> {
                    draft.downLine = value;
                    draft.down = "";
                    importDialog(draft);
                });
        var upper =
                options.stream()
                        .filter(
                                option ->
                                        option.direction() == LkjData.LineDirection.UP
                                                && option.lineId().toString().equals(draft.upLine))
                        .toList();
        label(panel, I18n.get("screen.kuayue.compiler.up_origin_station"), 24, 157, BLACK);
        label(panel, I18n.get("screen.kuayue.compiler.up_destination_station"), 510, 157, BLACK);
        referenceField(
                panel,
                "import_start",
                draft.start,
                upper.stream()
                        .map(
                                option ->
                                        new CompilerReferencePicker.Option(
                                                option.startStationId().toString(),
                                                option.startStationName()))
                        .distinct()
                        .toList(),
                24,
                178,
                460,
                27,
                value -> {
                    draft.start = value;
                    draft.end = draft.up = draft.down = "";
                    importDialog(draft);
                });
        referenceField(
                panel,
                "import_end",
                draft.end,
                upper.stream()
                        .filter(option -> option.startStationId().toString().equals(draft.start))
                        .map(
                                option ->
                                        new CompilerReferencePicker.Option(
                                                option.endStationId().toString(),
                                                option.endStationName()))
                        .distinct()
                        .toList(),
                510,
                178,
                460,
                27,
                value -> {
                    draft.end = value;
                    draft.up = draft.down = "";
                    importDialog(draft);
                });
        label(panel, I18n.get("screen.kuayue.compiler.up_route"), 24, 229, BLACK);
        label(
                panel,
                I18n.get("screen.kuayue.compiler.down_route_with_reversed_endpoints"),
                510,
                229,
                BLACK);
        var upPaths =
                upper.stream()
                        .filter(
                                option ->
                                        option.startStationId().toString().equals(draft.start)
                                                && option.endStationId()
                                                        .toString()
                                                        .equals(draft.end))
                        .map(
                                option ->
                                        new CompilerReferencePicker.Option(
                                                option.id().toString(),
                                                option.pathName()
                                                        + " · "
                                                        + number(option.length())
                                                        + "m"))
                        .toList();
        var downPaths =
                options.stream()
                        .filter(
                                option ->
                                        option.direction() == LkjData.LineDirection.DOWN
                                                && option.lineId().toString().equals(draft.downLine)
                                                && option.startStationId()
                                                        .toString()
                                                        .equals(draft.end)
                                                && option.endStationId()
                                                        .toString()
                                                        .equals(draft.start))
                        .map(
                                option ->
                                        new CompilerReferencePicker.Option(
                                                option.id().toString(),
                                                option.pathName()
                                                        + " · "
                                                        + number(option.length())
                                                        + "m"))
                        .toList();
        referenceField(
                panel,
                "import_up_path",
                draft.up,
                upPaths,
                24,
                250,
                460,
                27,
                value -> draft.up = value);
        referenceField(
                panel,
                "import_down_path",
                draft.down,
                downPaths,
                510,
                250,
                460,
                27,
                value -> draft.down = value);
        label(panel, I18n.get("screen.kuayue.compiler.new_journey_name"), 24, 312, BLACK);
        var name = input(panel, "import_name", draft.name, 160, 305, 810, 28);
        name.addEventListener(UIEvents.TICK, event -> draft.name = name.getValue());
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.read_each_selected_route_independently_and_preserve_existing_jou"),
                24,
                370,
                BLACK);
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.validation_and_export_include_every_journey_no_additional_endpoi"),
                24,
                398,
                BLACK);
        var error = new UIElement();
        at(panel, error, 24, 444, 940, 24);
        String[] problem = {""};
        paint(error, p -> p.text(problem[0], 0, 0, 0xffb00000));
        if (draft.normal != null && project().journey(draft.normal).isPresent()) {
            button(panel, "import_update", I18n.get("screen.kuayue.compiler.update_pair",
                    project().journey(draft.normal).orElseThrow().number()), 455, 510, 235, 32, () -> {
                if (draft.up.isBlank() || draft.down.isBlank()) {
                    problem[0] = I18n.get("screen.kuayue.compiler.select_complete_routes_in_both_directions");
                    return;
                }
                if (recordRequest.submit(() -> workspace.refreshSurvey(draft.normal, draft.revision,
                        draft.up, draft.down))) dismissDialog();
            });
        }
        button(
                panel,
                "import_confirm",
                I18n.get("screen.kuayue.compiler.create_journey"),
                710,
                510,
                120,
                32,
                () -> {
                    if (draft.up.isBlank() || draft.down.isBlank()) {
                        problem[0] =
                                I18n.get(
                                        "screen.kuayue.compiler.select_complete_routes_in_both_directions");
                        return;
                    }
                    send(IMPORT, null, draft.up, draft.down, name.getValue());
                    dismissDialog();
                });
        button(
                panel,
                "import_cancel",
                I18n.get("screen.kuayue.compiler.cancel"),
                850,
                510,
                120,
                32,
                this::dismissDialog);
    }

    private CompilerReferencePicker referenceField(
            UIElement parent,
            String id,
            String value,
            List<CompilerReferencePicker.Option> options,
            int x,
            int y,
            int w,
            int h) {
        return referenceField(parent, id, value, options, x, y, w, h, ignored -> {});
    }

    private CompilerReferencePicker referenceField(
            UIElement parent,
            String id,
            String value,
            List<CompilerReferencePicker.Option> options,
            int x,
            int y,
            int w,
            int h,
            Consumer<String> changed) {
        return new CompilerReferencePicker(parent, id, value, options, x, y, w, h, changed);
    }

    private String signalLabel(UUID id) {
        var current = currentRoute();
        if (current == null || id == null) return I18n.get("screen.kuayue.compiler.unlinked");
        return current.signals().stream()
                .filter(signal -> signal.id().equals(id))
                .map(CompilerLayout::signalDescription)
                .findFirst()
                .orElse(I18n.get("screen.kuayue.compiler.invalid_reference"));
    }

    private static String signalDescription(LkjData.Signal signal) {
        return signal.number()
                + " · "
                + chinese(signal.kind().name())
                + " · "
                + number(signal.at())
                + "m · "
                + signal.id().toString().substring(0, 8);
    }

    private String signalLabel(String id) {
        try {
            return signalLabel(UUID.fromString(id));
        } catch (IllegalArgumentException ignored) {
            return I18n.get("screen.kuayue.compiler.unlinked");
        }
    }

    private String choiceLabel(String id) {
        var current = currentRoute();
        if (current == null) return I18n.get("screen.kuayue.compiler.unlinked");
        return current.connections().stream()
                .flatMap(connection -> connection.choices().stream())
                .filter(choice -> choice.id().toString().equals(id))
                .map(choice -> choice.number() + " " + choice.name())
                .findFirst()
                .orElse(I18n.get("screen.kuayue.compiler.unlinked"));
    }

    private String routeLabel(String id) {
        return project().routes().stream()
                .filter(target -> target.id().toString().equals(id))
                .map(
                        target ->
                                project()
                                                .journeyFor(target.id())
                                                .map(
                                                        journey ->
                                                                journey.number()
                                                                        + I18n.get(
                                                                                "screen.kuayue.compiler.journey_159"))
                                                .orElse("")
                                        + (target.lineDirection() == LkjData.LineDirection.UP
                                                ? I18n.get("screen.kuayue.compiler.up_160")
                                                : I18n.get("screen.kuayue.compiler.down_161"))
                                        + target.name())
                .findFirst()
                .orElse(I18n.get("screen.kuayue.compiler.unlinked"));
    }

    private String trackLabel(String id) {
        for (var route : project().routes())
            for (var track : route.tracks())
                if (track.id().toString().equals(id))
                    return track.number()
                            + I18n.get("screen.kuayue.compiler.track_162")
                            + track.name();
        return I18n.get("screen.kuayue.compiler.invalid_track_reference");
    }

    private LkjData.Track track(String id) {
        for (var route : project().routes())
            for (var track : route.tracks()) if (track.id().toString().equals(id)) return track;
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
        var selectedRow =
                table.selected() >= 0 && table.selected() < rows().size()
                        ? rows().get(table.selected())
                        : null;
        var fallback = selectedRow == null ? null : trackOf(selectedRow);
        if (selectedTracks.isEmpty() && fallback == null) {
            message(
                    I18n.get("screen.kuayue.compiler.branch_configuration"),
                    I18n.get(
                            "screen.kuayue.compiler.select_a_track_record_or_shift_click_several_tracks_before_confi"));
            return;
        }
        // A single selected stock edits its own branch row when one is highlighted; otherwise the
        // dialog adds a new target that binds to every Shift-selected stock at once.
        if (selectedTracks.size() <= 1) {
            String trackId =
                    selectedTracks.isEmpty()
                            ? fallback.id().toString()
                            : selectedTracks.getFirst().toString();
            String choiceId =
                    selectedRow != null
                                    && selectedRow.kind() == Kind.BRANCH
                                    && selectedRow.values().getFirst().equals(trackId)
                            ? selectedRow.values().get(1)
                            : "";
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
        long revision = workspace.view.revision();
        UUID sourceRoute = routeId;
        var track = track(trackId);
        var panel =
                modal(
                        choiceId.isBlank()
                                ? I18n.get("screen.kuayue.compiler.add_branch")
                                : I18n.get("screen.kuayue.compiler.edit_branch"),
                        940,
                        510);
        if (track == null) {
            label(
                    panel,
                    I18n.get("screen.kuayue.compiler.select_a_track_record_first"),
                    25,
                    60,
                    BLACK);
            button(
                    panel,
                    "branch_return",
                    I18n.get("screen.kuayue.compiler.back"),
                    400,
                    400,
                    120,
                    32,
                    this::dismissDialog);
            return;
        }
        var current =
                choiceId.isBlank()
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
                    : project()
                            .journeyFor(target.id())
                            .map(j -> Integer.toString(j.number()))
                            .orElseGet(() -> Integer.toString(target.number()))
        };
        String[] direction = {
            target == null ? (down ? "DOWN" : "UP") : target.lineDirection().name()
        };
        String[] signal = {current == null ? "" : signalIdOf(current, track)};
        var stocks = choiceId.isBlank() ? branchSelection(track) : List.of(track.id());
        label(
                panel,
                I18n.get("screen.kuayue.compiler.source_tracks")
                        + stocks.stream()
                                .map(id -> trackLabel(id.toString()))
                                .collect(java.util.stream.Collectors.joining("、")),
                24,
                38,
                BLACK);
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.branch_number_greater_than_zero_the_software_maintains_the_00_ma"),
                24,
                78,
                BLACK);
        var numberField = input(panel, "branch_number", number[0], 620, 72, 120, 26);
        numberField.setTextValidator(text -> text.matches("[0-9]{0,4}"));
        // Cross-stock repeats are only a hint, shown right under the number as it is typed.
        var hint = new UIElement();
        at(panel, hint, 24, 98, 880, 18);
        String[] hintText = {""};
        paint(hint, p -> p.text(hintText[0], 0, 0, 0xffa06000));
        label(panel, I18n.get("screen.kuayue.compiler.target_journey_number"), 24, 124, BLACK);
        var journeyField = input(panel, "branch_journey", journey[0], 620, 118, 120, 26);
        journeyField.setTextValidator(text -> text.matches("[0-9]{0,8}"));
        label(
                panel,
                I18n.get("screen.kuayue.compiler.target_direction_initially_the_current_direction"),
                24,
                170,
                BLACK);
        var directionField =
                choice(
                        panel,
                        "branch_direction",
                        direction[0],
                        List.of("DOWN", "UP"),
                        620,
                        164,
                        120,
                        26);
        label(panel, I18n.get("screen.kuayue.compiler.target_exit_signal"), 24, 216, BLACK);
        var candidates = new ArrayList<CompilerReferencePicker.Option>();
        var signalField =
                referenceField(
                        panel,
                        "branch_signal",
                        signal[0],
                        candidates,
                        620,
                        210,
                        300,
                        26,
                        value -> signal[0] = value);
        var problem = new UIElement();
        at(panel, problem, 24, 384, 880, 30);
        String[] message = {""};
        paint(problem, p -> p.text(message[0], 0, 0, 0xffb00000));
        // Candidate changes keep a still-valid choice, otherwise default only from the source
        // stock's unique same-named target, and clear when several share that name.
        String[] previous = {null};
        panel.addEventListener(
                UIEvents.TICK,
                event -> {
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
                        resolved.addAll(
                                CompilerBranches.candidates(project(), track, wanted, line));
                    } catch (RuntimeException ignored) {
                        /* Invalid input keeps the list empty and is reported on confirm. */
                    }
                    // The displayed popup reads this live list, so replacing its contents is enough
                    // to
                    // refresh the visible candidates without rebuilding the control.
                    candidates.clear();
                    for (var option : resolved)
                        candidates.add(
                                new CompilerReferencePicker.Option(option.id(), option.label()));
                    // A still-present choice wins; otherwise only the unique same-named target
                    // defaults,
                    // and several identical names (even at one coordinate) stay blank for an
                    // explicit pick.
                    var implicit =
                            line == null
                                    ? java.util.Optional.<LkjData.Signal>empty()
                                    : LkjBranches.implicitTarget(project(), track, wanted, line);
                    String chosen = CompilerBranches.nextSelection(signal[0], resolved, implicit);
                    if (!chosen.equals(signal[0])) {
                        signal[0] = chosen;
                        signalField.selectReference(chosen);
                    }
                });
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.signals_with_duplicate_names_require_manual_selection"),
                24,
                262,
                BLUE);
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.the_target_must_be_an_exit_signal_on_the_target_journey_at_the_s"),
                24,
                288,
                BLUE);
        label(
                panel,
                I18n.get(
                        "screen.kuayue.compiler.apply_to_all_selected_tracks_each_track_can_be_edited_independen"),
                24,
                314,
                BLUE);
        button(
                panel,
                "branch_confirm",
                I18n.get("screen.kuayue.compiler.ok"),
                680,
                440,
                110,
                32,
                () -> {
                    number[0] = numberField.getValue();
                    journey[0] = journeyField.getValue();
                    direction[0] = directionField.get();
                    signal[0] = signalField.get();
                    LkjBranchEdits.Draft draft;
                    try {
                        draft =
                                new LkjBranchEdits.Draft(
                                        number[0],
                                        journey[0],
                                        direction[0],
                                        signal[0].isBlank() ? null : UUID.fromString(signal[0]));
                    } catch (IllegalArgumentException invalid) {
                        message[0] =
                                I18n.get(
                                        "screen.kuayue.compiler.invalid_target_exit_signal_reference");
                        return;
                    }
                    var result =
                            choiceId.isBlank()
                                    ? LkjBranchEdits.apply(project(), routeId, stocks, draft)
                                    : LkjBranchEdits.update(
                                            project(),
                                            routeId,
                                            track.id(),
                                            UUID.fromString(choiceId),
                                            draft);
                    if (!result.accepted()) {
                        message[0] = result.problem();
                        return;
                    }
                    LkjWorkspace.BranchChange change;
                    try {
                        change =
                                new LkjWorkspace.BranchChange(
                                        choiceId.isBlank()
                                                ? LkjWorkspace.BranchAction.APPLY
                                                : LkjWorkspace.BranchAction.UPDATE,
                                        stocks,
                                        choiceId.isBlank() ? null : UUID.fromString(choiceId),
                                        draft);
                    } catch (IllegalArgumentException invalid) {
                        message[0] = LkjWorkspace.failureText(invalid).getString();
                        return;
                    }
                    dismissDialog();
                    sendBranch(sourceRoute, revision, change);
                });
        button(
                panel,
                "branch_cancel",
                I18n.get("screen.kuayue.compiler.cancel"),
                800,
                440,
                110,
                32,
                this::dismissDialog);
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
                .or(
                        () ->
                                candidates.size() == 1
                                        ? java.util.Optional.of(candidates.getFirst())
                                        : java.util.Optional.empty())
                .map(signal -> signal.id().toString())
                .orElse("");
    }

    /** Delete one row of one stock's own list through the branch protocol. */
    private void sendBranchEdit(UUID route, long revision, UUID trackId, UUID choiceId) {
        sendBranch(
                route,
                revision,
                new LkjWorkspace.BranchChange(
                        LkjWorkspace.BranchAction.DELETE, List.of(trackId), choiceId, null));
    }

    private void sendBranch(UUID route, long revision, LkjWorkspace.BranchChange change) {
        if (recordRequest.pending()) return;
        localStatus = "";
        try {
            if (recordRequest.submit(() -> workspace.branch(route, revision, change))) {
                properties.setDisplay(false);
                branchListSelected = -1;
                localStatus = I18n.get("screen.kuayue.compiler.processing_record");
            }
        } catch (IllegalArgumentException invalid) {
            localStatus = LkjWorkspace.failureText(invalid).getString();
        }
    }

    private List<CompilerReferencePicker.Option> references(
            Row row, String field, java.util.Map<String, String> values) {
        return LkjRecordReferences.query(project(), routeId, row, field, values).stream()
                .map(
                        option ->
                                new CompilerReferencePicker.Option(
                                        option.value(), referenceLabel(option)))
                .toList();
    }

    private String referenceLabel(LkjRecordReferences.Option option) {
        return switch (option.type()) {
            case STATION ->
                    project().stations().stream()
                            .filter(station -> station.id().toString().equals(option.value()))
                            .map(station -> station.number() + " · " + station.name())
                            .findFirst()
                            .orElse(I18n.get("screen.kuayue.compiler.no_linked_station"));
            case ROUTE -> routeLabel(option.value());
            case SIGNAL ->
                    project().routes().stream()
                            .flatMap(route -> route.signals().stream())
                            .filter(signal -> signal.id().toString().equals(option.value()))
                            .map(CompilerLayout::signalDescription)
                            .findFirst()
                            .orElse(option.value());
            case CONNECTION -> option.description();
            default -> choiceLabel(option.value());
        };
    }

    private void newRecord(Kind kind) {
        newRecord(kind, "");
    }

    private void newRecord(Kind kind, String subtype) {
        if (recordRequest.pending()) return;
        table.clearSelection();
        table.offset(0);
        var values = new ArrayList<String>();
        for (var field : LkjRecordSchema.fields(kind)) {
            values.add(
                    field.type() == LkjRecordSchema.Type.DIRECTION && currentRoute() != null
                            ? currentRoute().direction().name()
                            : field.initial());
        }
        if (!subtype.isBlank()) values.set(kind == Kind.SIGNAL ? 1 : 0, subtype);
        form(new Row(kind, -1, I18n.get("screen.kuayue.compiler.add") + kindLabel(kind), values));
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
        long revision = workspace.view.revision();
        UUID route = routeId;
        properties.clearAllChildren();
        var values = row.values();
        label(properties, I18n.get("screen.kuayue.compiler.branch_record"), 12, 12, BLACK);
        label(properties, fit(branchDescription(row), 570), 12, 34, BLUE);
        label(
                properties,
                I18n.get("screen.kuayue.compiler.source_tracks") + trackLabel(values.get(0)),
                12,
                66,
                BLACK);
        label(
                properties,
                I18n.get("screen.kuayue.compiler.branch_number")
                        + values.get(2)
                        + I18n.get("screen.kuayue.compiler.target_journey")
                        + values.get(3)
                        + "　"
                        + (values.get(4).equals("UP")
                                ? I18n.get("screen.kuayue.compiler.up")
                                : I18n.get("screen.kuayue.compiler.down")),
                12,
                90,
                BLACK);
        button(
                properties,
                "record_apply",
                I18n.get("screen.kuayue.compiler.edit_branch"),
                230,
                SAVE_Y,
                140,
                30,
                () -> branchDialog(values.get(0), values.get(1)));
        button(
                properties,
                "record_delete",
                I18n.get("screen.kuayue.compiler.delete_branch"),
                395,
                SAVE_Y,
                140,
                30,
                () ->
                        confirm(
                                I18n.get("screen.kuayue.compiler.delete_branch"),
                                I18n.get(
                                        "screen.kuayue.compiler.validation_will_report_references_affected_by_this_deletion"),
                                () ->
                                        sendBranchEdit(
                                                route,
                                                revision,
                                                UUID.fromString(values.get(0)),
                                                UUID.fromString(values.get(1)))));
    }

    private void facilityForm(Row row) {
        var target = workspace.target(routeId, row);
        properties.clearAllChildren();
        var current = currentRoute();
        if (current == null) return;
        var values = row.values();
        String name = chinese(values.getFirst());
        boolean forward = current.direction() == LkjData.Direction.FORWARD;
        double from = Double.parseDouble(values.get(forward ? 2 : 3)),
                to = Double.parseDouble(values.get(forward ? 3 : 2));
        boolean mappedFrom = Double.isFinite(current.kilometre(from));
        boolean mappedTo = Double.isFinite(current.kilometre(to));
        String initialFrom = mappedFrom ? kilometre(number(from)) : number(from);
        String initialTo = mappedTo ? kilometre(number(to)) : number(to);
        String initialDistance = passedDistance(row);
        label(
                properties,
                name
                        + I18n.get("screen.kuayue.compiler.start")
                        + (mappedFrom
                                ? I18n.get("screen.kuayue.compiler.mileage_184")
                                : I18n.get("screen.kuayue.compiler.position_m")),
                12,
                12,
                BLACK);
        var start = input(properties, "facility_start", initialFrom, 25, 31, 75, 20);
        label(
                properties,
                name
                        + I18n.get("screen.kuayue.compiler.end_186")
                        + (mappedTo
                                ? I18n.get("screen.kuayue.compiler.mileage_184")
                                : I18n.get("screen.kuayue.compiler.position_m")),
                12,
                61,
                BLACK);
        var end = input(properties, "facility_end", initialTo, 25, 78, 75, 20);
        label(
                properties,
                I18n.get("screen.kuayue.compiler.distance_from_start_to_passed_signal"),
                12,
                119,
                BLUE);
        var distance = input(properties, "facility_distance", initialDistance, 134, 117, 48, 20);
        button(
                properties,
                "record_apply",
                I18n.get("screen.kuayue.compiler.save_record"),
                230,
                430,
                140,
                32,
                () -> {
                    try {
                        double startAt =
                                start.getValue().equals(initialFrom)
                                        ? from
                                        : mappedFrom
                                                ? CompilerRows.positionAtKilometre(
                                                        current,
                                                        Double.parseDouble(start.getValue()))
                                                : Double.parseDouble(start.getValue());
                        if (!distance.getValue().equals(initialDistance)) {
                            double byDistance =
                                    from
                                            + current.direction().sign()
                                                    * (Double.parseDouble(distance.getValue())
                                                            - Double.parseDouble(initialDistance));
                            if (!start.getValue().equals(initialFrom)
                                    && Math.abs(startAt - byDistance) > 0.001)
                                throw new IllegalArgumentException(
                                        I18n.get(
                                                "screen.kuayue.compiler.start_position_and_passed_signal_distance_disagree_review_the_va"));
                            startAt = byDistance;
                        }
                        double endAt =
                                end.getValue().equals(initialTo)
                                        ? to
                                        : mappedTo
                                                ? CompilerRows.positionAtKilometre(
                                                        current, Double.parseDouble(end.getValue()))
                                                : Double.parseDouble(end.getValue());
                        if (!Double.isFinite(startAt) || !Double.isFinite(endAt))
                            throw new IllegalArgumentException(
                                    I18n.get(
                                            "screen.kuayue.compiler.position_must_be_a_valid_number"));
                        var fields =
                                java.util.Map.of(
                                        "kind",
                                        values.get(0),
                                        "name",
                                        values.get(1),
                                        "from",
                                        number(forward ? startAt : endAt),
                                        "to",
                                        number(forward ? endAt : startAt));
                        sendRecord(EDIT, target, fields);
                    } catch (IllegalArgumentException exception) {
                        message(
                                I18n.get("screen.kuayue.compiler.record_was_not_saved"),
                                exception instanceof NumberFormatException
                                        ? I18n.get("screen.kuayue.compiler.enter_a_valid_number")
                                        : exception.getMessage());
                    }
                });
        button(
                properties,
                "record_delete",
                I18n.get("screen.kuayue.compiler.delete_record"),
                395,
                430,
                140,
                32,
                () ->
                        confirm(
                                I18n.get("screen.kuayue.compiler.delete_record"),
                                I18n.get(
                                        "screen.kuayue.compiler.validation_will_report_references_affected_by_this_deletion"),
                                () -> sendRecord(DELETE, target, java.util.Map.of())));
    }

    private void form(Row row, List<String> values, int page) {
        UUID targetRoute = routeId;
        var target = workspace.target(targetRoute, row);
        var context =
                new CompilerProperties.Context(
                        project(),
                        targetRoute,
                        this::routeLabel,
                        (field, current) -> references(row, field, current),
                        current -> sendRecord(EDIT, target, current),
                        () ->
                                confirm(
                                        I18n.get("screen.kuayue.compiler.delete_record"),
                                        I18n.get(
                                                "screen.kuayue.compiler.validation_will_report_references_affected_by_this_deletion"),
                                        () -> sendRecord(DELETE, target, java.util.Map.of())));
        new CompilerProperties(properties, context, row)
                .show(LkjRecordSchema.displayFields(row.kind(), values), page);
    }

    private static String kindLabel(Kind kind) {
        return I18n.get(
                "screen.kuayue.compiler.kind." + kind.name().toLowerCase(java.util.Locale.ROOT));
    }

    static String chinese(String value) {
        return switch (value) {
            case "FORWARD" -> I18n.get("screen.kuayue.compiler.forward");
            case "REVERSE" -> I18n.get("screen.kuayue.compiler.reverse_222");
            case "ENTRY" -> I18n.get("screen.kuayue.compiler.entry");
            case "EXIT" -> I18n.get("screen.kuayue.compiler.exit");
            case "BLOCK" -> I18n.get("screen.kuayue.compiler.block_225");
            case "CHAIN" -> I18n.get("screen.kuayue.compiler.interlocking");
            case "CROSSING" -> I18n.get("screen.kuayue.compiler.crossing");
            case "BRIDGE" -> I18n.get("screen.kuayue.compiler.bridge");
            case "TUNNEL" -> I18n.get("screen.kuayue.compiler.tunnel");
            case "BRANCH" -> I18n.get("screen.kuayue.compiler.branch");
            case "SIDING" -> I18n.get("screen.kuayue.compiler.siding");
            case "true" -> I18n.get("screen.kuayue.compiler.yes");
            case "false" -> I18n.get("screen.kuayue.compiler.no");
            case "1" -> I18n.get("screen.kuayue.compiler.increasing");
            case "-1" -> I18n.get("screen.kuayue.compiler.decreasing");
            default -> value;
        };
    }

    private String[] tableHeaders() {
        if (activeKind == null || activeKind == Kind.SIGNAL)
            return new String[] {
                I18n.get("screen.kuayue.compiler.station_code"),
                I18n.get("screen.kuayue.compiler.station_name"),
                I18n.get("screen.kuayue.compiler.type"),
                I18n.get("screen.kuayue.compiler.number"),
                I18n.get("screen.kuayue.compiler.system"),
                I18n.get("screen.kuayue.compiler.mileage_184"),
                I18n.get("screen.kuayue.compiler.distance")
            };
        return switch (activeKind) {
            case ROUTE ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.journey"),
                        I18n.get("screen.kuayue.compiler.name"),
                        I18n.get("screen.kuayue.compiler.direction"),
                        "",
                        "",
                        I18n.get("screen.kuayue.compiler.length_m"),
                        ""
                    };
            case STATION ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.station_code"),
                        I18n.get("screen.kuayue.compiler.station_name"),
                        I18n.get("screen.kuayue.compiler.type"),
                        "",
                        "",
                        I18n.get("screen.kuayue.compiler.centre_m"),
                        I18n.get("screen.kuayue.compiler.reference_m")
                    };
            case TRACK ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.track_242"),
                        I18n.get("screen.kuayue.compiler.name"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.entry_turnout_m"),
                        I18n.get("screen.kuayue.compiler.exit_turnout_m"),
                        I18n.get("screen.kuayue.compiler.correction_m"),
                        ""
                    };
            case GRADE ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.start_m"),
                        I18n.get("screen.kuayue.compiler.end_m"),
                        I18n.get("screen.kuayue.compiler.gradient"),
                        I18n.get("screen.kuayue.compiler.unit"),
                        ""
                    };
            case LIMIT ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.start_m"),
                        I18n.get("screen.kuayue.compiler.end_m"),
                        I18n.get("screen.kuayue.compiler.speed_limit"),
                        I18n.get("screen.kuayue.compiler.unit"),
                        ""
                    };
            case MILEAGE ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.start_m"),
                        I18n.get("screen.kuayue.compiler.end_m"),
                        I18n.get("screen.kuayue.compiler.direction"),
                        I18n.get("screen.kuayue.compiler.mileage_184"),
                        ""
                    };
            case BOUNDARY ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.station_code"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.direction"),
                        "",
                        I18n.get("screen.kuayue.compiler.position_m"),
                        ""
                    };
            case NEUTRAL ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.direction"),
                        "",
                        I18n.get("screen.kuayue.compiler.start_m"),
                        I18n.get("screen.kuayue.compiler.end_m"),
                        I18n.get("screen.kuayue.compiler.warning_m")
                    };
            case CURVE ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.start_m"),
                        I18n.get("screen.kuayue.compiler.end_m"),
                        I18n.get("screen.kuayue.compiler.direction"),
                        I18n.get("screen.kuayue.compiler.radius_m"),
                        ""
                    };
            case FACILITY ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.name"),
                        I18n.get("screen.kuayue.compiler.type"),
                        "",
                        "",
                        I18n.get("screen.kuayue.compiler.start_m"),
                        I18n.get("screen.kuayue.compiler.end_m")
                    };
            case CORRECTION ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.signal"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.direction"),
                        I18n.get("screen.kuayue.compiler.automatic"),
                        I18n.get("screen.kuayue.compiler.position_m"),
                        ""
                    };
            case CONNECTION ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.previous_signal_256"),
                        I18n.get("screen.kuayue.compiler.next_signal"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.default"),
                        "",
                        ""
                    };
            case CHOICE ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.section_259"),
                        I18n.get("screen.kuayue.compiler.name"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.number_260"),
                        I18n.get("screen.kuayue.compiler.direction"),
                        I18n.get("screen.kuayue.compiler.entry_m"),
                        I18n.get("screen.kuayue.compiler.journey")
                    };
            case COMBINATION ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.no_246"),
                        I18n.get("screen.kuayue.compiler.switching_signal_262"),
                        I18n.get("screen.kuayue.compiler.branch"),
                        I18n.get("screen.kuayue.compiler.siding"),
                        I18n.get("screen.kuayue.compiler.direction"),
                        I18n.get("screen.kuayue.compiler.entry_m"),
                        I18n.get("screen.kuayue.compiler.route")
                    };
            case BRANCH ->
                    new String[] {
                        I18n.get("screen.kuayue.compiler.branch_number_264"),
                        I18n.get("screen.kuayue.compiler.source_track"),
                        I18n.get("screen.kuayue.compiler.type"),
                        I18n.get("screen.kuayue.compiler.target_direction"),
                        "",
                        I18n.get("screen.kuayue.compiler.branch_target"),
                        ""
                    };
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
        return Double.isFinite(km)
                ? String.format(java.util.Locale.ROOT, "%.3f", km)
                : I18n.get("screen.kuayue.compiler.not_prepared");
    }

    private static String known(String value) {
        if (value.isBlank()) return I18n.get("screen.kuayue.compiler.not_prepared");
        // Table summaries fit the original row. Editing and serialization keep the source text.
        try {
            return new java.math.BigDecimal(value)
                    .setScale(3, java.math.RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString();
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
                .min()
                .stream()
                .mapToObj(next -> number(next - at))
                .findFirst()
                .orElse("");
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
        return Double.isFinite(position)
                ? number(position - origin)
                : I18n.get("screen.kuayue.compiler.not_prepared");
    }

    private static String detailName(Row row) {
        return switch (row.kind()) {
            case STATION -> I18n.get("screen.kuayue.compiler.station_information");
            case TRACK -> I18n.get("screen.kuayue.compiler.track_information");
            case MILEAGE -> I18n.get("screen.kuayue.compiler.mileage_change");
            case LIMIT -> I18n.get("screen.kuayue.compiler.speed_restriction");
            case GRADE -> I18n.get("screen.kuayue.compiler.track_gradient");
            case CURVE -> I18n.get("screen.kuayue.compiler.curve");
            case FACILITY -> chinese(row.values().getFirst());
            default -> kindLabel(row.kind());
        };
    }

    private String detailRange(String from, String to) {
        return I18n.get("screen.kuayue.compiler.range")
                + kilometre(from)
                + "－"
                + kilometre(to)
                + "]";
    }

    private String detailText(Row row) {
        var values = row.values();
        String distance =
                I18n.get("screen.kuayue.compiler.distance_past_signal") + passedDistance(row);
        return switch (row.kind()) {
            case STATION -> stationDetail(row);
            case GRADE ->
                    I18n.get("screen.kuayue.compiler.gradient_271")
                            + values.get(2)
                            + "‰，"
                            + number(
                                    Double.parseDouble(values.get(1))
                                            - Double.parseDouble(values.get(0)))
                            + "m)"
                            + distance;
            case LIMIT ->
                    detailRange(values.get(0), values.get(1))
                            + I18n.get("screen.kuayue.compiler.speed_limit_272")
                            + values.get(2)
                            + "km/h"
                            + distance;
            case CURVE ->
                    detailRange(values.get(0), values.get(1))
                            + I18n.get("screen.kuayue.compiler.radius")
                            + values.get(2)
                            + "m  "
                            + (values.get(3).equals("true")
                                    ? I18n.get("screen.kuayue.compiler.right_curve")
                                    : I18n.get("screen.kuayue.compiler.left_curve"))
                            + distance;
            case FACILITY -> detailRange(values.get(2), values.get(3)) + distance;
            case TRACK ->
                    values.get(1)
                            + I18n.get("screen.kuayue.compiler.track_turnout_distances_entry")
                            + known(values.get(9))
                            + I18n.get("screen.kuayue.compiler.exit_277")
                            + known(values.get(10))
                            + I18n.get("screen.kuayue.compiler.correction_distance")
                            + known(values.get(11));
            case MILEAGE ->
                    I18n.get("screen.kuayue.compiler.new_mileage")
                            + values.get(2)
                            + I18n.get("screen.kuayue.compiler.trend")
                            + chinese(values.get(3))
                            + distance;
            case CORRECTION ->
                    I18n.get("screen.kuayue.compiler.linked")
                            + signalLabel(values.get(0))
                            + I18n.get("screen.kuayue.compiler.automatic_correction")
                            + chinese(values.get(3))
                            + distance;
            case CONNECTION ->
                    signalLabel(values.get(0))
                            + " → "
                            + signalLabel(values.get(1))
                            + "  "
                            + chinese(values.get(2));
            case CHOICE ->
                    values.get(1)
                            + I18n.get("screen.kuayue.compiler.no_283")
                            + values.get(2)
                            + " → "
                            + routeLabel(values.get(3));
            case COMBINATION ->
                    I18n.get("screen.kuayue.compiler.branch_284")
                            + choiceLabel(values.get(1))
                            + I18n.get("screen.kuayue.compiler.siding_285")
                            + choiceLabel(values.get(2))
                            + " → "
                            + routeLabel(values.get(3));
            // The left record list shows the agreed branch wording; the 00 continuation is hidden.
            case BRANCH -> branchDescription(row);
            default -> String.join("  ", values.stream().map(CompilerLayout::chinese).toList());
        };
    }

    private String branchDescription(Row row) {
        var values = row.values();
        var route = currentRoute();
        if (route == null) return "";
        var track =
                route.tracks().stream()
                        .filter(value -> value.id().toString().equals(values.get(0)))
                        .findFirst()
                        .orElse(null);
        if (track == null) return "";
        return CompilerBranches.rows(project(), track).stream()
                .filter(value -> value.id().toString().equals(values.get(1)))
                .map(value -> CompilerBranches.rowText(project(), track, value))
                .findFirst()
                .orElse("");
    }

    private String stationDetail(Row row) {
        var current = currentRoute();
        if (current == null) return "";
        UUID station = current.stations().get(row.index()).stationId();
        var tracks =
                current.tracks().stream()
                        .filter(track -> track.mainLine() && station.equals(track.stationId()))
                        .toList();
        String exit =
                tracks.size() == 1 && tracks.getFirst().exitDistance() != null
                        ? number(tracks.getFirst().exitDistance())
                        : I18n.get("screen.kuayue.compiler.not_prepared");
        return I18n.get("screen.kuayue.compiler.station_centre")
                + passedDistance(row)
                + I18n.get("screen.kuayue.compiler.exit_turnout_distance")
                + exit
                + I18n.get(
                        "screen.kuayue.compiler.exit_turnout_type_not_prepared_shunting_speed_limit_not_prepared");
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
                                v.get(0),
                                v.get(1),
                                I18n.get("screen.kuayue.compiler.station_centre_289"),
                                "",
                                "",
                                kilometre(v.get(2)),
                                v.get(2)
                            }
                            : new String[] {
                                v.get(0),
                                v.get(1),
                                I18n.get("screen.kuayue.compiler.station_centre_289"),
                                "",
                                "",
                                v.get(2),
                                v.get(3)
                            };
            case SIGNAL ->
                    new String[] {
                        project().stations().stream()
                                .filter(st -> st.id().toString().equals(v.get(4)))
                                .map(st -> "" + st.number())
                                .findFirst()
                                .orElse(""),
                        project().stations().stream()
                                .filter(st -> st.id().toString().equals(v.get(4)))
                                .map(LkjData.Station::name)
                                .findFirst()
                                .orElse(""),
                        chinese(v.get(1)),
                        v.get(0),
                        I18n.get("screen.kuayue.compiler.not_prepared"),
                        kilometre(v.get(3)),
                        signalDistance(row)
                    };
            case TRACK ->
                    new String[] {
                        v.get(1),
                        v.get(2),
                        I18n.get("screen.kuayue.compiler.track_242"),
                        known(v.get(9)),
                        known(v.get(10)),
                        known(v.get(11)),
                        ""
                    };
            case GRADE ->
                    new String[] {
                        n,
                        I18n.get("screen.kuayue.compiler.gradient_section"),
                        v.get(0),
                        v.get(1),
                        v.get(2),
                        "‰",
                        ""
                    };
            case LIMIT ->
                    new String[] {
                        n,
                        I18n.get("screen.kuayue.compiler.speed_limit"),
                        v.get(0),
                        v.get(1),
                        v.get(2),
                        "km/h",
                        ""
                    };
            case MILEAGE ->
                    new String[] {
                        n,
                        I18n.get("screen.kuayue.compiler.mileage_291"),
                        v.get(0),
                        v.get(1),
                        v.get(3).equals("1")
                                ? I18n.get("screen.kuayue.compiler.increasing")
                                : I18n.get("screen.kuayue.compiler.decreasing"),
                        v.get(2),
                        ""
                    };
            case BOUNDARY ->
                    new String[] {
                        n,
                        v.get(0),
                        I18n.get("screen.kuayue.compiler.station_boundary"),
                        chinese(v.get(1)),
                        "",
                        v.get(2),
                        ""
                    };
            case NEUTRAL ->
                    new String[] {
                        n,
                        I18n.get("screen.kuayue.compiler.neutral"),
                        chinese(v.get(0)),
                        "",
                        v.get(1).isEmpty()
                                ? I18n.get("screen.kuayue.compiler.not_prepared")
                                : v.get(1),
                        v.get(2).isEmpty()
                                ? I18n.get("screen.kuayue.compiler.not_prepared")
                                : v.get(2),
                        v.get(3)
                    };
            case CURVE ->
                    new String[] {
                        n,
                        I18n.get("screen.kuayue.compiler.horizontal_curve"),
                        v.get(0),
                        v.get(1),
                        v.get(3).equals("true")
                                ? I18n.get("screen.kuayue.compiler.right_curve")
                                : I18n.get("screen.kuayue.compiler.left_curve"),
                        v.get(2),
                        ""
                    };
            case FACILITY ->
                    new String[] {n, v.get(1), chinese(v.get(0)), "", "", v.get(2), v.get(3)};
            case CORRECTION ->
                    new String[] {
                        n,
                        signalLabel(v.get(0)),
                        I18n.get("screen.kuayue.compiler.correction_point"),
                        chinese(v.get(2)),
                        chinese(v.get(3)),
                        v.get(1),
                        ""
                    };
            case CONNECTION ->
                    new String[] {
                        n,
                        signalLabel(v.get(0)),
                        signalLabel(v.get(1)),
                        chinese(v.get(2)),
                        v.get(3),
                        "",
                        ""
                    };
            case COMBINATION ->
                    new String[] {
                        n,
                        signalLabel(v.get(0)),
                        choiceLabel(v.get(1)),
                        choiceLabel(v.get(2)),
                        chinese(v.get(5)),
                        v.get(4),
                        routeLabel(v.get(3))
                    };
            case CHOICE ->
                    new String[] {
                        v.get(0),
                        v.get(2),
                        I18n.get("screen.kuayue.compiler.optional_connection"),
                        v.get(1),
                        chinese(v.get(5)),
                        v.get(4),
                        routeLabel(v.get(3))
                    };
            case BRANCH ->
                    new String[] {
                        v.get(2),
                        trackLabel(v.get(0)),
                        I18n.get("screen.kuayue.compiler.branch"),
                        chinese(v.get(4)),
                        "",
                        v.get(7),
                        ""
                    };
        };
    }

    private UIElement modal(String title, int width, int height) {
        return dialogs.open(title, width, height);
    }

    private void confirm(String title, String text, Runnable accept) {
        dialogs.confirm(title, text, accept);
    }

    private void message(String title, String text) {
        dialogs.message(title, text);
    }

    void refresh() {
        if (workspace.view != null && recordRequest.accept(workspace.completed())) {
            localStatus = "";
            properties.setDisplay(true);
        }
        if (workspace.view != null) {
            if (workspace.dismissed()) dialogs.hideResult();
            if (renderedOperation == workspace.view.sequence()) return;
            renderedOperation = workspace.view.sequence();
            dialogs.hideResult();
        }
        boolean failed = workspace.view != null && workspace.view.failed();
        var operation = workspace.view == null ? null : workspace.view.operation();
        if (!workspace.dismissed() && (failed || operation == CHECK)) {
            message(I18n.get(failed ? "screen.kuayue.compiler.operation_result"
                    : "screen.kuayue.compiler.validation_results"), workspace.view.status().getString());
            dialogs.shareResult(workspace::dismiss);
        }
        if (!failed
                && (operation == EDIT
                        || operation == IMPORT
                        || operation == RENUMBER
                        || operation == BRANCH
                        || operation == DELETE
                        || operation == UNDO)) {
            table.clearSelection();
            properties.clearAllChildren();
            label(
                    properties,
                    I18n.get(
                            "screen.kuayue.compiler.select_a_record_to_view_or_edit_its_properties"),
                    12,
                    12,
                    SHADOW);
        }
        if (!failed && operation == IMPORT && !project().journeys().isEmpty())
                selectJourney(project().journeys().reversed().stream().filter(j -> !j.reverse())
                        .findFirst().orElseThrow().id(), false);
        if (project().journeys().isEmpty()) {
            routeId = null;
            journeyId = null;
            route = 0;
            down = false;
            table.clearSelection();
            table.offset(0);
            routeField.setValue("", false);
            properties.clearAllChildren();
            label(
                    properties,
                    I18n.get(
                            "screen.kuayue.compiler.no_journeys_yet_import_one_from_a_survey_document"),
                    12,
                    12,
                    SHADOW);
        } else if (routeId == null || project().journey(journeyId).map(LkjData.Journey::inactive).orElse(false)
                || project().routes().stream().noneMatch(r -> r.id().equals(routeId))) {
            if (!project().journeys().isEmpty()) {
                var journey = project().journey(journeyId).orElse(project().journeys().getFirst());
                boolean known = project().journey(journeyId).isPresent();
                selectJourney(journey.id(), known ? down : journey.upRouteId() == null);
            }
        } else {
            project()
                    .journeyFor(routeId)
                    .ifPresent(
                            journey -> {
                                journeyId = journey.id();
                                route = journey.number();
                                down = routeId.equals(journey.downRouteId());
                                routeField.setValue("" + route, false);
                            });
        }
        if (!failed && !workspace.dismissed() && (operation == SURVEY_LIBRARY
                || operation == SURVEY_PREVIEW || operation == SURVEY_APPLY)) {
            var review = workspace.view;
            new CompilerSurveyDialog(dialogs, review, next -> {
                dialogs.hideResult();
                send(next, null);
            }, choices -> {
                if (recordRequest.submit(() -> workspace.applySurvey(review, choices))) dialogs.hideResult();
            }).show();
            dialogs.shareResult(workspace::dismiss);
        }
        if (!failed && operation == IMPORT_OPTIONS && !workspace.dismissed()) {
            importDialog(new ImportDraft());
            dialogs.shareResult(workspace::dismiss);
        }
        table.offset(table.offset());
    }

    // Reference coordinates also used by the opt-in native client fixture.
    double screenX(double x) {
        return offsetX + scale * x;
    }

    double screenY(double y) {
        return offsetY + scale * y;
    }

    int selectedRow() {
        return table.selected();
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
