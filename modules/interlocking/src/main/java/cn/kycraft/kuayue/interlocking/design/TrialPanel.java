package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.*;

/**
 * The virtual field runs only on a trial tick. Switching a feedback contact takes local control.
 */
final class TrialPanel {
    private final DesignLayout ui;
    private final Label step = new Label();
    private final ScrollerView history = new ScrollerView();
    private final Button run = new Button();
    private final Button waiting = new Button();
    private final Label pending = new Label();
    private String focus = "";
    private boolean raw;
    private Event selectedEvent;

    boolean waitingFor(String id) {
        return session == ui.trial && waiting.isDisplayed() && id.equals(focus);
    }
    static final int GREEN = 0xff6cd29c,
            AMBER = 0xffffc16a,
            RED = 0xffff7970,
            BLUE = 0xff86caff,
            GRAY = 0xffd4d7df;
    private String details = "";
    private DesignTrial session;

    TrialPanel(DesignLayout ui) {
        this.ui = ui;
    }

    static int lampColor(String lamp) {
        return 0xff000000 | SignalConfiguration.Color.valueOf(lamp.substring(0, 1)).rgb;
    }

    private static UIElement line() {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(3));
    }

    private final Button single = new Button();

    void controls() {
        single.setActive(!ui.library.running && !ui.trials.occupied() && !ui.trial.failed());
        run.setActive(!ui.trial.failed());
    }

    void install() {
        var panel = ui.root.modes.monitor;
        panel.layout(l -> l.paddingAll(4).gapAll(4));
        var buttons = line();
        buttons.addChild(step.layout(l -> l.width(58).marginTop(4)));
        buttons.addChild(
                single
                        .setText("下一拍", false)
                        .setOnClick(
                                e -> {
                                    if (ready()) ui.trials.advance();
                                })
                        .layout(l -> l.width(51).height(17)));
        run.setOnClick(
                e -> {
                    if (ready()) {
                        ui.library.running = !ui.library.running;
                        ui.dirtyInspector = true;
                    }
                });
        buttons.addChild(run.setText("连续运行", false).layout(l -> l.width(60).height(17)));
        pending.textStyle(st -> st.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        buttons.addChild(pending.layout(l -> l.minWidth(0).flex(1).marginTop(4)).setOverflowVisible(false));
        waiting.textStyle(st -> st.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        waiting.text.layout(l -> l.flex(1).minWidth(0));
        waiting.setOnClick(e -> {
            if (ready() && ui.project.objects.containsKey(focus)) locate(focus);
        });
        buttons.addChild(waiting.layout(l -> l.flex(2.5f).minWidth(0).maxWidth(192).height(17).paddingHorizontal(2)));
        buttons.addChild(new UIElement().layout(l -> l.width(8)));
        buttons.addChild(DesignTools.control("复位记忆", false, () -> reset(false))
                .layout(l -> l.width(55).height(17)));
        buttons.addChild(DesignTools.control("重置试算", false, () -> reset(true))
                .layout(l -> l.width(55).height(17)));
        panel.addChildren(
                buttons.layout(l -> l.height(17).widthPercent(100)),
                history.layout(l -> l.flex(1).widthPercent(100)));
    }

    private boolean ready() {
        return ui.testing && ui.project != null && !ui.busy();
    }

    private void reset(boolean all) {
        if (!ready() || ui.afterStep(() -> reset(all))) return;
        ui.library.running = false;
        if (all || ui.trial.failed()) ui.trial.reset(ui.project);
        else ui.trial.resetMemory();
        ui.trial.prepareAxles();
        ui.root.current.trialLog.clear();
        selectedEvent = null;
        history.clearAllScrollViewChildren();
        ui.status("");
        ui.evaluate();
        ui.dirtyInspector = true;
    }

    record Event(long step, String group, String device, String text, int color, List<String> items) {}

    private void locate(String id) {
        ui.select(id);
        if (!ui.root.panelSelected() && ui.flow == null && ui.root.drawing == null) ui.frame();
    }

    private void showItems(Event event) {
        var rows = new ScrollerView();
        for (var item : event.items) {
            var text = new Label().setText(Component.literal(item));
            text.textStyle(s -> s.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
            ui.row(rows, text.setOverflowVisible(false), 15);
        }
        ui.decision("第 " + event.step + " 拍 · 初始请求",
                rows.layout(l -> l.widthPercent(100).height(186)), 336, "", null, null);
    }

    private UIElement eventRow(Event event) {
        var row = line();
        var when = new Label().setText(Component.literal("第 " + event.step + " 拍").withColor(GRAY));
        var group = new Label().setText(Component.literal(event.group).withColor(event.color));
        var text = new Label().setText(Component.literal(event.text).withColor(0xdfe7ee));
        text.textStyle(s -> s.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        row.addChildren(when.layout(l -> l.width(58)),
                group.layout(l -> l.width(32)), text.layout(l -> l.flex(1).minWidth(0)));
        if (!event.items.isEmpty() || !event.device.isEmpty()) {
            DesignLayout.highlightRow(row, () -> selectedEvent == event && event.device.equals(ui.selected));
            row.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                if (e.button != 0 || !ready()) return;
                if (!event.items.isEmpty()) showItems(event);
                else if (ui.project.objects.containsKey(event.device)) {
                    selectedEvent = event;
                    locate(event.device);
                }
            });
        }
        return row.layout(l -> l.height(15).widthPercent(100).paddingVertical(2).flexShrink(0));
    }

    private void refreshLog() {
        session = ui.trial;
        selectedEvent = null;
        history.clearAllScrollViewChildren();
        for (var entry : ui.root.current.trialLog) history.addScrollViewChild(eventRow(entry));
    }

    private void log(String group, String device, String text, int color) {
        log(group, device, text, color, List.of());
    }

    private void log(String group, String device, String text, int color, List<String> details) {
        if (session != ui.trial) refreshLog();
        var items = ui.root.current.trialLog;
        var event = new Event(ui.trial.step(), group, device, text, color, List.copyOf(details));
        items.addFirst(event);
        history.addScrollViewChildAt(eventRow(event), 0);
        // Bound the number of live widgets, including bursts of line events in a single step.
        if (items.size() > 128) {
            if (items.removeLast() == selectedEvent) selectedEvent = null;
            history.removeScrollViewChild(history.viewContainer.getChildren().getLast());
        }
    }

    void record(DesignTrial.Step result) {
        if (ui.trial.step() == 1)
            log("请求", "", "初始请求  " + result.actions().size() + " 项"
                    + (result.actions().isEmpty() ? "" : "  ›"), GRAY, result.actions());
        else for (String change : result.changedRequests()) log("请求", "", change, GRAY);
        for (var event : ui.trial.lineEvents()) log("外线", "", event, BLUE);
        if (!ui.trial.keyLog().isEmpty()) log("按钮", "", ui.trial.keyLog(), AMBER);
        for (String conflict : result.conflicts()) log("冲突", "", conflict, RED);
    }

    void manual(String owner, String action) {
        if (ui.testing && ui.project.objects.containsKey(owner))
            log("操作", owner, ui.project.name(owner) + "   " + action, AMBER);
    }

    private void edit(Runnable action) {
        if (!ready() || ui.afterStep(() -> edit(action)) || ui.trial.failed()) return;
        action.run();
        ui.evaluate();
        ui.dirtyInspector = true;
    }

    private void option(UIElement row, String title, int color, boolean active, Runnable action) {
        option(row, title, color, active, title, action);
    }

    private void option(UIElement row, String title, int color, boolean active, String event, Runnable action) {
        String owner = ui.selected;
        var button =
                new Button()
                        .setText(
                                Component.literal(title)
                                        .withColor(active ? 0x101820 : color & 0xffffff))
                        .setOnClick(e -> edit(() -> {
                            action.run();
                            if (!event.isEmpty()) manual(owner, event);
                        }));
        button.buttonStyle(
                style ->
                        style.baseTexture(new ColorRectTexture(active ? color : 0xff2a2932))
                                .hoverTexture(new ColorRectTexture(active ? color : 0xff444351))
                                .pressedTexture(new ColorRectTexture(0xff708695)));
        row.addChild(button.layout(l -> l.flex(1).height(17).paddingHorizontal(0)));
    }

    private void add(UIElement row) {
        ui.row(ui.inspector, row, 20);
    }

    private void caption(String name, int color) {
        var label = new Label();
        label.setText(
                Component.literal(
                                Minecraft.getInstance()
                                        .font
                                        .plainSubstrByWidth(name, ui.panelWidth(ui.inspector)))
                        .withColor(color & 0xffffff));
        label.style(s -> s.tooltips(Component.literal(name)));
        ui.row(ui.inspector, label, 15);
    }

    private boolean on(DesignTrial.Snapshot snap, String id, String port) {
        return snap.get(id, port) == Value.ON;
    }

    private void signal(DesignTrial.Snapshot snap, String id, String request) {
        var p = ui.project;
        var lamps = p.lamps(id);
        var lit = new LinkedHashSet<String>();
        for (String lamp : lamps) if (on(snap, id, lamp)) lit.add(lamp);
        var row = line();
        for (int i = 0; i < lamps.size(); i++) {
            String lamp = lamps.get(i);
            if (i > 0 && i % 5 == 0) {
                add(row);
                row = line();
            }
            option(
                    row,
                    lamp,
                    lampColor(lamp),
                    lit.contains(lamp), (lit.contains(lamp) ? "灭 " : "亮 ") + lamp,
                    () -> {
                        var next = new LinkedHashSet<>(lit);
                        if (!next.remove(lamp)) next.add(lamp);
                        ui.trial.signal(p, id, next);
                    });
        }
        if (!lamps.isEmpty()) add(row);
        row = line();
        var schema = p.schema(id);
        var stop = schema.stopLamp();
        if (stop.isPresent())
            option(
                    row,
                    "关闭",
                    lampColor(stop.get()),
                    lit.equals(Set.of(stop.get())),
                    () -> ui.trial.signal(p, id, List.of(stop.get())));
        option(row, "全灭", GRAY, lit.isEmpty(), () -> ui.trial.signal(p, id, List.of()));
        boolean loss = on(snap, id, "主灯丝断丝");
        option(row, "主丝断", RED, loss, loss ? "恢复主丝" : "主丝断", () -> ui.trial.set(id, "主灯丝断丝", LogicGraph.Value.of(!loss)));
        var requested = schema.resolveLamps(request);
        if (requested.isPresent()) {
            var expected =
                    lamps.stream().filter(key -> !"灭".equals(requested.get().get(key))).toList();
            option(row, "按请求反馈", BLUE, false, () -> ui.trial.signal(p, id, expected));
        }
        add(row);
        caption(
                on(snap, id, "关闭") ? "关闭" : on(snap, id, "开放") ? "开放" : "无灯光",
                on(snap, id, "关闭") ? RED : on(snap, id, "开放") ? GREEN : GRAY);
        var display = p.departure(id);
        if (!display.exits().isEmpty()) {
            var pick = snap.departure(p, id);
            String name =
                    pick.conflict()
                            ? "出口冲突"
                            : pick.outlet().isEmpty() ? "—" : p.name(pick.outlet());
            caption("发车口  " + name, pick.conflict() ? RED : GRAY);
            if (display.directions() > 0) {
                int mask = RouteIndicator.lit(display.directions(), pick.selected());
                var labels = new ArrayList<String>();
                for (int i = 0; i < RouteIndicator.LENSES; i++)
                    if ((mask & 1 << i) != 0) labels.add(RouteIndicator.name(i));
                caption(
                        "进路表示  " + (labels.isEmpty() ? "灭" : String.join(" + ", labels)),
                        mask == 0 ? GRAY : GREEN);
            }
        }
    }

    private void points(DesignTrial.Snapshot snap, String id) {
        var row = line();
        var names = List.of("定位", "反位", "转换", "失表示");
        var keys = List.of("定位表示", "反位表示", "转换中", "失表示");
        int[] colors = {GREEN, AMBER, BLUE, RED};
        for (var state : DesignTrial.Position.values()) {
            int i = state.ordinal();
            option(
                    row,
                    names.get(i),
                    colors[i],
                    on(snap, id, keys.get(i)),
                    () -> ui.trial.position(id, state));
        }
        add(row);
        row = line();
        option(row, "解锁", GREEN, on(snap, id, "解锁表示"), () -> ui.trial.lock(id, Value.OFF));
        option(row, "锁闭", AMBER, on(snap, id, "锁闭表示"), () -> ui.trial.lock(id, Value.ON));
        option(row, "未知", GRAY, on(snap, id, "锁闭未知"), () -> ui.trial.lock(id, Value.UNKNOWN));
        add(row);
    }

    private void section(DesignTrial.Snapshot snap, String id) {
        var row = line();
        option(row, "空闲", GREEN, on(snap, id, "空闲"), () -> ui.trial.occupation(id, Value.OFF));
        boolean abnormal = !on(snap, id, "接收有效");
        option(row, "占用", RED, !abnormal && on(snap, id, "占用"), () -> ui.trial.occupation(id, Value.ON));
        option(row, "异常", RED, abnormal, () -> ui.trial.occupation(id, Value.UNKNOWN));
        add(row);
    }

    private boolean driven(Page page) {
        for (var source : ui.project.combinations.drivers.getOrDefault(page, List.of())) {
            var out = ui.project.graph(source).output();
            int index = out.bindings.indexOf(page.member());
            if (index >= 0 && out.sources.get(index) != 0) return true;
        }
        return false;
    }

    private void pin(DesignTrial.Snapshot snap, String id, String key, String title) {
        var page = new Page(id, key);
        var value = snap.current(ui.project, page);
        if (driven(page)) {
            caption(title + "   " + value.label + "  ·  绑定", GRAY);
            return;
        }
        var row = line();
        option(
                row,
                title + "    " + value.label,
                value == Value.ON ? GREEN : value == Value.OFF ? GRAY : AMBER,
                value == Value.ON,
                () -> ui.trial.set(id, key, Value.of(value != Value.ON)));
        add(row);
    }

    private void link(UUID terminal, UUID other, boolean joined) {
        String name = DesignTrial.terminalLabel(ui.project, other);
        var row = line();
        var symbol = new UIElement().layout(l -> l.width(20).height(17));
        symbol.style(style -> style.backgroundTexture((g, mx, my, x, y, w, h, tick) -> {
            int a = (int) x + 2, b = (int) (y + h / 2);
            int color = joined ? BLUE : GRAY;
            g.renderOutline(a, b - 2, 5, 5, color);
            g.renderOutline(a + 12, b - 2, 5, 5, color);
            if (joined) g.fill(a + 4, b, a + 13, b + 1, color);
            else {
                g.fill(a + 4, b, a + 7, b + 1, color);
                g.fill(a + 10, b, a + 13, b + 1, color);
            }
        }));
        var peer = new Label().setText(Component.literal(name).withColor(joined ? BLUE : GRAY));
        peer.textStyle(st -> st.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        row.addChildren(symbol, peer.layout(l -> l.flex(2.3f).minWidth(0).paddingTop(4)).setOverflowVisible(false));
        String action = joined ? "断开" : "接通";
        option(row, action, joined ? AMBER : BLUE, false, action + " " + name,
                () -> ui.trial.connectTrial(terminal, joined ? null : other));
        add(row);
    }

    private void trialLeads(DesignTrial.Snapshot snap, UUID id) {
        var p = ui.project;
        var peer = snap.virtualPeer(id);
        if (peer != null) {
            link(id, peer, true);
            return;
        }
        var station = p.station;
        var local =
                station.ends.values().stream()
                        .filter(
                                e -> {
                                    var t = station.terminal(e.gate());
                                    return t != null && t.id().equals(id);
                                })
                        .findFirst()
                        .orElse(null);
        if (local == null) return;
        for (var end : station.ends.values()) {
            if (end.area().equals(local.area())) continue;
            var candidate = station.terminal(end.gate());
            if (candidate == null
                    || snap.virtualPeer(candidate.id()) != null
                    || !OutsideLines.compatible(
                            station.profile(local.gate()), station.profile(end.gate()))) continue;
            link(id, candidate.id(), false);
        }
    }

    private void outside(DesignTrial.Snapshot snap, String id) {
        var p = ui.project;
        var trial = ui.trial;
        var shown = new HashSet<UUID>();
        for (var e : p.edits.externalBindings.entrySet()) {
            var page = Page.parse(e.getKey());
            var binding = e.getValue();
            var ch = binding.channel();
            var port = ch.local();
            if (!page.owner().equals(id) && !id.equals(binding.terminalDevice())) continue;
            if (port != null && shown.add(port.terminalId())) trialLeads(snap, port.terminalId());
            if (port != null && port.port() == ChannelKey.Port.AXLE) {
                if (!page.member().equals("#axleHealthy")) continue;
                var counters = snap.counters(ch);
                if (counters == null) {
                    caption("对方未装计轴监测", AMBER);
                    continue;
                }
                var state = counters.state();
                caption(state.healthy() ? "计轴 · 净轴 " + state.netAxles() : "计轴 · 待确认或故障",
                        state.healthy() ? BLUE : AMBER);
                for (int k = 0; k < 2; k++) {
                    int end = k ^ counters.end();
                    int index = end * 2;
                    var peer = snap.virtualPeer(port.terminalId());
                    String side = k == 0 ? "本端" : peer == null ? "模拟对端"
                            : DesignTrial.terminalLabel(p, peer);
                    if (k > 0) ui.row(ui.inspector, new UIElement(), 6);
                    caption(side + "   " + counters.totals(end), k == 0 ? BLUE : AMBER);
                    var actions = line();
                    for (var n : new long[] {1, 2, 6, 8, 120}) {
                        if (n == 120) actions.addChild(new UIElement().layout(l -> l.width(11)));
                        option(actions, "入" + n, n == 120 ? RED : AMBER, false, side + "  入 " + n,
                                () -> trial.editCounter(ch, c -> c.pass(index, n)));
                    }
                    add(actions);
                    var out = line();
                    for (var n : new long[] {1, 2, 6, 8})
                        option(out, "出" + n, GREEN, false, side + "  出 " + n, () -> trial.editCounter(ch, c -> c.pass(index + 1, n)));
                    add(out);
                }
                var row = line();
                option(
                        row,
                        "确认无车后按 FLA",
                        GREEN,
                        counters.confirmed(), "",
                        () -> {
                            trial.editCounter(ch, c -> c.confirm(trial.step(), c.end(ch)));
                            var latest = trial.snapshot().counters(ch);
                            manual(id, latest != null && latest.confirmed() ? "已确认无车" : "确认未受理");
                        });
                if (counters.dual() && snap.virtualPeer(port.terminalId()) == null)
                    option(row, "模拟对站确认并复零", GREEN, false, () -> trial.editCounter(ch, c -> c.simulatePeer(trial.step())));
                option(row, "模拟故障", RED, false, () -> trial.editCounter(ch, TrialCounters::fault));
                add(row);
                continue;
            }
            var name = port == null ? ch.slot() : port.direction() + " " + port.port();
            caption(name + " · " + snap.current(p, page).label, BLUE);
            if (!binding.subscribe()
                    || port != null && snap.virtualPeer(port.terminalId()) != null) continue;
            var row = line();
            for (var value : Value.values())
                option(
                        row,
                        value.label,
                        GRAY,
                        snap.externalMocks().getOrDefault(ch, Value.UNKNOWN) == value,
                        () -> trial.mockExternal(ch, value));
            add(row);
        }
    }

    void inspect() {
        var p = ui.project;
        var snap = ui.trial.snapshot();
        String id = ui.selected;
        if (session != ui.trial || ui.root.current.trialLog.isEmpty() && !history.viewContainer.getChildren().isEmpty()) refreshLog();
        step.setText(Component.literal("第 " + snap.step() + " 拍"));
        run.setText(ui.library.running ? "暂停" : "连续运行", false);
        if (ui.trial.failed()) {
            focus = "";
            waiting.setDisplay(false);
        } else if (!ui.trials.occupied()) {
            var status = ui.trial.waiting();
            focus = status == null ? "" : status.device();
            waiting.setDisplay(status != null);
            if (status != null) waiting.setText(Component.literal(status.text()).withColor(AMBER));
        }
        String queue = ui.trial.queued();
        pending.setText(
                Component.literal(queue.isEmpty() ? (ui.library.running ? "" : "已暂停") : queue)
                        .withColor(queue.isEmpty() ? GRAY : BLUE));
        if (!details.equals(id)) {
            if (selectedEvent != null && !selectedEvent.device.equals(id)) selectedEvent = null;
            raw = false;
            details = id;
        }
        ui.wiring.testing();
        var device = p.objects.get(id);
        if (device == null) return;
        var kind = device.kind();
        outside(snap, id);
        boolean physical =
                kind == Kind.POINTS
                        || kind == Kind.SIGNAL
                        || kind == Kind.TRACK && !p.partWays.containsKey(id);
        if (p.panelElements.containsKey(id)
                && p.panelElements.get(id).role()
                        == cn.kycraft.kuayue.interlocking.plan.Td5Layout.Role.BUTTON
                && snap.step() == 0
                && p.edits.graphs.isEmpty()
                && p.edits.instances.isEmpty()) caption("尚未编制 · 可从盘面生成组合图", AMBER);
        if (kind == Kind.BUS) {
            var bus = p.edits.buses.get(id);
            caption(bus.children.size() + " 个组合", BLUE);
            for (var child : bus.children.keySet())
                ui.button(p.name(child), () -> ui.select(child));
        }
        if (physical) {
            var page = new Page(id, "output");
            String request = "—";
            if (p.definition(page) != null) {
                var graph = p.graph(page);
                var command = snap.preview(p, page.id(), graph);
                request = command.results().getOrDefault(graph.output().id, "—");
                caption("请求    " + request, BLUE);
            }
            if (kind == Kind.TRACK) caption("区段占用 · 手动", GRAY);
            else if (ui.trial.manual(id))
                ui.button("手动接管中 · 恢复跟随", () -> edit(() -> {
                    ui.trial.follow(id);
                    manual(id, "恢复跟随");
                }));
            else caption("设备跟随", GREEN);
            switch (kind) {
                case SIGNAL -> signal(snap, id, request);
                case POINTS -> points(snap, id);
                case TRACK -> section(snap, id);
                default -> {}
            }
            var row = line();
            option(row, "复原设备", BLUE, false, () -> ui.trial.restoreDevice(p, id));
            option(
                    row,
                    "单项反馈",
                    GRAY,
                    raw, "",
                    () -> {
                        raw = !raw;
                    });
            add(row);
        }
        if (ui.graph != null) {
            var graph = ui.graph;
            var node = ui.node;
            var page = ui.page;
            var context = new NodeInspector.Context(p, graph, node, page, ui.preview, ui.trial,
                    new NodeInspector.View() {
                        public void label(String text) { ui.label(text); }
                        public void button(String text, Runnable action) { ui.button(text, action); }
                        public void choose(List<String> values, java.util.function.Consumer<String> changed) {
                            ui.choose(values, "", changed);
                        }
                    }, edit -> {
                        if (ui.graph == graph && ui.node == node && Objects.equals(ui.page, page)) ui.graphEdit(edit);
                    }, ui::test);
            new NodeInspector(context).build();
        }
        for (var entry : p.combinations.pins(id).entrySet())
            pin(snap, id, entry.getKey(), entry.getValue().name());
        if (!physical || raw) {
            for (String input : p.inputs(id))
                if (p.derivedInput(id, input))
                    ui.label(input + "   " + snap.current(p, new Page(id, input)).label);
                else
                    ui.button(
                            input + "   " + snap.get(id, input).label,
                            () -> ui.test(id, input));
        }
        if (physical) {
            for (var target : p.edits.instances.keySet())
                if (id.equals(p.combinations.master(target)))
                    ui.button(p.name(target), () -> ui.select(target));
        }
        for (var m : p.fields(id)) {
            if (m.device() || m.type() == Op.BIND || m.hidden()) continue;
            var page = new Page(id, m.key());
            if (p.combinations.placeholder(page))
                ui.button(
                        m.name() + "   " + snap.get(id, m.key()).label,
                        () -> ui.test(id, m.key()));
            else if (m.state() || kind != Kind.COMBINATION || !p.bus.parents.containsKey(id)) {
                var result = snap.current(p, page);
                String title =
                        m.state() && !m.id().equals(m.name()) ? m.id() + "  " + m.name() : m.name();
                long remaining = snap.remainingTicks(page);
                String countdown =
                        remaining == 0 ? "" : "   " + DesignTrial.seconds(remaining) + " 秒";
                caption(
                        result.label + "   " + title + countdown,
                        result == Value.ON ? GREEN : GRAY);
            }
        }
    }
}
