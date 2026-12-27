package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import com.lowdragmc.lowdraglib2.gui.texture.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.network.chat.Component;

import org.joml.Vector2f;

import java.util.*;
import java.util.function.*;

final class ObjectBrowser {
    private final DesignLayout ui;
    final UIElement panel = new UIElement();
    final Set<String> expanded = new HashSet<>();
    ObjectTree active;

    private void draggable(UIElement row, Page page) {
        if (ui.root.drawing == null || ui.root.drawing.circuit == null) return;
        boolean[] held = {false};
        row.addEventListener(UIEvents.MOUSE_DOWN, e -> held[0] = e.button == 0, true);
        row.addEventListener(UIEvents.MOUSE_UP, e -> held[0] = false, true);
        row.addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    if (held[0] && row.isMouseDown(0))
                        row.startDrag(
                                page,
                                new TextTexture(ui.project.portName(page.owner(), page.member())));
                    held[0] = false;
                },
                true);
    }

    private String pendingReveal = "";
    boolean folders, states, showHidden, showInputs;

    ObjectBrowser(DesignLayout ui) {
        this.ui = ui;
        reset();
    }

    void reset() {
        expanded.clear();
        expanded.add(Kind.AREA.name());
        expanded.add(Kind.COMBINATION.name());
        expanded.add(Kind.BUS.name());
        expanded.add(Kind.SIGNAL_SECTION.name());
        expanded.add(Kind.POINTS.name());
        if (!folders) expanded.add("");
        if (ui.project != null) expanded.addAll(ui.project.edits.folders.keySet());
        pendingReveal = "";
        ui.hovered = "";
        states = false;
        showInputs = false;
        showHidden = false;
    }

    void expand(Kind kind) {
        folders = false;
        ui.dropdown.setSelected("按类型分类", false);
        expanded.add(kind.name());
    }

    void install(UIElement nav) {
        nav.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button == 1 && ui.project != null && ui.project.edits.draft == null)
                        menu(e, creation(""));
                });
        ui.tree.addEventListener(
                UIEvents.DRAG_PERFORM,
                e -> {
                    if (e.dragHandler.draggingObject instanceof CombinationTemplate.Pack pack) {
                        e.stopPropagation();
                        ui.attempt(() -> ui.library.drop(pack, ""));
                    }
                });
        ui.root.details.addChild(panel.layout(l -> l.flex(1.25f).gapAll(2).widthPercent(100)));
    }

    TreeBuilder.Menu creation(String folder) {
        return TreeBuilder.Menu.start()
                .leaf("新建总线", ui.wiring::create)
                .leaf(
                        "新建组合",
                        () ->
                                ui.prompt(
                                        "新建组合",
                                        "",
                                        name -> {
                                            String[] added = {""};
                                            ui.edit(() -> {
                                                added[0] = ui.project.addGroup(Kind.COMBINATION, name);
                                                if (!folder.isEmpty()) ui.project.edits.placement.put(added[0], folder);
                                            });
                                            var id = added[0];
                                            expanded.add(
                                                    folders ? folder : Kind.COMBINATION.name());
                                            ui.select(id);
                                        }))
                .leaf(
                        "新建信号区段",
                        () ->
                                ui.prompt(
                                        "信号区段名称",
                                        "",
                                        name -> {
                                            String[] added = {""};
                                            ui.edit(() -> {
                                                added[0] = ui.project.addGroup(Kind.SIGNAL_SECTION, name);
                                                if (!folder.isEmpty()) ui.project.edits.placement.put(added[0], folder);
                                            });
                                            String section = added[0];
                                            unfold(section);
                                            ui.select(section);
                                        }))
                .leaf("新建分组", this::newFolder);
    }

    void newFolder() {
        ui.prompt(
                "新建分组",
                "",
                name ->
                        ui.edit(
                                () -> {
                                    folders = true;
                                    ui.dropdown.setSelected("按组分类", false);
                                    expanded.add(ui.project.folder(name));
                                }));
    }

    void menu(UIEvent e, TreeBuilder.Menu items) {
        e.stopPropagation();
        var root = ui.root.getModularUI().ui.rootElement;
        var pos = root.worldToLocalLayoutOffset(new Vector2f(e.x, e.y));
        root.addChild(
                new Menu<>(items.build(), TreeBuilder.Menu::uiProvider)
                        .setHoverTextureProvider(TreeBuilder.Menu::hoverTextureProvider)
                        .setOnNodeClicked(TreeBuilder.Menu::handle)
                        .layout(l -> l.left(pos.x).top(pos.y)));
    }

    record Drag(List<String> ids) {}

    String group(String id) {
        var p = ui.project;
        return folders
                ? p.edits.placement.getOrDefault(id, "")
                : p.partWays.containsKey(id) ? "PART" : p.objects.get(id).kind().name();
    }

    void unfold(String id) {
        expanded.add("object/" + id);
    }

    void reveal(String id) {
        pendingReveal = id;
        if (ui.project.edits.draft != null) {
            unfold(CombinationTemplate.SELF);
            return;
        }
        if (folders) {
            for (String owner = ObjectTree.parent(ui.project, id);
                    owner != null;
                    owner = ObjectTree.parent(ui.project, id)) {
                unfold(owner);
                id = owner;
            }
        }
        expanded.add(group(id));
    }

    private boolean mapHovered() {
        var drawing = ui.root.drawing;
        return drawing == null
                ? ui.canvas.isSelfOrChildHover()
                : drawing.map != null && drawing.map.isSelfOrChildHover();
    }

    void tree() {
        if (!mapHovered()) ui.hovered = "";
        active = new ObjectTree(ui, this);
        ui.tree.addScrollViewChild(active);
    }

    void place(String id, String key) {
        ui.edit(
                () -> {
                    if (key.isEmpty()) ui.project.edits.placement.remove(id);
                    else ui.project.edits.placement.put(id, key);
                    expanded.add(key);
                });
    }

    private float previousHeight;

    void highlight() {
        float now = ui.tree.viewPort.getContentHeight();
        if (now > 0 && Math.abs(previousHeight - now) >= 1) {
            previousHeight = now;
            if (pendingReveal.isEmpty()) pendingReveal = ui.desk.preview() ? ui.desk.focused() : ui.selected;
        }
        var mod = ui.tree.getModularUI();
        if (active != null
                && mod != null
                && ui.tree.isSelfOrChildHover()
                && mod.getDragHandler().isDragging()) {
            var viewport = ui.tree.viewPort;
            float height = viewport.getContentHeight(),
                    span = ui.tree.getContainerHeight() - height;
            float y =
                    viewport.getLocalMouse(mod.getLastMouseX(), mod.getLastMouseY()).y
                            - viewport.getContentY();
            if (span > 0 && (y < 12 || y > height - 12)) {
                var scroll = ui.tree.verticalScroller;
                scroll.setValue(Math.clamp(scroll.getValue() + (y < 12 ? -9 : 9) / span, 0f, 1f));
            }
        }
        if (active == null || pendingReveal.isEmpty() || ui.dirtyTree) return;
        if (revealRow(ui.tree, active.find(pendingReveal))) pendingReveal = "";
    }

    // Compatible with LDLib versions before ScrollerView.scrollToChildDelayed.
    static boolean revealRow(ScrollerView list, UIElement item) {
        if (item == null || !list.isAncestorOf(item)) return true;
        var viewport = list.viewPort;
        float height = viewport.getContentHeight();
        if (item.getSizeHeight() <= 0 || height <= 0) return false;
        float span = list.getContainerHeight() - height;
        if (span > 0 && (item.getPositionY() < viewport.getContentY()
                || item.getPositionY() + item.getSizeHeight() > viewport.getContentY() + height))
            list.verticalScroller.setValue(Math.clamp((item.getPositionY() - list.viewContainer.getPositionY()
                    - (height - item.getSizeHeight()) / 2) / span, 0f, 1f));
        return true;
    }

    private UIElement horizontal() {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).height(16).gapAll(1));
    }

    TextField field(String value, Consumer<String> apply) {
        return field(value, false, apply);
    }

    TextField field(String value, boolean optional, Consumer<String> apply) {
        var text = new TextField().setText(value, false);
        text.addEventListener(
                UIEvents.BLUR,
                e -> {
                    var next = text.getValue().strip();
                    if (!next.equals(value)) {
                        text.setValue(value, false);
                        if (optional || !next.isBlank())
                            ui.attempt(
                                    () -> {
                                        apply.accept(next);
                                        text.setValue(next, false);
                                    });
                    }
                });
        return text;
    }

    void basic() {
        var p = ui.project;
        String owner = ui.selected;
        if (p.plan.external.contains(owner) || p.edits.draft != null) return;
        var header = horizontal();
        header.addChild(new Label().setText(Component.literal(" ID")).layout(l -> l.flex(1)));
        header.addChild(new Label().setText(Component.literal("名称")).layout(l -> l.flex(1.5f)));
        ui.row(ui.inspector, header, 13);
        var row = horizontal();
        row.addChild(
                field(
                                p.identifier(owner),
                                v -> {
                                    if (p.objects.keySet().stream()
                                            .anyMatch(
                                                    k ->
                                                            !k.equals(owner)
                                                                    && p.identifier(k).equals(v)))
                                        throw new IllegalArgumentException("重复 ID");
                                    ui.edit(() -> p.edits.ids.put(owner, v));
                                })
                        .layout(l -> l.flex(1)));
        row.addChild(
                field(p.name(owner), v -> ui.edit(() -> p.edits.names.put(owner, v)))
                        .layout(l -> l.flex(1.5f)));
        ui.row(ui.inspector, row, 17);
        if (!p.edits.folders.isEmpty()) {
            var names = new ArrayList<>(p.edits.folders.keySet());
            names.add("");
            ui.options(
                    names,
                    p.edits.placement.getOrDefault(owner, ""),
                    k -> p.edits.folders.getOrDefault(k, "未分组"),
                    key -> place(owner, key));
        }
    }

    private UIElement tab(boolean state) {
        var b =
                new Button()
                        .setText(state ? "State" : "Attribute", false)
                        .setOnClick(
                                e -> {
                                    showInputs = false;
                                    states = state;
                                    ui.dirtyInspector = true;
                                });
        if (!showInputs && states == state)
            b.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0xff38617c)));
        return b.layout(l -> l.flex(1).height(16));
    }

    private UIElement icon(IGuiTexture texture, String label, Runnable run) {
        return new Button()
                .noText()
                .addPreIcon(texture)
                .setOnClick(e -> ui.attempt(run))
                .layout(l -> l.width(16).height(16))
                .style(s -> s.tooltips(Component.literal(label)));
    }

    void table() {
        var p = ui.project;
        String owner = ui.selected;
        if (p.plan.external.contains(owner)) return;
        panel.clearAllChildren();
        panel.setDisplay(true);
        var in =
                new Button()
                        .setText("Input", false)
                        .setOnClick(
                                e -> {
                                    showInputs = true;
                                    ui.dirtyInspector = true;
                                });
        if (showInputs) in.buttonStyle(s -> s.baseTexture(new ColorRectTexture(0xff38617c)));
        panel.addChild(
                horizontal()
                        .addChildren(in.layout(l -> l.flex(1).height(16)), tab(false), tab(true)));
        var tools = horizontal();
        boolean editable = !ui.readOnly() && p.combinations.canEdit(new Page(owner, ""));
        if (editable)
            tools.addChild(
                    new Button()
                            .setText("+ 创建", false)
                            .setOnClick(
                                    e -> {
                                        if (showInputs) input(null);
                                        else create(states);
                                    })
                            .layout(l -> l.flex(1)));
        tools.addChild(
                new Toggle()
                        .setText("显示隐藏", false)
                        .setOn(showHidden, false)
                        .setOnToggleChanged(
                                v -> {
                                    showHidden = v;
                                    ui.dirtyInspector = true;
                                })
                        .layout(l -> l.width(67)));
        panel.addChild(tools);
        var list = new ScrollerView();
        panel.addChild(list.layout(l -> l.flex(1).widthPercent(100)));
        var header = horizontal();
        header.addChild(new Label().setText(Component.literal(" ID")).layout(l -> l.flex(1)));
        header.addChild(new Label().setText(Component.literal("名称")).layout(l -> l.flex(1.3f)));
        header.addChild(new Label().setText(Component.literal("引用  编辑")).layout(l -> l.width(43)));
        ui.row(list, header, 14);
        if (showInputs) {
            p.combinations
                    .pins(owner)
                    .forEach(
                            (k, v) -> {
                                if (v.hidden() && !showHidden) return;
                                var item = horizontal();
                                item.addChild(
                                        new Label()
                                                .setText(Component.literal(v.id()))
                                                .layout(l -> l.flex(1).paddingTop(3)));
                                item.addChild(
                                        new Label()
                                                .setText(
                                                        Component.literal(
                                                                v.name()
                                                                        + " · "
                                                                        + (v.all() ? "AND" : "OR")))
                                                .layout(l -> l.flex(1.3f).paddingTop(3)));
                                draggable(item, new Page(owner, k));
                                item.addChild(icon(Icons.EYE, "查看引用", () -> ui.references(k)));
                                if (editable && p.combinations.canEdit(new Page(owner, k)))
                                    item.addChild(icon(Icons.EDIT_ON, "编辑输入", () -> input(k)));
                                ui.row(list, item, 17);
                            });
            for (var name : p.inputs(owner)) {
                var row = horizontal();
                row.addChild(
                        new Label()
                                .setText(Component.literal(name + " · 只读"))
                                .layout(l -> l.flex(1).paddingTop(3)));
                draggable(row, new Page(owner, name));
                row.addChild(icon(Icons.EYE, "查看引用", () -> ui.references(name)));
                ui.row(list, row, 17);
            }
            return;
        }
        for (var m : p.fields(owner)) {
            if (m.type() == LogicGraph.Op.BIND) continue;
            if (states != m.state() || m.hidden() && !showHidden) continue;
            var key = new Page(owner, m.key());
            var row = horizontal();
            if (!m.device()) draggable(row, key);
            boolean writable = editable && p.combinations.canEdit(key);
            if (!writable)
                row.addChild(
                        new Label()
                                .setText(Component.literal(m.id()))
                                .layout(l -> l.flex(1).paddingTop(3)));
            else if (m.device())
                row.addChild(
                        new Label()
                                .setText(Component.literal(" output"))
                                .layout(l -> l.flex(1).paddingTop(3)));
            else
                row.addChild(
                        field(m.id(), v -> ui.edit(() -> p.change(key, v, m.name(), m.hidden())))
                                .layout(l -> l.flex(1)));
            if (!writable)
                row.addChild(
                        new Label()
                                .setText(Component.literal(m.name()))
                                .layout(l -> l.flex(1.3f).paddingTop(3)));
            else
                row.addChild(
                        field(m.name(), v -> ui.edit(() -> p.change(key, m.id(), v, m.hidden())))
                                .layout(l -> l.flex(1.3f)));
            row.addChild(icon(Icons.EYE, "查看引用", () -> ui.references(m.key())));
            String origin = p.combinations.origin(key);
            row.addChild(icon(Icons.EDIT_ON, origin + " · " + m.name(), () -> ui.openPage(key)));
            if (origin.equals("接管") || origin.equals("模板"))
                row.style(
                        st ->
                                st.backgroundTexture(new ColorRectTexture(0xff314859))
                                        .tooltips(Component.literal(origin)));
            if (m.hidden())
                row.style(
                        s ->
                                s.backgroundTexture(new ColorRectTexture(0xff77542d))
                                        .tooltips(Component.literal("已隐藏")));
            if (writable && !m.device())
                row.addEventListener(
                        UIEvents.MOUSE_UP,
                        e -> {
                            if (e.button == 1)
                                menu(
                                        e,
                                        TreeBuilder.Menu.start()
                                                .leaf(
                                                        m.hidden() ? "恢复公开" : "隐藏",
                                                        () ->
                                                                ui.edit(
                                                                        () ->
                                                                                p.change(
                                                                                        key,
                                                                                        m.id(),
                                                                                        m.name(),
                                                                                        !m
                                                                                                .hidden())))
                                                .leaf("删除", () -> ui.edit(() -> p.delete(key))));
                        });
            ui.row(list, row, 17);
        }
    }

    void input(String key) {
        var p = ui.project;
        String owner = ui.selected;
        if (ui.readOnly() || !p.combinations.canEdit(new Page(owner, key == null ? "" : key))) {
            ui.status("当前对象只读");
            return;
        }
        var old = key == null ? null : p.combinations.pins(owner).get(key);
        var d = new SelectorDialog(old == null ? "新建 Input" : "编辑 Input");
        var id = new TextField().setText(old == null ? "" : old.id(), false);
        var name = new TextField().setText(old == null ? "" : old.name(), false);
        var merge =
                d.<String>selector()
                        .setCandidates(List.of("OR", "AND"))
                        .setSelected(old != null && old.all() ? "AND" : "OR", false);
        var initial =
                new Toggle().setText("无来源时为 1", false).setOn(old != null && old.initial(), false);
        var hidden = new Toggle().setText("隐藏", false).setOn(old != null && old.hidden(), false);
        d.addContent(new Label().setText(Component.literal("名称")));
        d.addContent(name.layout(l -> l.widthPercent(100)));
        d.addContent(new Label().setText(Component.literal("ID")));
        d.addContent(id.layout(l -> l.widthPercent(100)));
        d.addContent(merge.layout(l -> l.widthPercent(100)));
        d.addContent(initial);
        d.addContent(hidden);
        d.addButton(
                new Button()
                        .setText("保存", false)
                        .setOnClick(
                                e ->
                                        ui.attempt(
                                                () -> {
                                                    var pin =
                                                            new CombinationTemplate.Input(
                                                                    DesignLayout.required(id),
                                                                    DesignLayout.required(name),
                                                                    "AND".equals(merge.getValue()),
                                                                    initial.isOn(),
                                                                    hidden.isOn());
                                                    var page =
                                                            new Page(
                                                                    owner,
                                                                    key == null
                                                                            ? "#"
                                                                                    + UUID
                                                                                            .randomUUID()
                                                                            : key);
                                                    ui.edit(
                                                            () ->
                                                                    p.combinations.changeInput(
                                                                            page, pin));
                                                    d.close();
                                                })));
        if (old != null && p.edits.inputs.containsKey(new Page(owner, key).id()))
            d.addButton(
                    new Button()
                            .setText("移除", false)
                            .setOnClick(
                                    e -> {
                                        ui.edit(
                                                () ->
                                                        p.edits.inputs.remove(
                                                                new Page(owner, key).id()));
                                        d.close();
                                    }));
        d.addButton(new Button().setText("取消", false).setOnClick(e -> d.close()));
        d.show(ui.root);
    }

    void create(boolean state) {
        var owner = ui.selected;
        if (ui.project.plan.external.contains(owner)) {
            ui.status("邻端只读");
            return;
        }
        var d = new Dialog().setTitle(state ? "创建 State" : "创建 Attribute");
        var name = new TextField().textFieldStyle(s -> s.placeholder(Component.literal("请输入名称")));
        var id = new TextField().textFieldStyle(s -> s.placeholder(Component.literal("请输入 ID")));
        d.addContent(new Label().setText(Component.literal("名称")));
        d.addContent(name.layout(l -> l.widthPercent(100)));
        d.addContent(new Label().setText(Component.literal("ID")));
        d.addContent(id.layout(l -> l.widthPercent(100)));
        var error = new Label().setText(Component.empty());
        d.addContent(error);
        d.addButton(
                new Button()
                        .setText("创建", false)
                        .setOnClick(
                                e -> {
                                    try {
                                        String code = DesignLayout.required(id),
                                                title = DesignLayout.required(name);
                                        ui.edit(() -> ui.project.create(owner, code, title, state));
                                        showInputs = false;
                                        states = state;
                                        d.close();
                                    } catch (IllegalArgumentException ex) {
                                        error.setText(Component.literal(ex.getMessage()));
                                    }
                                }));
        d.addButton(new Button().setText("取消", false).setOnClick(e -> d.close()));
        d.show(ui.root);
    }
}
