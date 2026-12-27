package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.client.ui.ComputerSkin;
import cn.kycraft.kuayue.client.ui.ComputerWorkspace;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;

import com.lowdragmc.lowdraglib2.editor.ui.EditorWindow;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

import java.util.*;
import java.util.function.*;

final class DesignLayout {
    final Player player;
    final Button backToRoute = new Button();
    final ScrollerView tree = new ScrollerView(), inspector = new ScrollerView();
    final Selector<String> dropdown = new Selector<>();
    private static final String CHECK_PASSED = "编辑检查通过，未连接现场";
    private Object checkedRevision;
    final Label info = new Label(), heading = new Label(), title = new Label();
    final TrialPanel trialPanel = new TrialPanel(this);
    final TemplatePanel library = new TemplatePanel(this);
    final WiringPanel wiring = new WiringPanel(this);
    final Td5View panel = new Td5View(this);
    final StationDesk desk = new StationDesk(this);
    final StationMap canvas = new StationMap(this);
    DesignGraphView flow;
    Runnable graphCameraChanged = () -> {};
    final ObjectBrowser browser = new ObjectBrowser(this);
    String hovered = "";
    DesignWorkspace root;
    private final TextField search = new TextField();
    boolean testing;
    DesignTrial trial = new DesignTrial();
    final DesignTrials trials = new DesignTrials(this);
    final DesignDisk disk = new DesignDisk(this);
    private final ObjectInspector properties = new ObjectInspector(this);
    boolean dirtyTree, dirtyInspector, showFiles = true;
    String filter = "", start = "";

    long revision() { return disk.revision(); }

    InterlockingProject update;
    List<String> report;
    InterlockingProject project;
    String selected = "";
    InterlockingProject.Page page;
    LogicGraph graph;
    Node node;
    Preview preview = new Preview(Map.of(), Map.of());

    private DesignLayout(Player player) {
        this.player = player;
    }

    static ModularUI build(Player player) {
        return new DesignLayout(player).build();
    }

    private ModularUI build() {
        var window = new EditorWindow(() -> root = new DesignWorkspace(this));
        // Let LDLib lay out the editor and its dock targets in the same units as the survey editor.
        int rim = 8;
        var monitor = new UIElement();
        monitor.layout(
                l ->
                        l.widthPercent(100)
                                .heightPercent(100)
                                .paddingAll(rim)
                                .paddingBottom(rim + rim / 2));
        final int[] padding = {rim};
        monitor.addEventListener(UIEvents.TICK, e -> {
            int size = monitorRim(Math.round(monitor.getSizeWidth()), Math.round(monitor.getSizeHeight()));
            if (padding[0] != size) {
                padding[0] = size;
                monitor.layout(l -> l.paddingAll(size).paddingBottom(size + size / 2));
            }
        });
        monitor.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, tick) -> {
                                    int rw = Math.round(w), rh = Math.round(h);
                                    int drawRim = monitorRim(rw, rh);
                                    new ComputerSkin.Monitor(
                                                    Math.round(x) + drawRim,
                                                    Math.round(y) + drawRim,
                                                    Math.max(1, rw - 2 * drawRim),
                                                    Math.max(1, rh - 2 * drawRim - drawRim / 2),
                                                    1,
                                                    drawRim)
                                            .draw(g);
                                }));
        cn.kycraft.kuayue.spi.ui.SharedPanel.bind(player, monitor, () -> project != null && !busy(), () -> {
            var v = new net.minecraft.nbt.CompoundTag();
            v.putInt("mode", root.modes.active().ordinal());
            v.putString("filter", filter);
            v.putBoolean("files", showFiles);
            var map = canvas.viewport();
            v.putFloat("stationZoom", map.zoom());
            v.putFloat("dx", map.dx() / Math.max(1, map.width()));
            v.putFloat("dy", map.dy() / Math.max(1, map.height()));
            panel.presentation(v, false);
            return v;
        }, v -> {
            var modes = DesignModes.Mode.values();
            int index = v.getInt("mode");
            if (index >= 0 && index < modes.length && root.modes.active() != modes[index]) root.modes.go(modes[index]);
            if (!filter.equals(v.getString("filter"))) restoreFilter(v.getString("filter"));
            if (showFiles != v.getBoolean("files")) {
                showFiles = !showFiles;
                dirtyTree = true;
            }
            var map = canvas.viewport();
            canvas.restore(new StationMap.Viewport(Math.clamp(v.getFloat("stationZoom"), .16f, 18f),
                    Math.clamp(v.getFloat("dx"), -100f, 100f) * map.width(),
                    Math.clamp(v.getFloat("dy"), -100f, 100f) * map.height(), map.width(), map.height()));
            panel.presentation(v, true);
        });
        graphCameraChanged = cn.kycraft.kuayue.spi.ui.SharedPanel.bind(player, monitor,
                () -> page != null && flow != null && !busy() && flow.viewportReady(),
                () -> {
                    var view = new net.minecraft.nbt.CompoundTag();
                    flow.viewport(view, false);
                    return view;
                }, view -> flow.viewport(view, true));
        monitor.addChild(window);
        root.modes.shortcuts(window);
        info.setAllowHitTest(true);
        info.addEventListener(UIEvents.HOVER_TOOLTIPS, e -> {
            var replies = new ArrayList<Component>();
            if (root.home == root.current && update == null && checkedRevision == session().revision())
                replies.add(Component.literal(CHECK_PASSED));
            for (var line : disk.receipts()) replies.add(Component.literal(line));
            if (!replies.isEmpty()) e.hoverTooltips = new com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips(
                    replies, null, null, null);
        });
        library.install();
        trialPanel.install();
        var nav = root.inventory;
        nav.layout(l -> l.paddingAll(3).gapAll(3));
        root.station.addChild(canvas.layout(l -> l.flex(1).widthPercent(100)));
        root.details.layout(l -> l.paddingAll(3).gapAll(3));
        backToRoute
                .setText("返回进路", false)
                .setOnClick(
                        e -> {
                            inspector.verticalScroller.setValue(0f);
                            dirtyInspector = true;
                        });
        backToRoute.setDisplay(false);
        root.details.addChildren(
                heading.layout(l -> l.height(14)),
                backToRoute.layout(l -> l.height(16).widthPercent(100)),
                inspector.layout(l -> l.flex(1).widthPercent(100)));
        dropdown.setCandidates(List.of("按类型分类", "按组分类"))
                .setSelected("按类型分类", false)
                .setOnValueChanged(
                        v -> {
                            browser.folders = v.equals("按组分类");
                            dirtyTree = true;
                        });
        browser.install(nav);
        search.textFieldStyle(s -> s.placeholder(Component.literal("查找名称或编号")));
        search.setTextResponder(
                s -> {
                    filter = s.strip();
                    tree.verticalScroller.setValue(0f);
                    dirtyTree = true;
                });
        var filters = new UIElement().layout(l -> l.widthPercent(100).height(17).gapAll(2)
                .flexDirection(dev.vfyjxf.taffy.style.FlexDirection.ROW));
        filters.addChildren(dropdown.layout(l -> l.width(75).height(16)),
                search.layout(l -> l.flex(1).height(16)));
        nav.addChildren(filters,
                tree.layout(l -> l.flex(1).widthPercent(100)));
        root.addEventListener(UIEvents.TICK, e -> tick());
        return new ComputerWorkspace(
                        UI.of(monitor, com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager.GDP),
                        player, true)
                .shouldCloseOnKeyInventory(false);
    }

    void close() {
        if (root.documents.stream().noneMatch(DesignWorkspace.Document::isModified)) {
            player.closeContainer();
            return;
        }
        if (root.current == root.home && modified()
                && root.documents.stream().noneMatch(d -> d != root.home && d.isModified())) {
            unsaved(disk.projectName(), () -> disk.save(false, player::closeContainer), player::closeContainer);
            return;
        }
        confirm("放弃所有未保存的修改？", "放弃修改", player::closeContainer);
    }

    void confirm(String message, Runnable onYes) {
        confirm(message, "确认", onYes);
    }

    void confirm(String message, String verb, Runnable onYes) {
        decision("联锁设计", message, verb, onYes, null);
    }

    void unsaved(String name, Runnable save, Runnable discard) {
        decision("未保存的修改", name, "放弃修改", discard, save);
    }

    private void decision(String title, String message, String verb, Runnable accept, Runnable save) {
        var subject = new Label().setText(Component.literal(message));
        subject.textStyle(s -> s.adaptiveWidth(false)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL));
        decision(title, subject.layout(l -> l.widthPercent(100).height(20).paddingTop(4)).setOverflowVisible(false),
                252, verb, accept, save);
    }

    void decision(String title, UIElement subject, int width, String verb, Runnable accept, Runnable save) {
        long version = revision();
        var owner = session();
        var edit = owner.revision();
        var dialog = new SelectorDialog(title);
        dialog.overlay.layout(l -> l.width(width));
        dialog.addContent(subject);
        Consumer<Runnable> invoke = action -> {
            dialog.close();
            if (owner != session() || owner.revision() != edit || revision() != version)
                status("工程已变化，请重新核对");
            else attempt(action);
        };
        if (accept != null)
            dialog.addButton(new Button().setText(verb, false)
                    .setOnClick(e -> invoke.accept(accept)));
        dialog.addButton(new Button().setText(accept == null ? "关闭" : "取消", false).setOnClick(e -> dialog.close()));
        if (save != null) dialog.addButton(DesignTools.control("保存并继续", true, () -> invoke.accept(save))
                .layout(l -> l.width(63).height(15)));
        dialog.show(root);
    }

    void prompt(String title, String initial, Consumer<String> action) {
        Dialog.stringEditorDialog(
                        title,
                        initial,
                        null,
                        s ->
                                attempt(
                                        () -> {
                                            if (s.isBlank()) return;
                                            action.accept(s.strip());
                                        }))
                .show(root);
    }

    void fit() {
        if (root.panelSelected()) {
            panel.fit();
            return;
        }
        if (root.drawing != null) {
            if (root.drawing.map != null) root.drawing.map.reset();
            else root.drawing.circuit.reset();
            return;
        }
        if (graph == null && root.current.map != null) root.current.map.center();
        else if (graph == null) canvas.reset();
        else flow.fitGraphChildren(12);
    }

    void frame() {
        if (project == null) return;
        if (root.panelSelected()) {
            panel.fit();
        } else if (flow != null && node != null) {
            flow.locate(node);
        } else if (root.drawing != null && root.drawing.map != null) {
            root.drawing.map.frame(selected);
        } else if (root.drawing == null && root.current == root.home && flow == null) {
            canvas.frame(desk.preview() ? desk.focused() : selected);
        } else fit();
    }

    void toggleTest() {
        root.modes.toggleTest();
    }

    boolean afterStep(Runnable action) {
        return trials.afterStep(action);
    }

    void restore() {
        if (page == null || !project.combinations.canEdit(page)) return;
        attempt(
                () -> {
                    edit(() -> project.edits.graphs.remove(page.id()));
                    root.refreshTabs(false);
                });
    }

    void preview(InterlockingProject candidate, byte[] choices) {
        root.modes.go(DesignModes.Mode.STATION);
        update = candidate;
        report = project.diff(update);
        var diff = new StationDiff(update);
        diff.readChoices(choices);
        desk.open(diff);
        panel.checkSurvey(update);
    }

    void openProject(InterlockingProject next, boolean dirty) {
        update = null;
        project = next;
        desk.reset();
        report = null;
        testing = false;
        session().open(project, dirty);
        showFiles = false;
        library.pendingChoices = false;
        wiring.notices.clear();
        root.refreshTabs(true);
        browser.reset();
        canvas.reset();

        trial.reset(project);
        root.current.trialLog.clear();
        root.modes.reset();
        restoreFilter("");
        select(primary());
        panel.refresh(true);
    }

    // The computer owns home history. A new snapshot of the same document must not
    // re-open the project: keep valid drawings, their cameras and the selected object.
    void refreshProject(InterlockingProject next, boolean dirty, boolean history) {
        var home = root.home;
        home.session.open(next, dirty);
        home.project = next;
        home.trial.retain(next);
        if (root.current != home) {
            home.refreshTabs(false);
            return;
        }
        project = next;
        report = null;
        update = null;
        desk.reset();
        if (testing) trial.prepareAxles();
        if (history && project.objects.containsKey(home.removedSelection)) {
            select(home.removedSelection);
        } else if (!project.objects.containsKey(selected)) {
            String lost = selected;
            select(primary());
            if (history) home.removedSelection = lost;
        }
        var prior = canvas.viewport();
        canvas.reset();
        canvas.restore(prior);
        panel.refresh(false);
        root.refreshTabs(false);
        dirtyTree = dirtyInspector = true;
    }

    void applyProject(InterlockingProject next) {
        project = next;
        session().replaceSurvey(project);
        report = null;
        update = null;
        desk.reset();
        trial.reset(project);
        root.current.trialLog.clear();
        root.refreshTabs(false);
        for (var d : root.current.drawings.values()) if (d.map != null) d.map.reset();
        canvas.reset();
        select(primary());
        panel.onSurveyUpdated();
    }

    void clearPreview() {
        update = null;
        desk.reset();
        canvas.reset();
        report = null;
    }

    private int inspectorWidth;

    private void tick() {
        disk.start();
        trials.drain();
        if (!busy() && !trials.occupied()) {
            root.activateSelected();
            root.modes.follow();
        }
        disk.tick();
        root.refreshWorkspace();
        trials.resume();
        if (project != null) {
            browser.highlight();
            root.modes.revealSelectedRow();
            int width = panelWidth(inspector);
            if (inspectorWidth != width && width > 80) {
                inspectorWidth = width;
                dirtyInspector = true;
            }
        }
        if (dirtyTree || dirtyInspector) library.refreshMap();
        if (dirtyTree || dirtyInspector) {
            String heading = root.home.data() == null ? "" : disk.projectName() + (root.home.isModified() ? " *" : "");
            if (project != null && root.current != root.home)
                heading = (heading.isEmpty() ? "" : heading + "    /    ") + root.current.source
                        + " · " + project.edits.draft.name + (modified() ? " *" : "");
            title.setText(Component.literal(heading));
        }
        if (dirtyTree) {
            library.refresh();
            dirtyTree = false;
            tree();
            root.modes.refresh();
        }
        if (dirtyInspector) {
            dirtyInspector = false;
            inspect();
        }
    }

    void resetContext() {
        library.running = false;
        report = null;
        showFiles = project == null;
        filter = "";
        search.setValue("", false);
        browser.reset();
        hovered = start = "";
        if (project != null && !project.objects.containsKey(selected)) selected = primary();
        if (project != null) browser.reveal(selected);
        dirtyTree = dirtyInspector = true;
        root.showTools(null);
        library.refresh();
    }

    String primary() {
        if (project.edits.draft == null && !project.station.data.managedAreas.isEmpty())
            return project.station.data.managedAreas.getFirst().toString();
        return project.edits.draft == null
                ? project.plan.of(Kind.AREA).getFirst()
                : CombinationTemplate.SELF;
    }

    void restoreFilter(String value) {
        filter = value;
        search.setValue(value, false);
        dirtyTree = true;
    }

    void filter(Kind next) {
        browser.expand(next);
        filter = "";
        search.setValue("", false);
        showFiles = false;
        dirtyTree = true;
    }

    void status(String s) {
        info.setText(Component.literal(clip(s, Math.max(180, (int) root.getSizeWidth() - 12))));
    }

    static String clip(String text, int width) {
        return Minecraft.getInstance().font.plainSubstrByWidth(text, width);
    }

    void attempt(Runnable action) {
        if (afterStep(action)) return;
        try {
            action.run();
        } catch (IllegalArgumentException ex) {
            status(ex.getMessage());
        }
    }

    static void highlightRow(UIElement row, BooleanSupplier selected) {
        row.style(s -> s.backgroundTexture((g, mx, my, x, y, w, h, tick) -> {
            boolean active = selected.getAsBoolean();
            if (active || row.isSelfOrChildHover())
                g.fill((int)x, (int)y, (int)(x + w), (int)(y + h), active ? 0xff335f80 : 0xff454450);
        }));
    }

    void row(ScrollerView list, UIElement item, int h) {
        item.layout(l -> l.widthPercent(100).height(h).flexShrink(0));
        list.addScrollViewChild(item);
    }

    int panelWidth(ScrollerView panel) {
        return Math.max(80, (int) panel.getSizeWidth() - 18);
    }

    void problem(String s) {
        paragraph(s, 0xffbd65);
    }

    void paragraph(String s, int color) {
        int width = panelWidth(inspector);
        while (!s.isEmpty()) {
            String part = clip(s, width);
            if (part.isEmpty()) break;
            row(inspector, new Label().setText(Component.literal(part).withColor(color)), 14);
            s = s.substring(part.length());
        }
    }

    void label(String s) {
        var l = new Label();
        l.setText(Component.literal(clip(s, panelWidth(inspector))));
        if (!clip(s, panelWidth(inspector)).equals(s))
            l.style(st -> st.tooltips(Component.literal(s)));
        row(inspector, l, 14);
    }

    void routeLabel(String id, String text) {
        var label = new Label().setText(Component.literal(clip(text, panelWidth(inspector))));
        if (!clip(text, panelWidth(inspector)).equals(text))
            label.style(st -> st.tooltips(Component.literal(text)));
        label.setAllowHitTest(true);
        label.addEventListener(UIEvents.MOUSE_ENTER, e -> hovered = id);
        label.addEventListener(UIEvents.MOUSE_LEAVE, e -> {
            if (hovered.equals(id)) hovered = "";
        });
        row(inspector, label, 14);
    }

    void button(String s, Runnable action) {
        item(inspector, s, action);
    }

    private void item(ScrollerView list, String text, Runnable action) {
        var b =
                new Button()
                        .setText(clip(text, panelWidth(list)), false)
                        .setOnClick(e -> attempt(action));
        if (!clip(text, panelWidth(list)).equals(text))
            b.style(st -> st.tooltips(Component.literal(text)));
        row(list, b, 18);
    }

    TextField field(String hint, String initial) {
        var f = new TextField();
        f.setValue(initial, false);
        f.textFieldStyle(s -> s.placeholder(Component.literal(hint)));
        row(inspector, f, 17);
        return f;
    }

    record Option(String id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    void options(
            List<String> ids,
            String selected,
            Function<String, String> label,
            Consumer<String> change) {
        var choices = ids.stream().map(k -> new Option(k, label.apply(k))).toList();
        if (choices.isEmpty()) {
            label("没有匹配对象");
            return;
        }
        var current =
                choices.stream()
                        .filter(o -> o.id().equals(selected))
                        .findFirst()
                        .orElse(new Option("", "请选择"));
        row(
                inspector,
                new Selector<Option>()
                        .setCandidates(choices)
                        .setSelected(current, false)
                        .setOnValueChanged(
                                v -> {
                                    if (v != null) attempt(() -> change.accept(v.id()));
                                }),
                18);
    }

    void choose(List<String> values, String selected, Consumer<String> change) {
        options(values, selected, v -> v, change);
    }

    boolean busy() {
        return disk.waiting() || update != null;
    }

    boolean readOnly() {
        return root.current.map != null
                && (root.current.source.equals(TemplatePanel.BUILTIN)
                        || root.current.source.equals(TemplatePanel.EXCHANGE));
    }

    DesignEditSession session() {
        return root.current.session;
    }

    boolean modified() {
        return session().modified();
    }

    void modified(boolean value) {
        session().modified(value);
    }

    private void writable() {
        if (busy()) throw new IllegalArgumentException("请先完成工作盘操作");
        if (readOnly()) throw new IllegalArgumentException("只读模板，请另存本机副本");
    }

    void edit(Runnable action) {
        if (afterStep(() -> edit(action))) return;
        writable();
        try {
            var managed = Set.copyOf(project.edits.station.managedAreas);
            status("");
            session().edit(p -> action.run());
            if (!managed.equals(Set.copyOf(project.edits.station.managedAreas))) {
                trial.retain(project);
                if (testing) trial.prepareAxles();
                desk.reset();
                panel.refresh(false);
                if (!project.objects.containsKey(selected)) select(primary());
            }
        } catch (RuntimeException failure) {
            project = session().project();
            trial.rebind(project);
            resetContext();
            throw failure;
        } finally {
            project = session().project();
            root.refreshTabs(false);
            dirtyTree = dirtyInspector = true;
        }
    }

    void replace(InterlockingProject next) {
        if (afterStep(() -> replace(next))) return;
        writable();
        session().replace(next);
        project = session().project();
        root.refreshTabs(false);
        dirtyTree = dirtyInspector = true;
    }

    void undo() {
        if (!panel.stepStroke(false)) restoreSnapshot(false);
    }

    void redo() {
        if (!panel.stepStroke(true)) restoreSnapshot(true);
    }

    private void restoreSnapshot(boolean forward) {
        if (busy() || readOnly()) return;
        if (afterStep(() -> restoreSnapshot(forward))) return;
        if (root.current == root.home) {
            disk.ask(forward ? REDO : UNDO, "");
            return;
        }
        if (!(forward ? session().redo() : session().undo())) return;
        project = session().project();
        desk.reset();
        trial.retain(project);
        if (testing) trial.prepareAxles();
        panel.refresh(false);
        if (!project.objects.containsKey(selected)) select(primary());
        root.refreshTabs(false);
        dirtyTree = dirtyInspector = true;
    }

    void changedGraph() {
        project.edits.graphs.put(page.id(), graph);
        project.refreshSchema(page.owner());
        modified(true);
        dirtyInspector = testing || dirtyInspector;
        evaluate();
    }

    void mutateGraph(Runnable action) {
        if (afterStep(() -> mutateGraph(action))) return;
        writable();
        try {
            session()
                    .editGraph(
                            p -> {
                                action.run();
                                changedGraph();
                            });
        } catch (RuntimeException failure) {
            project = session().project();
            trial.rebind(project);
            resetContext();
            throw failure;
        }
        dirtyInspector = true;
    }

    void graphEdit(Runnable action) {
        if (flow != null) flow.sync();
        mutateGraph(action);
        flow.bind(false);
    }

    void selectNode(Node n) {
        node = n;
        if (testing) dirtyInspector = true;
    }

    void jump(InterlockingProject.Page dest, int index) {
        if (!project.objects.containsKey(dest.owner())) {
            status("引用对象已失效");
            return;
        }
        select(dest.owner());
        browser.showInputs = false;
        browser.states = project.definition(dest).state();
        if (project.definition(dest).hidden()) browser.showHidden = true;
        openPage(dest);
        Node n = graph.get(index);
        if (n != null) {
            selectNode(n);
            flow.locate(n);
        }
    }

    void test(String id, String port) {
        if (afterStep(() -> test(id, port)) || trial.failed()) return;
        trial.set(
                id,
                port,
                switch (trial.get(id, port)) {
                    case UNKNOWN -> Value.ON;
                    case ON -> Value.OFF;
                    case OFF -> Value.UNKNOWN;
                });
        trialPanel.manual(id, port + "  " + trial.get(id, port).label);
        evaluate();
        dirtyInspector = true;
    }

    void evaluate() {
        if (graph != null) preview = trial.snapshot().preview(project, page.id(), graph);
    }

    void select(String id) {
        library.clearPreview();
        if (update != null) return;
        if (desk.preview()) return;
        if (!project.objects.containsKey(id)) {
            status("该对象已失效");
            return;
        }
        if (!selected.equals(id)) {
            browser.states = false;
            browser.showHidden = false;
            inspector.verticalScroller.setValue(0f);
        }
        root.current.removedSelection = "";
        selected = id;
        browser.reveal(id);
        showFiles = false;
        start = "";
        desk.selected(id);
        report = null;
        dirtyInspector = true;
        dirtyTree = true;
    }

    void openPage(InterlockingProject.Page dest) {
        if (project == null || update != null) return;
        root.open(dest);
    }

    void activate(DesignWorkspace.Sheet tab) {
        if (tab == null && page == null || tab != null && tab.flow == flow && !tab.stale) return;
        root.modes.leavingView();
        var previous = root.tabs.get(page);
        if (previous != null && !previous.stale && flow != null && !busy()) flow.sync();
        if (previous != null) previous.selection = node == null ? 0 : node.id;
        flow = tab == null ? null : tab.flow;
        page = tab == null ? null : tab.page;
        root.showTools(flow);
        graph = page == null ? null : project.graph(page);
        node = tab == null ? null : graph.get(tab.selection);
        if (tab != null && tab.stale) {
            boolean fresh = flow.getGraph() == null;
            flow.bind(fresh);
            tab.stale = false;
        }
        evaluate();
        dirtyInspector = true;
        status(
                page == null
                        ? "站场图"
                        : project.name(page.owner()) + " · " + project.definition(page).name());
    }

    // Tree and schedule rows use the same tool and target rules as the drawing.
    void pickObject(String id) {
        attempt(() -> {
            if (!desk.pick(id, "")) select(id);
        });
    }

    void mapPick(String id) {
        if (update != null) return;
        if (desk.active() && desk.tool() != StationDesk.Tool.ROUTE) {
            select(id);
            return;
        }
        if (!start.isEmpty() && project.plan.signals.containsKey(id)) {
            var alternatives =
                    project.plan.ways.values().stream()
                            .filter(
                                    w ->
                                            w.from().equals(start)
                                                    && (w.to().equals(id)
                                                            || desk.active()
                                                                    && project.plan
                                                                            .terminal(w)
                                                                            .equals(id)))
                            .sorted(Comparator.comparing(w -> !project.basic(w.id())))
                            .toList();
            if (!alternatives.isEmpty()) {
                if (desk.active()) {
                    desk.alternatives(alternatives);
                    return;
                }
                var chosen = alternatives.getFirst();
                select(chosen.id());
                status("已找到 " + alternatives.size() + " 条走向");
                return;
            }
        }
        select(id);
        if (project.plan.signals.containsKey(id)) {
            start = id;
            if (desk.active()) {
                desk.tool(StationDesk.Tool.ROUTE);
                desk.fromSignal();
            }
        }
    }

    void check() {
        if (project == null || update != null) return;
        if (flow != null) flow.sync();
        report = project.check();
        dirtyInspector = true;
        if (root.home == root.current) checkedRevision = report.isEmpty() ? session().revision() : null;
        status(report.isEmpty() ? CHECK_PASSED : "请核对 " + report.size() + " 项");
    }

    private void tree() {
        tree.clearAllScrollViewChildren();
        boolean browse = project == null || showFiles;

        dropdown.setDisplay(!browse && project.edits.draft == null);
        search.setDisplay(!browse);
        if (browse) {
            item(tree, "从扫描件新建…", disk::importAtlas);
            item(tree, "打开工程…", disk::browse);
            if (project != null)
                item(
                        tree,
                        "返回当前工程",
                        () -> {
                            showFiles = false;
                            dirtyTree = true;
                        });
            return;
        }
        browser.tree();
    }

    private void inspect() {
        backToRoute.setDisplay(false);
        browser.panel.setDisplay(false);
        inspector.clearAllScrollViewChildren();
        heading.setText(
                Component.literal(
                        clip(
                                project == null ? "工作盘" : project.describe(selected),
                                panelWidth(inspector))));
        if (!desk.preview() && !testing && library.showPreview()) return;
        if (project == null) {
            return;
        }
        if (desk.preview()) {
            heading.setText(Component.literal("站场设计差异"));
            desk.diffInspector();
            return;
        }
        if (report != null && !report.isEmpty()) {
            button(
                    "返回编辑",
                    () -> {
                        report = null;
                        dirtyInspector = true;
                    });
            label("共 " + report.size() + " 项");
            for (String line : report) {
                do {
                    String part = clip(line, panelWidth(inspector));
                    if (part.isEmpty()) break;
                    label(part);
                    line = line.substring(part.length());
                } while (!line.isEmpty());
            }
            return;
        }
        if (testing) {
            trialPanel.inspect();
            return;
        }
        if (desk.inspect()) return;
        if (desk.active()) {
            properties.draw();
            return;
        }
        if (wiring.inspect()) return;
        browser.basic();
        library.inspect();
        if (project.edits.draft == null) properties.draw();
        browser.table();
    }

    void rename() {
        var id = selected;
        prompt("重命名", project.name(id), s -> edit(() -> DesignOperations.rename(project, id, s)));
    }

    void create(Kind kind) {
        prompt(
                "新建" + kind.title,
                "",
                s -> {
                    String[] createdId = {""};
                    edit(() -> createdId[0] = project.addGroup(kind, s));
                    var created = createdId[0];
                    if (kind == Kind.TRACKS || kind == Kind.ROUTES || kind == Kind.SIGNAL_SECTION)
                        root.modes.go(DesignModes.Mode.STATION);
                    filter(kind);
                    select(created);
                });
    }

    void newFolder() {
        browser.newFolder();
    }

    void createMember(boolean state) {
        browser.create(state);
    }

    void references() {
        references(null);
    }

    void references(String key) {
        var refs = project.references(selected, key);
        var title = key == null ? project.name(selected) : project.portName(selected, key);
        var dialog = new Dialog().setTitle(title + " · 引用");
        dialog.overlay.layout(l -> l.width(246));
        if (refs.isEmpty()) dialog.addContent(new Label().setText(Component.literal("暂无引用")));
        else {
            var list = new ScrollerView();
            dialog.addContent(
                    list.layout(
                            l -> l.widthPercent(100).height(Math.min(172, refs.size() * 18 + 14))));
            for (var ref : refs) {
                String line = ref.title() + "  #" + ref.node();
                var button =
                        new Button()
                                .setText(clip(line, 216), false)
                                .setOnClick(
                                        e -> {
                                            dialog.close();
                                            if (CircuitBoard.isTap(ref.page().member())) {
                                                root.drawing(
                                                        ref.page().owner(),
                                                        ref.page().member().substring(1));
                                                root.drawing.circuit.focus(ref.node());
                                            } else jump(ref.page(), ref.node());
                                        });
                button.style(s -> s.tooltips(Component.literal(line)));
                row(list, button, 18);
            }
        }
        dialog.addButton(new Button().setText("关闭", false).setOnClick(e -> dialog.close()));
        dialog.show(root);
    }

    void removeGroup() {
        var p = project;
        var id = selected;
        attempt(
                () -> {
                    edit(() -> DesignOperations.removeGroup(project, id));
                    select(p.plan.of(Kind.AREA).getFirst());
                });
    }

    void deleteRoute() {
        String id = selected;
        confirm(project.name(id), "删除进路",
                () -> {
                    String start = project.plan.ways.get(id).from();
                    edit(() -> DesignOperations.removeRoute(project, id));
                    select(start);
                    this.start = start;
                    desk.fromSignal();
                });
    }

    static String required(TextField f) {
        String s = f.getValue().strip();
        if (s.isEmpty() || s.length() > 48) throw new IllegalArgumentException("请填写 1–48 字的名称");
        return s;
    }

    static int monitorRim(int width, int height) {
        return Math.clamp(Math.min((width - 1) / 2, (height - 1) / 3), 0, 8);
    }
}
