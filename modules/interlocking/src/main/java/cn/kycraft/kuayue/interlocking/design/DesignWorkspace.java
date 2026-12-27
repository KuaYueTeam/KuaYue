package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import com.lowdragmc.lowdraglib2.editor.ui.Editor;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.ViewContainer;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import org.appliedenergistics.yoga.YogaEdge;
import com.lowdragmc.lowdraglib2.editor.ui.menu.MenuTab;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;

import net.minecraft.network.chat.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** One server-backed design per window. LDLib owns docking, tabs, menus and window controls. */
final class DesignWorkspace extends Editor {
    private final DesignLayout design;
    final DesignModes modes;
    final View palette = new View("工具");
    final View inventory = new View("对象");
    private final UIElement start = new UIElement();
    private boolean showLibrary;
    private ViewContainer documentArea;
    private final DesignTools tools;
    final View panel = new View("6502 控制台");
    final View station = new View("站场图");
    final View details = new View("属性");
    final View resources = new View("组合模板库"), nodes = new View("节点列表");

    final class Document {
        final Map<InterlockingProject.Page, Drawing> drawings = new LinkedHashMap<>();
        final Map<InterlockingProject.Page, Sheet> sheets = new LinkedHashMap<>();
        final View view;
        final TemplateMap map;
        String source;
        InterlockingProject project;
        final DesignEditSession session = new DesignEditSession();
        String selected = "";
        String removedSelection = "";
        final DesignTrial trial = new DesignTrial();
        final java.util.Deque<TrialPanel.Event> trialLog = new java.util.ArrayDeque<>();

        Document() {
            view = station;
            map = null;
            source = "";
        }

        Document(InterlockingProject p, String source) {
            this.source = source;
            trial.reset(p);
            project = p;
            session.open(p, false);
            selected = CombinationTemplate.SELF;
            view =
                    new View("模板") {
                        @Override
                        protected void onClose() {
                            Runnable close = Document.this::remove;
                            if (isModified()) design.confirm("放弃「" + data().edits.draft.name
                                    + "」未保存的修改？", "放弃修改", close);
                            else close.run();
                        }
                    };
            view.setCanRemove(true);
            view.setDynamicName(
                    () ->
                            Component.literal(
                                    data().edits.draft.id
                                            + " · "
                                            + Document.this.source
                                            + (isModified() ? " *" : "")));
            map = new TemplateMap(design);
            view.addChild(map);
            station.getViewContainer().addView(view);
        }

        void remove() {
            if (current == this) openDocument(home);
            documents.remove(this);
            for (var d : List.copyOf(drawings.values())) d.removeSelf();
            for (var sheet : List.copyOf(sheets.values())) sheet.removeSelf();
            view.removeSelf();
        }

        InterlockingProject data() {
            return current == this ? design.project : session.project() != null ? session.project() : project;
        }

        boolean hasDrawing(InterlockingProject.Page key) {
            var p = data();
            if (p == null) return false;
            if (key.member().isEmpty()) return p.edits.buses.containsKey(key.owner());
            var board = p.bus.board(key.owner());
            return board != null && board.circuits.containsKey(key.member());
        }

        void refreshTabs(boolean close) {
            for (var d : List.copyOf(drawings.values()))
                if (close || !hasDrawing(d.key)) {
                    drawings.remove(d.key);
                    d.removeSelf();
                    if (drawing == d) activateDrawing(null);
                }
            for (var t : List.copyOf(sheets.values())) {
                if (close || data().definition(t.page) == null) {
                    sheets.remove(t.page);
                    t.removeSelf();
                } else t.stale = true;
            }
            if (current != this) return;
            if (close || design.page != null && !sheets.containsKey(design.page)) open(null);
            else activateSelected();
        }

        boolean isModified() {
            return session.modified();
        }
    }

    final Document home = new Document();
    Document current = home;
    final java.util.List<Document> documents = new java.util.ArrayList<>(List.of(home));
    Map<InterlockingProject.Page, Sheet> tabs = home.sheets;

    Drawing drawing;

    final class Drawing extends View {
        final Document doc = current;
        final InterlockingProject.Page key;
        final CircuitCanvas circuit;
        final StationMap map;

        Drawing(InterlockingProject.Page k) {
            super("接线");
            key = k;
            setCanRemove(true);
            setDynamicName(
                    () ->
                            Component.literal(
                                    doc.data() == null
                                            ? "已移除"
                                            : doc.data().name(k.owner())
                                                    + " · "
                                                    + (k.member().isEmpty() ? "总线" : k.member())));
            map = k.member().isEmpty() ? new StationMap(design, k.owner()) : null;
            circuit = map == null ? new CircuitCanvas(design, k.owner(), k.member()) : null;
            addChild(map == null ? circuit : map);
        }

        @Override
        protected void onClose() {
            doc.drawings.remove(key);
            removeSelf();
            if (drawing == this) activateDrawing(null);
            activateSelected();
        }
    }

    void drawing(String owner, String name) {
        var k = new InterlockingProject.Page(owner, name);
        var tab =
                current.drawings.computeIfAbsent(
                        k,
                        v -> {
                            var d = new Drawing(v);
                            current.view.getViewContainer().addView(d);
                            return d;
                        });
        focus(tab);
        activateDrawing(tab);
        if (name.isEmpty()) design.select(owner);
    }

    void activateDrawing(Drawing d) {
        if (drawing == d) return;
        modes.leavingView();
        drawing = d;
        design.dirtyInspector = true;
        if (d == null) return;
        design.activate(null);
        design.select(d.key.owner());
        if (d.circuit != null) d.circuit.palette();
        else showTools(null);
        design.status(d.circuit == null ? "拖入组合至站场设备或轨道 · 点击组合编辑接点" : "从端子拖线 · 数字输出接线供电 · 右键编辑接点");
    }

    // Project templates are owned by the project they were opened from. A dirty one remains
    // independently editable, but can no longer silently publish into a different project.
    void releaseProjectTemplates() {
        for (var d : List.copyOf(documents)) {
            if (!TemplatePanel.PROJECT.equals(d.source)) continue;
            if (d.isModified()) d.source = TemplatePanel.DETACHED;
            else d.remove();
        }
        design.library.clearPreview();
    }

    void openDocument(Document d) {
        if (design.afterStep(() -> openDocument(d))) return;
        activateDrawing(null);
        focus(d.view);
        switchTo(d);
        design.activate(null);
        showTools(null);
    }

    void switchTo(Document next) {
        if (next == current) return;
        modes.leavingView();
        design.activate(null);
        current.project = design.project;
        current.selected = design.selected;

        current = next;
        tabs = next.sheets;
        design.project = next.session.project() != null ? next.session.project() : next.project;
        design.selected = next.selected;

        design.library.follow(next);
        design.status("");
        design.trial = next.trial;
        if (design.testing) design.trial.prepareAxles();
        design.resetContext();
        if (next == home && design.library.pendingChoices) {
            design.library.pendingChoices = false;
            design.wiring.choices();
        }
    }

    void showTools(DesignGraphView flow) {
        nodes.clearAllChildren();
        if (flow != null) nodes.addChild(flow.palette);
        var target =
                flow == null
                                || design.readOnly()
                                || !design.project.combinations.canEdit(design.page)
                        ? resources
                        : nodes;
        if (target.getViewContainer() != null) target.getViewContainer().selectView(target);
    }

    final class Sheet extends View {
        final Document document = current;
        final InterlockingProject.Page page;
        final DesignGraphView flow = new DesignGraphView(design);
        int selection;
        boolean stale = true;

        Sheet(InterlockingProject.Page key) {
            super("成员图");
            page = key;
            setCanRemove(true);
            setDynamicName(
                    () -> {
                        var p = document.data();
                        if (p == null || p.definition(page) == null)
                            return Component.literal("已移除");
                        return Component.literal(
                                p.name(page.owner()) + " · " + p.definition(page).name());
                    });
            addChild(flow);
        }

        @Override
        protected void onClose() {
            if (design.flow == flow) flow.sync();
            document.sheets.remove(page);
            removeSelf();
            activateSelected();
        }
    }

    DesignWorkspace(DesignLayout design) {
        this.design = design;
        design.trial = home.trial;
        bottomWindow.getParentWindow().splitStyle(s -> s.percentage(73));
        bottomWindow.getLeftBottom().addViews(resources, nodes).selectView(resources);
        rootWindow.splitStyle(s -> s.percentage(74));
        centerWindow.getParentWindow().splitStyle(s -> s.percentage(16));
        leftWindow.getLeftTop().addView(palette);
        tools = new DesignTools(design);
        tools.install(palette);
        var right = rightWindow.splitStyle(s -> s.percentage(37)).splitNew(YogaEdge.TOP);
        right.getFirst().setImmortal(true).getLeftTop().addView(inventory);
        right.getSecond().setImmortal(true).getLeftTop().addView(details);
        centerWindow.getLeftTop().addViews(station, panel).selectView(station);
        documentArea = station.getViewContainer();
        mainView.addEventListener(UIEvents.MOUSE_DOWN, e -> {
            if (e.target == null) return;
            var pane = e.target.getFirstAncestorOfType(ViewContainer.class);
            if (pane != null && isDocumentArea(pane)) documentArea = pane;
        }, true);
        start.layout(l -> l.flex(1).widthPercent(100).gapAll(4)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
        start.style(s -> s.backgroundTexture(new ColorRectTexture(0xff101b24)));
        start.addChildren(new UIElement().layout(l -> l.flex(1)),
                entry("从扫描件新建…", design.disk::importAtlas),
                entry("打开工程…", design.disk::browse),
                new UIElement().layout(l -> l.height(5)),
                entry("组合模板库", this::browseTemplates),
                new UIElement().layout(l -> l.flex(1)));
        mainView.addChild(start);
        design.panel.install(panel);
        menu(
                "工程",
                m -> {
                    if (current != home) {
                        if (!design.readOnly() && !TemplatePanel.DETACHED.equals(current.source)) m.leaf(design.library.saveLabel(), () -> design.library.save(false));
                        m.leaf("另存本机副本…", () -> design.library.save(true));
                        m.leaf("返回站场", () -> openDocument(home));
                        return;
                    }
                    m.leaf("从扫描件新建…", design.disk::importAtlas);
                    m.leaf("打开工程", design.disk::browse);
                    if (design.project == null) m.leaf("导出 CBI 操表画面…", design.disk::exportCbiScreen);
                    if (design.project != null) {
                        m.leaf("保存", () -> design.disk.save(false));
                        m.leaf("另存为", () -> design.disk.save(true));
                        m.crossLine();
                        m.leaf("导出 CBI 操表画面…", design.disk::exportCbiScreen);
                        m.leaf("导出 CBI 联锁计划…", design.disk::exportCbiPlan);
                        m.leaf("打印 64D 闭塞柜室内图纸", design.disk::printBlockCabinet);
                        m.leaf("编译并出图", design.disk::printStation);
                        m.crossLine();
                        m.leaf("对比扫描件与底图…", design.disk::update);
                        if (!design.testing && !design.desk.preview()) {
                            m.leaf("自动绘制 6502 控制台", design.panel::generate);
                            m.leaf("生成 6502 组合图", design.panel::assemble);
                        }
                        m.leaf("检查工程", design::check);
                    }
                });
        menu(
                "编辑",
                m -> {
                    if (design.project == null) {
                        m.leaf("打开工程", design.disk::browse);
                        return;
                    }
                    if (design.readOnly()) {
                        m.leaf("另存本机副本…", () -> design.library.save(true));
                        return;
                    }
                    m.leaf("撤销", design::undo);
                    m.leaf("重做", design::redo);
                    if (current != home) {
                        m.leaf("添加角色", () -> design.library.role(null, 0, 0));
                        if (!design.selected.equals(CombinationTemplate.SELF)) {
                            if (design.page != null
                                    && design.project.combinations.canEdit(design.page))
                                m.leaf("恢复此页默认图", design::restore);
                            return;
                        }
                        m.leaf("新建 Input", () -> design.browser.input(null));
                        m.leaf("新建 Attribute", () -> design.createMember(false));
                        m.leaf("新建 State", () -> design.createMember(true));
                        if (design.page != null) m.leaf("恢复此页默认图", design::restore);
                        return;
                    }
                    m.leaf("重命名", design::rename);
                    m.branch(
                            "新建",
                            a -> {
                                a.leaf("总线", design.wiring::create);
                                a.leaf("进路组", () -> design.create(Kind.ROUTES));
                                a.leaf("信号区段", () -> design.create(Kind.SIGNAL_SECTION));
                                a.leaf("轨道组", () -> design.create(Kind.TRACKS));
                                a.leaf("按钮", () -> design.create(Kind.BUTTON));
                                a.leaf("组合", () -> design.create(Kind.COMBINATION));
                                a.leaf("分组", design::newFolder);
                                a.leaf("Attribute", () -> design.createMember(false));
                                a.leaf("State", () -> design.createMember(true));
                            });
                    m.leaf("查看引用", design::references);
                    if (design.project.plan.of(Kind.ROUTE).contains(design.selected))
                        m.leaf("删除进路…", design::deleteRoute);
                    if (drawing != null && drawing.circuit != null && drawing.circuit.removable())
                        m.leaf("移除 " + drawing.key.member() + "…", drawing.circuit::removeDrawing);
                    if (design.project.edits.groups.containsKey(design.selected))
                        m.leaf("移除所选对象", design::removeGroup);
                    if (design.page != null) m.leaf("恢复此页默认图", design::restore);
                });
        menu(
                "视图",
                m -> {
                    m.leaf("站场图", () -> openDocument(home));
                    m.leaf("组合模板库", this::browseTemplates);
                    m.leaf("图形居中", design::fit);
                    if (design.project != null) {
                        m.leaf("聚焦选中", design::frame);
                        m.leaf(design.testing ? "退出试算" : "试算", design::toggleTest);
                    }
                });
        menu(
                "组合",
                m -> {
                    m.leaf("新建组合模板", design.library::create);
                    if (design.project != null) design.wiring.menu(m);
                    if (current != home) {
                        m.leaf("添加角色", () -> design.library.role(null, 0, 0));
                        if (!design.readOnly()) m.leaf(design.library.saveLabel(), () -> design.library.save(false));
                    }
                    m.leaf("刷新模板库", design.library::reload);
                });
        modes = new DesignModes(design, this);
        rootWindow.setDisplay(false);
        modes.showTabs(false);
        addChild(
                design.info
                        .layout(l -> l.height(15).paddingLeft(5).paddingTop(3))
                        .style(
                                s ->
                                        s.backgroundTexture(
                                                com.lowdragmc.lowdraglib2.gui.ui.styletemplate
                                                        .Sprites.RECT_SOLID)));
    }

    private Button entry(String title, Runnable action) {
        var b = DesignTools.control(title, false, () -> design.attempt(action));
        b.layout(l -> l.width(150).height(23));
        return b;
    }

    void browseTemplates() {
        showLibrary = true;
        modes.revealShelf();
        var container = resources.getViewContainer();
        if (container != null) container.selectView(resources);
    }

    void showNodes() {
        var container = nodes.getViewContainer();
        if (container != null) container.selectView(nodes);
    }

    private boolean isDocumentArea(ViewContainer pane) {
        if (pane.hasView(panel)) return true;
        for (var doc : documents)
            if (pane.hasView(doc.view)
                    || doc.drawings.values().stream().anyMatch(pane::hasView)
                    || doc.sheets.values().stream().anyMatch(pane::hasView)) return true;
        return false;
    }

    void focus(View view) {
        documentArea = view.getViewContainer();
        documentArea.selectView(view);
    }

    private UIElement visibleTab;
    private float tabWidth;

    private void revealTab() {
        if (documentArea == null) return;
        var tabs = documentArea.tabView;
        var tab = tabs.getSelectedTab();
        var scroller = tabs.tabScroller;
        float width = scroller.viewPort.getContentWidth();
        if (tab == null || tab.getSizeWidth() <= 0 || width <= 0) return;
        if (visibleTab == tab && tabWidth == width) return;
        visibleTab = tab;
        tabWidth = width;
        float max = scroller.getContainerWidth() - width;
        if (max <= 0) return;
        float start = tab.getPositionX() - scroller.viewContainer.getPositionX();
        float left = scroller.horizontalScroller.getValue() * max;
        float right = start + tab.getSizeWidth();
        if (start < left || right > left + width)
            scroller.horizontalScroller.setValue(Math.clamp((start < left ? start : right - width) / max, 0f, 1f));
    }

    void refreshWorkspace() {
        revealTab();
        boolean homeScreen = design.project == null && !showLibrary;
        if (design.project != null) showLibrary = false;
        if (start.isDisplayed() != homeScreen) {
            rootWindow.setDisplay(!homeScreen);
            start.setDisplay(homeScreen);
        }
        modes.showTabs(design.project != null);
        if (!homeScreen) {
            tools.refresh();
            modes.layoutTools();
        }
    }

    private void menu(String name, Consumer<TreeBuilder.Menu> body) {
        menuContainer.addChild(
                new MenuTab(this) {
                    @Override
                    protected Component getComponent() {
                        return Component.literal(name);
                    }

                    @Override
                    protected TreeBuilder.Menu createDefaultMenu() {
                        var menu = TreeBuilder.Menu.start();
                        body.accept(menu);
                        return menu;
                    }
                }.createMenuTab());
    }

    void open(InterlockingProject.Page page) {
        activateDrawing(null);
        if (page == null) focus(current.view);
        else {
            var tab = tabs.get(page);
            if (tab == null) {
                tab = new Sheet(page);
                tabs.put(page, tab);
                current.view.getViewContainer().addView(tab);
            }
            focus(tab);
        }
        design.activate(tabs.get(page));
    }

    private boolean selected(View v) {
        return documentArea != null && v != null && documentArea.isViewSelected(v);
    }

    boolean panelSelected() {
        return selected(panel) && current == home && drawing == null && design.page == null;
    }

    void openPanel() {
        switchTo(home);
        activateDrawing(null);
        design.activate(null);
        focus(panel);
        design.panel.refresh(false);
    }

    void activateSelected() {
        if (design.trials.occupied()) return;
        if (design.desk.preview()) {
            if (!selected(station)) focus(station);
            return;
        }
        if (documentArea == null || !isDocumentArea(documentArea))
            documentArea = current.view.getViewContainer();
        if (selected(panel)) {
            switchTo(home);
            activateDrawing(null);
            design.activate(null);
            return;
        }
        for (var doc : documents) {
            if (selected(doc.view)) {
                switchTo(doc);
                activateDrawing(null);
                design.activate(null);
                return;
            }
            for (var d : doc.drawings.values())
                if (selected(d)) {
                    switchTo(doc);
                    activateDrawing(d);
                    return;
                }
            for (var tab : doc.sheets.values())
                if (selected(tab)) {
                    switchTo(doc);
                    activateDrawing(null);
                    design.activate(tab);
                    return;
                }
        }
    }

    void refreshTabs(boolean close) {
        current.refreshTabs(close);
    }

    // A server menu must keep the player's Minecraft GUI scale. The stock appearance
    // setting otherwise resizes the entire client as soon as an Editor is constructed.
    @Override
    protected void initEditorSettings() {}

    @Override
    protected void initMenus() {}

    @Override
    protected void onPrepareInspectorView() {}

    @Override
    protected void onPrepareHistoryView() {}

    @Override
    protected void onPrepareResourceView() {}

    @Override
    protected Editor createNewEditorInstance() {
        return new DesignWorkspace(design);
    }

    @Override
    public Component getTitle() {
        return Component.literal("联锁逻辑编制");
    }

    @Override
    public void close() {
        design.close();
    }
}
