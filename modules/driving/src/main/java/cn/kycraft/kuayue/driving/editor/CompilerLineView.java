package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.editor.CompilerLineRecords.*;
import static cn.kycraft.kuayue.driving.editor.CompilerLineRecords.Tool.*;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.BLACK;
import static cn.kycraft.kuayue.driving.editor.CompilerPaint.WHITE;
import static cn.kycraft.kuayue.driving.editor.CompilerWidgets.*;

import cn.kycraft.kuayue.driving.data.LkjData.Route;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.*;
import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan;
import cn.kycraft.kuayue.driving.survey.LkjLineMap;
import cn.kycraft.kuayue.driving.survey.LkjLineMap.Vertex;
import cn.kycraft.kuayue.interlocking.survey.PaperMapView;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.*;

/** One direction of a journey. Geometry is transient. All edits go through the table's forms. */
final class CompilerLineView {
    record Actions(Consumer<Row> select, Consumer<Row> draft, BiConsumer<UUID, Boolean> link,
            Runnable delete, Runnable update, Runnable table, Runnable paths, BooleanSupplier busy) {}

    private final UIElement canvas = new UIElement(), bar = new UIElement(), footer = new UIElement();
    private final Actions actions;
    private final CompilerDialogs dialogs;
    private final LkjJourneyPlan plan;
    private Route route;
    private List<Mark> marks;
    private Row selection, moving;
    private Tool tool = SELECT;
    private UUID signal;
    private final List<Double> picks = new ArrayList<>();
    private List<Mark> hovered = List.of();
    private List<LkjLineMap.Hit> hits = List.of();
    private static final int NORMAL = 0xff33c8ea, SIDE = 0xff749597, ACTIVE = 0xffffd44b;

    CompilerLineView(UIElement panel, CompilerDialogs dialogs, LkjJourneyPlan plan, Route route, List<Row> rows,
            Row selection, Actions actions) {
        this.actions = actions;
        this.dialogs = dialogs;
        this.plan = plan;
        this.selection = selection;
        at(panel, bar, 0, 0, 567, 78);
        at(panel, canvas, 0, 78, 567, 449);
        at(panel, footer, 0, 527, 567, 32);
        update(route, rows, selection);
        show(selection);
    }

    void update(Route route, List<Row> rows, Row selected) {
        this.route = route;
        marks = marks(route, rows);
        selection = selected;
        reset(SELECT);
    }

    private static String text(String key, Object... args) {
        return I18n.get("screen.kuayue.compiler." + key, args);
    }

    private static String title(Tool tool) {
        return text("map_" + tool.name().toLowerCase(Locale.ROOT));
    }

    private void show(Row focus) {
        canvas.clearAllChildren();
        Vec3 centre = null;
        double span = 0;
        if (focus != null) {
            var mark = marks.stream().filter(m -> m.same(focus)).findFirst().orElse(null);
            if (mark != null) {
                centre = LkjLineMap.point(plan.lines().get(mark.path()), (mark.from() + mark.to()) / 2);
                span = Math.max(120, (mark.to() - mark.from()) * 1.8);
            }
        }
        at(canvas, PaperMapView.annotated(plan.map(), centre, span, this::paintMap, this::click), 0, 0, 567, 449);
    }

    private void reset(Tool selected) {
        moving = selected == MOVE ? selection : null;
        tool = moving == null ? selected : moveTool(moving);
        if (tool == null || tool == MOVE) tool = SELECT;
        picks.clear();
        signal = null;
        hovered = List.of();
        hits = List.of();
        bar.clearAllChildren();
        int i = 0;
        for (var value : Tool.values()) {
            final int cell = i++;
            boolean chosen = (moving == null ? tool : MOVE) == value;
            var widget = button(bar, "line_" + value.name().toLowerCase(Locale.ROOT), "",
                    cell % 7 * 81, cell / 7 * 26, 80, 25, () -> {
                        if (actions.busy().getAsBoolean()) return;
                        if (value == MOVE && moveTool(selection) == null) { status(text("map_pick_record")); return; }
                        reset(value);
                    });
            paint(widget, p -> {
                p.frame(0, 0, 80, 25, chosen);
                if (chosen) p.fill(2, 2, 76, 21, SELECT_COLOR);
                p.centerLarge(fit(title(value), 76), 0, 5, 80, chosen ? WHITE : BLACK);
            });
        }
        button(bar, "line_path", text("map_path"), 162, 52, 158, 25, actions.paths());
        button(bar, "line_delete", text("map_delete"), 324, 52, 80, 25, actions.delete());
        button(bar, "line_update", text("map_update"), 405, 52, 80, 25, actions.update());
        button(bar, "line_all", text("map_all"), 486, 52, 80, 25, () -> show(null));
        status(tool == SELECT ? text("map_pick_record") : tool == BRANCH || tool == TRANSFER || tool == CORRECTION
                ? text("map_pick_signal") : text(tool.range() ? "map_pick_start" : "map_pick_point"));
    }

    private static final int SELECT_COLOR = 0xff000080;

    private void status(String message) {
        footer.clearAllChildren();
        label(footer, fit(message, 375), 6, 9, BLACK);
        if (tool == NEUTRAL && picks.size() >= 2)
            button(footer, "line_finish", text("map_finish"), 380, 3, 82, 26, this::draft);
        button(footer, "line_table", text("map_table"), 466, 3, 100, 26, actions.table());
    }

    private void click() {
        if (actions.busy().getAsBoolean()) return;
        if (tool == SELECT || tool == BRANCH || tool == TRANSFER || tool == CORRECTION && signal == null
                || tool == TRACK && moving == null && !hovered.isEmpty()) {
            if (hovered.isEmpty()) return;
            var distinct = hovered.stream().map(Mark::row).distinct().toList();
            choose(distinct, r -> {
                var m = hovered.stream().filter(v -> v.row().equals(r)).findFirst().orElseThrow();
                return text("kind." + r.kind().name().toLowerCase(Locale.ROOT)) + " " + m.label()
                        + "   " + metres(m.from()) + (m.from() == m.to() ? "" : "–" + metres(m.to())) + " m";
            }, this::picked);
        } else if (!hits.isEmpty()) choose(hits, h -> metres(h.at()) + " m", h -> point(h.at()));
    }

    private <T> void choose(List<T> options, Function<T, String> label, Consumer<T> accept) {
        if (options.size() == 1) { accept.accept(options.getFirst()); return; }
        var panel = dialogs.open(text("map_select"), 600, 368);
        var rows = new ArrayList<CompilerReferencePicker.Option>();
        for (int i = 0; i < options.size(); i++)
            rows.add(new CompilerReferencePicker.Option("" + i, label.apply(options.get(i))));
        var picker = new CompilerReferencePicker(panel, "map_hits", "", rows, 22, 54, 556, 28, s -> {});
        button(panel, "map_cancel", text("cancel"), 290, 312, 132, 30, dialogs::dismiss);
        button(panel, "map_ok", text("ok"), 444, 312, 132, 30, () -> {
            if (picker.get().isBlank()) return;
            dialogs.dismiss();
            accept.accept(options.get(Integer.parseInt(picker.get())));
        });
    }

    private void picked(Row row) {
        selection = row;
        if (tool == BRANCH || tool == TRANSFER) {
            actions.link().accept(route.signals().get(row.index()).id(), tool == TRANSFER);
        } else if (tool == CORRECTION) {
            signal = route.signals().get(row.index()).id();
            status(text("map_pick_point"));
        } else {
            actions.select().accept(row);
            status(text("kind." + row.kind().name().toLowerCase(Locale.ROOT)));
        }
    }

    private void point(double at) {
        if (picks.size() == 1 && Math.abs(picks.getFirst() - at) < 0.001) return;
        picks.add(at);
        if (tool.range() && picks.size() == 1) {
            status(metres(at) + " m    " + text("map_pick_end"));
        } else if (tool == NEUTRAL) {
            status(text("map_markers", picks.size() - 2));
        } else draft();
    }

    private void draft() {
        var draft = CompilerLineRecords.draft(route, tool, moving, picks, signal);
        picks.clear();
        signal = null;
        actions.draft().accept(draft);
        status(text("map_properties"));
    }

    private void paintMap(GuiGraphics g, float mx, float my, ToDoubleFunction<Vec3> x, ToDoubleFunction<Vec3> y) {
        var axis = moving != null && moving.kind() == Kind.TRACK
                ? route.tracks().get(moving.index()).pathRouteId() : route.id();
        var selected = plan.lines().getOrDefault(axis == null ? route.id() : axis, List.of());
        hits = Float.isFinite(mx) ? LkjLineMap.pick(Map.of(route.id(), selected), x, y, mx, my, 7) : List.of();
        for (var e : plan.lines().entrySet()) if (!e.getKey().equals(route.id()))
            line(g, x, y, e.getValue(), 0, Double.MAX_VALUE, SIDE, 2);
        line(g, x, y, plan.lines().get(route.id()), 0, Double.MAX_VALUE, NORMAL, 3);
        var near = new ArrayList<Mark>();
        boolean onlySignal = tool == BRANCH || tool == TRANSFER || tool == CORRECTION && signal == null;
        var font = Minecraft.getInstance().font;
        for (var m : marks) {
            var path = plan.lines().get(m.path());
            boolean active = m.same(selection);
            var pos = LkjLineMap.point(path, m.from());
            if (pos == null) continue;
            boolean isSignal = m.row().kind() == Kind.SIGNAL;
            boolean stock = m.row().kind() == Kind.TRACK;
            boolean ranged = m.to() > m.from();
            if (ranged && (active || stock && tool == TRACK)) {
                line(g, x, y, path, m.from(), m.to(), active ? ACTIVE : 0xff7ad48a, 5);
            }
            double px = x.applyAsDouble(pos), py = y.applyAsDouble(pos);
            boolean hover = Math.hypot(px - mx, py - my) <= 7;
            if (stock && tool == TRACK && Float.isFinite(mx) && path != null)
                hover |= LkjLineMap.pick(Map.of(m.path(), path), x, y, mx, my, 6).stream()
                        .anyMatch(h -> h.at() >= m.from() && h.at() <= m.to());
            if (hover && (onlySignal ? isSignal : tool == TRACK ? stock : tool == SELECT)) near.add(m);
            int color = active || hover ? ACTIVE : isSignal ? 0xff85f4a3 : stock ? 0xffa6b7ef : 0xffeeeeee;
            int cx = (int) Math.round(px), cy = (int) Math.round(py);
            int radius = isSignal || active ? 4 : 2;
            int top = isSignal ? cy - 11 : cy;
            if (isSignal) g.fill(cx - 1, top, cx + 1, cy, color);
            g.fill(cx - radius, top - radius, cx + radius + 1, top + radius + 1, color);
            if (!m.label().isBlank() && (isSignal || stock || active || m.row().kind() == Kind.STATION)) {
                int tx = cx - font.width(m.label()) / 2, ty = isSignal ? cy - 25 : cy + 7;
                g.drawString(font, m.label(), tx, ty, color, true);
                if (isSignal && (onlySignal || tool == SELECT) && !hover && mx >= tx && mx <= tx + font.width(m.label())
                        && my >= ty && my <= cy - 5) near.add(m);
            }
        }
        hovered = List.copyOf(near);
        if (picks.size() > 1) line(g, x, y, selected, Math.min(picks.getFirst(), picks.get(1)),
                Math.max(picks.getFirst(), picks.get(1)), ACTIVE, 5);
        for (var at : picks) {
            var p = LkjLineMap.point(selected, at);
            if (p == null) continue;
            int px = (int) x.applyAsDouble(p), py = (int) y.applyAsDouble(p);
            g.fill(px - 3, py - 3, px + 4, py + 4, ACTIVE);
        }
        if (Float.isFinite(mx) && !hits.isEmpty())
            g.drawString(font, metres(hits.getFirst().at()) + " m", (int) mx + 9, (int) my + 8, WHITE);
    }

    private static void line(GuiGraphics g, ToDoubleFunction<Vec3> x, ToDoubleFunction<Vec3> y,
            List<Vertex> path, double lo, double hi, int color, int width) {
        if (path == null) return;
        for (int i = 1; i < path.size(); i++) {
            var a = path.get(i - 1);
            var b = path.get(i);
            if (a.at() >= hi || b.at() <= lo) continue;
            var start = a.at() < lo ? LkjLineMap.point(path, lo) : a.point();
            var end = b.at() > hi ? LkjLineMap.point(path, hi) : b.point();
            double ax = x.applyAsDouble(start), ay = y.applyAsDouble(start);
            double dx = x.applyAsDouble(end) - ax, dy = y.applyAsDouble(end) - ay;
            var pose = g.pose();
            pose.pushPose();
            pose.translate(ax, ay, 0);
            pose.mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
            pose.scale((float) Math.hypot(dx, dy), width, 1);
            pose.translate(0, -.5, 0);
            g.fill(0, 0, 1, 1, color);
            pose.popPose();
        }
    }
}
