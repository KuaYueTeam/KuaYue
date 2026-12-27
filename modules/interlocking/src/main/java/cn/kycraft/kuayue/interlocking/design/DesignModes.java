package cn.kycraft.kuayue.interlocking.design;

import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import org.lwjgl.glfw.GLFW;

import java.util.*;

/** Workspace navigation only. Documents keep their own graphs, history, trial and LDLib views. */
final class DesignModes {
    enum Mode {
        STATION("站场"),
        PANEL("盘面"),
        DESIGN("编制"),
        TEST("试算");
        final String title;

        Mode(String title) {
            this.title = title;
        }
    }

    private final DesignLayout ui;
    private final DesignWorkspace root;
    private final Map<Mode, Button> tabs = new EnumMap<>(Mode.class);
    private final Map<Mode, Bookmark> places = new EnumMap<>(Mode.class);
    private final View routes = new View("站场资料");
    final View monitor = new View("试算记录");
    private final UIElement fixed = new UIElement();
    private final ScrollerView list = new ScrollerView();
    private Mode active = Mode.STATION, previous = Mode.STATION;
    private boolean navigating;
    private View observed;
    private String routeStart = "";
    private final Map<Mode, Float> proportions = new EnumMap<>(Mode.class);
    private Mode fitted;
    private Float beforePreview, beforeShelf;
    private com.lowdragmc.lowdraglib2.editor.ui.ViewContainer collapsedInspector;
    private boolean panelTool;

    // Keep the user's splitter positions per workspace. An explicit click on a collapsed
    // shelf must still reveal it, including shelves moved to a different dock.
    void layoutTools() {
        // A live stroke and a lamp test do not edit the previously selected object's fields.
        // Respect a manually collapsed inspector and leave a re-docked group untouched.
        boolean tool = root.panelSelected() && ui.panel.usingTool();
        if (tool != panelTool) {
            panelTool = tool;
            var pane = root.details.getViewContainer();
            if (tool && pane != null && !pane.isCollapse() && pane.getAllViews().size() == 1) {
                collapsedInspector = pane;
                pane.collapse();
            } else if (!tool && collapsedInspector != null) {
                if (collapsedInspector == pane) pane.expand();
                collapsedInspector = null;
            }
        }
        var parent = root.bottomWindow.getParentWindow();
        if (parent == null || parent.getSplitView() == null) return;
        var split = parent.getSplitView();
        var shelf = root.resources.getViewContainer();
        boolean showingShelf = shelf != null && !shelf.isCollapse()
                && shelf == root.bottomWindow.getLeftBottom() && shelf.isViewSelected(root.resources);
        if (beforeShelf != null && (!showingShelf || fitted != active || ui.desk.preview())) {
            float restore = beforeShelf;
            beforeShelf = null;
            if (Math.abs(split.getPercentage() - 67) < .1f) parent.splitStyle(s -> s.percentage(restore));
        }
        if (active == Mode.STATION && ui.desk.preview()) {
            tools();
            if (beforePreview == null) {
                beforePreview = split.getPercentage();
                parent.splitStyle(s -> s.percentage(Math.min(55f, beforePreview)));
            }
            return;
        }
        if (beforePreview != null) {
            float restore = beforePreview;
            beforePreview = null;
            parent.splitStyle(s -> s.percentage(restore));
        }
        if (fitted == active) {
            if (showingShelf && beforeShelf == null && split.getPercentage() > 68f) {
                beforeShelf = split.getPercentage();
                parent.splitStyle(s -> s.percentage(67));
            }
            return;
        }
        if (fitted != null) proportions.put(fitted, split.getPercentage());
        fitted = active;
        float defaultShare = switch (active) {
            case PANEL -> 95;
            case DESIGN -> 68;
            case TEST -> 75;
            case STATION -> 74;
        };
        parent.splitStyle(s -> s.percentage(proportions.getOrDefault(active, defaultShare)));
    }

    void revealShelf() {
        var parent = root.bottomWindow.getParentWindow();
        if (parent != null && parent.getSplitView() != null
                && parent.getSplitView().getPercentage() > 85)
            parent.splitStyle(s -> s.percentage(73));
    }

    private record Bookmark(
            DesignWorkspace.Document doc,
            View view,
            String selection,
            StationMap.Viewport viewport,
            String filter,
            boolean states,
            boolean inputs,
            boolean hidden) {}

    DesignModes(DesignLayout ui, DesignWorkspace root) {
        this.ui = ui;
        this.root = root;
        root.topPlaceholder.layout(
                l -> l.flexDirection(FlexDirection.ROW).gapAll(2).paddingLeft(6));
        for (var mode : Mode.values()) {
            var b = new Button().setText(mode.title, false).setOnClick(e -> go(mode));
            b.layout(l -> l.width(41).height(13).flexShrink(0).paddingAll(0));
            tabs.put(mode, b);
            root.topPlaceholder.addChild(b);
        }
        ui.title.textStyle(s -> s.adaptiveWidth(false)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL));
        root.topPlaceholder.addChild(ui.title.layout(l -> l.marginLeft(6).marginTop(2).flex(1).minWidth(0))
                .setOverflowVisible(false));
        root.resources.getViewContainer().addViews(routes, monitor).selectView(root.resources);
        routes.addChild(fixed.layout(l -> l.widthPercent(100).flexShrink(0)));
        routes.addChild(list.layout(l -> l.widthPercent(100).flex(1)));
        root.bottomWindow.addEventListener(UIEvents.MOUSE_DOWN, e -> revealShelf(), true);
        paint();
    }

    // Clicking a non-focusable toolbar or drawing gives LDLib's window the key event.
    void shortcuts(UIElement window) {
        // LDLib dispatches KEY_DOWN to the nearest focusable ancestor after a canvas click.
        window.setFocusable(true);
        // A modal can remove its focused button with no next mouse event. LDLib still
        // sends keys to that detached subtree until a live element requests focus.
        window.addEventListener(UIEvents.TICK, e -> {
            var screen = window.getModularUI();
            if (screen == null) return;
            var focused = screen.getFocusedElement();
            if (focused != null && focused.getModularUI() == screen) return;
            for (var child : root.getChildren().reversed())
                if (child instanceof Dialog && child.isDisplayed()) {
                    child.focus();
                    return;
                }
            window.focus();
        });
        window.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    for (var element = e.target; element != null; element = element.getParent())
                        if (element instanceof Dialog || element instanceof TextField) return;
                    if (e.keyCode == GLFW.GLFW_KEY_ESCAPE && (ui.desk.cancelDiff() || ui.desk.cancelTool() || ui.panel.cancelTool())) {
                        e.hasHandler = true;
                        e.stopPropagation();
                        return;
                    }
                    if ((e.modifiers & GLFW.GLFW_MOD_CONTROL) == 0 && !Screen.hasControlDown()) return;
                    if (ui.project != null && !ui.desk.preview()
                            && (e.modifiers & GLFW.GLFW_MOD_ALT) == 0
                            && (e.keyCode == GLFW.GLFW_KEY_Z || e.keyCode == GLFW.GLFW_KEY_Y || e.keyCode == GLFW.GLFW_KEY_S)) {
                        boolean shift = (e.modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
                        e.hasHandler = true;
                        e.stopImmediatePropagation();
                        if (ui.busy()) return;
                        ui.attempt(() -> {
                            if (e.keyCode == GLFW.GLFW_KEY_S) {
                                if (root.current == root.home) ui.disk.save(shift);
                                else ui.library.save(shift || ui.readOnly());
                            } else if (e.keyCode == GLFW.GLFW_KEY_Y || shift) ui.redo();
                            else ui.undo();
                        });
                        return;
                    }
                    int offset =
                            switch (e.keyCode) {
                                case GLFW.GLFW_KEY_PAGE_DOWN -> 1;
                                case GLFW.GLFW_KEY_PAGE_UP -> -1;
                                default -> 0;
                            };
                    if (offset != 0) {
                        go(
                                Mode.values()[
                                        Math.floorMod(
                                                active.ordinal() + offset, Mode.values().length)]);
                        e.hasHandler = true;
                        e.stopPropagation();
                    }
                },
                true);
    }

    void showTabs(boolean show) {
        for (var tab : tabs.values()) if (tab.isDisplayed() != show) tab.setDisplay(show);
    }

    Mode active() {
        return active;
    }

    private void paint() {
        for (var entry : tabs.entrySet()) {
            boolean chosen = entry.getKey() == active;
            var b = entry.getValue();
            b.buttonStyle(
                    s ->
                            s.baseTexture(new ColorRectTexture(chosen ? 0xff426480 : 0xff302e37))
                                    .hoverTexture(new ColorRectTexture(0xff536f86))
                                    .pressedTexture(new ColorRectTexture(0xff335470)));
            b.setText(
                    Component.literal(entry.getKey().title)
                            .withColor(chosen ? 0xffffff : 0xc0beca));
        }
    }

    void reset() {
        places.clear();
        routeStart = "";
        observed = root.station;
        active = previous = Mode.STATION;
        ui.testing = false;
        ui.library.running = false;
        paint();
        tools();
    }

    void toggleTest() {
        go(active == Mode.TEST ? previous : Mode.TEST);
    }

    private View view() {
        if (root.panelSelected()) return root.panel;
        if (root.drawing != null) return root.drawing;
        return ui.page == null ? root.current.view : root.tabs.get(ui.page);
    }

    private StationMap map() {
        if (root.panelSelected()) return null;
        if (root.drawing != null) return root.drawing.map;
        return ui.page == null && root.current == root.home ? ui.canvas : null;
    }

    // Native document tabs can cross workspace boundaries without a toolbar click.
    void leavingView() {
        if (!navigating && observed != null && view() == observed && ui.project != null) remember();
    }

    private void remember() {
        var map = map();
        places.put(
                active,
                new Bookmark(
                        root.current,
                        view(),
                        ui.selected,
                        map == null ? null : map.viewport(),
                        ui.filter,
                        ui.browser.states,
                        ui.browser.showInputs,
                        ui.browser.showHidden));
    }

    private void mode(Mode next) {
        ui.desk.cancelTool();
        if (active == Mode.PANEL && ui.project == root.home.data()) ui.panel.finish();
        else ui.panel.cancelTool();
        if (active == Mode.TEST && next != Mode.TEST) {
            ui.trial.leaveTrial();
        }
        if (next == Mode.TEST) {
            previous = active;
            ui.trial.prepareAxles();
        }
        active = next;
        ui.testing = next == Mode.TEST;
        ui.library.running = false;
        ui.hovered = ui.start = "";
        ui.dirtyTree = ui.dirtyInspector = true;
        paint();
    }

    void go(Mode next) { go(next, false); }

    // Only the station document is shared. Never follow a colleague into a private template.
    void followHome(Mode next) { go(next, true); }

    private void go(Mode next, boolean homeOnly) {
        if (ui.afterStep(() -> go(next, homeOnly))) return;
        if (ui.busy() || navigating || ui.desk.preview() && next != Mode.STATION) return;
        if (ui.project == null && root.current == root.home) {
            ui.disk.browse();
            return;
        }
        if (active == next) {
            tools();
            return;
        }
        if (ui.flow != null) ui.flow.sync();
        remember();
        navigating = true;
        try {
            var saved = places.get(next);
            if (saved != null
                    && (!root.documents.contains(saved.doc)
                            || saved.view == null
                            || saved.view.getViewContainer() == null
                            || !saved.view.getViewContainer().hasView(saved.view))) saved = null;
            if (next == Mode.TEST && saved != null && saved.doc != root.current) saved = null;
            if (homeOnly && saved != null && saved.doc != root.home) saved = null;
            var doc =
                    next == Mode.STATION || next == Mode.PANEL
                            ? root.home
                            : saved != null ? saved.doc : root.current;
            String focus = doc == root.current ? ui.selected : doc.selected;
            mode(next);
            if (next == Mode.PANEL) {
                root.openPanel();
            } else if (next == Mode.TEST && previous == Mode.PANEL) {
                saved = null;
                root.openPanel();
            } else if (saved != null) {
                root.focus(saved.view);
                root.activateSelected();
            } else if (next == Mode.STATION) {
                root.openDocument(root.home);
            } else if (doc == root.home && ui.project != null) {
                String bus = ui.project.bus.parents.get(focus);
                if (ui.project.edits.buses.containsKey(focus)) bus = focus;
                if (bus == null && !ui.project.edits.buses.isEmpty())
                    bus = ui.project.edits.buses.keySet().iterator().next();
                if (bus != null) {
                    root.drawing(bus, "");
                    if (next == Mode.DESIGN && focus.equals(ui.primary())) focus = bus;
                    if (next == Mode.TEST && ui.project.edits.buses.containsKey(focus)) {
                        var prior = places.get(Mode.STATION);
                        if (prior != null && prior.doc == doc) focus = prior.selection;
                    }
                } else {
                    root.open(null);
                    if (next == Mode.DESIGN) focus = ui.primary();
                }
            }
            ui.testing = active == Mode.TEST;
            if (ui.project != null) {
                String selection = saved == null ? focus : saved.selection;
                ui.select(ui.project.objects.containsKey(selection) ? selection : ui.primary());
                ui.restoreFilter(saved == null ? "" : saved.filter);
                if (saved != null) {
                    ui.browser.states = saved.states;
                    ui.browser.showInputs = saved.inputs;
                    ui.browser.showHidden = saved.hidden;
                    if (map() != null && saved.viewport != null) map().restore(saved.viewport);
                }
            }
            observed = view();
            tools();
            ui.evaluate();
            ui.status("");
        } finally {
            navigating = false;
        }
    }

    /** Follow native tab clicks, including templates and pages opened from a reference. */
    void follow() {
        var v = view();
        if (navigating || observed == v || v == null) return;
        observed = v;
        if (v == root.panel) ui.panel.refresh(false);
        if (v == root.station && ui.project != null && !ui.testing && !ui.desk.preview()
                && (ui.project.combinations.instances.containsKey(ui.selected)
                || ui.project.edits.buses.containsKey(ui.selected)))
            ui.select(ui.primary());
        if (!ui.testing) {
            var next =
                    v == root.panel ? Mode.PANEL : v == root.station ? Mode.STATION : Mode.DESIGN;
            if (next != active) mode(next);
        }
        tools();
    }

    void tools() {
        View target =
                active == Mode.TEST
                        ? monitor
                        : active == Mode.STATION && ui.project != null ? routes : null;
        if (target != null) {
            if (target.getViewContainer() != null) target.getViewContainer().selectView(target);
        } else if (ui.project == null
                || ui.flow == null && (root.drawing == null || root.drawing.circuit == null))
            root.resources.getViewContainer().selectView(root.resources);
        else if (ui.flow != null) root.showTools(ui.flow);
        else root.nodes.getViewContainer().selectView(root.nodes);
    }

    private UIElement selectedRow;
    private boolean scrollPending;
    private float listHeight;

    void trackRow(UIElement row) {
        selectedRow = row;
        scrollPending = true;
    }

    void revealSelectedRow() {
        if (ui.dirtyTree || selectedRow == null || active != Mode.STATION) return;
        float h = list.viewPort.getContentHeight();
        if (h > 0 && (scrollPending || Math.abs(h - listHeight) >= 1)) {
            scrollPending = !ObjectBrowser.revealRow(list, selectedRow);
            listHeight = h;
        }
    }

    void refresh() {
        if (ui.project == null || active != Mode.STATION || ui.project.edits.draft != null) return;
        var p = ui.project;
        selectedRow = null;
        list.clearAllScrollViewChildren();
        fixed.clearAllChildren();
        if (ui.desk.table(list, fixed)) {
            routeStart = "";
            return;
        }
        var stock = ui.desk.stockFilter();
        if (!p.plan.signals.containsKey(routeStart)
                || !ui.desk.inArea(p.plan.devices.get(routeStart).area())) routeStart = "";
        if (p.plan.signals.containsKey(ui.start)) routeStart = ui.start;
        if (!stock.isEmpty() || ui.desk.drawingRoute() && ui.start.isEmpty()) routeStart = "";
        var all = stock.isEmpty() ? p.plan.ways.values() : p.station.stockRoutes(stock);
        var header = line();
        header.addChild(
                new Button()
                        .setText(stock.isEmpty() ? "全部始端" : p.name(stock) + " ×", false)
                        .setOnClick(
                                e -> {
                                    routeStart = ui.start = "";
                                    ui.desk.clearSelection();
                                    list.verticalScroller.setValue(0f);
                                    ui.dirtyInspector = true;
                                    refresh();
                                })
                        .layout(l -> l.width(60).height(15)));
        label(header, routeStart.isEmpty() ? "始端" : p.name(routeStart), 0xffa1c9ea, 1);
        label(header, "终端", 0xffa1c9ea, 1);
        label(header, "经由道岔", 0xffa1c9ea, 2);
        label(header, "区段", 0xffa1c9ea, 2);
        fixed.addChild(header.layout(l -> l.widthPercent(100).height(17).flexShrink(0)));
        for (var w : ui.desk.bySheet(all, way -> way.area())) {
            if (!routeStart.isEmpty() && !w.from().equals(routeStart)) continue;
            boolean candidate = ui.desk.candidate(w.id());
            if (!w.block() && !p.enabledRoutes.contains(w.id()) && !candidate) continue;
            if (!p.station.data.managedAreas.isEmpty() && !p.station.manages(w.area())) continue;
            var row = line();
            int fg = 0xffe3e7ef;
            boolean selected = candidate || !ui.desk.drawingRoute() && ui.selected.equals(w.id());
            if (selected) trackRow(row);
            DesignLayout.highlightRow(row, () -> selected);
            row.addChild(
                    new Label()
                            .setText(
                                    Component.literal(
                                                    w.block()
                                                            ? "分区"
                                                            : !p.enabledRoutes.contains(w.id()) ? "候选"
                                                            : p.basic(w.id()) ? "基本" : "经由")
                                            .withColor(fg))
                            .layout(l -> l.width(60)));
            label(row, p.name(w.from()), fg, 1);
            label(row, p.name(p.plan.terminal(w)), fg, 1);
            var points = new StringJoiner("  ");
            w.points()
                    .forEach(
                            (id, arm) ->
                                    points.add(
                                            p.name(id).replace("号岔", "")
                                                    + (arm.equals(p.normal(id)) ? "定" : "反")));
            if (p.plan.incompleteWays.contains(w.id())) points.add("缺机");
            label(row, points.toString(), fg, 2);
            label(row, String.join("  ", w.tracks().stream().map(p::name).toList()), fg, 2);
            row.addEventListener(UIEvents.MOUSE_ENTER, e -> ui.hovered = w.id());
            row.addEventListener(
                    UIEvents.MOUSE_LEAVE,
                    e -> {
                        if (w.id().equals(ui.hovered)) ui.hovered = "";
                    });
            row.addEventListener(
                    UIEvents.MOUSE_DOWN,
                    e -> {
                        if (e.button == 0 && !candidate) ui.pickObject(w.id());
                    });
            ui.row(list, row, 15);
        }
    }

    private static UIElement line() {
        return new UIElement()
                .layout(
                        l ->
                                l.flexDirection(FlexDirection.ROW)
                                        .paddingHorizontal(4)
                                        .paddingTop(2)
                                        .gapAll(4));
    }

    private static void label(UIElement row, String text, int color, int flex) {
        var label = new Label();
        label.setText(Component.literal(text).withColor(color));
        label.textStyle(s -> s.adaptiveWidth(false)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL));
        row.addChild(label.layout(l -> l.flex(flex).minWidth(0)).setOverflowVisible(false));
    }
}
