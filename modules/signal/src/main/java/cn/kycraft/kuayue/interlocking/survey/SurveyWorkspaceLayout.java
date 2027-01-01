package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyCanvas.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.menu.MenuTab;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.styletemplate.Sprites;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import org.appliedenergistics.yoga.YogaEdge;

import java.util.*;
import java.util.function.Consumer;

/** The held-paper editor uses the same dock host and views as the 6502 designer. */
final class SurveyWorkspaceLayout extends Editor {
    private enum Page {
        PLAN,
        STATION,
        LINES,
        TRACK,
        MAINLINE,
        POINT,
        ROUTE,
        SIGNAL,
        SERVICE,
        CENTRE, MILEAGE, PAIR,
        AREAS,
        CHOOSE, REBIND;

        boolean measures() {
            return this == MILEAGE || this == PAIR;
        }

        boolean picksLocation() {
            return measures() || this == CENTRE || this == REBIND;
        }
    }

    private final UUID paper;
    private SurveyEditorView view;
    private SurveyCanvas canvas;
    private SurveyDocument doc;
    private StationSheet sheet;
    private UUID line, focus;
    private Point point;
    private Gate gate;
    private List<Point> choices = List.of();
    private Page page = Page.PLAN, priorPage = Page.PLAN;
    private final View catalog = new View("对象");
    private final View drawing = new View("站场图");
    private final View properties = new View("属性");
    private final View routes = new View("正线径路");
    private final ScrollerView tree = new ScrollerView();
    private final ScrollerView inspector = new ScrollerView();
    private final ScrollerView routeList = new ScrollerView();
    private final SurveyMapView mapView = new SurveyMapView(this);
    private final UIElement options = horizontal();
    private final TextElement heading = label("", TEXT);
    private final TextElement status = label("正在读取测绘资料…", TEXT);
    private final TextElement title = label("站点平面图", TEXT);
    private final TextField field = new TextField(), code = new TextField(), search = new TextField();
    private SurveyDirectory directory;
    private SurveyCanvas oldCanvas;
    private SurveyEditorView oldArea;
    private boolean previewOld, removing;
    private SurveyDirectory.Repair repair;
    private UUID match;
    private UUID inspected;
    private long inspectedAt;
    private boolean singleTrack;
    private UUID replacing;
    private SurveyLinePreview stroke;
    private boolean leftFork;
    private boolean repeatStock;
    private long noticeUntil;
    private final Set<SurveyDirectory.Group> collapsed = EnumSet.noneOf(SurveyDirectory.Group.class);
    private boolean selectedFromTree, revealRow, resetInspector, dirty, dirtyTree;
    private UUID selected;
    private int pass, chosen;
    private boolean initial = true, leaving;
    private int drawingPercent;
    private String local = "", inputKey = "";
    private final long opened;

    SurveyWorkspaceLayout(UUID paper, long session) {
        this.paper = paper;
        this.opened = session;
        centerWindow.getParentWindow().removeSplitWindow(leftWindow);
        leftWindow = centerWindow;
        rootWindow.splitStyle(s -> s.percentage(SurveyViewport.MAIN_PERCENT));
        centerWindow.getLeftTop().addView(drawing);
        var side = rightWindow.splitStyle(s -> s.percentage(41)).splitNew(YogaEdge.TOP);
        side.getFirst().setImmortal(true).getLeftTop().addView(catalog);
        side.getSecond().setImmortal(true).getLeftTop().addView(properties);
        bottomWindow.getLeftBottom().addView(routes);

        var panels = List.of(drawing, catalog, properties, routes);
        menu("图纸", menu -> {
            if (view == null) return;
            if (busy()) {
                menu.leaf(inspectorTitle(), () -> activate(properties));
                return;
            }
            menu.leaf("图纸概览", () -> {
                page(Page.PLAN);
                activate(properties);
            });
            if (doc.sealed) return;
            menu.leaf("车站资料", () -> show(Page.STATION));
            menu.leaf("线路卡", () -> show(Page.LINES));
            menu.leaf("测绘范围", () -> show(Page.AREAS));
        });
        menu("绘图", menu -> {
            if (view == null) return;
            if (doc.sealed || busy()) {
                menu.leaf(inspectorTitle(), () -> activate(properties));
                return;
            }
            menu.leaf("股道", this::startTrack);
            menu.leaf("定正线", this::startMainline);
            menu.leaf("站中心", () -> stationTool(Page.CENTRE));
            menu.leaf("标定里程", () -> show(Page.MILEAGE));
            menu.leaf("对应断面", this::startPair);
            if (!sheet.isStation()) menu.leaf("区间径路", this::startInterval);
        });
        menu("视图", menu -> {
            if (canvas != null) {
                var display = previewOld ? oldCanvas : canvas;
                menu.leaf("显示全图", display::fit);
                if (!busy() && point != null) menu.leaf("聚焦选中", this::frameSelection);
                menu.leaf(display.signals ? "隐藏信号机" : "显示信号机", () -> display.signals = !display.signals);
                menu.leaf(display.joints ? "隐藏绝缘节" : "显示绝缘节", () -> display.joints = !display.joints);
                menu.leaf(display.mileage ? "隐藏里程和站中心" : "显示里程和站中心", () -> display.mileage = !display.mileage);
            }
            for (var panel : panels) menu.leaf(panel.getName(), () -> activate(panel));
        });
        topPlaceholder.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(4).paddingLeft(4));
        topPlaceholder.addChildren(title.layout(l -> l.flex(1).minWidth(0).height(13)),
                options.layout(l -> l.height(13).flexShrink(0)));
        var leave = control("返回现场", false, this::returnToField);
        buttonContainer.addChildAt(leave.layout(l -> l.width(50).height(13).paddingAll(0)), 0);

        search.textFieldStyle(s -> s.placeholder(Component.literal("查找名称或编号")));
        search.setTextResponder(s -> {
            dirtyTree = true;
            tree.verticalScroller.setValue(0f);
        });
        keepInGame(panels);
        for (var list : List.of(inspector, tree, routeList))
            list.viewPort.style(s -> s.backgroundTexture(new ColorRectTexture(0xff282d34)));
        for (var panel : panels) panel.layout(l -> l.paddingAll(3).gapAll(2));
        var clearSearch = control("×", false, () -> {
            search.setValue("", false);
            revealRow = true;
        });
        catalog.addChildren(horizontal().addChildren(fill(search),
                clearSearch.layout(l -> l.width(16))).layout(l -> l.widthPercent(100).height(16)), fill(tree));
        properties.addChildren(heading.layout(l -> l.widthPercent(100).height(14)), fill(inspector));
        drawing.addChild(fill(mapView));
        routes.addChild(fill(routeList));
        addChild(status.layout(l -> l.widthPercent(100).height(15).paddingHorizontal(5).flexShrink(0))
                .style(s -> s.backgroundTexture(Sprites.RECT_SOLID)));
        addEventListener(UIEvents.TICK, e -> refresh());
    }

    // A paper is already a project. Do not load LDLib's global file/settings UI or resize Minecraft.
    @Override protected void initEditorSettings() {}
    @Override protected void initMenus() {}
    @Override protected void onPrepareInspectorView() {}
    @Override protected void onPrepareHistoryView() {}
    @Override protected void onPrepareResourceView() {}
    @Override protected Editor createNewEditorInstance() { return new SurveyWorkspaceLayout(paper, opened); }
    @Override public Component getTitle() { return Component.literal("站点平面图"); }

    void sizeDrawing(int height) {
        var host = bottomWindow.getParentWindow();
        if (host == null || host.getSplitView() == null) return;
        // Once the player moves the divider, respect their layout on subsequent resizes.
        if (drawingPercent != 0 && Math.abs(host.getSplitView().getPercentage() - drawingPercent) > 1f) return;
        drawingPercent = SurveyViewport.drawingPercent(height);
        host.splitStyle(s -> s.percentage(drawingPercent));
    }

    private static void keepInGame(List<View> panels) {
        // Floating OS windows and their opt-out arrived together after LDLib 2.2.19.
        try {
            var floatable = View.class.getMethod("setFloatable", boolean.class);
            for (var panel : panels) floatable.invoke(panel, false);
        } catch (NoSuchMethodException absent) {
            // This release only supports in-game docking.
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot configure survey views", e);
        }
    }

    private void menu(String name, Consumer<TreeBuilder.Menu> items) {
        menuContainer.addChild(new MenuTab(this) {
            @Override protected Component getComponent() { return Component.literal(name); }
            @Override protected TreeBuilder.Menu createDefaultMenu() {
                var menu = TreeBuilder.Menu.start();
                items.accept(menu);
                return menu;
            }
        }.createMenuTab());
    }

    @Override
    public void openMenu(UIElement origin, float x, float y, TreeBuilder.Menu menu) {
        // Tab context menus supply a screen pointer. MenuTab supplies layout coordinates already.
        if (origin instanceof Tab) {
            var local = origin.getLocalMouse(x, y);
            super.openMenu(local.x, local.y, menu);
        } else {
            super.openMenu(x, y, menu);
        }
    }

    private static void activate(View target) {
        var container = target.getViewContainer();
        if (container != null) {
            container.expand();
            container.selectView(target);
        }
    }

    private void show(Page next) {
        repeatStock = next == Page.TRACK;
        if (next == Page.PLAN && point != null && !stocks().isEmpty() && page != Page.POINT) {
            page(Page.POINT);
            focus = null;
            select(SurveyDirectory.Group.STOCKS, stocks().getFirst().id);
        } else page(next);
        activate(properties);
    }

    private void returnToField() {
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof SurveyEditorScreen editor && editor.owns(paper)) editor.onClose();
    }

    boolean owns(UUID id) {
        return paper.equals(id);
    }

    void leave() {
        var player = Minecraft.getInstance().player;
        if (!leaving && player != null && owns(PaperArchive.id(player.getMainHandItem()))) send("close");
        leaving = true;
    }

    private static UIElement fill(UIElement child) {
        return child.layout(l -> l.widthPercent(100).flex(1).minHeight(0).minWidth(0));
    }

    private static UIElement horizontal() {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2));
    }

    private static TextElement label(String title, int color) {
        var label = new TextElement().setText(Component.literal(title));
        label.textStyle(s -> s.adaptiveWidth(false).adaptiveHeight(false)
                .textColor(color).textWrap(TextWrap.HOVER_ROLL)
                .textAlignHorizontal(Horizontal.LEFT).textAlignVertical(Vertical.CENTER));
        return label;
    }

    private Button control(String title, boolean active, Runnable run) {
        var button = new Button().setText(title, false);
        button.textStyle(s -> s.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        button.text.layout(l -> l.flex(1).minWidth(0));
        if (run != null) {
            button.setOnClick(e -> {
                if (e.button != 0) return;
                run.run();
                dirty = true;
            });
        } else {
            button.setActive(false);
            button.textStyle(s -> s.textColor(0xff93929a));
        }
        int tint = run == null ? 0xff35373c : active ? 0xff235a62 : 0xff343941;
        button.buttonStyle(s -> s.baseTexture(new ColorRectTexture(tint)));
        if (active && run != null) button.textStyle(s -> s.textColor(MAIN));
        return button;
    }

    private static void row(ScrollerView list, UIElement element, int height) {
        list.addScrollViewChild(element.layout(l -> l.widthPercent(100).height(height).flexShrink(0)));
    }

    // All rows are direct children. Wait for LDLib to lay out the rebuilt list before revealing one.
    private static void reveal(ScrollerView list, UIElement row) {
        row.addEventListener(UIEvents.LAYOUT_CHANGED, e -> {
            row.removeEventListener(UIEvents.LAYOUT_CHANGED, e.currentListener);
            float height = list.viewPort.getContentHeight();
            float range = list.getContainerHeight() - height;
            if (range <= 0) return;
            float top = row.getLayoutY(), bottom = top + row.getSizeHeight();
            float offset = list.verticalScroller.getNormalizedValue() * range;
            if (top < offset) list.verticalScroller.setNormalizedValue(top / range);
            else if (bottom > offset + height)
                list.verticalScroller.setNormalizedValue((bottom - height) / range);
        });
    }

    private void note(String title, int color) {
        row(inspector, label(title, color), 15);
    }

    private void action(String title, boolean active, Runnable run) {
        var button = control(title, false, run);
        if (active && run != null) {
            button.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0xff315f90)));
            button.textStyle(s -> s.textColor(0xffffffff));
        }
        row(inspector, button, 18);
    }

    private void pair(String a, Runnable first, String b, Runnable second) {
        row(inspector, horizontal().addChildren(fill(control(a, false, first)),
                fill(control(b, false, second))), 18);
    }

    private void box(TextField widget, String initial) {
        String key = page + ":" + view.active() + ":" + (gate == null ? "" : gate.id());
        if (widget == field && !key.equals(inputKey)) {
            inputKey = key;
            field.setValue(initial, false);
            code.setValue(doc.stationCode, false);
        }
        row(inspector, widget, 17);
    }

    private boolean busy() {
        return view.current() != null || !view.addition().isEmpty();
    }

    private void option(String name, int width, boolean active, Runnable action) {
        options.addChild(control(name, active, action).layout(l -> l.width(width).height(13).paddingAll(0)));
    }

    private void commitOption(String name, int width, Runnable run) {
        var button = control(name, false, run);
        if (run != null) button.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0xff315f90)));
        options.addChild(button.layout(l -> l.width(width).height(13).paddingAll(0)));
    }

    private static void selection(Button button) {
        button.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0xff554122)));
        button.textStyle(s -> s.textColor(GOLD));
    }

    private void stationTool(Page next) {
        if (sheet.isStation()) show(next);
        else {
            show(Page.STATION);
            local = "请先保存车站资料，再选择绘图工具";
        }
    }

    private void startTrack() {
        if (stocks().isEmpty()) {
            point = null;
            selected = null;
        }
        focus = null;
        stationTool(Page.TRACK);
    }

    private void startMainline() {
        if (!sheet.isStation()) stationTool(Page.MAINLINE);
        else if (page == Page.MAINLINE) activate(properties);
        else if (line == null) show(Page.LINES);
        else drawLine(null);
    }

    private void startInterval() {
        point = null;
        focus = null;
        show(line == null ? Page.LINES : Page.SERVICE);
    }

    private void startPair() {
        if (doc.routes.stream().anyMatch(r -> !r.automatic())) show(Page.PAIR);
        else {
            startMainline();
            local = "对应断面需要先在同一线路上绘制正线";
        }
    }

    private void tools() {
        mapView.clearTools();
        options.clearAllChildren();
        var current = view.current();
        boolean idle = !busy();
        boolean track = current != null && current.service() == null;
        boolean wiring = current != null && !track;
        var mode = page == Page.CHOOSE ? priorPage : page;
        boolean route = wiring || mode == Page.MAINLINE || mode == Page.SERVICE;
        boolean selecting = idle && !route && mode != Page.TRACK && !mode.picksLocation();
        mapView.tool("select", "选择", selecting, idle ? () -> show(Page.PLAN) : null);
        if (!doc.sealed) {
            mapView.tool("siding", "股道", track || mode == Page.TRACK,
                    idle ? this::startTrack : track ? () -> activate(properties) : null);
            mapView.tool("mainline", "定正线", route, idle ? this::startMainline : wiring ? () -> page(Page.PLAN) : null);
            mapView.tool("station_center", "站中心", mode == Page.CENTRE,
                    idle ? () -> stationTool(Page.CENTRE) : null);
            mapView.tool("mileage", "标定里程", mode == Page.MILEAGE, idle ? () -> show(Page.MILEAGE) : null);
            mapView.tool("pair_section", "对应断面", mode == Page.PAIR, idle ? this::startPair : null);
            if (idle && !sheet.isStation() && !intervalForm())
                option("区间径路", 48, false, this::startInterval);
        }
        if (current != null) {
            if (!track) {
                option("重选起端", 43, false, current.start().equals("待选") ? null : () -> send("start"));
                option("重选终端", 43, false, current.end().equals("待选") ? null : () -> send("end"));
                option("交换", 31, false, current.complete() ? () -> send("reverse") : null);
            }
            option("撤销", 31, false, () -> send("undo"));
            option("放弃", 31, false, () -> send("cancel"));
            if (!track) {
                boolean ready = view.rows().stream().allMatch(SurveyEditorView.Row::complete);
                commitOption("确认 " + view.rows().size() + " 条", 48, ready ? () -> send("apply") : null);
            }
        } else if (idle && !doc.sealed && line != null) {
            if (page == Page.MAINLINE || intervalForm()) {
                option("单线", 32, singleTrack, () -> singleTrack = true);
                option("复线", 32, !singleTrack, () -> singleTrack = false);
                if (page == Page.MAINLINE) {
                    option("撤销", 32, false, stroke == null ? null : this::undoLine);
                    option("放弃", 32, false, () -> page(Page.PLAN));
                    commitOption("确认", 42, stroke != null && stroke.complete()
                            && stroke.failure(singleTrack, replacing).isEmpty() ? this::saveLine : null);
                }
            } else if (page.measures() && !visits().isEmpty()) {
                option("− 0.5", 38, false, () -> nudge(-.5));
                option("+ 0.5", 38, false, () -> nudge(.5));
            }
        }
    }

    private void send(String cmd) {
        local = "";
        PacketDistributor.sendToServer(
                new SurveyInput(
                        SurveyInput.Op.EDIT,
                        paper,
                        null,
                        null,
                        0,
                        cmd,
                        view == null ? -1 : view.revision()));
    }

    private void page(Page next) {
        if (next != page) mapView.cancelMarking();
        if (page == Page.MAINLINE && next != page) {
            stroke = null;
            replacing = null;
        }
        page = next;
        removing = false;
        if (next != Page.REBIND && next != Page.CHOOSE) repair = null;
        noticeUntil = 0;
        dirty = true;
        resetInspector = true;
        chosen = 0;
        local = "";
        inputKey = "";

        if (next == Page.PLAN) {
            selected = line;
            point = null;
            focus = null;
        }
    }

    private void compareArea(boolean before) {
        if (before != previewOld) (before ? oldCanvas : canvas).copyViewport(before ? canvas : oldCanvas);
        previewOld = before;
        doc = before ? oldArea.sheet() : view.sheet();
        sheet = new StationSheet(doc);
        directory = new SurveyDirectory(before ? oldArea : view);
        revealRow = true;
    }

    private void load(SurveyEditorView incoming) {
        mapView.cancelMarking();
        var previous = view;
        view = incoming;
        doc = incoming.sheet();
        if (previous != null && previous.revision() != incoming.revision()) {
            stroke = null;
            replacing = null;
            removing = false;
            if (page == Page.ROUTE && doc.routes.stream().noneMatch(r -> r.id.equals(focus)))
                page(Page.PLAN);
        }
        directory = new SurveyDirectory(view);
        if (incoming.previousArea() != null) {
            var before = incoming.previousArea();
            previewOld = false;
            oldCanvas = new SurveyCanvas(before.map, Minecraft.getInstance().font, doc.map);
            oldArea = new SurveyEditorView(opened, incoming.revision(), before, List.of(),
                    null, null, "", "", List.of());
        } else {
            oldCanvas = null;
            oldArea = null;
            previewOld = false;
        }
        if (repair != null && directory.repairs.stream().noneMatch(r -> r.id().equals(repair.id()))) {
            var next = directory.nextOnRoute(repair);
            if (next.isPresent()) {
                relocate(next.get().id());
                revealRow = true;
            } else {
                UUID owner = repair.routeId();
                page(Page.PLAN);
                doc.routes.stream().filter(r -> r.id.equals(owner)).findFirst().ifPresent(r -> {
                    openRoute(r);
                    select(SurveyDirectory.Group.LINES, r.id);
                });
            }
        }
        if (previous == null || !Objects.equals(previous.active(), view.active())) {
            revealRow = true;
            collapsed.remove(SurveyDirectory.Group.DRAW);
            search.setValue("", false);
        }
        sheet = new StationSheet(doc);
        if (canvas == null || !canvas.mapEquals(doc.map) || oldArea != null || previous.previousArea() != null) {
            var before = canvas;
            canvas = new SurveyCanvas(doc.map, Minecraft.getInstance().font,
                    oldArea == null ? null : oldArea.sheet().map);
            if (before != null && oldArea == null && previous.previousArea() == null
                    && previous.sheet().map.rails.equals(doc.map.rails)) canvas.copyViewport(before);
        }
        if (!incoming.warning().isEmpty() && previous != null) local = "";
        if (point != null && doc.map.rail(point) == null) {
            point = null;
            page(Page.PLAN);
        }
        if (gate != null)
            gate =
                    doc.map.gates.stream()
                            .filter(g -> g.id().equals(gate.id()))
                            .findFirst()
                            .orElse(null);
        if (line == null || doc.lines.stream().noneMatch(l -> l.id().equals(line)))
            selectLine(doc.selection.line != null ? doc.selection.line
                    : doc.lines.isEmpty() ? null : doc.lines.getFirst().id());
        if (view.current() != null && view.current().service() != null)
            line = view.current().service().line();
        if (page == Page.SIGNAL && gate == null) {
            point = null;
            page(Page.PLAN);
        }
        if (previous != null
                && ((!previous.addition().isEmpty() && view.addition().isEmpty())
                        || previous.current() != null && view.current() == null)) {
            point = null;
            focus = null;
            var last = previous.current();
            page(Page.PLAN);
            if (last != null && last.service() == null) {
                if (repeatStock) page(Page.TRACK);
                doc.stocks.stream().filter(s -> s.id.equals(last.stock()) && !s.pending).findFirst().ifPresent(s -> {
                    point = s.point;
                    if (!repeatStock) page(Page.POINT);
                    select(SurveyDirectory.Group.STOCKS, s.id);
                });
            } else if (last != null) {
                doc.routes.stream().filter(r -> r.id.equals(last.id())).findFirst().ifPresent(r -> {
                    openRoute(r);
                    select(SurveyDirectory.Group.LINES, r.id);
                });
            }
        }
        if (previous != null
                && page == Page.STATION
                && (!Objects.equals(doc.name, previous.sheet().name)
                        || !Objects.equals(doc.stationCode, previous.sheet().stationCode)
                        || !Objects.equals(doc.station, previous.sheet().station))) page(Page.PLAN);
        if (previous != null && previous.sheet().lines.size() < doc.lines.size()) {
            selectLine(doc.selection.line);
            page(Page.PLAN);
        }
        if (page == Page.PLAN && view.current() == null) selected = line;
        if (initial) {
            initial = false;
            point = incoming.target();
            if (point != null) page(Page.POINT);
            else if (!sheet.isStation()
                    && doc.map.gates.stream().anyMatch(Gate::entry)
                    && !doc.sealed) page(Page.STATION);
        }
        if (incoming.current() != null && page != Page.CHOOSE && page != Page.PLAN)
            page(Page.PLAN);
        noticeUntil = net.minecraft.Util.getMillis() + 3500;
    }

    private String location() {
        return location(point);
    }

    private String location(Point point) {
        if (point == null) throw new IllegalStateException("缺少图纸选点");
        var hit = SurveyTarget.of(doc.map, point);
        return "\t" + hit.rail() + "\t" + hit.metres();
    }

    private String lineName(UUID id) {
        return doc.lines.stream()
                .filter(l -> l.id().equals(id))
                .map(SurveyDocument.Line::name)
                .findFirst()
                .orElse("未登记线路");
    }

    private String stockName(UUID id) {
        return doc.stocks.stream()
                .filter(t -> t.id.equals(id))
                .map(t -> t.name)
                .findFirst()
                .orElse("股道");
    }

    private String end(SurveyDocument.Waypoint mark) {
        return mark == null ? "待选" : mark.pending || mark.point == null ? "待核对" : sheet.endpointName(mark.point);
    }

    private String routeEnd(SurveyDocument.Route route, boolean first) {
        if (route.automatic() && route.section != null)
            return route.section.pending() ? "待核对" : sheet.endpointName(first ? route.section.start() : route.section.end());
        return end(first ? route.start() : route.end());
    }

    private List<SurveyDocument.Stock> stocks() {
        return point == null
                ? List.of()
                : doc.stocks.stream()
                        .filter(t -> !t.pending && !offsets(t.path, point).isEmpty())
                        .toList();
    }

    private List<SurveyDocument.Route> visits() {
        return point == null
                ? List.of()
                : doc.routes.stream().filter(r -> !offsets(r.path(), point).isEmpty()).toList();
    }

    private void selectLine(UUID id) {
        line = id;
        pass = 0;
        if (id != null && !sheet.isStation()) {
            var service = view.intervalService(id);
            singleTrack = service.singleTrack();
            pass = service.pass();
        }
    }

    private void openRoute(SurveyDocument.Route r) {
        line = r.service.line();
        focus = r.id;
        pass = r.service.pass();
        singleTrack = r.service.singleTrack();
        point = RouteSection.of(r).map(RouteSection::start).orElse(r.startPoint());
        if (r.draft != null) {
            var first = r.draft.start != null ? r.draft.start : r.draft.end;
            if (first != null) point = first.point;
        }
        var pin = r.via().stream().filter(v -> v.stock != null).findFirst();
        if (pin.isPresent()) {
            var stock =
                    doc.stocks.stream()
                            .filter(t -> t.id.equals(pin.get().stock))
                            .findFirst()
                            .orElse(null);
            if (stock != null) point = stock.point;
        }
        if (point != null && doc.map.rail(point) == null) point = null;
        page(Page.ROUTE);
        activate(properties);
    }

    private void showGate(Gate value) {
        gate = value;
        focus = null;
        point = gate.point();
        page(Page.SIGNAL);
        select(SurveyDirectory.Group.GATES, gate.id());
    }

    private void select(SurveyDirectory.Group group, UUID id) {
        selected = id;
        if (id == null) return;
        if (!selectedFromTree) {
            collapsed.remove(group);
            if (!search.getValue().isEmpty()) search.setValue("", false);
            revealRow = true;
        }
    }

    private void relocate(UUID id) {
        if (doc.sealed) return;
        repair = directory.repairs.stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
        if (repair == null) return;
        selected = id;
        collapsed.remove(SurveyDirectory.Group.REPAIR);
        point = null;
        focus = null;
        page(Page.REBIND);
        activate(properties);
    }

    private void frameSelection() {
        activate(drawing);
        for (var stock : doc.stocks) if (stock.id.equals(selected) && !stock.path.isEmpty()) {
            canvas.frame(stock.path);
            return;
        }
        for (var route : doc.routes) if (route.id.equals(selected) && !route.path().isEmpty()) {
            canvas.frame(route.path());
            return;
        }
        if (point != null) canvas.centre(point);
    }

    private void navigate(SurveyDirectory.Entry item) {
        if (item.target() instanceof SurveyEditorView.Row row) {
            if (row.service() == null) return;
            if (!row.id().equals(view.active())) send("focus\t" + row.id());
            page(Page.PLAN);
            return;
        }
        if (item.target() instanceof SurveyDocument.Line value) {
            selectLine(value.id());
            point = null;
            focus = null;
            page(Page.PLAN);
        } else if (item.target() instanceof SurveyDocument.Route route) {
            openRoute(route);
        } else if (item.target() instanceof SurveyDocument.Stock stock) {
            if (stock.pending || stock.point == null) {
                relocate(stock.id);
                return;
            }
            if (page == Page.TRACK || page == Page.MAINLINE) page(Page.PLAN);
            pick(stock.point);
        } else if (item.target() instanceof Gate signal) {
            if (page == Page.MAINLINE && signal.entry()) {
                if (stroke == null) startAt(signal.point());
                else finishAt(signal.point());
            } else if (page.picksLocation()) pick(signal.point());
            else showGate(signal);
        } else if (item.target() instanceof SurveyDirectory.Repair fix) {
            relocate(fix.id());
            return;
        } else if (item.target() instanceof SurveyDirectory.Mark m) {
            if (m.location().pending || m.location().point == null) {
                relocate(m.location().id);
                return;
            }
            if (doc.sealed) page(Page.POINT);
            else if (m.route() == null) page(Page.CENTRE);
            else page(page == Page.PAIR ? Page.PAIR : Page.MILEAGE);
            if (m.route() != null) locate(m.route(), m.location().point);
            else point = m.location().point;
        }
        selected = item.id();
        canvas.reveal(point);
    }

    private void rebuildTree() {
        tree.clearAllScrollViewChildren();
        String query = search.getValue();
        int count = 0;
        match = null;
        for (var group : SurveyDirectory.Group.values()) {
            var entries = directory.entries(group, query);
            if (entries.isEmpty()) continue;
            for (var entry : entries) {
                if (!query.isBlank() && entry.name().equalsIgnoreCase(query.strip())) match = entry.id();
            }
            count += entries.size();
            boolean folded = collapsed.contains(group) && query.isBlank();
            long total = group == SurveyDirectory.Group.LINES
                    ? entries.stream().filter(i -> i.target() instanceof SurveyDocument.Line).count()
                    : entries.size();
            String groupName = (folded ? "+  " : "−  ") + group.label + "   " + total;
            var folder = control(groupName, false, query.isBlank() ? () -> {
                if (!collapsed.add(group)) collapsed.remove(group);
            } : null);
            folder.textStyle(s -> s.textAlignHorizontal(Horizontal.LEFT));
            row(tree, folder, 16);
            if (folded) continue;
            for (var item : entries) {
                boolean current = item.id() != null && item.id().equals(
                        view.active() == null ? selected : view.active());
                boolean enabled = !busy() || group == SurveyDirectory.Group.DRAW;
                String title = item.name() + (item.detail().isEmpty() ? "" : "    " + item.detail());
                var child = control(title, current, enabled ? () -> {
                    selectedFromTree = true;
                    try {
                        long now = net.minecraft.Util.getMillis();
                        boolean zoom = item.id().equals(inspected) && now - inspectedAt < 400;
                        inspected = item.id();
                        inspectedAt = now;
                        navigate(item);
                        if (zoom && point != null && !busy()) frameSelection();
                    } finally {
                        selectedFromTree = false;
                    }
                } : null);
                child.textStyle(s -> s.textAlignHorizontal(Horizontal.LEFT)
                        .textColor(!enabled ? 0xff928f9a : item.pending() ? GOLD : current ? MAIN : TEXT));
                if (current && enabled) selection(child);
                if (!current) child.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0x00000000)));
                child.layout(l -> l.paddingLeft(item.target() instanceof SurveyDocument.Route ? 17 : 7));
                row(tree, child, 15);
                if (current && revealRow) reveal(tree, child);
            }
        }
        if (count == 0 && !query.isBlank()) row(tree, label("没有匹配对象", MUTED), 16);
        revealRow = false;
        dirtyTree = false;
    }

    private void routeRow(UUID id, RouteService service, String from, String via, String to,
            String info, Runnable action) {
        boolean current = id.equals(view.active() == null ? focus : view.active())
                || page == Page.MAINLINE && id.equals(selected);
        var item = horizontal();
        String name = lineName(service.line()) + " · " + doc.routes.stream()
                .filter(r -> r.id.equals(id)).map(SurveyDocument.Route::title).findFirst().orElse(service.layout());
        if (service.pass() > 0) name += " #" + (service.pass() + 1);
        for (String value : List.of(name, from, via, to, info)) {
            var cell = control(value, current, action);
            if (current) selection(cell);
            if (!current) cell.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0x342f3540)));
            item.addChild(fill(cell.layout(l -> l.height(16))));
        }
        row(routeList, item, 17);
        if (current) reveal(routeList, item);
    }

    private void selectRoute(SurveyDocument.Route route) {
        openRoute(route);
        select(SurveyDirectory.Group.LINES, route.id);
        canvas.reveal(point);
    }

    private void rebuildRoutes() {
        routeList.clearAllScrollViewChildren();
        var header = horizontal();
        for (String name : List.of("线路及行别", "起端", "经由", "终端", "状态 / 长度")) {
            var cell = label(name, MUTED);
            cell.textStyle(s -> s.textAlignHorizontal(Horizontal.CENTER));
            header.addChild(fill(cell));
        }
        row(routeList, header, 14);
        var editing = new HashSet<UUID>();
        for (var draft : view.rows()) {
            if (draft.service() == null) continue;
            editing.add(draft.id());
            routeRow(draft.id(), draft.service(), draft.start(), stockName(draft.stock()), draft.end(),
                    draft.complete() ? "已接通" : "待接线", () -> {
                        page(Page.PLAN);
                        if (!draft.id().equals(view.active())) send("focus\t" + draft.id());
                    });
        }
        for (var r : doc.routes) {
            if (editing.contains(r.id)) continue;
            if (r.draft != null) {
                var draft = r.draft;
                routeRow(r.id, r.service, end(draft.start), "区间", end(draft.end),
                        draft.preview.isEmpty() ? "待接线" : "预览 " + Math.round(length(draft.preview)) + " 格",
                        busy() ? null : () -> selectRoute(r));
                continue;
            }
            String track = sheet.isStation() ? doc.stocks.stream()
                    .filter(s -> !s.pending && SurveyRails.overlaps(r.path(), s.path))
                    .map(s -> stockName(s.id)).collect(java.util.stream.Collectors.joining("、")) : "区间";
            routeRow(r.id, r.service, routeEnd(r, true), track, routeEnd(r, false),
                    r.pending() ? "待核对" : r.path().isEmpty() ? "自动推导" : Math.round(length(r.path())) + " 格", busy() ? null : () -> selectRoute(r));
        }
        if (doc.routes.isEmpty() && editing.isEmpty())
            row(routeList, label("尚未登记正线", MUTED), 17);
    }

    private void refresh() {
        var latest = StockPreviewTransport.EDITOR.get(paper);
        if (latest == null || latest.session() != opened || latest.sheet().map == null) {
            if (StockPreviewTransport.EDITOR.failed(paper)) status.setText("图纸读取失败 · Esc 返回", false);
            return;
        }
        if (latest != view) {
            load(latest);
            dirty = true;
        }
        if (noticeUntil > 0 && net.minecraft.Util.getMillis() >= noticeUntil) {
            noticeUntil = 0;
            if (stroke == null && local.isBlank() && view.warning().isEmpty()) status.setText("", false);
        }
        if (dirty || dirtyTree) rebuildTree();
        if (!dirty) return;
        dirty = false;
        tools();
        rebuildRoutes();
        title.setText(sheet.name() + (doc.stationCode.isBlank() ? "" : "  " + doc.stationCode)
                + (doc.sealed ? "   /   已封装 · 只读" : "   /   测绘工作图"), false);
        inspector.clearAllScrollViewChildren();
        if (resetInspector) inspector.verticalScroller.setValue(0f);
        resetInspector = false;
        heading.setText(inspectorTitle(), false);
        panel();
        String failure = stroke == null ? "" : stroke.failure(singleTrack, replacing);
        String message = !failure.isEmpty() ? failure : !local.isBlank() ? local : noticeUntil == 0 ? ""
                : !view.warning().isBlank() ? view.warning() : view.notice();
        if (message.isBlank()) message = doc.sealed ? "已封装 · 仅查看" : "";
        status.setText(message, false);
        status.textStyle(t -> t.textColor(failure.isEmpty() && local.isBlank() && view.warning().isBlank() ? TEXT : GOLD));
    }

    void drawMap(net.minecraft.client.gui.GuiGraphics graphics, int width, int height, int mx, int my) {
        if (canvas == null || width <= 0 || height <= 0) return;
        int inset = mapView.toolWidth(height);
        if (previewOld && oldCanvas != null) {
            oldCanvas.render(graphics, oldArea, sheet, width, 0, height, inset, mx, my, null, null);
            return;
        }
        canvas.highlight = selected;
        canvas.searchHit = match;
        canvas.markPoint = page.picksLocation() || page == Page.SERVICE || page == Page.POINT && stocks().isEmpty();
        canvas.comparing = page.measures();
        canvas.stroke = stroke;
        canvas.render(graphics, view, sheet, width, 0, height, inset, mx, my, point, focus);
    }

    void pan(double dx, double dy) {
        if (canvas == null) return;
        var target = previewOld ? oldCanvas : canvas;
        target.panX += dx;
        target.panY += dy;
    }

    void zoom(double delta, double x, double y) {
        if (canvas != null) (previewOld ? oldCanvas : canvas).zoom(delta, x, y);
    }

    void selectAt(double x, double y) {
        if (canvas == null || !view.addition().isEmpty()) return;
        clickMap(x, y);
        dirty = true;
    }

    private String inspectorTitle() {
        String heading = switch (page) {
            case PLAN -> "图纸";
            case STATION -> "车站";
            case LINES -> "线路卡";
            case TRACK -> "股道";
            case MAINLINE -> "定正线";
            case POINT -> stocks().size() == 1 ? "股道 " + stocks().getFirst().name : "轨道";
            case ROUTE -> "正线径路";
            case SIGNAL -> "信号机";
            case SERVICE -> "径路";
            case MILEAGE -> "标定里程";
            case PAIR -> "对应断面";
            case CENTRE -> "站中心";
            case AREAS -> "测绘范围";
            case REBIND -> "重新定位";
            case CHOOSE -> "选择轨道";
        };
        if (!view.addition().isEmpty()) heading = "核对测绘范围";
        else if (view.current() != null && page != Page.SERVICE && page != Page.CHOOSE)
            heading = view.current().service() == null ? "登记股道" : "绘制正线";
        return heading;
    }

    private void operation(SurveyEditorView.Row row) {
        if (row.service() == null) {
            note("股道 " + row.start() + " — " + row.end(), row.complete() ? MAIN : GOLD);
            if (!row.complete()) note("未到出站机 · 点岔后接线", GOLD);
            note("股道名称", MUTED);
            box(
                    field,
                    doc.stocks.stream()
                            .filter(t -> t.id.equals(row.stock()))
                            .findFirst()
                            .map(t -> t.name)
                            .orElse(""));
            action(
                    row.complete() ? "保存股道" : "保存为不完整股道",
                    true,
                    () -> send("name\t" + field.getValue().strip()));
        } else {
            note(lineName(line), MAIN);
            note(
                    stockName(row.stock())
                            + " · "
                            + row.service().layout()
                            + "   "
                            + Math.round(length(row.path()))
                            + " 格",
                    GOLD);
            note("起端 " + row.start() + "   终端 " + row.end(), TEXT);
        }
    }

    private void drawLine(SurveyDocument.Route existing) {
        stroke = null;
        replacing = existing == null ? null : existing.id;
        if (existing != null) {
            singleTrack = existing.service.singleTrack();
            line = existing.service.line();
            pass = existing.service.pass();
        }
        if (existing == null && sheet.endpoint(point)) startAt(point);
        focus = replacing;
        point = null;
        show(Page.MAINLINE);
    }

    private void mainline() {
        action(lineName(line), false, stroke == null ? () -> page(Page.LINES) : null);
        if (replacing == null && stroke == null)
            pair("− 经过次数", pass > 0 ? () -> pass-- : null, "第 " + (pass + 1) + " 次 ＋", () -> pass++);
        if (stroke == null) return;
        note("起端   " + sheet.endpointName(stroke.start), TEXT);
        if (stroke.target() != null || stroke.complete())
            note("终端   " + sheet.endpointName(stroke.target() == null ? stroke.tip() : stroke.target()), TEXT);
        else note(stroke.blocked() ? "未到进站机，请撤销重选" : "拖向岔后钢轨", GOLD);
        note(Math.round(length(stroke.path())) + " 格", MAIN);
    }

    boolean startCentres(double x, double y) {
        if (canvas == null || previewOld || page != Page.CENTRE || doc.sealed || busy() || !sheet.isStation())
            return false;
        var hits = canvas.hitsAt(x, y);
        if (hits.size() == 1 && canvas.near(hits.getFirst(), x, y, 1.5))
            canvas.centreLine = SurveyCentreLine.across(doc.map, hits.getFirst(), 0);
        return true;
    }

    void dragCentres(double x, double y, double toX, double toY) {
        canvas.centreLine = SurveyCentreLine.extend(doc.map, canvas.centreLine,
                canvas.plan(x, y), canvas.plan(toX, toY));
    }

    void finishCentres() {
        var line = canvas.centreLine;
        cancelCentres();
        if (line == null) return;
        send("centres" + location(line.first()) + "\t" + line.span() + "\t" + field.getValue());
    }

    void cancelCentres() {
        canvas.centreLine = null;
    }

    boolean startLine(double x, double y) {
        if (canvas == null || previewOld || page != Page.MAINLINE || doc.sealed || busy() || line == null)
            return false;
        if (stroke != null) {
            leftFork = !canvas.near(stroke.lastFork(), x, y, 5);
            return canvas.arrowAt(stroke, x, y) >= 0 || !canvas.hitsAt(x, y).isEmpty() || canvas.endpointAt(doc, x, y) != null;
        }
        var start = canvas.endpointAt(doc, x, y);
        if (start == null) return false;
        startAt(start);
        return true;
    }

    private void startAt(Point start) {
        try {
            stroke = new SurveyLinePreview(sheet, start);
            local = "";
        } catch (IllegalArgumentException bad) {
            local = bad.getMessage();
        }
        dirty = true;
    }

    void dragLine(double x, double y, double toX, double toY) {
        if (stroke == null) return;
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(toX - x, toY - y) / 2));
        for (int i = 1; i <= steps; i++) {
            double mx = x + (toX - x) * i / steps, my = y + (toY - y) * i / steps;
            if (leftFork && canvas.near(stroke.lastFork(), mx, my, 3)) {
                stroke.undo();
                leftFork = false;
                dirty = true;
                continue;
            }
            if (canvas.near(stroke.tip(), mx, my, 4)) continue;
            if (!canvas.near(stroke.lastFork(), mx, my, 6)) leftFork = true;
            var hits = canvas.hitsAt(mx, my);
            if (hits.size() == 1 && stroke.drag(hits.getFirst())) {
                leftFork = !canvas.near(stroke.lastFork(), mx, my, 6);
                local = "";
                dirty = true;
            }
        }
    }

    void endLine(double x, double y, boolean dragged) {
        if (stroke == null) return;
        int arrow = canvas.arrowAt(stroke, x, y);
        if (!dragged && arrow >= 0) {
            stroke.choose(arrow);
            local = "";
            rejectOpposingStroke();
            dirty = true;
            return;
        }
        finishAt(canvas.endpointAt(doc, x, y));
    }

    private void finishAt(Point end) {
        try {
            stroke.finish(end);
            local = "";
            rejectOpposingStroke();
        } catch (IllegalArgumentException bad) {
            local = bad.getMessage();
        }
        dirty = true;
    }

    private void rejectOpposingStroke() {
        String failure = stroke.failure(singleTrack, replacing);
        if (failure.isEmpty()) return;
        local = failure;
        while (!stroke.failure(singleTrack, replacing).isEmpty()) {
            if (stroke.undo()) continue;
            stroke = null;
            break;
        }
    }

    private void undoLine() {
        if (!stroke.undo()) stroke = null;
        local = "";
    }

    private String serviceArgs() {
        return "\t" + line + "\t" + (singleTrack ? "single" : "double") + "\t" + pass;
    }

    private void saveLine() {
        if (stroke == null || !stroke.complete()) return;
        send("mainline" + location(stroke.start) + serviceArgs() + location(stroke.tip())
                + "\t" + (replacing == null ? "" : replacing) + "\t" + stroke.choices());
    }

    // Automatic intervals have no adopted path. The server resolves the visit at the picked rail.
    private boolean intervalForm() {
        return !sheet.isStation() && (page == Page.SERVICE || page == Page.MILEAGE && visits().isEmpty());
    }

    private void service() {
        if (line == null) {
            action("登记线路卡", true, () -> page(Page.LINES));
            return;
        }
        if (sheet.isStation()) {
            action("定正线", true, () -> drawLine(null));
            return;
        }
        action(lineName(line), false, () -> page(Page.LINES));
        pair("− 经过次数", pass > 0 ? () -> pass-- : null, "第 " + (pass + 1) + " 次 ＋", () -> pass++);
        if (point == null) return;
        box(field, "");
        action("标定公里标", false, () -> send("interval" + location() + serviceArgs() + "\tMILEAGE\t" + field.getValue()));
    }

    private void mileage() {
        var routes = visits();
        if (routes.isEmpty()) {
            if (point == null) return;
            note("未命中已采用的正线", GOLD);
            return;
        }
        chosen = Math.min(chosen, routes.size() - 1);
        var r = routes.get(chosen);
        String label =
                lineName(r.service.line())
                        + " · "
                        + r.title()
                        + " · 第 "
                        + (r.service.pass() + 1)
                        + " 次";
        if (routes.size() > 1)
            action(label + " ▸", true, () -> chosen = (chosen + 1) % routes.size());
        else note(label, MAIN);
        var tracks = stocks();
        note(
                (tracks.isEmpty() ? "断面" : tracks.getFirst().name)
                        + "   "
                        + sheet.mileageText(r, point),
                TEXT);
        String cmd = "mark" + location() + "\t" + r.id + "\t";
        if (page == Page.PAIR) {
            action("取基准断面", false, () -> send(cmd + "BASE\t"));
            boolean pairable = doc.base != null && !doc.base.pending && doc.routes.stream()
                    .anyMatch(source -> source.id.equals(doc.base.visit) && !source.id.equals(r.id)
                            && source.service.line().equals(r.service.line()));
            action("对应基准断面", pairable, pairable ? () -> send(cmd + "PAIR\t") : null);
        } else {
            box(field, "");
            action("标定里程", true, () -> send(cmd + "MILEAGE\t" + field.getValue()));
        }

        var centres = doc.centresOn(r.path());
        for (var c : centres)
            if (!c.pending && c.point != null)
                action("定位站中心 " + sheet.mileageText(r, c.point), false, () -> locate(r, c.point));
        for (var m : r.mileage)
            if (!m.pending && m.point != null && centres.stream().noneMatch(c -> !c.pending
                    && c.point != null && PaperNetwork.matches(c.point, m.point)))
                action("定位 " + PaperMileage.format(m.millimetres), false, () -> locate(r, m.point));
    }

    private void locate(SurveyDocument.Route r, Point p) {
        point = p;
        chosen = Math.max(0, visits().indexOf(r));
        focus = r.id;
        line = r.service.line();
        if (r.automatic()) {
            singleTrack = r.service.singleTrack();
            pass = r.service.pass();
        }
        canvas.reveal(p);
    }

    private void nudge(double step) {
        var routes = visits();
        if (chosen >= routes.size()) return;
        var route = routes.get(chosen);
        var path = route.path();
        var at = offsets(path, point);
        if (at.size() != 1) {
            local = "此处有多次经过，请在对应轨段选点";
            return;
        }
        point = doc.map.along(path, Math.clamp(at.getFirst() + step, 0, length(path)));
        if (point != null) {
            chosen = Math.max(0, visits().indexOf(route));
            focus = route.id;
        }
    }

    private void confirmRouteRemoval(SurveyDocument.Route route) {
        long borrowed = doc.routes.stream().filter(r -> !r.id.equals(route.id))
                .flatMap(r -> r.references.stream())
                .filter(ref -> ref.source != null && route.id.equals(ref.source.visit)).count();
        note("删除后无法撤销", GOLD);
        note("公里标 " + route.mileage.size() + " · 对应断面 " + route.references.size(), GOLD);
        if (borrowed > 0) note("解除借用断面 " + borrowed + " 处", GOLD);
        if (!route.declarations.isEmpty()) note("同时删除本径路的邻站声明", GOLD);
        var accept = control("确认删除", false, () -> send("removeRoute\t" + route.id));
        accept.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0xff903d37)));
        var buttons = horizontal().addChildren(fill(control("保留", false, () -> removing = false)), fill(accept));
        row(inspector, buttons, 18);
        reveal(inspector, buttons);
    }

    private void panel() {
        var editing = view.current();
        if (editing != null && page != Page.SERVICE && page != Page.CHOOSE) {
            operation(editing);
            return;
        }
        if (!view.addition().isEmpty()) {
            var old = view.previousArea();
            if (old != null) {
                row(inspector, horizontal().addChildren(
                        fill(control("原范围", previewOld, () -> compareArea(true))),
                        fill(control("替换后", !previewOld, () -> compareArea(false)))), 18);
                var after = view.sheet();
                note("轨道   " + old.map.rails.size() + " → " + after.map.rails.size() + "    信号机   "
                        + old.map.gates.size() + " → " + after.map.gates.size(), TEXT);
                for (var stock : after.stocks) if (stock.pending) note(stock.name + " · 中断", GOLD);
                for (var r : after.routes) if (r.pending())
                    note(lineName(r.service.line()) + " · " + r.title() + " · 待核对", GOLD);
                var replace = control("替换全部范围", false, previewOld ? null : () -> send("apply"));
                if (!previewOld) replace.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0xff903d37)));
                row(inspector, horizontal().addChildren(
                        fill(control("取消", false, () -> send("cancel"))), fill(replace)), 18);
            } else {
                note("扩展后共 " + doc.map.rails.size() + " 段钢轨", TEXT);
                action("合并范围", true, () -> send("apply"));
                action("取消", false, () -> send("cancel"));
            }
            return;
        }
        if (editing != null && page != Page.PLAN)
            action(
                    "‹  返回" + (editing != null ? "绘制" : "概览"),
                    false,
                    () -> {
                        focus = null;
                        point = null;
                        page(Page.PLAN);
                    });
        switch (page) {
            case PLAN -> {
                note(sheet.name(), MAIN);
                if (sheet.isStation()) note("车站码   " + doc.stationCode, MUTED);
                note("线路卡   " + doc.lines.size() + "    正线   " + doc.routes.size(), TEXT);
                note("股道   " + doc.stocks.size() + "    信号机   " + doc.map.gates.size(), TEXT);
                note("轨道   " + doc.map.rails.size() + " 段    绝缘节   " + doc.map.insulators.size(), TEXT);
                row(inspector, new UIElement(), 6);
                if (line != null) {
                    note("当前线路", MUTED);
                    note(lineName(line), MAIN);
                    // Route details belong to the docked list. Keep the overview at drawing scope.
                }
                if (doc.sealed) note("已封装 · 在制图台制作修订稿", GOLD);
                for (var stock : doc.stocks)
                    if (stock.pending && !doc.sealed)
                        action(stock.name + " · 重新定位", false, () -> relocate(stock.id));
            }
            case TRACK -> {
                if (stocks().size() == 1) {
                    var stock = stocks().getFirst();
                    note(stock.name, GOLD);
                    note(Math.round(length(stock.path)) + " 格", TEXT);
                }
            }
            case MAINLINE -> mainline();
            case STATION -> {
                note("车站名称", MUTED);
                box(field, doc.name);
                note("车站码 · 2–8 位字母或数字", MUTED);
                box(code, doc.stationCode);
                action(
                        "保存车站资料",
                        true,
                        () -> send("station\t" + field.getValue() + "\t" + code.getValue()));
                if (!sheet.isStation()) {
                    note("保存后可定正线、标站中心", GOLD);
                    action("纯区间 · 进入区间径路", false, this::startInterval);
                }
            }
            case LINES -> {
                if (!doc.lines.isEmpty()) note("已登记线路", MAIN);
                for (var l : doc.lines)
                    action(
                            l.name(),
                            l.id().equals(line),
                            () -> {
                                selectLine(l.id());
                                select(SurveyDirectory.Group.LINES, line);
                                focus = null;
                                if (sheet.isStation()) drawLine(null);
                                else page(Page.SERVICE);
                            });
                if (!doc.sealed) {
                    if (doc.lines.isEmpty()) note("背包中的正式线路卡", MUTED);
                    var inv = Minecraft.getInstance().player.getInventory();
                    boolean any = false;
                    for (int i = 0; i < 36; i++)
                        if (LineApproval.isIssued(inv.getItem(i))) {
                            var card = LineApproval.data(inv.getItem(i));
                            int index = i;
                            boolean known =
                                    doc.lines.stream().anyMatch(l -> l.id().equals(card.id()));
                            if (!known) action("＋ 登记  " + card.name(), false, () -> send("line\t" + index));
                            any = true;
                        }
                    if (!any && doc.lines.isEmpty()) note("请携带已核准的线路卡", GOLD);
                }
            }
            case ROUTE -> {
                var route = doc.routes.stream().filter(r -> r.id.equals(focus)).findFirst().orElse(null);
                if (route == null) {
                    note("此径路已移除", GOLD);
                    return;
                }
                note(lineName(route.service.line()), MAIN);
                note(route.title() + "   第 " + (route.service.pass() + 1) + " 次", TEXT);
                note("起端   " + routeEnd(route, true), TEXT);
                for (var via : route.via())
                    if (via.stock != null) note("经由   " + stockName(via.stock), TEXT);
                note("终端   " + routeEnd(route, false), TEXT);
                if (!route.pending() && !route.path().isEmpty()) note("全长   " + Math.round(length(route.path())) + " 格", MUTED);
                if (route.pending() || point == null) note("定位失效，请重新核对径路", GOLD);
                if (!doc.sealed) {
                    if (removing) {
                        confirmRouteRemoval(route);
                        return;
                    }
                    if (point != null && !route.pending()) {
                        action("里程与站中心", false, () -> {
                            page(Page.MILEAGE);
                            locate(route, point);
                        });
                    }
                    if (sheet.isStation()) action("重画正线", false, () -> drawLine(route));
                    else if (route.draft != null) action("编辑区间径路", false, () -> page(Page.SERVICE));
                    action("删除径路…", false, () -> removing = true);
                }
            }
            case POINT -> {
                if (point == null) return;
                var tracks = stocks();
                if (!tracks.isEmpty()) note(Math.round(length(tracks.getFirst().path)) + " 格", GOLD);
                for (var r : visits())
                    note(
                            lineName(r.service.line())
                                    + " · "
                                    + r.title()
                                    + "   "
                                    + sheet.mileageText(r, point),
                            TEXT);
                if (!doc.sealed) {
                    if (tracks.size() == 1)
                        action("范围与名称", false, () -> { repeatStock = false; send("stock" + location()); });
                    if (tracks.size() == 1) {
                        if (!removing) action("移除股道…", false, () -> removing = true);
                        else {
                            String stock = tracks.getFirst().name;
                            var accept = control("移除 " + stock, false, () -> {
                                send("remove" + location());
                                page(Page.PLAN);
                            });
                            accept.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0xff903d37)));
                            row(inspector, horizontal().addChildren(
                                    fill(control("保留", false, () -> removing = false)), fill(accept)), 18);
                        }
                    }
                }
                note(
                        String.format(
                                Locale.ROOT,
                                "X %.1f   Y %.1f   Z %.1f",
                                point.xyz().x,
                                point.xyz().y,
                                point.xyz().z),
                        MUTED);
            }
            case SIGNAL -> {
                if (gate == null) return;
                note(SurveySignalNumbers.label(gate), MAIN);
                var config = gate.configuration();
                if (config != null) {
                    note((config.highPost() ? "高柱" : "矮型") + "   平面图符号", MUTED);
                    var symbol = new UIElement();
                    symbol.style(s -> s.backgroundTexture((g, mx, my, x, y, w, h, tick) ->
                            PaperSymbolRenderer.preview(g, config, (int) (x + w / 2), (int) y + 42)));
                    row(inspector, symbol, 48);
                    note("正面灯位 · 自上而下", MUTED);
                    for (int i = 0; i < config.columns().size(); i++) {
                        String prefix = config.columns().size() == 1 ? "" : "第 " + (i + 1) + " 列   ";
                        note(prefix + config.columns().get(i).codes(), TEXT);
                    }
                }
                if (gate.entry()) {
                    note(
                            gate.terminal() == null
                                    ? "未采到站间外线端子箱"
                                    : "端子 " + PaperNetwork.shortId(gate.terminal().id()),
                            TEXT);
                    if (gate.terminal() != null) {
                        note("方向 " + (gate.terminal().directionName().isBlank() ? "未填写" : gate.terminal().directionName()), MUTED);
                        if (gate.terminal().head() != null)
                            note("计轴头 " + PaperNetwork.shortId(gate.terminal().head().id()), MUTED);
                    }
                }
                if (!doc.sealed) {
                    box(field, gate.number());
                    action(
                            "保存图纸编号",
                            true,
                            () -> send("signal\t" + gate.id() + "\t" + field.getValue()));
                }
            }
            case REBIND -> {
                note(repair.title(), GOLD);
                boolean eligible = point != null && (!repair.boundary() || sheet.endpoint(point));
                action(eligible ? "采用选点" : repair.boundary() ? "选取进站机或站中心" : "选取轨道", eligible,
                        eligible ? () -> send("rebind" + location() + "\t" + repair.id()) : null);
            }
            case SERVICE -> service();
            case CENTRE -> {
                box(field, "");
                if (point != null) {
                    action("设站中心", true, () -> send("centre" + location() + "\t" + field.getValue()));
                    for (var c : doc.centres)
                        if (PaperNetwork.matches(point, c.point))
                            action("删除站中心", false, () -> send("removeCentre\t" + c.id));
                }
            }
            case MILEAGE, PAIR -> {
                if (intervalForm()) service();
                else mileage();
            }
            case AREAS -> {
                note("工作图自动采集范围内的设备", MAIN);
                note("独立测绘起点 " + (1 + doc.extensions.size()) + " 处", TEXT);
                action("重新核对现场", true, () -> send("refresh"));
                action("扩展范围 · 到现场选点", false, () -> send("range"));
                action("重选全部范围…", false, () -> send("replace"));
                note("重选后须确认，保留人工标注", GOLD);
                note("制图台加纸可封装副本", MUTED);
            }
            case CHOOSE -> {
                note("多段钢轨重叠，请选择", GOLD);
                for (var pt : choices)
                    action(
                            String.format(
                                    Locale.ROOT,
                                    "高度 %.2f · 轨段 %d",
                                    pt.xyz().y,
                                    doc.map.rails.indexOf(doc.map.rail(pt)) + 1),
                            false,
                            () -> pick(pt));
            }
        }
    }

    private void pick(Point at) {
        if (page == Page.CHOOSE) page(priorPage);
        boolean fromStock = page == Page.MAINLINE;
        point = at;
        removing = false;
        focus = null;
        var row = view.current();
        var tracks = stocks();
        if (page == Page.REBIND || page == Page.CENTRE) return;
        if (page == Page.TRACK && row == null) {
            send("stock" + location());
            return;
        }
        if (row != null) {
            page(Page.PLAN);
            point = at;
            if (row.service() != null
                    && tracks.size() == 1
                    && !tracks.getFirst().id.equals(row.stock())) {
                var other =
                        view.rows().stream()
                                .filter(v -> v.stock().equals(tracks.getFirst().id))
                                .findFirst();
                if (other.isPresent()) send("focus\t" + other.get().id());
                else page(Page.SERVICE);
            } else send("select" + location());
            return;
        }
        var routes = visits();
        if (routes.size() == 1 && !fromStock && page != Page.SERVICE) {
            focus = routes.getFirst().id;
            line = routes.getFirst().service.line();
        }
        if (page == Page.SERVICE && !sheet.isStation()) {
            inputKey = "";
            local = "";
            return;
        }
        if (tracks.size() == 1) {
            select(SurveyDirectory.Group.STOCKS, tracks.getFirst().id);
            if (!page.measures()) focus = null;
        }
        else if (focus != null) select(SurveyDirectory.Group.LINES, focus);
        else selected = null;
        if (fromStock) return;
        page(page.measures() ? page : Page.POINT);
    }

    private void clickMap(double x, double y) {
        if (!view.addition().isEmpty()) return;
        UUID symbol = canvas.gateAt(x, y);
        if (symbol != null) {
            gate =
                    doc.map.gates.stream()
                            .filter(v -> v.id().equals(symbol))
                            .findFirst()
                            .orElse(null);
            if (gate != null) {
                if (view.current() != null || page.picksLocation()
                        || page == Page.TRACK || page == Page.MAINLINE
                        || page == Page.SERVICE && !sheet.isStation()) pick(gate.point());
                else showGate(gate);
                return;
            }
        }
        if (view.current() == null && (page == Page.CENTRE || page == Page.PLAN || page == Page.POINT)) {
            var centre = canvas.centreAt(doc, x, y);
            if (centre != null) {
                pick(centre);
                return;
            }
        }
        // A printed track name is an object target. Mileage and in-progress wiring use exact coordinates.
        if (view.current() == null && !page.picksLocation()) {
            var stock = canvas.stockAt(x, y);
            if (stock != null) {
                pick(stock);
                return;
            }
        }
        choices = canvas.hitsAt(x, y);
        if (choices.isEmpty()) {
            if (busy() || page == Page.MAINLINE || page == Page.TRACK || page.picksLocation() || page == Page.SERVICE)
                return;
            page(Page.PLAN);
            point = null;
            focus = null;
            return;
        }
        if (choices.size() > 1) {
            priorPage = page;
            page(Page.CHOOSE);
        } else pick(choices.getFirst());
    }

}
