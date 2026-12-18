package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.utils.UIElementProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.NodeElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.node.PortElement;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.PortModel;

import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.TaffyDirection;
import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.*;
import java.util.stream.IntStream;

/** Editors inside native LDLib nodes. Wiring and dragging stay on the native connectors. */
final class NodeFields {
    private final DesignLayout ui;
    private final InterlockingProject p;
    private final Node n;
    private final DesignGraphView view;
    private final UIElement fields =
            new UIElement().layout(l -> l.width(130).paddingAll(3).gapAll(2));

    NodeFields(DesignLayout ui, Node n) {
        this.ui = ui;
        this.p = ui.project;
        this.n = n;
        this.view = ui.flow;
    }

    void mount(NodeElement element, NodeModel model) {
        switch (n.op) {
            case READ -> read(model);
            case STATE -> {
                fields.addChild(
                        new Toggle()
                                .setText("初始值", false)
                                .setOn(n.initial, false)
                                .setOnToggleChanged(v -> change(() -> n.initial = v)));
                fields.addChild(
                        choice(
                                n.conflict,
                                () -> List.of(Conflict.values()),
                                c -> c.label,
                                v -> n.conflict = v));
                delay("置位延迟", n.setDelayTicks, v -> n.setDelayTicks = v);
                delay("清除延迟", n.resetDelayTicks, v -> n.resetDelayTicks = v);
            }
            case CODE, LAMP -> rules(model);
            case AND, OR, XOR -> {
                var row = row();
                row.addChild(small("+", () -> change(n::addInput)));
                if (n.sources.size() > 2)
                    row.addChild(
                            small("−", () -> change(() -> n.removeInput(n.sources.size() - 1))));
                fields.addChild(row);
            }
            default -> {
                return;
            }
        }
        element.addChildAt(fields, 1);
    }

    private void delay(String label, int ticks, IntConsumer update) {
        var line = row();
        line.addChild(
                new Label()
                        .setText(Component.literal(label))
                        .layout(l -> l.width(47).paddingTop(2)));
        var value =
                ui.browser.field(
                        DesignTrial.seconds(ticks),
                        s -> {
                            int parsed = DesignTrial.delayTicks(s);
                            if (parsed != ticks) change(() -> update.accept(parsed));
                        });
        line.addChild(
                value.layout(l -> l.flex(1).minWidth(0).height(14))
                        .style(s -> s.tooltips(Component.literal("连续满足条件的秒数，0 为立即生效，每拍 0.05 秒"))));
        line.addChild(
                new Label().setText(Component.literal("秒")).layout(l -> l.width(12).paddingTop(2)));
        fields.addChild(line);
    }

    private void change(Runnable edit) {
        if (ui.flow != view || ui.graph.get(n.id) != n) return;
        ui.attempt(
                () -> {
                    ui.selectNode(n);
                    ui.graphEdit(edit);
                });
    }

    private void read(NodeModel model) {
        var type = StateReader.of(p, n);
        var current = new StateReader.Source(n.target, n.range);
        var row =
                new UIElement()
                        .layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2).height(14));
        var targets =
                choice(
                        current,
                        () -> type.sources(p, ui.page.owner()),
                        s -> s.label(p, ui.page.owner()),
                        s -> {
                            type.select(p, n, s);
                            StateReader.expand(p, ui.graph, n);
                        });
        row.addChild(targets.layout(l -> l.flex(1)));
        var states = type.ports(p, ui.page.owner(), current);
        var active = n.states();
        var available =
                states.stream().filter(s -> !active.contains(s) && !n.also.contains(s)).toList();
        if (!available.isEmpty() && type != StateReader.STATE && type != StateReader.ATTRIBUTE) {
            var add =
                    choice(
                            "",
                            () -> available,
                            s -> s.isEmpty() ? "+" : p.portName(n.target, s),
                            state -> ui.graph.addState(n, state));
            add.buttonIcon.setDisplay(false);
            row.addChild(
                    add.layout(l -> l.width(14))
                            .style(s -> s.tooltips(Component.literal("增加状态输出"))));
        }
        fields.addChild(row);
        if (n.states().stream().anyMatch(s -> p.grouped(n, s))) {
            String mode = n.combine.isEmpty() ? (n.port.equals("空闲") ? "全部" : "任一") : n.combine;
            fields.addChild(
                    choice(
                            mode,
                            () -> List.of("全部", "任一"),
                            s -> s.equals("全部") ? "全部成员满足" : "任一成员满足",
                            s -> n.combine = s));
            for (String extra : n.also)
                fields.addChild(new Label().setText(Component.literal("且 " + extra)));
        }
        if (type.device()) return;
        state(model.getOutputsById().get("out"), n.id);
        for (int pin : n.extra.keySet()) state(model.getOutputsById().get("state" + pin), pin);
    }

    private void state(PortModel port, int pin) {
        String value = n.state(pin);
        var selector =
                choice(
                        value,
                        () -> {
                            var choices =
                                    new ArrayList<>(
                                            StateReader.of(p, n)
                                                    .ports(
                                                            p,
                                                            ui.page.owner(),
                                                            new StateReader.Source(
                                                                    n.target, n.range)));
                            choices.removeIf(
                                    s ->
                                            (!s.equals(value) && n.states().contains(s))
                                                    || n.also.contains(s));
                            if (!n.extra.isEmpty()) choices.add(null);
                            return choices;
                        },
                        s ->
                                p.visiblePorts(p.combinations.scope(ui.page), n.target, n.range)
                                                .contains(s)
                                        ? p.portName(n.target, s)
                                        : "缺少 " + s.replaceFirst("^missing:", ""),
                        s -> {
                            if (s == null) ui.graph.removeState(n, pin);
                            else n.changeState(pin, s);
                        });
        atPort(port, selector);
    }

    private void atPort(PortModel port, UIElement editor) {
        if (ui.flow.getModelElement(port) instanceof PortElement row) {
            row.getConnector().getName().setDisplay(false);
            row.addChild(editor.layout(l -> l.width(n.op.rules() ? 139 : 105)));
        }
    }

    static final List<String> CODES = GraphType.CAB_CODE.choices();

    private UIElement row() {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).height(14).gapAll(1));
    }

    private UIElement small(String text, Runnable action) {
        return new Button()
                .setText(text, false)
                .setOnClick(e -> action.run())
                .layout(l -> l.width(14).height(14));
    }

    private static final List<String> BANDS =
            java.util.stream.Stream.concat(
                            java.util.stream.Stream.of("下行", "上行"),
                            IntStream.rangeClosed(0, 127).mapToObj(Integer::toString))
                    .toList();

    private void rules(NodeModel model) {
        var groups = n.ruleGroups();
        if (n.op == Op.CODE) {
            var unused = BANDS.stream().filter(b -> !groups.containsKey(b)).toList();
            fields.addChild(
                    new Button()
                            .setText("+ 载频组", false)
                            .setOnClick(e -> change(() -> n.rule(unused.getFirst(), "L", 0)))
                            .setActive(!unused.isEmpty())
                            .layout(l -> l.height(14)));
        } else {
            fields.addChild(
                    new Button()
                            .setText("+ 灯型", false)
                            .setOnClick(e -> change(() -> n.rule("", "灭", 0)))
                            .layout(l -> l.height(14)));
        }
        groups.forEach(
                (band, inputs) -> {
                    if (n.op == Op.CODE)
                        carrierHeader(
                                model.getInputsById().get(n.socket(inputs.getFirst())),
                                band,
                                groups.keySet());
                    for (int i : inputs)
                        ruleRow(model, i, i != inputs.getFirst(), i != inputs.getLast());
                });
    }

    // LDLib reorders direct children of PortContainer when a wire changes.
    // Anchor the header to its first native port so it follows the group through a rebind.
    private void carrierHeader(PortModel first, String band, Set<String> used) {
        if (!(view.getModelElement(first) instanceof PortElement port)) return;
        port.layout(l -> l.paddingTop(21));
        var bar =
                row().layout(
                                l ->
                                        l.positionType(TaffyPosition.ABSOLUTE)
                                                .left(0)
                                                .right(0)
                                                .top(1)
                                                .height(18)
                                                .paddingAll(2)
                                                .gapAll(2))
                        .style(st -> st.backgroundTexture(new ColorRectTexture(0xff345264)));
        bar.addChild(
                new Label()
                        .setText(Component.literal("载频"))
                        .layout(l -> l.width(23).paddingTop(2)));
        bar.addChild(
                choice(
                                band,
                                () ->
                                        BANDS.stream()
                                                .filter(b -> b.equals(band) || !used.contains(b))
                                                .toList(),
                                b -> b.equals("下行") || b.equals("上行") ? b : "自定 " + b,
                                b -> n.channel(band, b))
                        .layout(l -> l.flex(1)));
        var usedCodes = new HashSet<String>();
        for (var rule : n.rows) if (rule.band().equals(band)) usedCodes.add(rule.code());
        String nextCode =
                CODES.stream().filter(c -> !usedCodes.contains(c)).findFirst().orElse("L");
        bar.addChild(
                new Button()
                        .setText("+ 码", false)
                        .setOnClick(e -> change(() -> n.rule(band, nextCode, 0)))
                        .layout(l -> l.width(33).height(14)));
        bar.addChild(
                small("×", () -> change(() -> n.removeChannel(band)))
                        .style(st -> st.tooltips(Component.literal("删除此载频组"))));
        port.addChild(bar);
    }

    private void ruleRow(NodeModel model, int index, boolean up, boolean down) {
        Rule rule = n.rows.get(index);
        var row = row();
        if (n.op == Op.CODE)
            row.addChild(
                    choice(rule.code(), () -> CODES, s -> s, v -> n.code(index, v))
                            .layout(l -> l.flex(1)));
        else
            row.addChild(
                    new Button()
                            .setText(
                                    p.validLamp(n.target, rule.code())
                                            ? rule.code()
                                            : "缺少 " + rule.code(),
                                    false)
                            .setOnClick(e -> lamps(index))
                            .layout(l -> l.flex(1).height(14)));
        row.addChild(small("↑", () -> change(() -> n.moveRow(index, index - 1))).setActive(up));
        row.addChild(small("↓", () -> change(() -> n.moveRow(index, index + 1))).setActive(down));
        row.addChild(small("×", () -> change(() -> n.removeInput(index))));
        var grip = new Label().setText(Component.literal("≡"));
        grip.layout(l -> l.width(10).paddingTop(2));
        grip.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0) {
                        grip.startDrag(
                                rule,
                                new com.lowdragmc.lowdraglib2.gui.texture.TextTexture(rule.code()));
                        e.stopPropagation();
                    }
                });
        row.addChildAt(grip, 0);
        row.addEventListener(
                UIEvents.DRAG_PERFORM,
                e -> {
                    if (e.dragHandler.draggingObject instanceof Rule source
                            && n.rows.contains(source)
                            && source.band().equals(rule.band()))
                        change(() -> n.moveRow(n.rows.indexOf(source), index));
                });
        atPort(model.getInputsById().get(n.socket(index)), row);
    }

    private void lamps(int index) {
        var dialog = new SelectorDialog("灯型 · " + p.name(n.target));
        var selected = new LinkedHashSet<>(List.of(n.rows.get(index).code().split("[+]")));
        selected.remove("灭");
        dialog.overlay.layout(l -> l.width(184));
        var lamps = p.lamps(n.target);
        for (var token : List.copyOf(selected)) {
            if (lamps.contains(ObjectSchema.lens(token))) continue;
            dialog.addContent(
                    new Toggle()
                            .setText("保留缺失灯位 " + token, false)
                            .setOn(true, false)
                            .setOnToggleChanged(
                                    keep -> {
                                        if (keep) selected.add(token);
                                        else selected.remove(token);
                                    })
                            .layout(l -> l.widthPercent(100).height(17)));
        }
        if (lamps.isEmpty())
            dialog.addContent(new Label().setText(Component.literal("请在信号机角色选择灯位样本")));
        for (String lamp : lamps) {
            var line = row().layout(l -> l.widthPercent(100).height(17));
            line.addChild(new Label().setText(Component.literal(lamp)).layout(l -> l.width(44)));
            String state =
                    selected.contains(lamp) ? "常亮" : selected.contains(lamp + "S") ? "闪烁" : "灭";
            line.addChild(
                    dialog.<String>selector()
                            .setCandidates(List.of("灭", "常亮", "闪烁"))
                            .setSelected(state, false)
                            .setOnValueChanged(
                                    v -> {
                                        selected.remove(lamp);
                                        selected.remove(lamp + "S");
                                        if (!v.equals("灭"))
                                            selected.add(lamp + (v.equals("闪烁") ? "S" : ""));
                                    })
                            .layout(l -> l.flex(1)));
            dialog.addContent(line);
        }
        dialog.addButton(
                new Button()
                        .setText("确定", false)
                        .setOnClick(
                                e -> {
                                    dialog.close();
                                    change(
                                            () ->
                                                    n.code(
                                                            index,
                                                            selected.isEmpty()
                                                                    ? "灭"
                                                                    : String.join("+", selected)));
                                }));
        dialog.addButton(new Button().setText("取消", false).setOnClick(e -> dialog.close()));
        dialog.show(ui.root);
    }

    private <T> Selector<T> choice(
            T initial, Supplier<List<T>> values, Function<T, String> label, Consumer<T> apply) {
        var selector =
                new Selector<T>() {
                    @Override
                    public void show() {
                        // Building the entire station's choices for every port on every redraw is
                        // expensive.
                        setCandidates(values.get());
                        super.show();
                    }
                };
        selector.selectorStyle(s -> s.maxItemCount(8).scrollerViewHeight(103));
        selector.setCandidateUIProvider(
                UIElementProvider.text(
                        s -> Component.literal(s == null ? "移除此输出" : label.apply(s))));
        selector.setSelected(initial, false);
        selector.setOnValueChanged(
                value -> {
                    if (!Objects.equals(initial, value)) change(() -> apply.accept(value));
                });
        selector.layout(l -> l.direction(TaffyDirection.LTR).height(14));
        selector.stopInteractionEventsPropagation();
        // Selector's popup is attached to the UI root. Its normal layout assumes no
        // parent transform, but GraphView pans and zooms its content independently.
        selector.dialog.addEventListener(
                UIEvents.LAYOUT_CHANGED,
                e -> {
                    if (e.target != selector.dialog) return;
                    e.stopImmediatePropagation();
                    var root = selector.dialog.getParent();
                    if (root == null) return;
                    var anchor =
                            root.worldToLocal(
                                    selector.getWorldMouse(
                                            selector.getPositionX(),
                                            selector.getPositionY() + selector.getSizeHeight()));
                    float width = Math.max(130, selector.getSizeWidth());
                    float x =
                            Math.clamp(
                                    anchor.x - root.getPositionX(),
                                    0f,
                                    Math.max(0, root.getSizeWidth() - width));
                    float height = selector.dialog.getSizeHeight();
                    float y = anchor.y - root.getPositionY();
                    if (y + height > root.getSizeHeight()) {
                        var top =
                                root.worldToLocal(
                                        selector.getWorldMouse(
                                                selector.getPositionX(), selector.getPositionY()));
                        y = Math.max(0, top.y - root.getPositionY() - height);
                    }
                    float top = y;
                    selector.dialog.layout(l -> l.left(x).top(top).width(width));
                });
        return selector;
    }
}
