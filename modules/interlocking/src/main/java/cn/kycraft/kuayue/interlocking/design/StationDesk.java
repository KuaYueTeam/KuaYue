package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.*;

/** The station drawing, table and inspector operate on the same selection. */
final class StationDesk {
    private final DesignLayout ui;
    enum Tool {
        SELECT("选取"), ROUTE("画进路"), NORMAL("指定定位"), PAIR("双动配对"),
        GUARD("防护道岔"), FOLLOW("带动道岔");

        final String title;

        Tool(String title) {
            this.title = title;
        }
    }

    private Tool tool = Tool.SELECT;
    private String table = "区间", candidate = "", focus = "";
    private List<Way> choices = List.of();
    private Set<String> highlight = Set.of();
    private StationDiff diff;
    private List<StationDiff.Change> review = List.of();
    private StationDiff.Change focusedChange;
    private boolean expanded;
    private final Map<String, Integer> colors = new HashMap<>();
    private String filter = "";
    private String stock = "";
    private record Impact(String route, String text) {}
    private List<Impact> impacts = List.of();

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
        review = List.of();
        focusedChange = null;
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
        stock = candidate = focus = "";
        tool = Tool.SELECT;
        impacts = List.of();
        choices = List.of();
        highlight = Set.of();
    }

    void selected(String id) {
        if (!active()) return;
        String previous = stock;
        clearSelection();
        var p = p();
        if (p.station.ends.containsKey(id) && !table.equals("信号显示")) table = "区间";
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

    void locateProblem(String id) {
        ui.root.modes.go(DesignModes.Mode.STATION);
        if (p().station.ends.containsKey(id)) table = "区间";
        ui.select(id);
        ui.inspector.verticalScroller.setValue(0f);
        ui.root.modes.tools();
        ui.frame();
    }

    void compare() {
        if (!ui.busy() && !preview()) open(new StationDiff(p()));
    }

    boolean inPreview(String id) {
        return highlight.contains(id) || id.equals(focus);
    }

    String focused() {
        return focus;
    }

    Tool tool() {
        return tool;
    }

    boolean picking() {
        return active() && tool != Tool.SELECT;
    }

    boolean candidate(String id) {
        return id.equals(candidate);
    }

    boolean drawingRoute() {
        return active() && tool == Tool.ROUTE;
    }

    boolean cancelTool() {
        if (tool == Tool.SELECT && choices.isEmpty()) return false;
        clearSelection();
        ui.start = "";
        ui.status("");
        refresh();
        return true;
    }

    void tool(Tool next) {
        if (!active() || preview() || ui.busy()) return;
        if (next == tool) next = Tool.SELECT;
        if (next == Tool.ROUTE && p().plan.ways.containsKey(ui.selected)) ui.select(ui.primary());
        clearSelection();
        ui.start = "";
        tool = next;
        if (tool == Tool.ROUTE) {
            table = "进路";
            if (p().plan.signals.containsKey(ui.selected)) ui.start = ui.selected;
        } else if (tool == Tool.PAIR || tool == Tool.NORMAL) {
            table = "道岔";
        } else if (tool == Tool.GUARD || tool == Tool.FOLLOW) {
            table = "进路";
        }
        ui.status("");
        refresh();
    }

    boolean sameStation(String id) {
        var w = p().plan.ways.get(ui.selected);
        return w == null || w.area().equals(p().plan.devices.get(id).area());
    }

    boolean acceptsPoint(String id) {
        if (tool == Tool.PAIR) return !id.equals(ui.selected) && !p().edits.paired.containsKey(id);
        if (tool == Tool.NORMAL) return !choosingBranch() && p().station.flanks.forks.containsKey(id);
        if (tool != Tool.GUARD && tool != Tool.FOLLOW) return false;
        var w = p().plan.ways.get(ui.selected);
        return w != null && !w.points().containsKey(id)
                && !p().station.flanks.crossingGuards(w).contains(id);
    }

    boolean choosingBranch() {
        return tool == Tool.NORMAL && p().station.flanks.forks.containsKey(ui.selected);
    }

    boolean normalBranch(String span) {
        if (tool != Tool.NORMAL) return false;
        var fork = p().station.flanks.forks.get(ui.selected);
        return fork != null && (fork.normal().span().equals(span) || fork.reverse().span().equals(span));
    }

    private void cell(UIElement row, String value, int color, int flex) {
        var l = new Label().setText(Component.literal(value).withColor(color));
        l.textStyle(s -> s.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
        var column = new UIElement().layout(a -> a.flex(flex).minWidth(0).paddingRight(4));
        column.addChild(l.layout(a -> a.widthPercent(100).height(12)).setOverflowVisible(false));
        row.addChild(column.setOverflowVisible(false));
    }

    private void row(ScrollerView list, String id, String a, String b, String c, int color) {
        var line = line();
        if (id.equals(ui.selected)) ui.root.modes.trackRow(line);
        DesignLayout.highlightRow(line, () -> id.equals(ui.selected));
        cell(line, a, color, 2);
        cell(line, b, 0xffd4deea, 3);
        cell(line, c, color, 3);
        line.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0) ui.pickObject(id);
                });
        line.addEventListener(UIEvents.MOUSE_ENTER, e -> ui.hovered = id);
        line.addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    if (ui.hovered.equals(id)) ui.hovered = "";
                });
        ui.row(list, line, 16);
    }

    // Presentation order only. Never reorder the compiled plan or the map geometry.
    <T> Collection<T> bySheet(Collection<T> rows, Function<T, String> area) {
        var order = p().station.data.managedAreas;
        if (order.size() < 2) return rows;
        var rank = new HashMap<String, Integer>();
        for (int i = 0; i < order.size(); i++) rank.put(order.get(i).toString(), i);
        return rows.stream().sorted(Comparator.comparingInt(
                item -> rank.getOrDefault(area.apply(item), Integer.MAX_VALUE))).toList();
    }

    boolean table(ScrollerView list, UIElement fixed) {
        var p = p();
        var s = p.station;
        if (diff != null) {
            diffTable(list, fixed);
            return true;
        }
        var tabs = line();
        for (var name : List.of("区间", "道岔", "股道", "进路", "信号显示")) {
            tabs.addChild(DesignTools.control(name, table.equals(name),
                    () -> {
                        table = name;
                        if (name.equals("进路") && p.plan.of(Kind.STOCK).contains(ui.selected))
                            stock = ui.selected;
                        list.verticalScroller.setValue(0f);
                        ui.start = "";
                        ui.root.modes.refresh();
                    }).layout(l -> l.width(name.length() * 11 + 18).height(15)));
        }
        fixed.addChild(tabs.layout(l -> l.widthPercent(100).height(19).flexShrink(0)));
        if (table.equals("进路")) return false;
        for (var d : bySheet(p.plan.devices.values(), Device::area)) {
            String id = d.id();
            if (!s.data.managedAreas.isEmpty() && !s.manages(d.area())) continue;
            int fg = id.equals(ui.selected) ? 0xffffffff : 0xffdae3ed;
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
                            profile.equipment().title + (profile.outside()
                                    ? " · " + profile.detection().title + " · " + profile.mode().title : "")
                                    + (profile.reverse() ? " · 可反向" : ""),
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
        // Show direct device changes first and collocate derived rows of the same field.
        // Keep StationDiff's selection and apply order independent of presentation.
        review = d.changes.stream().sorted(Comparator
                .comparing((StationDiff.Change c) -> drawing().plan.ways.containsKey(c.subject().id())
                        || p().plan.ways.containsKey(c.subject().id()))
                .thenComparing(c -> c.subject().field())).toList();
        filter = "";
        ui.status("站场差异 · " + diff.changes.size() + " 项");
        if (ui.update != null) ui.canvas.reset();
        if (!review.isEmpty()) focusChange(review.getFirst());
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
        if (diff != null) {
            if (inPreview(id)) return 0xff70ceff;
            return colors.containsKey(id) && focus.isEmpty() ? colors.get(id) : fallback;
        }
        if (highlight.contains(id)
                || id.equals(focus)
                || id.equals(p().edits.paired.get(ui.selected))) return 0xffffca57;
        if (!drawingRoute() && p().plan.ways.containsKey(ui.selected)) {
            var w = p().plan.ways.get(ui.selected);
            if (w.from().equals(id)
                    || p().plan.terminal(w).equals(id)
                    || w.points().containsKey(id)) return 0xff75c9ff;
        }
        if (ui.selected.equals(id)) return 0xff75c9ff;
        if (p().station.ends.containsKey(id) && !p().station.problem(id).isEmpty())
            return 0xffedaa4b;
        return fallback;
    }

    private void focusChange(StationDiff.Change change) {
        if (!change.equals(focusedChange)) expanded = false;
        focusedChange = change;
        focus = change.subject().id();
        highlight = drawing().plan.devices.containsKey(focus)
                ? drawing().spanIds(focus) : p().spanIds(focus);
        ui.inspector.verticalScroller.setValue(0f);
        if (p().objects.containsKey(focus)) {
            ui.browser.reveal(focus);
            ui.dirtyTree = true;
        }
        ui.dirtyInspector = true;
    }

    private void applyDiff() {
        if (ui.update != null) {
            ui.disk.applySurvey();
            return;
        }
        ui.edit(diff::apply);
        reset();
        ui.status("站场变更已应用");
        ui.trial.reset(p());
        ui.root.current.trialLog.clear();
        if (!p().objects.containsKey(ui.selected)) ui.select(ui.primary());
        refresh();
    }

    boolean cancelDiff() {
        if (diff == null) return false;
        if (ui.disk.waiting()) return true;
        if (ui.update != null) ui.disk.cancelSurvey();
        else {
            reset();
            ui.status("");
            refresh();
        }
        return true;
    }

    private void diffFilter(String kind, ScrollerView list) {
        filter = kind;
        list.verticalScroller.setValue(0f);
        review.stream().filter(c -> filter.isEmpty() || filter.equals(c.type().title))
                .findFirst().ifPresent(this::focusChange);
        refresh();
    }

    private static String diffValue(StationDiff.Fact f) {
        if (f == null) return "—";
        String display = f.display();
        String prefix = f.name() + " ";
        return display.startsWith(prefix) ? display.substring(prefix.length()) : display;
    }

    record Compared(String oldValue, String newValue) {}

    // Remove shared context only at field boundaries. The inspector keeps the complete values.
    static Compared compareFields(String oldValue, String newValue) {
        if (oldValue.equals(newValue)) return new Compared(oldValue, newValue);
        var fields = changedPart(oldValue, newValue, " ");
        if (fields.oldValue().contains(" ") || fields.newValue().contains(" ")) return fields;
        return changedPart(fields.oldValue(), fields.newValue(), "、");
    }

    private static Compared changedPart(String oldValue, String newValue, String separator) {
        String[] a = oldValue.split(separator, -1), b = newValue.split(separator, -1);
        int first = 0, left = a.length, right = b.length;
        while (first < Math.min(left, right) && a[first].equals(b[first])) ++first;
        while (left > first && right > first && a[left - 1].equals(b[right - 1])) {
            --left;
            --right;
        }
        if (left == first || right == first) {
            if (first > 0) --first;
            else if (left < a.length && right < b.length) {
                ++left;
                ++right;
            }
        }
        return new Compared(String.join(separator, Arrays.copyOfRange(a, first, left)),
                String.join(separator, Arrays.copyOfRange(b, first, right)));
    }

    private void diffTable(ScrollerView list, UIElement fixed) {
        var bar = line();
        bar.addChild(DesignTools.control("全部", filter.isEmpty(), () -> diffFilter("", list))
                .layout(l -> l.width(36).height(15)));
        for (var t : StationDiff.Type.values()) {
            var count = diff.changes.stream().filter(c -> c.type() == t).count();
            if (count == 0) continue;
            bar.addChild(DesignTools.control(t.title + " " + count, t.title.equals(filter),
                    () -> diffFilter(t.title, list)).layout(l -> l.width(49).height(15)));
        }
        bar.addChild(new UIElement().layout(l -> l.flex(1)));
        action(bar, "取消预览", 56, this::cancelDiff);
        long count = diff.changes.stream().filter(c -> diff.selected.contains(c.key()) || diff.keeping(c)).count();
        if (count > 0 || ui.update != null)
            action(bar, count == 0 ? "更新底图" : "应用 " + count + " 项", 69, this::applyDiff);
        fixed.addChild(bar.layout(l -> l.height(18).widthPercent(100)));
        var header = line();
        header.addChild(new UIElement().layout(l -> l.width(18)));
        cell(header, "变化", 0xffb5c7dc, 1);
        cell(header, "对象", 0xffb5c7dc, 3);
        cell(header, "原值", 0xffb5c7dc, 4);
        cell(header, "新值", 0xffb5c7dc, 4);
        fixed.addChild(header.layout(l -> l.height(14).widthPercent(100)));
        for (var c : review) {
            if (!filter.isEmpty() && !filter.equals(c.type().title)) continue;
            var r = line();
            if (c.equals(focusedChange)) ui.root.modes.trackRow(r);
            DesignLayout.highlightRow(r, () -> c.equals(focusedChange));
            if (c.optional())
                action(r, diff.selected.contains(c.key()) ? "✓" : "□", 18, () -> {
                    if (ui.disk.waiting()) return;
                    diff.toggle(c);
                    ui.disk.shareChoices(diff);
                    refresh();
                });
            else r.addChild(new UIElement().layout(l -> l.width(18)));
            cell(r, c.type().title, c.type().color, 1);
            cell(r, c.subject().name() + " · " + c.subject().field(), 0xffe9eef5, 3);
            var values = compareFields(diffValue(c.before()), diffValue(c.after()));
            cell(r, values.oldValue(), 0xffd2dbe4, 4);
            cell(r, values.newValue(), 0xfff2f6fa, 4);
            r.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                if (e.button == 0) focusChange(c);
            });
            ui.row(list, r, 17);
        }
    }

    void diffInspector() {
        ui.heading.setText(Component.literal("站场差异 · " + diff.changes.size() + " 项"));
        for (var c : diff.changes)
            if (c.equals(focusedChange)) {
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
                if (c.before() != null) ui.paragraph("原 " + c.before().display(), 0xc2cbd6);
                if (!c.current().isEmpty())
                    ui.label((c.subject().field().equals("防护道岔") ? "人工 " : "") + c.current());
                if (c.after() != null) ui.paragraph("新 " + c.after().display(), 0xf3f7ff);
            }
        if (!focus.isEmpty()) {
            var impacts = diff.impacts(focus);
            if (!impacts.isEmpty()) {
                ui.button((expanded ? "− " : "+ ") + "引用与影响  " + impacts.size(), () -> {
                    expanded = !expanded;
                    ui.dirtyInspector = true;
                });
                if (expanded) for (String item : impacts) ui.label(item);
            }
        }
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

    private Set<String> groupPreview = Set.of();
    private UIElement previewRows;

    boolean grouped(String id) {
        return previewRows != null && ui.root.isAncestorOf(previewRows) && groupPreview.contains(id);
    }

    private static List<String> settings(Profile a) {
        return List.of(a.layout().title, a.use().title, a.equipment().title, a.detection().title,
                a.mode().title, a.reverse() ? "允许反向" : "禁止反向", a.minor() ? "次要线路" : "主要线路");
    }

    private void reviewGroup(StationDesign s, DirectionGroup group, Profile next) {
        var rows = new ScrollerView();
        var members = new HashSet<String>();
        int size = 0;
        boolean changed = false;
        var after = settings(next);
        for (var end : group.ends()) {
            String gate = end.gate();
            members.add(gate);
            var before = settings(s.profile(gate));
            boolean first = true;
            for (int i = 0; i < before.size(); i++) {
                if (before.get(i).equals(after.get(i))) continue;
                changed = true;
                var r = line();
                cell(r, first ? p().name(gate) : "", 0xf3f7ff, 2);
                cell(r, before.get(i), 0xc2cbd6, 3);
                cell(r, "→  " + after.get(i), 0x91dcff, 4);
                ui.row(rows, r, 17);
                first = false;
                size++;
            }
            if (first) {
                var r = line();
                cell(r, p().name(gate), 0xd8e2ee, 2);
                cell(r, "—", 0xc2cbd6, 7);
                ui.row(rows, r, 17);
                size++;
            }
        }
        int height = Math.min(154, size * 17 + 5);
        previewRows = rows;
        groupPreview = members;
        ui.decision(group.name(), rows.layout(l -> l.height(height).widthPercent(100)), 336,
                "应用到整组", changed ? () -> ui.edit(() -> s.configureGroup(group, next)) : null, null);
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
        if (!s.problem(id).isBlank()) ui.problem(s.problem(id));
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
                ui.button("应用至 " + group.name() + " 组 " + group.ends().size() + " 个站口",
                        () -> reviewGroup(s, group, a));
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
        if (drawingRoute() && candidate.isEmpty()) {
            ui.heading.setText(Component.literal(ui.start.isEmpty() ? tool.title : p.name(ui.start) + " →"));
            if (!ui.start.isEmpty()) {
                var seen = new LinkedHashSet<String>();
                for (var way : p.plan.ways.values()) {
                    if (!way.from().equals(ui.start)) continue;
                    String target = p.plan.terminal(way);
                    if (p.plan.signals.containsKey(target) && seen.add(target))
                        ui.button(p.name(target), () -> ui.mapPick(target));
                }
            }
            return true;
        }
        if (p.plan.of(Kind.AREA).contains(id)) {
            var list = s.data.managedAreas;
            var ordered = new ArrayList<>(p.available);
            ordered.sort(Comparator.comparingInt(sheet -> {
                int rank = list.indexOf(sheet.id());
                return rank < 0 ? Integer.MAX_VALUE : rank;
            }));
            for (var sheet : ordered) {
                int index = list.indexOf(sheet.id());
                if (index < 0) {
                    ui.button("纳入管辖 · " + sheet.name(), () -> ui.edit(() -> list.add(sheet.id())));
                } else {
                    var controls = line();
                    String key = sheet.id().toString();
                    String title = (index + 1) + " · " + sheet.name();
                    int room = ui.panelWidth(ui.inspector) - (list.size() > 1 ? 80 : 12);
                    var name = DesignTools.control(DesignLayout.clip(title, Math.max(18, room)),
                            key.equals(id), () -> ui.select(key)).layout(l -> l.flex(1).height(16));
                    name.style(style -> style.tooltips(Component.literal(title)));
                    controls.addChild(name);
                    if (index > 0)
                        action(controls, "上移", 26, () -> ui.edit(() -> Collections.swap(list, index, index - 1)));
                    if (list.size() > 1)
                        action(controls, "移出", 26, () -> ui.edit(() -> list.remove(sheet.id())));
                    ui.row(ui.inspector, controls, 19);
                }
            }
            ui.label("站端线路");
            for (var e : bySheet(s.ends.values(), end -> end.area()))
                if (s.manages(e.area()))
                    ui.button(
                            p.name(e.gate()) + " · " + s.profile(e.gate()).equipment().title,
                            () -> ui.select(e.gate()));
            return true;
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
            if (p.edits.paired.containsKey(id))
                ui.button("解除双动", () -> {
                    ui.edit(() -> p.bus.pair(id, ""));
                    ui.select(id);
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
        var changes = new ArrayList<Impact>();
        changedReasons(changes, "＋ ", after, before);
        changedReasons(changes, "− ", before, after);
        impacts = changes;
        ui.status(p().name(route) + " · 敌对原因变化 " + changes.size() + " 项");
    }

    private void changedReasons(
            List<Impact> lines,
            String sign,
            Map<String, List<String>> now,
            Map<String, List<String>> previous) {
        now.forEach(
                (other, reasons) -> {
                    for (String reason : reasons)
                        if (!previous.getOrDefault(other, List.of()).contains(reason))
                            lines.add(new Impact(other, sign + p().name(other) + " · " + reason));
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
        }
        if (!impacts.isEmpty()) {
            ui.label("本次修改 · 敌对原因变化");
            impacts.forEach(impact -> ui.routeLabel(impact.route(), impact.text()));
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
        if (preview()) {
            for (var change : diff.changes)
                if (change.subject().id().equals(id) && (filter.isEmpty() || filter.equals(change.type().title))) {
                    focusChange(change);
                    break;
                }
            return true;
        }
        var p = p();
        if (tool == Tool.ROUTE && choices.isEmpty()) {
            if (p.enabledRoutes.contains(id)) ui.select(id);
            else if (p.plan.signals.containsKey(id)) ui.mapPick(id);
            return true;
        }
        if ((tool == Tool.PAIR || tool == Tool.NORMAL) && !p.plan.arms.containsKey(ui.selected)
                || (tool == Tool.GUARD || tool == Tool.FOLLOW) && !p.enabledRoutes.contains(ui.selected)) {
            boolean point = tool == Tool.PAIR || tool == Tool.NORMAL;
            if (point ? p.plan.arms.containsKey(id) && acceptsPoint(id) : p.enabledRoutes.contains(id)) {
                Tool operation = tool;
                ui.select(id);
                tool = operation;
            }
            return true;
        }
        if (tool == Tool.PAIR) {
            if (!p.plan.arms.containsKey(id) || !acceptsPoint(id)) {
                ui.status("请点选道岔");
                return true;
            }
            ui.edit(() -> p.bus.pair(ui.selected, id));
            ui.select(ui.selected);
            ui.status(p.name(ui.selected) + "、" + p.name(id) + " 已配对");
            return true;
        }
        if (tool == Tool.NORMAL) {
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
        if ((tool == Tool.GUARD || tool == Tool.FOLLOW) && p.enabledRoutes.contains(ui.selected)) {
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
                                    tool == Tool.GUARD
                                            ? DesignOperations.RoutePoints.GUARDS
                                            : DesignOperations.RoutePoints.FOLLOWERS,
                                    reverse));
            focus = id;
            highlight = approach(w, id);
            ui.status(p.name(w.id()) + " · " + tool.title + " " + p.name(id) + (reverse ? " 反位" : " 定位"));
            tool = Tool.SELECT;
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
            }
            return true;
        }
        if (!span.isEmpty() && choices.isEmpty() && table.equals("区间")) {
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
        ui.status("");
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
