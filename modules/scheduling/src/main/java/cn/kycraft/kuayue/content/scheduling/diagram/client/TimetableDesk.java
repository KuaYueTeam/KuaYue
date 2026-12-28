package cn.kycraft.kuayue.content.scheduling.diagram.client;

import cn.kycraft.kuayue.client.ui.ComputerWorkspace;
import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainDiagram.clock;
import static cn.kycraft.kuayue.content.scheduling.diagram.client.DeskPaint.*;

import static org.lwjgl.glfw.GLFW.*;

import cn.kycraft.kuayue.client.ui.*;
import cn.kycraft.kuayue.content.scheduling.diagram.*;
import cn.kycraft.kuayue.spi.ui.ClientUiHooks;
import cn.kycraft.kuayue.time.RailwayClock;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class TimetableDesk {
    private final DiagramMenu menu;
    private final Player player;
    final DeskPaint p = new DeskPaint();
    private final DiagramView graph = new DiagramView();
    private final DiagramBars bars = new DiagramBars(graph);
    private final UIElement root = new SupersampledPanel("timetable").setFocusable(true);
    private DiagramFile.Workspace disk;
    private int width, height, ox, oy, selected = -1, first, row;
    private float scale;
    private boolean changed;
    private String status = "";
    List<Route> routes = List.of();
    Job job;
    private Result result;
    private PlanForm form;
    private Runnable afterStockSave;
    private Runnable formChanged;
    private TrainDiagram.Endpoint handle;
    private SectionEdit drag;
    private int anchor;
    private SectionEdit.Change moving;
    private String editError = "";
    private List<Conflict> conflicts = List.of();
    private Conflict.Index index;

    private TimetableDesk(DiagramMenu menu, Player player) {
        this.menu = menu;
        this.player = player;
    }

    @SubscribeEvent
    public static void register(FMLClientSetupEvent event) {
        ClientUiHooks.register(DiagramMenu.class, (m, p) -> new TimetableDesk(m, p).build());
    }

    private void pointer(UIEvent e) {
        if (scale <= 0) return;
        p.mx = (int) ((e.x - ox) / scale);
        p.my = (int) ((e.y - oy) / scale);
    }

    private Run displayed() {
        return moving == null ? result.runs().get(selected) : moving.run();
    }

    private Request displayedTrain() {
        return moving == null ? result.request(result.runs().get(selected)) : moving.train();
    }

    private void pressGraph() {
        int x = p.mx - 5, y = p.my - 80;
        int i = graph.click(x, y);
        var point = graph.handle(x, y);
        if (point == null && i >= 0) {
            select(i);
            point = graph.handle(x, y);
        }
        if (point != null) {
            handle = point;
            anchor = p.mx;
            drag =
                    new SectionEdit(
                            result, result.runs().get(selected), point.leg(), point.arrival());
            row = Math.clamp(row, Math.max(0, point.leg() - 6), point.leg());
        } else if (i < 0) {
            var window = graph.closureAt(x, y);
            if (window != null) work(window.index());
        }
    }

    private void moveHandle(boolean ctrl) {
        moving = null;
        graph.preview(null);
        editError = "";
        if (p.mx == anchor) return;
        try {
            var change = drag.drag(graph.delta(p.mx - anchor), ctrl);
            if (change.run() == result.runs().get(selected)) return;
            moving = change;
            var base = graph.selection();
            var points = new ArrayList<TrainDiagram.Point>();
            for (int i = 0; i < base.calls().size(); i++) {
                var c = base.calls().get(i);
                var time = moving.run().calls().get(i);
                points.add(
                        new TrainDiagram.Point(
                                c.row(),
                                c.track(),
                                time.arrival(),
                                time.departure(),
                                c.arrived(),
                                c.departed(),
                                c.exit()));
            }
            graph.preview(
                    new TrainDiagram.Series(
                            base.number(),
                            base.passenger(),
                            base.origin(),
                            base.terminal(),
                            points));
        } catch (IllegalArgumentException ex) {
            editError = ex.getMessage();
        }
    }

    private void releaseHandle(boolean commit) {
        var change = moving;
        moving = null;
        drag = null;
        handle = null;
        graph.preview(null);
        if (!commit) editError = "";
        if (commit && change != null) {
            try {
                apply(change);
            } catch (IllegalArgumentException ex) {
                editError = ex.getMessage();
            }
        }
    }

    void apply(SectionEdit.Change change) {
        var entry = change.run().entry();
        preview(change.apply(job), entry.requestIndex(), entry.day());
    }

    private ModularUI build() {
        root.layout(l -> l.widthPercent(100).heightPercent(100));
        root.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    pointer(e);
                    if (e.button != 0) return;
                    p.down = true;
                    editError = "";
                    if (!menu.pending && drag == null) {
                        if (form != null) form.blurTime();
                        p.click(p.mx, p.my);
                    }
                    e.stopPropagation();
                });
        root.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button != 0) return;
                    p.down = false;
                    pointer(e);
                    if (bars.dragging()) {
                        bars.move(p);
                        bars.release();
                        return;
                    }
                    if (drag == null) return;
                    moveHandle(e.isCtrlDown());
                    releaseHandle(true);
                });
        root.addEventListener(
                UIEvents.MOUSE_MOVE,
                e -> {
                    pointer(e);
                    if (bars.dragging()) bars.move(p);
                    else if (drag != null) moveHandle(e.isCtrlDown());
                });
        root.addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    p.down = false;
                    bars.release();
                    if (drag != null) releaseHandle(false);
                });
        root.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    pointer(e);
                    if (drag != null || bars.dragging()) return;
                    int s = e.deltaY > 0 ? -1 : 1;
                    if (form != null) form.scroll(s);
                    else if (!routes.isEmpty()) {
                        if (p.my > height - 245) {
                            if (p.mx < 311 + routeColumn())
                                first = Math.clamp(first + s, 0, Math.max(0, runCount() - 8));
                            else row = Math.clamp(row + s, 0, Math.max(0, count() - 8));
                        } else if (e.isCtrlDown() && e.isShiftDown())
                            graph.zoomStations(p.my - 80, s < 0 ? 1.25 : .8);
                        else if (e.isCtrlDown()) graph.zoom(p.mx - 5, s < 0 ? 1.25 : .8);
                        else if (e.isShiftDown()) graph.pan(70 * s);
                        else graph.scroll(s * 42);
                    }
                    e.stopPropagation();
                });
        root.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (!menu.pending) {
                        if (bars.dragging()) bars.release();
                        else if (drag != null) {
                            if (e.keyCode == GLFW_KEY_ESCAPE) releaseHandle(false);
                            else moveHandle(e.isCtrlDown());
                        } else if (form != null) form.key(e.keyCode, e.modifiers);
                        else if (e.keyCode == GLFW_KEY_ESCAPE) close();
                        else if (!routes.isEmpty()) {
                            if (e.keyCode == GLFW_KEY_F2) edit(-1);
                            if (e.keyCode == GLFW_KEY_F4) save();
                            if (e.keyCode == GLFW_KEY_F9 && selected >= 0) edit(selected);
                            if (e.keyCode == GLFW_KEY_DELETE && selected >= 0) askRemoval();
                        }
                    }
                    e.stopImmediatePropagation();
                },
                true);
        root.addEventListener(
                UIEvents.KEY_UP,
                e -> {
                    if (drag != null
                            && (e.keyCode == GLFW_KEY_LEFT_CONTROL
                                    || e.keyCode == GLFW_KEY_RIGHT_CONTROL)) moveHandle(false);
                });
        root.addEventListener(
                UIEvents.CHAR_TYPED,
                e -> {
                    if (form != null) form.character(e.codePoint);
                    e.stopImmediatePropagation();
                },
                true);
        root.addEventListener(
                UIEvents.TICK,
                e -> {
                    if (!root.isFocused()) root.focus();
                });
        // LDLib prepends listeners. Observe input before the handlers above consume it.
        // The stock library can be opened before selecting a survey. It only needs the disk.
        formChanged = cn.kycraft.kuayue.spi.ui.SharedPanel.bind(player, root, () -> disk != null, () -> {
            var v = new net.minecraft.nbt.CompoundTag();
            v.putString("form", form == null ? "" : form.shared);
            if (form != null && !form.shared.isEmpty()) form.capture(v);
            return v;
        }, this::restoreForm);
        cn.kycraft.kuayue.spi.ui.SharedPanel.bind(player, root, () -> result != null && graph.ready() && !menu.pending, () -> {
            var v = new net.minecraft.nbt.CompoundTag();
            v.putInt("selected", selected);
            v.putInt("first", first);
            v.putInt("row", row);
            graph.presentation(v, false);
            return v;
        }, v -> {
            int i = v.getInt("selected");
            if (i != selected && i >= -1 && i < runCount()) select(i);
            first = Math.clamp(v.getInt("first"), 0, Math.max(0, runCount() - 8));
            row = Math.clamp(v.getInt("row"), 0, Math.max(0, count() - 8));
            graph.presentation(v, true);
        });
        root.style(
                style ->
                        style.backgroundTexture(
                                (g, mx, my, x, y, w, h, tick) -> {
                                    double factor =
                                            Minecraft.getInstance().getWindow().getGuiScale();
                                    int rw =
                                            (int)
                                                    ((w - 2 * Math.max(5, Math.round(h / 48f)))
                                                            * factor);
                                    int rh =
                                            (int)
                                                    ((h - 2.5 * Math.max(5, Math.round(h / 48f)))
                                                            * factor);
                                    double ratio =
                                            Math.min(
                                                    Math.min(rw / 1065., rh / 800.),
                                                    Math.max(1, rh / 1120.));
                                    width = Math.max(1065, (int) (rw / ratio));
                                    height = Math.max(800, (int) (rh / ratio));
                                    var mon =
                                            ComputerSkin.Monitor.fit(
                                                    (int) w, (int) h, width, height, false);
                                    mon.draw(g);
                                    scale = mon.scale();
                                    ox = mon.x();
                                    oy = mon.y();
                                    g.pose().pushPose();
                                    g.pose().translate(ox, oy, 0);
                                    g.pose().scale(scale, scale, 1);
                                    p.begin(g);
                                    p.clip(0, 0, width, height);
                                    render();
                                    p.unclip();
                                    g.pose().popPose();
                                }));
        var ui =
                new ComputerWorkspace(UI.of(root, List.of(), s -> s), player)
                        .shouldCloseOnEsc(false)
                        .shouldCloseOnKeyInventory(false);
        ui.setAllowDebugMode(false);
        return ui;
    }

    private void restoreForm(net.minecraft.nbt.CompoundTag v) {
        if (afterStockSave != null || form != null && form.shared.isEmpty()) return;
        String name = v.getString("form");
        if (name.isEmpty()) {
            form = null;
            return;
        }
        if (name.equals("stocks") || name.equals("stock.add") || name.equals("stock.edit")) {
            form = PlanForm.restoreStocks(this, v);
            return;
        }
        if (job == null || result == null) return;
        int target = v.getInt("form.target");
        if (form == null || !name.equals(form.shared) || form.target() != target)
            form = switch (name) {
                case "train" -> target >= -1 && target < job.trains().size() && !routes.isEmpty()
                        ? PlanForm.train(this, target) : null;
                case "work" -> target >= -1 && target < job.works().size() && !routes.isEmpty()
                        ? PlanForm.work(this, target) : null;
                case "works" -> job.works().isEmpty() ? null : PlanForm.works(this);
                case "plans" -> job.trains().isEmpty() ? null : PlanForm.plans(this);
                case "rules" -> routes.isEmpty() ? null : PlanForm.rules(this);
                case "conflicts" -> conflicts.isEmpty() ? null : PlanForm.conflicts(this, conflicts);
                default -> null;
            };
        if (form != null) form.presentation(v, true);
    }

    private void close() {
        if (changed) form = PlanForm.confirm(this, "尚未保存，放弃修改并关闭？", () -> {
            menu.discard(player);
            player.closeContainer();
        });
        else player.closeContainer();
    }

    private void load() {
        boolean initial = disk == null;
        disk = menu.workspace;
        if (disk.saved() != null) {
            LocalDate date = initial || result == null ? RailwayClock.date() : result.startDate();
            var candidate = disk.saved();
            String problem = "";
            try {
                candidate = candidate.forDate(date);
            } catch (IllegalArgumentException ex) {
                problem = "当前日期排图失败，显示首期  " + ex.getMessage();
            }
            show(candidate);
            changed = menu.modified;
            status = initial ? "本机运行图  " + summary() : "已保存到本机   运行图/列车运行图.nbt";
            if (changed) status = "修改尚未保存";
            if (!problem.isEmpty()) status = problem;

        } else if (!disk.lines().isEmpty()) {
            var catalog = disk.catalog();
            var card = catalog.getFirst().line().id();
            routes = catalog.stream().filter(r -> r.line().id().equals(card)).toList();
            job = new Job(RailwayClock.date().toString(), new Rules(120, 120, 120, 30), List.of());
            show(TrainPlanner.plan(routes, job));
            status = disk.source() + "    F2 增加车次";
        }
    }

    int activeRoute() {
        return selected < 0 ? 0 : result.request(result.runs().get(selected)).route();
    }

    Line line(int route) {
        return routes.get(route).line();
    }

    private String summary() {
        if (routes.size() == 1) return line(0).title();
        return routes.size()
                + " 条径路    "
                + String.join("、", routes.stream().map(r -> r.line().pathName()).toList());
    }

    private void importLine() {
        form = PlanForm.lines(this, disk.catalog(), disk.problem());
    }

    void importRoutes(List<Route> next) {
        if (next.isEmpty()) throw new IllegalArgumentException("请至少选择一条径路");
        if (next.equals(routes)) {
            cancel();
            return;
        }
        var updated = job.reindex(routes, next);
        int removed = job.trains().size() - updated.trains().size();
        int windows = job.works().size() - updated.works().size();
        var planned = TrainPlanner.plan(next, updated).forDate(firstDate());
        Runnable apply =
                () -> {
                    show(planned);
                    changed = true;
                    menu.edit(player, routes, job);
                    status = "已选 " + routes.size() + " 条径路，修改尚未保存";
                    cancel();
                };
        if (removed + windows == 0) apply.run();
        else
            form =
                    PlanForm.confirm(
                            this,
                            "移除径路将同时删除 " + removed + " 份车次计划和 " + windows + " 项天窗，继续？",
                            apply);
    }

    StockLibrary stocks() {
        return disk.stocks();
    }

    void saveStocks(StockLibrary stocks, Runnable done) {
        menu.saveStocks(player, stocks);
        afterStockSave = done;
    }

    // A stock-only reply must not reload the saved schedule over a local edit.
    private void finishStockSave() {
        var done = afterStockSave;
        afterStockSave = null;
        if (!menu.error.isEmpty()) {
            form.saveFailed(menu.error);
            menu.error = "";
            return;
        }
        disk = menu.workspace;
        done.run();
        formChanged.run();
        status = "车型库已保存";
    }

    void resume(PlanForm parent) {
        form = parent;
    }

    int windowDay() {
        return result == null ? 0 : result.windowDay();
    }

    private LocalDate firstDate() {
        return LocalDate.parse(job.date()).plusDays(windowDay());
    }

    void show(Result view) {
        var diagram = TrainDiagram.from(view);
        var checked = new Conflict.Index(view);
        graph.set(diagram, view.startDate());
        install(view, checked);
        select(runCount() == 0 ? -1 : Math.clamp(selected, 0, runCount() - 1));
    }

    private void install(Result view, Conflict.Index checked) {
        result = view;
        routes = view.routes();
        job = view.job();
        index = checked;
        conflicts = checked.all();
    }

    void locate(Conflict.Position at) {
        cancel();
        var entry = at.entry();
        int i = find(entry);
        if (i < 0) {
            browse(LocalDate.parse(job.date()).plusDays(entry.day()));
            i = find(entry);
        }
        if (i < 0) return;
        select(i);
        row = Math.clamp(at.call() - 2, 0, Math.max(0, count() - 8));
        graph.reveal(i, at.call());
    }

    private int find(Entry entry) {
        for (int i = 0; i < runCount(); i++) {
            var candidate = result.runs().get(i).entry();
            if (candidate.requestIndex() == entry.requestIndex() && candidate.day() == entry.day())
                return i;
        }
        return -1;
    }

    private void browse(LocalDate date) {
        try {
            var next = result.forDate(date);
            if (next != result) {
                show(next);
                select(runCount() == 0 ? -1 : 0);
            }
        } catch (IllegalArgumentException ex) {
            status = ex.getMessage();
        }
    }

    private int runCount() {
        return result == null ? 0 : result.runs().size();
    }

    private void select(int i) {
        selected = i;
        first = Math.clamp(i - 3, 0, Math.max(0, runCount() - 8));
        row = 0;
        graph.select(i);
    }

    private void edit(int i) {
        form = PlanForm.train(this, i < 0 ? -1 : result.runs().get(i).entry().requestIndex());
    }

    void cancel() {
        form = null;
    }

    void preview(Job next, int i) {
        preview(next, i, null);
    }

    private void preview(Job next, int i, Integer keepDay) {
        var planned = TrainPlanner.planForEdit(routes, next);
        int day =
                keepDay != null
                        ? keepDay
                        : selected < 0 ? -1 : result.runs().get(selected).entry().day();
        if (windowDay() != 0 && next.hasFixed()) {
            var current = planned.forDate(LocalDate.parse(next.date()).plusDays(windowDay()));
            if (i < 0
                    || next.trains().get(i).fixed() != null
                    || current.runs().stream().anyMatch(r -> r.entry().requestIndex() == i))
                planned = current;
        }
        boolean samePage = planned.startDate().equals(result.startDate());
        var diagram = TrainDiagram.from(planned);
        var checked = new Conflict.Index(planned);
        menu.edit(player, planned.routes(), next);
        install(planned, checked);
        changed = true;
        int target = -1;
        for (int j = 0; j < runCount(); j++) {
            var entry = result.runs().get(j).entry();
            if (entry.requestIndex() == i) {
                if (target == -1) target = j;
                if (entry.day() == day) {
                    target = j;
                    break;
                }
            }
        }
        if (keepDay == null && (i >= 0 || !samePage || runCount() == 0)) {
            graph.set(diagram, result.startDate());
            select(target);
        } else {
            graph.replaceTimes(diagram, target);
            selected = target;
            row = Math.clamp(row, 0, Math.max(0, count() - 8));
            first = Math.clamp(first, 0, Math.max(0, runCount() - 8));
        }
        status = "修改尚未保存";
        cancel();
    }

    private void askRemoval() {
        form = PlanForm.removal(this, result, result.runs().get(selected));
    }

    void suspend(Entry entry) {
        applyRemoval(job.suspend(entry));
    }

    void deletePlan(int index) {
        applyRemoval(job.deletePlan(index));
    }

    private void applyRemoval(Job next) {
        try {
            // Never transfer a second Del to a different departure after removing this one.
            preview(next, -1);
        } catch (IllegalArgumentException e) {
            cancel();
            status = e.getMessage();
        }
    }

    void work(int edit) {
        form = PlanForm.work(this, edit);
    }

    void applyWorks(List<WorkWindow> list) {
        int index = selected < 0 ? -1 : result.runs().get(selected).entry().requestIndex();
        preview(job.withWorks(list), index);
    }

    private void save() {
        if (result == null) {
            status = "请先增加车次";
            return;
        }
        try {
            menu.save(player, routes, job);
        } catch (IllegalArgumentException e) {
            status = e.getMessage();
        }
    }

    private int count() {
        return selected < 0
                ? line(0).stations().size()
                : result.runs().get(selected).calls().size();
    }

    private void render() {
        if (afterStockSave != null && !menu.pending) finishStockSave();
        else if (menu.workspace != null && menu.workspace != disk) load();
        p.bevel(0, 0, width, height, false);
        p.title(
                3,
                3,
                width - 6,
                "     列车运行图编制"
                        + (changed ? " *" : "")
                        + (routes.isEmpty() ? "" : "   —   " + summary()));
        p.icon(5, 4, 16);
        p.captionButton(width - 22, 5, 2, this::close);
        if (routes.isEmpty()) {
            if (disk != null)
                p.button("车型库", 6, 26, 78, 25, () -> form = PlanForm.stocks(this, null));
            p.center(
                    disk == null ? "读取图册…" : disk.problem(),
                    10,
                    height / 2 - 27,
                    width - 20,
                    20,
                    NAVY);
            p.center("在「扫描与打印」中选好铁路路网图后重新打开", 10, height / 2, width - 20, 20, BLACK);
            drawForm();
            return;
        }
        p.button("导入测绘图", 6, 26, 96, 25, this::importLine);
        p.button("编图参数", 105, 26, 87, 25, () -> form = PlanForm.rules(this));
        p.button("车型库", 195, 26, 71, 25, () -> form = PlanForm.stocks(this, null));
        p.button("增加车次 F2", 269, 26, 105, 25, () -> edit(-1));
        p.button("修改 F9", 377, 26, 73, 25, selected < 0 ? null : () -> edit(selected));
        p.button("删停 Del", 453, 26, 56, 25, selected < 0 ? null : this::askRemoval);
        p.button("保存运行图 F4", 512, 26, 118, 25, this::save);
        p.button("<", 638, 26, 22, 25, () -> graph.pan(-140));
        p.button("−", 661, 26, 22, 25, () -> graph.zoomSelection(.8));
        p.button("全图", 684, 26, 46, 25, graph::fit);
        p.button("+", 731, 26, 22, 25, () -> graph.zoomSelection(1.25));
        p.button(">", 754, 26, 22, 25, () -> graph.pan(140));
        p.button(
                "查发车",
                781,
                26,
                65,
                25,
                selected < 0
                        ? null
                        : () -> form = PlanForm.departures(this, result, selected, this::select));
        var now = RailwayClock.now();
        p.text(
                "铁路时间  " + now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss")),
                width - 212,
                33,
                NAVY,
                206);
        if (job.hasFixed()) {
            LocalDate firstDay = firstDate();
            p.button(
                    "<",
                    6,
                    54,
                    24,
                    22,
                    windowDay() == 0 ? null : () -> browse(firstDay.minusDays(1)));
            p.center(
                    firstDay + " 至 " + firstDay.plusDays(CALENDAR_DAYS - 1),
                    31,
                    54,
                    207,
                    22,
                    BLACK);
            p.button(">", 239, 54, 24, 22, () -> browse(firstDay.plusDays(CALENDAR_DAYS)));
            p.button("今天", 269, 54, 57, 22, () -> browse(RailwayClock.date()));
        } else p.text(job.date() + "   " + line(activeRoute()).title(), 9, 60, BLACK, 315);
        p.button(
                "施工天窗" + (job.works().isEmpty() ? "" : " (" + job.works().size() + ")"),
                336,
                54,
                118,
                22,
                () -> form = PlanForm.works(this));
        p.button(
                "冲突 (" + conflicts.size() + ")",
                458,
                54,
                108,
                22,
                conflicts.isEmpty() ? null : () -> form = PlanForm.conflicts(this, conflicts));
        p.button(
                "车次计划",
                571,
                54,
                90,
                22,
                job.trains().isEmpty() ? null : () -> form = PlanForm.plans(this));
        p.text("客车计划", width - 374, 60, 0xffce007c);
        p.text("货车计划", width - 284, 60, DARK);
        p.text("选中", width - 187, 60, BLUE);
        p.text("铁路时间", width - 118, 60, 0xffaa5a00);
        int h = height - 324 - DiagramBars.SIZE, w = width - 11 - DiagramBars.SIZE;
        long cursor = Duration.between(firstDate().atStartOfDay(), now).getSeconds();
        graph.draw(p.g, 5, 80, w, h, (int) Math.clamp(cursor, -86400L * 100, 86400L * 100));
        p.hit(5, 80, w, h, this::pressGraph);
        bars.draw(p, 5, 80, w, h);
        tables(height - 240);
        p.well(5, height - 25, width - 10, 21, FACE);
        String msg = menu.pending ? "正在保存…" : !menu.error.isEmpty() ? menu.error : status;
        var point = drag != null ? handle : graph.handle(p.mx - 5, p.my - 80);
        if (form == null && !menu.pending && menu.error.isEmpty() && point != null) {
            var train = displayedTrain();
            var section = SectionSpeed.of(routes, job.rules(), train, point.leg());
            var run = displayed();
            var call = run.calls().get(point.leg() + 1);
            double average =
                    section.average(
                            train.stops().get(point.leg() + 1).throughSeconds(call.running()));
            int instant =
                    point.arrival() ? call.arrival() : run.calls().get(point.leg()).departure();
            graph.mark(
                    point,
                    drag != null
                            ? (point.arrival() ? "到 " : "发 ")
                                    + dateTime(instant)
                                    + String.format(Locale.ROOT, "   %.2f km/h", average)
                            : "");
            msg =
                    section.label()
                            + (point.arrival() ? "  到 " : "  发 ")
                            + dateTime(instant)
                            + String.format(
                                    Locale.ROOT,
                                    "    均速 %.2f   上限 %.2f km/h",
                                    average,
                                    section.limit());
        } else if (form == null && !menu.pending && menu.error.isEmpty()) {
            var at = graph.inspect(p.mx - 5, p.my - 80);
            if (at != null) {
                msg =
                        at.label()
                                + job.dateAt(at.second()).plusDays(windowDay())
                                + " "
                                + clock(Math.floorMod(at.second(), DAY_SECONDS), true)
                                + "    现实 "
                                + RailwayPace.elapsed(at.second())
                                + "    "
                                + RailwayPace.relative(at.second() - cursor);
            }
        }
        if (!editError.isEmpty()) msg = editError;
        p.text(
                msg,
                10,
                height - 20,
                menu.error.isEmpty() && editError.isEmpty() ? BLACK : RED,
                width - 342);
        p.text(
                point != null ? "拖动改均速   Ctrl 连带平移   Esc 取消" : "Ctrl+滚轮 横向缩放   Ctrl+Shift+滚轮 纵向缩放",
                width - 320,
                height - 20,
                DARK,
                310);
        drawForm();
    }

    private void drawForm() {
        if (form != null) {
            p.hits.clear();
            form.draw((width - form.width()) / 2, (height - form.height()) / 2);
        }
    }

    private void cell(int x, int y, int w, String value, int color) {
        p.fill(x + w - 1, y, 1, 23, 0xffd3d3d3);
        p.center(value, x, y, w, 23, color);
    }

    private String duration(int railwaySeconds) {
        return RailwayPace.seconds(railwaySeconds, Math.max(1, result.secondsPerSimSecond()));
    }

    String dateTime(int time) {
        return RailwayClock.DISPLAY_SECOND.format(firstDate().atStartOfDay().plusSeconds(time));
    }

    private static final String[] CALL_HEADERS = {
        "车站", "股道", "运行(现实秒)", "到达", "出发", "停时(现实秒)", "均速 km/h", "冲突检查"
    };
    private static final int[] CALL_LEFT = {312, 387, 434, 520, 625, 730, 816, 895};

    private int routeColumn() {
        return routes.size() > 1 ? 82 : 0;
    }

    private void callCell(int column, int y, String text, int color) {
        int x = CALL_LEFT[column] + routeColumn();
        int right =
                column + 1 < CALL_LEFT.length ? CALL_LEFT[column + 1] + routeColumn() : width - 7;
        cell(x, y, right - x, text, color);
    }

    private void tables(int top) {
        int extra = routeColumn();
        p.well(5, top, 304 + extra, 211, WHITE);
        p.well(311 + extra, top, width - 316 - extra, 211, WHITE);
        p.bevel(6, top, 302 + extra, 23, false);
        p.bevel(312 + extra, top, width - 318 - extra, 23, false);
        cell(6, top, 82, "车次 / 行别", BLACK);
        if (extra > 0) cell(88, top, extra, "径路", BLACK);
        cell(88 + extra, top, 110, "开车", BLACK);
        cell(198 + extra, top, 110, "到达", BLACK);
        for (int i = 0; i < CALL_HEADERS.length; i++) callCell(i, top, CALL_HEADERS[i], BLACK);
        for (int k = 0; k < 8; k++) {
            int i = k + first, y = top + 23 + k * 23;
            if (i < runCount()) {
                var run = i == selected ? displayed() : result.runs().get(i);
                var t = result.request(run);
                var start = run.calls().getFirst();
                int c = i == selected ? WHITE : BLACK;
                if (i == selected) p.fill(7, y, 300 + extra, 23, NAVY);
                var numbers = t.numbers();
                cell(
                        7,
                        y,
                        81,
                        numbers.size() == 1
                                ? t.number() + (t.up() ? " 上" : " 下")
                                : String.join("/", numbers),
                        c);
                if (extra > 0) {
                    var lines = new ArrayList<String>();
                    int prev = -1;
                    for (var leg : t.legs()) {
                        if (prev != leg.route()) lines.add(line(leg.route()).pathName());
                        prev = leg.route();
                    }
                    cell(
                            88,
                            y,
                            extra,
                            lines.size() == 1
                                    ? routes.get(t.route()).label(t.route())
                                    : String.join("→", lines),
                            c);
                }
                cell(88 + extra, y, 110, dateTime(start.departure()), c);
                cell(198 + extra, y, 110, dateTime(run.calls().getLast().arrival()), c);
                p.hit(7, y, 300 + extra, 23, () -> select(i));
            }
            int n = row + k;
            if (n >= count()) continue;
            var call = selected < 0 ? null : displayed().calls().get(n);
            var station =
                    call == null
                            ? line(activeRoute()).stations().get(n)
                            : result.request(result.runs().get(selected)).station(routes, n);
            callCell(0, y, station.name(), BLACK);
            if (call == null) continue;
            callCell(1, y, station.tracks().get(call.track()).name(), NAVY);
            callCell(2, y, n == 0 ? "" : duration(call.running()), BLACK);
            var t = result.request(result.runs().get(selected));
            callCell(3, y, n == 0 ? (t.origin() ? "始发" : "接入") : dateTime(call.arrival()), BLACK);
            callCell(
                    4,
                    y,
                    n == count() - 1 ? (t.terminal() ? "终到" : "交出") : dateTime(call.departure()),
                    BLACK);
            int dwell = call.departure() - call.arrival();
            callCell(
                    5,
                    y,
                    n == 0 || n == count() - 1 ? "" : dwell == 0 ? "通过" : duration(dwell),
                    BLACK);
            if (n > 0) {
                var section = SectionSpeed.of(routes, job.rules(), t, n - 1);
                int x = CALL_LEFT[6] + extra;
                int w = CALL_LEFT[7] - CALL_LEFT[6];
                if (p.hover(x, y, w, 23)) p.fill(x, y, w - 1, 23, 0xffddeaff);
                double average =
                        section.average(
                                displayedTrain().stops().get(n).throughSeconds(call.running()));
                callCell(
                        6,
                        y,
                        String.format(Locale.ROOT, "%.2f", average),
                        average > section.limit() + 1e-8 ? RED : NAVY);
                p.hit(
                        x,
                        y,
                        w,
                        23,
                        () ->
                                form =
                                        PlanForm.speed(
                                                this,
                                                new SectionEdit(
                                                        result,
                                                        result.runs().get(selected),
                                                        n - 1,
                                                        true)));
            }
            if (moving != null) continue;
            var items = index.at(new Conflict.Position(result.runs().get(selected).entry(), n));
            if (items != null) {
                var c = items.getFirst();
                String detail = c.kind().label;
                if (c.second() != null) {
                    var other =
                            c.first().entry().equals(result.runs().get(selected).entry())
                                    ? c.second()
                                    : c.first();
                    detail +=
                            " · "
                                    + job.trains()
                                            .get(other.entry().requestIndex())
                                            .numberAt(other.call());
                }
                if (items.size() > 1) detail += " 等 " + items.size() + " 项";
                callCell(7, y, detail, 0xffa02000);
                p.hit(
                        CALL_LEFT[7] + extra,
                        y,
                        width - CALL_LEFT[7] - extra - 7,
                        23,
                        () -> form = PlanForm.conflicts(this, items));
            }
        }
    }
}
