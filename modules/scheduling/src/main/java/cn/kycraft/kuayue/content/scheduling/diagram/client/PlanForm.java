package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.client.DeskPaint.*;

import static org.lwjgl.glfw.GLFW.*;

import cn.kycraft.kuayue.content.scheduling.diagram.Conflict;
import cn.kycraft.kuayue.content.scheduling.diagram.SectionEdit;
import cn.kycraft.kuayue.content.scheduling.diagram.TrainDiagram;
import cn.kycraft.kuayue.content.scheduling.diagram.WorkWindow;
import cn.kycraft.kuayue.time.RailwayClock;

import java.time.*;
import java.util.*;
import java.util.function.IntConsumer;

final class PlanForm {
    private final TimetableDesk desk;
    private final DeskPaint p;
    private final String title;
    String shared = "";

    int target() { return edit; }

    // The stock editor can be opened from an unsaved train and then open a detail
    // dialog. Carry both parent drafts so Back works even after a late join.
    void capture(net.minecraft.nbt.CompoundTag view) {
        view.putInt("form.target", edit);
        presentation(view, false);
        PlanForm library = stocks != null ? this : parent != null && parent.stocks != null ? parent : null;
        if (library == null) return;
        library.stocks.presentation(view, false);
        var train = library.parent;
        view.putInt("stock.train", train == null ? -2 : train.edit);
        if (train != null) {
            var draft = new net.minecraft.nbt.CompoundTag();
            train.presentation(draft, false);
            for (var key : draft.getAllKeys()) view.put("parent." + key, draft.get(key));
        }
    }

    static PlanForm restoreStocks(TimetableDesk desk, net.minecraft.nbt.CompoundTag view) {
        int edit = view.getInt("stock.train");
        PlanForm train = null;
        if (edit != -2) {
            if (desk.job == null || desk.routes.isEmpty() || edit < -1 || edit >= desk.job.trains().size()) return null;
            train = train(desk, edit);
            var draft = new net.minecraft.nbt.CompoundTag();
            for (var key : view.getAllKeys())
                if (key.startsWith("parent.")) draft.put(key.substring(7), view.get(key));
            train.presentation(draft, true);
        }
        var library = stocks(desk, train);
        library.stocks.presentation(view, true);
        String type = view.getString("form");
        if (type.equals("stocks")) return library;
        boolean adding = type.equals("stock.add");
        if (!adding && library.stocks.selected() == null) return library;
        var detail = library.detail(adding, adding ? null : library.stocks.selected());
        detail.presentation(view, true);
        return detail;
    }

    void presentation(net.minecraft.nbt.CompoundTag tag, boolean restore) {
        if (!restore) {
            tag.putString("form.focus", focus);
            tag.putIntArray("form.choice", choices == null ? pendingChoice : choices.position(comboX, comboY));
            tag.putBoolean("form.replace", replace);
            tag.putInt("form.focusedRow", focusedRow);
            if (times.containsKey(focus)) tag.putIntArray("form.cursor", times.get(focus).cursor());
            if (path != null) path.capture(tag);
            if (calendar != null) calendar.presentation(tag, false);
            if (side != null) tag.putIntArray("form.range", new int[] {route, start, end, side.ordinal()});
            tag.putInt("form.first", first);
            tag.putBoolean("form.passenger", passenger);
            tag.putBoolean("form.origin", origin);
            tag.putBoolean("form.terminal", terminal);
            values.forEach((k, v) -> { if (!k.startsWith("#")) tag.putString("form.v." + k, v); });
            times.forEach((k, v) -> { if (!k.startsWith("#")) tag.putInt("form.t." + k, v.seconds()); });
        } else {
            choices = null;
            pendingChoice = tag.getIntArray("form.choice");
            if (path != null && path.restore(tag)) bindVisits();
            if (calendar != null) calendar.presentation(tag, true);
            if (side != null) {
                int[] range = tag.getIntArray("form.range");
                if (range.length == 4 && range[0] >= 0 && range[0] < desk.routes.size() && range[1] >= 0
                        && range[2] > range[1] && range[2] < desk.line(range[0]).stations().size()
                        && range[3] >= 0 && range[3] < WorkWindow.Side.values().length) {
                    route = range[0];
                    start = range[1];
                    end = range[2];
                    side = WorkWindow.Side.values()[range[3]];
                }
            }
            replace = tag.getBoolean("form.replace");
            focusedRow = Math.clamp(tag.getInt("form.focusedRow"), -1, Math.max(-1, size - 1));
            String field = tag.getString("form.focus");
            if (field.isEmpty() || values.containsKey(field) || times.containsKey(field)) focus = field;
            first = Math.clamp(tag.getInt("form.first"), 0, Math.max(0, size - 1));
            if (tag.contains("form.passenger")) {
                passenger = tag.getBoolean("form.passenger");
                origin = tag.getBoolean("form.origin");
                terminal = tag.getBoolean("form.terminal");
            }
            values.replaceAll((k, v) -> !k.startsWith("#") && tag.contains("form.v." + k)
                    ? tag.getString("form.v." + k) : v);
            times.forEach((k, v) -> {
                if (k.startsWith("#")) return;
                int seconds = tag.getInt("form.t." + k);
                if (tag.contains("form.t." + k) && seconds != v.seconds() && seconds >= 0 && seconds <= Interval.MAX)
                    v.derive(seconds);
            });
            if (times.containsKey(focus)) times.get(focus).cursor(tag.getIntArray("form.cursor"));
        }
    }
    private final int height;
    private int width = 650;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, PlanTimeField> times = new HashMap<>();
    private final List<String> tab = new ArrayList<>();
    private String focus = "", error = "";
    private boolean replace;
    private Runnable body, accept, popup;
    private int first, size, start, end, edit;
    private int focusedRow = -1;
    private int route;
    private PlanForm parent;
    private StockEditor stocks;
    private PlanChoices choices;
    private int[] pendingChoice = new int[0];
    private boolean up, passenger, origin, terminal;
    private TrainPath path;
    private static final String PERIOD = "重复周期";
    private OperatingCalendar calendar;
    private Result lookup;
    private LocalDate boardingDate;
    private UUID boardingStation;
    private List<Boarding> boardings;
    private WorkTimes workTimes;
    private WorkWindow.Side side;

    private int rows() {
        return path == null ? 10 : 8;
    }

    private PlanForm(TimetableDesk desk, String title, int height) {
        this.desk = desk;
        this.title = title;
        this.height = height;
        p = desk.p;
    }

    static PlanForm confirm(TimetableDesk desk, String question, Runnable yes) {
        var f = new PlanForm(desk, "列车运行图编制", 119);
        f.body = () -> f.p.text(question, 20, 40);
        f.accept =
                () -> {
                    desk.cancel();
                    yes.run();
                };
        return f;
    }

    static PlanForm removal(TimetableDesk desk, Result result, Run run) {
        var f = new PlanForm(desk, "停运或删除车次", 165);
        f.width = 442;
        var train = result.request(run);
        var entry = run.entry();
        var departure =
                result.firstDate(run)
                        + "  "
                        + TrainDiagram.clock(Math.floorMod(entry.requestedDeparture(), DAY_SECONDS), true)
                        + (train.origin() ? " 始发" : " 接入");
        f.body =
                () -> {
                    var p = f.p;
                    p.text(String.join("/", train.numbers()), 19, 39, NAVY, 150);
                    p.text(departure, 179, 39, BLACK, 245);
                    p.text("停运当次只取消这一天出发的列车。", 19, 69);
                    p.text("删除车次将移除整项计划，涉及所有开行日。", 19, 91);
                    p.button(
                            "停运当次",
                            f.width - 323,
                            f.height - 40,
                            92,
                            26,
                            () -> desk.suspend(entry));
                    p.button(
                            "删除车次",
                            f.width - 218,
                            f.height - 40,
                            92,
                            26,
                            () -> desk.deletePlan(entry.requestIndex()));
                };
        return f;
    }

    private static String description(Route route) {
        var l = route.line();
        boolean up = !l.available(false);
        double length = l.sections().stream().mapToDouble(s -> s.metres(up)).sum();
        var via = String.join("、", l.stations().stream().map(Station::name).toList());
        return l.title() + "    " + Math.round(length) + " m    " + via;
    }

    static PlanForm lines(TimetableDesk desk, List<Route> catalog, String problem) {
        var f = new PlanForm(desk, "导入测绘径路", 411);
        var selected = new LinkedHashSet<Integer>();
        var rows = new ArrayList<>(catalog);
        for (var route : desk.routes) {
            int index = route.indexIn(catalog);
            if (index >= 0) {
                rows.set(index, route);
                selected.add(index);
            }
        }
        var modes = Arrays.stream(Primary.values()).map(v -> v.label).toList();
        var labels = catalog.stream().map(PlanForm::description).toList();
        f.size = catalog.size();
        f.body =
                () -> {
                    var p = f.p;
                    p.well(12, 32, 626, 288, WHITE);
                    String detail = problem;
                    for (int i = f.first; i < Math.min(f.first + f.rows(), f.size); i++) {
                        var choice = rows.get(i);
                        int y = 36 + (i - f.first) * 28;
                        boolean hover = p.hover(15, y, 620, 28);
                        if (hover) {
                            p.fill(15, y, 620, 28, 0xffddeaff);
                            detail =
                                    choice.source()
                                            + "    "
                                            + choice.line().id().toString().substring(0, 8);
                        }
                        int index = i;
                        p.check("", 21, y + 6, 14, selected.contains(i), false, null);
                        p.text(labels.get(i), 45, y + 7, BLACK, 434);
                        p.text("主行别", 483, y + 7, DARK);
                        if (choice.line().path() == null) p.text("需重导测绘图", 532, y + 7, DARK);
                        else f.combo(choice.primary().label, 531, y + 2, 100, () ->
                                f.list(100, modes, choice.primary().ordinal(), value -> {
                                    rows.set(index, new Route(choice.source(), choice.line(), Primary.values()[value]));
                                    selected.add(index);
                                }));
                        p.hit(
                                15,
                                y,
                                462,
                                28,
                                () -> {
                                    if (!selected.remove(index)) selected.add(index);
                                    f.error = "";
                                });
                    }
                    p.text(detail, 17, 331, DARK, 615);
                    if (f.error.isEmpty())
                        p.text("已选 " + selected.size() + " / " + catalog.size() + " 条径路", 17, 378);
                };
        f.accept = () -> desk.importRoutes(selected.stream().map(rows::get).toList());
        return f;
    }

    private void close() {
        desk.resume(parent);
    }

    private Line line() {
        return desk.line(route);
    }

    private void routeChoice(int x, int y, int width, IntConsumer choose) {
        combo(
                desk.routes.get(route).label(route),
                x,
                y,
                width,
                () -> {
                    var names = new ArrayList<String>();
                    for (int i = 0; i < desk.routes.size(); i++) {
                        var line = desk.line(i);
                        names.add(
                                desk.routes.get(i).label(i)
                                        + "    "
                                        + line.stations().getFirst().name()
                                        + " — "
                                        + line.stations().getLast().name());
                    }
                    list(
                            Math.max(345, width),
                            names,
                            route,
                            i -> {
                                if (i != route) choose.accept(i);
                            });
                });
    }

    static PlanForm departures(
            TimetableDesk desk, Result result, int selected, IntConsumer choose) {
        var f = new PlanForm(desk, "按乘车站和日期查图定客车", 455);
        var initial = result.runs().get(selected).calls().getFirst();
        var stationsById = new LinkedHashMap<UUID, Station>();
        for (var route : result.routes())
            for (var station : route.line().stations())
                stationsById.putIfAbsent(station.id(), station);
        var stations = List.copyOf(stationsById.values());
        var origin = result.line(result.runs().get(selected)).stations().get(initial.row());
        f.start = stations.indexOf(stationsById.get(origin.id()));
        f.end = result.windowDay() + Math.floorDiv(initial.departure(), DAY_SECONDS);
        f.lookup = result;
        f.body =
                () -> {
                    var date = LocalDate.parse(result.job().date()).plusDays(f.end);
                    var p = f.p;
                    p.text("乘车站", 15, 41);
                    f.combo(
                            stations.get(f.start).name(),
                            76,
                            34,
                            203,
                            () ->
                                    f.list(
                                            203,
                                            stations.stream().map(Station::name).toList(),
                                            f.start,
                                            i -> {
                                                f.start = i;
                                                f.first = 0;
                                            }));
                    p.text("乘车日", 347, 41);
                    p.button(
                            "<",
                            411,
                            34,
                            28,
                            25,
                            () -> {
                                f.end--;
                                f.first = 0;
                            });
                    p.center(date.toString(), 440, 34, 154, 25, NAVY);
                    p.button(
                            ">",
                            595,
                            34,
                            28,
                            25,
                            () -> {
                                f.end++;
                                f.first = 0;
                            });
                    var station = stations.get(f.start);
                    try {
                        if (!date.equals(f.boardingDate) || !station.id().equals(f.boardingStation)) {
                            var page = f.lookup.forDate(date);
                            f.boardings = page.boardings(station.id(), date);
                            f.lookup = page;
                            f.boardingDate = date;
                            f.boardingStation = station.id();
                        }
                        f.error = "";
                    } catch (IllegalArgumentException problem) {
                        f.error = problem.getMessage();
                        return;
                    }
                    var runs = f.boardings;
                    f.size = runs.size();
                    p.well(13, 75, 624, 321, WHITE);
                    p.bevel(14, 76, 622, 27, false);
                    p.center("车次", 15, 76, 85, 27, BLACK);
                    p.center("始发 / 接入", 100, 76, 226, 27, BLACK);
                    p.center("本站开车", 326, 76, 130, 27, BLACK);
                    p.center(
                            desk.routes.size() > 1 ? "终到 / 本站发出径路" : "终到 / 交出",
                            456,
                            76,
                            179,
                            27,
                            BLACK);
                    if (runs.isEmpty()) p.center("当日无停站发车的图定客车", 15, 205, 620, 26, DARK);
                    for (int i = f.first; i < Math.min(f.first + f.rows(), runs.size()); i++) {
                        var boarding = runs.get(i);
                        var run = boarding.run();
                        var request = f.lookup.request(run);
                        var segment = request.legs().get(boarding.call());
                        var line = desk.line(segment.route());
                        int y = 104 + (i - f.first) * 29;
                        boolean over = p.hover(15, y, 620, 29);
                        if (over) p.fill(15, y, 620, 29, NAVY);
                        int c = over ? WHITE : BLACK;
                        p.center(segment.number(), 15, y, 85, 29, c);
                        p.center(
                                request.station(desk.routes, 0).name()
                                        + " "
                                        + result.firstDate(run),
                                100,
                                y,
                                226,
                                29,
                                c);
                        p.center(
                                RailwayClock.DISPLAY_SECOND.format(
                                        f.lookup
                                                .startDate()
                                                .atStartOfDay()
                                                .plusSeconds(boarding.time())),
                                326,
                                y,
                                130,
                                29,
                                over ? WHITE : NAVY);
                        p.center(
                                request.station(desk.routes, run.calls().size() - 1).name()
                                        + (desk.routes.size() > 1 ? " · " + line.pathName() : ""),
                                456,
                                y,
                                179,
                                29,
                                c);
                        p.hit(
                                15,
                                y,
                                620,
                                29,
                                () -> {
                                    desk.cancel();
                                    if (f.lookup != result) desk.show(f.lookup);
                                    choose.accept(f.lookup.runs().indexOf(run));
                                });
                    }
                    p.text("共 " + runs.size() + " 趟    点车次在图上查看", 16, 420);
                };
        return f;
    }

    static PlanForm conflicts(TimetableDesk desk, List<Conflict> items) {
        var f = new PlanForm(desk, "运行图冲突检查", 549);
        f.shared = "conflicts";
        f.size = items.size();
        f.body =
                () -> {
                    var p = f.p;
                    p.well(12, 32, 626, 462, WHITE);
                    p.bevel(14, 34, 622, 26, false);
                    p.center("发生时刻", 15, 34, 110, 26, BLACK);
                    p.center("项目", 125, 34, 81, 26, BLACK);
                    p.center("车站 / 区间", 206, 34, 200, 26, BLACK);
                    p.center("定位车次或天窗", 406, 34, 228, 26, BLACK);
                    int last = Math.min(f.size, f.first + f.rows());
                    for (int i = f.first; i < last; i++) {
                        int y = 61 + (i - f.first) * 43;
                        var c = items.get(i);
                        var at = c.first();
                        var train = desk.job.trains().get(at.entry().requestIndex());
                        var station = train.station(desk.routes, at.call());
                        String place = station.name();
                        if (c.kind() == Conflict.Kind.PLATFORM)
                            place +=
                                    "  "
                                            + station.tracks()
                                                    .get(train.stops().get(at.call()).track())
                                                    .name();
                        else {
                            var leg = train.legs().get(at.call());
                            place += "—" + train.station(desk.routes, at.call() + 1).name();
                            if (desk.routes.size() > 1)
                                place = desk.line(leg.route()).pathName() + " · " + place;
                        }
                        p.center(desk.dateTime(c.time()), 15, y, 110, 21, BLACK);
                        p.center(c.kind().label, 125, y, 81, 21, 0xffa02000);
                        p.center(place, 206, y, 200, 21, BLACK);
                        String detail =
                                switch (c.kind()) {
                                    case WORK -> "与天窗重叠 " + elapsed(c.actual());
                                    case OPPOSING -> "相向占用重叠 " + elapsed(c.actual());
                                    case PASS -> "后车提前 " + elapsed(-c.actual()) + " 到达";
                                    default ->
                                            (c.actual() < 0 ? "间隔 -" : "间隔 ")
                                                    + elapsed(Math.abs(c.actual()))
                                                    + "     最小间隔 "
                                                    + elapsed(c.required());
                                };
                        p.text(detail, 24, y + 24, DARK, 376);
                        f.locator(at, 408, y);
                        if (c.second() != null) f.locator(c.second(), 520, y);
                        else p.button("施工天窗", 520, y + 5, 108, 30, () -> desk.work(c.workIndex()));
                        p.fill(15, y + 41, 619, 1, 0xffdddddd);
                    }
                    p.text(
                            (f.first + 1) + "—" + last + " / " + f.size + "    铁路时分秒",
                            18,
                            510,
                            DARK);
                };
        return f;
    }

    private static String elapsed(int seconds) {
        return String.format(
                Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    private void locator(Conflict.Position pos, int x, int y) {
        var entry = pos.entry();
        var train = desk.job.trains().get(entry.requestIndex());
        String date =
                LocalDate.parse(desk.job.date()).plusDays(entry.day()).toString().substring(5);
        p.button(
                train.numberAt(pos.call()) + " " + date, x, y + 5, 108, 30, () -> desk.locate(pos));
    }

    static PlanForm works(TimetableDesk desk) {
        if (desk.job.works().isEmpty()) return work(desk, -1);
        var f = new PlanForm(desk, "施工天窗", 423);
        f.shared = "works";
        f.size = desk.job.works().size();
        f.body =
                () -> {
                    var p = f.p;
                    p.well(12, 32, 626, 333, WHITE);
                    p.bevel(14, 34, 622, 27, false);
                    p.center(desk.routes.size() > 1 ? "径路 / 区间" : "区间", 15, 34, 157, 27, BLACK);
                    p.center("封锁", 172, 34, 72, 27, BLACK);
                    p.center("开始 — 结束", 244, 34, 181, 27, BLACK);
                    p.center("日期 / 周期", 425, 34, 128, 27, BLACK);
                    for (int i = f.first; i < Math.min(f.size, f.first + f.rows()); i++) {
                        int j = i, y = 64 + (i - f.first) * 30;
                        var w = desk.job.works().get(i);
                        f.route = w.route();
                        p.center(
                                (desk.routes.size() > 1 ? f.line().pathName() + " · " : "")
                                        + f.station(w.from())
                                        + "—"
                                        + f.station(w.to()),
                                15,
                                y,
                                157,
                                26,
                                BLACK);
                        p.center(w.side().label, 172, y, 72, 26, BLACK);
                        p.center(
                                TrainDiagram.clock(w.start(), true)
                                        + "—"
                                        + TrainDiagram.clock(w.end(), true),
                                244,
                                y,
                                181,
                                26,
                                BLACK);
                        String date =
                                LocalDate.parse(desk.job.date())
                                        .plusDays(w.calendarBase() + w.days().getFirst())
                                        .toString();
                        String cycle =
                                w.fixed() == null
                                        ? (w.days().size() == 1
                                                ? date
                                                : date.substring(5)
                                                        + " 等 "
                                                        + w.days().size()
                                                        + " 日")
                                        : date.substring(5)
                                                + " 起 "
                                                + (w.fixed().weekdays() != 0
                                                        ? "每周"
                                                        : switch (w.fixed().period()) {
                                                            case 1 -> "每日";
                                                            case 2 -> "隔日";
                                                            default ->
                                                                    "每" + w.fixed().period() + "日";
                                                        });
                        p.center(cycle, 425, y, 128, 26, NAVY);
                        p.button("修改", 555, y, 72, 25, () -> desk.work(j));
                    }
                    p.button("新增天窗", 15, 383, 100, 26, () -> desk.work(-1));
                };
        return f;
    }

    static PlanForm work(TimetableDesk desk, int edit) {
        var f = new PlanForm(desk, edit < 0 ? "新增施工天窗" : "修改施工天窗", 439);
        f.shared = "work";
        f.edit = edit;
        WorkWindow old = edit < 0 ? null : desk.job.works().get(edit);
        f.route = old == null ? desk.activeRoute() : old.route();
        f.start = old == null ? 0 : old.from();
        f.end = old == null ? 1 : old.to();
        f.side =
                old != null
                        ? old.side()
                        : !f.line().available(true)
                                ? WorkWindow.Side.DOWN
                                : !f.line().available(false)
                                        ? WorkWindow.Side.UP
                                        : WorkWindow.Side.BOTH;
        int base = old == null ? desk.windowDay() : old.calendarBase();
        f.calendar =
                new OperatingCalendar(
                        LocalDate.parse(desk.job.date()).plusDays(base),
                        old == null ? List.of(0) : old.days(),
                        old == null ? null : old.fixed(),
                        Math.max(0, desk.windowDay() - base));
        f.workTimes =
                new WorkTimes(
                        old == null ? 0 : old.start(),
                        old == null ? 0 : old.duration().railwaySeconds());
        f.times.put("开始", f.workTimes.start);
        f.times.put("结束", f.workTimes.end);
        f.times.put("时长", f.workTimes.duration);
        f.body =
                () -> {
                    var p = f.p;
                    p.group("封锁区间", 13, 42, 622, 77);
                    f.workEndpoint(true, 28);
                    p.center("至", 230, 57, 32, 24, BLACK);
                    f.workEndpoint(false, 265);
                    f.combo(
                            f.side.label,
                            484,
                            56,
                            135,
                            () -> {
                                var sides =
                                        f.line().available(true) && f.line().available(false)
                                                ? List.of(WorkWindow.Side.values())
                                                : List.of(f.side);
                                f.list(
                                        135,
                                        sides.stream().map(side -> side.label).toList(),
                                        sides.indexOf(f.side),
                                        i -> f.side = sides.get(i));
                            });
                    if (desk.routes.size() > 1) {
                        p.text("径路", 28, 94);
                        f.routeChoice(80, 87, 250, f::switchWork);
                    } else p.text("封锁所选两站之间的区间，站内股道可用。", 28, 94, DARK);
                    f.timeField("开始", 21, 137, 110);
                    f.timeField("结束", 229, 137, 110);
                    f.timeField("时长", 436, 137, 110);
                    if (f.workTimes.start.seconds() + f.workTimes.duration.seconds() >= DAY_SECONDS)
                        p.text("次日结束", 311, 168, NAVY);
                    f.drawCalendar("施工开始日", 208);
                    if (edit >= 0 && f.error.isEmpty())
                        p.button(
                                "删除天窗",
                                16,
                                399,
                                104,
                                26,
                                () -> {
                                    try {
                                        var list = new ArrayList<>(desk.job.works());
                                        list.remove(edit);
                                        desk.applyWorks(list);
                                    } catch (IllegalArgumentException ex) {
                                        f.error = ex.getMessage();
                                    }
                                });
                };
        f.accept =
                () -> {
                    var list = new ArrayList<>(desk.job.works());
                    if (f.workTimes.end.seconds() >= DAY_SECONDS)
                        throw new IllegalArgumentException("结束时刻请填 00:00:00 至 23:59:59");
                    var value =
                            new WorkWindow(
                                    f.start,
                                    f.end,
                                    f.side,
                                    f.workTimes.start.seconds(),
                                    f.interval("时长"),
                                    base,
                                    f.calendar.dates(),
                                    f.calendar.fixed(),
                                    f.route);
                    if (edit < 0) list.add(value);
                    else list.set(edit, value);
                    desk.applyWorks(list);
                };
        return f;
    }

    private int corresponding(int oldRoute, int row) {
        var source = desk.line(oldRoute).stations().get(row);
        for (int i = 0; i < line().stations().size(); i++)
            if (line().stations().get(i).id().equals(source.id())) return i;
        return -1;
    }

    private void switchWork(int target) {
        int previous = route;
        route = target;
        int a = corresponding(previous, start), b = corresponding(previous, end);
        start = a >= 0 && b >= 0 && a != b ? Math.min(a, b) : 0;
        end = a >= 0 && b >= 0 && a != b ? Math.max(a, b) : 1;
        if (!line().available(true)) side = WorkWindow.Side.DOWN;
        else if (!line().available(false)) side = WorkWindow.Side.UP;
    }

    private void workEndpoint(boolean left, int x) {
        int row = left ? start : end;
        int min = left ? 0 : 1, max = line().stations().size() - (left ? 2 : 1);
        combo(
                station(row),
                x,
                56,
                199,
                () -> {
                    var names =
                            line().stations().subList(min, max + 1).stream()
                                    .map(Station::name)
                                    .toList();
                    list(
                            199,
                            names,
                            row - min,
                            i -> {
                                if (left) {
                                    start = min + i;
                                    end = Math.max(end, start + 1);
                                } else {
                                    end = min + i;
                                    start = Math.min(start, end - 1);
                                }
                            });
                });
    }

    static PlanForm rules(TimetableDesk desk) {
        var f = new PlanForm(desk, "编图参数", 293);
        f.shared = "rules";
        f.route = desk.activeRoute();
        var r = desk.job.rules();
        f.values.put("日期", desk.job.date());
        f.values.put("默认限速", "" + r.speed());
        for (int i = 0; i < desk.routes.size(); i++)
            f.values.put(
                    "限速" + i,
                    r.routeSpeeds().containsKey(i) ? r.routeSpeeds().get(i).toString() : "");
        f.time("出发追踪", r.departureGap());
        f.time("到达追踪", r.arrivalGap());
        f.time("同股间隔", r.platform());
        f.body =
                () -> {
                    f.field("日期", 20, 40, 210);
                    f.field("默认限速", 330, 40, 145);
                    f.p.text("km/h", 568, 46);
                    f.p.text("日期变更同时平移车次和天窗，按周安排的仍保持原星期。", 20, 73, DARK);
                    f.p.text("径路限速", 20, 108);
                    f.routeChoice(
                            102,
                            101,
                            210,
                            i -> {
                                f.route = i;
                                f.focus("限速" + i);
                            });
                    f.textBox("限速" + f.route, 330, 101, 110);
                    f.p.text("km/h　留空按默认值", 451, 108, DARK);
                    f.p.group("最小间隔（铁路时分秒）", 14, 148, 622, 86);
                    f.timeField("出发追踪", 22, 165, 115);
                    f.timeField("到达追踪", 226, 165, 115);
                    f.timeField("同股间隔", 430, 165, 115);
                };
        f.accept =
                () ->
                        desk.preview(
                                new Job(
                                        f.values.get("日期"),
                                        new Rules(
                                                f.dec("默认限速"),
                                                f.interval("出发追踪"),
                                                f.interval("到达追踪"),
                                                f.interval("同股间隔"),
                                                f.routeSpeeds()),
                                        desk.job.trains(),
                                        desk.job.works()),
                                desk.job.trains().isEmpty() ? -1 : 0);
        return f;
    }

    private Map<Integer, Double> routeSpeeds() {
        var speeds = new HashMap<Integer, Double>();
        for (int i = 0; i < desk.routes.size(); i++) {
            String key = "限速" + i;
            if (!values.get(key).isBlank()) speeds.put(i, dec(key));
        }
        return speeds;
    }

    static PlanForm plans(TimetableDesk desk) {
        var f = new PlanForm(desk, "车次计划", 369);
        f.shared = "plans";
        var plans = desk.job.trains();
        f.size = plans.size();
        f.body =
                () -> {
                    var p = f.p;
                    p.well(12, 32, 626, 287, WHITE);
                    for (int i = f.first; i < Math.min(f.first + f.rows(), f.size); i++) {
                        int index = i, y = 35 + (i - f.first) * 28;
                        var plan = plans.get(i);
                        var first =
                                LocalDate.parse(desk.job.date()).plusDays(plan.days().getFirst());
                        var fixed = plan.fixed();
                        String cycle =
                                fixed == null
                                        ? plan.days().size() + " 日"
                                        : fixed.weekdays() != 0
                                                ? "按星期"
                                                : "每" + fixed.period() + "日";
                        if (!plan.suspendedDays().isEmpty())
                            cycle =
                                    "开 "
                                            + (plan.days().size() - plan.suspendedDays().size())
                                            + " 日  停 "
                                            + plan.suspendedDays().size()
                                            + " 日";
                        boolean hover = p.hover(15, y, 620, 28);
                        if (hover) p.fill(15, y, 620, 28, NAVY);
                        int color = hover ? WHITE : BLACK;
                        p.text(String.join("/", plan.numbers()), 22, y + 7, color, 137);
                        p.text(
                                plan.station(desk.routes, 0).name()
                                        + " — "
                                        + plan.station(desk.routes, plan.stops().size() - 1).name(),
                                165,
                                y + 7,
                                color,
                                198);
                        p.text(first + "  " + cycle, 370, y + 7, color, 254);
                        p.hit(15, y, 620, 28, () -> desk.resume(train(desk, index)));
                    }
                };
        return f;
    }

    static PlanForm speed(TimetableDesk desk, SectionEdit edit) {
        var section = edit.section();
        var f = new PlanForm(desk, section.label() + " · 区间平均速度", 150);
        var value = String.format(Locale.ROOT, "%.3f", section.average(edit.throughSeconds()));
        f.values.put("均速", value);
        f.focus("均速");
        f.body =
                () -> {
                    f.field("均速", 22, 43, 99);
                    f.p.text("km/h", 209, 49);
                    f.p.text("上限  " + section.limit() + " km/h", 295, 49, NAVY);
                    f.p.text(Math.round(section.metres()) + " m", 500, 49, TEAL);
                    f.p.text("均速换算纯运行，另计起附和停附。", 22, 83, DARK);
                };
        f.accept =
                () -> {
                    if (value.equals(f.values.get("均速"))) desk.cancel();
                    else desk.apply(edit.speed(f.dec("均速"), false));
                };
        return f;
    }

    static PlanForm train(TimetableDesk desk, int edit) {
        var f = new PlanForm(desk, edit < 0 ? "增加车次" : "修改车次及开行日", 754);
        f.shared = "train";
        var trains = desk.job.trains();
        Request old = edit < 0 ? null : trains.get(edit);
        var v = old != null ? old.stock() : desk.stocks().forNewTrain(trains);
        f.calendar =
                new OperatingCalendar(
                        LocalDate.parse(desk.job.date()),
                        old == null ? List.of(0) : old.days(),
                        old == null ? null : old.fixed(),
                        desk.windowDay(),
                        old == null ? Set.of() : old.suspendedDays());
        f.edit = edit;
        f.route = old == null ? desk.activeRoute() : old.route();
        f.path = new TrainPath(desk.routes, f.route, old);
        f.passenger =
                old == null ? trains.isEmpty() || trains.getLast().passenger() : old.passenger();
        f.origin = old == null || old.origin();
        f.terminal = old == null || old.terminal();
        f.values.put("车次", old == null ? "" : old.number());
        f.times.put("开车", new PlanTimeField(old == null ? 0 : old.departure() % DAY_SECONDS, false));
        f.useStock(v);
        f.bindVisits();
        f.focus("车次");
        f.body = f::trainBody;
        f.accept = f::commit;
        return f;
    }

    private void useStock(Stock v) {
        values.put("车型", v == null ? "" : v.name());
        values.put("最高速度", v == null ? "" : StockEditor.number(v.speed()));
        values.put("加速度", v == null ? "" : StockEditor.number(v.acceleration()));
        values.put("减速度", v == null ? "" : StockEditor.number(v.braking()));
    }

    private Stock readStock() {
        return new Stock(values.get("车型").strip(), dec("最高速度"), dec("加速度"), dec("减速度"));
    }

    private Stock draftStock() {
        try {
            return readStock();
        } catch (NumberFormatException incomplete) {
            return null;
        }
    }

    private void stockFields(int top, boolean dropdown) {
        p.group("车型参数", 13, top, 624, 88);
        field("车型", 23, top + 16, 182);
        if (dropdown) comboArrow(105, top + 16, 182, true, this::chooseStock);
        field("最高速度", 328, top + 16, 140);
        p.text("km/h", 558, top + 22);
        field("加速度", 23, top + 50, 140);
        p.text("m/s²", 253, top + 56);
        field("减速度", 328, top + 50, 140);
        p.text("m/s²", 558, top + 56);
    }

    private void chooseStock() {
        var entries = desk.stocks().entries();
        var labels = new ArrayList<String>();
        for (var v : entries) labels.add(StockEditor.label(v));
        labels.add("管理车型库…");
        var draft = draftStock();
        int current = draft == null ? -1 : entries.indexOf(draft);
        list(
                416,
                labels,
                current < 0 ? entries.size() : current,
                i -> {
                    if (i == entries.size()) desk.resume(stocks(desk, this));
                    else useStock(entries.get(i));
                });
    }

    static PlanForm stocks(TimetableDesk desk, PlanForm train) {
        var f = new PlanForm(desk, "车型库", 442);
        f.shared = "stocks";
        f.parent = train;
        var editor = new StockEditor(desk.stocks(), train == null ? null : train.draftStock());
        f.stocks = editor;
        f.body =
                () ->
                        editor.draw(
                                f.p,
                                f::stockDetail,
                                train == null
                                        ? null
                                        : () -> f.stockDetail(true, train.draftStock()));
        f.accept =
                () -> {
                    var library = editor.library();
                    desk.saveStocks(
                            library,
                            () -> {
                                if (train != null && editor.selected() != null)
                                    train.useStock(editor.selected());
                                f.close();
                            });
                };
        return f;
    }

    private void stockDetail(boolean add, Stock source) {
        desk.resume(detail(add, source));
    }

    private PlanForm detail(boolean add, Stock source) {
        var detail = new PlanForm(desk, add ? "新增车型" : "修改车型", 192);
        detail.shared = add ? "stock.add" : "stock.edit";
        detail.parent = this;
        detail.useStock(source);
        detail.focus("车型");
        detail.body = () -> detail.stockFields(40, false);
        detail.accept =
                () -> {
                    stocks.put(add, detail.readStock());
                    error = "";
                    detail.close();
                };
        return detail;
    }

    void saveFailed(String message) {
        error = message;
    }

    private void bindVisits() {
        size = path.size();
        up = path.at(0).exit.up();
        route = path.at(0).exit.route();
        times.keySet().removeIf(k -> k.startsWith("#"));
        values.keySet().removeIf(k -> k.startsWith("#"));
        for (int i = 0; i < size; i++) {
            var visit = path.at(i);
            if (i > 0) values.put("#avg" + i, path.speedText(i));
            if (i > 0 && visit.exit != null) values.put("#number" + i, visit.number);
            times.put("#" + i, visit.dwell);
            times.put("#run" + i, visit.run);
            times.put("#acc" + i, visit.acc);
            times.put("#brake" + i, visit.brake);
        }
        error = "";
    }

    private String station(int i) {
        return line().stations().get(i).name();
    }

    private void direct(int target, boolean reverse) {
        path.direct(target, reverse);
        first = 0;
        bindVisits();
    }

    private void switchTrain(int target) {
        direct(target, desk.line(target).available(up) ? up : !up);
    }

    private String viaLabel(TrainPath.Exit exit) {
        var selected = desk.routes.get(exit.route());
        return (selected.reverse(exit.up()) ? "反 " : "") + selected.label(exit.route())
                + (exit.up() ? " 上" : " 下");
    }

    private void combo(String label, int x, int y, int width, Runnable open) {
        p.well(x, y, width, 24, WHITE);
        p.text(label, x + 5, y + 6, BLACK, width - 26);
        comboArrow(x, y, width, false, open);
    }

    private void comboArrow(int x, int y, int width, boolean editable, Runnable open) {
        p.bevel(x + width - 20, y + 2, 18, 20, false);
        p.arrow(x + width - 11, y + 12, 1, BLACK);
        int left = x + p.ox - formX, top = y + p.oy - formY;
        Runnable show =
                () -> {
                    focus("");
                    comboX = left;
                    comboY = top;
                    open.run();
                };
        p.hit(editable ? x + width - 20 : x, y, editable ? 20 : width, 24, show);
        if (editable) openStockList = show;
        // The fixed form coordinates identify the control across different monitor scales.
        // Rebuild its list locally. A selection callback still requires an actual input.
        if (pendingChoice.length == 4 && pendingChoice[0] == left && pendingChoice[1] == top) {
            comboX = left;
            comboY = top;
            open.run();
            if (choices != null) choices.restore(pendingChoice);
            pendingChoice = new int[0];
        }
    }

    private int formX, formY, comboX, comboY;
    private Runnable openStockList;

    private void list(int width, List<String> entries, int selected, IntConsumer accept) {
        int left = Math.clamp(comboX, 3, width() - width - 3);
        choices = new PlanChoices(left, comboY, width, height - 4, entries, selected, accept);
    }

    private void endpoint(boolean start) {
        int from = start ? path.earliest() : 1;
        int until = start ? size - 2 : path.latest();
        var names = new ArrayList<String>();
        for (int i = from; i <= until; i++) names.add(path.endpoint(i).name());
        list(
                183,
                names,
                (start ? 0 : size - 1) - from,
                choice -> {
                    int index = from + choice;
                    if (start) values.put("车次", path.startAt(index, values.get("车次")));
                    else path.endAt(index);
                    first = start ? 0 : Math.max(0, path.size() - rows());
                    bindVisits();
                });
    }

    private void onward(int index) {
        var visit = path.at(index);
        var options = path.choices(index);
        var labels = new ArrayList<String>();
        for (var exit : options) {
            var stations = desk.line(exit.route()).stations();
            labels.add(viaLabel(exit) + "    下一站 " + stations.get(exit.next()).name());
        }
        if (index > 0) labels.add("本站结束");
        list(
                257,
                labels,
                visit.exit == null ? options.size() : options.indexOf(visit.exit),
                choice -> {
                    path.onward(index, choice == options.size() ? null : options.get(choice));
                    bindVisits();
                });
    }

    private void trainBody() {
        int left = p.ox;
        p.translate(left + (width() - 650) / 2, p.oy);
        field("车次", 23, 28, 182);
        timeField("开车", 328, 28, 124);
        combo(
                passenger ? "客车" : "货车",
                555,
                28,
                81,
                () -> list(81, List.of("客车", "货车"), passenger ? 0 : 1, i -> passenger = i == 0));
        if (desk.routes.size() > 1) {
            p.text("径路", 23, 63);
            routeChoice(105, 57, 182, this::switchTrain);
        }
        combo(
                up ? "上行" : "下行",
                16,
                86,
                74,
                () -> {
                    if (line().available(!up))
                        list(
                                74,
                                List.of("下行", "上行"),
                                up ? 1 : 0,
                                i -> {
                                    if ((i == 1) != up) direct(route, i == 1);
                                });
                    else list(74, List.of(up ? "上行" : "下行"), 0, i -> {});
                });
        combo(
                origin ? "始发" : "接入",
                101,
                86,
                68,
                () -> list(68, List.of("始发", "接入"), origin ? 0 : 1, i -> origin = i == 0));
        combo(path.at(0).station.name(), 170, 86, 164, () -> endpoint(true));
        combo(
                terminal ? "终到" : "交出",
                347,
                86,
                68,
                () -> list(68, List.of("终到", "交出"), terminal ? 0 : 1, i -> terminal = i == 0));
        combo(path.at(size - 1).station.name(), 416, 86, 204, () -> endpoint(false));
        stockFields(127, true);
        p.translate(left, p.oy);
        p.text("经由站", 22, 232);
        p.text("区间长度", 99, 232);
        p.text("均速 km/h", 175, 232);
        p.text("纯运行", 284, 232);
        p.text("起附", 389, 232);
        p.text("停附", 486, 232);
        p.text("股道", 572, 232);
        p.text("停时", 658, 232);
        p.text("发出经由", 755, 232);
        p.text("车次", 905, 232);
        p.well(13, 252, width() - 27, 240, WHITE);
        if (focusedRow >= 0)
            first = Math.clamp(first, Math.max(0, focusedRow - rows() + 1), focusedRow);
        first = Math.min(first, Math.max(0, size - rows()));
        for (int i = first; i < Math.min(size, first + rows()); i++) {
            int index = i, y = 256 + (i - first) * 29;
            var visit = path.at(i);
            var station = visit.station;
            p.text(station.name(), 20, y + 6, BLACK, 72);
            if (i > 0) {
                var e = path.at(i - 1).exit;
                var section = desk.line(e.route()).sections().get(Math.min(e.row(), e.next()));
                p.text(Math.round(section.metres(e.up())) + " m", 96, y + 6, TEAL, 71);
                textBox("#avg" + i, 171, y, 81);
                timeField("#run" + i, 256, y, 94);
                timeField("#acc" + i, 353, y, 94);
                timeField("#brake" + i, 450, y, 94);
            }
            combo(
                    station.tracks().get(visit.track).name(),
                    547,
                    y,
                    74,
                    () ->
                            list(
                                    96,
                                    station.tracks().stream().map(Track::name).toList(),
                                    visit.track,
                                    iTrack -> visit.track = iTrack));
            if (i == 0 || i == size - 1)
                p.text(i == 0 ? (origin ? "始发" : "接入") : (terminal ? "终到" : "交出"), 639, y + 6);
            else timeField("#" + i, 624, y, 94);
            combo(
                    visit.exit == null ? "本站结束" : viaLabel(visit.exit),
                    722,
                    y,
                    144,
                    () -> onward(index));
            if (i == 0) p.text(values.get("车次"), 875, y + 6, NAVY, 96);
            else if (visit.exit != null) textBox("#number" + i, 870, y, 104);
        }
        p.text("均速与纯运行互换。上站起车加起附，本站停车加停附。停时为零表示通过。车次留空沿用上一段。", 17, 497, DARK, width() - 34);
        p.translate(left + (width() - 650) / 2, p.oy);
        drawCalendar(origin ? "始发日期" : "接入日期", 525);
        p.translate(left, p.oy);
    }

    record NormalizedDeparture(int seconds, List<Integer> dates) {}

    static NormalizedDeparture normalizeDeparture(int t, List<Integer> dates) {
        if (t >= DAY_SECONDS) {
            if (dates.size() > 1 || dates.getFirst() != 0)
                throw new IllegalArgumentException("已指定日期，开车请填 00:00 至 23:59:59");
            dates = List.of(t / DAY_SECONDS);
        }
        return new NormalizedDeparture(dates.getFirst() * DAY_SECONDS + t % DAY_SECONDS, dates);
    }

    private void commit() {
        var calls = path.stops();
        var departure = normalizeDeparture(times.get("开车").seconds(), calendar.dates());
        int t = departure.seconds();
        var dates = departure.dates();
        var v = readStock();
        var train =
                new Request(
                        values.get("车次").strip(),
                        passenger,
                        v,
                        t,
                        calls,
                        origin,
                        terminal,
                        dates,
                        calendar.fixed(),
                        route,
                        path.legs(values.get("车次").strip()),
                        calendar.suspendedDays());
        path.validateSpeeds(train, desk.job.rules());
        var trains = new ArrayList<>(desk.job.trains());
        if (edit < 0) trains.add(train);
        else trains.set(edit, train);
        desk.preview(desk.job.withTrains(trains), edit < 0 ? trains.size() - 1 : edit);
    }

    private double dec(String key) {
        return Double.parseDouble(values.get(key));
    }

    private void time(String key, Interval interval) {
        times.put(key, new PlanTimeField(interval.railwaySeconds()));
    }

    private Interval interval(String key) {
        return new Interval(times.get(key).seconds());
    }

    private void timeField(String key, int x, int y, int w) {
        if (!key.startsWith("#")) {
            tab.add(key);
            p.text(key, x, y + 6);
            x += 82;
        }
        var field = times.get(key);
        boolean active = focus.equals(key);
        Runnable grab = () -> focus(key);
        field.draw(p, x, y, w, active, grab);
        if (active) {
            int left = x + p.ox;
            // Paint and register hits last, so the floating editor also wins over the next row.
            popup = () -> field.drawPopup(p, left - p.ox, y + 24, w, grab);
        }
    }

    void blurTime() {
        if (times.containsKey(focus) || focus.startsWith("#") || focus.equals(PERIOD)) focus("");
    }

    private void focus(String key) {
        focus = key;
        focusedRow = key.startsWith("#") ? Integer.parseInt(key.replaceFirst("^#[a-z]*", "")) : -1;
        replace = true;
        if (times.containsKey(key)) times.get(key).enter();
    }

    private void drawCalendar(String title, int top) {
        calendar.draw(
                p,
                title,
                top,
                workTimes != null,
                () -> {
                    values.put(PERIOD, calendar.intervalText());
                    textBox(PERIOD, 445, 590, 60);
                },
                () -> {
                    var options = OperatingCalendar.SPANS;
                    combo(
                            options.get(calendar.spanIndex()) + " 天",
                            547,
                            589,
                            75,
                            () ->
                                    list(
                                            75,
                                            options.stream().map(n -> n + " 天").toList(),
                                            calendar.spanIndex(),
                                            calendar::selectSpan));
                });
    }

    private void setValue(String key, String value) {
        values.put(key, value);
        if (key.startsWith("#avg")) path.speedInput(Integer.parseInt(key.substring(4)), value);
        if (key.startsWith("#number")) path.at(Integer.parseInt(key.substring(7))).number = value;
        if (key.equals(PERIOD)) {
            calendar.editInterval(value);
            error = "";
        }
    }

    private void field(String key, int x, int y, int w) {
        p.text(key, x, y + 6);
        textBox(key, x + 82, y, w);
    }

    private void textBox(String key, int x, int y, int w) {
        if (!key.startsWith("#")) tab.add(key);
        boolean active = focus.equals(key);
        p.well(x, y, w, 24, WHITE);
        String text = values.get(key);
        if (key.startsWith("#avg") && !text.isBlank()) {
            try {
                if (text.length() > 9 && (!active || replace))
                    text = String.format(Locale.ROOT, "%.4f", Double.parseDouble(text));
            } catch (NumberFormatException ignored) {
                // Keep partial input visible until submission.
            }
        }
        if (key.equals("车型") && path != null) w -= 20;
        if (active && replace) p.fill(x + 3, y + 4, Math.min(w - 6, p.width(text) + 3), 16, NAVY);
        p.text(
                text + (active && !replace ? "_" : ""),
                x + 5,
                y + 6,
                active && replace ? WHITE : BLACK,
                w - 9);
        p.hit(x, y, w, 24, () -> focus(key));
    }

    void scroll(int amount) {
        if (choices != null) {
            choices.scroll(amount);
            return;
        }
        if (stocks != null) {
            stocks.scroll(amount);
            return;
        }
        if (focusedRow >= 0) blurTime();
        first = Math.clamp(first + amount, 0, Math.max(0, size - rows()));
    }

    int width() {
        return path == null ? width : 993;
    }

    int height() {
        return height;
    }

    void draw(int x, int y) {
        formX = x;
        formY = y;
        tab.clear();
        p.translate(x, y);
        p.bevel(0, 0, width(), height, false);
        p.title(3, 3, width() - 6, title);
        p.captionButton(width() - 24, 5, 2, this::close);
        popup = null;
        body.run();
        p.text(error, 16, height - 24, RED, 397);
        if (path != null && edit >= 0 && error.isEmpty())
            p.button("删除整项计划", 16, height - 40, 112, 26, () -> desk.deletePlan(edit));
        if (accept != null) {
            String action =
                    stocks == null
                            ? "确定"
                            : parent != null && stocks.selected() != null ? "保存并选用" : "保存";
            p.button(action, width() - 218, height - 40, 92, 26, this::submit);
        }
        p.button("取消", width() - 113, height - 40, 92, 26, this::close);
        if (popup != null) popup.run();
        if (pendingChoice.length != 0) pendingChoice = new int[0];
        if (choices != null) choices.draw(p, () -> choices = null);
        p.translate(0, 0);
    }

    private void submit() {
        try {
            accept.run();
        } catch (DateTimeException e) {
            error = "日期格式为 yyyy-MM-dd";
        } catch (NumberFormatException e) {
            error = "请检查输入的数字";
        } catch (IllegalArgumentException e) {
            error = e.getMessage();
        }
    }

    private void nextField(boolean reverse) {
        // Include rows outside the viewport. Focusing a row scrolls it into view.
        var order = new ArrayList<>(tab);
        if (path != null) {
            for (int i = 1; i < size; i++) {
                order.add("#avg" + i);
                order.add("#run" + i);
                order.add("#acc" + i);
                order.add("#brake" + i);
                if (i != size - 1) {
                    order.add("#" + i);
                    order.add("#number" + i);
                }
            }
        }
        int current = order.indexOf(focus);
        if (current < 0 && reverse) current = 0;
        focus(order.get(Math.floorMod(current + (reverse ? -1 : 1), order.size())));
    }

    private void timeChanged(PlanTimeField field, int before) {
        if (field.seconds() == before) return;
        if (workTimes != null) workTimes.changed(field);
        if (focus.startsWith("#run")) {
            path.timeInput(focusedRow);
            values.put("#avg" + focusedRow, path.speedText(focusedRow));
        }
    }

    void key(int key, int mods) {
        if (choices != null) {
            if (choices.key(key)) choices = null;
            return;
        }
        if (stocks != null) {
            switch (key) {
                case GLFW_KEY_UP -> stocks.move(-1);
                case GLFW_KEY_DOWN -> stocks.move(1);
                case GLFW_KEY_PAGE_UP -> stocks.move(-StockEditor.ROWS);
                case GLFW_KEY_PAGE_DOWN -> stocks.move(StockEditor.ROWS);
            }
        }
        if (focus.equals("车型")
                && openStockList != null
                && (key == GLFW_KEY_DOWN || key == GLFW_KEY_F4)) {
            openStockList.run();
            return;
        }
        if (key == GLFW_KEY_ESCAPE) close();
        else if (key == GLFW_KEY_ENTER && accept != null) submit();
        else if (!tab.isEmpty() && key == GLFW_KEY_TAB) nextField((mods & GLFW_MOD_SHIFT) != 0);
        else if (times.containsKey(focus)) {
            var field = times.get(focus);
            int before = field.seconds();
            try {
                if (key == GLFW_KEY_V && (mods & GLFW_MOD_CONTROL) != 0)
                    field.paste(
                            net.minecraft.client.Minecraft.getInstance()
                                    .keyboardHandler
                                    .getClipboard());
                else field.key(key, mods);
                timeChanged(field, before);
                error = "";
            } catch (IllegalArgumentException ex) {
                error = ex.getMessage();
            }
        } else if (values.containsKey(focus)) {
            String value = values.get(focus);
            if (key == GLFW_KEY_BACKSPACE || key == GLFW_KEY_DELETE) {
                setValue(
                        focus,
                        replace || value.isEmpty()
                                ? ""
                                : value.substring(0, value.offsetByCodePoints(value.length(), -1)));
                replace = false;
            } else if (key == GLFW_KEY_A && (mods & GLFW_MOD_CONTROL) != 0) replace = true;
            else if (key == GLFW_KEY_V && (mods & GLFW_MOD_CONTROL) != 0)
                net.minecraft.client.Minecraft.getInstance()
                        .keyboardHandler
                        .getClipboard()
                        .codePoints()
                        .forEach(this::character);
        }
    }

    void character(int code) {
        if (choices != null) return;
        if (times.containsKey(focus)) {
            var field = times.get(focus);
            int before = field.seconds();
            try {
                field.character(code);
                error = "";
            } catch (IllegalArgumentException ex) {
                error = ex.getMessage();
            } finally {
                timeChanged(field, before);
            }
            return;
        }
        if (!values.containsKey(focus) || Character.isISOControl(code)) return;
        if (focus.equals(PERIOD) && !Character.isDigit(code)) return;
        if (focus.equals("日期") && !Character.isDigit(code) && code != '-') return;
        if (focus.startsWith("#avg")
                || focus.startsWith("限速")
                || switch (focus) {
                    case "最高速度", "加速度", "减速度", "均速", "默认限速" -> true;
                    default -> false;
                }) {
            if (code == '。' || code == '．') code = '.';
            if (!Character.isDigit(code) && code != '.') return;
            if (code == '.' && !replace && values.get(focus).contains(".")) return;
        }
        String value = replace ? "" : values.get(focus);
        if (value.length() < 32) setValue(focus, value + Character.toString(code));
        replace = false;
    }
}
