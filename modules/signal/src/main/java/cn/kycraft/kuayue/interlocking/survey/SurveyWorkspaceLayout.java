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
        STOCK,
        POINT,
        ROUTE,
        SIGNAL,
        SERVICE,
        MILEAGE,
        AREAS,
        CHOOSE, REBIND
    }

    private final UUID paper;
    private SurveyEditorView view;
    private SurveyCanvas canvas;
    private SurveyDocument doc;
    private StationSheet sheet;
    private UUID line, focus;
    private final Map<RouteService.Direction, UUID> assignments =
            new EnumMap<>(RouteService.Direction.class);
    private Point point;
    private Gate gate;
    private List<Point> choices = List.of();
    private Page page = Page.PLAN, priorPage = Page.PLAN;
    private final View palette = new View("工具");
    private final View catalog = new View("对象");
    private final View drawing = new View("站场图");
    private final View properties = new View("属性");
    private final View routes = new View("正线径路");
    private final ScrollerView tree = new ScrollerView();
    private final ScrollerView inspector = new ScrollerView();
    private final ScrollerView routeList = new ScrollerView();
    private final ScrollerView toolbox = new ScrollerView();
    private final SurveyMapView mapView = new SurveyMapView(this);
    private final UIElement layers = horizontal();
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
    private final Map<Integer, Map<RouteService.Direction, UUID>> inProgress = new HashMap<>();
    private boolean changedSelection;
    private long noticeUntil;
    private final Set<SurveyDirectory.Group> collapsed = EnumSet.noneOf(SurveyDirectory.Group.class);
    private boolean selectedFromTree, revealRow, resetInspector, dirty, dirtyTree;
    private UUID selected;
    private int pass, chosen;
    private boolean initial = true, leaving;
    private String local = "", inputKey = "";
    private final long opened;

    SurveyWorkspaceLayout(UUID paper, long session) {
        this.paper = paper;
        this.opened = session;
        rootWindow.splitStyle(s -> s.percentage(SurveyViewport.MAIN_PERCENT));
        centerWindow.getParentWindow().splitStyle(s -> s.percentage(SurveyViewport.TOOLS_PERCENT));
        bottomWindow.getParentWindow().splitStyle(s -> s.percentage(78));
        leftWindow.getLeftTop().addView(palette);
        centerWindow.getLeftTop().addView(drawing);
        var side = rightWindow.splitStyle(s -> s.percentage(41)).splitNew(YogaEdge.TOP);
        side.getFirst().setImmortal(true).getLeftTop().addView(catalog);
        side.getSecond().setImmortal(true).getLeftTop().addView(properties);
        bottomWindow.getLeftBottom().addView(routes);

        menu("视图", menu -> {
            for (var panel : List.of(palette, drawing, catalog, properties, routes))
                menu.leaf(panel.getName(), () -> activate(panel));
            if (canvas != null) menu.leaf("显示全图", () -> (previewOld ? oldCanvas : canvas).fit());
        });
        topPlaceholder.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(4).paddingLeft(4));
        topPlaceholder.addChildren(title.layout(l -> l.flex(1).height(13)));
        var leave = control("返回现场", false, this::returnToField);
        buttonContainer.addChildAt(leave.layout(l -> l.width(50).height(13).paddingAll(0)), 0);

        search.textFieldStyle(s -> s.placeholder(Component.literal("查找名称或编号")));
        search.setTextResponder(s -> {
            dirtyTree = true;
            tree.verticalScroller.setValue(0f);
        });
        var panels = List.of(palette, drawing, catalog, properties, routes);
        keepInGame(panels);
        for (var panel : panels) panel.layout(l -> l.paddingAll(3).gapAll(2));
        var clearSearch = control("×", false, () -> {
            search.setValue("", false);
            revealRow = true;
        });
        palette.addChild(fill(toolbox));
        catalog.addChildren(horizontal().addChildren(fill(search),
                clearSearch.layout(l -> l.width(16))).layout(l -> l.widthPercent(100).height(16)), fill(tree));
        properties.addChildren(heading.layout(l -> l.widthPercent(100).height(14)), fill(inspector));
        drawing.addChildren(layers.layout(l -> l.widthPercent(100).height(15).flexShrink(0)),
                fill(mapView));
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
        if (next == Page.PLAN) {
            focus = null;
            point = null;
        }
        page(next);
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

    private void tool(String name, boolean active, Runnable action) {
        row(toolbox, control(name, active, action), 21);
    }

    private void option(String name, int width, boolean active, Runnable action) {
        layers.addChild(control(name, active, action).layout(l -> l.width(width).height(15).paddingAll(0)));
    }

    private void tools() {
        toolbox.clearAllScrollViewChildren();
        layers.clearAllChildren();
        var current = view.current();
        if (busy()) {
            if (current != null) {
                tool(current.service() == null ? "股道" : "定正线", true, () -> page(Page.PLAN));
                tool("撤销", false, () -> send("undo"));
                tool("放弃", false, () -> send("cancel"));
            } else tool("测绘范围", true, () -> activate(properties));
        } else {
            tool("选择", page == Page.PLAN || page == Page.POINT || page == Page.SIGNAL || page == Page.ROUTE,
                    () -> show(Page.PLAN));
            if (!doc.sealed) {
                if (sheet.isStation()) tool("股道", page == Page.TRACK, () -> {
                    point = null;
                    focus = selected = null;
                    show(Page.TRACK);
                });
                tool(sheet.isStation() ? "定正线" : "区间径路", page == Page.STOCK || page == Page.SERVICE, () -> {
                    if (line == null) show(Page.LINES);
                    else if (sheet.isStation()) chooseStocks(pass);
                    else {
                        point = null;
                        focus = null;
                        show(Page.SERVICE);
                    }
                });
                tool("里程", page == Page.MILEAGE, () -> show(Page.MILEAGE));
                row(toolbox, new UIElement(), 8);
                tool("车站资料", page == Page.STATION, () -> show(Page.STATION));
                tool("线路卡", page == Page.LINES, () -> show(Page.LINES));
                tool("测绘范围", page == Page.AREAS, () -> show(Page.AREAS));
            }
        }
        var display = previewOld ? oldCanvas : canvas;
        option("信号机", 37, display.signals, () -> display.signals = !display.signals);
        option("绝缘节", 37, display.joints, () -> display.joints = !display.joints);
        option("里程", 32, display.mileage, () -> display.mileage = !display.mileage);
        option("全图", 32, false, display::fit);
        layers.addChild(new UIElement().layout(l -> l.flex(1)));
        if (current != null) {
            if (current.service() != null) {
                if (!current.start().equals("待选")) option("重选起端", 48, false, () -> send("start"));
                if (!current.end().equals("待选")) option("重选终端", 48, false, () -> send("end"));
                if (current.complete()) option("交换", 34, false, () -> send("reverse"));
                boolean ready = view.rows().stream().allMatch(SurveyEditorView.Row::complete);
                option("确认正线", 48, ready, ready ? () -> send("apply") : null);
            }
        } else if (page == Page.STOCK && !assignments.isEmpty()) {
            option("接线", 42, true, this::wire);
        } else if (page == Page.SERVICE && !sheet.isStation() && line != null && !busy()) {
            for (var dir : RouteService.Direction.values())
                option(dir == RouteService.Direction.BOTH ? "双向" : dir.title, 32,
                        dir == intervalDirection, () -> intervalDirection = dir);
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

    private void load(SurveyEditorView incoming) {
        var previous = view;
        view = incoming;
        doc = incoming.sheet();
        directory = new SurveyDirectory(view);
        if (incoming.previousArea() != null) {
            var before = new SurveyDocument();
            before.map = incoming.previousArea();
            oldCanvas = new SurveyCanvas(before.map, Minecraft.getInstance().font);
            oldArea = new SurveyEditorView(opened, incoming.revision(), before, List.of(),
                    null, null, "", "", List.of());
        } else {
            oldCanvas = null;
            oldArea = null;
            previewOld = false;
        }
        if (repair != null && directory.repairs.stream().noneMatch(r -> r.id().equals(repair.id())))
            page(Page.PLAN);
        if (previous == null || !Objects.equals(previous.active(), view.active())) {
            revealRow = true;
            collapsed.remove(SurveyDirectory.Group.DRAW);
            search.setValue("", false);
        }
        sheet = new StationSheet(doc);
        if (canvas == null || !canvas.mapEquals(doc.map)) {
            var before = canvas;
            canvas = new SurveyCanvas(doc.map, Minecraft.getInstance().font);
            if (before != null && previous.sheet().map.rails.equals(doc.map.rails)) {
                canvas.zoom = before.zoom;
                canvas.panX = before.panX;
                canvas.panY = before.panY;
            }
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
            line =
                    doc.selection.line != null
                            ? doc.selection.line
                            : doc.lines.isEmpty() ? null : doc.lines.getFirst().id();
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
            page(Page.PLAN);
        }
        if (previous != null
                && page == Page.STATION
                && (!Objects.equals(doc.name, previous.sheet().name)
                        || !Objects.equals(doc.stationCode, previous.sheet().stationCode)
                        || !Objects.equals(doc.station, previous.sheet().station))) page(Page.PLAN);
        if (previous != null && previous.sheet().lines.size() < doc.lines.size()) {
            line = doc.selection.line;
            page(Page.PLAN);
        }
        if (page == Page.PLAN && view.current() == null) selected = line;
        if (initial) {
            initial = false;
            point = incoming.target();
            if (point != null)
                page(
                        SurveyClient.state.tool() == SurveyToolState.Tool.MILEAGE
                                ? Page.MILEAGE
                                : Page.SERVICE);
            else if (!sheet.isStation()
                    && doc.map.gates.stream().anyMatch(Gate::entry)
                    && !doc.sealed) page(Page.STATION);
        }
        if (incoming.current() != null
                && incoming.current().service() == null
                && page != Page.STOCK) page(Page.STOCK);
        else if (incoming.current() != null && (page == Page.SERVICE || page == Page.STOCK))
            page(Page.PLAN);
        noticeUntil = net.minecraft.Util.getMillis() + 3500;
    }

    private String location() {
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

    private String end(Point p) {
        if (p == null) return "待选";
        return doc.map.gates.stream()
                .filter(g -> PaperNetwork.matches(g.point(), p))
                .map(Gate::number)
                .findFirst()
                .orElse("管界");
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

    private void openRoute(SurveyDocument.Route r) {
        line = r.service.line();
        focus = r.id;
        pass = r.service.pass();
        intervalDirection = r.service.direction();
        point = r.startPoint();
        if (r.draft != null && !doc.sealed) {
            var first = r.draft.start != null ? r.draft.start : r.draft.end;
            if (first != null && first.point != null) {
                point = first.point;
                page(Page.SERVICE);
                return;
            }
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
        point = null;
        focus = null;
        page(Page.REBIND);
        activate(properties);
    }

    private void navigate(SurveyDirectory.Entry item) {
        if (item.target() instanceof SurveyEditorView.Row row) {
            if (row.service() == null) return;
            if (!row.id().equals(view.active())) send("focus\t" + row.id());
            page(Page.PLAN);
            return;
        }
        if (item.target() instanceof SurveyDocument.Line value) {
            line = value.id();
            point = null;
            focus = null;
            pass = 0;
            page(Page.PLAN);
        } else if (item.target() instanceof SurveyDocument.Route route) {
            openRoute(route);
        } else if (item.target() instanceof SurveyDocument.Stock stock) {
            if (stock.pending || stock.point == null) {
                relocate(stock.id);
                return;
            }
            pick(stock.point);
        } else if (item.target() instanceof Gate signal) {
            if (page == Page.MILEAGE || page == Page.REBIND) pick(signal.point());
            else showGate(signal);
        } else if (item.target() instanceof SurveyDirectory.Repair fix) {
            relocate(fix.id());
            return;
        } else if (item.target() instanceof SurveyDirectory.Mark m) {
            if (m.location().pending || m.location().point == null) {
                relocate(m.location().id);
                return;
            }
            page(doc.sealed ? Page.POINT : Page.MILEAGE);
            locate(m.route(), m.location().point);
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
                        if (zoom && point != null && !busy()) {
                            if (item.target() instanceof SurveyDocument.Stock stock) canvas.frame(stock.path);
                            else if (item.target() instanceof SurveyDocument.Route route) canvas.frame(route.path());
                            else canvas.centre(point);
                        }
                    } finally {
                        selectedFromTree = false;
                    }
                } : null);
                child.textStyle(s -> s.textAlignHorizontal(Horizontal.LEFT)
                        .textColor(!enabled ? 0xff928f9a : item.pending() ? GOLD : current ? MAIN : TEXT));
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
        boolean current = id.equals(view.active() == null ? focus : view.active());
        var item = horizontal();
        String name = lineName(service.line()) + " · " + service.direction().title;
        if (service.pass() > 0) name += " #" + (service.pass() + 1);
        for (String value : List.of(name, from, via, to, info)) {
            var cell = control(value, current, action);
            if (!current) cell.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0x342f3540)));
            item.addChild(fill(cell.layout(l -> l.height(16))));
        }
        row(routeList, item, 17);
        if (current) reveal(routeList, item);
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
        boolean picking = page == Page.STOCK && changedSelection && view.current() == null;
        if (picking) {
            assignments.forEach((dir, id) -> routeRow(id, new RouteService(line, dir, pass),
                    "—", stockName(id), "—", "待绘制", () -> {
                        doc.stocks.stream().filter(t -> t.id.equals(id)).findFirst().ifPresent(t -> pick(t.point));
                        canvas.reveal(point);
                    }));
        }
        for (var r : doc.routes) {
            if (editing.contains(r.id)
                    || picking && r.service.line().equals(line) && r.service.pass() == pass) continue;
            if (r.draft != null) {
                var draft = r.draft;
                var activePoint = draft.start != null ? draft.start : draft.end;
                routeRow(r.id, r.service,
                        end(draft.start == null ? null : draft.start.point), "区间",
                        end(draft.end == null ? null : draft.end.point),
                        draft.preview.isEmpty() ? "待接线" : "预览 " + Math.round(length(draft.preview)) + " 格",
                        busy() || activePoint == null || activePoint.point == null ? null : () -> {
                            focus = r.id;
                            line = r.service.line();
                            intervalDirection = r.service.direction();
                            pass = r.service.pass();
                            point = activePoint.point;
                            page(Page.SERVICE);
                            canvas.reveal(point);
                        });
                continue;
            }
            String track = r.via().stream().filter(v -> v.stock != null).findFirst()
                    .map(v -> stockName(v.stock)).orElse("区间");
            routeRow(r.id, r.service, end(r.startPoint()), track, end(r.endPoint()),
                    r.pending() ? "待核对" : Math.round(length(r.path())) + " 格", busy() ? null : () -> {
                        openRoute(r);
                        select(SurveyDirectory.Group.LINES, r.id);
                        canvas.reveal(point);
                    });
        }
        if (doc.routes.isEmpty() && editing.isEmpty() && !picking)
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
            if (local.isBlank() && view.warning().isEmpty()) status.setText("", false);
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
        pointTools();
        String message = !local.isBlank() ? local : noticeUntil == 0 ? ""
                : !view.warning().isBlank() ? view.warning() : view.notice();
        if (message.isBlank()) message = doc.sealed ? "已封装 · 仅查看" : "";
        status.setText(message, false);
        status.textStyle(t -> t.textColor(local.isBlank() && view.warning().isBlank() ? TEXT : GOLD));
    }

    void drawMap(net.minecraft.client.gui.GuiGraphics graphics, int width, int height, int mx, int my) {
        if (canvas == null || width <= 0 || height <= 0) return;
        if (previewOld && oldCanvas != null) {
            oldCanvas.render(graphics, oldArea, sheet, width, 0, height, mx, my, null, null);
            return;
        }
        canvas.highlight = match != null ? match : selected;
        canvas.comparing = page == Page.MILEAGE;
        canvas.candidates = page == Page.STOCK && changedSelection && view.current() == null ? assignments : null;
        canvas.candidateLine = line;
        canvas.candidatePass = pass;
        canvas.render(graphics, view, sheet, width, 0, height, mx, my, point, focus);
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
            case STOCK -> "正线与股道";
            case POINT -> "轨道";
            case ROUTE -> "正线径路";
            case SIGNAL -> "信号机";
            case SERVICE -> "径路";
            case MILEAGE -> "里程与站中心";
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
                            + row.service().direction().title
                            + "   "
                            + Math.round(length(row.path()))
                            + " 格",
                    GOLD);
            note("起端 " + row.start() + "   终端 " + row.end(), TEXT);
        }
    }

    private void begin(RouteService.Direction dir, int visit) {
        send("row" + location() + "\t" + line + "\t" + dir.token + "\t" + visit);
    }

    private void chooseStocks(int visit) {
        if (page == Page.STOCK && changedSelection) inProgress.put(pass, Map.copyOf(assignments));
        else if (page != Page.STOCK) inProgress.clear();
        changedSelection = inProgress.containsKey(visit);
        point = null;
        pass = visit;
        assignments.clear();
        for (var r : doc.routes) {
            if (!Objects.equals(line, r.service.line()) || pass != r.service.pass()) continue;
            r.via().stream()
                    .filter(
                            v ->
                                    v.stock != null
                                            && doc.stocks.stream()
                                                    .anyMatch(
                                                            t ->
                                                                    !t.pending
                                                                            && t.id.equals(
                                                                                    v.stock)))
                    .findFirst()
                    .ifPresent(v -> assignments.put(r.service.direction(), v.stock));
        }
        if (changedSelection) {
            assignments.clear();
            assignments.putAll(inProgress.get(visit));
        }
        focus = null;
        selected = line;
        page(Page.STOCK);
    }

    private void stockList() {
        if (line == null) {
            action("登记线路卡", true, () -> page(Page.LINES));
            return;
        }
        action(lineName(line) + " · 选择线路", false, () -> page(Page.LINES));
        pair(
                "上一次经过",
                pass > 0 ? () -> chooseStocks(pass - 1) : null,
                "第 " + (pass + 1) + " 次 ＋",
                () -> chooseStocks(pass + 1));
        for (var dir : RouteService.Direction.values()) {
            var id = assignments.get(dir);
            if (id == null) continue;
            var stock = doc.stocks.stream().filter(t -> t.id.equals(id)).findFirst().orElse(null);
            if (stock != null) action(dir.title + "   " + stock.name, false, () -> {
                pick(stock.point);
                canvas.reveal(point);
            });
        }

    }

    private void wire() {
        if (assignments.isEmpty()) return;
        var cmd = new StringBuilder("batch\t").append(line).append('\t').append(pass);
        assignments.forEach((dir, id) -> cmd.append('\t').append(dir.token).append('\t').append(id));
        send(cmd.toString());
    }

    private void assign(SurveyDocument.Stock stock, RouteService.Direction dir) {
        boolean choosing = page == Page.STOCK && changedSelection;
        if (page != Page.STOCK) chooseStocks(pass);
        if (choosing && stock.id.equals(assignments.get(dir))) assignments.remove(dir);
        else {
            assignments.values().removeIf(stock.id::equals);
            assignments.put(dir, stock.id);
        }
        changedSelection = true;
        point = stock.point;
        select(SurveyDirectory.Group.STOCKS, stock.id);
    }

    // Bind the temporary tool strip to a physical pick, never to a row number.
    private void pointTools() {
        mapView.clearTools();
        if (doc.sealed || busy() || point == null || removing) return;
        if (page == Page.REBIND && repair != null) {
            if (!repair.boundary() || doc.map.boundaryAt(point))
                mapView.tool(control("采用选点", true, () -> send("rebind" + location() + "\t" + repair.id())), 52);
            return;
        }
        if (page == Page.MILEAGE && !visits().isEmpty()) {
            mapView.tool(control("− 0.5", false, () -> nudge(-.5)), 34);
            mapView.tool(control("+ 0.5", false, () -> nudge(.5)), 34);
            return;
        }
        if (page != Page.POINT && page != Page.STOCK && page != Page.SERVICE) return;
        if (!sheet.isStation()) {
            if (line != null && doc.map.boundaryAt(point)) {
                mapView.tool(control("起端", false, () -> intervalEndpoint("START")), 38);
                mapView.tool(control("终端", false, () -> intervalEndpoint("END")), 38);
            }
            return;
        }
        if (page == Page.SERVICE) return;
        var tracks = stocks();
        if (tracks.isEmpty()) {
            mapView.tool(control("登记股道", true, () -> send("stock" + location())), 56);
        } else if (tracks.size() == 1 && line != null) {
            var stock = tracks.getFirst();
            for (var dir : RouteService.Direction.values()) {
                boolean active = page == Page.STOCK ? stock.id.equals(assignments.get(dir))
                        : doc.routes.stream().anyMatch(r -> r.service.line().equals(line)
                                && r.service.direction() == dir && r.service.pass() == pass
                                && r.via().stream().anyMatch(v -> stock.id.equals(v.stock)));
                mapView.tool(control(dir == RouteService.Direction.BOTH ? "双向" : dir.title,
                        active, () -> assign(stock, dir)), 32);
            }
            if (page == Page.STOCK && !assignments.isEmpty())
                mapView.tool(control("接线", true, this::wire), 32);
        }
    }

    void placeTools() {
        if (point != null && canvas != null) mapView.place(canvas.x(point.xyz()), canvas.y(point.xyz()));
    }

    private void intervalEndpoint(String endpoint) {
        page(Page.SERVICE);
        send(intervalCommand() + endpoint + "\t");
    }

    private String intervalCommand() {
        return "interval" + location() + "\t" + line + "\t" + intervalDirection.token + "\t" + pass + "\t";
    }

    private void service() {
        var tracks = stocks();
        if (!tracks.isEmpty()) note("经过 " + tracks.getFirst().name, MAIN);
        if (line == null) {
            action("登记线路卡", true, () -> page(Page.LINES));
            return;
        }
        action(lineName(line), true, view.current() == null ? () -> page(Page.LINES) : null);
        pair("− 经过次数", pass > 0 ? () -> pass-- : null, "第 " + (pass + 1) + " 次 ＋", () -> pass++);
        if (tracks.size() == 1) {
            for (var dir : RouteService.Direction.values()) {
                var route =
                        doc.routes.stream()
                                .filter(r -> r.service.equals(new RouteService(line, dir, pass)))
                                .findFirst();
                boolean same =
                        route.isPresent()
                                && route.get().via().stream()
                                        .anyMatch(v -> tracks.getFirst().id.equals(v.stock));
                boolean taken = route.isPresent() && !route.get().path().isEmpty() && !same;
                action(
                        dir.label + (same ? " · 编辑已有径路" : taken ? " · 改经此股道" : " · 选择接线"),
                        same,
                        () -> begin(dir, pass));
            }
            note("新径路先点起端站口或岔后钢轨", MUTED);
        } else if (!sheet.isStation()) interval();
        else note("请先登记一条股道", GOLD);
    }

    private RouteService.Direction intervalDirection = RouteService.Direction.BOTH;

    private void interval() {
        if (point == null) return;
        String cmd = intervalCommand();
        var service = new RouteService(line, intervalDirection, pass);
        var route = doc.routes.stream().filter(r -> r.service.equals(service)).findFirst().orElse(null);
        var draft = route == null ? null : route.draft;
        boolean endpoint = doc.map.boundaryAt(point);
        pair("设为起端", endpoint ? () -> send(cmd + "START\t") : null,
                "设为终端", endpoint ? () -> send(cmd + "END\t") : null);
        pair("必经点", () -> send(cmd + "VIA\t"), "折返点", () -> send(cmd + "TURNBACK\t"));
        pair("采用径路", draft == null || draft.preview.isEmpty() ? null : () -> send(cmd + "adopt\t"),
                "撤销预览", draft == null ? null : () -> send(cmd + "reset\t"));
        pair("移除经由", () -> send(cmd + "removeVia\t"), "恢复自动推导", () -> send(cmd + "automatic\t"));
        box(field, "");
        action("标定公里标", false, () -> send(cmd + "MILEAGE\t" + field.getValue()));
    }

    private void mileage() {
        var routes = visits();
        if (routes.isEmpty()) {
            if (point == null) return;
            note("未命中已采用的正线", GOLD);
            if (!sheet.isStation()) action("区间里程与径路", true, () -> page(Page.SERVICE));
            return;
        }
        chosen = Math.min(chosen, routes.size() - 1);
        var r = routes.get(chosen);
        String label =
                lineName(r.service.line())
                        + " · "
                        + r.service.direction().title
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
        box(field, "");
        pair(
                "标定里程",
                () -> send(cmd + "MILEAGE\t" + field.getValue()),
                "设站中心",
                () -> send(cmd + "CENTRE\t"));
        action("取基准断面", false, () -> send(cmd + "BASE\t"));
        boolean pairable = doc.base != null && !doc.base.pending && doc.routes.stream()
                .anyMatch(source -> source.id.equals(doc.base.visit) && !source.id.equals(r.id)
                        && source.service.line().equals(r.service.line()));
        action("对应基准断面", pairable, pairable ? () -> send(cmd + "PAIR\t") : null);
        note("沿径路微调 · 每次 0.5 格", MUTED);
        pair("− 0.5", () -> nudge(-.5), "+ 0.5", () -> nudge(.5));
        for (var c : r.centres)
            if (!c.pending && c.point != null)
                action("定位站中心 " + sheet.mileageText(r, c.point), false, () -> locate(r, c.point));
        for (var m : r.mileage)
            if (!m.pending && m.point != null)
                action("定位 " + PaperMileage.format(m.millimetres), false, () -> locate(r, m.point));
    }

    private void locate(SurveyDocument.Route r, Point p) {
        point = p;
        chosen = Math.max(0, visits().indexOf(r));
        focus = r.id;
        line = r.service.line();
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
                        fill(control("原范围", previewOld, () -> previewOld = true)),
                        fill(control("替换后", !previewOld, () -> previewOld = false))), 18);
                note("轨道   " + old.rails.size() + " → " + doc.map.rails.size() + "    信号机   "
                        + old.gates.size() + " → " + doc.map.gates.size(), TEXT);
                for (var stock : doc.stocks) if (stock.pending) note(stock.name + " · 中断", GOLD);
                for (var r : doc.routes) if (r.pending())
                    note(lineName(r.service.line()) + " · " + r.service.direction().title + " · 待核对", GOLD);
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
                note(doc.stationCode.isBlank() ? "未登记车站码" : "车站码   " + doc.stationCode, MUTED);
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
            case TRACK -> note("选择股道上的钢轨", MUTED);
            case STOCK -> stockList();
            case STATION -> {
                note("车站名称", MUTED);
                box(field, doc.name);
                note("车站码 · 2–8 位字母或数字", MUTED);
                box(code, doc.stationCode);
                action(
                        "保存车站资料",
                        true,
                        () -> send("station\t" + field.getValue() + "\t" + code.getValue()));
                note("纯区间无需登记车站", MUTED);
            }
            case LINES -> {
                note("已登记线路", MAIN);
                for (var l : doc.lines)
                    action(
                            l.name(),
                            l.id().equals(line),
                            () -> {
                                line = l.id();
                                select(SurveyDirectory.Group.LINES, line);
                                pass = 0;
                                focus = null;
                                page(point == null ? Page.PLAN : Page.SERVICE);
                            });
                if (!doc.sealed) {
                    note("背包中的正式线路卡", MUTED);
                    var inv = Minecraft.getInstance().player.getInventory();
                    boolean any = false;
                    for (int i = 0; i < 36; i++)
                        if (LineApproval.isIssued(inv.getItem(i))) {
                            var card = LineApproval.data(inv.getItem(i));
                            int index = i;
                            boolean known =
                                    doc.lines.stream().anyMatch(l -> l.id().equals(card.id()));
                            action(
                                    (known ? "已登记  " : "＋ 登记  ") + card.name(),
                                    false,
                                    known ? null : () -> send("line\t" + index));
                            any = true;
                        }
                    if (!any) note("请携带已核准的线路卡", GOLD);
                }
            }
            case ROUTE -> {
                var route = doc.routes.stream().filter(r -> r.id.equals(focus)).findFirst().orElse(null);
                if (route == null) {
                    note("此径路已移除", GOLD);
                    return;
                }
                note(lineName(route.service.line()), MAIN);
                note(route.service.direction().title + "   第 " + (route.service.pass() + 1) + " 次", TEXT);
                note("起端   " + end(route.startPoint()), TEXT);
                for (var via : route.via())
                    if (via.stock != null) note("经由   " + stockName(via.stock), TEXT);
                note("终端   " + end(route.endPoint()), TEXT);
                note("全长   " + Math.round(length(route.path())) + " 格", MUTED);
                if (route.pending() || point == null) note("定位失效，请重新核对径路", GOLD);
                if (!doc.sealed) {
                    if (point != null && !route.pending()) {
                        action("编辑径路", true, () -> page(Page.SERVICE));
                        action("里程与站中心", false, () -> {
                            page(Page.MILEAGE);
                            locate(route, point);
                        });
                    }
                    if (sheet.isStation()) action("重选正线股道", false, () -> chooseStocks(route.service.pass()));
                }
            }
            case POINT -> {
                if (point == null) return;
                var tracks = stocks();
                note(tracks.isEmpty() ? "轨道选点" : tracks.getFirst().name, MAIN);
                for (var r : visits())
                    note(
                            lineName(r.service.line())
                                    + " · "
                                    + r.service.direction().title
                                    + "   "
                                    + sheet.mileageText(r, point),
                            TEXT);
                if (!doc.sealed) {
                    if (tracks.size() == 1)
                        action("范围与名称", false, () -> send("stock" + location()));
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
                    if (!sheet.isStation() && gate.boundary())
                        action("设置区间端点", false, () -> page(Page.SERVICE));
                }
            }
            case REBIND -> {
                note(repair.title(), GOLD);
                boolean eligible = point != null && (!repair.boundary() || doc.map.boundaryAt(point));
                action(eligible ? "采用选点" : repair.boundary() ? "选取站口或管界" : "选取轨道", eligible,
                        eligible ? () -> send("rebind" + location() + "\t" + repair.id()) : null);
            }
            case SERVICE -> service();
            case MILEAGE -> mileage();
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
        boolean fromStock = page == Page.STOCK;
        boolean keepMileage = page == Page.MILEAGE;
        point = at;
        removing = false;
        focus = null;
        var row = view.current();
        var tracks = stocks();
        if (page == Page.REBIND) return;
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
            if (!keepMileage) focus = null;
        }
        else if (focus != null) select(SurveyDirectory.Group.LINES, focus);
        else selected = null;
        if (fromStock) return;
        page(keepMileage ? Page.MILEAGE : Page.POINT);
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
                if (view.current() != null || page == Page.MILEAGE || page == Page.REBIND
                        || page == Page.TRACK || page == Page.STOCK
                        || page == Page.SERVICE && !sheet.isStation()) pick(gate.point());
                else showGate(gate);
                return;
            }
        }
        // A printed track name is an object target. Mileage and in-progress wiring use exact coordinates.
        if (view.current() == null && page != Page.MILEAGE) {
            var stock = canvas.stockAt(x, y);
            if (stock != null) {
                pick(stock);
                return;
            }
        }
        choices = canvas.hitsAt(x, y);
        if (choices.isEmpty()) {
            if (busy() || page == Page.STOCK || page == Page.TRACK || page == Page.MILEAGE
                    || page == Page.REBIND || page == Page.SERVICE) return;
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
