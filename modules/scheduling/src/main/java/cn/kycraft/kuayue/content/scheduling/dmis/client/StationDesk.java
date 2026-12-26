package cn.kycraft.kuayue.content.scheduling.dmis.client;

import cn.kycraft.kuayue.train.TrainNumber;

import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.client.DispatchDesk.stamp;
import static cn.kycraft.kuayue.time.RailwayClock.displayMinute;
import static cn.kycraft.kuayue.time.RailwayClock.displaySecond;

import static org.lwjgl.glfw.GLFW.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.content.scheduling.dmis.DeskConnection;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;
import cn.kycraft.kuayue.dispatch.client.StationMonitorClient;

import java.util.*;
import java.util.function.Consumer;

/** STPC station display and train register share a single duty session. */
final class StationDesk {
    private final DispatchDesk d;
    private final DeskPaint p;
    final StationMonitorClient.Surface surface;
    private final boolean maintenance;
    private boolean journal, online, showCodes;
    private int direction = 2, kind = 2;
    private String route = "";
    private int scroll, versionScroll, terminalScroll;
    private String selected = "", version = "", input = "", type = "", text = "";
    private UUID terminalSelected;
    private int field;
    private static final String[] BOXES = {"调度命令", "阶段计划", "阶段记事"};
    private static final String[] REPORTS = {"报到达点", "报出发点", "报通过点", "添加新车"};
    private static final String[] ACTIONS = {"预告", "同意", "到达", "出发", "邻站", "取消闭塞", "取消发车"};
    private static final int[] KEYS = {1, 2, 3, 4, 6, 7, 8};

    private record Row(String key, Visit plan, Event event) {
        String in() {
            return event != null ? event.in : plan.in();
        }

        String out() {
            return event != null ? event.out : plan.out();
        }

        String number() {
            return in().isBlank() ? out() : in();
        }

        String track() {
            return event != null && !event.track.isBlank()
                    ? event.track
                    : plan != null ? plan.track() : "";
        }

        long arrival() {
            return event == null ? 0 : event.arrived;
        }

        long departure() {
            return event == null ? 0 : event.departed;
        }

        long time() {
            return plan != null ? plan.arr() : arrival() == 0 ? departure() : arrival();
        }
    }

    private List<Row> rows = List.of();
    private DeskConnection.View last;
    private int shownJournalPage = -1;

    StationDesk(DispatchDesk desk) {
        d = desk;
        p = d.p;
        maintenance = v().mode.equals("DMIS_MAINT");
        surface = maintenance ? null : StationMonitorClient.surface(d.player, p);
    }

    private DeskConnection.View v() {
        return d.menu.network;
    }

    void tick() {
        if (surface != null && !journal) surface.tick();
    }

    void wheel(int direction) {
        if (maintenance) {
            int left = d.w / 2;
            if (p.my >= 91 && p.my <= 401 && p.mx >= 9 && p.mx <= left - 9) {
                versionScroll =
                        Math.clamp(
                                versionScroll + direction, 0, Math.max(0, v().versions.size() - 10));
            } else if (p.my >= 91 && p.my <= 401 && p.mx >= left + 4 && p.mx <= d.w - 11) {
                terminalScroll =
                        Math.clamp(
                                terminalScroll + direction,
                                0,
                                Math.max(0, v().terminals.size() - 10));
            } else {
                scroll = Math.clamp(scroll + direction, 0, Math.max(0, v().audit.size() - 1));
            }
        } else if (journal) scroll = Math.clamp(scroll + direction, 0, Math.max(0, rows.size() - 1));
        else surface.wheel(direction);
    }

    private void refresh() {
        if (v() == last) return;
        boolean pageChanged = shownJournalPage != v().journalPage;
        if (pageChanged) {
            scroll = 0;
            shownJournalPage = v().journalPage;
        }
        last = v();
        Map<String, Row> list = new LinkedHashMap<>();
        for (var plan : v().visits) list.put(plan.key(), new Row(plan.key(), plan, null));
        for (var e : v().events) {
            var old = list.get(e.key);
            list.put(e.key, new Row(e.key, old == null ? null : old.plan, e));
        }
        rows =
                list.values().stream()
                        .filter(
                                row -> {
                                    var entry = row.plan;
                                    if (entry == null)
                                        return direction == 2 && kind == 2 && route.isEmpty();
                                    return (direction == 2 || entry.up() == (direction == 1))
                                            && (kind == 2 || entry.passenger() == (kind == 0))
                                            && (route.isEmpty() || route.equals(entry.line()));
                                })
                        .sorted(Comparator.comparingLong(Row::time))
                        .toList();
        if (!selected.isEmpty() && rows.stream().noneMatch(row -> row.key.equals(selected))) {
            selected = "";
            input = "";
        }
        if (pageChanged && v().journalPage == 0) scroll = Math.max(0, rows.size() - 1);
    }

    private Row current() {
        return rows.stream().filter(x -> x.key.equals(selected)).findFirst().orElse(null);
    }

    private void drop(int x, int y, List<String> items, Consumer<String> action) {
        d.menus.choose(x, y, 186, items, action);
    }

    // Only passive drop-down factories can participate. A menu button that acts immediately
    // (switch display, sign, log out, etc.) must never be called to reconstruct a popup.
    private String popup = "", pendingPopup = "";
    private int[] pendingPosition = new int[0];

    private Runnable dropdown(String key, Runnable open) {
        if (key.equals(pendingPopup)) {
            pendingPopup = "";
            open.run();
            popup = key;
            d.menus.wheel(pendingPosition[2]);
        }
        return () -> {
            popup = key;
            open.run();
        };
    }

    private void dropdown(String label, int x, Runnable open) {
        menu(label, x, dropdown(label, open));
    }

    private void menu(String label, int x, Runnable action) {
        int width = p.width(label) + 12;
        if (p.hover(x, 22, width, 19)) p.bevel(x, 22, width, 19, false);
        p.text(label, x + 5, 25);
        p.hit(x, 22, width, 19, action);
    }

    void paint() {
        int w = d.w, h = d.h;
        p.bevel(0, 0, w, h, false);
        if (maintenance) {
            maintain();
            return;
        }
        refresh();
        String title =
                journal
                        ? "车务终端行车日志(A机)-"
                                + v().name
                                + " "
                                + stamp(v().time, "yyyy-MM-dd HH:mm E")
                                + "  "
                                + v().duty
                        : "车务终端站场图(A机)";
        p.title(3, 3, w - 6, title);
        p.captionButton(w - 21, 5, 2, d.player::closeContainer);
        dropdown(
                journal ? "交接班(T)" : "登录(L)",
                4,
                () ->
                        drop(
                                4,
                                41,
                                journal
                                        ? List.of("重新登录", "注销用户", "G网接入终端", "退出")
                                        : List.of("重新登录", "注销用户", "G网接入终端", "移交资料", "接收资料", "解绑终端", "退出"),
                                item -> {
                                    switch (item) {
                                        case "重新登录" -> login();
                                        case "注销用户" -> d.menu.command("logout");
                                        case "G网接入终端" -> chooseRadio();
                                        case "移交资料" -> transfer(false);
                                        case "接收资料" -> transfer(true);
                                        case "解绑终端" -> unbind();
                                        default -> d.player.closeContainer();
                                    }
                                }));
        if (journal) {
            dropdown(
                    "基本功能(B)",
                    87,
                    () ->
                            drop(
                                    87,
                                    41,
                                    List.of("报点", "现存车管理", "速报表", "调度命令管理"),
                                    s -> {
                                        switch (s) {
                                            case "报点" -> reportOptions(170, 55);
                                            case "调度命令管理" -> history(0);
                                            default -> statement(s);
                                        }
                                    }));
            dropdown(
                    "窗口选项(W)",
                    190,
                    () ->
                            drop(
                                    190,
                                    41,
                                    List.of("查找列车", "复位"),
                                    s -> {
                                        if (s.equals("复位")) reset();
                                        else search();
                                    }));
            dropdown("历史查询(Q)", 288, () -> histories(288));
            dropdown(
                    "维护系统(M)",
                    390,
                    () ->
                            drop(
                                    390,
                                    41,
                                    List.of("重新登录", "注销用户", "解绑终端"),
                                    s -> {
                                        switch (s) {
                                            case "重新登录" -> login();
                                            case "注销用户" -> d.menu.command("logout");
                                            default -> unbind();
                                        }
                                    }));
            dropdown(
                    "显示(V)",
                    493,
                    () ->
                            drop(
                                    493,
                                    41,
                                    List.of("显示全部", "复位"),
                                    s -> {
                                        direction = kind = 2;
                                        route = "";
                                        refilter();
                                    }));
            menu("切换至站场图", 568, () -> journal = false);
        } else {
            dropdown(
                    "显示(V)",
                    83,
                    () ->
                            drop(
                                    83,
                                    41,
                                    List.of("显示文字信息", "显示车次号", "显示码位"),
                                    s -> {
                                        switch (s) {
                                            case "显示文字信息" -> surface.labels();
                                            case "显示车次号" -> surface.numbers();
                                            default -> codes();
                                        }
                                    }));
            dropdown(
                    "站场调整(R)",
                    162,
                    () ->
                            drop(
                                    162,
                                    41,
                                    List.of("放大", "缩小", "左移", "右移", "上移", "下移", "复位视图"),
                                    s -> {
                                        switch (s) {
                                            case "放大" -> surface.wheel(-1);
                                            case "缩小" -> surface.wheel(1);
                                            case "左移" -> surface.pan(80, 0);
                                            case "右移" -> surface.pan(-80, 0);
                                            case "上移" -> surface.pan(0, 60);
                                            case "下移" -> surface.pan(0, -60);
                                            default -> surface.resetView();
                                        }
                                    }));
            dropdown("功能(U)", 269, () -> histories(269));
            menu("切换至行车日志", 348, () -> journal = true);
        }
        p.edge(3, 42, w - 6, 34, WHITE, GRAY);
        // The two displays retain independent toolbars and the common three receipt buttons.
        for (int i = 0; i < (journal ? StationTools.REGISTER.length : 6); i++) {
            int n = i, x = journal ? StationTools.REGISTER[i] : 10 + 31 * i;
            StationTools.draw(
                    p,
                    i,
                    x,
                    journal,
                    journal
                            ? i == 4 + direction
                                    || i == 7 && kind != 2
                                    || i == 8 && !route.isBlank()
                            : i == 4 && showCodes);
            Runnable action =
                    journal
                            ? registerTool(n, x)
                            : switch (n) {
                                case 0 -> this::login;
                                case 1 -> surface::labels;
                                case 2 -> () -> history(0);
                                case 3 -> () -> receive(0);
                                case 4 -> this::codes;
                                default -> () -> journal = true;
                            };
            if (journal && (n == 7 || n == 8 || n == 16)) action = dropdown("tool" + n, action);
            if (action != null) p.hit(x, 45, 30, 28, action);
        }
        pendingPopup = "";
        p.edge(4, 77, w - 8, 26, GRAY, WHITE);
        for (int i = 0; i < BOXES.length; i++) {
            int idx = i, x = i == 0 ? 12 : 339 + 112 * (i - 1);
            boolean waiting =
                    v().mail.stream().anyMatch(b -> b.category.equals(BOXES[idx]) && b.signed == 0);
            String label = BOXES[i] + "(F" + (i + 4) + ")";
            p.button(label, x, 79, 109, 22, () -> receive(idx));
            if (waiting && (System.currentTimeMillis() / 450) % 2 == 0) {
                p.fill(x + 2, 81, 105, 18, RED);
                p.center(label, x, 79, 109, 22, WHITE);
            }
        }
        if (!journal) {
            online = surface.draw(w, h, 104, h - 21);
            p.fill(8, 107, Math.min(185, p.width(v().name) + 24), 22, BLUE);
            p.text(v().name, 19, 111, WHITE, 158);
            p.bevel(3, h - 20, w - 6, 17, true);
            p.arrow(12, h - 12, 2, BLACK);
            p.hit(4, h - 20, 20, 17, () -> surface.pan(80, 0));
            p.arrow(w - 12, h - 12, 3, BLACK);
            p.hit(w - 24, h - 20, 20, 17, () -> surface.pan(-80, 0));
            String surfStatus = surface.status();
            if (surfStatus != null && !surfStatus.isBlank()) {
                p.text(
                        surfStatus,
                        28,
                        h - 17,
                        surface.alarm() ? RED : BLACK,
                        Math.max(40, w - 56));
            }
        } else register();
        p.text(stamp(v().time, "yyyy年MM月dd日HH:mm:ss"), 570, 83);
        p.text(
                !v().running ? "调度所通讯故障" : !journal && !online ? "站机通讯故障" : v().duty,
                805,
                83,
                !v().running ? RED : BLACK,
                w - 811);
    }

    private void refilter() {
        last = null;
        reset();
    }

    private void codes() {
        surface.codes();
        showCodes = !showCodes;
    }

    private Runnable registerTool(int n, int x) {
        return switch (n) {
            case 1 -> this::login;
            case 4, 5, 6 ->
                    () -> {
                        direction = n - 4;
                        refilter();
                    };
            case 7 ->
                    () -> {
                        var items = List.of("客车", "货车", "全部");
                        drop(
                                x,
                                73,
                                items,
                                s -> {
                                    kind = items.indexOf(s);
                                    refilter();
                                });
                    };
            case 8 ->
                    () -> {
                        var items = new ArrayList<String>();
                        items.add("全部");
                        v().visits.stream()
                                .map(Visit::line)
                                .filter(z -> z != null && !z.isEmpty())
                                .distinct()
                                .forEach(items::add);
                        drop(
                                x,
                                73,
                                items,
                                s -> {
                                    route = s.equals("全部") ? "" : s;
                                    refilter();
                                });
                    };
            case 11 -> () -> history(0);
            case 13 -> this::search;
            case 15 -> () -> journal = false;
            case 16 ->
                    () ->
                            drop(
                                    x,
                                    73,
                                    List.of(
                                            "F4  调度命令",
                                            "F5  阶段计划",
                                            "F6  阶段记事",
                                            "F7  报到达点",
                                            "F8  报出发点",
                                            "F9  报通过点"),
                                    s -> key(GLFW_KEY_F4 + s.charAt(1) - '4'));
            default -> null;
        };
    }

    private void login() {
        d.forms.stationLogin();
    }

    private void chooseRadio() {
        popup = "";
        var options = new LinkedHashMap<String, String>();
        String selected = v().selectedRadio;
        options.put((selected.isEmpty() ? "√ " : "") + "自动（唯一接入时）", "");
        v().radios.forEach((id, label) -> options.put((id.equals(selected) ? "√ " : "") + label, id));
        if (!selected.isEmpty() && !v().radios.containsKey(selected))
            options.put("√ G" + selected + " 已断开", null);
        d.menus.choose(4, 41, 290, List.copyOf(options.keySet()), option -> {
            var id = options.get(option);
            if (id != null) d.menu.command("select_radio", id);
        });
    }

    private void transfer(boolean receive) {
        popup = "";
        requireDuty();
        var choices = new LinkedHashMap<String, String>();
        if (receive) v().transfers.forEach((id, name) -> choices.put(name, id.toString()));
        else for (var target : v().centres)
            if (!target.id().equals(v().selected)) choices.put(target.label(), target.id().toString());
        if (choices.isEmpty()) {
            d.notice(receive ? "本站没有待接收资料" : "请用信号线接入目标机柜");
            return;
        }
        d.menus.choose(4, 41, 330, List.copyOf(choices.keySet()), label ->
                d.forms.message(receive ? "接收资料" : "移交资料",
                        receive ? "接收 " + label + "？人工报点需核对。"
                                : "移交本地及待报记录至 " + label + " 并解绑？原签收保留在原站。",
                        () -> d.menu.command(receive ? "transfer_in" : "transfer_out", choices.get(label))));
    }

    private void unbind() {
        d.forms.message(
                "解绑终端",
                "保留本地 " + v().drafts + " 条、待报 " + v().waiting + " 条。重接原站恢复。确认解绑？",
                () -> d.menu.command("unbind"));
    }

    private void histories(int x) {
        drop(x, 41, List.of("调度命令", "阶段计划", "阶段记事"), s -> history(List.of(BOXES).indexOf(s)));
    }

    private void history(int i) {
        d.menu.command("mail_page", BOXES[i], "0");
        historyWindow(i);
    }

    private void historyWindow(int i) {
        var f = d.forms.window("查阅" + BOXES[i], 648, 421);
        f.shared = "inbox";
        f.subject = BOXES[i];
        f.confirm =
                () -> {
                    if (BOXES[i].equals(v().category) && f.selectedRow < v().history.size()) preview(v().history.get(f.selectedRow));
                };
        f.paint =
                () -> {
                    if (!BOXES[i].equals(v().category)) return;
                    var items = v().history;
                    var data =
                            items.stream()
                                    .map(
                                            b ->
                                                    new String[] {
                                                        displaySecond(b.sent),
                                                        b.section,
                                                        b.author,
                                                        b.signed == 0 ? "未签收" : b.signer,
                                                        displaySecond(b.signed)
                                                    })
                                    .toList();
                    f.grid(
                            10,
                            36,
                            628,
                            327,
                            new String[] {"时间", "调度台", "调度员", "签收人", "签收时间"},
                            new int[] {132, 137, 94, 100, 138},
                            data,
                            f.selectedRow,
                            n -> {
                                f.selectedRow = n;
                                if (d.twice) f.confirm.run();
                            });
                    p.button("上页", 16, 379, 64, 26, () -> {
                        f.selectedRow = 0;
                        d.menu.command("mail_page", BOXES[i], "" + Math.max(0, v().mailPage - 1));
                    });
                    p.text((v().mailPage + 1) + "/" + v().mailPages, 92, 385);
                    p.button("下页", 555, 379, 64, 26, () -> {
                        f.selectedRow = 0;
                        d.menu.command("mail_page", BOXES[i], "" + Math.min(v().mailPage + 1, v().mailPages - 1));
                    });
                    p.button("查阅", 214, 379, 90, 26, f.confirm);
                    p.button("关闭", 338, 379, 90, 26, f.cancel);
                };
    }

    private void receive(int i) {
        var incoming =
                v().mail.stream()
                        .filter(b -> b.category.equals(BOXES[i]) && b.signed == 0)
                        .findFirst();
        if (incoming.isEmpty()) history(i);
        else preview(incoming.get());
    }

    private void preview(Batch batch) {
        boolean plan = batch.category.equals("阶段计划");
        var f = d.forms.window(plan ? "阶段计划签收" : "签收" + batch.category, plan ? 634 : 610, 480);
        f.shared = "batch";
        f.subject = batch.id.toString();
        f.sourceRevision = Long.toString(batch.signed);
        var data = new ArrayList<String[]>();
        batch.entries.forEach(
                (key, r) -> {
                    String number =
                            r.in().isEmpty()
                                    ? r.out()
                                    : r.in()
                                            + (!r.out().isEmpty() && !r.in().equals(r.out())
                                                    ? "/" + r.out()
                                                    : "");
                    var prior = batch.replaced.get(key);
                    if (prior != null) data.add(new String[] {
                            prior.in().isEmpty() ? prior.out() : prior.in(),
                            "原 " + displaySecond(prior.arr()) + " " + displaySecond(prior.dep()),
                            prior.track(), "变更前"
                    });
                    String kind =
                            switch (r.kind()) {
                                case THROUGH -> "通过";
                                case STOP -> "到开";
                                case BOUNDARY -> "分界";
                                case TERMINAL -> "终到";
                                case ORIGIN -> "始发";
                            };
                    data.add(
                            new String[] {
                                number,
                                kind + " " + displaySecond(r.arr()) + " " + displaySecond(r.dep()),
                                r.track(),
                                !batch.current(key)
                                        ? "已变更"
                                        : batch.signed == 0 ? "未签收" : batch.signer
                            });
                });
        for (String key : batch.removed) {
            var old = batch.withdrawn.get(key);
            data.add(new String[] {
                    old == null ? "原计划" : old.in().isEmpty() ? old.out() : old.in(),
                    old == null ? "取消" : "取消 " + displaySecond(old.arr()) + " " + displaySecond(old.dep()),
                    old == null ? "" : old.track(),
                    !batch.current(key) ? "已变更" : batch.signed == 0 ? "未签收" : batch.signer
            });
        }
        f.confirm =
                () -> {
                    if (batch.signed == 0) {
                        requireDuty();
                        d.menu.command("sign", batch.id.toString());
                    }
                    f.close();
                };
        f.paint =
                () -> {
                    p.text("调度台：" + batch.section, 10, 30, BLACK, f.w - 16);
                    p.text("调度员姓名：" + batch.author, 10, 55);
                    if (plan) {
                        p.well(5, 74, 624, 351, WHITE);
                        String[] headings = {"列车车次", "类型　到达 / 开车", "股道", "签收状态"};
                        int[] widths = {102, 340, 82, 94};
                        int x = 6;
                        for (int i = 0; i < headings.length; i++) {
                            p.bevel(x, 75, widths[i], 20, false);
                            p.text(headings[i], x + 3, 78);
                            x += widths[i];
                        }
                        f.maxScroll = Math.max(0, data.size() - 17);
                        for (int i = f.scroll; i < Math.min(data.size(), f.scroll + 17); i++) {
                            int y = 98 + 19 * (i - f.scroll);
                            x = 7;
                            for (int j = 0; j < widths.length; j++) {
                                p.text(data.get(i)[j], x, y, BLACK, widths[j] - 4);
                                x += widths[j];
                            }
                        }
                    } else {
                        f.textPage(batch.body, 9, 78, 592, 16);
                        p.text("值班员姓名：" + v().duty, 15, 400);
                    }
                    p.button(
                            batch.signed == 0 ? "签收(S)" : "关闭",
                            f.w / 2 - 50,
                            435,
                            100,
                            28,
                            f.confirm);
                };
    }

    void presentation(net.minecraft.nbt.CompoundTag v, boolean restore) {
        if (restore) {
            journal = v.getBoolean("stpc.journal");
            showCodes = v.getBoolean("stpc.showCodes");
            direction = Math.clamp(v.getInt("stpc.direction"), 0, 2);
            kind = Math.clamp(v.getInt("stpc.kind"), 0, 2);
            route = v.getString("stpc.route");
            scroll = Math.clamp(v.getInt("stpc.scroll"), 0, 100000);
            versionScroll = Math.clamp(v.getInt("stpc.versionScroll"), 0, 100000);
            terminalScroll = Math.clamp(v.getInt("stpc.terminalScroll"), 0, 100000);
            selected = v.getString("stpc.selected");
            version = v.getString("stpc.version");
            input = v.getString("stpc.input");
            type = v.getString("stpc.type");
            text = v.getString("stpc.text");
            field = Math.clamp(v.getInt("stpc.field"), 0, 8);
            if (!maintenance && v.getString("dialog").isEmpty()) {
                if (!popup.isEmpty()) d.menus.close();
                popup = pendingPopup = "";
                int[] pos = v.getIntArray("stpc.menu");
                if (pos.length == 3) {
                    pendingPosition = new int[]{pos[0], pos[1], Math.clamp(pos[2], 0, 100000)};
                    pendingPopup = v.getString("stpc.popup");
                    if (journal && pendingPopup.equals("report")) {
                        reportOptions(pos[0], pos[1]);
                        d.menus.wheel(pendingPosition[2]);
                        pendingPopup = "";
                    }
                }
            }
        } else {
            // SharedPanel reads the baseline immediately after restore, before draw recreates
            // the local handlers. Include the pending menu so a first Escape publishes a close.
            String key = pendingPopup.isEmpty() ? popup : pendingPopup;
            int[] pos = maintenance || d.forms.open() || key.isEmpty() ? new int[0]
                    : pendingPopup.isEmpty() ? d.menus.stationMenu() : pendingPosition;
            v.putIntArray("stpc.menu", pos);
            v.putString("stpc.popup", pos.length == 0 ? "" : key);
            v.putBoolean("stpc.journal", journal);
            v.putBoolean("stpc.showCodes", showCodes);
            v.putInt("stpc.direction", direction);
            v.putInt("stpc.kind", kind);
            v.putString("stpc.route", route);
            v.putInt("stpc.scroll", scroll);
            v.putInt("stpc.versionScroll", versionScroll);
            v.putInt("stpc.terminalScroll", terminalScroll);
            v.putString("stpc.selected", selected);
            v.putString("stpc.version", version);
            v.putString("stpc.input", input);
            v.putString("stpc.type", type);
            v.putString("stpc.text", text);
            v.putInt("stpc.field", field);
        }
    }

    // Restore only the window. Querying a mailbox, signing and reporting are
    // separate operator actions. Never resolve a stale report by row number.
    void restoreDialog(net.minecraft.nbt.CompoundTag state) {
        if (maintenance || v() == null) return;
        String name = state.getString("dialog");
        String subject = state.getString("dialog.subject");
        if ("findTrain".equals(name)) search();
        else if ("inbox".equals(name)) {
            int i = List.of(BOXES).indexOf(subject);
            if (i >= 0) historyWindow(i);
        } else if ("batch".equals(name)) {
            java.util.stream.Stream.concat(v().mail.stream(), v().history.stream())
                    .filter(b -> b.id.toString().equals(subject)
                            && Long.toString(b.signed).equals(state.getString("dialog.revision")))
                    .findFirst().ifPresent(this::preview);
        } else if (!v().duty.isEmpty() && !v().readOnly) {
            int mode = List.of(REPORTS).indexOf(name);
            if (mode >= 0) {
                refresh();
                Row row = mode == 3 ? null : rows.stream().filter(r -> r.key.equals(subject)).findFirst().orElse(null);
                if ((mode == 3 ? subject.isEmpty() : row != null)
                        && reportVersion(row).equals(state.getString("dialog.revision"))) reportWindow(mode, row);
            } else if (name.equals("速报表") || name.equals("现存车管理")) statement(name);
            else {
                int action = List.of(ACTIONS).indexOf(name);
                if (action >= 0 && action != 2 && action != 3 && !v().neighbours.isEmpty()) neighbour(action);
            }
        }
    }

    private void requireDuty() {
        if (v().duty.isEmpty()) throw new IllegalArgumentException("请先登录值班员账号");
    }

    private void register() {
        int w = d.w - 20, foot = d.h - 161;
        int[] base = {120, 184, 231, 289, 347, 405, 463, 527, 574, 632, 690, 748, 806, 863, 1003};
        int[] x = Arrays.stream(base).map(n -> 120 + (n - 120) * (w - 120) / 883).toArray();
        p.edge(3, 104, d.w - 6, foot - 104, GRAY, WHITE);
        p.box(57, 104, w - 56, 173, BLACK);
        p.center("到                  达", x[0], 104, x[6] - x[0], 30, BLACK);
        p.center("出                  发", x[6], 104, x[12] - x[6], 30, BLACK);
        p.line(x[0], 134, x[12], 134, BLACK);
        for (int n : new int[] {2, 8}) {
            p.center("时           分", x[n], 134, x[n + 4] - x[n], 30, BLACK);
            p.line(x[n], 164, x[n + 4], 164, BLACK);
        }
        String[] titles = {
            "列\n车\n车\n次",
            "接\n车\n股\n道",
            "同意\n邻站\n发车",
            "邻站\n出发",
            "规定",
            "实际",
            "列\n车\n车\n次",
            "发\n车\n股\n道",
            "邻站\n同意\n发车",
            "规定",
            "实际",
            "邻站\n到达",
            "列车\n规定\n停时\n超停\n原因",
            "记\n事"
        };
        for (int i : new int[] {4, 9}) {
            p.center(i == 4 ? "本站到达" : "本站出发", x[i], 164, x[i + 2] - x[i], 30, BLACK);
            p.line(x[i], 194, x[i + 2], 194, BLACK);
        }
        for (int i = 0; i < 14; i++) {
            int top =
                    switch (i) {
                        case 0, 6, 12, 13 -> 104;
                        case 1, 2, 7, 8 -> 134;
                        case 5, 10 -> 194;
                        default -> 164;
                    };
            p.line(x[i], top, x[i], 277, BLACK);
            int y =
                    i == 12 || i == 13
                            ? 104
                            : i % 6 <= 1 ? 134 : i == 4 || i == 5 || i == 9 || i == 10 ? 194 : 164;
            String[] lines = titles[i].split("\n");
            if (lines.length == 1) lines = titles[i].split("");
            int step = (254 - y) / lines.length;
            for (int k = 0; k < lines.length; k++)
                p.center(lines[k], x[i], y + k * step, x[i + 1] - x[i], step, BLACK);
            p.center("" + (i + 1), x[i], 254, x[i + 1] - x[i], 22, BLACK);
        }
        p.line(x[0], 254, w, 254, BLACK);
        for (int i = 0; i < ACTIONS.length; i++) {
            int n = i;
            p.button(
                    ACTIONS[i] + "(F" + KEYS[i] + ")", 4, 145 + 39 * i, 53, 38, () -> neighbour(n));
        }
        p.fill(58, 277, w - 58, 6, GRAY);
        int visible = (foot - 284) / 22;
        scroll = Math.clamp(scroll, 0, Math.max(0, rows.size() - visible));
        for (int i = 0; i < visible; i++) {
            int index = i + scroll, y = 283 + 22 * i;
            Row r = index < rows.size() ? rows.get(index) : null;
            p.bevel(58, y, 55, 22, false);
            p.text(
                    r == null ? "" + (index + 1) : r.number(),
                    61,
                    y + 5,
                    r == null ? GRAY : BLACK,
                    49);
            boolean on = r != null && r.key.equals(selected);
            if (on) p.fill(120, y, w - 120, 22, YELLOW);
            p.line(120, y, w, y, on ? RED : BLACK);
            for (int j = 0; j < 15; j++) p.line(x[j], y, x[j], y + 22, BLACK);
            if (r == null) continue;
            var a = r.plan;
            var e = r.event;
            var neighbour = v().adjacent.get(r.key);
            String incoming = neighbour == null ? "" : displayMinute(neighbour.departure());
            String outgoing = neighbour == null ? "" : displayMinute(neighbour.arrival());
            boolean through = e != null && e.through && r.departure() > 0;
            String[] values = {
                r.in(),
                r.in().isEmpty() ? "" : r.track(),
                "",
                incoming,
                a == null || a.in().isBlank() ? "" : displayMinute(a.arr()),
                through ? "通过" : displayMinute(r.arrival()),
                r.out(),
                r.out().isEmpty() ? "" : r.track(),
                "",
                a == null || a.out().isBlank() ? "" : displayMinute(a.dep()),
                displayMinute(r.departure()),
                outgoing,
                a != null && a.kind() == Kind.STOP ? "" + (a.dep() - a.arr()) / 60000 : "",
                e == null ? "" : e.note
            };
            int ink = r.departure() > 0 ? 0xffcf00cf : r.arrival() > 0 ? RED : BLUE;
            for (int j = 0; j < 14; j++)
                p.text(values[j], x[j] + 3, y + 5, ink, x[j + 1] - x[j] - 5);
            p.hit(
                    58,
                    y,
                    w - 58,
                    22,
                    () -> {
                        selected = r.key;
                        input = r.number();
                        if (d.twice || d.button == 1 || p.mx < 120) reportOptions(p.mx, p.my);
                    });
        }
        p.bevel(w + 1, 283, 16, foot - 283, true);
        p.button("▲", w + 1, 283, 16, 18, () -> wheel(-1));
        p.button("▼", w + 1, foot - 18, 16, 18, () -> wheel(1));
        if (v().journalPage > 0)
            p.button("<", w + 1, 305, 16, 18,
                    () -> d.menu.command("journal_page", "" + (v().journalPage - 1)));
        if (v().journalPage + 1 < v().journalPages)
            p.button(">", w + 1, 327, 16, 18,
                    () -> d.menu.command("journal_page", "" + (v().journalPage + 1)));
        p.edge(4, foot, d.w - 8, 6, GRAY, WHITE);
        int pane = (d.w - 38) / 3;
        List<String> received =
                v().mail.stream()
                        .limit(8)
                        .map(
                                b ->
                                        "["
                                                + displayMinute(b.received)
                                                + "] "
                                                + b.category
                                                + " "
                                                + b.author
                                                + " "
                                                + (b.signed == 0 ? "未签收" : b.signer))
                        .toList();
        messages(15, foot + 10, pane, "与调度台的信息", received);
        messages(29 + pane * 2, foot + 10, pane, "与邻站的信息", v().messages.reversed());
        int x0 = 22 + pane;
        p.group("键盘输入区 · 历史 " + (v().journalPage + 1) + "/" + v().journalPages,
                x0, foot + 10, pane, 135);
        p.text("[HOME]复位  [ESC]撤销", x0 + 8, foot + 31);
        p.text("类型 0 股道 1 预告 2 同意邻站发车 3 到达 4 出发", x0 + 8, foot + 49, BLACK, pane - 12);
        int cur = x0 + 7;
        for (int j = 0; j < 3; j++) {
            int width = j == 0 ? 92 : j == 1 ? 44 : pane - 170;
            int n = j;
            p.text(List.of("车次", "类型", "内容").get(j), cur, foot + 73);
            p.well(cur, foot + 93, width, 21, WHITE);
            p.text(
                    List.of(input, type, text).get(j) + (field == n ? "|" : ""),
                    cur + 3,
                    foot + 97,
                    BLACK,
                    width - 6);
            p.hit(cur, foot + 93, width, 21, () -> field = n);
            cur += width + 10;
        }
    }

    private void messages(int x, int y, int width, String title, List<String> values) {
        p.group(title, x, y, width, 135);
        p.well(x + 3, y + 20, width - 6, 112, WHITE);
        for (int i = 0; i < Math.min(values.size(), 6); i++)
            p.text(values.get(i), x + 6, y + 24 + 17 * i, BLUE, width - 11);
    }

    private void search() {
        var f = d.forms.window("查找列车", 320, 139);
        f.shared = "findTrain";
        f.put("train", input);
        f.focus("train");
        f.confirm =
                () -> {
                    input = TrainNumber.normalize(f.val("train"));
                    for (int i = 0; i < rows.size(); i++) {
                        var r = rows.get(i);
                        if (r.in().equals(input) || r.out().equals(input)) {
                            selected = r.key;
                            scroll = i;
                            f.close();
                            return;
                        }
                    }
                    d.notice("未找到该车次");
                };
        f.paint =
                () -> {
                    p.text("车次：", 26, 51);
                    f.field("train", 87, 46, 198);
                    p.button("查询", 55, 91, 88, 26, f.confirm);
                    p.button("取消", 175, 91, 88, 26, f.cancel);
                };
    }

    private void reportOptions(int x, int y) {
        popup = "report";
        drop(x, y, List.of(REPORTS), s -> report(List.of(REPORTS).indexOf(s)));
    }

    private void report(int mode) {
        requireDuty();
        Row r = mode == 3 ? null : current();
        if (mode != 3 && r == null) throw new IllegalArgumentException("请先选择车次");
        reportWindow(mode, r);
    }

    private String reportVersion(Row r) {
        var conflict = r == null ? null : v().conflicts.get(r.key);
        return (r == null || r.event == null ? 0 : r.event.version) + "/" + (conflict == null ? -1 : conflict.version);
    }

    private void reportWindow(int mode, Row r) {
        var f = d.forms.window(r == null ? "增加新车信息" : REPORTS[mode], 767, 370);
        f.shared = REPORTS[mode];
        f.subject = r == null ? "" : r.key;
        f.sourceRevision = reportVersion(r);
        var a = r == null ? null : r.plan;
        String now = displaySecond(v().time);
        f.put("in", r == null ? input : r.in());
        f.put("out", r == null ? input : r.out());
        f.put("track", r == null ? "" : r.track());
        f.put(
                "arr",
                r != null && r.arrival() != 0
                        ? displaySecond(r.arrival())
                        : mode == 0 || mode == 2 ? now : "");
        f.put(
                "dep",
                r != null && r.departure() != 0
                        ? displaySecond(r.departure())
                        : mode == 1 || mode == 2 ? now : "");
        f.put("note", r == null || r.event == null ? "" : r.event.note);
        var centre = r == null ? null : v().conflicts.get(r.key);
        if (r != null) f.flags.add("send");
        f.confirm =
                () -> {
                    var notes = new ArrayList<String>();
                    if (!f.val("note").isBlank()) notes.add(f.val("note").strip());
                    if (!f.val("shunt").isBlank()) notes.add("调车" + f.val("shunt").strip() + "分");
                    if (!f.val("reason").isBlank()) notes.add(f.val("reason").strip());
                    if (!f.val("engine").isBlank()) notes.add("机车" + f.val("engine").strip());
                    d.menu.command(
                            "report",
                            r == null ? "" : r.key,
                            f.val("in"),
                            f.val("out"),
                            f.val("track"),
                            f.val("arr"),
                            f.val("dep"),
                            String.join(" ", notes),
                            "" + f.flags.contains("send"),
                            Long.toString(r == null || r.event == null ? 0 : r.event.version),
                            Long.toString(centre == null ? -1 : centre.version));
                    f.close();
                };
        f.paint =
                () -> {
                    f.read(v().name, 32, 48, 77);
                    p.button(
                            "到达(F7)", 119, 48, 75, 22, () -> f.put("arr", displaySecond(v().time)));
                    p.button(
                            "出发(F8)", 203, 48, 75, 22, () -> f.put("dep", displaySecond(v().time)));
                    p.button(
                            "通过(F9)",
                            284,
                            48,
                            75,
                            22,
                            () -> {
                                f.put("arr", displaySecond(v().time));
                                f.put("dep", f.val("arr"));
                            });
                    p.button(r == null ? "添加(F5)" : "上报", 431, 42, 93, 38, f.confirm);
                    f.check("send", "上报调度所", 542, 54, 129);
                    p.group(centre == null ? "车次到发报点" : "核对中心记录 " + centre.in + " " + centre.track
                            + " 到 " + displaySecond(centre.arrived) + " 开 " + displaySecond(centre.departed)
                            + " " + centre.note, 30, 84, 707, 152);
                    for (int i = 0; i < 2; i++) {
                        String[] labels =
                                i == 0
                                        ? new String[] {
                                            "到达车次", "到达股道", "同意邻站发车", "邻站发车", "计划到达", "实际到达"
                                        }
                                        : new String[] {
                                            "出发车次", "出发股道", "邻站同意发车", "邻站到达", "计划出发", "实际出发"
                                        };
                        int y = 102 + i * 69;
                        int[] xx = {43, 130, 213, 314, 449, 588};
                        for (int j = 0; j < 6; j++) p.text(labels[j], xx[j], y);
                        f.field(i == 0 ? "in" : "out", xx[0], y + 25, 79);
                        f.field("track", xx[1], y + 25, 62);
                        f.read("", xx[2], y + 25, 82);
                        var other = r == null ? null : v().adjacent.get(r.key);
                        f.read(
                                other == null
                                        ? ""
                                        : displaySecond(
                                                i == 0 ? other.departure() : other.arrival()),
                                xx[3],
                                y + 25,
                                129);
                        f.read(
                                a == null ? "" : displaySecond(i == 0 ? a.arr() : a.dep()),
                                xx[4],
                                y + 25,
                                129);
                        f.field(i == 0 ? "arr" : "dep", xx[5], y + 25, 132);
                    }
                    p.line(42, 162, 724, 162, BLACK);
                    p.text("本务机调车时分：", 27, 255);
                    f.field("shunt", 139, 249, 80);
                    p.text("列车停车超时原因：", 228, 255);
                    f.field("reason", 356, 249, 149);
                    p.text("记事：", 27, 287);
                    f.field("note", 78, 281, 199);
                    p.text("机车号码：", 291, 287);
                    f.field("engine", 375, 281, 117);
                };
    }

    private void statement(String name) {
        requireDuty();
        var f = d.forms.window(name, 450, 224);
        f.shared = name;
        f.put("number", input);
        f.confirm =
                () -> {
                    d.menu.command(
                            "statement", name, f.val("number"), f.val("track"), f.val("content"));
                    f.close();
                };
        f.paint =
                () -> {
                    p.text(name.equals("速报表") ? "车次：" : "车种：", 20, 51);
                    f.field("number", 90, 46, 128);
                    p.text("股道：", 237, 51);
                    f.field("track", 296, 46, 123);
                    p.text("内容：", 20, 95);
                    f.area("content", 90, 89, 329, 72);
                    p.button("上报", 132, 178, 78, 25, f.confirm);
                    p.button("关闭", 241, 178, 78, 25, f.cancel);
                };
    }

    private void neighbour(int action) {
        if (action == 2 || action == 3) {
            report(action - 2);
            return;
        }
        requireDuty();
        var targets = d.menu.network.neighbours;
        if (targets.isEmpty()) throw new IllegalArgumentException("没有可用邻站");
        var f = d.forms.window(ACTIONS[action], 328, 169);
        f.shared = ACTIONS[action];
        f.put("way", targets.keySet().iterator().next());
        f.put("train", input);
        f.confirm =
                () -> {
                    d.menu.command(
                            "neighbour",
                            Optional.ofNullable(targets.get(f.val("way")))
                                    .orElseThrow(() -> new IllegalArgumentException("请重新选择邻站")).toString(),
                            f.val("train"),
                            ACTIONS[action] + " " + text);
                    f.close();
                };
        f.paint =
                () -> {
                    p.text("车次：", 25, 45);
                    f.field("train", 94, 40, 195);
                    p.text("方向：", 25, 83);
                    f.combo("way", 94, 78, 195, List.copyOf(targets.keySet()));
                    f.pair(62, 121, 83, 41);
                };
    }

    private void reset() {
        field = scroll = 0;
        selected = input = type = text = "";
    }

    boolean character(int c) {
        if (maintenance) return false;
        if (!journal) return surface.character(c);
        if (!Character.isISOControl(c)) {
            if (field == 0 && input.length() < 10 && TrainNumber.accepts(c))
                input += (char) Character.toUpperCase(c);
            else if (field == 1 && Character.isDigit(c)) type = "" + (char) c;
            else if (field == 2 && text.length() < 60) text += (char) c;
        }
        return true;
    }

    private String erase(String s) {
        return s.isEmpty() ? s : s.substring(0, s.length() - 1);
    }

    boolean key(int code) {
        if (!maintenance && !journal && surface.key(code)) return true;
        d.safe(
                () -> {
                    if (code == GLFW_KEY_ESCAPE) {
                        if (journal && (!selected.isEmpty() || !input.isEmpty())) reset();
                        else d.player.closeContainer();
                    } else if (maintenance) return;
                    else if (code >= GLFW_KEY_F4 && code <= GLFW_KEY_F6)
                        receive(code - GLFW_KEY_F4);
                    else if (journal) {
                        if (code >= GLFW_KEY_F7 && code <= GLFW_KEY_F9) report(code - GLFW_KEY_F7);
                        if (code >= GLFW_KEY_F1 && code <= GLFW_KEY_F3)
                            neighbour(code - GLFW_KEY_F1);
                        if (code == GLFW_KEY_HOME) reset();
                        if (code == GLFW_KEY_TAB) field = (field + 1) % 3;
                        if (code == GLFW_KEY_BACKSPACE) {
                            if (field == 0) input = erase(input);
                            else if (field == 1) type = erase(type);
                            else text = erase(text);
                        }
                        if (code == GLFW_KEY_ENTER) {
                            var found =
                                    rows.stream()
                                            .filter(
                                                    r ->
                                                            r.in().equals(input)
                                                                    || r.out().equals(input))
                                            .findFirst();
                            if (found.isEmpty()) {
                                report(3);
                                return;
                            }
                            selected = found.get().key;
                            scroll = rows.indexOf(found.get());
                            if (type.equals("1") || type.equals("2"))
                                neighbour(Integer.parseInt(type) - 1);
                            else if (type.equals("3") || type.equals("4") || type.equals("0")) {
                                report(type.equals("4") ? 1 : 0);
                                if (!text.isBlank())
                                    d.forms.dialog.put(
                                            type.equals("0")
                                                    ? "track"
                                                    : type.equals("3") ? "arr" : "dep",
                                            text);
                            }
                        }
                    }
                });
        return true;
    }

    private void maintain() {
        int w = d.w, h = d.h;
        p.title(3, 3, w - 6, "DMIS 系统维护  -  " + v().machine);
        p.captionButton(w - 21, 5, 2, d.player::closeContainer);
        menu(
                "系统(S)",
                6,
                () ->
                        drop(
                                6,
                                42,
                                List.of("重新登录", "机柜名称", "备份", "恢复", "退出"),
                                s -> {
                                    switch (s) {
                                        case "重新登录" -> d.forms.serviceLogin();
                                        case "机柜名称" -> {
                                            var f = d.forms.window("机柜名称", 368, 146);
                                            f.put("name", v().machine);
                                            f.confirm =
                                                    () -> {
                                                        d.menu.command("rename", f.val("name"));
                                                        f.close();
                                                    };
                                            f.paint =
                                                    () -> {
                                                        f.field("name", 23, 49, 319);
                                                        f.pair(89, 96, 80, 29);
                                                    };
                                        }
                                        case "备份" -> backup();
                                        case "恢复" -> restore();
                                        default -> d.player.closeContainer();
                                    }
                                }));
        menu("用户管理(U)", 95, this::users);
        menu("基本图(T)", 209, this::activate);
        p.edge(5, 44, w - 10, 38, GRAY, WHITE);
        p.text("DMIS 中心系统     " + (v().running ? "运行中" : "已停止"), 14, 57, v().running ? TEAL : RED);
        p.button(v().running ? "停止" : "启动", 280, 51, 80, 24, () -> d.menu.command("power"));
        p.button("备份", 368, 51, 80, 24, this::backup);
        p.button("恢复", 456, 51, 80, 24, v().backup && !v().running ? this::restore : null);
        p.text("铁路时间  " + stamp(v().time, "yyyy-MM-dd HH:mm:ss"), w - 301, 57);
        int left = w / 2;
        p.group("运行图文件", 9, 91, left - 18, 310);
        p.well(20, 116, left - 40, 238, WHITE);
        var versions = new ArrayList<>(v().versions.entrySet());
        int maxVersionScroll = Math.max(0, versions.size() - 10);
        versionScroll = Math.clamp(versionScroll, 0, maxVersionScroll);
        int versionBar = maxVersionScroll > 0 ? 18 : 0;
        for (int i = versionScroll; i < Math.min(versions.size(), versionScroll + 10); i++) {
            var e = versions.get(i);
            int y = 119 + (i - versionScroll) * 22;
            boolean chosen = version.equals(e.getKey());
            if (chosen) p.fill(22, y, left - 44 - versionBar, 22, NAVY);
            p.text(
                    e.getKey().substring(0, 8) + "   " + e.getValue(),
                    26,
                    y + 4,
                    chosen ? WHITE : BLACK,
                    left - 56 - versionBar);
            p.hit(
                    22,
                    y,
                    left - 44 - versionBar,
                    22,
                    () -> {
                        version = e.getKey();
                        if (d.twice) activate();
                    });
        }
        if (maxVersionScroll > 0) {
            int bx = left - 38;
            p.button("▲", bx, 117, 16, 18, () -> versionScroll = Math.max(0, versionScroll - 1));
            p.button(
                    "▼",
                    bx,
                    335,
                    16,
                    18,
                    () -> versionScroll = Math.min(maxVersionScroll, versionScroll + 1));
        }
        p.button("启用", left - 112, 365, 92, 24, this::activate);
        p.group("车站终端", left + 4, 91, left - 15, 310);
        p.well(left + 15, 116, left - 38, 238, WHITE);
        var terminals = v().terminals;
        int maxTerminalScroll = Math.max(0, terminals.size() - 10);
        terminalScroll = Math.clamp(terminalScroll, 0, maxTerminalScroll);
        int terminalBar = maxTerminalScroll > 0 ? 18 : 0;
        for (int i = terminalScroll; i < Math.min(terminals.size(), terminalScroll + 10); i++) {
            var station = terminals.get(i);
            int y = 119 + (i - terminalScroll) * 22;
            boolean chosen = station.id().equals(terminalSelected);
            if (chosen) p.fill(left + 17, y, left - 42 - terminalBar, 22, NAVY);
            p.text(
                    station.label(),
                    left + 21,
                    y + 4,
                    chosen ? WHITE : BLACK,
                    left - 51 - terminalBar);
            p.hit(left + 17, y, left - 42 - terminalBar, 22, () -> terminalSelected = station.id());
        }
        if (maxTerminalScroll > 0) {
            int bx = w - 40;
            p.button("▲", bx, 117, 16, 18, () -> terminalScroll = Math.max(0, terminalScroll - 1));
            p.button(
                    "▼",
                    bx,
                    335,
                    16,
                    18,
                    () -> terminalScroll = Math.min(maxTerminalScroll, terminalScroll + 1));
        }
        var chosenTerminal =
                terminals.stream()
                        .filter(t -> t.id().equals(terminalSelected))
                        .findFirst()
                        .orElse(null);
        p.button(
                "移除脱机",
                w - 115,
                365,
                92,
                24,
                chosenTerminal != null && !chosenTerminal.online()
                        ? () ->
                                d.forms.message(
                                        "移除脱机终端",
                                        "只移除登记，终端资料保留，重接原站恢复。确认移除？",
                                        () -> {
                                            d.menu.command(
                                                    "remove_terminal",
                                                    chosenTerminal.id().toString());
                                            terminalSelected = null;
                                        })
                        : null);
        p.group("系统日志", 9, 411, w - 18, h - 422);
        p.well(20, 435, w - 40, h - 463, WHITE);
        int auditVisible = Math.max(1, (h - 492) / 20);
        int maxAuditScroll = Math.max(0, v().audit.size() - auditVisible);
        scroll = Math.clamp(scroll, 0, maxAuditScroll);
        int auditBar = maxAuditScroll > 0 ? 18 : 0;
        int y = 442;
        for (int i = v().audit.size() - 1 - scroll; i >= 0 && y < h - 50; i--) {
            String log = v().audit.get(i);
            int space = log.indexOf(' ');
            if (space > 0 && log.substring(0, space).matches("[0-9]{13}"))
                log =
                        stamp(Long.parseLong(log.substring(0, space)), "yyyy-MM-dd HH:mm:ss")
                                + log.substring(space);
            p.text(log, 26, y, BLACK, w - 60 - auditBar);
            y += 20;
        }
        if (maxAuditScroll > 0) {
            int bx = w - 38;
            p.button("▲", bx, 436, 16, 18, () -> scroll = Math.max(0, scroll - 1));
            p.button("▼", bx, h - 47, 16, 18, () -> scroll = Math.min(maxAuditScroll, scroll + 1));
        }
    }

    private void backup() {
        d.forms.message("备份", "备份当前中心数据库？", () -> d.menu.command("backup"));
    }

    private void restore() {
        d.forms.message("恢复", "恢复备份将替换当前数据库，确认恢复？", () -> d.menu.command("restore"));
    }

    private void activate() {
        if (!v().versions.containsKey(version)) {
            d.notice("请先选择基本图");
            return;
        }
        var f = d.forms.window("启用基本图", 422, 188);
        f.put("date", v().today);
        var id = version;
        f.confirm =
                () -> {
                    d.menu.command("activate", id, f.val("date"));
                    f.close();
                };
        f.paint =
                () -> {
                    p.text(v().versions.get(id), 22, 47, BLACK, 376);
                    p.text("启用日期", 26, 90);
                    f.field("date", 121, 85, 237);
                    f.pair(106, 137, 87, 39);
                };
    }

    private void users() {
        var f = d.forms.window("用户管理", 403, 202);
        var labels = List.of("系统管理员", "编图员", "车站值班员", "行车调度员", "复示席");
        var roles = List.of("admin", "publish", "station", "dispatch", "view");
        f.put("role", labels.get(2));
        f.put("user", d.player.getScoreboardName());
        Consumer<String> change =
                op -> {
                    d.menu.command(op, f.val("user"), roles.get(labels.indexOf(f.val("role"))));
                    f.close();
                };
        f.confirm = () -> change.accept("grant");
        f.paint =
                () -> {
                    p.text("用户代号", 34, 54);
                    f.combo("user", 130, 49, 222, v().staff);
                    p.text("岗位", 34, 97);
                    f.combo("role", 130, 92, 222, labels);
                    p.button("授权", 51, 149, 79, 25, f.confirm);
                    p.button("撤销", 161, 149, 79, 25, () -> change.accept("revoke"));
                    p.button("关闭", 271, 149, 79, 25, f.cancel);
                };
    }
}
