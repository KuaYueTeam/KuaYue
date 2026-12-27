package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.*;

/** The station drawing, table and inspector operate on the same selection. */
final class StationDesk {
    private final DesignLayout ui;
    private String table = "区间", pick = "", candidate = "", focus = "";
    private List<Way> choices = List.of();
    private Set<String> highlight = Set.of();
    private StationDiff diff;
    private final Map<String, Integer> colors = new HashMap<>();
    private String filter = "";
    private String stock = "";
    private List<String> impacts = List.of();

    String stockFilter() {
        return stock;
    }

    StationDesk(DesignLayout ui) {
        this.ui = ui;
    }

    private InterlockingProject p() {
        return ui.project;
    }

    boolean active() {
        return ui.root.modes.active() == DesignModes.Mode.STATION
                && ui.root.current == ui.root.home
                && !ui.testing;
    }

    boolean preview() {
        return diff != null;
    }

    void reset() {
        diff = null;
        colors.clear();
        table = p() != null && p().station.areas.isEmpty() ? "进路" : "区间";
        clearSelection();
    }

    void fromSignal() {
        table = "进路";
        ui.dirtyTree = true;
    }

    boolean inArea(String area) {
        return !active()
                || ui.update != null
                || p().station.data.managedAreas.isEmpty()
                || p().station.manages(area);
    }

    void clearSelection() {
        stock = pick = candidate = focus = "";
        impacts = List.of();
        choices = List.of();
        highlight = Set.of();
    }

    void selected(String id) {
        if (!active()) return;
        String previous = stock;
        clearSelection();
        var p = p();
        if (p.station.ends.containsKey(id)) table = "区间";
        if (p.plan.arms.containsKey(id)) {
            table = "道岔";
            var other = p.edits.paired.get(id);
            if (other != null) highlight = Set.copyOf(p.station.flanks.link(id, other));
        }
        if (p.enabledRoutes.contains(id) && !table.equals("信号显示")) {
            table = "进路";
            if (!previous.isEmpty()
                    && p.station.stockRoutes(previous).contains(p.plan.ways.get(id)))
                stock = previous;
            else ui.start = p.plan.ways.get(id).from();
        }
        var d = p.plan.devices.get(id);
        if (d != null && d.kind() == Kind.STOCK) {
            stock = id;
            table = "股道";
        }
    }

    private void refresh() {
        ui.dirtyTree = ui.dirtyInspector = true;
    }

    private UIElement line() {
        return new UIElement()
                .layout(
                        l ->
                                l.flexDirection(FlexDirection.ROW)
                                        .gapAll(3)
                                        .paddingHorizontal(3)
                                        .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
    }

    private void action(UIElement bar, String text, int width, Runnable action) {
        bar.addChild(
                new Button()
                        .setText(text, false)
                        .setOnClick(e -> ui.attempt(action))
                        .layout(l -> l.width(width).height(15).paddingAll(0)));
    }

    void install(UIElement station) {
        var tools = line().layout(l -> l.widthPercent(100).height(18));
        action(
                tools,
                "本站",
                36,
                () -> {
                    if (p() != null && !ui.busy()) ui.select(ui.primary());
                });
        action(
                tools,
                "查看差异",
                58,
                () -> {
                    if (p() != null && !ui.busy() && !preview()) open(new StationDiff(p()));
                });
        action(tools, "自动绘制控制盘", 80, ui.panel::generate);
        action(tools, "生成组合图", 66, ui.panel::assemble);
        station.addChild(tools);
    }

    private void cell(UIElement row, String value, int color, int flex) {
        var l = new Label().setText(Component.literal(value).withColor(color));
        l.style(s -> s.tooltips(Component.literal(value)));
        row.addChild(l.layout(a -> a.flex(flex)));
    }

    private void row(ScrollerView list, String id, String a, String b, String c, int color) {
        var line = line();
        cell(line, a, color, 2);
        cell(line, b, 0xffd4deea, 3);
        cell(line, c, color, 3);
        line.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0) ui.select(id);
                });
        line.addEventListener(UIEvents.MOUSE_ENTER, e -> ui.hovered = id);
        line.addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    if (ui.hovered.equals(id)) ui.hovered = "";
                });
        ui.row(list, line, 16);
    }

    boolean table(ScrollerView list, UIElement fixed) {
        var p = p();
        var s = p.station;
        if (diff != null) {
            diffTable(list);
            return true;
        }
        var tabs = line();
        for (var name : List.of("区间", "道岔", "股道", "进路", "信号显示")) {
            action(
                    tabs,
                    (table.equals(name) ? "· " : "") + name,
                    name.length() * 11 + 18,
                    () -> {
                        table = name;
                        if (name.equals("进路") && p.plan.of(Kind.STOCK).contains(ui.selected))
                            stock = ui.selected;
                        list.verticalScroller.setValue(0f);
                        ui.start = "";
                        ui.root.modes.refresh();
                    });
        }
        fixed.addChild(tabs.layout(l -> l.widthPercent(100).height(19).flexShrink(0)));
        if (table.equals("进路")) return false;
        for (var d : p.plan.devices.values()) {
            String id = d.id();
            if (!s.data.managedAreas.isEmpty() && !s.manages(d.area())) continue;
            int fg = id.equals(ui.selected) ? 0xffffce6e : 0xffdae3ed;
            switch (table) {
                case "区间" -> {
                    var end = s.ends.get(id);
                    if (end == null) continue;
                    var profile = s.profile(id);
                    row(
                            list,
                            id,
                            p.plan.signals.get(id).number(),
                            s.title(id)
                                    + (end.lineName().isBlank() ? "" : " · " + end.lineName())
                                    + " "
                                    + s.use(id).title,
                            profile.equipment().title + (profile.reverse() ? " · 可反向" : ""),
                            s.problem(id).isEmpty() ? fg : 0xffffaf57);
                }
                case "股道" -> {
                    if (d.kind() == Kind.STOCK)
                        row(
                                list,
                                id,
                                p.name(id),
                                String.join("、", p.members(id).stream().map(p::name).toList()),
                                s.stockUse.getOrDefault(id, "股道"),
                                fg);
                }
                case "道岔" -> {
                    if (d.kind() == Kind.POINTS)
                        row(
                                list,
                                id,
                                p.name(id),
                                p.edits.paired.containsKey(id)
                                        ? "双动 · " + p.name(p.edits.paired.get(id))
                                        : "单动",
                                p.edits.frog.containsKey(id)
                                        ? p.edits.frog.get(id) + " 号辙叉"
                                        : "辙叉号未填",
                                fg);
                }
                case "信号显示" -> {
                    if (d.kind() != Kind.SIGNAL) continue;
                    if (p.plan.signals.get(id).kind() != SignalKind.EXIT) {
                        row(list, id, p.name(id), String.join(" ", p.lamps(id)), "", fg);
                        continue;
                    }
                    var gen = new Departure6502(p, d.area());
                    var ways = gen.ways(id);
                    try {
                        var display = gen.classify(id, ways);
                        if (ways.isEmpty()) row(list, id, p.name(id), "无列车发车进路", "", fg);
                        for (var w : ways) {
                            String out = w.to();
                            row(
                                    list,
                                    w.id(),
                                    p.name(w.id()),
                                    s.title(out)
                                            + (s.ends.get(out).lineName().isBlank()
                                                    ? ""
                                                    : " · " + s.ends.get(out).lineName())
                                            + " · "
                                            + s.profile(out).equipment().title,
                                    display.aspect(out)
                                            + (display.reverse().contains(out)
                                                    ? " 反向白灯"
                                                    : display.outlets().contains(out)
                                                            ? " 方向白灯"
                                                            : " · 灭")
                                            + (display.dual() ? "  2LXF" : "  1LXF"),
                                    w.id().equals(ui.selected) ? 0xffffce6e : fg);
                        }
                    } catch (IllegalArgumentException ex) {
                        row(list, id, p.name(id), ex.getMessage(), "点击核对", 0xffefae57);
                    }
                }
            }
        }
        return true;
    }

    void open(StationDiff d) {
        if (ui.update == null && d.changes.isEmpty()) {
            ui.status("自动推导无变化 · 手工编辑已保留");
            return;
        }
        reset();
        diff = d;
        filter = "";
        ui.status("站场差异 · " + diff.changes.size() + " 项");
        if (ui.update != null) ui.canvas.reset();
        for (var c : d.changes) {
            String id = c.subject().id();
            colors.put(id, c.type().color);
            var owner = drawing().plan.devices.containsKey(id) ? drawing() : p();
            for (String span : owner.spanIds(id)) colors.put(span, c.type().color);
        }
        refresh();
    }

    InterlockingProject drawing() {
        return ui.update == null ? p() : ui.update;
    }

    int color(String id, int fallback) {
        if (!active()) return fallback;
        if (highlight.contains(id)
                || id.equals(focus)
                || id.equals(p().edits.paired.get(ui.selected))) return 0xffffca57;
        if (colors.containsKey(id)) return colors.get(id);
        if (p().plan.ways.containsKey(ui.selected)) {
            var w = p().plan.ways.get(ui.selected);
            if (w.from().equals(id)
                    || p().plan.terminal(w).equals(id)
                    || w.points().containsKey(id)) return 0xffffca57;
        }
        if (diff == null && p().station.ends.containsKey(id) && !p().station.problem(id).isEmpty())
            return 0xffedaa4b;
        return fallback;
    }

    private void diffTable(ScrollerView list) {
        var bar = line();
        action(
                bar,
                "全部",
                37,
                () -> {
                    filter = "";
                    refresh();
                });
        for (var t : StationDiff.Type.values()) {
            var count = diff.changes.stream().filter(c -> c.type() == t).count();
            action(
                    bar,
                    t.title + " " + count,
                    54,
                    () -> {
                        filter = t.title;
                        refresh();
                    });
        }
        ui.row(list, bar, 18);
        for (var c : diff.changes) {
            if (!filter.isEmpty() && !filter.equals(c.type().title)) continue;
            var r = line();
            if (c.optional())
                action(
                        r,
                        diff.selected.contains(c.key()) ? "✓" : "□",
                        18,
                        () -> {
                            if (ui.disk.waiting()) return;
                            diff.toggle(c);
                            ui.disk.shareChoices(diff);
                            refresh();
                        });
            cell(r, c.type().title, c.type().color, 1);
            cell(r, c.description(), c.type().color, 7);
            r.addEventListener(
                    UIEvents.MOUSE_DOWN,
                    e -> {
                        if (e.button == 0) {
                            focus = c.subject().id();
                            highlight =
                                    drawing().plan.devices.containsKey(focus)
                                            ? drawing().spanIds(focus)
                                            : p().spanIds(focus);
                            ui.status(c.description());
                            ui.dirtyInspector = true;
                        }
                    });
            ui.row(list, r, 17);
        }
    }

    void diffInspector() {
        ui.label("站场差异 · " + diff.changes.size() + " 项");
        ui.button(
                "应用变更",
                () -> {
                    if (ui.update != null) {
                        ui.disk.applySurvey();
                    } else {
                        ui.edit(diff::apply);
                        reset();
                        ui.status("站场变更已应用");
                        ui.trial.reset(p());
                        if (!p().objects.containsKey(ui.selected)) ui.select(ui.primary());
                    }
                });
        ui.button(
                "取消预览",
                () -> {
                    if (ui.update != null) ui.disk.cancelSurvey();
                    else {
                        reset();
                        refresh();
                    }
                });

        for (var c : diff.changes)
            if (c.subject().id().equals(focus)) {
                if (c.type() == StationDiff.Type.CONFLICT && c.optional())
                    ui.button(
                            diff.keeping(c) ? "保留人工 ✓" : "保留人工",
                            () -> {
                                if (ui.disk.waiting()) return;
                                diff.keep(c);
                                ui.disk.shareChoices(diff);
                                refresh();
                            });
                ui.label(c.subject().name() + " · " + c.subject().field());
                if (c.before() != null) ui.label("原 " + c.before().display());
                if (!c.current().isEmpty())
                    ui.label((c.subject().field().equals("防护道岔") ? "人工 " : "") + c.current());
                if (c.after() != null) ui.label("新 " + c.after().display());
            }
        if (!focus.isEmpty()) for (String item : diff.impacts(focus)) ui.label(item);
        if (ui.report != null)
            for (var error : ui.report) if (error.startsWith("待处理")) ui.label(error);
    }

    private <E extends Enum<E>> void choose(
            E[] values, E current, Function<E, String> name, Consumer<E> apply) {
        ui.options(
                Arrays.stream(values).map(Enum::name).toList(),
                current.name(),
                v -> name.apply(Enum.valueOf(current.getDeclaringClass(), v)),
                v -> ui.edit(() -> apply.accept(Enum.valueOf(current.getDeclaringClass(), v))));
    }

    private void end(String id) {
        var s = p().station;
        var e = s.ends.get(id);
        var a = s.profile(id);
        ui.label(
                p().plan.signals.get(id).number()
                        + " · "
                        + s.title(id)
                        + (e.lineName().isBlank() ? "" : " (" + e.lineName() + ")"));
        var t = s.terminal(id);
        ui.label("本端端子 · " + (t == null ? "未安装" : t.id().toString().substring(0, 8)));
        if (t != null) {
            ui.label("本排方向名称 · " + (t.directionName().isBlank() ? "未填" : t.directionName()));
            ui.button("查询端子现场状态", () -> ui.disk.diagnose(t.id()));
            for (var binding : p().edits.externalBindings.entrySet()) {
                var local = binding.getValue().channel().local();
                if (local == null || !local.terminalId().equals(t.id())) continue;
                var page = InterlockingProject.Page.parse(binding.getKey());
                ui.button(
                        local.direction()
                                + " "
                                + local.port()
                                + " · "
                                + p().name(page.owner())
                                + " "
                                + page.member(),
                        () -> ui.select(page.owner()));
            }
        }
        if (t != null && t.head() != null)
            ui.label(
                    "计轴头 · "
                            + t.head().id().toString().substring(0, 8)
                            + (t.intoPositive() ? " 正向入区间" : " 反向入区间")
                            + (a.axle() ? "（实测）" : "（未采用）"));
        if (!e.interval().isBlank()) ui.label("区间 · " + p().name(e.interval()));
        if (!s.problem(id).isBlank()) ui.label(s.problem(id));
        var lines = new LinkedHashMap<String, String>();
        for (var k : s.ends.values())
            if (k.area().equals(e.area())) lines.put(s.line(k.gate()), s.lineTitle(k.gate()));
        for (var paper : p().sheets)
            if (paper.id().toString().equals(e.area()))
                for (var l : paper.lines()) lines.put(l.id().toString(), l.name());
        lines.putIfAbsent(id, p().plan.signals.get(id).number() + " 独立方向");
        ui.options(
                List.copyOf(lines.keySet()),
                s.line(id),
                lines::get,
                v ->
                        ui.edit(
                                () -> {
                                    s.data.lines.put(id, v);
                                    s.data.names.putIfAbsent(v, lines.get(v));
                                }));
        choose(
                LineLayout.values(),
                a.layout(),
                v -> v.title,
                v ->
                        s.configure(
                                id,
                                new Profile(
                                        v,
                                        a.use(),
                                        a.equipment(),
                                        a.detection(),
                                        a.mode(),
                                        a.reverse(),
                                        a.minor())));
        choose(Use.values(), a.use(), v -> v.title, v -> s.configure(id, a.withUse(v)));
        choose(
                BlockEquipment.values(),
                a.equipment(),
                v -> v.title,
                v ->
                        s.configure(
                                id,
                                new Profile(
                                        a.layout(),
                                        a.use(),
                                        v,
                                        a.detection(),
                                        a.mode(),
                                        a.reverse(),
                                        a.minor())));
        choose(
                Detection.values(),
                a.detection(),
                v -> v.title,
                v ->
                        s.configure(
                                id,
                                new Profile(
                                        a.layout(),
                                        a.use(),
                                        a.equipment(),
                                        v,
                                        a.mode(),
                                        a.reverse(),
                                        a.minor())));
        choose(
                BlockMode.values(),
                a.mode(),
                v -> v.title,
                v ->
                        s.configure(
                                id,
                                new Profile(
                                        a.layout(),
                                        a.use(),
                                        a.equipment(),
                                        a.detection(),
                                        v,
                                        a.reverse(),
                                        a.minor())));
        ui.button(
                "反方向运行 · " + (a.reverse() ? "允许" : "不允许"),
                () ->
                        ui.edit(
                                () ->
                                        s.configure(
                                                id,
                                                new Profile(
                                                        a.layout(),
                                                        a.use(),
                                                        a.equipment(),
                                                        a.detection(),
                                                        a.mode(),
                                                        !a.reverse(),
                                                        a.minor()))));
        if (!a.equipment().automatic())
            ui.button(
                    a.minor() ? "次要线路" : "主要线路",
                    () ->
                            ui.edit(
                                    () ->
                                            s.configure(
                                                    id,
                                                    new Profile(
                                                            a.layout(),
                                                            a.use(),
                                                            a.equipment(),
                                                            a.detection(),
                                                            a.mode(),
                                                            a.reverse(),
                                                            !a.minor()))));
        ui.label("预计生成 · " + a.components());
        for (var group : s.directionGroups())
            if (group.ends().size() > 1 && group.ends().contains(e))
                ui.button(
                        "应用至 " + group.name() + " 组 " + group.ends().size() + " 个站口",
                        () -> ui.edit(() -> s.configureGroup(group, a)));
    }

    boolean inspect() {
        if (!active()) return false;
        if (diff != null) {
            diffInspector();
            return true;
        }
        var p = p();
        var s = p.station;
        String id = ui.selected;
        if (p.plan.of(Kind.AREA).contains(id)) {
            for (var sheet : p.available) {
                var list = s.data.managedAreas;
                int index = list.indexOf(sheet.id());
                if (index < 0) {
                    ui.button("纳入管辖 · " + sheet.name(), () -> ui.edit(() -> list.add(sheet.id())));
                } else {
                    ui.button(
                            (index + 1) + " · " + sheet.name(),
                            () -> ui.select(sheet.id().toString()));
                    if (index > 0)
                        ui.button(
                                "上移 · " + sheet.name(),
                                () -> ui.edit(() -> Collections.swap(list, index, index - 1)));
                    if (list.size() > 1)
                        ui.button(
                                "移出管辖 · " + sheet.name(),
                                () -> ui.edit(() -> list.remove(sheet.id())));
                }
            }
            ui.label("站端线路");
            for (var e : s.ends.values())
                if (s.manages(e.area()))
                    ui.button(
                            p.name(e.gate()) + " · " + s.profile(e.gate()).equipment().title,
                            () -> ui.select(e.gate()));
            ui.button("查看设计差异", () -> open(new StationDiff(p)));
        }
        if (!candidate.isEmpty()) {
            previewChoices();
            return true;
        }
        if (p.plan.of(Kind.STOCK).contains(id)) {
            ui.label(s.stockUse.getOrDefault(id, "股道") + " · 所属区段");
            for (String k : p.members(id)) ui.button(p.name(k), () -> ui.select(k));
            ui.label("两端信号机");
            for (String k : s.stockSignals(id)) ui.button(p.name(k), () -> ui.select(k));
            var ways = s.stockRoutes(id);
            ui.label("相关进路 · " + ways.size());
            for (var w : ways) ui.button(p.name(w.id()), () -> ui.select(w.id()));
            return true;
        }
        if (s.ends.containsKey(id)) end(id);
        if (p.plan.arms.containsKey(id)) {
            if (s.flanks.forks.containsKey(id))
                ui.button(
                        pick.equals("定位") ? "取消选定位" : "图上指定定位",
                        () -> {
                            pick = pick.equals("定位") ? "" : "定位";
                            refresh();
                            ui.status(pick.isEmpty() ? "已取消" : "点选岔后的定位分支");
                        });
            if (p.edits.paired.containsKey(id))
                ui.button(
                        "解除双动",
                        () -> {
                            ui.edit(() -> p.bus.pair(id, ""));
                            ui.select(id);
                        });
            else
                ui.button(
                        pick.equals("配对") ? "取消配对" : "图上选择另一端",
                        () -> {
                            pick = pick.equals("配对") ? "" : "配对";
                            refresh();
                            ui.status(pick.isEmpty() ? "已取消" : "点选另一台转辙机");
                        });
        }
        if (p.plan.signals.containsKey(id)) {
            ui.label("实装 · " + String.join(" ", p.lamps(id)));
            if (p.plan.signals.get(id).kind() == SignalKind.EXIT) {
                var gen = new Departure6502(p, p.plan.devices.get(id).area());
                try {
                    var d = gen.classify(id, gen.ways(id));
                    ui.label(
                            (d.dual() ? "LXZ + 2LXF" : "LXZ + 1LXF")
                                    + " · 表示 "
                                    + d.outlets().size()
                                    + " 方向");
                } catch (IllegalArgumentException ex) {
                    ui.label(ex.getMessage());
                }
            }
        }
        if (p.plan.of(Kind.TRACK).contains(id))
            ui.button(
                    s.data.safetyTracks.contains(id) ? "用途 · 安全线 / 避难线" : "用途 · 普通轨道",
                    () ->
                            ui.edit(
                                    () -> {
                                        if (!s.data.safetyTracks.remove(id))
                                            s.data.safetyTracks.add(id);
                                    }));
        if (p.enabledRoutes.contains(id)) route(id);
        return false;
    }

    private void changePoints(String route, Runnable action) {
        var before = p().conflicts(route);
        ui.edit(action);
        var after = p().conflicts(route);
        var changes = new ArrayList<String>();
        changedReasons(changes, "＋ ", after, before);
        changedReasons(changes, "− ", before, after);
        impacts = changes;
        ui.status(p().name(route) + " · 敌对原因变化 " + changes.size() + " 项");
    }

    private void changedReasons(
            List<String> lines,
            String sign,
            Map<String, List<String>> now,
            Map<String, List<String>> previous) {
        now.forEach(
                (other, reasons) -> {
                    for (String reason : reasons)
                        if (!previous.getOrDefault(other, List.of()).contains(reason))
                            lines.add(sign + p().name(other) + " · " + reason);
                });
    }

    private void route(String id) {
        var p = p();
        var s = p.station;
        var w = p.plan.ways.get(id);
        var r = s.data.routes.get(id);
        if (!p.plan.terminal(w).equals(w.to()))
            ui.label(
                    "终端按钮 "
                            + p.plan.signals.get(p.plan.terminal(w)).number()
                            + " LA · 股道末端 "
                            + p.plan.signals.get(w.to()).number());
        if (s.ends.containsKey(w.to()))
            ui.label(s.title(w.to()) + " " + s.profile(w.to()).equipment().title);
        for (var stock : s.stockUse.keySet())
            if (!Collections.disjoint(p.members(stock), w.tracks()))
                ui.label(p.name(stock) + " · " + s.stockUse.get(stock));
        String departure = s.departureProblem(w);
        if (!departure.isEmpty()) ui.label(departure);
        for (var check : new StationClearance(p).forRoute(w)) {
            String bypass = check.isolator().isEmpty() ? "" : " 或 " + p.name(check.isolator())
                    + (check.isolateNormal() ? "定位" : "反位") + "隔开";
            ui.label("超限绝缘 · " + p.name(check.track()) + " 空闲" + bypass);
        }
        var crossing = s.flanks.crossingGuards(w);
        var conflict = s.pairConflict(w);
        if (!conflict.isEmpty()) ui.label(conflict);
        for (var group : p.edits.groups.entrySet())
            if (group.getValue().members().contains(id)) ui.label("所属 · " + p.name(group.getKey()));
        ui.button("查看引用", ui::references);
        for (boolean guard : List.of(true, false)) {
            var map = guard ? r.guards() : r.followers();
            ui.label(guard ? "防护道岔" : "带动道岔");
            if (guard) for (String point : crossing)
                ui.label(p.name(point) + " · 交叉渡线定位防护");
            for (var item : map.entrySet()) {
                String k = item.getKey();
                boolean reverse = item.getValue();
                if (guard && !reverse && crossing.contains(k)) continue;
                ui.button(
                        p.name(k) + (reverse ? " · 反位" : " · 定位"),
                        () -> {
                            focus = k;
                            highlight = approach(w, k);
                            refresh();
                        });
                if (focus.equals(k)) {
                    ui.button(
                            "改为" + (reverse ? "定位" : "反位"),
                            () ->
                                    changePoints(
                                            id,
                                            () ->
                                                    DesignOperations.routePoints(
                                                            p(),
                                                            id,
                                                            k,
                                                            guard
                                                                    ? DesignOperations.RoutePoints
                                                                            .GUARDS
                                                                    : DesignOperations.RoutePoints
                                                                            .FOLLOWERS,
                                                            !reverse)));
                    ui.button(
                            "移除",
                            () ->
                                    changePoints(
                                            id,
                                            () ->
                                                    DesignOperations.routePoints(
                                                            p(),
                                                            id,
                                                            k,
                                                            guard
                                                                    ? DesignOperations.RoutePoints
                                                                            .GUARDS
                                                                    : DesignOperations.RoutePoints
                                                                            .FOLLOWERS,
                                                            null)));
                }
            }
            String mode = guard ? "防护" : "带动";
            ui.button(
                    pick.equals(mode) ? "取消选岔" : "＋ " + mode + "道岔",
                    () -> {
                        pick = pick.equals(mode) ? "" : mode;
                        ui.status(pick.isEmpty() ? "已取消" : "在站场图上点选进路外道岔");
                        refresh();
                    });
        }
        if (!pick.isEmpty()) ui.label("点选进路外道岔");
        if (!impacts.isEmpty()) {
            ui.label("本次修改 · 敌对原因变化");
            impacts.forEach(ui::label);
        }
        for (var c : s.flanks.candidates(w))
            if (!c.certain() && !r.guards().containsKey(c.point()))
                ui.button(
                        "待核对 · " + p.name(c.point()),
                        () -> {
                            focus = c.point();
                            highlight = new HashSet<>(c.approach());
                            refresh();
                        });
    }

    private Set<String> approach(Way w, String id) {
        return p().station.flanks.candidates(w).stream()
                .filter(c -> c.point().equals(id))
                .findFirst()
                .map(c -> Set.copyOf(c.approach()))
                .orElse(Set.of());
    }

    boolean pick(String id, String span) {
        if (!active()) return false;
        if (preview()) return true;
        var p = p();
        if (pick.equals("配对")) {
            if (!p.plan.arms.containsKey(id)) {
                ui.status("请点选道岔");
                return true;
            }
            ui.edit(() -> p.bus.pair(ui.selected, id));
            ui.select(ui.selected);
            ui.status(p.name(ui.selected) + "、" + p.name(id) + " 已配对");
            return true;
        }
        if (pick.equals("定位")) {
            String point = ui.selected;
            var fork = p.station.flanks.forks.get(point);
            if (fork == null
                    || !fork.normal().span().equals(span) && !fork.reverse().span().equals(span)) {
                ui.status("点选道岔后的两条分支之一");
                return true;
            }
            if (fork.reverse().span().equals(span)) {
                String arm =
                        p.plan.arms.get(point).stream()
                                .filter(k -> !k.equals(p.normal(point)))
                                .findFirst()
                                .orElseThrow();
                ui.edit(() -> DesignOperations.setNormal(p, point, arm));
            }
            ui.select(point);
            highlight = Set.of(span);
            ui.status(p.name(point) + " 已指定定位");
            return true;
        }
        if (!pick.isEmpty() && p.enabledRoutes.contains(ui.selected)) {
            var w = p.plan.ways.get(ui.selected);
            if (!p.plan.arms.containsKey(id) || w.points().containsKey(id)) {
                ui.status("请选择进路外道岔");
                return true;
            }
            if (p.station.flanks.crossingGuards(w).contains(id)) {
                ui.status("交叉渡线要求该道岔防护在定位");
                return true;
            }
            boolean reverse =
                    p.station.flanks.candidates(w).stream()
                            .anyMatch(c -> id.equals(c.point()) && c.reverse());
            changePoints(
                    ui.selected,
                    () ->
                            DesignOperations.routePoints(
                                    p(),
                                    ui.selected,
                                    id,
                                    pick.equals("防护")
                                            ? DesignOperations.RoutePoints.GUARDS
                                            : DesignOperations.RoutePoints.FOLLOWERS,
                                    reverse));
            focus = id;
            highlight = approach(w, id);
            ui.status(p.name(w.id()) + " · " + pick + " " + p.name(id) + (reverse ? " 反位" : " 定位"));
            pick = "";
            refresh();
            return true;
        }
        if (!choices.isEmpty()) {
            var hit =
                    choices.stream()
                            .filter(w -> w.spans().contains(span) || w.points().containsKey(id))
                            .toList();
            if (hit.size() == 1) {
                preview(hit.getFirst());
                return true;
            }
        }
        if (!span.isEmpty() && choices.isEmpty()) {
            var gates =
                    p.station.ends.keySet().stream()
                            .filter(
                                    g ->
                                            p
                                                    .bus
                                                    .topology
                                                    .legs(p.plan.sites.get(g))
                                                    .values()
                                                    .stream()
                                                    .anyMatch(l -> l.span().equals(span)))
                            .toList();
            if (gates.size() == 1) {
                ui.select(gates.getFirst());
                return true;
            }
        }
        return false;
    }

    void alternatives(List<Way> ways) {
        table = "进路";
        if (ways.size() == 1 && p().enabledRoutes.contains(ways.getFirst().id())) {
            ui.select(ways.getFirst().id());
            return;
        }
        choices = ways;
        preview(ways.getFirst());
    }

    private void preview(Way w) {
        candidate = w.id();
        highlight = Set.copyOf(w.spans());
        ui.status("点击经由位置或在右侧选择路径");
        refresh();
    }

    private void previewChoices() {
        var p = p();
        ui.label("选择走向");
        for (var w : choices) {
            var via = new StringJoiner(" ");
            w.points().forEach((k, v) -> via.add(p.name(k) + (v.equals(p.normal(k)) ? "定" : "反")));
            ui.button(
                    (w.id().equals(candidate) ? "● " : "") + Math.round(w.length()) + " m  " + via,
                    () -> preview(w));
        }
        var way = p.plan.ways.get(candidate);
        if (way == null) return;
        if (p.enabledRoutes.contains(candidate)) ui.button("编辑进路", () -> ui.select(candidate));
        else
            ui.button(
                    "新增进路",
                    () -> {
                        ui.edit(() -> DesignOperations.addRoute(p(), way.id()));
                        ui.select(way.id());
                    });
        ui.button(
                "取消选路",
                () -> {
                    clearSelection();
                    refresh();
                });
    }
}
