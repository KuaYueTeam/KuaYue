package cn.kycraft.kuayue.content.scheduling.dmis.client;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import static org.lwjgl.glfw.GLFW.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.content.scheduling.dmis.DeskConnection.Centre;
import cn.kycraft.kuayue.content.scheduling.dmis.DeskRoutes;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import java.util.*;
import java.util.function.*;

final class Forms {
    final DispatchDesk d;
    final DeskPaint p;
    final Graph g;
    DeskDialog dialog;
    final PlanWindows plans;
    final Orders orders;

    Forms(DispatchDesk d) {
        this.d = d;
        g = d.chart;
        p = d.p;
        plans = new PlanWindows(this);
        orders = new Orders(this);
    }

    boolean open() {
        return dialog != null;
    }

    void wheel(int n) {
        dialog.wheel(n);
    }

    void click() {
        p.click(p.mx, p.my);
    }

    void cancel() {
        dialog.cancel.run();
    }

    void character(char c) {
        if (!Character.isISOControl(c)) dialog.edit("" + c);
    }

    void key(int code, int mods) {
        dialog.key(code, mods);
    }

    DeskDialog window(String title, int w, int h) {
        return dialog = new DeskDialog(d, title, w, h);
    }

    // Only reconstruct passive editors. A restore must never press buttons, save or dispatch.
    private static final Set<String> SHARED_EDITORS = Set.of(
            "查找列车", "查询列车", "参数设置", "人工报点", "开始画线", "结束画线", "计划线", "图定计划", "生成图定计划",
            "间隔参数", "车站间隔时分", "区间运行时分", "车站运行时分", "列车优先级", "删除多条计划", "发邻台", "收计划",
            "区间运行分析", "交接车数统计", "查询车务终端状态", "调阅历史图", "打印", "列车编组", "列车编组单",
            "调度命令模板管理", "超级模板管理", "行车事故概况表", "记事栏", "常用词汇维护", "现存车",
            "甩挂车", "甩挂作业", "甩挂车管理", "甩挂作业管理", "长期增开列车", "长期停运列车", "车次场次管理", "径路管理");

    private static final Set<String> TRAIN_EDITORS = Set.of("改股道", "改车次", "改戴帽车次", "变换折返车次",
            "输入戴帽列车", "运输信息", "分界口/区段站晚点时分", "列车属性", "修改计划参数", "列车详细数据", "列车速报",
            "合并车次", "救援列车", "变换列车径路", "牵引/附挂机车", "另存为长期增开列车");

    private String trainSubject() {
        return g.selected == null ? "" : g.selected.runKey + "/" + g.point().key;
    }

    void presentation(net.minecraft.nbt.CompoundTag v, boolean restore) {
        DeskDialog main = dialog != null && dialog.parent != null ? dialog.parent : dialog;
        if (!restore) {
            v.putString("dialog", main == null ? "" : main.shared);
            if (main != null && !main.shared.isEmpty()) main.saveStack(v, dialog);
            return;
        }
        if (main != null && main.shared.isEmpty()) return;
        dialog = main;
        String next = v.getString("dialog");
        if (next.isEmpty()) {
            if (dialog != null) dialog.close();
            return;
        }
        if (dialog == null || !dialog.matches(v)) {
            d.menus.close();
            dialog = null;
            if (d.stationDesk != null) d.stationDesk.restoreDialog(v);
            else if (next.equals("order")) orders.restore(v);
            else if (next.equals("orderHistory")) orders.manage(false);
            else if (next.equals("issue")) plans.send(false);
            else if (next.equals("mark") && g.mark != null) mark(g.mark);
            else if (next.equals("历史图预览")) {
                plans.preview(true);
                dialog.shared = next;
            } else if (SHARED_EDITORS.contains(next)) {
                if (next.equals("结束画线") && g.draft == null) return;
                if (!d.book.online()) return;
                show(next);
            } else if (TRAIN_EDITORS.contains(next) && g.selected != null
                    && trainSubject().equals(v.getString("dialog.subject"))) show(next);
        }
        if (dialog != null && dialog.matches(v)) dialog.restoreStack(v);
    }

    void show(String op) {
        switch (op) {
            case "甩挂车", "甩挂作业", "甩挂车管理", "甩挂作业管理" -> new TrainWindows(d).shunt();
            case "牵引/附挂机车" -> new TrainWindows(d).engines(g.require());
            case "现存车" -> new TrainWindows(d).stock();
            case "列车速报" -> new TrainWindows(d).report(g.require());
            case "列车编组", "列车编组单" -> new TrainWindows(d).consist();
            case "车次场次管理", "径路管理" -> new RouteWindow(d, false);
            case "变换列车径路" -> RouteWindow.reroute(d);
            case "计划线" -> generate();
            case "开始画线" -> manual();
            case "结束画线" -> finish();
            case "改股道", "改车次", "改戴帽车次", "变换折返车次", "输入戴帽列车", "运输信息", "分界口/区段站晚点时分", "列车属性" ->
                    change(op);
            case "修改计划参数" -> parameters();
            case "查找列车", "查询列车" -> find(op);
            case "删除列车" -> message("DMIS", "是否删除" + g.require().number + "次列车？", g::remove);
            case "退出" -> exit();
            case "接班登录" -> shift();
            case "参数设置" -> settings();
            case "调度命令", "下发站内股道封锁命令", "下发站内股道开通命令" -> orders.create(op, null);
            case "管理调度命令", "调度命令管理" -> orders.manage(true);
            case "调度命令模板管理", "超级模板管理", "常用词汇维护", "行车事故概况表", "记事栏" -> orders.records(op);
            case "关于 DMIS" -> message("DMIS 行调台", BRAND + " DMIS 运行图     " + d.book.section, null);
            default -> plans.show(op);
        }
        if (dialog != null && SHARED_EDITORS.contains(op)) dialog.shared = op;
        if (dialog != null && TRAIN_EDITORS.contains(op)) {
            dialog.shared = op;
            dialog.subject = trainSubject();
        }
    }

    void message(String title, String msg, Runnable yes) {
        var f = window(title, Math.clamp(p.width(msg) + 77, 250, 580), 132);
        f.confirm =
                () -> {
                    f.close();
                    if (yes != null) yes.run();
                };
        f.paint =
                () -> {
                    p.circle(30, 56, 13, WHITE);
                    p.center("i", 18, 42, 24, 28, NAVY);
                    p.text(msg, 53, 49, BLACK, f.w - 62);
                    if (yes != null) f.pair(f.w / 2 - 82, 92, 73, 16);
                    else p.button("确定", f.w / 2 - 38, 92, 75, 23, f.confirm);
                };
    }

    void exit() {
        var f = window("退出系统", 380, 200);
        f.confirm =
                () -> {
                    if (d.menu.pending > 0) {
                        d.notice("正在保存阶段计划");
                        return;
                    }
                    f.close();
                    d.player.closeContainer();
                };
        f.paint =
                () -> {
                    p.icon(36, 47, 70);
                    p.type("确认要退出", 161, 54, RED, 160, 2.25f);
                    p.type("DMIS调监系统吗？", 133, 84, RED, 227, 2.25f);
                    p.button("    确认", 43, 140, 89, 40, f.confirm);
                    p.button("    取消", 182, 140, 89, 40, f.cancel);
                    for (int a : new int[] {63, 202}) {
                        p.circle(a, 159, 16, BLACK);
                        p.circle(a, 159, 15, YELLOW);
                        p.fill(a - 5, 151, 3, 6, BLACK);
                        p.fill(a + 3, 151, 3, 6, BLACK);
                        p.fill(a - 7, 166, 14, 1, BLACK);
                        if (a == 63) {
                            p.fill(a - 8, 167, 1, 3, BLACK);
                            p.fill(a + 7, 167, 1, 3, BLACK);
                        }
                    }
                    p.check("关机", 301, 152, 59, false, false, null);
                };
    }

    private boolean chooseCentre() {
        var v = d.menu.network;
        return v != null
                && (v.selecting
                        || v.centres.size() > 1
                        || v.centres.size() == 1 && !v.centres.getFirst().id().equals(v.selected));
    }

    private void initCentre(DeskDialog f) {
        var v = d.menu.network;
        f.put("centreId", v.selected == null ? "" : v.selected.toString());
    }

    private void centreCombo(DeskDialog f, int x, int y, int w) {
        var options = d.menu.network.centres;
        String selected = f.val("centreId");
        String fallback =
                !d.menu.network.selecting
                                && Objects.equals(
                                        selected, Objects.toString(d.menu.network.selected, ""))
                        ? d.menu.network.machine + " (离线)"
                        : options.isEmpty() ? "未接入机柜" : "请选择调度中心";
        f.put(
                "centre",
                options.stream()
                        .filter(c -> c.id().toString().equals(selected))
                        .map(c -> compactLabel(c, w - 27))
                        .findFirst()
                        .orElse(fallback));
        f.combo(
                "centre",
                x,
                y,
                w,
                options.stream().map(Centre::label).toList(),
                label -> {
                    for (var c : options)
                        if (c.label().equals(label)) f.put("centreId", c.id().toString());
                });
    }

    private String compactLabel(Centre centre, int width) {
        if (p.width(centre.label()) <= width) return centre.label();
        String target = centre.position() + " " + centre.state();
        return p.width(target) <= width ? target : centre.position();
    }

    private boolean connect(DeskDialog f, String shift) {
        var v = d.menu.network;
        String id = f.val("centreId");
        if (!v.selecting && id.equals(Objects.toString(v.selected, ""))) return false;
        if (v.centres.stream().noneMatch(c -> c.id().toString().equals(id)))
            throw new IllegalArgumentException("请从已接线的机柜中选择调度中心");
        d.menu.command("connect", id, shift, f.flags.contains("shadow") ? f.val("shadow") : "");
        return true;
    }

    void serviceLogin() {
        boolean publish = d.menu.network.mode.equals("TIMETABLE");
        var f = window(publish ? "编图员登录" : "系统维护登录", 350, 170);
        initCentre(f);
        f.confirm =
                () -> {
                    if (!connect(f, "0")) f.close();
                };
        f.paint =
                () -> {
                    p.text("用户代号：", 22, 48);
                    f.read(d.player.getScoreboardName(), 106, 43, 218);
                    p.text("调度中心：", 22, 84);
                    centreCombo(f, 106, 79, 218);
                    f.pair(68, 124, 80, 51);
                };
    }

    void stationLogin() {
        boolean choose = chooseCentre();
        var f = window("用户登录", 312, choose ? 265 : 232);
        if (choose) initCentre(f);
        var who = d.player.getScoreboardName();
        f.put("code", who);
        f.confirm =
                () -> {
                    if (choose && connect(f, "0")) return;
                    d.menu.command("login");
                    f.close();
                };
        f.paint =
                () -> {
                    p.edge(31, 40, 252, 25, GRAY, WHITE);
                    int hour = Integer.parseInt(DispatchDesk.stamp(d.menu.network.time, "HH"));
                    p.center(
                            DispatchDesk.stamp(d.menu.network.time, "yyyy年MM月dd日")
                                    + (hour >= 6 && hour < 18 ? " 白班" : " 夜班"),
                            31,
                            40,
                            252,
                            25,
                            BLACK);
                    p.text("值班员代号：", 36, 84);
                    f.combo("code", 149, 79, 122, List.of(who));
                    p.text("值班员姓名：", 36, 114);
                    f.read(who, 149, 109, 122);
                    p.text("密码：", 36, 144);
                    f.read("", 149, 139, 122);
                    if (choose) {
                        p.text("调度中心：", 36, 174);
                        centreCombo(f, 105, 169, 190);
                    }
                    p.button("确认", 51, f.h - 53, 84, 28, f.confirm);
                    p.button("取消", 181, f.h - 53, 84, 28, f.cancel);
                };
    }

    void shift() {
        boolean choose = chooseCentre();
        var f = window("交接班窗口", 362, 301);
        if (choose) initCentre(f);
        f.put("operator", d.menu.network != null ? d.player.getScoreboardName() : d.book.operator);
        f.put("shift", "" + d.book.shift);
        f.put("shadow", d.book.shadow);
        if (!d.book.shadow.isEmpty()) f.flags.add("shadow");
        f.confirm =
                () -> {
                    if (f.val("operator").isBlank()) throw new IllegalArgumentException("请输入姓名");
                    String shift = f.val("shift");
                    String shadow = f.flags.contains("shadow") ? f.val("shadow").strip() : "";
                    if (f.flags.contains("shadow") && shadow.isEmpty()) throw new IllegalArgumentException("请输入跟班姓名");
                    if (choose && connect(f, shift)) return;
                    if (d.menu.network != null) {
                        d.menu.command("login", shift, shadow);
                        f.close();
                        return;
                    }
                    d.book.operator = f.val("operator");
                    d.book.shift = Integer.parseInt(shift);
                    d.book.shadow = shadow;
                    f.done();
                };
        f.paint =
                () -> {
                    p.center("欢迎使用" + BRAND + "信号有限公司DMIS", 0, 25, 362, 17, BLACK);
                    if (choose) {
                        p.text("调度中心：", 34, 55);
                        centreCombo(f, 125, 50, 214);
                    } else
                        p.text(
                                "调度台名称：    " + d.book.section,
                                34,
                                55,
                                BLACK,
                                309);
                    p.text("代码：", 34, 90);
                    f.read(d.player.getScoreboardName(), 125, 88, 162);
                    p.text("姓名：", 34, 125);
                    if (d.menu.network != null) f.read(f.val("operator"), 125, 122, 162);
                    else f.field("operator", 125, 122, 162);
                    f.check("shadow", "跟班", 294, 126, 64);
                    p.text("跟班：", 34, 160);
                    if (f.flags.contains("shadow")) f.field("shadow", 125, 157, 162);
                    else f.read("", 125, 157, 162);
                    p.text("密码：", 34, 195);
                    f.read("", 125, 192, 162);
                    p.text("班别：", 34, 233);
                    p.fill(115, 230, 189, 25, 0xffff00ff);
                    p.center(
                            d.menu.network.today
                                    + "    第"
                                    + (f.val("shift").equals("0") ? "一" : "二")
                                    + "班",
                            115,
                            230,
                            189,
                            25,
                            BLACK);
                    for (int i : new int[] {83, 306})
                        p.button(
                                i == 83 ? "<<" : ">>",
                                i,
                                230,
                                30,
                                19,
                                () -> f.put("shift", f.val("shift").equals("0") ? "1" : "0"));
                    f.pair(94, 265, 61, 50);
                };
    }

    void settings() {
        var f = window("系统参数", 479, 339);
        f.put("method", "连线");
        var methods = List.of("没有标志", "接入交出", "连线");
        var locks = List.of("自动锁定人工调整列车", "显示列车加锁的标记");
        for (String s : methods) if (d.flag(s)) f.put("method", s);
        for (String s : locks) if (d.flag(s)) f.flags.add(s);
        Runnable apply =
                () -> {
                    for (var v : methods) d.set(v, f.val("method").equals(v));
                    for (var v : locks) d.set(v, f.flags.contains(v));
                    d.save();
                };
        f.confirm =
                () -> {
                    apply.run();
                    f.close();
                };
        f.paint =
                () -> {
                    p.bevel(7, 27, 67, 20, false);
                    p.text("参数设置", 12, 30);
                    p.group("", 7, 46, 463, 258);
                    p.group("车站跳跃连线设置", 23, 64, 432, 33);
                    for (int i = 0; i < 3; i++)
                        f.radio("method", methods.get(i), 39 + 160 * i, 74, 93);
                    p.group("", 32, 108, 422, 20);
                    for (int i = 0; i < 2; i++)
                        f.check(locks.get(i), locks.get(i), 44 + i * 208, 112, 200);
                    f.pair(234, 312, 75, 6);
                    p.button("应用(A)", 396, 312, 75, 23, apply);
                };
    }

    private record PlanLine(Train train, List<String> fields) {}

    // Rebuild the pending list using the local timetable, never a train supplied by a viewer.
    private PlanLine planLine(String number, int row, int time, String route, boolean origin,
                              boolean terminal, boolean arrival) {
        String n = trainNumber(number);
        if (row < 0 || row >= d.names().size()) throw new IllegalArgumentException("请选择车站");
        var routes = d.book.routes;
        var assigned = routes.assigned.get(n);
        Train tr;
        if (!route.equals("自动选径路"))
            tr = DeskRoutes.draw(d.book, routes.byName(route), n, time, origin, terminal);
        else if (assigned != null)
            tr = DeskRoutes.draw(d.book, routes.byId(assigned.route()), n, time, assigned.origin(), assigned.terminal());
        else tr = d.book.generate(n, row, time, even(n), origin, terminal);
        if (arrival && !tr.origin) tr.change(0, time, time + 2, true);
        return new PlanLine(tr, List.of(n, d.names().get(row), "" + time, route, "" + origin, "" + terminal, "" + arrival));
    }

    void generate() {
        var f = window("生成计划线窗口", 479, 422);
        var queued = new ArrayList<PlanLine>();
        int[] selected = {-1};
        f.table(queued, selected, 7, PlanLine::fields, r -> planLine(r.get(0), d.names().indexOf(r.get(1)),
                integer(r.get(2), 0, LIMIT), r.get(3), Boolean.parseBoolean(r.get(4)),
                Boolean.parseBoolean(r.get(5)), Boolean.parseBoolean(r.get(6))));
        f.put("station", d.rows().get(d.firstStation()));
        f.put("route", "自动选径路");
        f.put("time", d.book.moment(d.currentMinute()));
        f.put("type", "报到点");
        f.put("from", "始发");
        f.put("to", "终到");
        f.focus("train");
        Runnable add =
                () -> {
                    queued.add(planLine(f.val("train"), d.names().indexOf(f.val("station")),
                            d.book.parseMoment(f.val("time"), d.currentMinute()), f.val("route"),
                            f.val("from").equals("始发"), f.val("to").equals("终到"), f.val("type").equals("报到点")));
                    selected[0] = queued.size() - 1;
                    f.put("train", "");
                    f.focus("train");
                };
        f.confirm =
                () -> {
                    if (!f.val("train").isBlank()) add.run();
                    if (queued.isEmpty()) throw new IllegalArgumentException("请先增加计划线");
                    d.checkpoint();
                    for (var line : queued) d.book.trains.add(line.train());
                    g.direction = g.kind = 2;
                    g.locate(queued.getLast().train());
                    f.done();
                };
        f.paint =
                () -> {
                    p.group("", 15, 39, 447, 157);
                    p.text("站    名：", 25, 54);
                    p.text("车    次：", 25, 102);
                    p.text("接入时间：", 25, 150);
                    f.combo(
                            "station",
                            100,
                            50,
                            122,
                            d.names(),
                            v -> {
                                f.put("station", v);
                            });
                    f.field("train", 100, 96, 122);
                    f.field("time", 100, 147, 122);
                    p.text("18.00代表18:00", 100, 178);
                    p.text("径路：", 228, 53);
                    var paths = new ArrayList<>(d.book.routes.names());
                    paths.addFirst("自动选径路");
                    f.combo("route", 274, 47, 179, paths);
                    p.group("", 274, 74, 168, 24);
                    f.radio("type", "报到点", 283, 79, 76);
                    f.radio("type", "报发点", 371, 79, 73);
                    for (int i = 0; i < 2; i++) {
                        int y = 126 + i * 42;
                        String key = i == 0 ? "from" : "to";
                        p.group(i == 0 ? "起始车站" : "结束车站", 274, y, 180, 28);
                        f.radio(key, i == 0 ? "始发" : "终到", 284, y + 8, 74);
                        f.radio(key, i == 0 ? "接入" : "交出", 373, y + 8, 75);
                    }
                    p.group("已输入的列车(已作计划不再列出)", 15, 210, 447, 161);
                    p.well(15, 225, 371, 137, WHITE);
                    for (int j = 0; j < Math.min(8, queued.size()); j++) {
                        int k = j + Math.max(0, queued.size() - 8);
                        var tr = queued.get(k).train();
                        int y = 228 + j * 16;
                        if (k == selected[0]) p.fill(18, y - 1, 365, 15, NAVY);
                        p.text(
                                tr.number
                                        + "   "
                                        + d.book.moment(tr.start().arr)
                                        + "   "
                                        + (tr.origin ? "始发" : "接入")
                                        + "  "
                                        + (tr.terminal ? "终到" : "交出")
                                        + "   "
                                        + d.rows().get(tr.start().row),
                                19,
                                y,
                                k == selected[0] ? WHITE : BLACK,
                                360);
                        p.hit(17, y, 366, 15, () -> selected[0] = k);
                    }
                    p.button("增加", 395, 235, 68, 23, add);
                    p.button(
                            "删除",
                            395,
                            263,
                            68,
                            23,
                            () -> {
                                if (selected[0] >= 0) queued.remove(selected[0]--);
                            });
                    f.pair(115, 384, 88, 49);
                };
    }

    void manual() {
        var f = window("画线", 452, 359);
        f.put("route", "自由画线");
        f.put("from", "接入");
        f.focus("train");
        f.confirm =
                () -> {
                    Train t = new Train(f.val("train"));
                    t.origin = f.val("from").equals("始发");
                    g.escape();
                    g.draft = t;
                    f.close();
                };
        f.paint =
                () -> {
                    p.group("", 7, 32, 432, 269);
                    p.text("车次：", 29, 65);
                    f.field("train", 119, 58, 306);
                    p.text("选择径路：", 29, 114);
                    f.combo("route", 119, 108, 305, List.of("自由画线"));
                    p.group("起始车站", 29, 158, 184, 48);
                    f.radio("from", "始发", 40, 181, 77);
                    f.radio("from", "接入", 144, 181, 67);
                    p.group("结束车站", 29, 237, 184, 50);
                    p.check("终到", 40, 253, 75, false, true, null);
                    p.check("交出", 144, 253, 66, false, true, null);
                    p.check("使用图定", 259, 177, 134, false, false, null);
                    p.check("修正运行时分", 259, 256, 138, false, false, null);
                    f.pair(109, 316, 62, 94);
                };
    }

    void finish() {
        if (g.draft == null) throw new IllegalArgumentException("请先开始画线");
        var f = window("绘制方式选择", 414, 121);
        f.paint =
                () -> {
                    p.button(
                            "结束并交出",
                            27,
                            52,
                            80,
                            36,
                            () -> {
                                g.endDrawing(false);
                                f.close();
                            });
                    p.button(
                            "结束并运休",
                            119,
                            52,
                            80,
                            36,
                            () -> {
                                g.endDrawing(true);
                                f.close();
                            });
                    p.button(
                            "取消绘制",
                            210,
                            52,
                            80,
                            36,
                            () -> {
                                g.escape();
                                f.close();
                            });
                    p.button("退出", 302, 52, 80, 36, f.cancel);
                };
    }

    void find(String op) {
        var f = window(op, 241, 131);
        f.focus("train");
        f.confirm =
                () -> {
                    String n = f.val("train").strip();
                        for (var tr : d.book.trains)
                            if (tr.number.equalsIgnoreCase(n)) {
                                g.direction = g.kind = 2;
                                g.locate(tr);
                                f.close();
                                return;
                            }
                    d.notice("没有找到车次 " + n);
                };
        f.paint =
                () -> {
                    p.group("请输入车次号", 15, 39, 209, 49);
                    p.text("车次号：", 30, 62);
                    f.field("train", 96, 58, 107);
                    f.pair(51, 93, 43, 44);
                };
    }

    void change(String op) {
        var t = g.require();
        var c = g.point();
        if (op.equals("改股道")) {
            var f = window("改变股道窗口", 333, 188);
            f.put("track", c.track);
            f.confirm =
                    () -> {
                        c.track = f.val("track");
                        f.done();
                    };
            f.paint =
                    () -> {
                        p.group("", 15, 39, 302, 99);
                        for (int i = 0; i < 3; i++)
                            p.text(List.of("车次号：", "车站：", "股道：").get(i), 51, 50 + i * 32);
                        f.read(t.number, 161, 45, 133);
                        f.read(d.rows().get(c.row), 161, 77, 133);
                        f.combo("track", 161, 109, 133, d.book.tracks(c.row));
                        f.pair(57, 151, 88, 31);
                    };
            return;
        }
        if (op.equals("运输信息")) {
            var f = window("运输信息窗口", 364, 180);
            f.put("s", c.note);
            f.put("r", c.sectionNote);
            f.focus("s");
            f.confirm =
                    () -> {
                        c.note = f.val("s");
                        c.sectionNote = f.val("r");
                        f.done();
                    };
            f.paint =
                    () -> {
                        p.text("车站信息：", 26, 54);
                        p.text("区间信息：", 26, 87);
                        f.field("s", 120, 49, 218);
                        f.field("r", 120, 82, 218);
                        f.pair(80, 144, 88, 29);
                    };
            return;
        }
        if (op.equals("列车属性")) {
            new TrainWindows(d).properties(t);
            return;
        }
        if (op.equals("分界口/区段站晚点时分")) {
            var f = window(t.number + op, 466, 247);
            f.put("delay", "" + (c.arr - c.plannedArr));
            f.focus("delay");
            f.confirm =
                    () -> {
                        int dt = integer(f.val("delay"), -1440, 1440);
                        c.plannedArr = c.arr - dt;
                        f.done();
                    };
            f.paint =
                    () -> {
                        p.text(d.rows().get(c.row) + "分界口/区段站晚点：", 40, 65);
                        f.field("delay", 268, 56, 119);
                        p.text("分钟", 408, 64);
                        p.text("注：早点输入负数。", 40, 144);
                        f.pair(52, 204, 100, 61);
                    };
            return;
        }
        boolean hat = op.contains("帽"), fold = op.equals("变换折返车次");
        var f = window(op, 340, 159);
        f.put("new", hat ? t.hat : t.number);
        f.focus("new");
        f.confirm =
                () -> {
                    String n = f.val("new").strip();
                    if (hat) t.hat = n.isBlank() ? "" : trainNumber(n);
                    else if (fold) {
                        c.note = trainNumber(n);
                        d.book.notes.put("折返/" + t.number + "/" + c.row, n);
                    } else t.number = trainNumber(n);
                    f.done();
                };
        f.paint =
                () -> {
                    p.group("", 6, 34, 328, 76);
                    p.text(hat ? "图定车次：" : "原车次号：", 54, 50);
                    f.read(t.number, 156, 45, 134);
                    p.text(hat ? "戴帽车次：" : "新车次号：", 54, 85);
                    f.field("new", 156, 80, 134);
                    f.pair(55, 123, 76, 43);
                };
    }

    static int integer(String s, int lo, int hi) {
        try {
            int val = Integer.parseInt(s.strip());
            if (val >= lo && val <= hi) return val;
        } catch (NumberFormatException ignored) {
        }
        throw new IllegalArgumentException("请输入 " + lo + " 至 " + hi + " 之间的整数");
    }

    void parameters() {
        var t = g.require();
        var c = g.point();
        var f = window("修改计划线参数", 410, 664);
        f.put("arr", d.book.moment(c.arr));
        f.put("dep", d.book.moment(c.dep));
        f.put("dwell", time(c.dep - c.arr));
        f.put("track", c.track);
        f.put("min", time(c.dwellMinimum));
        f.put("early", "" + c.earlyLimit);
        String[] attrs = {"lock", "auto", "track", "forced", "pass", "allow", "unlimited", "early"};
        boolean[] flags = {
            c.locked,
            c.manualStart,
            c.fixedTrack,
            c.fixedRun,
            c.nonstop,
            c.allowSiding,
            c.unlimited,
            c.allowEarly
        };
        for (int i = 0; i < attrs.length; i++) if (flags[i]) f.flags.add(attrs[i]);
        boolean hasNext = g.idx < t.calls.size() - 1;
        int transit = hasNext ? t.calls.get(g.idx + 1).arr - c.dep : 0;
        f.put("transit", time(c.fixedRun ? c.runMinutes : transit));
        f.put("from", g.idx > 0 ? d.rows().get(t.calls.get(g.idx - 1).row) : "");
        f.put("to", hasNext ? d.rows().get(t.calls.get(g.idx + 1).row) : "");
        f.confirm =
                () -> {
                    int a = d.book.parseMoment(f.val("arr"), c.arr),
                            b = d.book.parseMoment(f.val("dep"), c.dep);
                    int dwell = minute(f.val("dwell"));
                    if (dwell != c.dep - c.arr) b = a + dwell;
                    else if (f.val("dep").contains("/") && b < a + minute(f.val("min")))
                        throw new IllegalArgumentException("请核对发车日期及最小停时");
                    else if (!f.val("dep").contains("/") && b < a) b += 1440;
                    b = Math.max(b, a + minute(f.val("min")));
                    int running = f.flags.contains("forced") ? minute(f.val("transit")) : transit;
                    int early = integer(f.val("early"), 0, 1440);
                    if (f.flags.contains("pass") && a != b)
                        throw new IllegalArgumentException("计划不停车时，到点和发点应相同");
                    d.checkpoint();
                    try {
                        t.change(g.idx, a, b, true);
                        if (hasNext && running != transit) {
                            var next = t.calls.get(g.idx + 1);
                            int arrival = b + running;
                            t.change(g.idx + 1, arrival, arrival + next.dep - next.arr, true);
                        }
                    } catch (IllegalArgumentException e) {
                        d.back();
                        f.close();
                        throw e;
                    }
                    c.fixedTrack = f.flags.contains("track");
                    if (c.fixedTrack) c.track = f.val("track");
                    c.locked = f.flags.contains("lock");
                    c.manualStart = f.flags.contains("auto");
                    c.dwellMinimum = minute(f.val("min"));
                    c.fixedRun = hasNext && f.flags.contains("forced");
                    c.runMinutes = running;
                    c.nonstop = f.flags.contains("pass");
                    c.allowSiding = f.flags.contains("allow");
                    c.allowEarly = f.flags.contains("early");
                    c.unlimited = f.flags.contains("unlimited");
                    c.earlyLimit = early;
                    f.done();
                };
        f.paint =
                () -> {
                    p.group("固定信息", 16, 40, 377, 103);
                    p.text("车次：", 43, 52);
                    f.read(t.number, 104, 48, 86);
                    p.text("经由站：", 215, 52);
                    f.read(d.rows().get(c.row), 280, 48, 99);
                    p.text("图定到点：", 33, 84);
                    p.text("图定发点：", 213, 84);
                    for (int i = 0; i < 2; i++) {
                        f.read(d.date(i == 0 ? c.plannedArr : c.plannedDep), 105 + 176 * i, 81, 86);
                        f.read(time(i == 0 ? c.plannedArr : c.plannedDep), 105 + 176 * i, 114, 86);
                    }
                    p.group("输入参数", 16, 168, 377, 327);
                    p.text("到点", 33, 181);
                    f.field("arr", 94, 176, 104);
                    p.text("发点", 215, 181);
                    f.field("dep", 271, 176, 107);
                    p.text("出口", 33, 211);
                    f.read(c.exit > 0 ? "" + c.exit : t.up() ? "1" : "3", 104, 207, 86);
                    p.text("入口", 215, 211);
                    f.read(c.entrance > 0 ? "" + c.entrance : t.up() ? "3" : "1", 280, 207, 98);
                    p.text("停站时间：", 33, 244);
                    f.field("dwell", 140, 239, 237);
                    p.text("最小停站时间：", 33, 274);
                    f.field("min", 140, 269, 237);
                    p.text("股道号：", 33, 303);
                    if (f.flags.contains("track"))
                        f.combo("track", 140, 299, 153, d.book.tracks(c.row));
                    else {
                        f.read(c.track, 140, 299, 153);
                        p.fill(142, 301, 133, 18, 0xff80ff00);
                        p.text(c.track, 144, 304);
                    }
                    f.check("track", "强制", 306, 302, 68);
                    p.text("指定下一区间运行时间：", 31, 335, BLACK, 154);
                    if (f.flags.contains("forced") && hasNext) f.field("transit", 187, 329, 128);
                    else f.read(f.val("transit"), 187, 329, 128);
                    f.check("forced", "强制", 324, 334, 60);
                    p.text("指定下一区间：", 31, 364);
                    f.read(f.val("to"), 143, 358, 234);
                    p.text("指定上一区间：", 31, 392);
                    f.read(f.val("from"), 143, 386, 234);
                    p.text("提前发车时间：", 31, 422);
                    if (!f.flags.contains("unlimited")) f.field("early", 140, 418, 96);
                    else f.read(f.val("early"), 140, 418, 96);
                    f.check("unlimited", "无限制", 247, 422, 72);
                    f.check("early", "允许", 323, 422, 62);
                    f.check("auto", "自动调整开始站", 28, 448, 164);
                    f.check("pass", "自动调整时无计划不得停车", 204, 448, 178);
                    f.check("allow", "自动调整时允许侧线通过", 28, 472, 200);
                    f.check("lock", "锁定本站时刻", 248, 472, 127);
                    p.group("冲突信息", 16, 513, 377, 104);
                    p.well(27, 522, 354, 81, FACE);
                    p.text(d.book.conflict(t, c) ? "股道占用时间冲突" : "没有冲突", 32, 529);
                    f.pair(105, 630, 74, 41);
                };
    }

    void mark(Mark m) {
        boolean range = m.type.contains("慢行") || m.type.contains("缓行"), text = m.annotation();
        var f =
                window(
                        text ? m.type : range ? "区间缓行" : m.type.equals("区间封锁") ? "区间禁用" : m.type,
                        range ? 507 : 452,
                        range ? 249 : 223);
        f.shared = "mark";
        f.subject = m.type + "/" + m.row + "/" + m.from + "/" + m.to;
        f.put("text", text && m.text.equals(m.type) ? "" : m.text);
        f.put("dir", m.direction);
        f.put("pos", m.position);
        f.put("loc", m.label);
        f.put("from", m.fromKm);
        f.put("to", m.toKm);
        f.put("speed", m.speed.isEmpty() ? "45" : m.speed);
        f.put("delta", "" + m.extraMinutes);
        f.focus("text");
        f.confirm =
                () -> {
                    if (range) {
                        integer(f.val("speed"), 1, 999);
                        m.extraMinutes = integer(f.val("delta"), 0, 600);
                    }
                    m.text = f.val("text");
                    m.direction = f.val("dir");
                    m.position = f.val("pos");
                    m.label = f.val("loc");
                    m.fromKm = f.val("from");
                    m.toKm = f.val("to");
                    if (range) m.speed = f.val("speed");
                    if (!d.book.marks.contains(m)) d.book.marks.add(m);
                    f.done();
                };
        f.paint =
                () -> {
                    int w = f.w;
                    p.group("", 10, 29, w - 25, 40);
                    p.check(
                            d.rows().get(m.row)
                                    + (m.station()
                                            ? "站"
                                            : "　" + d.book.section),
                            17,
                            38,
                            239,
                            true,
                            false,
                            null);
                    p.group("", 10, 73, w - 25, f.h - 127);
                    p.text(text ? "注解：" : "原因：", 19, 83);
                    f.field("text", 65, 78, w - 148);
                    p.button(
                            "",
                            w - 83,
                            78,
                            19,
                            21,
                            () ->
                                    d.menus.choose(
                                            f.x + 65,
                                            f.y + 99,
                                            w - 129,
                                            d.book.words,
                                            s -> f.put("text", s)));
                    p.arrow(w - 74, 88, 1, BLACK);
                    p.text("方向：", 19, 111);
                    f.combo("dir", 63, 105, 77, List.of("上下行", "上行", "下行"));
                    p.text("线条位置：", 152, 111);
                    f.combo("pos", 228, 105, 52, List.of("上", "中", "下"));
                    p.text("文字位置：", 294, 111);
                    f.combo("loc", 366, 105, 52, List.of("上", "中", "下"));
                    if (range) {
                        p.text("限速(km/h)：", 21, 151);
                        f.field("speed", 108, 146, 71);
                        p.text("附加时分：", 206, 151);
                        f.field("delta", 317, 146, 72);
                        p.text("分钟", 418, 151);
                    }
                    p.text("从", 28, f.h - 77);
                    f.field("from", 57, f.h - 82, 101);
                    p.text("公里      至", 163, f.h - 77);
                    f.field("to", 251, f.h - 82, 98);
                    p.text("公里", 357, f.h - 77);
                    f.pair(w / 2 - 72, f.h - 42, 44, 49);
                };
    }
}
