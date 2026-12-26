package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;

import net.minecraft.network.chat.Component;

import java.util.*;

/** Commands common to the station document, combination templates and their circuit tabs. */
final class WiringPanel {
    final DesignLayout ui;

    WiringPanel(DesignLayout ui) {
        this.ui = ui;
    }

    void create() {
        ui.prompt(
                "新建总线",
                "6502",
                s -> {
                    String[] id = {""};
                    ui.edit(() -> id[0] = ui.project.bus.create(s));
                    ui.root.drawing(id[0], "");
                });
    }

    void menu(TreeBuilder.Menu m) {
        var p = ui.project;
        if (p.edits.draft == null) {
            m.leaf("新建总线", this::create);
            p.edits.buses.forEach(
                    (id, b) -> m.leaf("总线 · " + p.name(id), () -> ui.root.drawing(id, "")));
        }
        String owner = p.edits.draft == null ? ui.selected : SELF;
        if (p.objects.containsKey(owner) && p.objects.get(owner).kind() == Kind.COMBINATION) {
            m.leaf("添加总线线束", () -> bundle(owner));
            m.leaf("新建本地电路", () -> local(owner));
            var b = p.bus.board(owner);
            if (b != null)
                b.circuits
                        .keySet()
                        .forEach(id -> m.leaf("电路 · " + id, () -> ui.root.drawing(owner, id)));
        }
    }

    void local(String owner) {
        ui.prompt(
                "本地电路名称",
                "",
                s -> {
                    ui.edit(() -> ui.project.bus.edit(owner).add(s, List.of()));
                    ui.root.drawing(owner, s);
                });
    }

    void bundle(String owner) {
        var p = ui.project;
        var bus = p.edits.buses.get(owner);
        if (bus == null && p.bus.parents.containsKey(owner)) {
            bundle(p.bus.parents.get(owner));
            return;
        }
        var d = new Dialog().setTitle(bus == null ? "Parent · 总线" : "新增线束");
        var b = p.bus.board(owner);
        boolean first = bus == null && (b == null || !b.needsBus());
        var name = new TextField().setText(first ? "十五线" : "辅助", false);
        var columns = new TextField().setText(first ? FIFTEEN : "试验 复核", false);
        d.addContent(new Label().setText(Component.literal("线束名称")));
        d.addContent(name.layout(l -> l.widthPercent(100)));
        d.addContent(new Label().setText(Component.literal("字段 · 空格分隔")));
        d.addContent(columns.layout(l -> l.widthPercent(100)));
        d.addButton(
                ui.library.action(
                        "添加",
                        () -> {
                            String title = name(DesignLayout.required(name));
                            var list = fields(DesignLayout.required(columns));
                            ui.edit(
                                    () -> {
                                        if (bus != null) bus.bundle(title, list);
                                        else p.bus.edit(owner).add(title, list);
                                    });
                            d.close();
                            if (bus == null) ui.root.drawing(owner, title);
                        }));
        d.addButton(ui.library.action("取消", d::close));
        d.show(ui.root);
    }

    private void lampSample(CombinationTemplate t, String key) {
        var choices = new LinkedHashMap<String, List<String>>();
        choices.put("按接线推断", null);
        var station = ui.library.station();
        if (station != null)
            station.plan.signals.forEach(
                    (id, gate) -> {
                        var lamps = station.lamps(id);
                        if (!lamps.isEmpty())
                            choices.put(station.name(id) + " · " + String.join(" ", lamps), lamps);
                    });
        for (var preset : SignalConfiguration.Preset.values())
            for (var sample : preset.templates) {
                var lamps = ObjectSchema.lamps(sample.layout());
                choices.putIfAbsent(sample.title() + " · " + String.join(" ", lamps), lamps);
            }
        var saved = t.samples.get(key);
        String current = saved == null ? "按接线推断" : "已选 · " + String.join(" ", saved);
        if (saved != null) choices.put(current, saved);
        ui.label("灯位样本");
        ui.choose(
                List.copyOf(choices.keySet()),
                current,
                v ->
                        ui.edit(
                                () -> {
                                    var lamps = choices.get(v);
                                    if (lamps == null) t.samples.remove(key);
                                    else t.samples.put(key, lamps);
                                }));
    }

    void role(CombinationTemplate t, String key, Role r) {
        var use = RoleUsage.inspect(t, ui.project.edits.graphs, key);
        if (r.kind() == Kind.SIGNAL) lampSample(t, key);
        if (!use.reads.isEmpty()) ui.label("读取  " + String.join("  ", use.reads));
        if (!use.lights.isEmpty()) ui.label("点灯  " + String.join("  ", use.lights));
        if (!use.drives.isEmpty()) ui.label("输入  " + String.join("  ", use.drives));
        if (!use.references.isEmpty())
            ui.button("查看引用  (" + use.references.size() + ")", ui::references);
        var spec = t.interfaces.get(key);
        if (spec != null) {
            ui.label("公开接口");
            ui.library.property("用途", spec.purpose, true, v -> spec.purpose = v);
            for (var e : spec.required.entrySet()) {
                String id = e.getKey();
                var controls = TemplatePanel.row();
                String kind =
                        switch (e.getValue()) {
                            case INPUT -> "输入";
                            case STATE -> "状态";
                            case ATTRIBUTE -> "属性";
                        };
                controls.addChild(
                        new Label()
                                .setText(Component.literal(kind + " · " + id))
                                .layout(l -> l.flex(1)));
                if (e.getValue() == CombinationInterface.Type.STATE)
                    controls.addChild(
                            new Toggle()
                                    .setText("仅状态", false)
                                    .setOn(spec.memory.contains(id), false)
                                    .setOnToggleChanged(
                                            on ->
                                                    ui.edit(
                                                            () -> {
                                                                if (on) spec.memory.add(id);
                                                                else spec.memory.remove(id);
                                                            }))
                                    .layout(l -> l.width(60)));
                controls.addChild(
                        ui.library
                                .action(
                                        "×",
                                        () ->
                                                ui.edit(
                                                        () -> {
                                                            spec.required.remove(id);
                                                            spec.sampled.remove(id);
                                                            spec.memory.remove(id);
                                                        }))
                                .layout(l -> l.flex(0).flexBasis(18).minWidth(18)));
                ui.row(ui.inspector, controls, 18);
            }
            var line = TemplatePanel.row();
            for (var kind : CombinationInterface.Type.values())
                line.addChild(
                        ui.library.action(
                                "+"
                                        + switch (kind) {
                                            case INPUT -> "输入";
                                            case STATE -> "状态";
                                            case ATTRIBUTE -> "属性";
                                        },
                                () ->
                                        ui.prompt(
                                                "公开成员 ID",
                                                "",
                                                v -> ui.edit(() -> spec.require(v, kind)))));
            ui.row(ui.inspector, line, 18);
            var ways = List.of("同级引用", "对端引用", "直接 Parent");
            ui.choose(
                    ways,
                    t.parentRole.equals(key)
                            ? ways.get(2)
                            : t.opposite.contains(key) ? ways.get(1) : ways.get(0),
                    v ->
                            ui.edit(
                                    () -> {
                                        if (t.parentRole.equals(key)) t.parentRole = "";
                                        t.opposite.remove(key);
                                        if (v.equals(ways.get(1))) t.opposite.add(key);
                                        if (v.equals(ways.get(2))) {
                                            if (!t.parentRole.isEmpty() || t.board.needsBus())
                                                throw new IllegalArgumentException("已声明直接 Parent");
                                            t.parentRole = key;
                                        }
                                    }));
            return;
        }
        var modes = new ArrayList<>(List.of("从属 / 引用", "宿主 MASTER", "同级引用", "对端引用"));
        if (r.kind() == Kind.COMBINATION) modes.remove(1);
        String mode =
                t.master.equals(key)
                        ? "宿主 MASTER"
                        : t.opposite.contains(key)
                                ? "对端引用"
                                : t.searches.contains(key) ? "同级引用" : modes.getFirst();
        ui.choose(
                modes,
                mode,
                next ->
                        ui.edit(
                                () -> {
                                    if (key.equals(t.master)) t.master = "";
                                    t.searches.remove(key);
                                    t.opposite.remove(key);
                                    if (next.equals("宿主 MASTER")) {
                                        if (!t.master.isEmpty())
                                            throw new IllegalArgumentException(
                                                    "模板已有宿主 " + t.roles.get(t.master).name());
                                        t.master = key;
                                    } else if (next.endsWith("引用")
                                            && !next.equals(modes.getFirst())) {
                                        t.searches.add(key);
                                        if (next.equals("对端引用")) t.opposite.add(key);
                                    }
                                }));
    }

    void testing() {
        var d = ui.root.drawing;
        if (d != null && d.circuit != null) d.circuit.inspect();
    }

    boolean inspect() {
        var p = ui.project;
        String id = ui.selected;
        var d = ui.root.drawing;
        if (d != null && d.circuit != null && d.key.owner().equals(id)) {
            if (d.circuit.inspect()) return true;
        }
        var bus = p.edits.buses.get(id);
        if (bus != null) {
            if (d == null || !d.key.owner().equals(id))
                ui.button("打开总线图", () -> ui.root.drawing(id, ""));
            ui.button("重命名", ui::rename);
            bus.bundles.forEach((title, list) -> ui.label(title + " · " + String.join(" ", list)));
            ui.button("＋ 线束", () -> bundle(id));
            ui.label("组合 · " + bus.children.size());
            bus.children.forEach(
                    (owner, m) ->
                            ui.button(
                                    p.name(m.host) + " · " + p.name(owner),
                                    () -> ui.select(owner)));
            ui.button(
                    "移除总线",
                    () -> {
                        ui.edit(
                                () -> {
                                    p.edits.buses.remove(id);
                                    p.edits.names.remove(id);
                                });
                        ui.select(ui.primary());
                    });
            return true;
        }
        var dev = p.objects.get(id);
        if (dev == null) return false;
        if (p.edits.draft == null && (dev.kind() == Kind.POINTS || dev.kind() == Kind.SIGNAL)) {
            var other = new ArrayList<>(p.plan.of(dev.kind()));
            other.remove(id);
            other.addFirst("");
            ui.label(dev.kind() == Kind.SIGNAL ? "同股道对端" : "双动配对");
            ui.options(
                    other,
                    p.edits.paired.getOrDefault(id, ""),
                    v -> v.isEmpty() ? "独立" : p.name(v),
                    v -> {
                        ui.edit(() -> p.bus.pair(id, v));
                        choices();
                    });
        }
        if (p.edits.draft == null)
            for (String combo : p.edits.instances.keySet())
                if (p.combinations.master(combo).equals(id))
                    ui.button("关联 · " + p.name(combo), () -> ui.select(combo));
        if (dev.kind() != Kind.COMBINATION || p.edits.draft != null && !id.equals(SELF))
            return false;
        var board = p.bus.board(id);
        String parent = p.bus.parents.get(id);
        if (parent != null) {
            var m = p.bus.mount(id);
            ui.button(
                    p.name(parent) + " · " + p.name(m.host),
                    () -> {
                        ui.root.drawing(parent, "");
                        ui.select(id);
                    });
            ui.button("接点对应", () -> assign(id));
            var line = TemplatePanel.row();
            for (int delta : new int[] {-1, 1})
                line.addChild(
                        ui.library.action(
                                delta < 0 ? "← 前移" : "后移 →",
                                () ->
                                        ui.edit(
                                                () ->
                                                        p.edits
                                                                .buses
                                                                .get(parent)
                                                                .move(
                                                                        id,
                                                                        p.bus.topology.reverseEnd(
                                                                                        m.site)
                                                                                ? -delta
                                                                                : delta))));
            ui.row(ui.inspector, line, 18);
            ui.button("从总线取下", () -> ui.edit(() -> p.bus.unmount(id)));
        } else if (board != null && board.needsBus()) ui.label("Parent · 总线");
        if (p.edits.boards.containsKey(id)
                && p.edits.instances.containsKey(id)
                && p.combinations.template(p.edits.instances.get(id).template()).board.needsBus()) {
            ui.button("恢复模板电路", () -> ui.edit(() -> p.edits.boards.remove(id)));
        }
        if (board != null)
            board.circuits.forEach(
                    (title, c) ->
                            ui.button(
                                    (c.bundle ? "线束 · " : "电路 · ") + title,
                                    () -> ui.root.drawing(id, title)));
        if (!ui.readOnly()) {
            var line = TemplatePanel.row();
            line.addChild(ui.library.action("＋ 线束", () -> bundle(id)));
            line.addChild(ui.library.action("＋ 电路", () -> local(id)));
            ui.row(ui.inspector, line, 18);
        }
        return false;
    }

    String toward(String owner, String leg) {
        var p = ui.project;
        var m = p.bus.mount(owner);
        var peer = p.bus.neighbors.get(new BusTopology.End(owner, leg));
        String label = p.bus.topology.description(p, m.site, leg);
        if (leg.equals("inside") && p.bus.topology.legs(m.site).size() == 2)
            label =
                    p.bus.topology.legs(m.site).keySet().stream()
                            .filter(k -> !k.equals(m.leg))
                            .map(k -> p.bus.topology.description(p, m.site, k))
                            .findFirst()
                            .orElse(label);
        if (peer == null) return label + " · 末端";
        var t = p.bus.mount(peer.owner()).terminal(peer.leg());
        var b = p.bus.board(peer.owner());
        var term = b == null ? null : b.terminals.get(t);
        return label + " → " + p.name(peer.owner()) + "." + (term == null ? "?" : term.name());
    }

    void assign(String owner) {
        var p = ui.project;
        var m = p.bus.mount(owner);
        var b = p.bus.board(owner);
        var available = new ArrayList<>(p.bus.topology.directions(m));
        available.addFirst("");
        var draft = new StationBus.Mount(m.host, m.site);
        m.mapping.forEach(
                (key, v) -> {
                    if (available.contains(v) && b.terminals.containsKey(key)) draft.bind(key, v);
                });
        var d = new SelectorDialog(p.name(m.host) + " · " + p.name(owner) + " · 接点对应");
        d.overlay.layout(l -> l.width(282));
        var options =
                available.stream()
                        .map(
                                l ->
                                        new DesignLayout.Option(
                                                l, l.isEmpty() ? "待绑定" : toward(owner, l)))
                        .toList();
        var boxes = new LinkedHashMap<String, Selector<DesignLayout.Option>>();
        b.terminals.forEach(
                (key, term) -> {
                    var row = TemplatePanel.row().layout(l -> l.widthPercent(100));
                    row.addChild(
                            new Label()
                                    .setText(Component.literal(term.name()))
                                    .layout(l -> l.width(42)));
                    var s = d.<DesignLayout.Option>selector().setCandidates(options);
                    boxes.put(key, s);
                    s.setSelected(
                            options.get(Math.max(0, available.indexOf(draft.mapping.get(key)))),
                            false);
                    s.setOnValueChanged(
                            v -> {
                                if (v == null) return;
                                draft.bind(key, v.id());
                                boxes.forEach(
                                        (k, box) ->
                                                box.setSelected(
                                                        options.get(
                                                                Math.max(
                                                                        0,
                                                                        available.indexOf(
                                                                                draft.mapping.get(
                                                                                        k)))),
                                                        false));
                            });
                    row.addChild(s.layout(l -> l.flex(1)));
                    d.addContent(row);
                });
        d.addButton(
                ui.library.action(
                        "完成",
                        () -> {
                            ui.edit(
                                    () -> {
                                        m.mapping.clear();
                                        m.mapping.putAll(draft.mapping);
                                    });
                            d.close();
                            choices();
                        }));
        d.addButton(
                ui.library.action(
                        "稍后",
                        () -> {
                            d.close();
                            choices();
                        }));
        d.show(ui.root);
    }

    void drop(String bus, Object payload, String target, String span) {
        var p = ui.project;
        String moving = payload instanceof ObjectBrowser.Drag drag ? drag.ids().getFirst() : "";
        if (moving.isEmpty() && !(payload instanceof Pack)) return;
        var sibling = p.bus.mount(target);
        if (sibling != null && p.bus.parents.get(target).equals(bus)) {
            if (moving.equals(target)) return;
            var old = p.bus.mount(moving);
            if (old != null
                    && p.bus.parents.get(moving).equals(bus)
                    && old.site.equals(sibling.site)
                    && old.leg.equals(sibling.leg)) {
                String destination = target;
                ui.edit(() -> p.edits.buses.get(bus).reorder(moving, destination));
                ui.select(moving);
                return;
            }
            target = sibling.host;
            span = sibling.site;
        }
        var instance = p.edits.instances.get(moving);
        var template =
                payload instanceof Pack pack
                        ? pack.main()
                        : instance == null ? null : p.combinations.template(instance.template());
        boolean section =
                template != null
                        && !template.master.isEmpty()
                        && template.roles.get(template.master).kind() == Kind.SIGNAL_SECTION;
        var host = section ? p.sectionOf.getOrDefault(target, target) : target;
        String path = span;
        String site = p.bus.site(host, path);
        var legs = p.bus.topology.legs(site);
        if (legs.size() > 2) {
            var board = template != null && moving.isEmpty() ? template.board : p.bus.board(moving);
            int pins = board == null ? 0 : board.terminals.size();
            if (pins == 1) throw new IllegalArgumentException("单端子组合只能放在末端");
            if (pins == legs.size()) {
                place(bus, payload, moving, host, path, "");
                return;
            }
            var d = new Dialog().setTitle("组合位置 · " + p.name(host));
            d.overlay.layout(l -> l.width(250));
            var options = new ArrayList<String>();
            if (pins == 0) options.add("");
            options.addAll(legs.keySet());
            for (var leg : options)
                d.addContent(
                        ui.library
                                .action(
                                        leg.isEmpty()
                                                ? "分叉处"
                                                : "串入 " + p.bus.topology.description(p, site, leg),
                                        () -> {
                                            d.close();
                                            place(bus, payload, moving, host, path, leg);
                                        })
                                .layout(l -> l.widthPercent(100).height(18).flex(0).flexBasis(18)));
            d.addButton(ui.library.action("取消", d::close));
            d.show(ui.root);
        } else place(bus, payload, moving, host, path, "");
    }

    private void place(
            String bus, Object payload, String moving, String host, String span, String leg) {
        var p = ui.project;
        String[] owner = {moving};
        ui.edit(
                () -> {
                    if (payload instanceof Pack pack) owner[0] = p.combinations.create(pack, "");
                    p.bus.place(bus, owner[0], host, span, leg);
                });
        ui.select(owner[0]);
        if (p.bus.mount(owner[0]).mapping.size() != p.bus.board(owner[0]).terminals.size())
            assign(owner[0]);
        else choices();
    }

    final Map<Page, List<String>> notices = new HashMap<>();

    void choices() {
        var p = ui.project;
        if (p.edits.draft != null) return;
        for (var e : p.edits.instances.entrySet())
            for (var slot : e.getValue().children().entrySet()) {
                var k = new Page(e.getKey(), slot.getKey());
                if (!slot.getValue().search()
                        || p.combinations.master(e.getKey()).isEmpty()
                        || e.getValue().template().isEmpty()
                        || p.combinations
                                .template(e.getValue().template())
                                .parentRole
                                .equals(slot.getKey())) {
                    notices.remove(k);
                    continue;
                }
                var list = p.combinations.candidates(k.owner(), k.member(), true);
                var old = notices.put(k, list);
                if (list.size() == 1 || list.isEmpty() && old != null) continue;
                if (!list.equals(old)) {
                    choose(k.owner(), k.member());
                    return;
                }
            }
    }

    void choose(String owner, String slot) {
        var p = ui.project;
        var local = p.combinations.candidates(owner, slot, true);
        var all = new LinkedHashSet<>(local);
        all.addAll(p.combinations.candidates(owner, slot, false));
        var d = new Dialog().setTitle("选择绑定对象 · " + p.name(owner));
        d.overlay.layout(l -> l.width(275));
        var list = new ScrollerView();
        list.layout(l -> l.widthPercent(100).height(128));
        var filter = new TextField();
        Runnable refresh =
                () -> {
                    list.clearAllScrollViewChildren();
                    for (String id : all) {
                        var host = p.combinations.master(id);
                        String label =
                                (local.contains(id) ? "同级 · " : "")
                                        + (host.isEmpty() ? "" : p.name(host) + " · ")
                                        + p.name(id);
                        if (!label.contains(filter.getValue())) continue;
                        ui.row(
                                list,
                                ui.library.action(
                                        label,
                                        () -> {
                                            ui.edit(
                                                    () ->
                                                            p.combinations.rebind(
                                                                    owner,
                                                                    slot,
                                                                    new Link(id, true)));
                                            d.close();
                                            choices();
                                        }),
                                18);
                    }
                };
        filter.setText("", false);
        filter.setTextResponder(v -> refresh.run());
        d.addContent(filter.layout(l -> l.widthPercent(100)));
        d.addContent(list);
        refresh.run();
        d.addButton(
                ui.library.action(
                        "稍后",
                        () -> {
                            d.close();
                            choices();
                        }));
        d.show(ui.root);
    }
}
