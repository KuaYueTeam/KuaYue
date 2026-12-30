package cn.kycraft.kuayue.content.scheduling.dmis.client;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.content.scheduling.dmis.DeskRoutes;
import cn.kycraft.kuayue.content.scheduling.dmis.DeskRoutes.*;

import java.util.*;

final class RouteWindow {
    private final DispatchDesk d;
    private final DeskDialog f;
    private final DeskPaint p;
    private final DeskRoutes routes;
    private boolean assignments;
    private int selected, station = -1;
    private String train = "";
    private final List<Via> draft = new ArrayList<>();

    RouteWindow(DispatchDesk d, boolean assignments) {
        this.d = d;
        this.assignments = assignments;
        p = d.p;
        routes = d.book.routes;
        f = d.forms.window("车次场次管理", 849, 550);
        if (!routes.paths.isEmpty()) select(routes.paths.getFirst());
        else reset();
        choose(routes.assigned.isEmpty() ? "" : routes.assigned.keySet().iterator().next());
        f.put("desk", d.book.section);
        f.paint = this::draw;
        f.openChild = i -> {
            if (i < draft.size()) editStop(i);
        };
        f.extra = (v, restore) -> {
            if (!restore) {
                v.putBoolean("route.assignments", this.assignments);
                v.putString("route.train", train);
                v.putInt("route.selected", selected);
                v.putInt("route.station", station);
                int[] points = new int[draft.size() * 3];
                for (int i = 0; i < draft.size(); i++) {
                    var via = draft.get(i);
                    points[3 * i] = via.row();
                    points[3 * i + 1] = via.entrance();
                    points[3 * i + 2] = via.exit();
                }
                v.putIntArray("route.via", points);
                return;
            }
            int id = v.getInt("route.selected");
            if (id != 0 && routes.paths.stream().noneMatch(r -> r.id() == id)) return;
            int[] points = v.getIntArray("route.via");
            if (points.length % 3 != 0) return;
            var stops = new ArrayList<Via>();
            for (int i = 0; i < points.length; i += 3) {
                if (points[i] < 0 || points[i] >= d.book.sites.size()) return;
                stops.add(new Via(points[i], points[i + 1], points[i + 2]));
            }
            draft.clear();
            draft.addAll(stops);
            selected = id;
            train = v.getString("route.train");
            this.assignments = v.getBoolean("route.assignments");
            station = Math.clamp(v.getInt("route.station"), -1, draft.size() - 1);
        };
        f.confirm =
                () -> {
                    if (this.assignments) saveAssignment();
                    else saveRoute();
                };
    }

    private void reset() {
        selected = 0;
        draft.clear();
        station = -1;
        f.put("id", "" + (routes.paths.stream().mapToInt(Route::id).max().orElse(0) + 1));
        f.put("name", "");
        f.focus("name");
    }

    private void select(Route r) {
        selected = r.id();
        station = -1;
        f.put("id", "" + selected);
        f.put("name", r.name());
        draft.clear();
        draft.addAll(r.stops());
        f.focus = "";
    }

    private void saveRoute() {
        Route r =
                new Route(
                        Forms.integer(f.val("id"), 1, 9999),
                        f.val("name").strip(),
                        draft,
                        true,
                        selected == 0 ? null : routes.byId(selected).path());
        routes.replace(selected, r);
        select(r);
        choose(train);
        d.save();
    }

    private void choose(String number) {
        train = number;
        var a = routes.assigned.get(number);
        f.put("train", number);
        f.put(
                "route",
                a == null
                        ? routes.names().stream().findFirst().orElse("")
                        : routes.byId(a.route()).name());
        f.put("start", a != null && a.origin() ? "始发" : "接入");
        f.put("end", a != null && a.terminal() ? "终到" : "交出");
    }

    private void saveAssignment() {
        String number = trainNumber(f.val("train"));
        var path = routes.byName(f.val("route"));
        routes.assigned.remove(train);
        routes.assigned.put(
                number,
                new Assignment(path.id(), f.val("start").equals("始发"), f.val("end").equals("终到")));
        choose(number);
        d.save();
    }

    private void draw() {
        p.edge(9, 47, 701, 495, WHITE, DARK);
        for (int i = 0; i < 2; i++) {
            boolean tab = i == 1;
            p.button(
                    tab ? "指定列车径路" : "径路管理",
                    tab ? 72 : 9,
                    27,
                    tab ? 86 : 63,
                    21,
                    () -> {
                        assignments = tab;
                        f.focus = "";
                        f.scroll = 0;
                    });
            if (tab == assignments) p.fill(tab ? 73 : 10, 46, tab ? 84 : 61, 3, FACE);
        }
        p.text("请选择行调台", 728, 113);
        f.combo("desk", 727, 141, 96, List.of(d.book.section));
        p.button("返回", 736, 399, 85, 31, f.cancel);
        if (assignments) bindings();
        else paths();
    }

    private void paths() {
        p.text("本台径路", 20, 78);
        p.text("径路经由站", 321, 78);
        p.group("", 24, 106, 289, 338);
        p.group("", 325, 106, 305, 278);
        List<String[]> table = new ArrayList<>();
        int index = -1;
        for (var r : routes.paths) {
            if (r.id() == selected) index = table.size();
            table.add(new String[] {"" + (table.size() + 1), "" + r.id(), r.name()});
        }
        f.grid(
                35,
                130,
                266,
                302,
                "序号 径路号 径路名称".split(" "),
                new int[] {37, 48, 161},
                table,
                index,
                i -> select(routes.paths.get(i)));
        int scroll = f.scroll;
        int row = index < 0 ? table.size() : index;
        if (row >= scroll && row < scroll + 14) {
            f.field("id", 74, 151 + 19 * (row - scroll), 48);
            f.field("name", 122, 151 + 19 * (row - scroll), 161);
        } else {
            f.field("id", 35, 108, 48);
            f.field("name", 83, 108, 184);
        }
        List<String[]> data = new ArrayList<>();
        for (var v : draft) {
            String n = "" + (data.size() + 1);
            data.add(
                    new String[] {
                        n, f.val("id"), n, d.names().get(v.row()), "" + v.entrance(), "" + v.exit()
                    });
        }
        f.grid(
                336,
                130,
                282,
                247,
                "序号 径路号 站序号 车站 入口 出口".split(" "),
                new int[] {32, 46, 46, 71, 33, 33},
                data,
                station,
                i -> {
                    station = i;
                    if (d.twice) f.child(i);
                });

        p.group("车站操作", 344, 399, 251, 50);
        p.button("新建车站", 399, 412, 71, 28, () -> f.child(-1));
        p.button(
                "删除车站",
                492,
                412,
                71,
                28,
                () -> {
                    if (station >= 0) {
                        draft.remove(station);
                        station = -1;
                    } else if (!draft.isEmpty()) draft.removeLast();
                });
        p.group("径路操作", 52, 474, 508, 49);
        p.button("新建径路", 117, 483, 101, 32, this::reset);
        p.button(
                "删除径路",
                282,
                483,
                101,
                32,
                () -> {
                    if (selected > 0) {
                        routes.delete(selected);
                        if (routes.paths.isEmpty()) reset();
                        else select(routes.paths.getFirst());
                        choose(train);
                        d.save();
                    }
                });
        p.button("保存当前径路", 436, 483, 101, 32, this::saveRoute);
    }

    private void editStop(int i) {
        Via v =
                i >= 0
                        ? draft.get(i)
                        : new Via(
                                draft.isEmpty()
                                        ? d.firstStation()
                                        : Math.min(d.rows().size() - 1, draft.getLast().row() + 1),
                                1,
                                3);
        var e = d.forms.window(i < 0 ? "新建车站" : "径路经由站", 360, 144);
        e.put("row", d.names().get(v.row()));
        e.put("in", "" + v.entrance());
        e.put("out", "" + v.exit());
        e.put("seq", "" + (i < 0 ? draft.size() + 1 : i + 1));
        e.cancel = () -> d.forms.dialog = f;
        e.confirm =
                () -> {
                    int seq = Forms.integer(e.val("seq"), 1, draft.size() + (i < 0 ? 1 : 0));
                    if (!d.names().contains(e.val("row"))) throw new IllegalArgumentException("请选择车站");
                    Via next =
                            new Via(
                                    d.names().indexOf(e.val("row")),
                                    Forms.integer(e.val("in"), 1, 999),
                                    Forms.integer(e.val("out"), 1, 999));
                    if (i >= 0) draft.remove(i);
                    draft.add(seq - 1, next);
                    station = seq - 1;
                    e.cancel.run();
                };
        e.paint =
                () -> {
                    p.text("站序号", 24, 40);
                    p.text("车站", 89, 40);
                    p.text("入口", 219, 40);
                    p.text("出口", 283, 40);
                    e.field("seq", 24, 60, 55);
                    e.combo("row", 89, 60, 118, d.names());
                    e.field("in", 219, 60, 52);
                    e.field("out", 283, 60, 52);
                    e.pair(88, 102, 72, 39);
                };
    }

    private void bindings() {
        List<String[]> rows = new ArrayList<>();
        var numbers = new ArrayList<>(routes.assigned.keySet());
        for (String n : numbers) {
            var binding = routes.assigned.get(n);
            var r = routes.byId(binding.route());
            rows.add(
                    new String[] {
                        "" + (rows.size() + 1),
                        n,
                        r.up() ? "上行" : "下行",
                        r.name(),
                        binding.origin() ? "始发" : "接入",
                        binding.terminal() ? "终到" : "交出"
                    });
        }
        int i = train.isEmpty() ? rows.size() : numbers.indexOf(train);
        f.grid(
                75,
                115,
                581,
                299,
                "序号 结束车次 方向 径路 接入/始发 终到/交出".split(" "),
                new int[] {60, 90, 70, 180, 80, 80},
                rows,
                i,
                k -> choose(numbers.get(k)));
        int y = i >= f.scroll && i < f.scroll + 14 ? 136 + 19 * (i - f.scroll) : 422;
        f.field("train", 137, y, 90);
        var path = routes.paths.stream().filter(r -> r.name().equals(f.val("route"))).findFirst();
        f.read(path.isEmpty() ? "" : path.get().up() ? "上行" : "下行", 227, y, 70);
        f.combo("route", 297, y, 180, routes.names());
        f.combo("start", 477, y, 80, List.of("始发", "接入"));
        f.combo("end", 557, y, 80, List.of("终到", "交出"));
        p.group("", 115, 459, 426, 59);
        p.button(
                "新建",
                157,
                469,
                90,
                31,
                () -> {
                    choose("");
                    f.focus("train");
                });
        p.button(
                "删除",
                289,
                469,
                90,
                31,
                () -> {
                    routes.assigned.remove(train);
                    choose("");
                    d.save();
                });
        p.button("保存", 419, 469, 90, 31, this::saveAssignment);
    }

    static void reroute(DispatchDesk d) {
        DeskPaint p = d.p;
        var t = d.chart.require();
        var f = d.forms.window("改变列车径路", 459, 365);
        List<Route> choices = d.book.routes.paths;
        suggest(f, t, choices);
        f.confirm =
                () -> {
                    var r = d.book.routes.byName(f.val("route"));
                    var outline =
                            DeskRoutes.draw(
                                    d.book, r, t.number, t.start().arr, t.origin, t.terminal);
                    if (t.calls.stream().anyMatch(c -> c.fixed() && outline.at(c.row) == null))
                        throw new IllegalArgumentException("新径路缺少已报点或锁定的车站");
                    for (int i = 0; i < outline.calls.size(); i++) {
                        var call = outline.calls.get(i);
                        var prior = t.at(call.row);
                        if (prior != null && prior.fixed()) {
                            if (i > 0 && outline.calls.get(i - 1).dep > prior.arr)
                                throw new IllegalArgumentException("新径路与已报时刻冲突");
                            outline.change(i, prior.arr, prior.dep, true);
                            outline.calls.set(i, prior);
                        }
                    }
                    d.checkpoint();
                    t.calls = outline.calls;
                    d.chart.locate(t);
                    f.done();
                };
        f.paint =
                () -> {
                    p.well(17, 36, 425, 272, WHITE);
                    f.maxScroll = Math.max(0, choices.size() - 16);
                    for (int i = f.scroll; i < Math.min(f.scroll + 16, choices.size()); i++) {
                        String name = choices.get(i).name();
                        int y = 38 + (i - f.scroll) * 16;
                        boolean on = name.equals(f.val("route"));
                        if (on) p.fill(19, y, 421, 16, NAVY);
                        p.text(name, 21, y + 2, on ? WHITE : BLACK);
                        p.hit(19, y, 421, 16, () -> f.put("route", name));
                    }
                    f.pair(91, 320, 100, 80);
                };
    }

    static void suggest(DeskDialog f, Train t, List<Route> paths) {
        for (var r : paths)
            if (r.stops().getFirst().row() == t.start().row
                    && r.stops().getLast().row() == t.end().row) {
                f.put("route", r.name());
                break;
            }
    }
}
