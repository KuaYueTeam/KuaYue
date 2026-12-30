package cn.kycraft.kuayue.content.scheduling.dmis.client;

import cn.kycraft.kuayue.client.ui.ComputerWorkspace;
import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import static org.lwjgl.glfw.GLFW.*;

import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.content.scheduling.dmis.*;
import cn.kycraft.kuayue.dispatch.client.StationMonitorClient;
import cn.kycraft.kuayue.spi.ui.ClientUiHooks;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;

import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.*;
import java.util.function.*;

@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class DispatchDesk {
    final DmisMenu menu;
    final Player player;
    final DeskPaint p = new DeskPaint("dmis");
    final Graph chart = new Graph(this);
    final DeskMenus menus = new DeskMenus(this);
    final Forms forms = new Forms(this);
    final UIElement root =
            new cn.kycraft.kuayue.client.ui.SupersampledPanel("dmis").setFocusable(true);
    private final UIElement desktop = new UIElement();
    private UIElement live;
    DispatchPlan book;
    StationDesk stationDesk;
    private boolean shiftPrompt;
    int w, h, ox, oy, button;
    boolean minimized, restored;
    int wx = 40, wy = 60, ww, wh;
    float scale;
    String message = "";
    long noticeUntil, started = System.currentTimeMillis(), lastClick;
    int lastX, lastY;
    boolean twice;
    Consumer<Boolean> drag;
    boolean adjusting;

    DispatchDesk(DmisMenu menu, Player p) {
        this.menu = menu;
        player = p;
    }

    @SubscribeEvent
    public static void register(FMLClientSetupEvent event) {
        ClientUiHooks.register(DmisMenu.class, (m, p) -> new DispatchDesk(m, p).build());
    }

    ModularUI build() {
        desktop.layout(l -> l.widthPercent(100).heightPercent(100));
        // STPC can show the journal before its station diagram arrives. The diagram
        // subscribes independently once it has something to restore into.
        cn.kycraft.kuayue.spi.ui.SharedPanel.bind(player, desktop,
                () -> stationDesk != null && stationDesk.surface != null && stationDesk.surface.ready(),
                () -> {
                    var view = new net.minecraft.nbt.CompoundTag();
                    stationDesk.surface.presentation(view, false);
                    return view;
                }, view -> stationDesk.surface.presentation(view, true));
        Runnable changed = cn.kycraft.kuayue.spi.ui.SharedPanel.bind(player, desktop,
                () -> book != null && menu.network != null && !menu.network.selecting && !monitorOnly()
                        && (menu.network.mode.equals("DMIS") || stationDesk != null), () -> {
            var v = new net.minecraft.nbt.CompoundTag();
            v.putBoolean("minimized", minimized);
            v.putBoolean("restored", restored);
            v.putInt("wx", wx);
            v.putInt("wy", wy);
            v.putInt("ww", ww);
            v.putInt("wh", wh);
            v.putDouble("chart.scale", chart.scale);
            v.putDouble("chart.spacing", chart.spacing);
            v.putInt("chart.origin", chart.origin);
            v.putInt("chart.scroll", chart.scroll);
            v.putInt("chart.toolPage", chart.toolPage);
            v.putInt("chart.direction", chart.direction);
            v.putInt("chart.kind", chart.kind);
            forms.presentation(v, false);
            if (stationDesk == null) menus.chartMenu(v, false);
            v.putBoolean("live", live != null);
            if (stationDesk == null) chart.presentation(v, false);
            if (stationDesk != null) stationDesk.presentation(v, false);
            return v;
        }, v -> {
            minimized = v.getBoolean("minimized");
            restored = v.getBoolean("restored");
            wx = Math.clamp(v.getInt("wx"), 0, 32767);
            wy = Math.clamp(v.getInt("wy"), 0, 32767);
            ww = Math.clamp(v.getInt("ww"), 0, 32767);
            wh = Math.clamp(v.getInt("wh"), 0, 32767);
            chart.scale = Math.clamp(v.getDouble("chart.scale"), 0.1, 12);
            chart.spacing = Math.clamp(v.getDouble("chart.spacing"), 12, 512);
            chart.origin = Math.clamp(v.getInt("chart.origin"), -10000000, 10000000);
            chart.scroll = Math.clamp(v.getInt("chart.scroll"), 0, 1000000);
            chart.toolPage = Math.clamp(v.getInt("chart.toolPage"), 0, 4);
            chart.direction = Math.clamp(v.getInt("chart.direction"), 0, 2);
            chart.kind = Math.clamp(v.getInt("chart.kind"), 0, 2);
            if (stationDesk == null) chart.presentation(v, true);
            if (stationDesk != null) stationDesk.presentation(v, true);
            forms.presentation(v, true);
            if (stationDesk == null && !forms.open()) menus.chartMenu(v, true);
            if (v.getBoolean("live")) showMonitor();
            else if (live != null) leaveMonitor();
        });
        desktop.addChild(root);
        root.setId("dmis_desk");
        root.layout(l -> l.widthPercent(100).heightPercent(100));
        root.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    root.focus();
                    pointer(e);
                    press(e.button);
                    e.stopPropagation();
                });
        root.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    pointer(e);
                    release();
                    e.stopPropagation();
                });
        root.addEventListener(
                UIEvents.MOUSE_MOVE,
                e -> {
                    pointer(e);
                    int before = menus.openBranch();
                    move();
                    if (before != menus.openBranch()) changed.run();
                });
        root.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    pointer(e);
                    safe(() -> wheel(e.deltaY > 0 ? -1 : 1, e.isShiftDown(), e.isCtrlDown()));
                    e.stopPropagation();
                });
        root.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (key(e.keyCode, e.modifiers)) e.stopImmediatePropagation();
                },
                true);
        root.addEventListener(
                UIEvents.CHAR_TYPED,
                e -> {
                    if (forms.open()) {
                        forms.character(e.codePoint);
                        e.stopImmediatePropagation();
                    } else if (stationDesk != null && stationDesk.character(e.codePoint))
                        e.stopImmediatePropagation();
                },
                true);
        root.addEventListener(
                UIEvents.TICK,
                e -> {
                    if (live == null && !root.isFocused()) root.focus();
                    if (live == null && monitorOnly()) showMonitor();
                    if (stationDesk != null) stationDesk.tick();
                });
        root.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, width, height, tick) -> {
                                    int sw = (int) width, sh = (int) height;
                                    var frame = DeskPaint.frame(sw, sh);
                                    var mon = frame.monitor();
                                    mon.draw(g);
                                    scale = mon.scale();
                                    ox = mon.x();
                                    oy = mon.y();
                                    g.pose().pushPose();
                                    g.pose().translate(ox, oy, 0);
                                    g.pose().scale(scale, scale, 1);
                                    p.begin(g);
                                    p.clip(0, 0, frame.width(), frame.height());
                                    render(frame.width(), frame.height());
                                    p.unclip();
                                    g.pose().popPose();
                                }));
        var ui =
                new ComputerWorkspace(UI.of(desktop, List.of(), s -> s), player)
                        .shouldCloseOnEsc(false)
                        .shouldCloseOnKeyInventory(false);
        ui.setAllowDebugMode(false);
        return ui;
    }

    private boolean monitorOnly() {
        return menu.network != null && menu.network.mode.equals("MONITOR");
    }

    void showMonitor() {
        if (live != null) return;
        menus.close();
        release();
        var back = monitorOnly()
                ? new StationMonitorClient.Back("退出调监", player::closeContainer)
                : new StationMonitorClient.Back("切换到运行图", this::leaveMonitor);
        live = StationMonitorClient.view(player, back);
        root.setDisplay(false);
        desktop.addChild(live);
    }

    private void leaveMonitor() {
        desktop.removeChild(live);
        live = null;
        root.setDisplay(true);
        root.focus();
    }

    private void pointer(UIEvent e) {
        if (scale <= 0) return;
        p.mx = (int) ((e.x - ox) / scale);
        p.my = (int) ((e.y - oy) / scale);
    }

    private List<String> names = List.of(), tracks = List.of();

    List<String> names() {
        return names;
    }

    List<String> rows() {
        return names;
    }

    List<String> receivers() {
        return names;
    }

    List<String> trackNames() {
        return tracks;
    }

    int firstStation() {
        return 0;
    }

    int currentMinute() {
        return menu.network == null ? 0 : minuteOf(menu.network.time);
    }

    String date(int minute) {
        return java.time.LocalDate.parse(book.date)
                .plusDays(Math.floorDiv(minute, 1440))
                .format(java.time.format.DateTimeFormatter.ofPattern("MM/dd/yyyy"));
    }

    int minuteOf(long time) {
        return (int)
                Math.floorDiv(
                        time
                                - java.time.LocalDate.parse(book.date)
                                        .atStartOfDay(cn.kycraft.kuayue.time.RailwayClock.ZONE)
                                        .toInstant()
                                        .toEpochMilli(),
                        60000L);
    }

    static String stamp(long time, String format) {
        if (time == 0) return "";
        return java.time.Instant.ofEpochMilli(time)
                .atZone(cn.kycraft.kuayue.time.RailwayClock.ZONE)
                .format(java.time.format.DateTimeFormatter.ofPattern(format));
    }

    void render(int width, int height) {
        if (!menu.radioMessage.isBlank()) {
            notice(menu.radioMessage);
            menu.radioMessage = "";
        }
        if (book != menu.plan
                && menu.plan != null
                && !forms.open()
                && drag == null
                && menu.pending == 0) {
            boolean initial =
                    book == null
                            || !book.date.equals(menu.plan.date)
                            || !book.sites.equals(menu.plan.sites);
            book = menu.plan;
            names = book.names();
            tracks =
                    book.online()
                            ? book.sites.stream()
                                    .flatMap(site -> site.tracks().stream())
                                    .distinct()
                                    .toList()
                            : List.of();
            chart.bind(initial);
        }
        if (book == null) {
            p.fill(0, 0, width, height, FACE);
            p.center("正在读取运行图…", 0, height / 2, width, 24, BLACK);
            return;
        }
        w = width;
        h = height;
        if (book.online()
                && !shiftPrompt
                && !menu.network.readOnly
                && menu.network.duty.isEmpty()) {
            shiftPrompt = true;
            forms.shift();
        }
        if (menu.network != null && menu.network.selecting) {
            p.fill(0, 0, w, h, GRAY);
            if (!forms.open()) {
                switch (menu.network.mode) {
                    case "DMIS" -> forms.shift();
                    case "STPC" -> forms.stationLogin();
                    default -> forms.serviceLogin();
                }
                forms.dialog.cancel = player::closeContainer;
            }
        } else if (menu.network != null && !menu.network.mode.equals("DMIS")) {
            if (stationDesk == null) stationDesk = new StationDesk(this);
            stationDesk.paint();
        } else {
            p.bevel(0, 0, w, h, false);
            p.fill(4, 4, w - 8, 18, NAVY);
            p.icon(5, 5, 16);
            String title =
                    "* - ["
                            + book.section
                            + "]["
                            + book.date
                            + " 第"
                            + (book.shift == 0 ? "一" : "二")
                            + "班][调度员 "
                            + book.operator
                            + (book.shadow.isEmpty() ? "" : " 跟班 " + book.shadow)
                            + "]";
            p.text(title, 25, 6, WHITE);
            p.captionButton(w - 56, 6, 0, () -> minimized = true);
            p.captionButton(w - 40, 6, 1, this::restore);
            p.captionButton(w - 21, 6, 2, () -> action("退出"));
            p.hit(
                    4,
                    4,
                    w - 63,
                    18,
                    () -> {
                        if (twice) restore();
                    });
            if (restored || minimized) {
                p.fill(4, 42, w - 8, h - 67, 0xff808080);
                if (minimized) {
                    p.bevel(5, h - 50, 180, 24, false);
                    p.title(7, h - 48, 176, "阶段计划");
                    p.captionButton(147, h - 46, 3, () -> minimized = false);
                    p.captionButton(
                            164,
                            h - 46,
                            1,
                            () -> {
                                restored = minimized = false;
                            });
                } else {
                    ww = Math.clamp(ww, 1045, w - 10);
                    wh = Math.clamp(wh, 350, h - 73);
                    wx = Math.clamp(wx, 4, w - ww - 4);
                    wy = Math.clamp(wy, 42, h - wh - 25);
                    p.bevel(wx, wy, ww, wh, false);
                    p.title(wx + 3, wy + 3, ww - 6, "阶段计划");
                    p.captionButton(wx + ww - 38, wy + 5, 0, () -> minimized = true);
                    p.captionButton(wx + ww - 21, wy + 5, 1, this::restore);
                    p.hit(
                            wx + 3,
                            wy + 3,
                            ww - 43,
                            18,
                            () -> {
                                if (twice) {
                                    restore();
                                    return;
                                }
                                int a = wx - p.mx, b = wy - p.my;
                                drag =
                                        end -> {
                                            wx = p.mx + a;
                                            wy = p.my + b;
                                        };
                            });
                    chart.draw(wx + 4, wy + 22, ww - 8, wh - 27);
                    p.hit(
                            wx + ww - 12,
                            wy + wh - 12,
                            12,
                            12,
                            () ->
                                    drag =
                                            end -> {
                                                ww = p.mx - wx + 5;
                                                wh = p.my - wy + 5;
                                            });
                }
            } else chart.draw(4, 42, w - 8, h - 69);
            menus.bar();
            status();
        }
        if (forms.open()) {
            p.clearHits();
            forms.dialog.draw();
        }
        menus.popup();
        String alarm = menu.network == null ? "" : menu.network.alarm;
        if (!menu.error.isBlank() || System.currentTimeMillis() < noticeUntil || !alarm.isBlank()) {
            String msg = !menu.error.isBlank() ? menu.error : System.currentTimeMillis() < noticeUntil ? message : alarm;
            int len = Math.min(w - 20, p.width(msg) + 22);
            p.fill(7, h - 48, len, 20, 0xffffffd8);
            p.box(7, h - 48, len, 20, BLACK);
            p.center(msg, 7, h - 48, len, 20, BLACK);
        }
    }

    void restore() {
        if (ww == 0) {
            ww = (int) (w * .8);
            wh = (int) (h * .78);
        }
        restored = !restored;
        minimized = false;
    }

    private void status() {
        int y = h - 21;
        String clock = stamp(menu.network.time, "yyyy年M月d日 HH:mm:ss");
        String[] fields = {
            "调度员",
            "手动调整状态",
            chart.state(),
            menu.pending > 0
                    ? "保存中"
                    : menu.network != null && menu.network.readOnly ? "复示" : "中心计划",
            clock,
            chart.selection()
        };
        int[] sizes = {60, 130, 74, 72, 166, w - 521};
        int x = 4;
        for (int i = 0; i < fields.length; i++) {
            p.edge(x, y, sizes[i], 17, GRAY, WHITE);
            p.text(fields[i], x + 2, y + 3, BLACK, sizes[i] - 4);
            x += sizes[i] + 2;
        }
        for (int i = 0; i < 3; i++) p.line(w - 17 + 4 * i, h - 5, w - 5, h - 17 + 4 * i, GRAY);
    }

    void press(int which) {
        if (book == null) return;
        button = which;
        p.down = true;
        drag = null;
        long now = System.currentTimeMillis();
        twice =
                now - lastClick < 340
                        && Math.abs(p.mx - lastX) < 5
                        && Math.abs(p.my - lastY) < 5
                        && which == 0;
        lastClick = now;
        lastX = p.mx;
        lastY = p.my;
        safe(
                () -> {
                    if (menus.click()) return;
                    if (forms.open()) {
                        forms.click();
                        return;
                    }
                    if (p.click(p.mx, p.my) || stationDesk != null) return;
                    if (!minimized) chart.press();
                });
    }

    void move() {
        if (book == null) return;
        if (drag != null && p.down) safe(() -> drag.accept(false));
        else menus.move();
    }

    void release() {
        if (drag != null) safe(() -> drag.accept(true));
        p.down = false;
        drag = null;
    }

    void wheel(int n, boolean shift, boolean ctrl) {
        if (book == null) return;
        if (menus.active()) {
            menus.wheel(n);
            return;
        }
        if (forms.open()) {
            forms.wheel(n);
            return;
        }
        if (stationDesk != null) stationDesk.wheel(n);
        else if (ctrl) chart.zoom(n < 0 ? 1.25 : .8);
        else if (shift || p.my <= chart.top) chart.scrollX(n * 30);
        else chart.scrollY(70 * n);
    }

    boolean key(int code, int mods) {
        if (code == GLFW_KEY_R && (mods & GLFW_MOD_CONTROL) != 0 && !forms.open()
                && !menu.error.isBlank()) {
            menu.reload();
            return true;
        }
        if (book == null) return false;
        if (stationDesk != null && !forms.open() && !menus.active()) return stationDesk.key(code);
        if (code == GLFW_KEY_ESCAPE) {
            if (menus.active()) menus.close();
            else if (forms.open()) forms.cancel();
            else if (!chart.escape()) action("退出");
            return true;
        }
        if (forms.open()) {
            safe(() -> forms.key(code, mods));
            return true;
        }
        String item =
                switch (code) {
                    case GLFW_KEY_F2 -> "计划线";
                    case GLFW_KEY_F3 -> "调度命令";
                    case GLFW_KEY_F4 -> "自动调整";
                    case GLFW_KEY_F5 -> "图定计划";
                    case GLFW_KEY_F7 -> "车次场次管理";
                    case GLFW_KEY_F8 -> "列车优先级";
                    case GLFW_KEY_F9 -> "到开变通过";
                    case GLFW_KEY_F10 -> "站场图";
                    case GLFW_KEY_F11 -> "收计划";
                    case GLFW_KEY_F12 -> "发邻台";
                    case GLFW_KEY_DELETE -> "删除线";
                    case GLFW_KEY_BACKSPACE -> "调整回退";
                    case GLFW_KEY_F -> (mods & GLFW_MOD_CONTROL) != 0 ? "查找列车" : null;
                    case GLFW_KEY_Z -> (mods & GLFW_MOD_CONTROL) != 0 ? "撤销删除" : null;
                    default -> null;
                };
        if (item != null) {
            action(item);
            return true;
        }
        if (code == GLFW_KEY_LEFT || code == GLFW_KEY_RIGHT)
            chart.scrollX(code == GLFW_KEY_LEFT ? -30 : 30);
        if (code == GLFW_KEY_UP || code == GLFW_KEY_DOWN)
            chart.scrollY(code == GLFW_KEY_UP ? -47 : 47);
        return true;
    }

    void action(String op) {
        menus.close();
        safe(
                () -> {
                    if (chart.draft != null && !Set.of("结束画线", "放大", "缩小", "退出").contains(op)) {
                        notice("请先结束画线");
                        return;
                    }
                    if (!chart.action(op)) forms.show(op);
                });
    }

    void safe(Runnable f) {
        try {
            f.run();
        } catch (IllegalArgumentException ex) {
            notice(ex.getMessage());
        }
    }

    void notice(String msg) {
        message = Objects.toString(msg, "输入错误");
        noticeUntil = System.currentTimeMillis() + 3600;
    }

    void save() {
        if (menu.plan != book) {
            notice("运行图已更新，请重新核对");
            return;
        }
        menu.save(player, adjusting);
        adjusting = false;
    }

    boolean flag(String key) {
        if (key.equals("自动接受车站报点") && menu.network != null) return menu.network.automatic;
        return book.options.contains(key);
    }

    void set(String key, boolean value) {
        if (value) book.options.add(key);
        else book.options.remove(key);
    }

    void toggle(String key) {
        if (key.equals("自动接受车站报点") && menu.network != null) {
            menu.command("acceptance", Boolean.toString(!flag(key)));
            return;
        }
        set(key, !flag(key));
        save();
    }

    void checkpoint() {
        adjusting = true;
    }

    void back() {
        if (menu.plan != book || menu.pending != 0) throw new IllegalArgumentException("请等待运行图更新");
        menu.command("undo");
    }
}
