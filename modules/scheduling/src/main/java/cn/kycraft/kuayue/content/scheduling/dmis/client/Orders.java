package cn.kycraft.kuayue.content.scheduling.dmis.client;

import cn.kycraft.kuayue.content.scheduling.dmis.DeskConnection;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchOrders;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;
import cn.kycraft.kuayue.content.scheduling.dmis.DmisMenu.Receipt;

import java.util.*;
import java.util.function.*;

/**
 * Wireless receipts are read from the originating DMIS disk, independently of the editable plan.
 */
final class Orders {
    final Forms owner;
    final DispatchDesk d;
    final DeskPaint p;

    Orders(Forms o) {
        owner = o;
        d = o.d;
        p = d.p;
    }

    private static String stamp(long millis, String pattern) {
        return millis == 0
                ? "--"
                : java.time.format.DateTimeFormatter.ofPattern(pattern)
                        .withZone(cn.kycraft.kuayue.time.RailwayClock.ZONE)
                        .format(java.time.Instant.ofEpochMilli(millis));
    }

    void create(String op, Order old) {
        create(op, old, old == null ? UUID.randomUUID() : old.id());
    }

    void restore(net.minecraft.nbt.CompoundTag view) {
        UUID id;
        try { id = UUID.fromString(view.getString("dialog.subject")); }
        catch (IllegalArgumentException invalid) { return; }
        var order = d.menu.plan == null ? null :
                d.menu.plan.orders.stream().filter(o -> o.id().equals(id)).findFirst().orElse(null);
        String version = view.getString("dialog.revision");
        if (!(order == null ? "" : order.revision().toString()).equals(version)) return;
        create("调度命令", order, id);
    }

    private void create(String op, Order old, UUID id) {
        Order[] editing = {old}, submitted = {null};
        var labels = d.receivers();
        var targets = d.book.online() ? d.book.sites.stream().map(site -> site.id().toString()).toList() : labels;
        var relays = new ArrayList<String>();
        relays.add("自动选站");
        for (int i = 0; i < labels.size(); i++) relays.add((i + 1) + " " + labels.get(i));
        int num =
                old != null
                        ? old.number()
                        : d.book.orders.stream().mapToInt(Order::number).max().orElse(106) + 1;
        var f = owner.window("新建第 " + num + " 号调度命令", 982, 824);
        f.shared = "order";
        f.subject = id.toString();
        f.sourceRevision = old == null ? "" : old.revision().toString();
        f.put("no", "" + num);
        f.put("type", old == null ? "" : old.type());
        f.put("unit", "显示车站");
        f.put("name", old == null ? d.book.operator : old.dispatcher());
        f.put("mode", old != null && old.work() ? "施工命令" : "普通命令");
        f.put("body", old == null ? "" : old.text());
        f.put("wire", "调度命令");
        f.put("transfer", "");
        f.put("relay", "自动选站");
        f.put("send", "立即发送");
        if (old != null) {
            f.put("train", old.train());
            f.put("engine", old.engine());
            if (Boolean.parseBoolean(d.book.notes.get("命令/" + num + "/retain"))) f.flags.add("retain");
            f.flags.addAll(old.receivers());
        }
        if (!op.equals("调度命令") && d.chart.mark != null) {
            var m = d.chart.mark;
            String station = d.rows().get(m.row);
            f.put("type", op);
            f.put(
                    "body",
                    station
                            + "站 "
                            + d.book.moment(m.from)
                            + " 至 "
                            + d.book.moment(m.until())
                            + "  "
                            + m.text);
            f.flags.add(d.book.stationKey(station));
            f.put("mode", "施工命令");
        }
        Map<String, String> samples = new LinkedHashMap<>();
        samples.put("调度命令", "");
        samples.put("区间封锁", "自  时  分至  时  分，封锁  站至  站间  行线。");
        samples.put("区间慢行", "  站至  站间，自  公里  米至  公里  米，限速  公里/小时。");
        samples.put("站内股道封锁", "  站  道自  时  分起封锁。");
        samples.put("区间电网检修", "  站至  站间接触网检修。");
        samples.put("列车临时停运", "  次列车自  站起临时停运。");
        d.book.notes.forEach(
                (k, v) -> {
                    if (k.startsWith("模板/")) samples.put(k.substring(3), v);
                });
        Consumer<String> template =
                key -> {
                    f.put("type", key);
                    f.put("body", samples.get(key));
                    f.focus("body");
                };
        Runnable offline = () -> d.notice("该业务尚未接入");
        IntConsumer store =
                mode -> {
                    if (d.menu.pending != 0 || d.menu.plan == null) throw new IllegalArgumentException("请等待保存完成");
                    var actual = d.menu.plan.orders.stream().filter(o -> o.id().equals(id)).findFirst().orElse(null);
                    if (!Objects.equals(editing[0], actual)) {
                        if (actual == null) throw new IllegalArgumentException("原命令已删除，请保留正文并另行新建");
                        var review = owner.window("原命令已修改，请核对现稿", 660, 452);
                        review.cancel = () -> owner.dialog = f;
                        review.confirm = () -> {
                            editing[0] = actual;
                            f.sourceRevision = actual.revision().toString();
                            owner.dialog = f;
                            d.notice("已核对现稿，请确认草稿后再发送");
                        };
                        review.paint = () -> {
                            p.text("第 " + actual.number() + " 号　" + actual.type() + "　" + actual.train()
                                    + "　" + actual.engine() + "　" + actual.dispatcher(), 16, 39, BLACK, 625);
                            var units = actual.receivers().stream().map(d.book::stationLabel).toList();
                            review.textPage("受令单位 " + String.join("、", units) + "\n" + actual.text(),
                                    16, 64, 625, 18);
                            p.button("已核对，保留我的草稿", 91, 403, 210, 24, review.confirm);
                            p.button("返回", 369, 403, 113, 24, review.cancel);
                        };
                        return;
                    }
                    int number = Forms.integer(f.val("no"), 1, 999999);
                    if (f.val("body").isBlank()) throw new IllegalArgumentException("请填写命令内容");
                    if (f.val("body").length() > DeskConnection.ORDER_TEXT_LIMIT)
                        throw new IllegalArgumentException("调度命令正文限 " + DeskConnection.ORDER_TEXT_LIMIT + " 字");
                    var order =
                            new Order(
                                    number,
                                    f.val("type").isBlank() ? "调度命令" : f.val("type"),
                                    f.val("body"),
                                    targets.stream().filter(f.flags::contains).toList(),
                                    f.val("name"),
                                    f.val("train"),
                                    f.val("engine"),
                                    f.val("mode").equals("施工命令"),
                                    id);
                    if (mode < 0) {
                        if (!d.book.online()) {
                            offline.run();
                            return;
                        }
                        if (order.receivers().isEmpty())
                            throw new IllegalArgumentException("请选择受令车站");
                    } else if (mode > 0
                            && (!order.train().strip().matches("[a-zA-Z0-9]{1,10}")
                                    || !f.val("wire").equals("调度命令")))
                        throw new IllegalArgumentException("请选择调度命令并填写车次号");
                    var fields = new HashMap<String, String>();
                    for (String key : List.of("reader", "when", "proof", "transfer", "wire", "send"))
                        fields.put(key, f.val(key));
                    int relay = relays.indexOf(f.val("relay"));
                    if (relay < 0) throw new IllegalArgumentException("请重新选择转发站");
                    var edit = new DispatchOrders.Edit(editing[0] == null ? null : editing[0].revision(),
                            order, relay == 0 ? "" : targets.get(relay - 1), f.flags.contains("retain"), fields);
                    d.menu.order(d.player, edit, mode);
                    submitted[0] = order;
                };
        Runnable save = () -> store.accept(0);
        if (old != null)
            for (String key :
                    List.of("reader", "when", "proof", "relay", "transfer", "wire", "send")) {
                String v = d.book.notes.get("命令/" + num + "/" + key);
                if (v != null && key.equals("relay")) {
                    int at = targets.indexOf(v);
                    f.put(key, at >= 0 ? relays.get(at + 1) : v.isEmpty() ? relays.getFirst() : "原转发站已失效");
                } else if (v != null) f.put(key, v);
            }
        f.confirm = save;
        f.paint =
                () -> {
                    p.text("载入超级模板", 9, 25);
                    p.hit(
                            6,
                            23,
                            78,
                            19,
                            () ->
                                    d.menus.choose(
                                            f.x + 6,
                                            f.y + 43,
                                            230,
                                            new ArrayList<>(samples.keySet()),
                                            template));
                    p.text("存为超级模板", 95, 25);
                    p.hit(
                            94,
                            23,
                            82,
                            19,
                            () -> {
                                if (f.val("type").isBlank() || f.val("body").isBlank()) {
                                    d.notice("请填写类型和命令内容");
                                    return;
                                }
                                samples.put(f.val("type"), f.val("body"));
                                d.book.notes.put("模板/" + f.val("type"), f.val("body"));
                                d.save();
                                d.notice("已存为超级模板");
                            });
                    p.group("", 18, 49, 646, 133);
                    p.text("命令类型：", 27, 72);
                    f.combo("type", 106, 65, 536, new ArrayList<>(samples.keySet()), template);
                    p.text("命令号码：", 27, 100);
                    f.field("no", 124, 96, 88);
                    f.radio("mode", "普通命令", 227, 99, 95);
                    f.radio("mode", "施工命令", 344, 99, 94);
                    p.text("调度员姓名：", 27, 131);
                    f.field("name", 124, 126, 88);
                    p.text("发令单位：", 227, 131);
                    if (submitted[0] != null && d.menu.pending == 0) {
                        if (d.menu.plan != null && d.menu.plan.orders.contains(submitted[0])) {
                            editing[0] = submitted[0];
                            f.sourceRevision = submitted[0].revision().toString();
                        }
                        submitted[0] = null;
                    }
                    var saved = editing[0];
                    var receipt =
                            saved != null
                                            && saved.train().equals(cn.kycraft.kuayue.train.TrainNumber.normalize(f.val("train")))
                                            && saved.engine().equals(f.val("engine"))
                                            && saved.text().equals(f.val("body"))
                                            && saved.receivers().equals(targets.stream().filter(f.flags::contains).toList())
                                            && Integer.toString(saved.number()).equals(f.val("no"))
                                            && saved.type()
                                                    .equals(
                                                            f.val("type").isBlank()
                                                                    ? "调度命令"
                                                                    : f.val("type"))
                                            && saved.dispatcher().equals(f.val("name"))
                                            && saved.work() == f.val("mode").equals("施工命令")
                                            && f.val("wire").equals("调度命令")
                                    ? d.menu.receipts.get(saved.revision())
                                    : null;
                    f.read(receipt == null ? "本站 DMIS" : "G" + receipt.station(), 301, 126, 122);
                    p.text("发令日期：", 445, 100);
                    f.read(
                            receipt == null ? "发送时记录" : stamp(receipt.received(), "yyyy/MM/dd"),
                            521,
                            95,
                            122);
                    p.text("发令时间：", 445, 131);
                    f.read(
                            receipt == null ? "--" : stamp(receipt.received(), "HH:mm:ss"),
                            521,
                            126,
                            122);
                    p.text("阅读人姓名：", 27, 158);
                    f.field("reader", 124, 154, 88);
                    p.text("阅读时刻：", 227, 158);
                    f.field("when", 301, 154, 122);
                    p.text("复诵人姓名：", 436, 158);
                    f.field("proof", 521, 154, 122);
                    p.text("命令内容：", 28, 193);
                    f.area("body", 26, 220, 647, 247);
                    f.radio("unit", "显示调度台", 33, 478, 109);
                    f.radio("unit", "显示车站", 158, 478, 104);
                    p.button("申请授权", 294, 473, 91, 24, offline);
                    p.well(26, 501, 647, 218, WHITE);
                    String[] headers = {"序号", "受令单位", "抄知处所", "接…", "签收人", "签收时间"};
                    int[] cells = {71, 116, 132, 54, 77, 177};
                    int xx = 28;
                    for (int j = 0; j < headers.length; j++) {
                        p.bevel(xx, 503, cells[j], 18, false);
                        p.center(headers[j], xx, 503, cells[j], 18, BLUE);
                        xx += cells[j];
                    }
                    if (f.val("unit").equals("显示车站")) {
                        f.maxScroll = Math.max(0, d.receivers().size() - 10);
                        f.scroll = Math.clamp(f.scroll, 0, f.maxScroll);
                        for (int i = f.scroll;
                                i < Math.min(f.scroll + 10, d.receivers().size());
                                i++) {
                            int y = 524 + 19 * (i - f.scroll);
                            String name = labels.get(i), target = targets.get(i);
                            p.text("" + (i + 1), 57, y);
                            p.check(
                                    "",
                                    105,
                                    y,
                                    15,
                                    f.flags.contains(target),
                                    false,
                                    () -> f.toggle(target));
                            p.text(name, 126, y, BLUE);
                            p.hit(98, y - 2, 113, 18, () -> f.toggle(target));
                        }
                        p.bevel(655, 502, 16, 214, false);
                        p.button("", 655, 502, 16, 16, () -> owner.wheel(-1));
                        p.arrow(663, 509, 0, BLACK);
                        p.button("", 655, 700, 16, 16, () -> owner.wheel(1));
                        p.arrow(663, 707, 1, BLACK);
                        int track = 182;
                        int total = Math.max(10, d.receivers().size());
                        int thumb =
                                f.maxScroll == 0 ? track : Math.clamp(track * 10 / total, 16, track);
                        int thumbY =
                                f.maxScroll == 0
                                        ? 518
                                        : 518 + (track - thumb) * f.scroll / f.maxScroll;
                        p.bevel(655, thumbY, 16, thumb, false);
                    }
                    f.check("retain", "长期保留命令", 40, 725, 150);
                    String[] actions = {"发往调度台", "发往车站", "保存", "打印", "关闭"};
                    for (int i = 0; i < 5; i++)
                        p.button(
                                actions[i],
                                32 + i * 126,
                                753,
                                92,
                                26,
                                switch (i) {
                                    case 1 -> d.book.online() ? () -> store.accept(-1) : offline;
                                    case 2 -> save;
                                    case 3 -> null;
                                    case 4 -> f.cancel;
                                    default -> offline;
                                });
                    p.group("常用词汇", 682, 51, 280, 442);
                    f.field("word", 695, 68, 258);
                    p.button(
                            "增加",
                            697,
                            96,
                            70,
                            28,
                            () -> {
                                if (!f.val("word").isBlank()) {
                                    d.book.words.add(f.val("word"));
                                    d.save();
                                }
                            });
                    p.button(
                            "编辑",
                            790,
                            96,
                            71,
                            28,
                            () -> {
                                if (!f.val("word").isBlank() && !f.val("which").isBlank()) {
                                    d.book.words.set(
                                            Integer.parseInt(f.val("which")), f.val("word"));
                                    d.save();
                                }
                            });
                    p.button(
                            "删除",
                            882,
                            96,
                            70,
                            28,
                            () -> {
                                if (!f.val("which").isBlank()) {
                                    d.book.words.remove(Integer.parseInt(f.val("which")));
                                    f.put("which", "");
                                    d.save();
                                }
                            });
                    p.well(689, 132, 268, 356, WHITE);
                    for (int i = 0; i < Math.min(23, d.book.words.size()); i++) {
                        int j = i;
                        String s = d.book.words.get(i);
                        int y = 135 + i * 15;
                        p.text(s, 692, y, BLACK, 255);
                        p.hit(
                                692,
                                y,
                                255,
                                15,
                                () -> {
                                    f.put("word", s);
                                    f.put("which", "" + j);
                                    if (d.twice) {
                                        if (!f.focus.equals("body")) {
                                            f.focus = "body";
                                            f.caret = f.anchor = f.val("body").length();
                                        }
                                        f.edit(s);
                                    }
                                });
                    }
                    p.group("无线调度命令", 689, 506, 278, 302);
                    p.text("命令种类：", 703, 525);
                    f.combo("wire", 793, 521, 156, List.of("调度命令", "行车凭证", "行车预告"));
                    p.text("车次号：", 703, 554);
                    f.field("train", 762, 550, 58);
                    p.text("机车号：", 831, 554);
                    f.field("engine", 892, 550, 58);
                    p.text(d.book.online() ? "转发站" : "接入终端", 703, 586);
                    if (d.book.online()) f.combo("relay", 781, 581, 168, relays);
                    else f.read(d.menu.terminal, 781, 581, 168);
                    p.text("GSM-R 车次功能号寻址", 703, 615);
                    p.well(700, 640, 250, 103, WHITE);
                    int col = 701;
                    for (String name : List.of("车次", "机车", "收令端", "接收", "签收")) {
                        p.bevel(col, 641, 49, 19, false);
                        p.center(name, col, 641, 49, 19, BLUE);
                        col += 49;
                    }
                    if (!f.val("train").isBlank()) {
                        String[] line = {
                            f.val("train"),
                            f.val("engine"),
                            receipt == null ? "--" : receipt.radio(),
                            receipt == null ? "否" : "是",
                            receipt != null && receipt.signed() != 0 ? "是" : "否"
                        };
                        for (int i = 0; i < 5; i++) p.text(line[i], 704 + i * 49, 665, BLACK, 46);
                    }
                    if (receipt != null) {
                        p.text(
                                "接收 " + stamp(receipt.received(), "MM/dd HH:mm:ss"),
                                706,
                                690,
                                BLUE,
                                238);
                        p.text(
                                receipt.signed() == 0
                                        ? "待司机签收"
                                        : "签收 "
                                                + receipt.signer()
                                                + " "
                                                + stamp(receipt.signed(), "MM/dd HH:mm:ss"),
                                706,
                                716,
                                BLUE,
                                238);
                    }
                    p.button(
                            "保存并无线发送",
                            726,
                            756,
                            199,
                            31,
                            () -> store.accept(1));
                };
    }

    void manage(boolean requestHistory) {
        var f = owner.window("查询调度命令历史记录", 1056, 829);
        f.shared = "orderHistory";
        f.tab = 2;
        IntConsumer load = n -> {
            f.selectedRow = 0;
            f.scroll = 0;
            d.menu.history(f.tab, n, f.val("key"), f.val("from"), f.val("to"));
        };
        if (requestHistory) load.accept(0);
        f.openChild = index -> {
            if (index != 0) return;
            var c = owner.window("查询显示时间范围", 427, 220);
            c.put(
                    "from",
                    f.val("from").isBlank()
                            ? stamp(d.menu.clock, "yyyy/MM/dd")
                            : f.val("from"));
            c.put(
                    "to",
                    f.val("to").isBlank()
                            ? stamp(d.menu.clock, "yyyy/MM/dd")
                            : f.val("to"));
            c.put("key", f.val("key"));
            c.cancel = () -> owner.dialog = f;
            c.confirm =
                    () -> {
                        f.put("key", c.val("key"));
                        f.put("from", c.val("from"));
                        f.put("to", c.val("to"));
                        load.accept(0);
                        c.cancel.run();
                    };
            c.paint =
                    () -> {
                        p.group("请选择所要查询的时间范围：", 21, 49, 382, 110);
                        p.text("从", 29, 93);
                        c.field("from", 53, 87, 118);
                        p.text("至", 207, 93);
                        c.field("to", 234, 87, 118);
                        p.text("关键字", 56, 133);
                        c.field("key", 130, 127, 183);
                        c.pair(103, 171, 89, 40);
                    };
        };
        f.paint =
                () -> {
                    int x = 26;
                    for (int i = 0; i < 6; i++) {
                        int j = i;
                        String title =
                                List.of("收令箱", "发令箱", "储令箱", "持久命令箱", "车站PC储令箱", "待发箱").get(i);
                        int width = i == 5 ? 80 : 113;
                        p.button(
                                title,
                                x,
                                39,
                                width,
                                34,
                                () -> {
                                    f.tab = j;
                                    load.accept(0);
                                });
                        if (f.tab == j) p.box(x + 3, 42, width - 6, 28, GRAY);
                        x += width;
                    }
                    p.button("新建命令", 758, 39, 112, 34, () -> create("调度命令", null));
                    p.button(
                            "选择显示时间范围",
                            881,
                            39,
                            139,
                            34,
                            () -> f.child(0));
                    var rows = new ArrayList<String[]>();
                    var view = new ArrayList<Order>();
                    var notifications = new IdentityHashMap<Order, Receipt>();
                    if (f.tab == 1 && d.menu.orders.page() == 0) {
                        d.menu.receipts.values().stream()
                                .filter(r -> !r.advice().isBlank())
                                .sorted(Comparator.comparingLong(Receipt::received).reversed())
                                .forEach(
                                        r -> {
                                            String date = stamp(r.received(), "yyyy/MM/dd");
                                            if (!(r.train() + r.advice() + "进路预告 G" + r.station())
                                                            .contains(f.val("key"))
                                                    || !f.val("from").isEmpty()
                                                            && (date.compareTo(f.val("from")) < 0
                                                                    || date.compareTo(f.val("to"))
                                                                            > 0)) return;
                                            var message =
                                                    new Order(
                                                            0,
                                                            "进路预告",
                                                            r.advice(),
                                                            List.of(),
                                                            "DMIS",
                                                            r.train(),
                                                            "",
                                                            false);
                                            notifications.put(message, r);
                                            view.add(message);
                                            rows.add(
                                                    new String[] {
                                                        "—",
                                                        "进路预告",
                                                        date,
                                                        stamp(r.received(), "HH:mm:ss"),
                                                        "G" + r.station(),
                                                        "DMIS",
                                                        r.train(),
                                                        r.signed() == 0 ? "已接收" : "已签收"
                                                    });
                                        });
                    }
                    var history = d.menu.orders;
                    var records = new HashMap<UUID, DispatchOrders.Entry>();
                    if (f.tab == history.box()) {
                        if (f.tab == 5) {
                            for (var o : d.menu.plan.orders) {
                                if (history.sent().contains(o.revision())
                                        || !(o.type() + o.number() + o.text() + o.train()).contains(f.val("key"))) continue;
                                view.add(o);
                                rows.add(new String[]{"" + o.number(), o.type(), "", "", "", o.dispatcher(),
                                        o.train() + " " + String.join(" ", o.receivers().stream()
                                                .map(d.book::stationLabel).toList()),
                                        history.changed().contains(o.id()) ? "已修改，未发送" : "未发送"});
                            }
                        } else {
                            for (var entry : history.rows()) {
                                var o = entry.order();
                                records.put(o.revision(), entry);
                                view.add(o);
                                rows.add(new String[]{"" + o.number(), o.type(), stamp(entry.sent(), "yyyy/MM/dd"),
                                        stamp(entry.sent(), "HH:mm:ss"), entry.driver() == null ? d.book.section
                                                : "G" + entry.driver().station(), o.dispatcher(),
                                        o.train() + " " + String.join(" ", entry.names().values()),
                                        entry.complete() ? "已签收" : "待签收"});
                            }
                            if (history.pages() > 1) {
                                p.button("上页", 558, 795, 70, 24, () -> load.accept(Math.max(0, history.page() - 1)));
                                p.text((history.page() + 1) + "/" + history.pages(), 651, 800);
                                p.button("下页", 732, 795, 70, 24, () -> load.accept(Math.min(history.pages() - 1, history.page() + 1)));
                            }
                        }
                    }
                    f.grid(
                            30,
                            80,
                            994,
                            345,
                            "命令号 命令类型 发令日期 发令时间 发令单位 发令人 收令处所 是否已发送".split(" "),
                            new int[] {70, 200, 120, 80, 90, 80, 200, 111},
                            rows,
                            f.selectedRow,
                            i -> {
                                f.selectedRow = i;
                                if (d.twice && !notifications.containsKey(view.get(i))) {
                                    var item = view.get(i);
                                    if (f.tab == 5 || d.menu.plan.orders.contains(item)) create("调度命令", item);
                                    else d.notice("已发历史只读，当前稿请到待发箱查阅");
                                }
                            });
                    String text = "";
                    var stations = new ArrayList<String[]>();
                    if (f.selectedRow < view.size()) {
                        var o = view.get(f.selectedRow);
                        text = o.text();
                        var record = records.get(o.revision());
                        var ack =
                                notifications.containsKey(o)
                                        ? notifications.get(o)
                                        : record == null ? null : record.driver();
                        if (ack != null)
                            stations.add(
                                    new String[] {
                                        "1",
                                        o.train(),
                                        ack.station(),
                                        ack.radio(),
                                        "是",
                                        ack.signer(),
                                        stamp(ack.signed(), "MM/dd HH:mm:ss")
                                    });
                        for (String station : record == null ? o.receivers() : record.names().keySet()) {
                            var status = record == null ? null : record.sites().get(station);
                            stations.add(
                                    new String[] {
                                        "" + (stations.size() + 1),
                                        record == null ? d.book.stationLabel(station) : record.names().get(station),
                                        "",
                                        "",
                                        status != null && status.received() != 0 ? "是" : "否",
                                        status == null ? "" : status.signer(),
                                        status == null
                                                ? ""
                                                : stamp(status.signed(), "MM/dd HH:mm:ss")
                                    });
                        }
                    }
                    f.textPage(text, 32, 432, 515, 20);

                    f.grid(
                            556,
                            434,
                            472,
                            354,
                            "序号 受令单位 转发端 收令端 接收 签收人 签收时间".split(" "),
                            new int[] {35, 71, 63, 68, 37, 55, 122},
                            stations,
                            -1,
                            null);
                };
    }

    void records(String op) {
        if (op.equals("常用词汇维护")) {
            words();
            return;
        }
        String base =
                op.contains("模板")
                        ? "模板"
                        : op.contains("甩挂") ? "甩挂作业" : op.contains("编组") ? "列车编组" : op;
        String prefix = base + "/";
        var f = owner.window(op, 676, 374);
        String key = d.chart.selected == null ? "" : d.chart.selected.number;
        if (base.equals("甩挂作业") && !key.isEmpty()) key += "/" + d.rows().get(d.chart.point().row);
        f.put("title", key);
        f.put("body", d.book.notes.getOrDefault(prefix + key, ""));
        f.confirm =
                () -> {
                    if (!f.val("title").isBlank())
                        d.book.notes.put(prefix + f.val("title"), f.val("body"));
                    f.done();
                };
        f.paint =
                () -> {
                    p.group(op, 16, 29, 447, 258);
                    var names =
                            d.book.notes.keySet().stream()
                                    .filter(s -> s.startsWith(prefix))
                                    .map(s -> s.substring(prefix.length()))
                                    .toList();
                    var rows = new ArrayList<String[]>();
                    for (String n : names) rows.add(new String[] {"" + (rows.size() + 1), n});
                    f.grid(
                            28,
                            47,
                            151,
                            225,
                            new String[] {"序号", "标题"},
                            new int[] {43, 87},
                            rows,
                            names.indexOf(f.val("title")),
                            i -> {
                                f.put("title", names.get(i));
                                f.put("body", d.book.notes.get(prefix + names.get(i)));
                            });
                    p.text("标题", 186, 54);
                    f.field("title", 224, 47, 229);
                    p.text("内容", 186, 92);
                    f.area("body", 224, 86, 229, 188);
                    p.group("常用词汇", 480, 30, 183, 329);
                    p.well(497, 51, 157, 279, WHITE);
                    for (int i = 0; i < Math.min(15, d.book.words.size()); i++) {
                        String word = d.book.words.get(i);
                        int y = 56 + i * 18;
                        p.text(word, 503, y);
                        p.hit(
                                503,
                                y,
                                144,
                                18,
                                () -> {
                                    f.focus = "body";
                                    f.caret = f.anchor = f.val("body").length();
                                    f.edit(word);
                                });
                    }
                    p.group("操作", 16, 306, 447, 51);
                    p.button(
                            "增加",
                            36,
                            324,
                            72,
                            23,
                            () -> {
                                f.put("title", "");
                                f.put("body", "");
                                f.focus("title");
                            });
                    p.button("保存", 121, 324, 72, 23, f.confirm);
                    p.button(
                            "删除",
                            200,
                            324,
                            72,
                            23,
                            () -> {
                                d.book.notes.remove(prefix + f.val("title"));
                                f.put("title", "");
                                f.put("body", "");
                                d.save();
                            });
                    if (d.book.online() && op.equals("记事栏"))
                        p.button(
                                "下达",
                                286,
                                324,
                                72,
                                23,
                                () ->
                                        d.menus.choose(
                                                p.mx,
                                                p.my,
                                                156,
                                                d.receivers(),
                                                station ->
                                                        d.menu.command(
                                                                "memo",
                                                                d.book.stationKey(station),
                                                                f.val("title"), f.val("body"))));
                    p.button("关闭", 375, 324, 72, 23, f.cancel);
                };
    }

    private void words() {
        var f = owner.window("常用词汇维护", 376, 290);
        var list = new ArrayList<>(d.book.words);
        int[] selected = {-1};
        f.table(list, selected, 1, List::of, List::getFirst);
        f.focus("new");
        f.confirm =
                () -> {
                    d.book.words = list;
                    f.done();
                };
        f.paint =
                () -> {
                    f.field("new", 17, 35, 232);
                    var data = new ArrayList<String[]>();
                    for (String s : list) data.add(new String[] {s});
                    f.grid(
                            17,
                            66,
                            232,
                            172,
                            new String[] {"常用词汇"},
                            new int[] {210},
                            data,
                            selected[0],
                            i -> {
                                selected[0] = i;
                                f.put("new", list.get(i));
                            });
                    for (int i = 0; i < 5; i++) {
                        int k = i;
                        p.button(
                                List.of("增加", "修改", "删除", "上移", "下移").get(i),
                                269,
                                36 + 38 * i,
                                83,
                                26,
                                () -> {
                                    int j = selected[0];
                                    String s = f.val("new");
                                    if (k == 0 && !s.isBlank()) {
                                        list.add(s);
                                        selected[0] = list.size() - 1;
                                    } else if (j >= 0)
                                        switch (k) {
                                            case 1 -> {
                                                if (!s.isBlank()) list.set(j, s);
                                            }
                                            case 2 -> {
                                                list.remove(j);
                                                selected[0] = -1;
                                            }
                                            case 3, 4 -> {
                                                int n =
                                                        Math.clamp(
                                                                j + (k == 3 ? -1 : 1),
                                                                0,
                                                                list.size() - 1);
                                                Collections.swap(list, j, n);
                                                selected[0] = n;
                                            }
                                        }
                                });
                    }
                    f.pair(95, 252, 72, 39);
                };
    }
}
