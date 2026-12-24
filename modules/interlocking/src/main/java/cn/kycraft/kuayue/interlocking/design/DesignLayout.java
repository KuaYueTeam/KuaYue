package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.client.ui.ComputerSkin;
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
    private final Button backToRoute = new Button();
    final ScrollerView tree = new ScrollerView(), inspector = new ScrollerView();
    final Selector<String> dropdown = new Selector<>();
    final Label info = new Label(), heading = new Label(), title = new Label();
    final TrialPanel trialPanel = new TrialPanel(this);
    final TemplatePanel library = new TemplatePanel(this);
    final WiringPanel wiring = new WiringPanel(this);
    final Td5View panel = new Td5View(this);
    final StationDesk desk = new StationDesk(this);
    final StationMap canvas = new StationMap(this);
    DesignGraphView flow;
    final ObjectBrowser browser = new ObjectBrowser(this);
    String hovered = "";
    DesignWorkspace root;
    private final TextField search = new TextField();
    boolean testing;
    DesignTrial trial = new DesignTrial();
    final DesignTrialWorker trialWorker = new DesignTrialWorker();
    boolean dirtyTree, dirtyInspector, started, waiting, showFiles = true;
    String filter = "", start = "", currentFile = "";

    private List<String> files = List.of();
    private DesignApplication.Snapshot last;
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
        // Let LDLib lay out the editor and its dock targets inside the glass at native scale.
        int rim = 8;
        var monitor = new UIElement();
        monitor.layout(
                l ->
                        l.widthPercent(100)
                                .heightPercent(100)
                                .paddingAll(rim)
                                .paddingBottom(rim + rim / 2));
        monitor.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, tick) -> {
                                    int rw = Math.round(w), rh = Math.round(h);
                                    int drawRim =
                                            Math.max(
                                                    0,
                                                    Math.min(
                                                            rim,
                                                            Math.min((rw - 1) / 2, (rh - 1) / 3)));
                                    new ComputerSkin.Monitor(
                                                    Math.round(x) + drawRim,
                                                    Math.round(y) + drawRim,
                                                    Math.max(1, rw - 2 * drawRim),
                                                    Math.max(1, rh - 2 * drawRim - drawRim / 2),
                                                    1,
                                                    drawRim)
                                            .draw(g);
                                }));
        monitor.addChild(window);
        root.modes.shortcuts(window);
        library.install();
        trialPanel.install();
        var nav = root.inventory;
        nav.layout(l -> l.paddingAll(3).gapAll(3));
        desk.install(root.station);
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
                    dirtyTree = true;
                });
        nav.addChildren(
                dropdown.layout(l -> l.widthPercent(100).height(16)),
                search.layout(l -> l.widthPercent(100).height(16)),
                tree.layout(l -> l.flex(1).widthPercent(100)));
        root.addEventListener(UIEvents.TICK, e -> tick());
        return ModularUI.of(
                        UI.of(monitor, com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager.GDP),
                        player)
                .shouldCloseOnKeyInventory(false);
    }

    void importAtlas() {
        attempt(() -> ask(IMPORT, ""));
    }

    void update() {
        attempt(() -> ask(UPDATE, ""));
    }

    void browse() {
        showFiles = true;
        dirtyTree = true;
    }

    void close() {
        if (root.documents.stream().anyMatch(DesignWorkspace.Document::isModified))
            confirm("放弃未保存的修改？", player::closeContainer);
        else player.closeContainer();
    }

    void printStation() {
        attempt(() -> ask(PRINT, currentFile));
    }

    void exportCbiPlan() {
        String initial = project.sheets.isEmpty() ? "CBI联锁" : project.sheets.getFirst().name();
        prompt("导出 CBI 联锁计划到 VFS", initial, name -> ask(EXPORT_CBI_PLAN, name));
    }

    void exportCbiScreen() {
        String initial =
                !currentFile.isBlank()
                        ? currentFile
                        : project != null && !project.sheets.isEmpty()
                                ? project.sheets.getFirst().name() + "_CBI"
                                : "CBI画面";
        prompt("导出 CBI 操表画面到 VFS", initial, name -> ask(EXPORT_CBI_SCREEN, name));
    }

    void save(boolean as) {
        if (!as && !currentFile.isBlank()) attempt(() -> ask(SAVE, currentFile));
        else
            prompt(
                    "保存工程",
                    currentFile.isEmpty() ? project.name(primary()) : currentFile,
                    name -> ask(SAVE, name));
    }

    void confirm(String message, Runnable onYes) {
        Dialog.showCheckBox(
                        "联锁设计",
                        message,
                        ok -> {
                            if (ok) attempt(onYes);
                        })
                .show(root);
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

    void toggleTest() {
        root.modes.toggleTest();
    }

    void awaitTrial() {
        trialWorker.awaitIdle();
        drainTrialResult();
    }

    private void drainTrialResult() {
        var done = trialWorker.poll();
        if (done == null) return;
        if (done.trial() != trial || done.project() != project) return;
        if (done.error() != null) {
            library.running = false;
            status("试算失败: " + done.error().getMessage());
            dirtyInspector = true;
            return;
        }
        status(trialPanel.record(done.step()));
        if (done.preview() != null && page != null && page.id().equals(done.pageId())) {
            preview = done.preview();
        } else {
            evaluate();
        }
        dirtyInspector = true;
    }

    void advance() {
        if (project == null) return;
        String pageId = page == null ? "" : page.id();
        LogicGraph graphCopy = graph == null ? null : graph.copy();
        trialWorker.submit(trial, project, pageId, graphCopy);
    }

    void restore() {
        if (page == null || !project.combinations.canEdit(page)) return;
        attempt(
                () -> {
                    edit(() -> project.edits.graphs.remove(page.id()));
                    root.refreshTabs(false);
                });
    }

    private void tick() {
        if (!started) {
            started = true;
            ask(LIST, "");
        }
        if (!busy()) {
            root.activateSelected();
            root.modes.follow();
        }
        drainTrialResult();
        if (testing && library.running && !busy() && !trialWorker.isRunning() && project != null)
            advance();
        var snapshot = DesignMenu.VIEW.get(DesignMenu.VIEW_ID);
        if (snapshot != null && snapshot != last) {
            waiting = false;
            last = snapshot;
            if (!snapshot.error()) files = snapshot.files();
            library.received(snapshot);
            if (snapshot.project() != null) {
                if (snapshot.update() && project != null) {
                    root.modes.go(DesignModes.Mode.STATION);
                    update =
                            new InterlockingProject(
                                    snapshot.project().available,
                                    DesignFiles.decodeEdits(DesignFiles.edits(project.edits)));
                    report = project.diff(update);
                    desk.open(new StationDiff(update));
                    panel.checkSurvey(update);
                } else {
                    currentFile = snapshot.name();

                    project = snapshot.project();
                    desk.reset();
                    report = null;
                    testing = false;
                    session().open(project, currentFile.isEmpty());
                    showFiles = false;
                    wiring.notices.clear();
                    root.refreshTabs(true);
                    browser.reset();
                    canvas.reset();

                    awaitTrial();
                    trial.reset(project);
                    root.current.trialLog.clear();
                    root.modes.reset();
                    restoreFilter("");
                    select(primary());
                    panel.refresh(true);
                    if (snapshot.imported()) panel.ask();
                }
            }
            if (snapshot.applied() && update != null) {
                project = update;
                report = null;
                update = null;
                desk.reset();
                session().open(project, true);
                awaitTrial();
                trial.reset(project);
                root.current.trialLog.clear();
                modified(true);
                root.refreshTabs(false);
                for (var d : root.current.drawings.values()) if (d.map != null) d.map.reset();
                canvas.reset();
                select(primary());
                panel.onSurveyUpdated();
            }
            if (snapshot.cancelled()) {
                update = null;
                desk.reset();
                canvas.reset();
                report = null;
            }
            if (snapshot.saved()) {
                modified(false);
                currentFile = snapshot.name();
            }
            status(snapshot.message());
            if (snapshot.error()) panel.error("工程读写失败", snapshot.message());
            dirtyTree = dirtyInspector = true;
        }
        if (waiting && DesignMenu.VIEW.failed(DesignMenu.VIEW_ID)) {
            waiting = false;
            status("接收工程失败");
            panel.error("接收工程失败", "请重新打开工程或重新导入扫描件");
        }
        if (project != null) browser.highlight();
        if (dirtyTree || dirtyInspector) library.refreshMap();
        if (dirtyTree || dirtyInspector)
            title.setText(
                    Component.literal(
                            root.current != root.home
                                    ? "模板 · " + project.edits.draft.name + (modified() ? " *" : "")
                                    : "联锁逻辑编制"
                                            + (project == null
                                                    ? ""
                                                    : "   /   "
                                                            + (currentFile.isEmpty()
                                                                    ? "新工程"
                                                                    : currentFile)
                                                            + (modified() ? " *" : ""))));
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

    void applySurvey() {
        ask(APPLY, "");
    }

    void cancelSurvey() {
        ask(CANCEL, "");
    }

    void diagnose(java.util.UUID id) {
        attempt(() -> ask(DesignApplication.Operation.DIAGNOSE, id.toString()));
    }

    private void ask(DesignApplication.Operation op, String name) {
        if (waiting) throw new IllegalArgumentException("正在读写工程");
        if ((op == SAVE || op == UPDATE || op == PRINT || op == EXPORT_CBI_PLAN) && project == null)
            throw new IllegalArgumentException("请先导入或打开工程");
        if (update != null && op != APPLY && op != CANCEL)
            throw new IllegalArgumentException("请先核对底图差异");
        if (op == SAVE) DesignFiles.path(name);
        if (op == EXPORT_CBI_SCREEN) CbiScreenCodec.path(name);
        if (op == EXPORT_CBI_PLAN) cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec.pathFor(name);
        if (modified() && (op == IMPORT || op == OPEN)) {
            confirm("放弃当前工程未保存的修改？", () -> send(op, name));
            return;
        }
        if (op == SAVE && !name.equals(currentFile) && files.contains(name)) {
            confirm("覆盖已有工程「" + name + "」？", () -> send(op, name));
            return;
        }
        send(op, name);
    }

    private void send(DesignApplication.Operation op, String name) {
        if (flow != null) flow.sync();
        boolean sendEdits = switch (op) {
            case SAVE, PRINT, EXPORT_CBI_PLAN, EXPORT_CBI_SCREEN -> project != null;
            default -> false;
        };
        DesignMenu.request(player, op, name, sendEdits ? project.edits : null);
        waiting = true;
        status("正在读取工作盘…");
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

    private void filter(Kind next) {
        browser.expand(next);
        filter = "";
        search.setValue("", false);
        showFiles = false;
        dirtyTree = true;
    }

    void status(String s) {
        info.setText(Component.literal(clip(s, Math.max(180, (int) root.getSizeWidth() - 12))));
    }

    private static String clip(String text, int width) {
        return Minecraft.getInstance().font.plainSubstrByWidth(text, width);
    }

    void attempt(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException ex) {
            status(ex.getMessage());
        }
    }

    void row(ScrollerView list, UIElement item, int h) {
        item.layout(l -> l.widthPercent(100).height(h).flexShrink(0));
        list.addScrollViewChild(item);
    }

    int panelWidth(ScrollerView panel) {
        return Math.max(80, (int) panel.getSizeWidth() - 18);
    }

    void label(String s) {
        var l = new Label();
        l.setText(Component.literal(clip(s, panelWidth(inspector))));
        if (!clip(s, panelWidth(inspector)).equals(s))
            l.style(st -> st.tooltips(Component.literal(s)));
        row(inspector, l, 14);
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
        return waiting || update != null;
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
        if (waiting || update != null) throw new IllegalArgumentException("请先完成工作盘操作");
        if (readOnly()) throw new IllegalArgumentException("只读模板，请另存到本机库");
    }

    void edit(Runnable action) {
        awaitTrial();
        writable();
        try {
            session().edit(p -> action.run());
        } catch (RuntimeException failure) {
            project = session().project();
            resetContext();
            throw failure;
        } finally {
            project = session().project();
            root.refreshTabs(false);
            dirtyTree = dirtyInspector = true;
        }
    }

    void replace(InterlockingProject next) {
        awaitTrial();
        writable();
        session().replace(next);
        project = session().project();
        root.refreshTabs(false);
        dirtyTree = dirtyInspector = true;
    }

    void undo() {
        restoreSnapshot(false);
    }

    void redo() {
        restoreSnapshot(true);
    }

    private void restoreSnapshot(boolean forward) {
        if (waiting || update != null || readOnly()) return;
        awaitTrial();
        if (!(forward ? session().redo() : session().undo())) return;
        project = session().project();
        desk.reset();
        trial.retain(project);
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
        awaitTrial();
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
        awaitTrial();
        trial.set(
                id,
                port,
                switch (trial.get(id, port)) {
                    case UNKNOWN -> Value.ON;
                    case ON -> Value.OFF;
                    case OFF -> Value.UNKNOWN;
                });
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

    void mapPick(String id) {
        if (update != null) return;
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
            if (desk.active()) desk.fromSignal();
        }
    }

    void check() {
        if (project == null || update != null) return;
        if (flow != null) flow.sync();
        report = project.check();
        dirtyInspector = true;
        status(report.isEmpty() ? "编辑检查通过，未连接现场" : "请核对 " + report.size() + " 项");
    }

    private void tree() {
        tree.clearAllScrollViewChildren();
        boolean browse = project == null || showFiles;

        dropdown.setDisplay(!browse && project.edits.draft == null);
        search.setDisplay(!browse);
        if (browse) {
            item(tree, "从所选扫描件新建", this::importAtlas);
            for (String s : files) item(tree, s, () -> ask(OPEN, s));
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
        if (library.showPreview()) return;
        if (project == null) {
            label(files.isEmpty() ? "尚无工程" : "已保存 " + files.size() + " 个工程");
            return;
        }
        if (desk.preview()) {
            heading.setText(Component.literal("站场设计差异"));
            desk.diffInspector();
            return;
        }
        if (report != null) {
            button(
                    "返回编辑",
                    () -> {
                        report = null;
                        dirtyInspector = true;
                    });
            label(report.isEmpty() ? "未发现差异或错误" : "共 " + report.size() + " 项");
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
            object();
            return;
        }
        if (wiring.inspect()) return;
        browser.basic();
        library.inspect();
        if (project.edits.draft == null) object();
        browser.table();
    }

    private void object() {
        var p = project;
        String id = selected;
        var d = p.objects.get(id);
        if (d == null) return;
        var w = p.plan.ways.get(id);
        if (d.kind() == Kind.AREA) {
            long count =
                    p.plan.ways.values().stream()
                            .filter(
                                    r ->
                                            r.area().equals(id)
                                                    && (r.block()
                                                            || p.enabledRoutes.contains(r.id())))
                            .count();
            boolean station =
                    p.plan.areaKinds.get(id) == AreaKind.STATION;
            label(station ? count + " 条进路" : count + " 个闭塞分区");
            if (root.modes.active() == DesignModes.Mode.DESIGN) button("新建总线", wiring::create);
            button(station ? "查看进路" : "查看闭塞分区", () -> filter(station ? Kind.ROUTE : Kind.BLOCK));
            button("查看信号机", () -> filter(Kind.SIGNAL));
            button("查看绝缘区段", () -> filter(Kind.TRACK));
            return;
        }
        if (w != null) {

            label(String.format(Locale.ROOT, "%.1f m    %d 个区段", w.length(), w.tracks().size()));
            if (!w.block()) {
                button("删除进路", this::deleteRoute);
            }
            var others =
                    p.plan.ways.values().stream()
                            .filter(
                                    a ->
                                            (a.block() || p.enabledRoutes.contains(a.id()))
                                                    && a.from().equals(w.from())
                                                    && a.to().equals(w.to()))
                            .toList();
            if (others.size() > 1) {
                options(
                        others.stream().map(a -> a.id()).toList(),
                        id,
                        k -> {
                            var way = p.plan.ways.get(k);
                            return (p.basic(k) ? "基本 " : "经由 ")
                                    + Math.round(way.length())
                                    + " m · "
                                    + way.points().keySet().stream()
                                            .map(p::name)
                                            .reduce((a, b) -> a + " " + b)
                                            .orElse("");
                        },
                        this::select);
                if (!w.block() && !p.basic(id)) button("用作基本进路", () -> edit(() -> p.makeBasic(id)));
            }
            if (p.plan.incompleteWays.contains(id)) label("缺少转辙机，补装后更新测绘图");
            for (var e : p.plan.wayExits.getOrDefault(id, Map.of()).entrySet()) {
                var fork = p.plan.measured.get(e.getKey());
                if (fork.exits().size() > 2) label("经由 " + fork.outlet(e.getValue()) + " 方向");
            }
            if (!w.points().isEmpty()) label("经由道岔");
            w.points()
                    .forEach(
                            (point, arm) ->
                                    label(
                                            p.name(point)
                                                    + (p.normal(point).equals(arm)
                                                            ? "  定位"
                                                            : "  反位")));
            label("沿途区段");
            for (String t : w.tracks()) {
                String part =
                        cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key(
                                "part/" + id + "/" + t);
                if (p.partWays.containsKey(part))
                    button(
                            p.name(t) + " · 通过与释放",
                            () -> {
                                select(part);
                            });
                else button(p.name(t), () -> select(t));
            }
            if (w.block()) {
                for (String prev : p.plan.next(id, false))
                    button("后方 " + p.name(prev), () -> select(prev));
                for (String next : p.plan.next(id, true))
                    button("前方 " + p.name(next), () -> select(next));
            } else button("查看冲突", this::conflicts);
            return;
        }
        switch (d.kind()) {
            case SIGNAL -> {
                if (p.plan.external.contains(id)) label("邻端信号机 · 只读");

                for (var route : p.plan.ways.values())
                    if ((route.block() || p.enabledRoutes.contains(route.id()))
                            && route.from().equals(id))
                        button(p.name(route.id()), () -> select(route.id()));
            }
            case POINTS -> {
                label("定位走向");
                var choices = p.plan.arms.get(id);
                if (!choices.isEmpty())
                    options(
                            choices,
                            p.normal(id),
                            arm ->
                                    p.plan.machineSlots.containsKey(id)
                                            ? p.bladeName(id, arm)
                                            : p.name(
                                                    p.plan.ways.values().stream()
                                                            .filter(
                                                                    a ->
                                                                            arm.equals(
                                                                                    a.points()
                                                                                            .get(
                                                                                                    id)))
                                                            .findFirst()
                                                            .orElseThrow()
                                                            .id()),
                            arm -> edit(() -> DesignOperations.setNormal(p, id, arm)));
                var value = p.edits.frog.getOrDefault(id, 0);
                button(
                        "辙叉号数 · " + (value == 0 ? "未填" : value),
                        () ->
                                prompt(
                                        "辙叉号数",
                                        value == 0 ? "" : String.valueOf(value),
                                        text -> {
                                            if (!text.matches("[0-9]{1,3}"))
                                                throw new IllegalArgumentException("请输入道岔号数");
                                            edit(
                                                    () ->
                                                            p.edits.frog.put(
                                                                    id, Integer.parseInt(text)));
                                        }));
            }
            case SIGNAL_SECTION -> {
                label("拖入绝缘区段 · " + p.members(id).size() + " 段");
                for (var track : p.members(id))
                    button("移除 " + p.name(track), () -> edit(() -> p.member(id, track)));
            }
            case TRACK -> {
                var section = p.sectionOf.get(id);
                if (section != null) button("发码 · " + p.name(section), () -> select(section));
                for (String joint : p.plan.joints(id))
                    button("边界 " + p.name(joint), () -> select(joint));
            }
            case JOINT -> {
                for (String t : p.plan.of(Kind.TRACK))
                    if (p.plan.joints(t).contains(id)) button(p.name(t), () -> select(t));
            }
            case BUTTON, COMBINATION -> {}
            default -> {
                if (p.edits.groups.containsKey(id)) {
                    label("点击加入或移除成员");
                    for (var member : p.eligible(id))
                        button(
                                (p.members(id).contains(member) ? "[√] " : "[  ] ")
                                        + p.name(member),
                                () -> edit(() -> p.member(id, member)));
                } else
                    for (var member : p.members(id)) button(p.name(member), () -> select(member));
            }
        }
    }

    void conflicts() {
        var p = project;
        var id = selected;
        inspector.clearAllScrollViewChildren();
        backToRoute.setDisplay(true);
        inspector.verticalScroller.setValue(0f);
        var conflicts = p.conflicts(id);
        if (conflicts.isEmpty()) label("无冲突");
        conflicts.forEach(
                (to, why) -> {
                    label(p.name(to));
                    for (String reason : why) label("  " + reason);
                });
        var choices = p.enabledRoutes.stream().filter(a -> !a.equals(id)).toList();
        if (!choices.isEmpty()) {
            label("整条敌对 · 点击切换");
            options(
                    choices,
                    "",
                    a ->
                            p.name(a)
                                    + (p.edits.enemies.contains(InterlockingProject.pair(a, id))
                                            ? " √"
                                            : ""),
                    a -> edit(() -> p.enemy(id, a)));
        }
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
        attempt(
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
}
