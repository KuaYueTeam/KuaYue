package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Map layer for the survey view. LDLib handles the workspace and logic pages. */
final class StationMap extends UIElement {
    final String busId;
    private String hitSpan = "";
    private int W = 1, H = 1;
    private final DesignLayout editor;
    private float zoom = 1, dx, dy, lastX, lastY, startX, startY;
    private boolean down, moved, selecting;
    private String dragId = "";
    final Set<String> selectedDevices = new LinkedHashSet<>();

    private DesignTrial.Snapshot frame;
    private cn.kycraft.kuayue.interlocking.plan.InterlockingPlan geometry;
    private InterlockingProject compared;
    private final Map<String, Vec3> positions = new LinkedHashMap<>();

    private record Hit(String id, int left, int top, int right, int bottom) {}

    private record Annotation(String id, Kind kind, String text, int x, int y, int color) {}

    private final DrawingLabels labels = new DrawingLabels();
    private final List<Hit> hits = new ArrayList<>();
    private double minX, minZ, sx, sz;

    StationMap(DesignLayout editor) {
        this(editor, "");
    }

    StationMap(DesignLayout editor, String busId) {
        this.busId = busId;
        if (!busId.isEmpty()) {
            layout(l -> l.flex(1).widthPercent(100));
            addEventListener(
                    UIEvents.DRAG_PERFORM,
                    e -> {
                        if (editor.testing) return;
                        var target = hit(x(e), y(e));
                        var payload = e.dragHandler.draggingObject;
                        e.stopPropagation();
                        editor.attempt(() -> editor.wiring.drop(busId, payload, target, hitSpan));
                    });
        }
        this.editor = editor;
        setId("interlocking_canvas");
        style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, t) -> {
                                    frame = editor.trial.snapshot();
                                    var plan = editor.project == null ? null : editor.project.plan;
                                    if ((int) w != W || (int) h != H || geometry != plan || compared != editor.update) {
                                        boolean keep = (int) w == W && (int) h == H && compared == editor.update
                                                && geometry != null && plan != null
                                                && geometry.spans.equals(plan.spans) && geometry.devices.equals(plan.devices);
                                        compared = editor.update;
                                        geometry = plan;
                                        W = (int) w;
                                        H = (int) h;
                                        if (!keep) reset();
                                    }
                                    g.pose().pushPose();
                                    g.pose().translate(x, y, 0);
                                    g.fill(0, 0, W, H, 0xff101b24);
                                    if (editor.project != null) map(g);
                                    g.pose().popPose();
                                }));
        addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    float z = Math.clamp(zoom * (float) Math.exp(e.deltaY * .18), .16f, 18f);
                    float x = x(e), y = y(e);
                    dx = x - (x - dx) * z / zoom;
                    dy = y - (y - dy) * z / zoom;
                    zoom = z;
                    e.stopPropagation();
                });
        addEventListener(UIEvents.MOUSE_DOWN, this::press);
        addEventListener(UIEvents.MOUSE_MOVE, this::move);
        addEventListener(UIEvents.MOUSE_UP, this::release);
        addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    editor.hovered = "";
                    down = false;
                });
    }

    private float x(UIEvent e) {
        return getLocalMouse(e.x, e.y).x - getPositionX();
    }

    private float y(UIEvent e) {
        return getLocalMouse(e.x, e.y).y - getPositionY();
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

    private Collection<Span> spans() {
        var plan = editor.project.plan;
        if (!busId.isEmpty()) return plan.spans.values();
        if (editor.update == null) return plan.spans.values();
        var all = new LinkedHashMap<>(plan.spans);
        all.putAll(editor.update.plan.spans);
        return all.values();
    }

    void reset() {
        down = false;
        hitSpan = dragId = "";
        selecting = false;
        positions.clear();
        selectedDevices.clear();
        zoom = 1;
        dx = dy = 0;
        if (editor.project == null) return;
        {
            var xs = new DoubleSummaryStatistics();
            var zs = new DoubleSummaryStatistics();
            for (var span : spans())
                if (!busId.isEmpty() || editor.desk.inArea(span.area()))
                    for (var p : span.line()) {
                        xs.accept(p.x);
                        zs.accept(p.z);
                    }
            minX = xs.getMin();
            minZ = zs.getMin();
            double w = xs.getMax() - minX, h = zs.getMax() - minZ;
            sx = Math.max(1, W - 82) / Math.max(w, 1);
            sz = Math.max(1, H - 72) / Math.max(h, 1);
            double scale = Math.min(sx, sz);
            sx = Math.min(scale * 8, sx);
            sz = Math.min(scale * 8, sz);
            dx = (float) (W - w * sx) / 2;
            dy = (float) (H - h * sz) / 2;
            var devices = new LinkedHashMap<>(editor.project.plan.devices);
            if (editor.update != null && busId.isEmpty())
                devices.putAll(editor.update.plan.devices);
            for (var d : devices.values())
                if (!busId.isEmpty() || editor.desk.inArea(d.area()))
                    if (d.kind() == Kind.SIGNAL
                            || d.kind() == Kind.POINTS
                            || d.kind() == Kind.JOINT
                            || d.kind() == Kind.STOCK) positions.put(d.id(), d.point());
        }
    }

    record Viewport(float zoom, float dx, float dy, int width, int height) {}

    Viewport viewport() {
        return new Viewport(zoom, dx, dy, W, H);
    }

    void restore(Viewport v) {
        if (v.width == W && v.height == H) {
            zoom = v.zoom;
            dx = v.dx;
            dy = v.dy;
        }
    }

    void frame(String id) {
        if (editor.project == null || id == null || id.isEmpty()) return;
        var bus = editor.project.edits.buses.get(busId);
        if (bus != null && bus.children.containsKey(id)) id = bus.children.get(id).host;
        var point = positions.get(id);
        if (point != null) {
            zoom = Math.max(zoom, 2.2f);
            dx = (float) (W * .5 - (point.x - minX) * sx * zoom);
            dy = (float) (H * .5 - (point.z - minZ) * sz * zoom);
            return;
        }
        var ids = editor.desk.drawing().spanIds(id);
        var xs = new DoubleSummaryStatistics();
        var zs = new DoubleSummaryStatistics();
        for (var span : spans()) {
            if (!ids.contains(span.id())) continue;
            for (var v : span.line()) {
                xs.accept(v.x);
                zs.accept(v.z);
            }
        }
        if (xs.getCount() == 0) return;
        zoom = (float) Math.clamp(Math.min(
                (W - 76) / Math.max(1, (xs.getMax() - xs.getMin()) * sx),
                (H - 64) / Math.max(1, (zs.getMax() - zs.getMin()) * sz)), .16, 6);
        dx = (float) (W * .5 - ((xs.getMax() + xs.getMin()) * .5 - minX) * sx * zoom);
        dy = (float) (H * .5 - ((zs.getMax() + zs.getMin()) * .5 - minZ) * sz * zoom);
    }

    private void press(UIEvent e) {
        if (editor.project == null || editor.disk.waiting() && !editor.desk.preview()) return;
        if (e.button == 1 && editor.desk.cancelTool()) return;
        startX = lastX = x(e);
        startY = lastY = y(e);
        down = true;
        dragId = e.button == 0 && !editor.testing && !editor.desk.picking()
                && !editor.desk.preview() ? hit(startX, startY) : "";
        selecting = e.button == 0 && net.minecraft.client.gui.screens.Screen.hasShiftDown();
        moved = false;
    }

    private void move(UIEvent e) {
        float a = x(e), b = y(e);
        if (down) {
            if (Math.hypot(a - startX, b - startY) > 2) moved = true;
            if (moved && !selecting && !dragId.isEmpty()) {
                down = false;
                var ids =
                        selectedDevices.contains(dragId)
                                ? List.copyOf(selectedDevices)
                                : List.of(dragId);
                startDrag(
                        new ObjectBrowser.Drag(ids),
                        new com.lowdragmc.lowdraglib2.gui.texture.TextTexture(
                                editor.project.name(dragId)));
                return;
            }
            if (!selecting) {
                dx += a - lastX;
                dy += b - lastY;
            }
        }
        if (!down && editor.project != null) editor.hovered = hit(a, b);
        lastX = a;
        lastY = b;
    }

    private void release(UIEvent e) {
        if (down && selecting && e.button == 0) {
            if (moved)
                positions.forEach(
                        (id, pos) -> {
                            int x = px(pos), y = py(pos);
                            if (x >= Math.min(startX, lastX)
                                    && x <= Math.max(startX, lastX)
                                    && y >= Math.min(startY, lastY)
                                    && y <= Math.max(startY, lastY)) selectedDevices.add(id);
                        });
            else {
                String id = hit(x(e), y(e));
                if (!id.isEmpty() && !selectedDevices.add(id)) selectedDevices.remove(id);
            }
            editor.status("已选 " + selectedDevices.size() + " 个对象，可拖入对象树");
        } else if (down && !moved && e.button == 0) {
            selectedDevices.clear();
            String id = hit(x(e), y(e));
            if (editor.testing) {
                if (!id.isEmpty()) editor.select(id);
            } else if (!busId.isEmpty()) editor.select(id.isEmpty() ? busId : id);
            else if (!id.isEmpty())
                editor.attempt(
                        () -> {
                            if (!editor.desk.pick(id, hitSpan)) editor.mapPick(id);
                        });
        }
        down = false;
    }

    private String hit(double x, double y) {
        hitSpan = "";
        boolean branch = editor.desk.choosingBranch();
        if (!branch) for (var h : hits.reversed())
            if (x >= h.left && x <= h.right && y >= h.top && y <= h.bottom) {
                return h.id;
            }
        double best = branch ? 10 : 6;
        String track = null;
        for (var s : editor.project.plan.spans.values())
            if ((!busId.isEmpty() || editor.desk.inArea(s.area()))
                    && (!branch || editor.desk.normalBranch(s.id())))
                for (int i = 1; i < s.line().size(); i++) {
                    var a = s.line().get(i - 1);
                    var b = s.line().get(i);
                    double ax = px(a), ay = py(a), u = px(b) - ax, v = py(b) - ay;
                    double t =
                            Math.clamp(
                                    ((x - ax) * u + (y - ay) * v) / Math.max(.00001, u * u + v * v),
                                    0d,
                                    1d);
                    double distance = Math.hypot(x - ax - t * u, y - ay - t * v);
                    if (distance < best) {
                        best = distance;
                        track = s.track();
                        hitSpan = s.id();
                    }
                }
        return track == null ? "" : track;
    }

    private int px(Vec3 p) {
        return (int) Math.round(dx + (p.x - minX) * sx * zoom);
    }

    private int py(Vec3 p) {
        return (int) Math.round(dy + (p.z - minZ) * sz * zoom);
    }

    private void map(GuiGraphics g) {
        var project = editor.project;
        var plan = project.plan;
        // Hover describes a potential target. Keep the current route or attached assembly
        // visible until an explicit selection replaces it.
        String interest = editor.selected;
        boolean pen = editor.desk.drawingRoute();
        if (pen) interest = editor.hovered;
        var lit = editor.desk.preview() || project.station.areas.containsKey(interest)
                || pen && !plan.ways.containsKey(interest)
                ? Set.<String>of() : project.spanIds(interest);
        var route = editor.desk.active() && !pen && !editor.desk.preview()
                ? project.station.data.routes.get(editor.selected) : null;
        var compare = route != null && !editor.desk.picking() && !editor.selected.equals(editor.hovered)
                && plan.ways.containsKey(editor.hovered) ? project.spanIds(editor.hovered) : Set.<String>of();
        var flanks = new HashMap<String, Integer>();
        if (route != null) {
            for (var m : List.of(route.guards(), route.followers())) {
                int shade = m == route.guards() ? 0xfff1be5e : 0xffbc9cf4;
                for (var side : m.entrySet()) {
                    var fork = project.station.flanks.forks.get(side.getKey());
                    if (fork == null) continue;
                    flanks.put(side.getKey(), shade);
                    flanks.put((side.getValue() ? fork.reverse() : fork.normal()).span(), shade);
                }
            }
        }
        hits.clear();
        labels.start(W, H);
        var captions = new ArrayList<Annotation>();
        var instruments = new ArrayList<Annotation>();
        for (var s : spans()) {
            if (busId.isEmpty() && !editor.desk.inArea(s.area())) continue;
            boolean branch = editor.desk.normalBranch(s.id());
            boolean selected = branch || flanks.containsKey(s.id()) || lit.contains(s.id()) || compare.contains(s.id())
                    || selectedDevices.contains(s.track()) || editor.desk.preview() && editor.desk.inPreview(s.id());
            boolean occupied = editor.testing && (value(s.track(), "接收有效") != LogicGraph.Value.ON
                    || value(s.track(), "占用") != LogicGraph.Value.OFF);
            for (int i = 1; i < s.line().size(); i++) {
                var a = s.line().get(i - 1);
                var b = s.line().get(i);
                labels.rail(px(a), py(a), px(b), py(b));
                line(
                        g,
                        px(a),
                        py(a),
                        px(b),
                        py(b),
                        occupied || selected ? 3 : 1.2f,
                        occupied
                                ? TrialPanel.RED
                                : branch ? 0xff62ebff
                                : compare.contains(s.id()) ? (lit.contains(s.id()) ? 0xffffe3a6 : 0xffed9ed2)
                                : flanks.containsKey(s.id()) && !lit.contains(s.id()) ? flanks.get(s.id())
                                : editor.desk.color(s.id(), selected ? 0xff6dc5ff : 0xff8ca3b0));
            }
        }
        for (var e : positions.entrySet()) {
            String id = e.getKey();
            int x = px(e.getValue()), y = py(e.getValue());
            if (x < -60 || x > W + 60 || y < -35 || y > H + 35) continue;
            var owner =
                    editor.update != null && editor.update.plan.devices.containsKey(id)
                            ? editor.update
                            : project;
            var dev = owner.plan.devices.get(id);
            if (dev == null) continue;
            int color =
                    editor.hovered.equals(id)
                            ? 0xff62ebff
                            : editor.selected.equals(id) || selectedDevices.contains(id)
                                    ? 0xff75c9ff
                                    : plan.external.contains(id) ? 0xff9bb6c8 : 0xffcbe9ee;
            color = editor.desk.color(id, color);
            if (dev.kind() == Kind.POINTS && editor.desk.picking() && editor.desk.acceptsPoint(id))
                g.renderOutline(x - 5, y - 5, 11, 11,
                        editor.desk.sameStation(id) ? 0xff62ebff : 0xff506c7b);
            if (route != null && flanks.containsKey(id)) {
                color = flanks.get(id);
                if (route.guards().containsKey(id)) g.renderOutline(x - 5, y - 5, 11, 11, color);
                else g.fill(x - 4, y + 4, x + 5, y + 6, color);
                labels.reserve(x - 6, y - 6, x + 6, y + 7);
            }
            if (dev.kind() == Kind.SIGNAL && (pen && editor.start.equals(id) || editor.desk.grouped(id)))
                g.renderOutline(x - 5, y - 5, 11, 11, 0xff62ebff);
            if (editor.testing && (dev.kind() == Kind.SIGNAL || dev.kind() == Kind.POINTS)) {
                instruments.add(new Annotation(id, dev.kind(), "", x, y, color));
                hits.add(new Hit(id, x - 4, y - 4, x + 4, y + 4));
                continue;
            }
            if (dev.kind() == Kind.SIGNAL)
                PaperSymbolRenderer.installed(
                        g,
                        owner.plan.signals.get(id),
                        owner.plan.directions.get(id),
                        x,
                        y,
                        color,
                        (cx, cy) -> hits.add(new Hit(id, cx - 4, cy - 4, cx + 4, cy + 4)), labels::rail);
            else if (dev.kind() == Kind.JOINT) {
                g.fill(x - 1, y - 4, x + 1, y - 2, color);
                g.fill(x - 1, y + 2, x + 1, y + 4, color);
            } else
                g.fill(
                        x - 2,
                        y - 2,
                        x + 2,
                        y + 2,
                        dev.kind() == Kind.POINTS
                                        && !editor.hovered.equals(id)
                                        && !editor.selected.equals(id)
                                        && !selectedDevices.contains(id)
                                ? editor.desk.color(id, 0xff67d6ad)
                                : color);
            hits.add(new Hit(id, x - 4, y - 4, x + 4, y + 4));
            boolean selected = editor.selected.equals(id);
            if (!selected && dev.kind() == Kind.JOINT
                    && (editor.testing || !busId.isEmpty() || zoom < 1.35f)) continue;
            if (!selected && !busId.isEmpty() && zoom < 1.25f && dev.kind() == Kind.STOCK) continue;
            String label = owner.name(id);
            if (dev.kind() == Kind.SIGNAL) label = signalName(label);
            if (dev.kind() == Kind.POINTS) label = label.replace("号岔", "");
            captions.add(new Annotation(id, dev.kind(), label, x, y, color));
        }
        for (var h : hits) labels.reserve(h.left, h.top, h.right + 1, h.bottom + 1);
        for (var a : instruments) instrument(g, a.id, a.kind, a.x, a.y, a.color);
        captions.sort(Comparator.comparingInt(a ->
                a.kind == Kind.SIGNAL ? 1 : a.kind == Kind.POINTS ? 2 : 3));
        var bus = project.edits.buses.get(busId);
        if (bus != null) assembly(g, bus);
        for (var a : captions) {
            int w = Minecraft.getInstance().font.width(a.text);
            var slot = labels.place(a.x, a.y, w, 10, a.kind == Kind.SIGNAL ? 4 : 2, 2);
            if (slot == null) continue;
            int left = slot.left(), top = slot.top();
            hits.add(new Hit(a.id, left, top, left + w, top + 10));
            text(g, a.text, left, top + 1, a.color);
        }
        if (down && selecting && moved) {
            int x = (int) Math.min(startX, lastX), y = (int) Math.min(startY, lastY);
            int w = (int) Math.abs(startX - lastX), h = (int) Math.abs(startY - lastY);
            g.fill(x, y, x + w, y + h, 0x332aaeff);
            g.renderOutline(x, y, w, h, 0xff62cdfa);
        }
    }

    private static String signalName(String label) {
        for (String prefix : List.of("进站-", "出站-", "通过-"))
            if (label.startsWith(prefix)) return label.substring(prefix.length());
        return label;
    }

    private void assembly(GuiGraphics g, StationBus bus) {
        var p = editor.project;
        var font = Minecraft.getInstance().font;
        var focus = editor.selected;
        if (editor.testing && zoom < 1.5f && !bus.children.containsKey(editor.selected)) return;
        Map<String, List<String>> groups = new LinkedHashMap<>();
        bus.children.forEach(
                (id, m) -> groups.computeIfAbsent(m.site, k -> new ArrayList<>()).add(id));
        var adjacent = new HashSet<String>();
        p.bus.neighbors.forEach(
                (a, b) -> {
                    if (a.owner().equals(focus)) adjacent.add(b.owner());
                });
        // Reserve boxes in topology order, never selection order. Leaders are painted first
        // so a long connection cannot cross a different caption.
        record Box(Map<String, String> names, int left, int top) {}
        var boxes = new ArrayList<Box>();
        for (var e : groups.entrySet()) {
            if (editor.testing && zoom < 1.5f && !e.getValue().contains(editor.selected)) continue;
            var legs = p.bus.topology.legs(e.getKey());
            if (legs.isEmpty()) continue;
            p.bus.topology.orderEnd(bus, e.getKey(), e.getValue());
            var pos = legs.values().iterator().next().at();
            int x = px(pos), y = py(pos);
            int width = 0;
            var names = new LinkedHashMap<String, String>();
            for (String id : e.getValue()) {
                var i = p.edits.instances.get(id);
                String label = i == null ? p.name(id) : p.combinations.template(i.template()).id;
                if (label.equals("INDICATION_BREAK")) label = "光带分界";
                names.put(id, label);
                width += font.width(label) + 10;
            }
            var slot = labels.place(x, y, width - 2, 15, 5, 6);
            if (slot == null) continue;
            int left = slot.left(), top = slot.top();
            line(g, x, y, Math.clamp(x, left, left + width - 2), top + 7, 1, 0xff617f91);
            boxes.add(new Box(names, left, top));
        }
        for (var box : boxes) {
            int left = box.left(), top = box.top();
            for (var pair : box.names().entrySet()) {
                var id = pair.getKey();
                int w = font.width(pair.getValue()) + 8;
                int color =
                        editor.testing
                                ? (editor.hovered.equals(id) ? 0xffb9d6ed : 0xff607887)
                                : focus.equals(id)
                                        ? 0xffffcd69
                                        : editor.hovered.equals(id) ? 0xffc9e7f6
                                        : adjacent.contains(id) ? 0xff5bf1d4 : 0xffa2cee6;
                g.fill(left, top, left + w, top + 15, editor.testing ? 0xff14222c : 0xff192e3f);
                if (focus.equals(id) || adjacent.contains(id))
                    g.renderOutline(left, top, w, 15, color);
                text(g, pair.getValue(), left + 4, top + 4, color);
                hits.add(new Hit(id, left, top, left + w, top + 15));
                var m = bus.children.get(id);
                if (m.mapping.size() != p.bus.topology.directions(m).size())
                    g.fill(left + w - 3, top, left + w, top + 3, 0xfffc895a);
                left += w + 2;
            }
        }
        if (editor.testing) {
            if (bus.children.containsKey(editor.hovered)) attributes(g, editor.hovered);
            return;
        }
    }

    private LogicGraph.Value value(String owner, String port) {
        return frame.get(owner, port);
    }

    private boolean on(String owner, String port) {
        return value(owner, port) == LogicGraph.Value.ON;
    }

    private void instrument(GuiGraphics g, String id, Kind kind, int x, int y, int color) {
        var p = editor.project;
        var font = Minecraft.getInstance().font;
        boolean signal = kind == Kind.SIGNAL;
        var lamps = signal ? p.lamps(id) : List.<String>of();
        String label = p.name(id);
        if (signal) label = signalName(label);
        else label = label.replace("号岔", "");
        int nameWidth = font.width(label);
        int count = signal ? p.departure(id).directions() : 0;
        int width = nameWidth + 10 + (signal ? lamps.size() * 9 : 25) + (count > 0 ? 21 : 0);
        var slot = labels.place(x, y, width, 14, 6, 7);
        if (slot == null) {
            g.renderOutline(x - 3, y - 3, 7, 7, color);
            return;
        }
        int left = slot.left(), top = slot.top();
        int center = left + width / 2;
        line(g, x, y, center, top + 7, 1, 0xff516579);
        g.fill(x - 2, y - 2, x + 3, y + 3, color);
        g.fill(left, top, left + width, top + 14, 0xff172b36);
        boolean focused = editor.selected.equals(id) || editor.hovered.equals(id);
        g.renderOutline(left, top, width, 14, focused ? color
                : editor.trialPanel.waitingFor(id) ? TrialPanel.AMBER : 0xff3c5564);
        text(g, label, left + 3, top + 3, color);
        int start = left + nameWidth + 6;
        if (signal) {
            for (String key : lamps) {
                int cx = start + 4, cy = top + 7;
                var state = value(id, key);
                int tint = TrialPanel.lampColor(key);
                lens(
                        g,
                        cx,
                        cy,
                        state == LogicGraph.Value.ON
                                ? tint
                                : state == LogicGraph.Value.UNKNOWN ? 0xff737985 : 0xff40505b);
                if (state != LogicGraph.Value.ON) lens(g, cx, cy, 0xff09151d, 2);
                if (state == LogicGraph.Value.UNKNOWN)
                    text(g, "?", cx - 2, cy - 4, TrialPanel.GRAY);
                start += 9;
            }
            if (count > 0) {
                var pick = frame.departure(p, id);
                int fitted = RouteIndicator.mounted(count);
                int lit = RouteIndicator.lit(count, pick.selected());
                for (int i = 0; i < RouteIndicator.LENSES; i++)
                    if ((fitted & 1 << i) != 0)
                        lens(
                                g,
                                start + 5 + 6 * (i % 3),
                                top + (count < 4 ? 7 : 4 + 6 * (i / 3)),
                                (lit & 1 << i) != 0 ? 0xffffffff : 0xff526372,
                                2);
            }
        } else {
            boolean normal = on(id, "定位表示"), reverse = on(id, "反位表示");
            boolean lost = on(id, "失表示") || !on(id, "反馈有效") || normal == reverse;
            String at = on(id, "转换中") ? "转" : lost ? "失" : normal ? "定" : "反";
            int tint =
                    switch (at) {
                        case "转" -> TrialPanel.BLUE;
                        case "失" -> TrialPanel.RED;
                        case "定" -> TrialPanel.GREEN;
                        default -> TrialPanel.AMBER;
                    };
            text(g, at, start, top + 3, tint);
            boolean locked = on(id, "锁闭表示"), open = on(id, "解锁表示");
            boolean uncertain = locked == open || on(id, "锁闭未知");
            text(
                    g,
                    uncertain ? "?" : locked ? "锁" : "解",
                    start + 12,
                    top + 3,
                    uncertain ? TrialPanel.RED : locked ? TrialPanel.AMBER : TrialPanel.GRAY);
            if (!lost && !on(id, "转换中")) {
                var legs = p.bus.topology.legs(p.plan.sites.get(id));
                var site = p.plan.sites.get(id);
                var fork = p.plan.measured.get(site);
                String direction = p.normal(id);
                if (fork != null) {
                    int exit = p.provedExit(site, this::on);
                    direction = "";
                    if (exit >= 0 && id.equals(p.plan.drives(site).getFirst())) {
                        String rail = fork.exits().get(exit);
                        for (var leg : legs.values())
                            if (!fork.exits().contains(leg.rail())) {
                                direction =
                                        cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key(
                                                new java.util.TreeSet<>(List.of(leg.rail(), rail))
                                                        .toString());
                                tint = exit == fork.normal() ? TrialPanel.GREEN : TrialPanel.AMBER;
                            }
                    }
                } else if (!normal)
                    direction =
                            p.plan.arms.get(id).stream()
                                    .filter(arm -> !arm.equals(p.normal(id)))
                                    .findFirst()
                                    .orElse("");
                for (var first : legs.values())
                    for (var second : legs.values()) {
                        if (first == second || !BusTopology.arm(first, second).equals(direction))
                            continue;
                        double a = px(first.toward()) - x, b = py(first.toward()) - y;
                        double factor = Math.min(1, 12 / Math.max(.01, Math.hypot(a, b)));
                        line(g, x, y, x + factor * a, y + factor * b, 2, tint);
                    }
            }
        }
        hits.add(new Hit(id, left, top, left + width, top + 14));
    }

    private static void lens(GuiGraphics g, int x, int y, int color) {
        lens(g, x, y, color, 3);
    }

    private static void lens(GuiGraphics g, int x, int y, int color, int r) {
        for (int i = -r; i <= r; i++) {
            int half = (int) Math.sqrt(r * r + r / 2 - i * i);
            g.fill(x - half, y + i, x + half + 1, y + i + 1, color);
        }
    }

    private void attributes(GuiGraphics g, String id) {
        var p = editor.project;
        var values = frame.attributes(p, id);
        var font = Minecraft.getInstance().font;
        int rows = Math.max(1, Math.min(values.size(), (H - 28) / 12));
        int cols = Math.max(1, (values.size() + rows - 1) / rows);
        int width = Math.min(W - 6, Math.max(110, cols * 154)), height = 23 + rows * 12;
        int x =
                Math.clamp(
                        (int) lastX + 13 + width > W ? (int) lastX - width - 13 : (int) lastX + 13,
                        3,
                        Math.max(3, W - width - 3));
        int y = Math.clamp((int) lastY - 10, 3, Math.max(3, H - height - 3));
        g.fill(x, y, x + width, y + height, 0xfa131e29);
        g.renderOutline(x, y, width, height, 0xff7894aa);
        text(
                g,
                font.plainSubstrByWidth(p.name(id) + "  ·  Attribute", width - 10),
                x + 5,
                y + 5,
                0xffaacfe4);
        int index = 0;
        for (var attr : values.entrySet()) {
            int left = x + index / rows * width / cols, top = y + 18 + index % rows * 12;
            var v = attr.getValue();
            text(
                    g,
                    font.plainSubstrByWidth(attr.getKey(), Math.max(1, width / cols - 23)),
                    left + 5,
                    top,
                    0xffd6e0e8);
            text(
                    g,
                    v.label,
                    left + width / cols - 13,
                    top,
                    v == LogicGraph.Value.ON ? TrialPanel.GREEN : TrialPanel.GRAY);
            index++;
        }
        if (values.isEmpty()) text(g, "无公开属性", x + 5, y + 18, TrialPanel.GRAY);
    }

    static void line(
            GuiGraphics g, double x, double y, double a, double b, float weight, int color) {
        float length = (float) Math.hypot(a - x, b - y);
        if (length < .01) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(b - y, a - x)));
        g.pose().scale(length, weight, 1);
        g.fill(0, 0, 1, 1, color);
        g.pose().popPose();
    }

    static void text(GuiGraphics g, String label, int x, int y, int color) {
        g.drawString(Minecraft.getInstance().font, label, x, y, color, false);
    }
}
