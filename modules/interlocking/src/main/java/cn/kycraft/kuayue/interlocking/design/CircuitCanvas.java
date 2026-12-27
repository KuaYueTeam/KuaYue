package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.StationMap.*;

import com.lowdragmc.lowdraglib2.gui.texture.TextTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.*;
import java.util.function.Consumer;

/** LDLib document layer for undirected copper. Member graphs remain native directed graphs. */
final class CircuitCanvas extends UIElement {
    private final DesignLayout ui;
    final String owner, title;
    private int selected;
    private String field = "";

    void reveal(String next) {
        field = next;
        var c = circuit();
        if (c == null) return;
        position(c);
        for (var e : labels.keySet())
            if (e.endsWith(":" + next)) {
                dy = Math.max(4, Math.min(h * .42f, 120)) - ends.get(e).y() * zoom;
                break;
            }
    }

    private float zoom = 1, dx = 0, dy = 0;
    private int w, h, mx, my;
    private static final int POWER = 0xff7fe59a,
            COPPER = 0xff91b7cc,
            DIGITAL = 0xffeeb86b,
            INK = 0xffd4eaf7,
            WIDTH = 480;
    private final Map<String, Point> ends = new LinkedHashMap<>();
    private final Map<String, String> labels = new LinkedHashMap<>();

    private record Hit(int x, int y, String pin, int node, int socket, Wire wire) {}

    private Hit from;
    private float startX, startY, ox, oy;
    private boolean panning;
    private final List<Hit> hits = new ArrayList<>();

    CircuitCanvas(DesignLayout ui, String owner, String title) {
        this.ui = ui;
        this.owner = owner;
        this.title = title;
        layout(l -> l.flex(1).widthPercent(100));
        style(
                s ->
                        s.backgroundTexture(
                                (g, x, y, left, top, width, height, t) -> {
                                    boolean first = w == 0;
                                    w = (int) width;
                                    h = (int) height;
                                    if (first && w > 1) reset();
                                    g.pose().pushPose();
                                    g.pose().translate(left, top, 0);
                                    g.fill(0, 0, w, h, 0xff101b24);
                                    if (circuit() != null) draw(g);
                                    g.pose().popPose();
                                }));
        addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    float x = x(e),
                            y = y(e),
                            z = Math.clamp(zoom * (float) Math.exp(e.deltaY * .18), .32f, 4f);
                    dx = x - (x - dx) * z / zoom;
                    dy = y - (y - dy) * z / zoom;
                    zoom = z;
                    e.stopPropagation();
                });
        addEventListener(UIEvents.MOUSE_DOWN, e -> ui.attempt(() -> press(e)));
        addEventListener(
                UIEvents.MOUSE_MOVE,
                e -> {
                    if (panning) {
                        dx = ox + x(e) - startX;
                        dy = oy + y(e) - startY;
                    }
                    mouse(e);
                });
        addEventListener(UIEvents.MOUSE_UP, e -> ui.attempt(() -> release(e)));
        addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    panning = false;
                    from = null;
                });
        addEventListener(
                UIEvents.DRAG_PERFORM,
                e -> {
                    mouse(e);
                    e.stopPropagation();
                    Object obj = e.dragHandler.draggingObject;
                    ui.attempt(() -> add(obj, mx, my));
                });
    }

    @Override
    public void drawBackgroundTexture(GUIContext ctx) {
        ctx.graphics.flush();
        ctx.enableScissor(getPositionX(), getPositionY(), getSizeWidth(), getSizeHeight());
        try {
            super.drawBackgroundTexture(ctx);
            ctx.graphics.flush();
        } finally {
            ctx.disableScissor();
        }
    }

    void focus(int id) {
        var n = circuit().logic.get(id);
        if (n == null) return;
        selected = n.id;
        dx = w / 2f - n.x * zoom;
        dy = h / 2f - n.y * zoom;
        ui.dirtyInspector = true;
    }

    void reset() {
        zoom = Math.clamp((w - 12f) / WIDTH, .45f, 1.5f);
        dx = (w - WIDTH * zoom) / 2;
        dy = 4;
        var c = circuit();
        if (c != null && c.bundle && !c.fields.isEmpty()) {
            if (field.isEmpty() && c.logic.nodes.size() > 0) {
                position(c);
                int y = c.logic.nodes.getFirst().y + 50;
                field =
                        labels.keySet().stream()
                                .min(Comparator.comparingInt(k -> Math.abs(ends.get(k).y() - y)))
                                .map(id -> id.substring(id.indexOf(':') + 1))
                                .orElse("");
            }
            reveal(field.isEmpty() ? c.fields.getFirst() : field);
        }
    }

    private float x(UIEvent e) {
        return getLocalMouse(e.x, e.y).x - getPositionX();
    }

    private float y(UIEvent e) {
        return getLocalMouse(e.x, e.y).y - getPositionY();
    }

    private void mouse(UIEvent e) {
        mx = Math.round((x(e) - dx) / zoom);
        my = Math.round((y(e) - dy) / zoom);
    }

    private Circuit circuit() {
        var b = ui.project == null ? null : ui.project.bus.board(owner);
        return b == null ? null : b.circuits.get(title);
    }

    private void change(Consumer<Circuit> fn) {
        ui.edit(() -> fn.accept(ui.project.bus.edit(owner).circuits.get(title)));
    }

    void palette() {
        var palette = ui.root.nodes;
        palette.clearAllChildren();
        var scroll = new ScrollerView();
        scroll.layout(l -> l.flex(1).widthPercent(100));
        var items = new LinkedHashMap<Object, String>();
        for (var op : List.of(Op.AND, Op.OR, Op.NOT, Op.XOR, Op.FALSE, Op.TRUE))
            items.put(op, op.title);
        for (var r : StateReader.values()) items.put(r, r.title());
        UIElement row = null;
        int i = 0;
        for (var entry : items.entrySet()) {
            if (i++ % 5 == 0) {
                row = TemplatePanel.row();
                ui.row(scroll, row, 18);
            }
            var label = new Label().setText(Component.literal("  " + entry.getValue()));
            var el = new UIElement().layout(l -> l.flex(1).height(17).paddingTop(4));
            el.style(
                    s ->
                            s.backgroundTexture(
                                    (g, x, y, a, b, c, d, t) -> {
                                        g.fill(
                                                (int) a,
                                                (int) b,
                                                (int) (a + c),
                                                (int) (b + d),
                                                el.isHover() ? 0xff385870 : 0xff263846);
                                        g.fill(
                                                (int) a,
                                                (int) b,
                                                (int) a + 2,
                                                (int) (b + d),
                                                entry.getKey() instanceof Op ? DIGITAL : COPPER);
                                    }));
            label.setAllowHitTest(false);
            el.addChild(label);
            el.addEventListener(
                    UIEvents.MOUSE_LEAVE,
                    e -> {
                        if (el.isMouseDown(0))
                            el.startDrag(entry.getKey(), new TextTexture(entry.getValue()));
                    });
            el.addEventListener(
                    UIEvents.MOUSE_UP,
                    e -> {
                        if (e.button == 0 && el.isHover())
                            ui.attempt(() -> {
                                var circuit = circuit();
                                if (circuit == null) return;
                                var spot = CircuitPlacement.free(circuit, ends,
                                        (int) ((w / 2 - dx) / zoom), (int) ((h / 2 - dy) / zoom),
                                        (int) (w / (2 * zoom)), (int) (h / (2 * zoom)));
                                add(entry.getKey(), spot.x(), spot.y());
                                float x = spot.x() * zoom + dx, y = spot.y() * zoom + dy;
                                if (x < 46 * zoom || x > w - 46 * zoom || y < 19 * zoom || y > h - 19 * zoom)
                                    focus(selected);
                            });
                    });
            row.addChild(el);
        }
        palette.addChild(scroll);
        if (palette.getViewContainer() != null) palette.getViewContainer().selectView(palette);
    }

    private void add(Object obj, int x, int y) {
        if (ui.testing || ui.readOnly()) return;
        if (obj instanceof Op op && !op.sink())
            change(c -> selected = c.logic.add(op, "", "", x, y).id);
        else if (obj instanceof StateReader r)
            change(
                    c -> {
                        var n = r.add(ui.project, owner, c.logic, x, y);
                        n.extra.clear();
                        selected = n.id;
                    });
        else if (obj instanceof InterlockingProject.Page m)
            change(
                    c -> {
                        if (!ui.project.readable(owner, m.owner(), m.member()))
                            throw new IllegalArgumentException("不可读取此成员");
                        selected = c.logic.add(Op.READ, m.owner(), m.member(), x, y).id;
                    });
        ui.select(owner);
    }

    boolean inspect() {
        var c = circuit();
        if (c == null) return false;
        var p = ui.project;
        var b = p.bus.board(owner);
        var n = c.logic.get(selected);
        if (c.bundle && !c.fields.isEmpty())
            ui.options(c.fields, field, f -> "定位线号 · " + f, this::reveal);
        if (ui.testing) {
            if (n != null && n.op == Op.READ) {
                String target = p.bus.target(owner, n.target);
                if (p.objects.containsKey(target)) {
                    String port = p.combinations.mapped(owner, n.target, n.port);
                    var v = ui.trial.current(p, new InterlockingProject.Page(target, port));
                    ui.label(p.portName(target, port) + "   " + v.label);
                    if (p.inputs(target).contains(port)
                            || p.combinations.pins(target).containsKey(port))
                        ui.button("切换输入", () -> ui.test(target, port));
                }
            }
            return false;
        }
        if (n != null) {
            ui.label(title + " · #" + n.id + "  " + n.op.title);
            if (n.op == Op.READ) {
                String target = p.bus.target(owner, n.target);
                String mapped = p.combinations.mapped(owner, n.target, n.port);
                var member = p.definition(new InterlockingProject.Page(target, mapped));
                var reader =
                        member == null
                                ? StateReader.of(p, n)
                                : member.state() ? StateReader.STATE : StateReader.ATTRIBUTE;
                var choices = reader.sources(p, owner);
                var actual = new StateReader.Source(target, n.range);
                ui.options(
                        choices.stream().map(s -> s.target() + "/" + s.range()).toList(),
                        target + "/" + n.range,
                        k -> {
                            var s = InterlockingProject.Page.parse(k);
                            return new StateReader.Source(s.owner(), s.member()).label(p, owner);
                        },
                        k ->
                                change(
                                        a -> {
                                            var path = InterlockingProject.Page.parse(k);
                                            var source =
                                                    new StateReader.Source(
                                                            path.owner(), path.member());
                                            var node = a.logic.get(n.id);
                                            node.target = target;
                                            node.port = mapped;
                                            node.reader = reader;
                                            reader.select(p, node, source);
                                        }));
                if (!p.visiblePorts(owner, target, n.range).contains(mapped))
                    ui.label("缺少 " + n.port);
                if (p.objects.containsKey(target))
                    ui.options(
                            reader.ports(p, owner, actual),
                            mapped,
                            k -> p.portName(target, k),
                            k ->
                                    change(
                                            a -> {
                                                var node = a.logic.get(n.id);
                                                node.target = target;
                                                node.port = k;
                                            }));
                var page = new InterlockingProject.Page(target, mapped);
                if (p.definition(page) != null) ui.button("打开成员图", () -> ui.openPage(page));
            }
            ui.button(
                    "返回电路",
                    () -> {
                        selected = 0;
                        ui.dirtyInspector = true;
                    });
            return true;
        }
        ui.label((c.bundle ? "线束 · " : "电路 · ") + title);
        if (c.bundle) {
            for (var entry : b.terminals.entrySet()) {
                var t = entry.getValue();
                String id = entry.getKey();
                var row = TemplatePanel.row();
                row.addChild(
                        ui.library.action(
                                t.right() ? "右" : "左",
                                () ->
                                        ui.edit(
                                                () ->
                                                        p.bus.edit(owner)
                                                                .terminal(
                                                                        id,
                                                                        t.name(),
                                                                        !t.right()))));
                row.addChild(
                        ui.library.action(
                                t.name(),
                                () ->
                                        ui.prompt(
                                                "端子名",
                                                t.name(),
                                                s ->
                                                        ui.edit(
                                                                () ->
                                                                        p.bus.edit(owner)
                                                                                .terminal(
                                                                                        id,
                                                                                        s,
                                                                                        t
                                                                                                .right())))));
                row.addChild(
                        ui.library.action(
                                "－", () -> ui.edit(() -> p.bus.removeTerminal(owner, id))));
                ui.row(ui.inspector, row, 18);
            }
            var row = TemplatePanel.row();
            for (boolean right : List.of(false, true))
                row.addChild(
                        ui.library.action(
                                right ? "右 ＋" : "左 ＋",
                                () ->
                                        ui.prompt(
                                                "新端子",
                                                String.valueOf((char) ('A' + b.terminals.size())),
                                                s ->
                                                        ui.edit(
                                                                () ->
                                                                        p.bus.edit(owner)
                                                                                .terminal(
                                                                                        s,
                                                                                        right)))));
            ui.row(ui.inspector, row, 18);
        }
        return false;
    }

    // The drawing belongs to the document, not to the inspector's changing node selection.
    boolean removable() {
        var c = circuit();
        return c != null && !ui.testing && !ui.readOnly()
                && (!c.bundle || !ui.project.bus.parents.containsKey(owner));
    }

    void removeDrawing() {
        if (!removable() || ui.root.drawing == null || ui.root.drawing.circuit != this) return;
        String verb = circuit().bundle ? "移除线束" : "移除电路";
        ui.confirm(ui.project.name(owner) + " · " + title, verb, () -> {
            if (removable() && ui.root.drawing != null && ui.root.drawing.circuit == this)
                ui.edit(() -> ui.project.bus.edit(owner).circuits.remove(title));
        });
    }

    private void position(Circuit c) {
        ends.clear();
        labels.clear();
        hits.clear();
        var board = ui.project.bus.board(owner);
        int right = (int) board.terminals.values().stream().filter(Terminal::right).count();
        int stride = 60 + 20 * Math.max(0, Math.max(right, board.terminals.size() - right) - 1);
        int l = 0, r = 0;
        for (var e : board.terminals.entrySet()) {
            boolean side = e.getValue().right();
            int offset = (side ? r++ : l++) * 20;
            int i = 0;
            for (var f : c.fields) {
                String id = pin(e.getKey(), f);
                var point = new Point(side ? WIDTH - 48 : 48, 90 + offset + stride * i++);
                ends.put(id, point);
                labels.put(id, e.getValue().name() + "." + f);
            }
        }
        ends.putAll(c.points);
    }

    private static int color(Value v) {
        return v == Value.ON
                ? POWER
                : v == Value.UNKNOWN ? 0xffe29d60 : v == Value.OFF ? 0xff577284 : COPPER;
    }

    private static void arrow(GuiGraphics g, int x, int y) {
        for (int i = 0; i < 4; i++) g.fill(x - i, y - i, x + i + 1, y - i + 1, DIGITAL);
    }

    private void digital(GuiGraphics g, Circuit c, int id, int x, int y) {
        var node = c.logic.get(id);
        if (node == null) return;
        int yy = node.y + 14;
        int bend = (yy + y) / 2;
        line(g, node.x, yy, node.x, bend, 1, DIGITAL);
        line(g, node.x, bend, x, bend, 1, DIGITAL);
        line(g, x, bend, x, y, 1, DIGITAL);
        arrow(g, x, y);
    }

    private static final DesignTrial.CircuitSample EMPTY = new DesignTrial.CircuitSample(Map.of(), Map.of());
    private DesignTrial.Snapshot drawnFrame;
    private long drawnRevision;
    private DesignTrial.CircuitSample drawnSample;

    private DesignTrial.CircuitSample sample() {
        if (!ui.testing) return EMPTY;
        var frame = ui.trial.snapshot();
        if (drawnFrame != frame || drawnRevision != ui.revision()) {
            drawnSample = ui.trial.sample(ui.project, owner, title, frame);
            drawnFrame = frame;
            drawnRevision = ui.revision();
        }
        return drawnSample;
    }

    private void draw(GuiGraphics g) {
        var c = circuit();
        position(c);
        var font = Minecraft.getInstance().font;
        var sample = sample();
        var levels = sample.levels();
        g.pose().pushPose();
        g.pose().translate(dx, dy, 0);
        g.pose().scale(zoom, zoom, 1);
        for (int x = (int) (-dx / zoom) / 16 * 16; x < (w - dx) / zoom; x += 16)
            for (int y = (int) (-dy / zoom) / 16 * 16; y < (h - dy) / zoom; y += 16)
                g.fill(x, y, x + 1, y + 1, 0xff2c4250);
        for (var wire : c.wires) {
            var a = ends.get(wire.a());
            var b = ends.get(wire.b());
            if (a == null || b == null) continue;
            int ca = color(levels.get(tap(title, wire.a()))),
                    cb = color(levels.get(tap(title, wire.b())));
            if (!wire.contact()) line(g, a.x(), a.y(), b.x(), b.y(), 1.4f, ca);
            else {
                int x = (a.x() + b.x()) / 2, y = (a.y() + b.y()) / 2;
                int sign = a.x() <= b.x() ? 1 : -1;
                line(g, a.x(), a.y(), x - sign * 9, y, 1.3f, ca);
                line(g, x + sign * 9, y, b.x(), b.y(), 1.3f, cb);
                Value control =
                        sample.digital()
                                .getOrDefault(
                                        wire.control(), ui.testing ? Value.UNKNOWN : Value.OFF);
                if (wire.inverted()) control = control.inverse();
                line(
                        g,
                        x - sign * 9,
                        y,
                        x + sign * 9,
                        control == Value.ON ? y : y - 7,
                        1.6f,
                        control == Value.UNKNOWN ? DIGITAL : INK);
                for (int xx : new int[] {x - 9, x + 9}) g.fill(xx - 2, y - 2, xx + 2, y + 2, INK);
                digital(g, c, wire.control(), x, y - 11);
                g.renderOutline(x - 3, y - 13, 7, 6, wire.control() < 1 ? 0xffff7267 : DIGITAL);
                hits.add(new Hit(x, y - 11, "", 0, -1, wire));
            }
        }
        ends.forEach(
                (id, q) -> {
                    int x = q.x(), y = q.y();
                    int color = color(levels.get(tap(title, id)));
                    g.fill(x - 2, y - 2, x + 3, y + 3, color);
                    if (labels.containsKey(id)) {
                        String s = font.plainSubstrByWidth(labels.get(id), 39);
                        text(g, s, x < WIDTH / 2 ? x - 6 - font.width(s) : x + 7, y - 4, INK);
                        if (ui.testing)
                            text(
                                    g,
                                    levels.get(tap(title, id)) == Value.UNKNOWN
                                            ? "?"
                                            : levels.get(tap(title, id)).label,
                                    x - 3,
                                    y - 16,
                                    color);
                    }
                    hits.add(new Hit(x, y, id, 0, -1, null));
                });
        for (var f : c.feeds) {
            var q = ends.get(f.point());
            if (q != null) digital(g, c, f.source(), q.x(), q.y() - 3);
        }
        var connected = c.connections();
        for (var n : c.logic.nodes)
            for (int j = 0; j < n.sources.size(); j++)
                digital(g, c, n.sources.get(j), CircuitPlacement.pinX(n, j), n.y - 14);
        for (var n : c.logic.nodes) {
            int x = n.x, y = n.y;
            String name = n.op.title;
            if (n.op == Op.READ) {
                String target = ui.project.bus.target(owner, n.target);
                String port = ui.project.combinations.mapped(owner, n.target, n.port);
                name =
                        ui.project.visiblePorts(owner, target, n.range).contains(port)
                                ? ui.project.portName(target, port)
                                : "缺少 " + n.port;
                if (CircuitBoard.isTap(n.port)) {
                    String prefix = "%" + title + ":";
                    var pt =
                            n.port.startsWith(prefix)
                                    ? ends.get(n.port.substring(prefix.length()))
                                    : null;
                    if (pt != null) {
                        line(g, pt.x(), pt.y(), x, y - 12, 1, DIGITAL);
                        arrow(g, x, y - 12);
                        name = "取电";
                    }
                }
            }
            if (ui.testing) {
                Value value = sample.digital().get(n.id);
                name =
                        font.plainSubstrByWidth(name, 65)
                                + "  "
                                + (value == Value.UNKNOWN ? "?" : value.label);
            }
            name = font.plainSubstrByWidth(name, 80);
            g.fill(x - 43, y - 10, x + 43, y + 10, 0xff223849);
            g.renderOutline(x - 43, y - 10, 86, 20, selected == n.id ? 0xffffcc7b : 0xff537c96);
            text(g, name, x - font.width(name) / 2, y - 4, INK);
            hits.add(new Hit(x, y, "", n.id, -2, null));
            for (int j = 0; j < n.sources.size(); j++) {
                int xx = CircuitPlacement.pinX(n, j);
                if (n.sources.get(j) == 0) g.renderOutline(xx - 2, y - 15, 5, 5, DIGITAL);
                else g.fill(xx - 2, y - 15, xx + 3, y - 10, DIGITAL);
                hits.add(new Hit(xx, y - 13, "", n.id, j, null));
            }
            if (connected.contains(n.id)) g.fill(x - 2, y + 10, x + 3, y + 15, DIGITAL);
            else g.renderOutline(x - 2, y + 10, 5, 5, DIGITAL);
            hits.add(new Hit(x, y + 13, "", n.id, -1, null));
        }
        if (from != null) {
            if (from.socket == -2) g.renderOutline(mx - 43, my - 10, 86, 20, DIGITAL);
            else line(g, from.x, from.y, mx, my, 1.5f, from.pin.isEmpty() ? DIGITAL : COPPER);
        }
        g.pose().popPose();
    }

    private Hit hit() {
        for (var h : hits.reversed()) {
            if (h.socket == -2) {
                if (Math.abs(mx - h.x) < 43 && Math.abs(my - h.y) < 10) return h;
            } else if (Math.hypot(mx - h.x, my - h.y) < 6) return h;
        }
        Hit closest = null;
        double distance = 5;
        for (var wire : circuit().wires) {
            Point a = ends.get(wire.a()), b = ends.get(wire.b());
            if (a == null || b == null) continue;
            double x = b.x() - a.x(), y = b.y() - a.y();
            double t =
                    Math.clamp(
                            ((mx - a.x()) * x + (my - a.y()) * y) / Math.max(1, x * x + y * y),
                            0d,
                            1d);
            double d = Math.hypot(mx - a.x() - x * t, my - a.y() - y * t);
            if (d < distance) {
                closest =
                        new Hit(
                                (int) Math.round(a.x() + x * t),
                                (int) Math.round(a.y() + y * t),
                                "",
                                0,
                                -3,
                                wire);
                distance = d;
            }
        }
        return closest;
    }

    private void press(UIEvent e) {
        mouse(e);
        startX = x(e);
        startY = y(e);
        from = null;
        panning = false;
        var item = hit();
        if (e.button == 1) {
            if (!ui.readOnly() && !ui.testing) context(e, item);
            return;
        }
        if (item == null || e.button != 0) {
            selected = 0;
            ui.dirtyInspector = true;
            panning = true;
            startX = x(e);
            startY = y(e);
            ox = dx;
            oy = dy;
            return;
        }
        selected = item.node;
        ui.select(owner);
        if (!ui.testing && !ui.readOnly()) from = item;
    }

    private void context(UIEvent event, Hit hit) {
        var m = TreeBuilder.Menu.start();
        int x = mx, y = my;
        if (hit == null) {
            m.leaf("添加接线点", () -> change(c -> c.point(x, y)));
            m.leaf("图形居中", this::reset);
        } else if (hit.wire != null) {
            var wire = hit.wire;
            if (!wire.contact()) m.leaf("添加接线点", () -> change(c -> c.split(wire, hit.x, hit.y)));
            m.leaf(
                    wire.contact() ? "换成导线" : "插入接点",
                    () -> change(c -> replace(c, wire, wire.contact() ? 0 : -1, false)));
            if (wire.contact())
                m.leaf(
                        "常开 / 常闭",
                        () -> change(c -> replace(c, wire, wire.control(), !wire.inverted())));
            m.leaf("断开", () -> change(c -> c.wires.remove(wire)));
        } else if (!hit.pin.isEmpty()) {
            for (var feed : circuit().feeds)
                if (feed.point().equals(hit.pin))
                    m.leaf("撤掉供电 #" + feed.source(), () -> change(c -> c.feeds.remove(feed)));
            m.leaf("从此处取电", () -> change(c -> tapNode(c, hit.pin, x, y + 36)));
            m.leaf(
                    "查看取电引用",
                    () -> {
                        ui.select(owner);
                        ui.references(tap(title, hit.pin));
                    });
            if (circuit().points.containsKey(hit.pin))
                m.leaf("删除接线点", () -> change(c -> c.removePoint(hit.pin)));
        } else if (hit.node != 0) {
            if (hit.socket >= 0)
                m.leaf(
                        "拔下输入",
                        () -> change(c -> c.logic.wire(0, c.logic.get(hit.node), hit.socket)));
            m.leaf("删除节点", () -> change(c -> {
                c.removeNode(c.logic.get(hit.node));
                if (selected == hit.node) selected = 0;
            }));
        }
        ui.browser.menu(event, m);
    }

    private static void replace(Circuit c, Wire w, int control, boolean invert) {
        c.wires.set(c.wires.indexOf(w), new Wire(w.a(), w.b(), control, invert));
    }

    private static String point(Circuit c, Hit h) {
        if (!h.pin.isEmpty()) return h.pin;
        if (h.wire != null) return c.split(h.wire, h.x, h.y);
        throw new IllegalArgumentException("请选择导线或端子");
    }

    private int tapNode(Circuit c, String pin, int x, int y) {
        return c.logic.add(Op.READ, owner, tap(title, pin), x, y).id;
    }

    private void release(UIEvent e) {
        panning = false;
        var start = from;
        from = null;
        if (start == null || e.button != 0) return;
        mouse(e);
        if (Math.hypot(x(e) - startX, y(e) - startY) < 3) return;
        var end = hit();
        if (start.socket == -2) {
            change(
                    c -> {
                        var n = c.logic.get(start.node);
                        n.x = mx;
                        n.y = my;
                    });
            return;
        }
        if (start.socket >= 0 || start.socket == -1 && start.wire != null) return;
        change(
                c -> {
                    if (end != null && (end.socket >= 0 || end.wire != null && end.socket == -1)) {
                        int source =
                                start.node != 0
                                        ? start.node
                                        : tapNode(c, point(c, start), start.x, start.y + 32);
                        if (end.wire != null) replace(c, end.wire, source, end.wire.inverted());
                        else c.logic.wire(source, c.logic.get(end.node), end.socket);
                    } else if (start.node != 0) {
                        if (end == null) return;
                        var feed = new Feed(point(c, end), start.node);
                        if (!c.feeds.contains(feed)) c.feeds.add(feed);
                    } else {
                        if (end != null && start.wire != null && start.wire.equals(end.wire))
                            return;
                        String a = point(c, start);
                        String b = end == null ? c.point(mx, my) : point(c, end);
                        c.connect(a, b);
                    }
                });
    }
}
