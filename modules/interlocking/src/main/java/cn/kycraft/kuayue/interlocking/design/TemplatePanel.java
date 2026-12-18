package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.DesignMenu.Operation.*;

import cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.Kind;

import com.lowdragmc.lowdraglib2.gui.texture.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.Consumer;

/** The library is shared by the station and every open template document. */
final class TemplatePanel {
    static final String BUILTIN = "内置库", PERSONAL = "个人库", PROJECT = "工程库", EXCHANGE = "交换文件";
    private final DesignLayout ui;
    private TemplateShelf items;
    private final Selector<String> source = new Selector<>(), category = new Selector<>();
    private TemplateLibrary.Catalog catalog = TemplateLibrary.Catalog.empty();
    private String filter = "", chosen = "";
    private boolean preview;
    boolean running;
    private DesignWorkspace.Document pending;

    TemplatePanel(DesignLayout ui) {
        this.ui = ui;
    }

    static UIElement row() {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2).height(17));
    }

    Button action(String text, Runnable fn) {
        var b = new Button().setText(text, false).setOnClick(e -> ui.attempt(fn));
        b.layout(l -> l.flex(1).height(16));
        return b;
    }

    void install() {
        var panel = ui.root.resources;
        items =
                new TemplateShelf(
                        pack -> {
                            chosen = pack.root();
                            preview = true;
                            ui.dirtyInspector = true;
                        },
                        pack -> ui.attempt(() -> open(pack, source.getValue())),
                        this::menu);
        panel.layout(l -> l.paddingAll(3).gapAll(2));
        var header = row();
        source.setCandidates(List.of(BUILTIN, PERSONAL, PROJECT, EXCHANGE))
                .setSelected(BUILTIN, false)
                .setOnValueChanged(
                        v -> {
                            category.setSelected("全部分类", false);
                            chosen = "";
                            preview = false;
                            refresh();
                        });
        category.setSelected("全部分类", false).setOnValueChanged(v -> refresh());
        var search = new TextField().textFieldStyle(s -> s.placeholder(Component.literal("搜索模板")));
        search.setTextResponder(
                s -> {
                    filter = s.strip().toLowerCase(Locale.ROOT);
                    refresh();
                });
        header.addChildren(
                TreeIcons.icon(TreeIcons.texture("library"), 16),
                source.layout(l -> l.width(78)),
                category.layout(l -> l.width(83)),
                search.layout(l -> l.flex(2)),
                action("＋ 新建", this::create).layout(l -> l.flex(0).flexBasis(56).minWidth(56)),
                action("刷新", this::reload).layout(l -> l.flex(0).flexBasis(42).minWidth(42)));
        panel.addChildren(header, items.layout(l -> l.flex(1).widthPercent(100)));
        refresh();
    }

    InterlockingProject station() {
        return ui.root.home.data();
    }

    Collection<Pack> builtins() {
        return catalog.builtin().values();
    }

    private Map<String, Pack> entries() {
        return switch (source.getValue()) {
            case PERSONAL -> catalog.personal();
            case EXCHANGE -> catalog.exchange();
            case PROJECT -> {
                Map<String, Pack> entries = new LinkedHashMap<>();
                if (station() != null) {
                    var lib = station().edits.templates;
                    for (String id : lib.keySet()) entries.put(id, collect(id, lib));
                }
                yield entries;
            }
            default -> catalog.builtin();
        };
    }

    private void send(DesignMenu.Operation op, String name, byte[] data) {
        if (ui.busy()) throw new IllegalArgumentException("请等待当前操作完成");
        DesignMenu.send(ui.player, op, name, data);
        ui.waiting = true;
    }

    void reload() {
        ui.attempt(() -> send(LIBRARY, "", new byte[0]));
    }

    void received(DesignMenu.Snapshot result) {
        if (result.catalog() != null) {
            catalog = result.catalog();
            preview = false;
        }
        if (pending != null && result.stored()) {
            if (pending == ui.root.current) ui.modified(false);
            else pending.session.modified(false);
            source.setSelected(PERSONAL, false);
            chosen = pending.data().edits.draft.uuid;
        }
        pending = null;
    }

    void refreshMap() {
        if (ui.root.current.map != null && ui.project != null) ui.root.current.map.rebuild();
    }

    void refresh() {
        var packs = entries();
        var classes = new LinkedHashSet<String>();
        classes.add("全部分类");
        packs.values().forEach(p -> classes.add(p.main().category));
        var c = category.getValue();
        category.setCandidates(List.copyOf(classes))
                .setSelected(classes.contains(c) ? c : "全部分类", false);
        var visible = new ArrayList<Pack>();
        for (var pack : packs.values()) {
            var t = pack.main();
            if (!category.getValue().equals("全部分类") && !category.getValue().equals(t.category))
                continue;
            if ((t.id + " " + t.name + " " + t.category).toLowerCase(Locale.ROOT).contains(filter))
                visible.add(pack);
        }
        items.show(visible, chosen);
    }

    void clearPreview() {
        preview = false;
    }

    boolean showPreview() {
        if (!preview) return false;
        var pack = entries().get(chosen);
        if (pack == null) return false;
        var t = pack.main();
        ui.heading.setText(Component.literal(t.name + " · " + source.getValue()));
        ui.label(t.id + "  /  " + t.category);
        if (!t.description.isBlank()) ui.label(t.description);
        ui.label("输入 " + t.inputs.size() + "   成员 " + t.definitions.size());
        t.roles.values().forEach(r -> ui.label(r.id() + "   " + r.name() + " · " + r.kind().title));
        ui.button("打开模板", () -> open(pack, source.getValue()));
        ui.button(
                "返回对象",
                () -> {
                    preview = false;
                    ui.dirtyInspector = true;
                });
        return true;
    }

    private void menu(com.lowdragmc.lowdraglib2.gui.ui.event.UIEvent e, Pack pack) {
        String src = source.getValue();
        var m =
                TreeBuilder.Menu.start()
                        .leaf("打开模板", () -> ui.attempt(() -> open(pack, src)))
                        .leaf("复制到个人库", () -> copy(pack))
                        .leaf(
                                "导出到交换文件",
                                () ->
                                        ui.attempt(
                                                () ->
                                                        send(
                                                                EXPORT_TEMPLATE,
                                                                "",
                                                                TemplateLibrary.encode(pack))));
        if (EXCHANGE.equals(src))
            m.leaf(
                    "导入个人库",
                    () -> ui.attempt(() -> send(STORE_TEMPLATE, "", TemplateLibrary.encode(pack))));
        if (station() != null) {
            if (!PROJECT.equals(src)) m.leaf("导入或更新工程库", () -> ui.attempt(() -> publish(pack)));
        }
        if (ui.root.current.map != null && !ui.readOnly()) {
            m.leaf("从公开成员创建引用接口", () -> ui.attempt(() -> addSignature(pack.main())));
            m.leaf("添加为子组合", () -> ui.attempt(() -> role(pack, 0, 0)));
            if (ui.project.edits.draft.roles.values().stream()
                    .anyMatch(r -> r.template().equals(pack.root())))
                m.leaf("更新当前模板中的子组合", () -> ui.attempt(() -> refreshChild(pack)));
        }
        if (PERSONAL.equals(src) || PROJECT.equals(src)) {
            m.leaf(
                    "重命名",
                    () ->
                            ui.prompt(
                                    "模板名称",
                                    pack.main().name,
                                    name -> {
                                        var t = pack.main().copy();
                                        t.name = name;
                                        var store = new LinkedHashMap<>(pack.templates());
                                        store.put(t.uuid, t);
                                        var renamed = collect(t.uuid, store);
                                        if (PROJECT.equals(src)) publish(renamed);
                                        else
                                            send(
                                                    STORE_TEMPLATE,
                                                    "",
                                                    TemplateLibrary.encode(renamed));
                                    }));
            m.leaf(
                    "删除",
                    () ->
                            ui.confirm(
                                    "删除模板「" + pack.main().name + "」？",
                                    () -> {
                                        if (PERSONAL.equals(src))
                                            send(DELETE_TEMPLATE, pack.root(), new byte[0]);
                                        else {
                                            var p = station();
                                            if (p.edits.instances.values().stream()
                                                            .anyMatch(
                                                                    i ->
                                                                            i.template()
                                                                                    .equals(
                                                                                            pack
                                                                                                    .root()))
                                                    || p.edits.templates.values().stream()
                                                            .flatMap(t -> t.roles.values().stream())
                                                            .anyMatch(
                                                                    r ->
                                                                            r.template()
                                                                                    .equals(
                                                                                            pack
                                                                                                    .root())))
                                                throw new IllegalArgumentException("模板仍被引用");
                                            ui.root.openDocument(ui.root.home);
                                            ui.edit(() -> p.edits.templates.remove(pack.root()));
                                        }
                                    }));
        }
        ui.browser.menu(e, m);
    }

    private void refreshChild(Pack pack) {
        var edits = ui.project.edits;
        var next = new LinkedHashMap<>(edits.templates);
        pack.checked()
                .templates()
                .forEach(
                        (id, t) -> {
                            if (id.equals(pack.root()) || !next.containsKey(id))
                                next.put(id, t.copy());
                        });
        next.put(edits.draft.uuid, edits.draft);
        var checked = collect(edits.draft.uuid, next);
        ui.edit(
                () -> {
                    edits.templates.clear();
                    checked.templates()
                            .forEach(
                                    (id, t) -> {
                                        if (!id.equals(checked.root())) edits.templates.put(id, t);
                                    });
                });
        ui.status("已更新子组合 " + pack.main().name);
    }

    void create() {
        ui.prompt(
                "新建组合模板",
                "",
                name -> {
                    var t = new CombinationTemplate();
                    t.id = "C" + (catalog.personal().size() + 1);
                    t.name = name;
                    open(collect(t.uuid, Map.of(t.uuid, t)), PERSONAL);
                    ui.modified(true);
                });
    }

    private void copy(Pack pack) {
        ui.prompt(
                "复制到个人库",
                pack.main().name + " 副本",
                name -> {
                    open(pack.duplicate(name), PERSONAL);
                    ui.modified(true);
                    save(false);
                });
    }

    void openNested(String id) {
        var current = ui.root.current;
        if (current.map == null) return;
        open(collect(id, ui.project.edits.templates), current.source);
    }

    void open(Pack pk, String src) {
        if (ui.busy()) return;
        preview = false;
        var root = ui.root;
        for (var d : root.documents)
            if (d.map != null
                    && src.equals(d.source)
                    && d.data().edits.draft.uuid.equals(pk.root())) {
                root.openDocument(d);
                return;
            }
        var doc = root.new Document(CombinationTemplate.edit(pk), src);
        root.documents.add(doc);
        root.openDocument(doc);
    }

    void save(boolean as) {
        ui.attempt(
                () -> {
                    if (ui.flow != null) ui.flow.sync();
                    var d = ui.root.current;
                    var pack = CombinationTemplate.export(ui.project);
                    if (as || BUILTIN.equals(d.source) || EXCHANGE.equals(d.source)) {
                        copy(pack);
                    } else if (PROJECT.equals(d.source)) {
                        publish(pack, d);
                    } else {
                        send(STORE_TEMPLATE, "", TemplateLibrary.encode(pack));
                        pending = d;
                    }
                });
    }

    private void publish(Pack pack) {
        publish(pack, null);
    }

    private void publish(Pack pack, DesignWorkspace.Document document) {
        if (station() == null) throw new IllegalArgumentException("请先打开站场");
        var root = ui.root;
        root.openDocument(root.home);
        ui.edit(() -> ui.project.combinations.update(pack, Map.of()));
        ui.wiring.choices();
        if (document != null) document.session.modified(false);
        source.setSelected(PROJECT, false);
        chosen = pack.root();
        refresh();
        ui.status("已更新工程库，请保存工程");
    }

    void addSignature(CombinationTemplate sample) {
        var t = ui.project.edits.draft;
        ui.prompt(
                "引用角色 ID",
                sample == null ? "peer" : sample.id,
                key -> {
                    if (t.roles.values().stream().anyMatch(r -> r.id().equals(key)))
                        throw new IllegalArgumentException("角色 ID 重复");
                    String[] role = {""};
                    int n = t.roles.size();
                    ui.edit(
                            () ->
                                    role[0] =
                                            t.addInterface(
                                                    new Role(
                                                            key,
                                                            sample == null ? key : sample.name,
                                                            Kind.COMBINATION,
                                                            "",
                                                            22 + n % 2 * 205,
                                                            148 + n / 2 * 100),
                                                    sample == null
                                                            ? new CombinationInterface()
                                                            : CombinationInterface.sample(sample)));
                    ui.select(role[0]);
                    ui.root.open(null);
                    refreshMap();
                });
    }

    void role(Pack pack, int x, int y) {
        var p = ui.project;
        if (p == null || p.edits.draft == null) return;
        if (ui.readOnly()) {
            ui.status("请先复制到个人库");
            return;
        }
        var t = p.edits.draft;
        var d = new SelectorDialog("添加角色");
        var kinds =
                Arrays.stream(Kind.values())
                        .filter(k -> k != Kind.COMBINATION && k != Kind.BUS)
                        .toList();
        var type =
                d.<String>selector()
                        .setCandidates(kinds.stream().map(k -> k.title).toList())
                        .setSelected(Kind.POINTS.title, false);
        if (pack == null) d.addContent(type.layout(l -> l.widthPercent(100)));
        else d.addContent(new Label().setText(Component.literal("组合 · " + pack.main().name)));
        int n = t.roles.size();
        String next = "R" + (n + 1);
        while (t.roles.values().stream().map(Role::id).toList().contains(next)) next += "a";
        var id = new TextField().setText(next, false);
        var name =
                new TextField().setText(pack == null ? "角色 " + (n + 1) : pack.main().name, false);
        d.addContent(new Label().setText(Component.literal("角色 ID")));
        d.addContent(id.layout(l -> l.widthPercent(100)));
        d.addContent(new Label().setText(Component.literal("名称")));
        d.addContent(name.layout(l -> l.widthPercent(100)));
        d.addButton(
                action(
                        "添加",
                        () -> {
                            var k =
                                    pack == null
                                            ? kinds.stream()
                                                    .filter(v -> v.title.equals(type.getValue()))
                                                    .findFirst()
                                                    .orElseThrow()
                                            : Kind.COMBINATION;
                            var r =
                                    new Role(
                                            DesignLayout.required(id),
                                            DesignLayout.required(name),
                                            k,
                                            pack == null ? "" : pack.root(),
                                            x == 0 ? 22 + (n % 2) * 205 : Math.max(0, x),
                                            y == 0 ? 148 + (n / 2) * 100 : Math.max(94, y));
                            if (t.roles.values().stream().anyMatch(a -> a.id().equals(r.id())))
                                throw new IllegalArgumentException("角色 ID 重复");
                            if (pack != null && pack.templates().containsKey(t.uuid))
                                throw new IllegalArgumentException("模板循环嵌套");
                            String role = UUID.randomUUID().toString();
                            ui.edit(
                                    () -> {
                                        if (pack != null)
                                            pack.templates()
                                                    .forEach(
                                                            (key, v) ->
                                                                    p.edits.templates.putIfAbsent(
                                                                            key, v.copy()));
                                        t.roles.put(role, r);
                                    });
                            d.close();
                            ui.select(role);
                            ui.root.open(null);
                            refreshMap();
                            ui.root.current.map.center();
                        }));
        d.addButton(action("取消", d::close));
        d.show(ui.root);
    }

    void inspect() {
        var p = ui.project;
        String key = ui.selected;
        if (p.edits.draft != null) {
            var t = p.edits.draft;
            if (ui.readOnly()) {
                ui.label("只读 · " + t.name);
                ui.button("复制到个人库", () -> copy(CombinationTemplate.export(p)));
            } else if (key.equals(SELF)) {
                property("模板 ID", t.id, v -> t.id = v);
                property("模板名称", t.name, v -> t.name = v);
                property("分类", t.category, v -> t.category = v);
                property("说明", t.description, v -> t.description = v);
                ui.button("＋ 添加角色", () -> role(null, 0, 0));
                ui.button("＋ 引用接口", () -> addSignature(null));
            } else {
                var r = t.roles.get(key);
                if (r == null) return;
                ui.label("角色 · " + r.kind().title);
                ui.wiring.role(t, key, r);
                property(
                        "ID",
                        r.id(),
                        v -> {
                            if (t.roles.values().stream().anyMatch(a -> a.id().equals(v)))
                                throw new IllegalArgumentException("重复 ID");
                            t.roles.put(
                                    key,
                                    new Role(v, r.name(), r.kind(), r.template(), r.x(), r.y()));
                        });
                property(
                        "名称",
                        r.name(),
                        v ->
                                t.roles.put(
                                        key,
                                        new Role(r.id(), v, r.kind(), r.template(), r.x(), r.y())));
                ui.button(
                        "移除角色",
                        () -> {
                            ui.select(SELF);
                            ui.edit(
                                    () -> {
                                        t.roles.remove(key);
                                        t.samples.remove(key);
                                        if (t.master.equals(key)) t.master = "";
                                        t.searches.remove(key);
                                        t.opposite.remove(key);
                                        t.interfaces.remove(key);
                                        if (t.parentRole.equals(key)) t.parentRole = "";
                                        p.edits
                                                .graphs
                                                .keySet()
                                                .removeIf(
                                                        path ->
                                                                path.startsWith(key + "/")
                                                                        || path.equals(
                                                                                SELF
                                                                                        + "/"
                                                                                        + binding(
                                                                                                key)));
                                        p.edits
                                                .inputs
                                                .keySet()
                                                .removeIf(path -> path.startsWith(key + "/"));
                                        p.edits
                                                .definitions
                                                .keySet()
                                                .removeIf(path -> path.startsWith(key + "/"));
                                    });
                        });
            }
        }
        var controller = p.combinations.controllers.get(key);
        if (p.edits.draft == null && controller != null) {
            ui.button("接管 · " + p.name(controller.owner()), () -> ui.select(controller.owner()));
            ui.button("解除接管 Detach", () -> ui.edit(() -> p.combinations.detach(key)));
        }
        var instance = p.combinations.instances.get(key);
        if (instance == null) return;
        var t = p.combinations.template(instance.template());
        if (p.edits.draft == null) {
            if (p.edits.detachedOutputs.contains(key))
                ui.button("恢复宿主输出", () -> ui.edit(() -> p.edits.detachedOutputs.remove(key)));
            ui.button("模板 · " + t.name, () -> open(collect(t.uuid, p.edits.templates), PROJECT));
        } else if (!key.equals(SELF)) {
            ui.button("打开子模板", () -> openNested(t.uuid));
            return;
        }
        instance.children()
                .forEach(
                        (slot, ref) -> {
                            var r = t.roles.get(slot);
                            if (p.edits.draft != null || p.objects.containsKey(ref.target()))
                                ui.button(
                                        r.id() + " · " + p.name(ref.target()),
                                        () -> ui.select(ref.target()));
                            var page = new InterlockingProject.Page(key, binding(slot));
                            if (p.definition(page) != null)
                                ui.button(r.id() + " · 输入绑定", () -> ui.openPage(page));
                        });
    }

    void property(String label, String text, Consumer<String> fn) {
        var line = row();
        line.addChild(
                new Label()
                        .setText(Component.literal(label))
                        .layout(l -> l.width(55).paddingTop(3)));
        line.addChild(
                ui.browser.field(text, v -> ui.edit(() -> fn.accept(v))).layout(l -> l.flex(1)));
        ui.row(ui.inspector, line, 18);
    }

    void drop(Pack pack, String folder) {
        if (ui.project == null) throw new IllegalArgumentException("请先打开工程");
        if (ui.project.edits.draft != null) {
            role(pack, 0, 0);
            return;
        }
        var p = ui.project;
        ui.edit(
                () -> {
                    String id = p.combinations.create(pack, folder);
                    ui.browser.reveal(id);
                    ui.browser.unfold(id);
                    ui.select(id);
                });
        ui.status("将对象拖到 [待绑定]，按住 Ctrl 拖放为引用");
    }
}
