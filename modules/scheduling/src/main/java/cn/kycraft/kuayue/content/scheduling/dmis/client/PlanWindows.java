package cn.kycraft.kuayue.content.scheduling.dmis.client;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;
import cn.kycraft.kuayue.content.scheduling.dmis.PlanFile;
import cn.kycraft.kuayue.time.RailwayClock;

import java.util.*;
import java.util.function.*;

final class PlanWindows {
    final Forms owner;
    final Graph g;
    final DispatchDesk d;
    final DeskPaint p;

    PlanWindows(Forms owner) {
        this.owner = owner;
        d = owner.d;
        g = d.chart;
        p = d.p;
    }

    void show(String name) {
        switch (name) {
            case "人工报点" -> report();
            case "列车详细数据" -> details(g.require());
            case "区间运行时分", "车站运行时分" -> times();
            case "间隔参数", "车站间隔时分" -> interval();
            case "删除多条计划" -> bulk();
            case "列车优先级" -> priorities();
            case "图定计划", "生成图定计划" -> fixed();
            case "下达计划" -> send(true);
            case "发邻台", "收计划" -> adjacent(name.equals("发邻台"));
            case "保密列车" -> d.toggle("保密/" + g.require().number);
            case "区间运行分析", "交接车数统计", "查询车务终端状态" -> statistics(name);
            case "调阅历史图" -> history();
            case "打印" -> preview(false);
            case "长期增开列车", "长期停运列车", "另存为长期增开列车" -> new ServiceDates(d).show(name);
            case "合并车次", "救援列车" -> pair(name);
            case "取消合并车次", "取消救援列车" -> {
                var t = g.require();
                d.book.notes.remove(name.substring(2) + "/" + t.number);
                d.save();
            }
            case "更改密码", "用户管理" -> owner.message(name, "本机使用玩家身份接班", null);
            case "查询红外线位置" -> owner.message(name, "本区段未接入红外线设备", null);
            case "层叠窗口", "垂直窗口", "水平窗口" -> {
                d.minimized = false;
                if (!d.restored) d.restore();
                d.wx = 8;
                d.wy = 46;
                d.ww = name.equals("垂直窗口") ? d.w / 2 : d.w - 16;
                d.wh = name.equals("水平窗口") ? d.h / 2 : d.h - 85;
            }
            default -> d.notice(name + "　未连接");
        }
    }

    private void details(Train t) {
        var f = owner.window(t.number + "列车详细数据", 662, 485);
        var rows = new ArrayList<String[]>();
        int i = 1;
        for (var c : t.calls)
            rows.add(
                    new String[] {
                        "" + i++,
                        d.rows().get(c.row),
                        d.date(c.arr),
                        (c.actualArrival ? "*" : "") + time(c.arr),
                        d.date(c.dep),
                        (c.actualDeparture ? "*" : "") + time(c.dep),
                        c.track,
                        c.entrance != 0 ? "" + c.entrance : t.up() ? "3" : "1",
                        c.exit != 0 ? "" + c.exit : t.up() ? "1" : "3"
                    });
        f.paint =
                () -> {
                    f.grid(
                            5,
                            23,
                            650,
                            416,
                            "序号 车站 到达日期 到达时间 出发日期 出发时间 股道号 入口 出口".split(" "),
                            new int[] {52, 80, 80, 80, 80, 80, 72, 50, 54},
                            rows,
                            -1,
                            null);
                    p.button("关闭", 299, 461, 75, 20, f.cancel);
                };
    }

    private String actual(long stamp, int fallback) {
        return stamp == 0 ? d.book.moment(fallback) : RailwayClock.displayMinute(stamp);
    }

    static int reportRow(List<Train> view, int station, String run, String call) {
        if (run.isEmpty()) return -1;
        for (int i = 0; i < view.size(); i++) {
            var train = view.get(i);
            var point = train.at(station);
            if (run.equals(train.runKey) && point != null && call.equals(point.key)) return i;
        }
        return -1;
    }

    private void report() {
        var f = owner.window("人工报点窗口", 714, 387);
        int[] station = {g.selected == null ? d.firstStation() : g.point().row}, chosen = {0};
        cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan[] seen = {d.book};
        String[] submittedKey = {""};
        f.put("st", d.names().get(station[0]));
        f.put("dir", "上下行");
        var view = new ArrayList<Train>();
        IntConsumer choose =
                i -> {
                    if (i < 0 || i >= view.size()) {
                        chosen[0] = -1;
                        return;
                    }
                    chosen[0] = i;
                    Call c = view.get(i).at(station[0]);
                    f.put("a", c.actualArrival ? actual(c.actualArrived, c.arr) : "");
                    f.put("b", c.actualDeparture ? actual(c.actualDeparted, c.dep) : "");
                };
        Runnable fill = () -> {
            view.clear();
            for (var tr : d.book.trains)
                if (tr.at(station[0]) != null && (f.val("dir").equals("上下行")
                        || tr.up() == f.val("dir").equals("上行"))) view.add(tr);
            view.sort(Comparator.comparingInt(tr -> tr.at(station[0]).arr));
        };
        Runnable refresh = () -> {
            fill.run();
            choose.accept(Math.max(0, view.indexOf(g.selected)));
        };
        refresh.run();
        f.extra = (v, restore) -> {
            if (!restore) {
                var train = chosen[0] < 0 ? null : view.get(chosen[0]);
                v.putString("report.station", d.book.sites.get(station[0]).id().toString());
                v.putString("report.run", train == null ? "" : train.runKey);
                v.putString("report.call", train == null ? "" : train.at(station[0]).key);
                return;
            }
            chosen[0] = -1;
            view.clear();
            for (int i = 0; i < d.book.sites.size(); i++) {
                if (!d.book.sites.get(i).id().toString().equals(v.getString("report.station"))) continue;
                station[0] = i;
                f.put("st", d.names().get(i));
                fill.run();
                // Do not run the click handler: it would replace unsubmitted times with actuals.
                chosen[0] = reportRow(view, i, v.getString("report.run"), v.getString("report.call"));
                break;
            }
        };
        Runnable apply =
                () -> {
                    if (chosen[0] < 0) return;
                    var t = view.get(chosen[0]);
                    var c = t.at(station[0]);
                    if (d.book.online()) {
                        submittedKey[0] = t.runKey;
                        d.menu.command("actual", c.key, f.val("a"), f.val("b"));
                        return;
                    }
                    boolean arr = !f.val("a").isBlank(), dep = !f.val("b").isBlank();
                    int a = arr ? d.book.parseMoment(f.val("a"), c.arr) : c.arr,
                            b = dep ? d.book.parseMoment(f.val("b"), c.dep) : Math.max(a, c.dep);
                    int idx = t.calls.indexOf(c);
                    t.change(idx, a, b, true);
                    c.actualArrival = arr;
                    c.actualDeparture = dep;
                    g.choose(t, idx);
                    d.save();
                };
        f.confirm =
                () -> {
                    if (chosen[0] < 0) return;
                    apply.run();
                    if (chosen[0] + 1 < view.size()) choose.accept(chosen[0] + 1);
                    f.focus("a");
                };
        f.paint =
                () -> {
                    if (d.book.online()
                            && d.menu.plan != null
                            && d.menu.plan != seen[0]
                            && d.menu.pending == 0) {
                        String keepKey =
                                chosen[0] >= 0 && chosen[0] < view.size()
                                        ? view.get(chosen[0]).runKey
                                        : "";
                        String keepCall = chosen[0] < 0 ? "" : view.get(chosen[0]).at(station[0]).key;
                        Call before = chosen[0] < 0 ? null : view.get(chosen[0]).at(station[0]);
                        boolean editedArrival = before != null && !f.val("a").equals(
                                before.actualArrival ? actual(before.actualArrived, before.arr) : "");
                        boolean editedDeparture = before != null && !f.val("b").equals(
                                before.actualDeparture ? actual(before.actualDeparted, before.dep) : "");
                        seen[0] = d.menu.plan;
                        if (d.book.date.equals(d.menu.plan.date)
                                && d.book.sites.equals(d.menu.plan.sites)) {
                            d.book = d.menu.plan;
                            d.chart.bind(false);
                        }
                        fill.run();
                        chosen[0] = reportRow(view, station[0], keepKey, keepCall);
                        if (chosen[0] >= 0) {
                            var current = view.get(chosen[0]).at(station[0]);
                            boolean submitted = keepKey.equals(submittedKey[0]);
                            if (submitted || !editedArrival && !f.focus.equals("a"))
                                f.put("a", current.actualArrival ? actual(current.actualArrived, current.arr) : "");
                            if (submitted || !editedDeparture && !f.focus.equals("b"))
                                f.put("b", current.actualDeparture ? actual(current.actualDeparted, current.dep) : "");
                        }
                        submittedKey[0] = "";
                    }
                    for (int i = 0; i < 3; i++) {
                        String v = Graph.FILTERS[i];
                        p.check(
                                v,
                                91 + 120 * i,
                                40,
                                92,
                                v.equals(f.val("dir")),
                                true,
                                () -> {
                                    f.put("dir", v);
                                    refresh.run();
                                });
                    }
                    p.group("车次列表：", 16, 64, 679, 276);
                    p.text("车    站：", 493, 95);
                    f.combo(
                            "st",
                            565,
                            90,
                            98,
                            d.names(),
                            v -> {
                                station[0] = d.names().indexOf(v);
                                f.put("st", v);
                                refresh.run();
                            });
                    var data = new ArrayList<String[]>();
                    for (var t : view) {
                        var c = t.at(station[0]);
                        data.add(
                                new String[] {
                                    (d.menu.network != null && d.menu.network.pending.containsKey(c.key) ? "* " : "") + t.number,
                                    d.book.moment(c.plannedArr),
                                    d.book.moment(c.plannedDep),
                                    c.actualArrival ? actual(c.actualArrived, c.arr) : "--:--",
                                    c.actualDeparture ? actual(c.actualDeparted, c.dep) : "--:--"
                                });
                    }
                    f.grid(
                            15,
                            90,
                            464,
                            243,
                            "车次 计划到达 计划出发 实际到达 实际出发".split(" "),
                            new int[] {69, 94, 94, 94, 94},
                            data,
                            chosen[0],
                            choose);
                    for (int i = 0; i < 4; i++)
                        p.text(
                                List.of("计划到达：", "计划出发：", "实际到达：", "实际出发：").get(i),
                                491,
                                135 + i * 46);
                    if (chosen[0] >= 0) {
                        var c = view.get(chosen[0]).at(station[0]);
                        f.read(d.book.moment(c.plannedArr), 568, 131, 114);
                        f.read(d.book.moment(c.plannedDep), 568, 174, 114);
                        f.field("a", 568, 220, 114);
                        f.field("b", 568, 272, 114);
                        var pending = d.menu.network == null ? null : d.menu.network.pending.get(c.key);
                        if (pending != null) {
                            p.text("车站报点　到 " + RailwayClock.displaySecond(pending.arrived), 489, 299);
                            p.text("　　　　　发 " + RailwayClock.displaySecond(pending.departed), 489, 317);
                            String site = d.book.sites.get(c.row).id().toString();
                            p.button("接受车站报点", 507, 350, 145, 23,
                                    () -> d.menu.command("accept", site, c.key, Long.toString(pending.version)));
                        }
                    }
                    p.button("报点", 252, 350, 88, 23, f.confirm);
                    p.button("关闭", 374, 350, 88, 23, f.cancel);
                };
    }

    private void bulk() {
        var f = owner.window("成批删除列车", 375, 363);
        f.confirm =
                () -> {
                    var remove = new HashSet<Train>();
                    for (int i = 0; i < d.book.trains.size(); i++)
                        if (f.flags.contains(d.book.trains.get(i).runKey)) remove.add(d.book.trains.get(i));
                    d.book.trains.removeAll(remove);
                    g.clear();
                    d.adjusting = false;
                    f.done();
                };
        f.paint =
                () -> {
                    var rows = new ArrayList<String[]>();
                    int i = 0;
                    for (var t : d.book.trains) {
                        rows.add(
                                new String[] {
                                    "" + (i + 1),
                                    t.number,
                                    f.flags.contains(t.runKey) ? "☑" : "☐",
                                    "" + (2482 + i)
                                });
                        i++;
                    }
                    f.grid(
                            6,
                            29,
                            359,
                            272,
                            new String[] {"序号", "车次号", "选中", "index"},
                            new int[] {78, 78, 78, 78},
                            rows,
                            -1,
                            n -> f.toggle(d.book.trains.get(n).runKey));
                    p.button(
                            "全部选中",
                            101,
                            320,
                            54,
                            26,
                            () -> {
                                boolean all = f.flags.size() == rows.size();
                                f.flags.clear();
                                if (!all) for (var t : d.book.trains) f.flags.add(t.runKey);
                            });
                    f.pair(162, 321, 44, 5);
                };
    }

    private void times() {
        var f = owner.window("区间运行时分", 729, 328);
        var links = d.book.network.links();
        int[] state = links.stream().mapToInt(d.book::minutes).toArray();
        f.put("station", "〈所有〉");
        var indexes = new ArrayList<Integer>();
        var rows = new ArrayList<String[]>();
        Runnable load =
                () -> {
                    rows.clear();
                    indexes.clear();
                    for (int i = 0; i < links.size(); i++) {
                        var link = links.get(i);
                        var start = d.book.stationLabel(link.from().toString());
                        if (!f.val("station").equals("〈所有〉") && !f.val("station").equals(start)) continue;
                        indexes.add(i);
                        rows.add(new String[] {
                                "" + (rows.size() + 1), start,
                                d.book.stationLabel(link.to().toString()), "", "",
                                link.up() ? "上行" : "下行", link.line(), "0:0", "0:0", state[i] + ":0"
                        });
                    }
                };
        load.run();
        f.extra = (v, restore) -> {
            if (!restore) {
                v.putIntArray("times.minutes", state.clone());
                return;
            }
            int[] durations = v.getIntArray("times.minutes");
            if (durations.length != state.length) return;
            for (int i = 0; i < state.length; i++)
                if (durations[i] != d.book.minutes(links.get(i)) && (durations[i] < 1 || durations[i] > 600)) return;
            System.arraycopy(durations, 0, state, 0, state.length);
            load.run();
        };
        f.openChild = n -> {
            if (n < 0 || n >= indexes.size()) return;
            int row = indexes.get(n);
            var child = owner.window("区间运行时分", 326, 138);
            child.put("time", "" + state[row]);
            child.focus("time");
            child.cancel = () -> owner.dialog = f;
            child.confirm =
                    () -> {
                        state[row] = Forms.integer(child.val("time"), 1, 600);
                        load.run();
                        owner.dialog = f;
                    };
            child.paint =
                    () -> {
                        p.text(
                                rows.get(n)[1] + " — " + rows.get(n)[2],
                                24,
                                39);
                        child.field("time", 172, 35, 80);
                        p.text("分钟", 257, 39);
                        child.pair(70, 97, 79, 30);
                    };
        };
        f.confirm =
                () -> {
                    for (int i = 0; i < state.length; i++)
                        if (state[i] != d.book.minutes(links.get(i)))
                            d.book.runningTimes.put(links.get(i).key(), state[i]);
                    f.done();
                };
        f.paint =
                () -> {
                    p.text("起始车站", 43, 35);
                    var all = new ArrayList<>(d.names());
                    all.addFirst("〈所有〉");
                    f.combo(
                            "station",
                            122,
                            31,
                            97,
                            all,
                            v -> {
                                f.put("station", v);
                                load.run();
                            });
                    f.grid(
                            15,
                            59,
                            700,
                            219,
                            "序号 区间开始站 区间结束站 出口 进口 方向 径路 停车附加分 起车附加分 区间运行时分".split(" "),
                            new int[] {42, 72, 72, 42, 42, 62, 121, 76, 80, 71},
                            rows,
                            -1,
                            f::child);
                    f.pair(224, 294, 75, 94);
                };
    }

    private void interval() {
        var f = owner.window("间隔参数", 433, 173);
        f.put("time", "" + d.book.interval);
        f.focus("time");
        f.confirm =
                () -> {
                    d.book.interval = Forms.integer(f.val("time"), 0, 120);
                    f.done();
                };
        f.paint =
                () -> {
                    p.group("常用参数", 15, 43, 403, 67);
                    p.text("同股道最小间隔", 43, 68);
                    f.field("time", 178, 62, 128);
                    p.text("分钟", 314, 67);
                    f.pair(95, 132, 87, 50);
                };
    }

    private void priorities() {
        var f = owner.window("列车优先级窗口", 561, 309);
        int[] ix = {0};
        var list = new ArrayList<>(d.book.trains);
        list.sort(Comparator.comparingInt(t -> t.priority));
        f.extra = (v, restore) -> {
            if (!restore) {
                var keys = new net.minecraft.nbt.ListTag();
                for (var t : list) keys.add(net.minecraft.nbt.StringTag.valueOf(t.runKey));
                v.put("priority.runs", keys);
                v.putInt("priority.row", ix[0]);
                return;
            }
            var keys = v.getList("priority.runs", net.minecraft.nbt.Tag.TAG_STRING);
            if (keys.size() != list.size() || list.isEmpty()) return;
            var remaining = new HashMap<String, Train>();
            for (var t : list) remaining.put(t.runKey, t);
            var sorted = new ArrayList<Train>();
            for (var key : keys) {
                var t = remaining.remove(key.getAsString());
                if (t == null) return;
                sorted.add(t);
            }
            list.clear();
            list.addAll(sorted);
            ix[0] = Math.clamp(v.getInt("priority.row"), 0, list.size() - 1);
        };
        f.confirm =
                () -> {
                    int i = 0;
                    for (var t : list) t.priority = i++;
                    f.done();
                };
        f.paint =
                () -> {
                    p.text("计划列车优先级", 51, 33);
                    var rows = new ArrayList<String[]>();
                    for (var t : list)
                        rows.add(
                                new String[] {
                                    "" + (rows.size() + 1),
                                    t.number,
                                    t.start().actualArrival ? "实际" : "计划",
                                    t.calls.stream().anyMatch(c -> c.manualStart) ? "人工" : "自动",
                                    t.exclude ? "不参与" : "参与"
                                });
                    f.grid(
                            16,
                            52,
                            387,
                            199,
                            "序号 列车车次号 计划/实际 是否人工 是否参加".split(" "),
                            new int[] {57, 80, 77, 78, 75},
                            rows,
                            ix[0],
                            n -> ix[0] = n);
                    for (int i = 0; i < 5; i++) {
                        int k = i;
                        p.button(
                                List.of("调至最高", "提高优先级", "降低优先级", "调至最低", "全部取默认优先级").get(i),
                                414,
                                63 + 36 * i,
                                119,
                                23,
                                () -> {
                                    if (list.isEmpty()) return;
                                    if (k == 4) {
                                        list.sort(Comparator.comparing(t -> !t.passenger));
                                        return;
                                    }
                                    int pos =
                                            Math.clamp(
                                                    switch (k) {
                                                        case 0 -> 0;
                                                        case 1 -> ix[0] - 1;
                                                        case 2 -> ix[0] + 1;
                                                        default -> list.size() - 1;
                                                    },
                                                    0,
                                                    list.size() - 1);
                                    list.add(pos, list.remove(ix[0]));
                                    ix[0] = pos;
                                    f.showRow(pos);
                                });
                    }
                    f.pair(171, 269, 88, 42);
                };
    }

    private void fixed() {
        var f = owner.window("生成固定计划窗口", 489, 506);
        f.put("station", "全部区段");
        f.put("from", "0");
        f.put("to", "23");
        f.put("dir", "上下行");
        f.put("no", "基本车次");
        Collections.addAll(f.flags, "客车", "货车", "始发", "非始发");
        var list = new ArrayList<Train>();
        var candidates = new ArrayList<>(g.basic.stream().map(PlanFile::copy).toList());
        for (var extra : d.book.extra.values())
            if (extra.dates().active(d.book.date))
                candidates.add(PlanFile.copy(extra.train()));
        var positions = new IdentityHashMap<Train, Integer>();
        for (int i = 0; i < candidates.size(); i++) positions.put(candidates.get(i), i);
        f.extra = (v, restore) -> {
            if (!restore) {
                v.putIntArray("fixed.rows", list.stream().mapToInt(positions::get).toArray());
                return;
            }
            var chosen = new LinkedHashSet<Train>();
            for (int i : v.getIntArray("fixed.rows")) {
                if (i < 0 || i >= candidates.size() || !chosen.add(candidates.get(i))) return;
            }
            list.clear();
            list.addAll(chosen);
        };
        Runnable refresh =
                () -> {
                    int a = Forms.integer(f.val("from"), 0, 23),
                            b = Forms.integer(f.val("to"), 0, 24);
                    list.clear();
                    for (var t : candidates) {
                        int h = t.start().arr / 60;
                        if (!(a <= b ? h >= a && h <= b : h >= a || h <= b)
                                || !f.flags.contains(t.passenger ? "客车" : "货车")
                                || !f.flags.contains(t.origin ? "始发" : "非始发")) continue;
                        if (!f.val("dir").equals("上下行")
                                && !f.val("dir").equals(t.up() ? "上行" : "下行")) continue;
                        if (!f.val("station").equals("全部区段")
                                && !f.val("station").equals(d.names().get(t.start().row))) continue;
                        list.add(t);
                    }
                    if (f.flags.contains("sort")) list.sort(Comparator.comparing(t -> t.number));
                };
        refresh.run();
        f.confirm =
                () -> {
                    d.checkpoint();
                    int added = 0;
                    for (var t : list) {
                        if (d.book.suspended(t)) continue;
                        if (d.book.containsService(t) && !f.flags.contains("force")) continue;
                        if (f.val("no").equals("带帽车次") && !t.hat.isBlank()) t.number = t.hat;
                        d.book.trains.add(PlanFile.fresh(t));
                        added++;
                    }
                    g.clear();
                    d.notice("生成 " + added + " 条计划线");
                    f.done();
                };
        f.paint =
                () -> {
                    var names = new ArrayList<>(d.names());
                    names.addFirst("全部区段");
                    p.text("车站：", 44, 46);
                    f.combo("station", 92, 42, 100, names);
                    for (int i = 0; i < 4; i++)
                        p.group(
                                List.of("运行方向", "车种", "运行类型", "双车次选择").get(i),
                                30 + 98 * i,
                                78,
                                86,
                                63);
                    for (int i = 0; i < 3; i++)
                        f.radio("dir", Graph.FILTERS[i], 38, 88 + i * 17, 76);
                    for (int i = 0; i < 2; i++) {
                        String a = Graph.FILTERS[i + 3], b = i == 0 ? "非始发" : "始发";
                        f.check(a, a, 139, 89 + i * 27, 68);
                        f.check(b, b, 226, 89 + i * 27, 78);
                        f.radio("no", i == 0 ? "基本车次" : "带帽车次", 328, 89 + i * 27, 82);
                    }
                    p.text("时间范围：", 39, 155);
                    f.field("from", 125, 150, 81);
                    p.text("至", 238, 155);
                    f.field("to", 292, 150, 82);
                    p.text("时", 391, 155);
                    p.text("接入/始发列车", 17, 182);
                    f.check("sort", "按车次排序", 146, 180, 110);
                    f.check("force", "强制生成已存在的列车", 265, 180, 186);
                    var rows = new ArrayList<String[]>();
                    for (var t : list)
                        rows.add(
                                new String[] {
                                    "" + (rows.size() + 1),
                                    t.number,
                                    d.book.moment(t.start().arr),
                                    d.book.containsService(t)
                                            ? "√"
                                            : "",
                                    d.book.extra.containsKey(t.number) ? "√" : "",
                                    d.book.suspended(t) ? "√" : ""
                                });
                    f.grid(
                            15,
                            205,
                            417,
                            254,
                            "序号 车次号 开始时间 已存在 长期加开 长期停运".split(" "),
                            new int[] {40, 66, 94, 61, 68, 69},
                            rows,
                            -1,
                            n -> f.put("row", "" + n));
                    p.button(
                            "删除",
                            442,
                            328,
                            32,
                            70,
                            () -> {
                                if (!f.val("row").isEmpty()) {
                                    int n = Integer.parseInt(f.val("row"));
                                    if (n >= 0 && n < list.size()) list.remove(n);
                                }
                            });
                    p.button("读取列表", 47, 469, 88, 23, refresh);
                    f.pair(180, 469, 88, 47);
                };
    }

    void send(boolean startReview) {
        var f = owner.window("下发车站计划窗口", 583, 452);
        f.put("start", d.book.moment(d.currentMinute()));
        f.put("end", d.book.moment(d.currentMinute() + 180));
        var recipients = d.receivers();
        var targets = new LinkedHashMap<String, String>();
        for (int i = 0; i < recipients.size(); i++)
            targets.put(recipients.get(i), d.book.stationKey(i));
        f.flags.addAll(targets.values());
        f.shared = "issue";
        if (startReview) d.menu.command("review_cancel");
        f.confirm =
                () -> {
                    d.book.parseMoment(f.val("start"), 0);
                    d.book.parseMoment(f.val("end"), 0);
                    if (d.menu.network == null) {
                        d.notice("车务终端未连接，计划未发送");
                        return;
                    }
                    if (d.menu.plan != d.book || d.menu.pending != 0) {
                        d.notice("运行图已更新，请重新核对");
                        return;
                    }
                    var args = new ArrayList<>(List.of(f.val("start"), f.val("end")));
                    for (var target : targets.values()) if (f.flags.contains(target)) args.add(target);
                    d.menu.command("issue", args.toArray(String[]::new));
                };
        f.paint =
                () -> {
                    var view = d.menu.network;
                    if (view != null && !view.releaseToken.isEmpty()) {
                        var warnings = view.warnings.stream().map(w -> new String[] {w}).toList();
                        f.grid(6, 24, 558, 345, new String[] {"阶段计划冲突  第 " + (view.warningPage + 1) + " 页"},
                                new int[] {554}, warnings, -1, i -> {});
                        if (view.warningPage > 0)
                            p.button("上一页", 10, 377, 65, 23, () -> d.menu.command("review_page", view.releaseToken, "-"));
                        if (view.moreWarnings)
                            p.button("下一页", 79, 377, 65, 23, () -> d.menu.command("review_page", view.releaseToken, "+"));
                        p.text(view.releaseScope, 170, 382);
                        p.button("确认下达", 367, 417, 88, 23, () -> d.menu.command("issue_confirm", view.releaseToken));
                        p.button("返回核对", 257, 417, 88, 23, () -> d.menu.command("review_cancel"));
                        return;
                    }
                    var rows = new ArrayList<String[]>();
                    for (var s : d.receivers()) {
                        var state = d.menu.network == null ? null : d.menu.network.stations.get(targets.get(s));
                        rows.add(
                                new String[] {
                                    (f.flags.contains(targets.get(s)) ? "√ " : "") + s,
                                    state == null ? "" : RailwayClock.displayMinute(state.sent()),
                                    state == null ? "" : RailwayClock.displayMinute(state.start()),
                                    state == null ? "" : RailwayClock.displayMinute(state.end()),
                                    state != null && state.received() > 0
                                            ? "是"
                                            : state != null && !state.connected() ? "离线" : "*否",
                                    state != null && state.signed() > 0 ? "是" : "*否",
                                    state == null ? "" : state.signer()
                                });
                    }
                    f.grid(
                            6,
                            24,
                            553,
                            347,
                            "车站 上次下达 开始时间 结束时间 是否接收 是否签收 签收人".split(" "),
                            new int[] {76, 94, 94, 94, 60, 60, 55},
                            rows,
                            -1,
                            i -> f.toggle(targets.get(recipients.get(i))));
                    p.text("开始时间：", 32, 396);
                    f.field("start", 106, 388, 107);
                    p.text("结束时间：", 277, 395);
                    f.field("end", 358, 388, 107);
                    p.text("18.00代表18:00", 363, 427);
                    p.button("发送", 147, 417, 88, 23, f.confirm);
                    p.button("关闭", 257, 417, 88, 23, f.cancel);
                };
    }

    private void adjacent(boolean out) {
        var f = owner.window(out ? "发送邻台计划" : "接收邻台计划", out ? 557 : 635, out ? 560 : 529);
        f.put("start", d.book.moment(d.currentMinute()));
        f.put("end", d.book.moment(d.currentMinute() + 180));
        f.paint =
                () -> {
                    if (out) {
                        f.grid(
                                28,
                                46,
                                513,
                                94,
                                "邻台 上次时间 开始时间 结束时间 接收 签收".split(" "),
                                new int[] {165, 85, 85, 85, 45, 44},
                                List.of(),
                                -1,
                                null);
                        p.button("发送", 29, 150, 79, 24, () -> d.notice("未连接邻台"));
                        p.text("开始时间", 127, 155);
                        f.field("start", 201, 152, 100);
                        p.text("结束时间", 304, 155);
                        f.field("end", 383, 152, 100);
                        p.text("请选择查看的邻台：", 19, 190);
                        f.read("", 147, 183, 291);
                        f.grid(
                                29,
                                226,
                                493,
                                281,
                                new String[] {"接收车次", "拒绝车次"},
                                new int[] {244, 245},
                                List.of(),
                                -1,
                                null);
                        p.button("关闭", 241, 523, 88, 23, f.cancel);
                    } else {
                        p.group("邻台计划", 10, 46, 611, 465);
                        p.text("接收时间：", 30, 64);
                        f.read("", 109, 59, 192);
                        f.check("done", "已作处理", 355, 68, 120);
                        f.grid(
                                25,
                                105,
                                586,
                                334,
                                "序号 车次 车站 到站时间 离站时间 径路 接受".split(" "),
                                new int[] {68, 65, 65, 65, 65, 186, 68},
                                List.of(),
                                -1,
                                null);
                        p.button("接受计划", 166, 487, 75, 22, null);
                        p.button("申请计划", 384, 487, 75, 22, () -> d.notice("未连接邻台"));
                    }
                };
    }

    private void statistics(String op) {
        var f = owner.window(op, 650, 446);
        var rows = new ArrayList<String[]>();
        for (String name : d.receivers()) {
            int n = d.rows().lastIndexOf(name), a = 0, b = 0, count = 0;
            StringBuilder cars = new StringBuilder();
            for (var t : d.book.trains) {
                var c = t.at(n);
                if (c == null) continue;
                if (c.actualArrival) a++;
                if (c.actualDeparture) b++;
                count++;
                if (c.actualArrival && !c.actualDeparture) cars.append(t.number).append(" ");
            }
            rows.add(
                    new String[] {
                        name,
                        "" + count,
                        "" + a,
                        "" + b,
                        cars.toString(),
                        d.menu.network != null
                                        && d.menu.network.stations.containsKey(d.book.stationKey(name))
                                        && d.menu.network.stations.get(d.book.stationKey(name)).connected()
                                ? "在线"
                                : "未连接"
                    });
        }
        f.paint =
                () -> {
                    f.grid(
                            12,
                            34,
                            625,
                            365,
                            "车站 计划 已到 已发 现存车 终端状态".split(" "),
                            new int[] {116, 64, 64, 64, 218, 95},
                            rows,
                            -1,
                            null);
                    p.button("关闭", 283, 411, 85, 23, f.cancel);
                };
    }

    private void history() {
        var f = owner.window("调阅日班计划窗口", 356, 217);
        f.put("date", d.date(0));
        f.confirm =
                () -> {
                    if (!f.val("date").equals(d.date(0))) {
                        d.notice("硬盘中没有该班历史图");
                        return;
                    }
                    f.close();
                    preview(true);
                    owner.dialog.shared = "历史图预览";
                };
        f.paint =
                () -> {
                    p.group("请选择：", 17, 46, 328, 118);
                    f.field("date", 78, 81, 192);
                    f.check("direct", "直接输入日期", 50, 119, 168);
                    f.pair(93, 183, 61, 51);
                };
    }

    private void pair(String n) {
        var t = g.require();
        var f = owner.window(n, 356, 172);
        var trains = d.book.trains.stream().filter(x -> x != t).map(x -> x.number).toList();
        f.put("train", trains.isEmpty() ? "" : trains.getFirst());
        f.confirm =
                () -> {
                    d.book.notes.put(n + "/" + t.number, trainNumber(f.val("train")));
                    f.done();
                };
        f.paint =
                () -> {
                    p.text("车次号：", 32, 47);
                    f.read(t.number, 125, 41, 166);
                    p.text(n + "：", 32, 85);
                    f.combo("train", 125, 80, 166, trains);
                    f.pair(72, 128, 76, 57);
                };
    }

    void preview(boolean history) {
        var f =
                owner.window(
                        history
                                ? "历史图  " + d.book.date + "  " + d.book.section
                                : "打印预览",
                        d.w - 70,
                        d.h - 88);
        var trains = d.book.trains;
        f.paint =
                () -> {
                    p.button(history ? "关闭" : "退出打印", 16, 28, 82, 23, f.cancel);
                    p.fill(10, 60, f.w - 20, f.h - 70, WHITE);
                    if (!history) {
                        p.text("值班调度员：" + d.book.operator, 21, 67, BLACK, f.w - 42);
                    }
                    int top = history ? 90 : 107;
                    int rowHeight = (f.h - top - 50) / d.rows().size();
                    int y = top;
                    for (var s : d.rows()) {
                        p.text(s, 21, y - 5, GREEN);
                        p.fill(95, y, f.w - 127, 1, GREEN);
                        y += rowHeight;
                    }
                    for (int i = 0; i < 49; i++) {
                        int x = 95 + (f.w - 127) * i / 48;
                        p.fill(x, top, 1, y - top - rowHeight, GREEN);
                        if (i % 2 == 0)
                            p.small(
                                    "" + (i / 2) % 24,
                                    x - 4,
                                    top - 18,
                                    BLACK);
                    }
                    for (var t : trains) {
                        Call prev = null;
                        int a = 0, b = 0;
                        for (var c : t.calls) {
                            int
                                    x =
                                            95
                                                    + (f.w - 127)
                                                            * c.arr
                                                            / 1440,
                                    cy = top + c.row * rowHeight;
                            if (prev != null && a >= 95 && x < f.w - 25)
                                p.line(a, b, x, cy, t.passenger ? RED : BLACK);
                            a = x;
                            b = cy;
                            prev = c;
                        }
                    }
                };
    }
}
