package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;
import static cn.kycraft.kuayue.interlocking.design.RelayPlan.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** A read-only LDLib drawing backed by the same instance and contact addresses as the plant. */
final class RelayDrawing extends UIElement {
    private static final int INK = 0xff183249,
            FAINT = 0xff697d86,
            PAPER = 0xfff5f4ec,
            WHITE = 0xffedf5f5,
            BLUE = 0xff176185,
            ORANGE = 0xffb84321;
    private final Player player;
    RelayPlan plan;
    private InterlockingProject p;
    private CompoundTag last, status = new CompoundTag();
    private BitSet installed, up;
    private record Panel(Map<String, Integer> levels, Map<String, Long> starts) {
        static final Panel EMPTY = new Panel(Map.of(), Map.of());
    }

    private final Td5Renderer panelRenderer = new Td5Renderer();
    private final Map<Integer, Panel> lights = new HashMap<>();

    private boolean live() {
        return mode.equals("tester") || mode.equals("frame");
    }
    private String name = "", selected = "", mode = "", error = "", hover = "";
    private Page focus;
    private int page, scroll, board, ticks;
    private int width, height, left;
    private float zoom = 1, dx, dy, mx, my, px, py;
    private boolean moving, stale;
    private String operation = "";
    private int lastValid, operationUntil;
    private GuiGraphics g;

    private record Hit(float x, float y, float w, float h, Runnable action) {}

    private final List<Hit> hits = new ArrayList<>();

    static ModularUI build(Player player) {
        return ModularUI.of(UI.of(new RelayDrawing(player), List.of(), s -> s), player);
    }

    private RelayDrawing(Player player) {
        this.player = player;
        layout(l -> l.widthPercent(100).heightPercent(100));
        style(
                s ->
                        s.backgroundTexture(
                                (graphics, mouseX, mouseY, x, y, w, h, t) -> {
                                    width = (int) w;
                                    height = (int) h;
                                    left = Math.min(192, width / 4);
                                    mx = mouseX - x;
                                    my = mouseY - y;
                                    g = graphics;
                                    g.pose().pushPose();
                                    g.pose().translate(x, y, 0);
                                    paint();
                                    g.pose().popPose();
                                }));
        addEventListener(UIEvents.TICK, e -> update());
        addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0) return;
                    mx = getLocalMouse(e.x, e.y).x - getPositionX();
                    my = getLocalMouse(e.x, e.y).y - getPositionY();
                    for (var h : hits.reversed())
                        if (mx >= h.x && my >= h.y && mx < h.x + h.w && my < h.y + h.h) {
                            hits.clear();
                            h.action.run();
                            return;
                        }
                    if (mx >= left) {
                        moving = true;
                        px = mx;
                        py = my;
                    }
                });
        addEventListener(
                UIEvents.MOUSE_MOVE,
                e -> {
                    if (moving) {
                        float x = getLocalMouse(e.x, e.y).x - getPositionX(),
                                y = getLocalMouse(e.x, e.y).y - getPositionY();
                        dx += x - px;
                        dy += y - py;
                        px = x;
                        py = y;
                    }
                });
        addEventListener(UIEvents.MOUSE_UP, e -> moving = false);
        addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    hits.clear();
                    mx = getLocalMouse(e.x, e.y).x - getPositionX();
                    my = getLocalMouse(e.x, e.y).y - getPositionY();
                    if (mx < left)
                        scroll =
                                Math.clamp(
                                        scroll - (int) Math.signum(e.deltaY) * 3,
                                        0,
                                        Math.max(0, items().size() - 1));
                    else {
                        float z = Math.clamp(zoom * (float) Math.exp(e.deltaY * .16), .3f, 10f);
                        float x = mx - left, y = my - 36;
                        dx = x - (x - dx) * z / zoom;
                        dy = y - (y - dy) * z / zoom;
                        zoom = z;
                    }
                });
    }

    private void invalidate(String reason) {
        hits.clear();
        stale = true;
        error = reason;
        operation = "";
        status = new CompoundTag();
        lights.clear();
        installed = new BitSet();
        up = new BitSet();
    }

    private void update() {
        ticks++;
        if (plan != null && !live() && !stale) return;
        if (ticks == 2 || ticks % 40 == 0 && (live() || stale))
            RelayMenu.request(player, plan == null || stale ? "" : "?");
        var t = RelayMenu.VIEW.get(RelayMenu.KEY);
        if (RelayMenu.VIEW.failed(RelayMenu.KEY)) {
            if (!stale) invalidate("图纸传输失败，状态失效");
            return;
        }
        if (t == null || t == last) {
            if (!stale && ticks - lastValid > 120) invalidate("图纸同步超时，状态失效");
            return;
        }
        last = t;
        try {
            boolean full = t.contains("Design");
            var project = full ? DesignFiles.decode(t.getCompound("Design")) : p;
            var next = full ? RelayPlanCodec.decode(t.getCompound("Definition")) : plan;
            String view = full ? t.getString("Mode") : mode;
            if (next == null || project == null
                    || ((view.equals("tester") || view.equals("frame")) && !t.contains("Status", 10))
                    || (view.equals("tester") && (!t.contains("Up", 12) || !t.contains("Installed", 12))))
                throw new IllegalArgumentException("图纸数据不全");
            var nextInstalled = BitSet.valueOf(t.getLongArray("Installed"));
            var nextUp = BitSet.valueOf(t.getLongArray("Up"));
            if (full || view.equals("frame")) hits.clear();
            status = t.getCompound("Status");
            lights.clear();
            var panels = t.getCompound("Panels");
            for (String number : panels.getAllKeys()) {
                var panel = panels.getCompound(number);
                var levels = panel.getCompound("Levels");
                var starts = panel.getCompound("Starts");
                Map<String, Long> times = new HashMap<>();
                for (String id : starts.getAllKeys()) times.put(id, starts.getLong(id));
                Map<String, Integer> values = new HashMap<>();
                for (String lamp : levels.getAllKeys()) values.put(lamp, levels.getInt(lamp));
                lights.put(Integer.parseInt(number), new Panel(values, times));
            }
            installed = nextInstalled;
            up = nextUp;
            error = t.getString("Error");
            if (t.contains("Operation")) {
                operation = t.getString("Operation");
                operationUntil = ticks + 100;
            }
            if (full) {
                mode = t.getString("Mode");
                name = t.getString("Name");
                p = project;
                plan = next;
                placement = null;
                if (mode.equals("tester")) RelayMenu.request(player, "?");
                board = t.getInt("Board");
                tab(mode.equals("desk") || t.contains("Board") ? 4 : mode.equals("frame") ? 3 : 0);
            }
            stale = false;
            lastValid = ticks;
        } catch (RuntimeException ex) {
            invalidate("图纸读取失败，状态失效 " + Objects.toString(ex.getMessage(), ""));
        }
    }

    private List<String> items() {
        if (plan == null) return List.of();
        if (page == 4) return plan.panels.stream().map(Td5Layout::area).toList();
        if (page == 3) return plan.terminals;
        if (page == 1) return circuits().stream().map(Page::id).toList();
        return modules();
    }

    private List<String> modules() {
        var ids = new LinkedHashSet<>(plan.modules.keySet());
        ids.addAll(p.combinations.instances.keySet());
        plan.outputs.keySet().forEach(k -> ids.add(k.owner()));
        return new ArrayList<>(ids);
    }

    private List<Page> circuits() {
        var pages = new ArrayList<Page>();
        plan.coils.keySet().stream().filter(k -> k.owner().equals(selected)).forEach(pages::add);
        plan.outputs.keySet().stream().filter(k -> k.owner().equals(selected)).forEach(pages::add);
        plan.logic.keySet().stream().filter(k -> k.owner().equals(selected)).forEach(pages::add);
        for (var source : plan.supply.keySet())
            if (source.owner().equals(selected))
                pages.add(new Page(selected, "%" + source.circuit() + " #" + source.node()));
        return pages;
    }

    private void reset() {
        zoom = 1;
        dx = dy = 0;
        moving = false;
    }

    void tab(int next) {
        hits.clear();
        board = Math.clamp(board, 0, Math.max(0, plan.panels.size() - 1));
        page = next;
        scroll = 0;
        reset();
        if (page == 1) {
            if (!modules().contains(selected) && !plan.coils.isEmpty())
                selected = plan.coils.keySet().iterator().next().owner();
            focus = circuits().stream().findFirst().orElse(null);
        } else if (page == 3 && !plan.terminals.contains(selected)) selected = "";
    }

    void show(Page address) {
        selected = address.owner();
        tab(1);
        if (circuits().contains(address)) focus = address;
        scroll = Math.max(0, circuits().indexOf(focus) - 4);
    }

    private void choose(String id) {
        if (page == 3) {
            selected = id;
            scroll = Math.max(0, plan.terminals.indexOf(id) - (height - 80) / 32);
        } else if (page == 4) {
            board = items().indexOf(id);
            reset();
        } else if (page == 1) {
            focus = Page.parse(id);
            reset();
        } else {
            selected = id;
            tab(1);
        }
    }

    private void label(String s, int x, int y, int color) {
        g.drawString(Minecraft.getInstance().font, s, x, y, color, false);
    }

    private void center(String s, int x, int y, int color) {
        label(s, x - Minecraft.getInstance().font.width(s) / 2, y, color);
    }

    private String clip(String s, int max) {
        return Minecraft.getInstance().font.plainSubstrByWidth(s, Math.max(1, max));
    }

    private boolean inside(int x, int y, int w, int h) {
        float a = (mx - left - dx) / zoom, b = (my - 36 - dy) / zoom;
        return a >= x && a < x + w && b >= y && b < y + h;
    }

    private void hit(int x, int y, int w, int h, Runnable action) {
        var r = new Hit(left + dx + x * zoom, 36 + dy + y * zoom, w * zoom, h * zoom, action);
        if (mx >= left && my >= 36 && my < height - 25) hits.add(r);
    }

    private void button(int x, int y, int w, String text, boolean active, Runnable action) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + 18;
        g.fill(x, y, x + w, y + 18, active ? 0xff206986 : hover ? 0xff375369 : 0xff263c4d);
        center(text, x + w / 2, y + 5, WHITE);
        hits.add(new Hit(x, y, w, 18, action));
    }

    private void paint() {
        hits.clear();
        hover = "";
        g.fill(0, 0, width, height, INK);
        if (width < 112 || height <= 89) return;
        if (plan == null) {
            label(stale ? clip(error, width - 28) : "正在读取图纸…", 14, 14, WHITE);
            if (stale) button(14, 32, 60, "重新读取", false, () -> RelayMenu.request(player, ""));
            return;
        }
        int w = width - left, h = height - 61;
        g.fill(left, 36, width, height - 25, PAPER);
        g.enableScissor(left, 36, width, height - 25);
        g.pose().pushPose();
        g.pose().translate(left + dx, 36 + dy, 0);
        g.pose().scale(zoom, zoom, 1);
        switch (page) {
            case 0, 3 -> map(w, h);
            case 1 -> diagram();
            case 2 -> racks();
            case 4 -> {
                if (!plan.panels.isEmpty()) {
                    var panel = plan.panels.get(board);
                    float k =
                            Math.min(
                                    (w - 28f) / (42 * panel.columns() + 36),
                                    (h - 28f) / (32 * panel.rows() + 36));
                    g.pose()
                            .translate(
                                    (w - panel.columns() * 42 * k) / 2,
                                    (h - panel.rows() * 32 * k) / 2,
                                    0);
                    g.pose().scale(k, k, 1);
                    var state = lights.getOrDefault(board, Panel.EMPTY);
                    panelRenderer.renderDrawing(g, panel, k * zoom, state.levels(), state.starts());
                }
            }
        }
        g.pose().popPose();
        g.disableScissor();
        String title = mode.equals("tester") ? "现场调试" : mode.equals("frame") ? "分线盘" : page == 4 ? "控制盘图纸" : "室内继电设备图纸";
        label(clip("6502   " + title, left - 12), 9, 8, WHITE);
        label(clip(name, left - 16), 9, 21, 0xff98b8c9);
        if (mode.equals("plan") || mode.equals("tester")) {
            String[] tabs = {"组合联系图", "继电电路图", "组合排列表", "分线盘配线表", "控制盘"};
            int count = mode.equals("tester") && !plan.panels.isEmpty() ? 5 : 4;
            int size = Math.min(90, (w - 52) / count);
            String[] compact = {"联系图", "电路图", "排列表", "配线表", "控制盘"};
            for (int i = 0; i < count; i++) {
                int dest = i;
                String text = Minecraft.getInstance().font.width(tabs[i]) <= size - 6 ? tabs[i] : compact[i];
                button(left + size * i, 9, size - 2, text, page == i, () -> tab(dest));
            }
        } else label(mode.equals("desk") ? "控制盘布置" : "室外设备   /   端子绑定", left, 14, WHITE);
        button(width - 45, 9, 39, "复位", false, this::reset);
        sidebar();
        String msg = error;
        if (ticks < operationUntil && !operation.isBlank()) msg += (msg.isEmpty() ? "" : " · ") + operation;
        long lost = status.getAllKeys().stream().filter(k -> status.getInt(k) < 0).count();
        if (page == 3 && lost > 0) msg += (msg.isEmpty() ? "" : " · ") + RelayField.LOST + " " + lost;
        if (msg.isEmpty() && !hover.isEmpty()) msg = hover;
        if (msg.isEmpty() && page == 4 && mode.equals("tester") && !lights.containsKey(board))
            msg = "此控制盘未装机";
        if (msg.isEmpty())
            msg =
                    page == 3
                            ? (live() ? "橙色未绑定    蓝色已绑定    红色连接异常" : "设计配线    用调试仪右键已装机设备查看现场")
                            : "普通 "
                                    + count(Type.NORMAL)
                                    + "    缓吸缓放 "
                                    + count(Type.DELAY)
                                    + "    保持 "
                                    + count(Type.HOLD)
                                    + "    共 "
                                    + plan.list.size()
                                    + " 只    "
                                    + plan.racks
                                    + " 架";
        label(clip(msg, width - (width > 645 ? 173 : 20)), 10, height - 16, WHITE);
        if (width > 645)
            label(
                    "滚轮缩放    拖动平移    " + Math.round(zoom * 100) + "%",
                    width - 154,
                    height - 16,
                    0xffbcd1db);
    }

    private long count(Type type) {
        return plan.list.stream().filter(s -> s.type() == type).count();
    }

    private void sidebar() {
        var keys = items();
        int end = height - (page == 3 && mode.equals("frame") ? 51 : 25);
        int y = 39;
        if (page == 1) {
            button(4, y, left - 8, "‹   " + clip(p.name(selected), left - 32), false, () -> tab(0));
            y += 22;
        }
        if (page == 1
                && p.bus.board(selected) != null
                && !p.bus.board(selected).circuits.isEmpty()) {
            button(
                    4,
                    y,
                    left - 8,
                    "网络线与端子",
                    focus == null,
                    () -> {
                        focus = null;
                        reset();
                    });
            y += 20;
        }
        for (int i = scroll; i < keys.size() && y + 16 < end; i++, y += 16) {
            String id = keys.get(i);
            String text =
                    switch (page) {
                        case 1 -> {
                            var k = Page.parse(id);
                            yield k.member().startsWith("%")
                                    ? plan.title(k)
                                    : plan.title(k) + "  " + p.portName(k.owner(), k.member());
                        }
                        case 3 -> String.format(Locale.ROOT, "%03d", i + 1) + "   " + p.name(id);
                        case 4 -> p.name(id);
                        default -> {
                            var list = plan.modules.get(id);
                            yield (list == null
                                            ? "       "
                                            : rackNumber(list.getFirst().rack())
                                                    + "-"
                                                    + list.getFirst().layer()
                                                    + "   ")
                                    + p.name(id);
                        }
                    };
            boolean active =
                    page == 1 ? focus != null && id.equals(focus.id()) : page == 4 ? board == i : selected.equals(id);
            boolean hover = mx < left && my >= y && my < y + 16;
            if (hover) this.hover = text;
            if (active || hover) g.fill(3, y, left - 3, y + 15, active ? BLUE : 0xff304d62);
            label(clip(text, left - 29), 9, y + 4, WHITE);
            if (page == 3 && live() && !stale) {
                int v = status.getInt(id);
                label(
                        v < 0 ? "!" : v == 0 ? "○" : "●",
                        left - 17,
                        y + 4,
                        v < 0 ? 0xffff6666 : v == 0 ? 0xffffc27c : 0xff8ecdda);
            }
            hits.add(new Hit(0, y, left, 16, () -> choose(id)));
        }
        if (!stale && page == 3 && mode.equals("frame") && !selected.isEmpty()) {
            int v = status.getInt(selected);
            if (Math.abs(v) == 2) label("已接其他分线盘", 7, end + 5, WHITE);
            else
                button(
                        5,
                        end,
                        left - 10,
                        v == 0 ? "绑定所选设备" : "解除绑定",
                        true,
                        () -> {
                            operation = "";
                            RelayMenu.request(player, (v == 0 ? "+" : "-") + selected);
                        });
        }
    }

    private void line(int x, int y, int u, int v, int color) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(v - y, u - x)));
        g.fill(0, 0, (int) Math.ceil(Math.hypot(v - y, u - x)) + 1, 1, color);
        pose.popPose();
    }

    private int shade(String id) {
        if (stale) return FAINT;
        return selected.equals(id)
                ? 0xff197467
                : !live() ? INK : status.getInt(id) < 0 ? 0xffbd291e : status.getInt(id) == 0 ? 0xffbb651a : BLUE;
    }

    private record Placement(int page, int width, int height) {}
    private Placement placement;
    private final Map<String, Integer> slotsById = new HashMap<>();

    private void map(int w, int h) {
        var target = new Placement(page, w, h);
        if (!target.equals(placement)) {
            slotsById.clear();
            placement = target;
        }
        var xs = new DoubleSummaryStatistics();
        var zs = new DoubleSummaryStatistics();
        for (var span : p.plan.spans.values())
            for (var v : span.line()) {
                xs.accept(v.x);
                zs.accept(v.z);
            }
        double sx = Math.max(1, w - 112) / Math.max(1, xs.getMax() - xs.getMin()),
                sz = Math.max(1, h - 190) / Math.max(1, zs.getMax() - zs.getMin());
        java.util.function.ToIntFunction<Vec3> X = v -> (int) (56 + (v.x - xs.getMin()) * sx);
        java.util.function.ToIntFunction<Vec3> Y = v -> (int) (95 + (v.z - zs.getMin()) * sz);
        var coords = new LinkedHashMap<String, Vec3>();
        for (var span : p.plan.spans.values()) {
            var pts = span.line();
            coords.putIfAbsent(span.track(), pts.get(pts.size() / 2));
            for (int i = 1; i < pts.size(); i++) {
                int x = X.applyAsInt(pts.get(i - 1)),
                        y = Y.applyAsInt(pts.get(i - 1)),
                        u = X.applyAsInt(pts.get(i)),
                        v = Y.applyAsInt(pts.get(i));
                line(x, y, u, v, page == 3 ? shade(span.track()) : FAINT);
                if (page == 3 && plan.terminals.contains(span.track())) {
                    if (Math.hypot(x - u, y - v) > 1)
                        hit(
                                Math.min(x, u) - 2,
                                Math.min(y, v) - 3,
                                Math.abs(x - u) + 5,
                                Math.abs(y - v) + 7,
                                () -> choose(span.track()));
                }
            }
        }
        p.plan.devices
                .values()
                .forEach(
                        d -> {
                            if (d.point() != null && d.kind() != InterlockingPlan.Kind.TRACK)
                                coords.put(d.id(), d.point());
                        });
        var occupied = new HashSet<Integer>();
        int other = 0;
        int size = page == 3 ? 48 : 51,
                cols = Math.max(1, (w - 16) / size),
                rows = Math.max(2, (h - 34) / 23);
        var keys = page == 3 ? plan.terminals : modules();
        rows = Math.max(rows, (keys.size() + cols - 1) / cols);
        var labels = new ArrayList<Runnable>();
        for (String id : keys) {
            var point = coords.get(page == 3 ? id : plan.host(id));
            boolean track = page == 3 && p.objects.get(id).kind() == InterlockingPlan.Kind.TRACK;
            if (track && point == null) continue;
            int x = point == null ? size / 2 + size * (other++ % cols) : X.applyAsInt(point);
            int y = point == null ? 20 : Y.applyAsInt(point);
            int best = slotsById.getOrDefault(id, -1), bestScore = Integer.MAX_VALUE;
            if (best < 0) for (int i = 0; i < cols * rows; i++) {
                if (occupied.contains(i)) continue;
                int score =
                        Math.abs((i % cols) * size + size / 2 + 8 - x) * 2
                                + Math.abs((i / cols) * 23 + 22 - y);
                if (score < bestScore) {
                    bestScore = score;
                    best = i;
                }
            }
            if (best < 0) continue;
            slotsById.put(id, best);
            occupied.add(best);
            int a = (best % cols) * size + size / 2 + 8, b = (best / cols) * 23 + 22;
            int color = page == 3 ? shade(id) : selected.equals(id) ? ORANGE : INK;
            if (point != null) {
                line(x, y, a, b, 0xff9ca8a5);
                g.fill(x - 1, y - 1, x + 2, y + 2, color);
            }
            labels.add(
                    () -> {
                        g.fill(a - size / 2 + 1, b - 10, a + size / 2 - 1, b + 11, color);
                        g.fill(a - size / 2 + 2, b - 9, a + size / 2 - 2, b + 10, PAPER);
                        String code = page == 3 ? p.name(id) : plan.code(id);
                        center(clip(code, size - 6), a, b - 9, color);
                        var slots = plan.modules.get(id);
                        String sub =
                                page == 3
                                        ? "XT " + (plan.terminals.indexOf(id) + 1)
                                        : slots == null
                                                ? (plan.host(id).equals(id)
                                                        ? p.name(id)
                                                                .replaceFirst(
                                                                        "^"
                                                                                + java.util.regex
                                                                                        .Pattern
                                                                                        .quote(
                                                                                                code),
                                                                        "")
                                                                .strip()
                                                        : p.name(plan.host(id)))
                                                : rackNumber(slots.getFirst().rack())
                                                        + "-"
                                                        + slots.getFirst().layer();
                        center(clip(sub, size - 7), a, b + 1, FAINT);
                        if (inside(a - size / 2, b - 10, size, 20))
                            hover =
                                    p.name(id)
                                            + (slots == null
                                                    ? ""
                                                    : "    "
                                                            + slots.getFirst().address()
                                                            + "   "
                                                            + slots.size()
                                                            + " 只");
                        hit(a - size / 2, b - 10, size, 20, () -> choose(id));
                    });
        }
        labels.forEach(Runnable::run);
    }

    private void racks() {
        for (int i = 0; i < plan.racks; i++) {
            int n = rackNumber(i), x = 22 + (n % 10 - 1) * 340, y = 38 + (n / 10 - 1) * 238;
            label(n + " 架", x, y - 17, INK);
            for (int layer = 1; layer <= LAYERS; layer++) {
                label("" + layer, x - 15, y + 18 * (LAYERS - layer) + 5, FAINT);
                for (int hole = 0; hole < HOLES; hole++)
                    g.fill(
                            x + hole * 31,
                            y + 18 * (LAYERS - layer),
                            x + hole * 31 + 30,
                            y + 18 * (LAYERS - layer) + 17,
                            0xffe2e3db);
            }
            for (var s : plan.list)
                if (s.rack() == i) {
                    int a = x + (s.hole() - 1) * 31, b = y + (LAYERS - s.layer()) * 18;
                    g.fill(
                            a,
                            b,
                            a + 30,
                            b + 17,
                            stale ? FAINT : !live() ? 0xffe8eef2 : !installed.get(s.index())
                                    ? 0xffcbd9df
                                    : up.get(s.index()) ? 0xff358169 : BLUE);
                    center(
                            clip(s.label(), 28),
                            a + 15,
                            b + 5,
                            installed.get(s.index()) ? WHITE : INK);
                    if (inside(a, b, 30, 17))
                        hover =
                                s.address()
                                        + "    "
                                        + p.name(s.page().owner())
                                        + "    "
                                        + s.label()
                                        + "    "
                                        + p.portName(s.page().owner(), s.page().member())
                                        + "    "
                                        + type(s.type())
                                        + (s.copy() > 0 ? "    接点扩充" : "");
                    hit(a, b, 30, 17, () -> show(s.page()));
                }
        }
    }

    private void diagram() {
        label(p.name(selected), 20, 16, BLUE);
        if (focus == null) {
            if (p.bus.board(selected) != null) network(44);
            else label("本对象没有独立线圈", 20, 46, FAINT);
            return;
        }
        var m = p.definition(focus);
        var list = plan.sockets.get(focus);
        label(plan.title(focus) + "   " + (m == null ? "" : m.name()), 20, 35, INK);
        int y = 61;
        if (list != null) {
            var s = list.getFirst();
            String type = type(s.type());
            label(
                    type
                            + "    "
                            + s.address()
                            + "    "
                            + (stale ? "状态失效" : !mode.equals("tester") ? "设计位置" : installed.get(s.index()) ? up.get(s.index()) ? "吸起" : "落下" : "未装")
                            + "     "
                            + plan.counts.getOrDefault(focus, 0)
                            + " 组接点",
                    20,
                    y,
                    FAINT);
            y += 24;
            for (var copy : list)
                if (copy.copy() > 0) {
                    label(
                            "接点扩充    "
                                    + copy.label()
                                    + "    "
                                    + copy.address()
                                    + "    取电自 "
                                    + list.get(copy.copy() - 1).label(),
                            20,
                            y,
                            BLUE);
                    y += 16;
                }
        }
        var w = plan.coils.getOrDefault(focus, plan.outputs.get(focus));
        if (w != null) {
            for (int i = 0; i < w.rows().size(); i++) {
                String row =
                        plan.title(focus) + (w.rows().size() > 1 ? "  " + w.out().label(i) : "");
                y = rung(w.rows().get(i), row, y, list != null);
            }
        } else if (plan.logic.containsKey(focus))
            y = rung(plan.logic.get(focus), plan.title(focus), y, false);
        else
            for (var entry : plan.supply.entrySet()) {
                var source = entry.getKey();
                if (source.owner().equals(selected)
                        && focus.member().equals("%" + source.circuit() + " #" + source.node()))
                    y = rung(entry.getValue(), source.circuit() + " #" + source.node(), y, false);
            }
        var users = plan.uses.getOrDefault(focus, Set.of());
        if (!users.isEmpty()) {
            label("接点去向", 20, y, BLUE);
            y += 17;
            for (var dst : users) {
                label(p.name(dst.owner()) + "    " + plan.title(dst), 32, y, INK);
                hit(22, y - 3, 370, 15, () -> show(dst));
                y += 15;
            }
        }
        network(y + 12);
    }

    private String type(Type t) {
        return switch (t) {
            case NORMAL -> "普通";
            case HOLD -> "保持型";
            case DELAY -> "缓吸缓放";
        };
    }

    private int rung(Expr e, String name, int y, boolean coil) {
        int h = height(e), x = 44, u = x + width(e), v = y + 26;
        label("KZ", 12, v - 4, INK);
        line(27, v, x, v, INK);
        contact(e, x, v);
        line(u, v, u + 32, v, INK);
        if (coil) {
            g.fill(u + 32, v - 6, u + 57, v + 7, INK);
            g.fill(u + 33, v - 5, u + 56, v + 6, PAPER);
            line(u + 35, v + 4, u + 53, v - 4, INK);
            line(u + 57, v, u + 72, v, INK);
            label("KF", u + 77, v - 4, INK);
        } else {
            center("○", u + 36, v - 4, INK);
        }
        center(name, u + 45, v - 20, BLUE);
        return y + h + 16;
    }

    private int width(Expr e) {
        if (e.op() == Op.AND) return e.parts().stream().mapToInt(this::width).sum();
        if (e.op() == Op.OR) return 24 + e.parts().stream().mapToInt(this::width).max().orElse(0);
        return 78;
    }

    private int height(Expr e) {
        if (e.op() == Op.OR) return e.parts().stream().mapToInt(this::height).sum();
        if (e.op() == Op.AND) return e.parts().stream().mapToInt(this::height).max().orElse(0);
        return 49;
    }

    private void contact(Expr expr, int x, int y) {
        if (expr.op() == Op.AND) {
            for (var e : expr.parts()) {
                contact(e, x, y);
                x += width(e);
            }
            return;
        }
        if (expr.op() == Op.OR) {
            int end = x + width(expr), pos = y;
            line(x, y, x + 9, y, INK);
            line(end - 9, y, end, y, INK);
            for (var child : expr.parts()) {
                line(x + 9, y, x + 9, pos, INK);
                line(end - 9, y, end - 9, pos, INK);
                g.fill(x + 8, pos - 1, x + 11, pos + 2, INK);
                g.fill(end - 10, pos - 1, end - 7, pos + 2, INK);
                contact(child, x + 9, pos);
                line(x + 9 + width(child), pos, end - 9, pos, INK);
                pos += height(child);
            }
            return;
        }
        boolean back = expr.op() == Op.NOT;
        var e = back ? expr.parts().getFirst() : expr;
        int mid = x + 39;
        if (e.op() == Op.TRUE) {
            line(x, y, x + 78, y, INK);
            return;
        }
        var target = e.ref();
        int c = INK;
        String label = target == null ? (e.op() == Op.FALSE ? "断开" : "未接") : plan.title(target);
        String address = "";
        if (target != null) {
            if (inside(x + 3, y - 22, 72, 40))
                hover =
                        p.name(target.owner())
                                + "     "
                                + label
                                + "     "
                                + p.portName(target.owner(), target.member());
            var seats = plan.sockets.get(target);
            if (seats != null) {
                int copy = bank(e.group(), seats.size());
                var socket = seats.get(copy);
                label = socket.label();
                address = socket.address() + " · " + (e.group() - copy * (CONTACTS - 1));
                if (installed.get(socket.index()) && up.get(socket.index()) != back) c = 0xff197758;
            } else address = p.name(target.owner());
            hit(
                    x + 3,
                    y - 22,
                    72,
                    40,
                    () -> {
                        if (plan.terminals.contains(target.owner())
                                && p.definition(target) == null) {
                            tab(3);
                            choose(target.owner());
                        } else if (CircuitBoard.isTap(target.member())) {
                            selected = target.owner();
                            tab(1);
                            focus = null;
                        } else show(target);
                    });
        }
        center(clip(label, 75), mid, y - 21, c);
        line(x, y, mid - 8, y, c);
        line(mid + 9, y, x + 78, y, c);
        g.fill(mid - 9, y - 1, mid - 6, y + 2, c);
        g.fill(mid + 7, y - 1, mid + 10, y + 2, c);
        line(mid - 8, y, mid + 8, y - 6, c);
        if (back) line(mid + 8, y - 8, mid + 8, y + 1, c);
        center(clip(address, 75), mid, y + 6, FAINT);
    }

    private void network(int y) {
        var board = p.bus.board(selected);
        if (board == null || board.circuits.isEmpty()) return;
        label("网络线与端子", 20, y, BLUE);
        y += 18;
        for (var entry : board.circuits.entrySet()) {
            label(entry.getKey(), 22, y, INK);
            y += 18;
            for (var wire : entry.getValue().wires) {
                label(pin(board, wire.a()), 31, y, INK);
                line(141, y + 4, 192, y + 4, INK);
                if (wire.contact()) {
                    center((wire.inverted() ? "后 " : "前 ") + "#" + wire.control(), 217, y, BLUE);
                    var k = new Page(selected, "%" + entry.getKey() + " #" + wire.control());
                    hit(190, y - 3, 54, 14, () -> show(k));
                } else line(192, y + 4, 242, y + 4, INK);
                line(242, y + 4, 290, y + 4, INK);
                label(pin(board, wire.b()), 300, y, INK);
                y += 15;
            }
            for (var feed : entry.getValue().feeds) {
                var k = new Page(selected, "%" + entry.getKey() + " #" + feed.source());
                label(
                        "供电 #" + feed.source() + "     →    " + pin(board, feed.point()),
                        32,
                        y,
                        BLUE);
                hit(28, y - 2, 360, 14, () -> show(k));
                y += 15;
            }
        }
    }

    private String pin(CircuitBoard board, String pin) {
        for (var c : board.circuits.values())
            if (c.points.containsKey(pin)) {
                return "● " + (new ArrayList<>(c.points.keySet()).indexOf(pin) + 1);
            }
        int i = pin.indexOf(':');
        if (i < 0) return clip(pin, 100);
        String id = pin.substring(0, i);
        var terminal = board.terminals.get(id);
        if (terminal == null) return clip(pin, 100);
        var mount = p.bus.mount(selected);
        String label = terminal.name() + " " + pin.substring(i + 1);
        if (mount != null && mount.mapping.containsKey(id)) {
            var other = p.bus.neighbors.get(new BusTopology.End(selected, mount.mapping.get(id)));
            if (other != null) label += "   " + p.name(other.owner());
        }
        return clip(label, 106);
    }
}
