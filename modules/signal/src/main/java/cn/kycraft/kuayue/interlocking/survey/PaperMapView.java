package cn.kycraft.kuayue.interlocking.survey;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.Icons;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.GraphView;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.mojang.math.Axis;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Supplier;

/** LDLib handles pointer capture, dragging and cursor-anchored zoom for both views. */
public final class PaperMapView extends GraphView {
    public static PaperMapView preview(SurveyDocument document, boolean named) {
        return preview(document, named, true);
    }

    public static PaperMapView preview(SurveyDocument document, boolean named, boolean captions) {
        var sheet = document.copy();
        if (!named) {
            sheet.stocks.clear();
            sheet.lines.clear();
            sheet.routes.clear();
        }
        var map = PaperDiagram.of(List.of(new StationSheet(sheet)), null);
        var preview = new PaperMapView(() -> map, captions);
        preview.lessonPreview = true;
        return preview;
    }

    /** A fixed crop of the original sheet, using the same strokes and symbols as the editor. */
    public static PaperMapView previewDetail(SurveyDocument document, Vec3 centre, double span) {
        var detail = preview(document, false);
        detail.centre = centre;
        detail.span = span;
        return detail;
    }

    private SurveyOverview overview;
    private Supplier<Map<UUID, Integer>> highlights;

    /** Pan and zoom the network while picking station labels, dots or station rails. */
    public static PaperMapView network(SurveyOverview overview, Supplier<Map<UUID, Integer>> highlights,
            java.util.function.Consumer<UUID> select) {
        var diagram = new PaperDiagram();
        for (var station : overview.stations()) {
            diagram.origins.put(station.id(), station.name());
            diagram.bounds.add(station.point());
        }
        for (var stroke : overview.strokes()) {
            var base = stroke.visit() == null;
            var line = new PaperDiagram.Stroke(stroke.points(), base ? PaperDiagram.RAIL : PaperDiagram.MAIN,
                    base ? 1.5 : 4);
            diagram.strokes.add(line);
            diagram.bounds.addAll(line.points());
            diagram.owners.put(line, base ? stroke.station() : stroke.visit());
        }
        var graph = new PaperMapView(() -> diagram, true);
        graph.overview = overview;
        graph.highlights = highlights;
        return graph.selection(() -> null, ids -> {
            if (ids.size() == 1) select.accept(ids.getFirst());
        });
    }

    /** Caller-drawn annotations use the survey map's actual pan, zoom, projection and clipping. */
    @FunctionalInterface
    public interface Overlay {
        void draw(GuiGraphics graphics, float mouseX, float mouseY,
                java.util.function.ToDoubleFunction<Vec3> x, java.util.function.ToDoubleFunction<Vec3> y);
    }

    private Overlay overlay;
    private Runnable pick;

    /** Create an interactive drawing with an optional initial crop around the selected record. */
    public static PaperMapView annotated(SurveyOverview data, Vec3 centre, double span, Overlay overlay, Runnable pick) {
        var graph = network(data, Map::of, id -> {});
        graph.centre = centre;
        graph.span = span;
        graph.overlay = overlay;
        graph.pick = pick;
        graph.graphViewStyle(s -> s.maxScale(512f));
        return graph;
    }

    private Vec3 centre;
    private double span;

    public void preview(GuiGraphics g, int x, int y, int w, int h, float partial) {
        drawMap(g, -1, -1, x, y, w, h, partial);
    }

    private final Supplier<PaperDiagram> diagram;
    private final boolean captions;
    private boolean lessonPreview;
    private static final int[] LABEL_OFFSETS = {-12, 4, -24, 16};
    private static final IGuiTexture BOUNDARY_RING =
            Icons.icon("circle").copy().setColor(0xff000000 | PaperDiagram.OPEN_BOUNDARY);
    private Supplier<UUID> focus = () -> null;
    private java.util.function.Consumer<List<UUID>> choose;
    private List<UUID> hit = List.of();
    private float downX, downY;

    PaperMapView selection(Supplier<UUID> current, java.util.function.Consumer<List<UUID>> select) {
        focus = current;
        choose = select;
        addEventListener(
                com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_DOWN,
                e -> {
                    downX = e.x;
                    downY = e.y;
                });
        addEventListener(
                com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.MOUSE_UP,
                e -> {
                    if (e.button != 0 || Math.hypot(e.x - downX, e.y - downY) >= 3) return;
                    if (pick != null) pick.run();
                    else if (choose != null && !hit.isEmpty()) choose.accept(hit);
                });
        return this;
    }

    private PaperDiagram drawing;
    private PaperDiagram.View view;
    private float width, height;
    private List<PaperDiagram.Caption> labels = List.of();

    private record VisibleSymbol(
            PaperSymbols.Marker marker, PaperSymbols.Glyph glyph, ScreenRectangle box) {}

    private final List<VisibleSymbol> visibleSymbols = new ArrayList<>();
    private float lastScale = Float.NaN, lastX, lastY;
    private double lastLeft, lastTop;

    PaperMapView(Supplier<PaperDiagram> diagram, boolean captions) {
        this.diagram = diagram;
        this.captions = captions;
        setId("railway_map");
        graphViewStyle(s -> s.minScale(.25f).maxScale(12f).allowPan(true).allowZoom(true));
        style(s -> s.backgroundTexture(this::drawMap));
    }

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        // drawMap paints the whole sheet. Skip GraphView's grid across LDLib's texture and line APIs.
    }

    static Button windowButton(IGuiTexture icon, String tooltip, Runnable action) {
        var button = new Button().noText().setOnClick(e -> action.run());
        var glyph =
                new UIElement()
                        .layout(l -> l.width(9).height(9))
                        .style(s -> s.backgroundTexture(icon));
        button.addChild(glyph);
        button.style(s -> s.tooltips(Component.literal(tooltip)));
        return button;
    }

    static void open(Supplier<PaperDiagram> diagram) {
        open(diagram, null);
    }

    static void open(
            Supplier<PaperDiagram> diagram, java.util.function.Consumer<List<UUID>> select) {
        var root = new UIElement().layout(l -> l.widthPercent(100).heightPercent(100));
        var graph = new PaperMapView(diagram, true).selection(() -> null, select);
        root.addChild(graph.layout(l -> l.widthPercent(100).heightPercent(100)));
        var mc = Minecraft.getInstance();
        root.addChild(
                windowButton(Icons.WINDOW_RESTORE, "返回图册", mc::popGuiLayer)
                        .layout(
                                l ->
                                        l.positionType(TaffyPosition.ABSOLUTE)
                                                .right(4)
                                                .top(4)
                                                .width(18)
                                                .height(16)));
        var ui =
                UI.of(
                        root,
                        List.of(StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.MC)),
                        size -> size);
        mc.pushGuiLayer(
                new ModularUIScreen(ModularUI.of(ui), Component.literal("线路图")) {
                    @Override
                    public void onClose() {
                        mc.popGuiLayer();
                    }
                });
    }

    private void drawMap(
            GuiGraphics g, float mx, float my, float x, float y, float w, float h, float tick) {
        if (w < 1 || h < 1) return;
        var d = diagram.get();
        int radius = captions ? 10 : 6;
        if (d != drawing || width != w || height != h) {
            int padding =
                    captions
                            ? (d.markers.isEmpty() ? 18 : 56)
                            : d.openBoundaries.isEmpty() ? 4 : radius + 1;
            view =
                    centre == null
                            ? d.view(w, h, Math.min(padding, Math.min(w, h) / 4), captions)
                            : new PaperDiagram.View(
                                    centre.x, centre.z, w / span, w / span, w / 2, h / 2);
            if (captions && d != drawing) {
                labels =
                        d.labels.stream()
                                .distinct()
                                .sorted(Comparator.comparing(l -> !l.priority()))
                                .toList();
            }
            lastScale = Float.NaN;
            drawing = d;
            width = w;
            height = h;
        }
        float scale = getScale();
        double left = x - scale * getOffsetX(), top = y - scale * getOffsetY();
        g.fill((int) x, (int) y, (int) (x + w), (int) (y + h), 0xff161616);
        g.enableScissor((int) x, (int) y, (int) Math.ceil(x + w), (int) Math.ceil(y + h));
        var pose = g.pose();
        var hovered = new LinkedHashSet<UUID>();
        UUID selected = focus.get();
        if (!d.origins.isEmpty() && mx >= x && mx < x + w && my >= y && my < y + h) {
            double best = 5;
            for (var line : d.strokes) {
                if (line.color() != PaperDiagram.RAIL || d.owners.get(line) == null) continue;
                for (int i = 1; i < line.points().size(); i++) {
                    var a = line.points().get(i - 1);
                    var b = line.points().get(i);
                    double ax = left + scale * view.x(a), ay = top + scale * view.y(a);
                    double dx = left + scale * view.x(b) - ax, dy = top + scale * view.y(b) - ay;
                    double t =
                            Math.clamp(
                                    ((mx - ax) * dx + (my - ay) * dy)
                                            / Math.max(.00001, dx * dx + dy * dy),
                                    0d,
                                    1d);
                    double distance = Math.hypot(mx - ax - t * dx, my - ay - t * dy);
                    if (distance > best + .2) continue;
                    if (distance < best - .2) hovered.clear();
                    best = Math.min(best, distance);
                    hovered.add(d.owners.get(line));
                }
            }
        }
        hit = List.copyOf(hovered);
        if (selected != null) {
            hovered.clear();
            hovered.add(selected);
        }
        Map<UUID, Integer> colors = highlights == null ? null : highlights.get();
        for (var line : d.strokes) {
            var owner = d.owners.get(line);
            boolean lit = hovered.contains(owner);
            int color = line.color();
            if (colors != null && color == PaperDiagram.MAIN) {
                if (!colors.containsKey(owner)) continue;
                color = colors.get(owner);
                lit = true;
            }
            for (int i = 1; i < line.points().size(); i++) {
                var a = line.points().get(i - 1);
                var b = line.points().get(i);
                double ax = left + scale * view.x(a), ay = top + scale * view.y(a);
                double bx = left + scale * view.x(b), by = top + scale * view.y(b);
                if (Math.max(ax, bx) < x - 3
                        || Math.min(ax, bx) > x + w + 3
                        || Math.max(ay, by) < y - 3
                        || Math.min(ay, by) > y + h + 3) continue;
                float length = (float) Math.hypot(bx - ax, by - ay);
                if (length == 0) continue;
                float thickness =
                        (float)
                                Math.max(
                                        .65,
                                        Math.min(line.width() * scale, 5) * (captions ? .70 : .48));
                pose.pushPose();
                pose.translate(ax, ay, 0);
                pose.mulPose(Axis.ZP.rotation((float) Math.atan2(by - ay, bx - ax)));
                pose.scale(length, lit ? thickness + 1 : thickness, 1);
                pose.translate(0, -.5, 0);
                g.fill(
                        0,
                        0,
                        1,
                        1,
                        color | (hovered.isEmpty() || lit ? 0xff000000 : 0x33000000));
                pose.popPose();
            }
        }
        for (var id : hovered)
            for (var end : d.ends.getOrDefault(id, List.of())) {
                float cx = (float) (left + scale * view.x(end)),
                        cy = (float) (top + scale * view.y(end));
                BOUNDARY_RING.draw(g, mx, my, cx - 6, cy - 6, 12, 12, tick);
            }
        var used = new ArrayList<ScreenRectangle>();
        for (var boundary : d.openBoundaries.values()) {
            float cx = (float) (left + scale * view.x(boundary));
            float cy = (float) (top + scale * view.y(boundary));
            if (cx + radius < x || cx - radius > x + w || cy + radius < y || cy - radius > y + h)
                continue;
            BOUNDARY_RING.draw(g, mx, my, cx - radius, cy - radius, 2 * radius, 2 * radius, tick);
            if (captions)
                used.add(
                        new ScreenRectangle(
                                Math.round(cx) - radius,
                                Math.round(cy) - radius,
                                2 * radius,
                                2 * radius));
        }
        if (lastScale != scale || lastX != x || lastY != y || lastLeft != left || lastTop != top) {
            visibleSymbols.clear();
            for (var marker : d.markers.values()) {
                double px = left + scale * view.x(marker.point()),
                        py = top + scale * view.y(marker.point());
                if (px < x - 200 || py < y - 200 || px > x + w + 200 || py > y + h + 200) continue;
                var glyph =
                        marker.project(
                                view, left, top, scale, captions ? Math.clamp(scale, 1, 1.8) : .55);
                var bounds = symbolBounds(glyph);
                if (bounds.right() < x
                        || bounds.left() > x + w
                        || bounds.bottom() < y
                        || bounds.top() > y + h) continue;
                visibleSymbols.add(new VisibleSymbol(marker, glyph, bounds));
            }
            lastScale = scale;
            lastX = x;
            lastY = y;
            lastLeft = left;
            lastTop = top;
        }
        var tooltip = new ArrayList<Component>();
        for (var symbol : visibleSymbols) {
            var marker = symbol.marker();
            var box = symbol.box();
            PaperSymbolRenderer.drawSymbol(g, symbol.glyph(), 0xff000000 | PaperDiagram.WHITE);
            used.add(box);
            if (mx >= x
                    && my >= y
                    && mx < x + w
                    && my < y + h
                    && mx >= box.left()
                    && mx <= box.right()
                    && my >= box.top()
                    && my <= box.bottom()) {
                tooltip.clear();
                tooltip.add(
                        Component.literal(
                                marker.kind() == PaperSymbols.Kind.ELECTRICAL_JOINT
                                        ? "ZPW2000(UM71) 电气调谐信号绝缘节"
                                        : marker.label()));
                if (marker.configuration() != null) {
                    var config = marker.configuration();
                    tooltip.add(
                            Component.literal(
                                    (config.highPost() ? "高柱" : "矮型")
                                            + " · "
                                            + (config.alignTop() ? "顶部对齐" : "底部对齐")));
                    for (int i = 0; i < config.columns().size(); i++)
                        tooltip.add(
                                Component.literal(
                                        "第 "
                                                + (i + 1)
                                                + " 柱（自上而下）  "
                                                + config.columns().get(i).codes()));
                }
            }
        }
        if (captions) {
            var font = Minecraft.getInstance().font;
            // Signal identities are placed before route captions, and never over the actual symbol.
            for (var entry : visibleSymbols) {
                String text = entry.marker().label();
                if (text.isEmpty()) continue;
                var anchor = entry.glyph().caption();
                int tw = font.width(text);
                int lx =
                        Math.clamp(
                                (int) anchor.x() - tw / 2,
                                (int) x + 2,
                                (int) Math.max(x + 2, x + w - tw - 2));
                for (int dy : new int[] {0, -12, 12, -24, 24, -36, 36}) {
                    int ly = (int) anchor.y() - 4 + dy;
                    if (ly < y + 2 || ly + 10 > y + h) continue;
                    var box = new ScreenRectangle(lx - 1, ly - 1, tw + 2, 11);
                    if (used.stream().anyMatch(box::overlaps)) continue;
                    used.add(box);
                    g.drawString(font, text, lx, ly, 0xff000000 | PaperDiagram.WHITE, true);
                    break;
                }
            }
            if (overview != null) {
                for (var station : overview.stations()) {
                    int cx = (int) (left + scale * view.x(station.point()));
                    int cy = (int) (top + scale * view.y(station.point()));
                    if (cx < x || cx > x + w || cy < y || cy > y + h) continue;
                    int tw = font.width(station.name());
                    int lx = Math.clamp(cx - tw / 2, (int) x + 2, (int) Math.max(x + 2, x + w - tw - 2));
                    int ly = cy - 16;
                    for (int dy : new int[] {-16, 8, -29, 21, -42, 34}) {
                        var box = new ScreenRectangle(lx - 2, cy + dy - 1, tw + 4, 11);
                        if (cy + dy < y || cy + dy + 10 > y + h || used.stream().anyMatch(box::overlaps)) continue;
                        ly = cy + dy;
                        used.add(box);
                        break;
                    }
                    if (mx >= x && mx < x + w && my >= y && my < y + h
                            && (Math.hypot(mx - cx, my - cy) <= 6
                            || mx >= lx && mx <= lx + tw && my >= ly && my <= ly + 10))
                        hit = List.of(station.id());
                    int color = 0xff000000 | colors.getOrDefault(station.id(), PaperDiagram.WHITE);
                    g.fill(cx - 4, cy - 4, cx + 4, cy + 4, 0xff151515);
                    g.fill(cx - 3, cy - 3, cx + 3, cy + 3, color);
                    g.fill(lx - 1, ly - 1, lx + tw + 1, ly + 9, 0xcc151515);
                    g.drawString(font, station.name(), lx, ly, color, true);
                }
            }
            var lastLineLabels =
                    new HashMap<String, List<net.minecraft.client.gui.navigation.ScreenPosition>>();
            if (d.stationNames.size() > 1) {
                for (var station : d.stationNames) {
                    int cx = (int) (left + scale * view.x(station.point()));
                    int cy = (int) (top + scale * view.y(station.point())) - 31;
                    int tw = font.width(station.text()) * 2;
                    int lx = cx - tw / 2;
                    if (lx + tw < x || lx > x + w || cy + 20 < y || cy > y + h) continue;
                    used.add(new ScreenRectangle(lx - 2, cy - 2, tw + 4, 22));
                    pose.pushPose();
                    pose.translate(lx, cy, 0);
                    pose.scale(2, 2, 1);
                    g.drawString(font, station.text(), 0, 0, 0xfff5f5ed, true);
                    pose.popPose();
                }
            }
            for (var label : labels) {
                int px = (int) (left + scale * view.x(label.point())),
                        py = (int) (top + scale * view.y(label.point()));
                if (px < x || py < y || px >= x + w || py >= y + h) continue;
                boolean lineName =
                        d.stationNames.size() > 1 && label.kind() == PaperDiagram.LabelKind.LINE;
                if (lineName
                        && lastLineLabels.getOrDefault(label.text(), List.of()).stream()
                                .anyMatch(
                                        previous ->
                                                Math.hypot(previous.x() - px, previous.y() - py)
                                                        < 155)) continue;
                int tw = font.width(label.text());
                int anchor =
                        label.beforeBreak() == null
                                ? tw / 2
                                : font.width(label.beforeBreak() + " ") + font.width("|") / 2;
                int lx =
                        label.beforeBreak() == null
                                ? Math.clamp(px - anchor, (int) x, (int) Math.max(x, x + w - tw))
                                : px - anchor;
                for (int dy : LABEL_OFFSETS) {
                    int ly = py + dy;
                    if (ly < y + 2 || ly + 10 > y + h) continue;
                    var box = new ScreenRectangle(lx - 1, ly - 1, tw + 2, 11);
                    if (used.stream().anyMatch(box::overlaps)) continue;
                    used.add(box);
                    if (lineName)
                        lastLineLabels
                                .computeIfAbsent(label.text(), k -> new ArrayList<>())
                                .add(
                                        new net.minecraft.client.gui.navigation.ScreenPosition(
                                                px, py));
                    g.drawString(font, label.text(), lx, ly, label.color() | 0xff000000, true);
                    break;
                }
            }
            if (!lessonPreview && !visibleSymbols.isEmpty())
                g.drawString(
                        font,
                        "信号机  类型-编号      电气绝缘  线路两侧实心点      黄色圈  图纸未接续边界",
                        (int) x + 8,
                        (int) (y + h) - 12,
                        0xffbbbbbb,
                        true);
        }
        if (overlay != null) {
            boolean inside = mx >= x && mx < x + w && my >= y && my < y + h;
            overlay.draw(g, inside ? mx : Float.NaN, inside ? my : Float.NaN,
                    point -> left + scale * view.x(point), point -> top + scale * view.y(point));
        }
        g.disableScissor();
        for (var id : hit) {
            var origin = d.origins.get(id);
            if (origin != null) tooltip.add(Component.literal(origin));
        }
        if ((captions || !hit.isEmpty()) && !tooltip.isEmpty())
            g.renderTooltip(
                    Minecraft.getInstance().font, tooltip, Optional.empty(), (int) mx, (int) my);
    }

    private static ScreenRectangle symbolBounds(PaperSymbols.Glyph glyph) {
        double x0 = Double.POSITIVE_INFINITY, y0 = x0, x1 = -x0, y1 = -x0;
        for (var line : glyph.lines())
            for (var p : List.of(line.a(), line.b())) {
                x0 = Math.min(x0, p.x() - 1);
                y0 = Math.min(y0, p.y() - 1);
                x1 = Math.max(x1, p.x() + 1);
                y1 = Math.max(y1, p.y() + 1);
            }
        for (var c : glyph.circles()) {
            x0 = Math.min(x0, c.centre().x() - c.radius() - 1);
            y0 = Math.min(y0, c.centre().y() - c.radius() - 1);
            x1 = Math.max(x1, c.centre().x() + c.radius() + 1);
            y1 = Math.max(y1, c.centre().y() + c.radius() + 1);
        }
        return new ScreenRectangle(
                (int) Math.floor(x0),
                (int) Math.floor(y0),
                (int) Math.ceil(x1) - (int) Math.floor(x0),
                (int) Math.ceil(y1) - (int) Math.floor(y0));
    }
}
