package cn.kycraft.kuayue.content.scheduling.dmis.client;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.content.scheduling.dmis.PlanFile;

import java.util.*;
import java.util.function.IntConsumer;

/** Figures 2-5-14 through 2-5-20. A long-term train has its own independent timetable. */
final class ServiceDates {
    final DispatchDesk d;
    final DeskPaint p;

    ServiceDates(DispatchDesk d) {
        this.d = d;
        p = d.p;
    }

    void show(String name) {
        switch (name) {
            case "另存为长期增开列车" -> store();
            case "长期增开列车" -> extras();
            default -> suspensions();
        }
    }

    private Period defaultDates() {
        return new Period(d.date(0), d.date(29 * 1440));
    }

    void store() {
        Train train = d.chart.require();
        var f = d.forms.window("时间范围", 287, 188);
        f.put("start", defaultDates().start());
        f.put("end", defaultDates().end());
        f.paint =
                () -> {
                    p.group("", 14, 40, 259, 98);
                    p.text("开始时间：", 36, 50);
                    p.text("结束时间：", 177, 50);
                    p.text("格式：  01/31/2003", 27, 70);
                    f.field("start", 25, 90, 94);
                    f.field("end", 161, 90, 94);
                    f.pair(48, 150, 75, 28);
                };
        f.confirm =
                () -> {
                    var dates = new Period(f.val("start"), f.val("end"));
                    d.book.extra.put(train.number, new Extra(dates, PlanFile.template(train)));
                    f.done();
                };
    }

    void extras() {
        var f = d.forms.window("长期增开列车窗口", 717, 543);
        var keys = new ArrayList<>(d.book.extra.keySet());
        int[] selected = {-1};
        f.selection(keys, selected);
        IntConsumer select =
                i -> {
                    selected[0] = i;
                    var dates = d.book.extra.get(keys.get(i)).dates();
                    f.put("start", dates.start());
                    f.put("end", dates.end());
                };
        if (!keys.isEmpty()) select.accept(0);
        f.confirm =
                () -> {
                    if (selected[0] < 0) return;
                    String n = keys.get(selected[0]);
                    d.book.extra.put(
                            n,
                            new Extra(
                                    new Period(f.val("start"), f.val("end")),
                                    d.book.extra.get(n).train()));
                    d.save();
                };
        f.paint =
                () -> {
                    p.text("车次：", 19, 38);
                    p.well(14, 63, 107, 425, WHITE);
                    p.text("格式：  01/31/2003", 246, 42);
                    p.text("格式：  01/31/2003", 539, 42);
                    p.text("开始时间：", 153, 66);
                    p.text("结束时间：", 433, 66);
                    f.field("start", 246, 58, 159);
                    f.field("end", 539, 58, 158);
                    p.text("列车数据：", 221, 99);
                    p.button(
                            "删除列车",
                            129,
                            129,
                            70,
                            22,
                            () -> {
                                if (selected[0] >= 0) {
                                    d.book.extra.remove(keys.remove(selected[0]));
                                    selected[0] = -1;
                                    if (!keys.isEmpty()) select.accept(0);
                                    else {
                                        f.put("start", "");
                                        f.put("end", "");
                                    }
                                    d.save();
                                }
                            });
                    var rows = new ArrayList<String[]>();
                    if (selected[0] >= 0)
                        for (var c : d.book.extra.get(keys.get(selected[0])).train().calls) {
                            rows.add(
                                    new String[] {
                                        "" + (rows.size() + 1),
                                        d.rows().get(c.row),
                                        d.date(c.arr),
                                        time(c.arr),
                                        d.date(c.dep),
                                        time(c.dep),
                                        c.track,
                                        "" + c.entrance,
                                        "" + c.exit
                                    });
                        }
                    f.grid(
                            204,
                            129,
                            498,
                            353,
                            "序号 车站 到达日期 到达时 出发日期 出发时 股道 入口 出口".split(" "),
                            new int[] {45, 46, 86, 46, 86, 46, 46, 45, 45},
                            rows,
                            -1,
                            null);
                    f.maxScroll = Math.max(0, keys.size() - 26);
                    for (int i = f.scroll; i < Math.min(f.scroll + 26, keys.size()); i++) {
                        int j = i, y = 65 + (i - f.scroll) * 16;
                        boolean on = i == selected[0];
                        if (on) p.fill(16, y, 103, 15, NAVY);
                        p.text(keys.get(i), 18, y + 2, on ? WHITE : BLACK);
                        p.hit(16, y, 103, 16, () -> select.accept(j));
                    }
                    p.button("保存", 317, 506, 75, 23, f.confirm);
                    p.button("关闭", 413, 506, 75, 23, f.cancel);
                };
    }

    void suspensions() {
        var f = d.forms.window("长期停运列车窗口", 467, 440);
        var keys = new ArrayList<>(d.book.suspended.keySet());
        int[] selection = {-1};
        f.selection(keys, selection);
        f.openChild = i -> {
            if (i == -1) edit(f, "", keys, selection);
            else if (selection[0] >= 0) edit(f, keys.get(selection[0]), keys, selection);
        };
        f.paint =
                () -> {
                    var rows = new ArrayList<String[]>();
                    for (var n : keys) {
                        var dates = d.book.suspended.get(n);
                        rows.add(
                                new String[] {
                                    "" + (rows.size() + 1), n, dates.start(), dates.end()
                                });
                    }
                    f.grid(
                            5,
                            25,
                            375,
                            316,
                            "序号 车次 起始日期 结束日期".split(" "),
                            new int[] {65, 104, 100, 102},
                            rows,
                            selection[0],
                            i -> selection[0] = i);
                    String old = selection[0] < 0 ? "" : keys.get(selection[0]);
                    p.button("增加", 403, 86, 49, 22, () -> f.child(-1));
                    p.button(
                            "修改",
                            403,
                            127,
                            49,
                            22,
                            old.isEmpty() ? null : () -> f.child(selection[0]));
                    p.button(
                            "删除",
                            403,
                            167,
                            49,
                            22,
                            old.isEmpty()
                                    ? null
                                    : () -> {
                                        d.book.suspended.remove(old);
                                        keys.remove(old);
                                        selection[0] = -1;
                                        d.save();
                                    });
                    p.button("关闭", 181, 402, 75, 23, f.cancel);
                };
    }

    void edit(DeskDialog parent, String old, List<String> keys, int[] selection) {
        var f = d.forms.window(old.isEmpty() ? "增加长期停运记录" : "修改长期停运记录", 366, 166);
        var period = d.book.suspended.getOrDefault(old, defaultDates());
        f.put("number", old);
        f.put("start", period.start());
        f.put("end", period.end());
        f.focus("number");
        f.cancel = () -> d.forms.dialog = parent;
        f.confirm =
                () -> {
                    String n = trainNumber(f.val("number"));
                    var dates = new Period(f.val("start"), f.val("end"));
                    d.book.suspended.remove(old);
                    d.book.suspended.put(n, dates);
                    keys.clear();
                    keys.addAll(d.book.suspended.keySet());
                    selection[0] = keys.indexOf(n);
                    d.save();
                    f.cancel.run();
                };
        f.paint =
                () -> {
                    p.group("", 14, 38, 338, 81);
                    p.text("车次", 46, 46);
                    p.text("开始时间", 141, 46);
                    p.text("结束时间", 246, 46);
                    p.text("格式： 01/31/2003", 141, 64);
                    f.field("number", 33, 85, 86);
                    f.field("start", 138, 85, 86);
                    f.field("end", 242, 85, 86);
                    f.pair(101, 129, 75, 18);
                };
    }
}
