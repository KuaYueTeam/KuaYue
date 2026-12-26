package cn.kycraft.kuayue.content.scheduling.dmis.client;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;

import java.util.*;
import java.util.function.*;

/** Train work records, as entered by the dispatcher (manual §§2.5, 2.6 and 4.2). */
final class TrainWindows {
    final DispatchDesk d;
    final DeskPaint p;

    TrainWindows(DispatchDesk d) {
        this.d = d;
        p = d.p;
    }

    void shunt() {
        var f = d.forms.window("车站甩挂车作业计划", 790, 495);
        var draft = new ArrayList<>(d.book.work);
        int[] sel = {-1};
        f.table(draft, sel, 5, a -> List.of(a.train(), a.station(), a.kind(), a.text(), a.track()),
                r -> new Work(r.get(0), r.get(1), r.get(2), r.get(3), r.get(4)));
        var tracks = new ArrayList<>(d.trackNames());
        tracks.addFirst("随机股道");
        var numbers = d.book.trains.stream().map(t -> t.number).distinct().toList();
        f.put(
                "number",
                d.chart.selected == null
                        ? numbers.stream().findFirst().orElse("")
                        : d.chart.selected.number);
        f.put(
                "station",
                d.chart.selected == null
                        ? d.names().get(d.firstStation())
                        : d.names().get(d.chart.point().row));
        f.put("type", "甩车");
        f.put("track", "随机股道");
        Supplier<Work> work =
                () -> {
                    if (f.val("text").isBlank()) throw new IllegalArgumentException("请输入作业计划内容");
                    return new Work(
                            trainNumber(f.val("number")),
                            f.val("station"),
                            f.val("type"),
                            f.val("text"),
                            f.val("track"));
                };
        f.confirm =
                () -> {
                    d.book.work = draft;
                    f.done();
                };
        f.paint =
                () -> {
                    p.text("车次号", 17, 33);
                    p.text("车站", 120, 33);
                    p.text("作业计划类型", 228, 33);
                    p.text("作业计划内容", 357, 33);
                    p.text("作业股道", 650, 33);
                    f.combo("number", 17, 61, 91, numbers);
                    f.combo("station", 120, 61, 92, d.names());
                    f.combo("type", 228, 61, 108, List.of("甩车", "挂车", "甩挂车"));
                    f.field("text", 357, 60, 270);
                    f.combo("track", 651, 61, 91, tracks);
                    p.group("", 129, 96, 499, 45);
                    p.button(
                            "增加",
                            163,
                            104,
                            99,
                            27,
                            () -> {
                                draft.add(work.get());
                                sel[0] = draft.size() - 1;
                            });
                    p.button(
                            "修改",
                            331,
                            104,
                            99,
                            27,
                            () -> {
                                if (sel[0] >= 0) draft.set(sel[0], work.get());
                            });
                    p.button(
                            "删除",
                            503,
                            104,
                            99,
                            27,
                            () -> {
                                if (sel[0] >= 0) draft.remove(sel[0]);
                                sel[0] = -1;
                            });
                    var data = new ArrayList<String[]>();
                    for (var w : draft)
                        data.add(
                                new String[] {
                                    "" + (data.size() + 1),
                                    w.train(),
                                    w.station(),
                                    w.kind(),
                                    w.text(),
                                    w.track()
                                });
                    f.grid(
                            18,
                            159,
                            709,
                            281,
                            "序号 车次号 作业车站 作业类型 作业内容 作业股道".split(" "),
                            new int[] {50, 90, 90, 120, 210, 105},
                            data,
                            sel[0],
                            i -> {
                                sel[0] = i;
                                var w = draft.get(i);
                                f.put("number", w.train());
                                f.put("station", w.station());
                                f.put("type", w.kind());
                                f.put("text", w.text());
                                f.put("track", w.track());
                            });
                    f.pair(233, 446, 99, 99);
                };
    }

    void engines(Train train) {
        var f = d.forms.window("牵引/挂机车", 686, 322);
        int[] sel = {-1};
        var list = new ArrayList<>(train.engines);
        f.table(list, sel, 5, a -> List.of(a.number(), a.mode(), a.type(), a.from(), a.to()),
                r -> new Engine(r.get(0), r.get(1), r.get(2), r.get(3), r.get(4)));
        var stops = train.calls.stream().map(c -> d.names().get(c.row)).toList();
        f.put("mode", "牵引机车");
        f.put("kind", "柴油机车");
        f.put("from", stops.getFirst());
        f.put("to", stops.getLast());
        f.focus("number");
        Runnable add =
                () -> {
                    if (stops.indexOf(f.val("to")) <= stops.indexOf(f.val("from")))
                        throw new IllegalArgumentException("请检查起止车站");
                    var e =
                            new Engine(
                                    trainNumber(f.val("number")),
                                    f.val("mode"),
                                    f.val("kind"),
                                    f.val("from"),
                                    f.val("to"));
                    if (sel[0] < 0) list.add(e);
                    else list.set(sel[0], e);
                    sel[0] = -1;
                    f.put("number", "");
                };
        f.confirm =
                () -> {
                    if (!f.val("number").isBlank()) add.run();
                    train.engines = list;
                    train.engine = String.join("/", list.stream().map(Engine::number).toList());
                    f.done();
                };
        f.paint =
                () -> {
                    f.read(train.number, 23, 38, 190);
                    p.text("机车号", 23, 87);
                    f.field("number", 115, 85, 96);
                    p.text("牵引方式", 23, 129);
                    f.combo("mode", 115, 127, 96, List.of("牵引机车", "附挂机车", "补机"));
                    p.text("机车类型", 23, 169);
                    f.combo("kind", 115, 167, 96, List.of("柴油机车", "电力机车", "蒸汽机车"));
                    p.text("起始车站", 23, 221);
                    f.combo("from", 117, 219, 95, stops);
                    p.text("结束车站", 23, 267);
                    f.combo("to", 117, 265, 95, stops);
                    var rows = new ArrayList<String[]>();
                    for (var e : list)
                        rows.add(new String[] {e.number(), e.mode(), e.type(), e.from(), e.to()});
                    f.grid(
                            237,
                            37,
                            426,
                            172,
                            "机车号 牵引方式 机车类型 起始车站 结束车站".split(" "),
                            new int[] {84, 84, 84, 84, 84},
                            rows,
                            sel[0],
                            i -> {
                                sel[0] = i;
                                var e = list.get(i);
                                f.put("number", e.number());
                                f.put("mode", e.mode());
                                f.put("kind", e.type());
                                f.put("from", e.from());
                                f.put("to", e.to());
                            });
                    p.button("增加/修改", 281, 219, 86, 28, add);
                    p.button(
                            "删除",
                            489,
                            219,
                            86,
                            28,
                            () -> {
                                if (sel[0] >= 0) list.remove(sel[0]);
                                sel[0] = -1;
                                f.put("number", "");
                            });
                    p.button("保存并关闭", 281, 265, 86, 28, f.confirm);
                    p.button("取消", 489, 265, 86, 28, f.cancel);
                };
    }

    void properties(Train t) {
        var f = d.forms.window("列车属性", 511, 368);
        String type = t.passenger ? "旅客列车" : "货物列车";
        f.put("type", t.category.isEmpty() ? type : t.category);
        f.put("interval", t.timingClass.isEmpty() ? type : t.timingClass);
        f.put("rank", t.runningClass.isEmpty() ? type : t.runningClass);
        if (t.exclude) f.flags.add("exclude");
        if (t.start().locked) f.flags.add("start");
        f.confirm =
                () -> {
                    t.category = f.val("type");
                    t.runningClass = f.val("rank");
                    t.timingClass = f.val("interval");
                    t.exclude = f.flags.contains("exclude");
                    t.start().locked = f.flags.contains("start");
                    t.passenger = t.category.contains("旅客");
                    t.priority = t.runningClass.contains("旅客") ? 1 : 3;
                    f.done();
                };
        f.paint =
                () -> {
                    p.bevel(10, 27, 63, 21, false);
                    p.text("常用属性", 15, 31);
                    p.group("", 9, 47, 492, 285);
                    p.group("", 24, 66, 462, 250);
                    f.read(t.number, 114, 82, 93);
                    p.text("车次", 51, 87);
                    p.text("列车种类：", 49, 122);
                    f.combo(
                            "type",
                            114,
                            117,
                            199,
                            List.of(
                                    "旅客列车", "货物列车", "直通货物列车", "直达货物列车", "摘挂货物列车", "特快旅客列车",
                                    "快速旅客列车", "其他列车"));
                    p.text("区间点：", 49, 155);
                    p.text("运行等级", 67, 187);
                    var kinds = List.of("旅客列车", "货物列车");
                    f.combo("interval", 114, 149, 199, kinds);
                    f.combo("rank", 114, 181, 199, kinds);
                    f.check("exclude", "不参与自动调整", 52, 219, 165);
                    f.check("start", "起始站到点锁定", 53, 254, 150);
                    p.check("起始站发点锁定", 208, 256, 135, f.flags.contains("start"), false, null);
                    f.pair(346, 337, 75, 6);
                };
    }

    void stock() {
        var f = d.forms.window("车站现存车信息", 780, 540);
        var list = new ArrayList<>(d.book.stock);
        List<String> types =
                List.of(
                        "蓬车", "敞车", "平板车", "油罐车", "水泥车", "保温车", "毒品车", "集装箱车", "石渣车", "客车底", "凹型平板",
                        "其他车种");
        f.put(
                "st",
                d.chart.selected == null
                        ? d.names().get(d.firstStation())
                        : d.names().get(d.chart.point().row));
        f.put("track", "Ⅰ");
        f.put("kind", "空车");
        f.put("model", types.getFirst());
        f.put("count", "1");
        int[] selected = {-1};
        f.table(list, selected, 7,
                a -> List.of(a.station(), a.track(), a.kind(), a.model(), "" + a.count(), a.job(), a.direction()),
                r -> new Stock(r.get(0), r.get(1), r.get(2), r.get(3), Forms.integer(r.get(4), 1, 9999),
                        r.get(5), r.get(6)));
        Supplier<Stock> entry =
                () ->
                        new Stock(
                                f.val("st"),
                                f.val("track"),
                                f.val("kind"),
                                f.val("model"),
                                Forms.integer(f.val("count"), 1, 9999),
                                f.val("job"),
                                f.val("dir"));
        Runnable save =
                () -> {
                    d.book.stock = new ArrayList<>(list);
                    d.save();
                };
        f.confirm =
                () -> {
                    save.run();
                    f.close();
                };
        f.paint =
                () -> {
                    p.text("车站选择：", 36, 34);
                    f.combo(
                            "st",
                            115,
                            29,
                            95,
                            d.names(),
                            v -> {
                                selected[0] = -1;
                                f.put("st", v);
                            });
                    p.text("更新时间：", 252, 34);
                    f.read(
                            d.book.online()
                                    ? DispatchDesk.stamp(d.menu.network.time, "MM/dd HH:mm:ss")
                                    : "11/06 19:32:21",
                            343,
                            29,
                            130);
                    p.text("总数：", 601, 30);
                    var all = new ArrayList<String[]>();
                    var detail = new ArrayList<String[]>();
                    var chosen = new ArrayList<Integer>();
                    var local = list.stream().filter(a -> a.station().equals(f.val("st"))).toList();
                    for (var track : d.trackNames()) {
                        var rows = local.stream().filter(a -> a.track().equals(track)).toList();
                        String summary =
                                String.join(
                                        "  ",
                                        rows.stream()
                                                .map(a -> a.kind() + a.model() + " " + a.count())
                                                .toList());
                        all.add(
                                new String[] {
                                    track, summary, "" + rows.stream().mapToInt(Stock::count).sum()
                                });
                    }
                    int total = local.stream().mapToInt(Stock::count).sum();
                    f.read("" + total, 666, 24, 65);
                    f.grid(
                            15,
                            63,
                            552,
                            277,
                            "股道 现在存车信息 数目".split(" "),
                            new int[] {120, 380, 48},
                            all,
                            d.trackNames().indexOf(f.val("track")),
                            i -> {
                                f.put("track", d.trackNames().get(i));
                                selected[0] = -1;
                            });
                    p.text("重车", 645, 51);
                    p.text("空车", 708, 51);
                    for (int i = 0; i < types.size(); i++) {
                        String model = types.get(i);
                        int y = 71 + 24 * i;
                        p.text(model + "：", 574, y + 5);
                        for (int j = 0; j < 2; j++) {
                            String kind = j == 0 ? "重车" : "空车";
                            int count =
                                    local.stream()
                                            .filter(
                                                    a ->
                                                            a.model().equals(model)
                                                                    && a.kind().equals(kind))
                                            .mapToInt(Stock::count)
                                            .sum();
                            f.read(count == 0 ? "" : "" + count, 651 + j * 61, y, 51);
                        }
                    }
                    p.group(f.val("track") + "股现在站存车信息", 15, 362, 311, 130);
                    for (int i = 0; i < list.size(); i++) {
                        var a = list.get(i);
                        if (a.station().equals(f.val("st")) && a.track().equals(f.val("track"))) {
                            chosen.add(i);
                            detail.add(
                                    new String[] {
                                        a.model() + a.kind(), "" + a.count(), a.direction()
                                    });
                        }
                    }
                    f.grid(
                            33,
                            370,
                            284,
                            117,
                            "车辆类型 车辆(辆)数 去向".split(" "),
                            new int[] {90, 100, 71},
                            detail,
                            chosen.indexOf(selected[0]),
                            i -> {
                                selected[0] = chosen.get(i);
                                var a = list.get(selected[0]);
                                f.put("kind", a.kind());
                                f.put("model", a.model());
                                f.put("count", "" + a.count());
                                f.put("job", a.job());
                                f.put("dir", a.direction());
                            });
                    p.button(
                            "增加",
                            336,
                            363,
                            55,
                            22,
                            () -> {
                                list.add(entry.get());
                                selected[0] = list.size() - 1;
                            });
                    p.button(
                            "修改",
                            336,
                            401,
                            55,
                            22,
                            () -> {
                                if (selected[0] >= 0) list.set(selected[0], entry.get());
                            });
                    p.button(
                            "删除",
                            336,
                            435,
                            55,
                            22,
                            () -> {
                                if (selected[0] >= 0) list.remove(selected[0]);
                                selected[0] = -1;
                            });
                    p.button("保存", 336, 466, 55, 22, save);
                    p.group("编辑现车信息", 399, 362, 364, 130);
                    p.text("类别", 408, 394);
                    f.combo("kind", 439, 389, 62, List.of("重车", "空车"));
                    p.text("车种", 509, 394);
                    f.combo("model", 547, 389, 73, types);
                    p.text("辆数", 633, 394);
                    f.field("count", 668, 388, 73);
                    p.text("作业说明", 408, 443);
                    f.combo("job", 479, 439, 80, List.of("待装", "待卸", "待挂", "待修"));
                    p.text("说明/方向", 588, 443);
                    f.field("dir", 663, 438, 81);
                    p.button(
                            "编辑股道",
                            91,
                            508,
                            87,
                            20,
                            () ->
                                    d.menus.choose(
                                            f.x + 91,
                                            f.y + 271,
                                            112,
                                            d.trackNames(),
                                            v -> {
                                                f.put("track", v);
                                                selected[0] = -1;
                                            }));
                    p.button("确定", 246, 508, 95, 20, f.confirm);
                    p.button("退出", 414, 508, 95, 20, f.cancel);
                    p.button("打印", 588, 508, 88, 20, null);
                };
    }

    void report(Train train) {
        String prefix = "列车速报/" + train.number + "/";
        var f = d.forms.window("列车速报 - " + train.number, 625, 218);
        String[] keys = {
            "司机", "车长", "计长", "辆数", "总重", "牵引机车1", "牵引机车2", "附挂机车1", "附挂机车2", "附挂机车3", "附挂机车4",
            "栏目", "打印"
        };
        for (var k : keys)
            f.put(
                    k,
                    d.book.notes.getOrDefault(
                            prefix + k, k.equals("打印") ? "是" : k.equals("栏目") ? "列车编组" : ""));
        int[] x = {17, 137, 255, 376, 17, 137, 316, 17, 175, 342, 17},
                y = {80, 80, 80, 80, 116, 116, 116, 150, 150, 150, 184},
                input = {61, 177, 299, 419, 61, 227, 419, 105, 261, 419, 105};
        f.confirm =
                () -> {
                    for (var k : keys) d.book.notes.put(prefix + k, f.val(k));
                    f.done();
                };
        f.paint =
                () -> {
                    p.group("速报信息", 11, 30, 487, 183);
                    p.text("班别", 17, 48);
                    f.read(
                            d.book.date
                                    + "第"
                                    + (d.book.shift == 0 ? "一" : "二")
                                    + "班",
                            61,
                            44,
                            168);
                    p.text("上报车站", 347, 48);
                    f.read(d.rows().get(d.chart.point().row), 419, 40, 70);
                    for (int i = 0; i < x.length; i++) {
                        p.text(keys[i], x[i], y[i]);
                        f.field(keys[i], input[i], y[i] - 4, 70);
                    }
                    p.text("栏目", 221, 184);
                    f.combo("栏目", 261, 179, 70, List.of("列车编组", "未知栏目"));
                    p.text("打印", 375, 184);
                    f.combo("打印", 419, 179, 70, List.of("是", "否"));
                    p.button(
                            "删除",
                            515,
                            44,
                            97,
                            22,
                            () -> {
                                for (var k : keys) d.book.notes.remove(prefix + k);
                                f.done();
                            });
                    p.button(
                            d.book.notes.containsKey(prefix + "司机") ? "修改" : "增加",
                            517,
                            78,
                            95,
                            21,
                            f.confirm);
                    p.button("车次更改", 516, 106, 96, 21, () -> d.forms.change("改车次"));
                    p.button("返回", 517, 136, 95, 21, f.cancel);
                    p.button("更多 >>", 517, 166, 95, 21, this::consist);
                };
    }

    void consist() {
        var t = d.chart.selected;
        var f = d.forms.window("列车编组查询", 803, 505);
        f.put("number", t == null ? "" : t.number);
        f.paint =
                () -> {
                    p.group("报头信息", 31, 51, 741, 97);
                    p.text("车次", 81, 64);
                    f.combo(
                            "number",
                            155,
                            63,
                            105,
                            d.book.trains.stream().map(a -> a.number).distinct().toList());
                    var train =
                            d.book.trains.stream()
                                    .filter(v -> v.number.equals(f.val("number")))
                                    .findFirst()
                                    .orElse(null);
                    p.text("发报站", 381, 64);
                    f.read(train == null ? "" : d.rows().get(train.start().row), 500, 58, 105);
                    String prefix = "列车速报/" + f.val("number") + "/";
                    String info = "";
                    for (String k : List.of("司机", "车长", "计长", "辆数", "总重"))
                        if (d.book.notes.containsKey(prefix + k))
                            info += k + " " + d.book.notes.get(prefix + k) + "    ";
                    f.read(info, 50, 103, 705);
                    p.group("编组信息", 31, 160, 744, 267);
                    f.grid(
                            42,
                            185,
                            723,
                            232,
                            "序号 车种 车号 发站名称 到站名称 到局名称 品名 收货人 记事".split(" "),
                            new int[] {80, 80, 80, 80, 80, 80, 80, 80, 79},
                            List.of(),
                            -1,
                            null);
                    p.button("甩挂命令", 98, 448, 111, 28, this::shunt);
                    p.button(
                            "保存速报",
                            343,
                            448,
                            111,
                            28,
                            train == null
                                    ? null
                                    : () -> {
                                        d.chart.choose(train, 0);
                                        report(train);
                                    });
                    p.button("关闭", 588, 448, 111, 28, f.cancel);
                };
    }
}
