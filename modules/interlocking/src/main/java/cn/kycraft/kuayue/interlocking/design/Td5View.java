package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

import dev.vfyjxf.taffy.style.FlexDirection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/** Client editor only. The saved drawing and its objects live in the project. */
final class Td5View extends UIElement {
    private final DesignLayout ui;
    private final Selector<String> sheets = new Selector<>();
    private final Map<String, String> areas = new LinkedHashMap<>();
    private final Map<String, Integer> lamps = new HashMap<>();
    private final Label info = new Label();
    private final Td5Renderer paint = new Td5Renderer();
    private String area = "", pressed = "";
    private final UIElement viewOptions = new UIElement();
    private String lastView = "";
    private BandStroke stroke;
    private DesignTrial pressedTrial;
    private XY tip;
    private float zoom = 1, dx, dy, lastX, lastY, width, height, scale = 1;
    private boolean dragging, grid, flipped, slant, testingLights;
    private InterlockingProject previous;
    private Td5Layout layout;
    private DesignTrial.Snapshot lastFrame;
    private Map<String, Integer> levels = Map.of();

    Td5View(DesignLayout ui) {
        this.ui = ui;
        setId("td5_canvas");
        layout(l -> l.flex(1).widthPercent(100));
        style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, w, h, t) -> {
                                    width = w;
                                    height = h;
                                    g.fill(
                                            (int) x,
                                            (int) y,
                                            (int) (x + w),
                                            (int) (y + h),
                                            0xff171b21);
                                    if (testingLights)
                                        g.renderOutline((int) x, (int) y, (int) w, (int) h, 0xffe8a95b);
                                    if (layout == null) {
                                        String hint =
                                                ui.project == null ? "从工程菜单导入铁路路网图" : "尚未绘制盘面";
                                        g.drawCenteredString(
                                                Minecraft.getInstance().font,
                                                hint,
                                                (int) (x + w / 2),
                                                (int) (y + h / 2),
                                                0xffbdcbd5);
                                        return;
                                    }
                                    scale =
                                            Math.min(
                                                            w / (layout.columns() * WIDTH + 44),
                                                            h
                                                                    / (layout.rows()
                                                                                    * HEIGHT
                                                                                    * tilt()
                                                                            + 44))
                                                    * zoom;
                                    if (scale <= 0) return;
                                    g.pose().pushPose();
                                    try {
                                        g.pose().translate(x + w / 2 + dx, y + h / 2 + dy, 0);
                                        g.pose().scale(scale, scale * tilt(), 1);
                                        if (flipped) g.pose().scale(-1, -1, 1);
                                        g.pose()
                                                .translate(
                                                        -layout.columns() * WIDTH * .5f,
                                                        -layout.rows() * HEIGHT * .5f,
                                                        0);
                                        var frame = ui.trial.snapshot();
                                        if (!testingLights && lastFrame != frame) {
                                            levels = frame.lights(ui.project, layout);
                                            lastFrame = frame;
                                        }
                                        paint.render(
                                                g,
                                                layout,
                                                scale,
                                                grid,
                                                slant,
                                                flipped,
                                                testingLights || stroke != null ? "" : ui.selected,
                                                pressed,
                                                ui.testing && !testingLights ? frame : null,
                                                testingLights ? lamps : levels,
                                                null);
                                        if (stroke != null) paint.draft(g, stroke.points(), tip);
                                    } finally {
                                        g.pose().popPose();
                                    }
                                }));
        addEventListener(UIEvents.MOUSE_DOWN, this::down);
        addEventListener(UIEvents.MOUSE_MOVE, this::move);
        addEventListener(UIEvents.MOUSE_UP, e -> release());
        addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    release();
                    ui.hovered = "";
                    tip = null;
                });
        addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    float next = Math.clamp(zoom * (float) Math.exp(e.deltaY * .2), 1, 12);
                    var q = local(e);
                    dx = (float) (q.x() - (q.x() - dx) * next / zoom);
                    dy = (float) (q.y() - (q.y() - dy) * next / zoom);
                    zoom = next;
                    e.stopPropagation();
                });
        addEventListener(
                UIEvents.TICK,
                e -> {
                    if (!ui.root.panelSelected() || ui.project == null) {
                        release();
                        return;
                    }
                    if (previous != ui.project || layout != ui.project.edits.panels.get(area))
                        refresh(false);
                    refreshViewOptions();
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

    boolean usingTool() {
        return testingLights || stroke != null;
    }

    String tools() {
        return (layout == null ? "-" : "+") + (testingLights ? "l" : "") + (stroke != null ? "d" : "");
    }

    void tools(DesignTools.Toggle add) {
        if (layout == null || ui.testing) return;
        add.add("选取", stroke == null && !testingLights, this::finish);
        add.add("画光带", stroke != null, this::pen);
        add.add("试灯", testingLights, () -> {
            boolean on = !testingLights;
            finish();
            testingLights = on;
            caption();
        });
    }

    private void refreshViewOptions() {
        String state = "" + (layout != null) + grid + flipped + slant;
        if (state.equals(lastView)) return;
        lastView = state;
        viewOptions.clearAllChildren();
        if (layout == null) return;
        viewOptions.addChildren(
                DesignTools.control("格线", grid, () -> grid = !grid).layout(l -> l.width(36)),
                DesignTools.control("对侧", flipped, () -> flipped = !flipped).layout(l -> l.width(36)),
                DesignTools.control("斜视", slant, () -> slant = !slant).layout(l -> l.width(36)));
    }

    boolean cancelTool() {
        if (!testingLights && stroke == null) return false;
        stopPen();
        testingLights = false;
        lamps.clear();
        caption();
        return true;
    }

    void install(View view) {
        var bar =
                new UIElement()
                        .layout(
                                l ->
                                        l.height(20)
                                                .widthPercent(100)
                                                .flexDirection(FlexDirection.ROW)
                                                .gapAll(2)
                                                .paddingAll(2));
        sheets.layout(l -> l.width(82).height(16));
        sheets.setOnValueChanged(
                v -> {
                    String k = areas.get(v);
                    if (k == null || k.equals(area) || previous == null) return;
                    if (ui.busy() || ui.desk.preview() || ui.testing) {
                        refresh(false);
                        return;
                    }
                    if (previous.station.areas.containsKey(k)) {
                        ui.desk.reset();
                        ui.select(k);
                        ui.canvas.reset();
                    }
                    area = k;
                    showSheet();
                });
        info.layout(l -> l.flex(1).height(14).paddingLeft(4).paddingTop(3));
        bar.addChildren(sheets, info.setOverflowVisible(false),
                viewOptions.layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(2)));
        view.addChildren(bar, this);
    }

    private static UIElement dialogLine(String text) {
        return new Label()
                .setText(Component.literal(text))
                .layout(l -> l.widthPercent(100).height(14));
    }

    boolean checkSurvey(InterlockingProject drawing) {
        var issues = Station6502.signalProblems(drawing);
        if (issues.isEmpty()) return true;
        error("导入测绘图 · 6502 无法自动编制", String.join("\n", issues));
        return false;
    }

    void ask() {
        if (!checkSurvey(ui.project)) return;
        var s = ui.project.station;
        for (var e : s.ends.values())
            if (s.manages(e.area()) && !s.problem(e.gate()).isEmpty()) {
                ui.select(e.gate());
                ui.status(s.problem(e.gate()));
                return;
            }
    }

    void error(String title, String message) {
        error(title, message, null);
    }

    void error(String title, String message, Runnable retry) {
        var list = new ScrollerView();
        int count = 0;
        for (String line : message.split("\\R")) {
            while (!line.isEmpty()) {
                String part = Minecraft.getInstance().font.plainSubstrByWidth(line, 220);
                if (part.isEmpty()) break;
                ui.row(list, new Label().setText(Component.literal(part)), 13);
                line = line.substring(part.length());
                count++;
            }
        }
        int height = Math.clamp(13 * count + 10, 44, 130);
        list.layout(l -> l.widthPercent(100).height(height));
        if (retry != null) {
            ui.decision(title, list, 268, "重试", retry, null);
            return;
        }
        var d = new Dialog().setTitle(title);
        d.overlay.layout(l -> l.width(268));
        d.addContent(list);
        d.addButton(new Button().setText("确定", false).setOnClick(e -> d.close()));
        d.show(ui.root);
    }

    void assemble() {
        if (ui.afterStep(this::assemble)) return;
        if (ui.testing || ui.project == null || ui.root.current != ui.root.home || ui.busy() || ui.desk.preview())
            return;
        try {
            var result = Station6502.generate(ui.project, ui.library.builtins());
            ui.replace(result.project());
            ui.trial.reset(ui.project);
            ui.root.current.trialLog.clear();
            refresh(false);
            ui.root.modes.go(DesignModes.Mode.DESIGN);
            ui.root.drawing(result.bus(), "");
            ui.status("已生成 " + ui.project.edits.instances.size() + " 个组合");
        } catch (Station6502.Problem e) {
            if (ui.project.objects.containsKey(e.device)) {
                ui.desk.locateProblem(e.device);
                if (ui.project.station.ends.containsKey(e.device)
                        && !ui.project.station.problem(e.device).isEmpty()) {
                    ui.status(ui.project.name(e.device) + " · " + ui.project.station.problem(e.device));
                    return;
                }
            }
            error("6502 组合图生成失败", e.getMessage());
        } catch (IllegalArgumentException e) {
            error("6502 组合图生成失败", e.getMessage());
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().error("Cannot assemble 6502", e);
            error("6502 组合图生成失败", "组合接点异常，请查看日志");
        }
    }

    void onSurveyUpdated() {
        refresh(true);
    }

    void generate() {
        if (ui.afterStep(this::generate)) return;
        if (ui.testing || ui.project == null || ui.root.current != ui.root.home || ui.busy() || ui.desk.preview())
            return;
        var project = ui.project;
        var panels = new LinkedHashMap<String, Td5Layout>();
        var errors = new ArrayList<String>();
        var seen = new HashSet<String>();
        for (var doc : project.sheets) {
            String id = doc.id().toString();
            if (!project.station.managedStationAreas().contains(id)) continue;
            if (!seen.add(id)) continue;
            try {
                var next =
                        Td5Layout.generate(
                                doc,
                                project.plan,
                                project.edits.names,
                                project.edits.paired,
                                project.edits.panels.get(id),
                                Station6502.blockModes(project, id));
                panels.put(id, next);
            } catch (IllegalArgumentException ex) {
                errors.add(project.name(id) + " · " + ex.getMessage());
            } catch (RuntimeException ex) {
                com.mojang.logging.LogUtils.getLogger()
                        .error("Failed to lay out TD5 sheet {}", id, ex);
                errors.add(
                        project.name(id) + " · 排盘失败，" + ex.getClass().getSimpleName() + "，详情请查看日志");
            }
        }
        if (!panels.isEmpty()) {
            try {
                ui.edit(() -> project.edits.panels.putAll(panels));
                ui.trial.retain(project);
                if (!project.objects.containsKey(ui.selected)) ui.select(ui.primary());
                if (!panels.containsKey(area))
                    area = panels.keySet().stream().findFirst().orElse("");
                refresh(false);
                fit();
                ui.root.modes.go(DesignModes.Mode.PANEL);
                ui.root.openPanel();
                ui.status("已绘制 " + panels.size() + " 幅控制台");
            } catch (IllegalArgumentException ex) {
                errors.add(ex.getMessage());
            }
        }
        if (!errors.isEmpty()) error("6502 自动绘制失败", String.join("\n", errors));
    }

    void refresh(boolean reset) {
        String oldArea = area;
        var oldLayout = layout;
        release();
        stopPen();
        areas.clear();
        if (reset) {
            area = "";
            grid = flipped = slant = testingLights = false;
            lamps.clear();
            fit();
        }
        previous = ui.project;
        if (previous != null) {
            var managed = previous.station.managedStationAreas();
            for (var id : managed) {
                if (area.isEmpty()) area = id;
                String title = previous.name(id);
                if (areas.containsKey(title)) title += " · " + id.substring(0, 6);
                areas.put(title, id);
            }
        }
        if (!areas.containsValue(area)) area = areas.values().stream().findFirst().orElse("");
        sheets.setCandidates(List.copyOf(areas.keySet()));
        areas.forEach(
                (title, id) -> {
                    if (id.equals(area)) sheets.setSelected(title, false);
                });
        float z = zoom, x = dx, y = dy;
        showSheet();
        if (!reset && area.equals(oldArea) && oldLayout != null && layout != null
                && layout.rows() == oldLayout.rows() && layout.columns() == oldLayout.columns()) {
            zoom = z;
            dx = x;
            dy = y;
        }
    }

    private void showSheet() {
        release();
        layout = previous == null ? null : previous.edits.panels.get(area);
        lastFrame = null;
        levels = Map.of();
        fit();
        cancelTool();
        caption();
    }

    private void caption() {
        if (previous != null && previous.station.managedStationAreas().isEmpty()) {
            info.setText(Component.literal("当前工程为纯区间管辖，无需控制盘"));
            return;
        }
        String t = layout == null ? "" : layout.columns() + " × " + layout.rows() + "   ";
        info.setText(
                Component.literal(
                        t
                                + (stroke != null
                                        ? "逐点绘制 · 右键收笔 · Shift 自由落点"
                                        : testingLights ? "试灯 · 点击切换亮灭和闪光" : "滚轮缩放 · 拖动平移")));
    }

    void fit() {
        zoom = 1;
        dx = dy = 0;
    }

    void presentation(net.minecraft.nbt.CompoundTag v, boolean restore) {
        if (restore) {
            zoom = Math.clamp(v.getFloat("panel.zoom"), 1f, 12f);
            dx = Math.clamp(v.getFloat("panel.dx"), -100000f, 100000f);
            dy = Math.clamp(v.getFloat("panel.dy"), -100000f, 100000f);
            grid = v.getBoolean("panel.grid");
            flipped = v.getBoolean("panel.flipped");
            slant = v.getBoolean("panel.slant");
        } else {
            v.putFloat("panel.zoom", zoom);
            v.putFloat("panel.dx", dx);
            v.putFloat("panel.dy", dy);
            v.putBoolean("panel.grid", grid);
            v.putBoolean("panel.flipped", flipped);
            v.putBoolean("panel.slant", slant);
        }
    }

    private float tilt() {
        return slant ? .9f : 1;
    }

    private XY local(UIEvent e) {
        var m = getLocalMouse(e.x, e.y);
        return new XY(m.x - getPositionX() - width / 2, m.y - getPositionY() - height / 2);
    }

    private XY point(UIEvent e) {
        var m = local(e);
        double z = scale * (flipped ? -1 : 1);
        return new XY(
                (m.x() - dx) / z / WIDTH + layout.columns() * .5,
                (m.y() - dy) / z / tilt() / HEIGHT + layout.rows() * .5);
    }

    private String hit(XY pt) {
        for (var f : layout.fixtures().reversed())
            if (dist(pt, f.pos()) < f.radius() + 2) return f.element();
        for (var j : layout.junctions()) if (dist(pt, j.pos()) < 6) return j.device();
        for (var s : layout.strips().reversed()) {
            var path = s.path();
            for (int i = 1; i < path.size(); i++) {
                var a = path.get(i - 1);
                var b = path.get(i);
                double x = b.x() - a.x(), y = b.y() - a.y(), len = x * x + y * y;
                if (len == 0) continue;
                double t = Math.clamp(((pt.x() - a.x()) * x + (pt.y() - a.y()) * y) / len, 0, 1);
                if (dist(pt, new XY(a.x() + x * t, a.y() + y * t)) < 4.3) return s.element();
            }
        }
        return "";
    }

    private static double dist(XY a, XY b) {
        return Math.hypot((a.x() - b.x()) * WIDTH, (a.y() - b.y()) * HEIGHT);
    }

    private void move(UIEvent e) {
        if (layout == null) return;
        var q = local(e);
        if (stroke != null) tip = BandStroke.target(layout, point(e), Screen.hasShiftDown());
        else if (dragging) {
            dx += q.x() - lastX;
            dy += q.y() - lastY;
        } else {
            var id = hit(point(e));
            ui.hovered = id;
            if (id.isEmpty()) caption();
            else {
                String name = ui.project.name(id);
                for (var strip : layout.strips())
                    if (strip.element().equals(id) && !strip.track().isEmpty()) {
                        name += "  /  绝缘区段 " + ui.project.name(strip.track());
                        break;
                    }
                info.setText(Component.literal(name));
            }
        }
        lastX = (float) q.x();
        lastY = (float) q.y();
    }

    private void down(UIEvent e) {
        if (layout == null || ui.busy()) return;
        var q = point(e);
        if (stroke != null) {
            draw(q, e.button);
            return;
        }
        var id = hit(q);
        if (id.isEmpty()) {
            var m = local(e);
            lastX = (float) m.x();
            lastY = (float) m.y();
            dragging = true;
            return;
        }
        var element = layout.elements().get(id);
        if (element == null) {
            ui.select(id);
            for (var j : layout.junctions())
                if (j.device().equals(id)) {
                    var dialog = new Dialog().setTitle(j.name() + " 号岔 · 允许走向");
                    var site = ui.project.plan.sites.get(id);
                    var fork = ui.project.plan.measured.get(site);
                    if (fork != null && !fork.exits().isEmpty()) {
                        if (ui.testing) {
                            var frame = ui.trial.snapshot();
                            int exit =
                                    ui.project.provedExit(
                                            site,
                                            (drive, pin) ->
                                                    frame.get(drive, pin)
                                                            == LogicGraph.Value.ON);
                            dialog.addContent(
                                    dialogLine(exit < 0 ? "无完整表示" : "开通 " + fork.outlet(exit)));
                        }
                        for (int slot = 0; slot + 1 < fork.exits().size(); slot++) {
                            String d =
                                    InterlockingPlan.driveId(
                                            InterlockingPlan.key("points/" + site), slot);
                            var name = fork.installed(slot) ? ui.project.name(d) : "未装机";
                            dialog.addContent(
                                    dialogLine(
                                            name
                                                    + "  ·  "
                                                    + fork.outlet(slot)
                                                    + " / "
                                                    + fork.outlet(slot + 1)));
                        }
                    }
                    if (j.directions().isEmpty()) dialog.addContent(dialogLine("没有允许走向"));
                    for (String dir : j.directions()) {
                        if (flipped)
                            dir =
                                    dir.replace("上", "~")
                                            .replace("下", "上")
                                            .replace("~", "下")
                                            .replace("左", "~")
                                            .replace("右", "左")
                                            .replace("~", "右");
                        dialog.addContent(dialogLine(dir));
                    }
                    dialog.addButton(DesignTools.control("关闭", false, dialog::close));
                    dialog.show(ui.root);
                }
            return;
        }
        if (testingLights)
            lamps.compute(
                    id,
                    (k, v) -> ((v == null ? 0 : v) + 1) % (element.role() == Role.BAND ? 5 : 3));
        else ui.select(id);
        if (element.role() == Role.BUTTON) {
            if (element.maintained() && ui.testing && !testingLights) {
                ui.attempt(() -> ui.trial.set(id, "按下",
                        LogicGraph.Value.of(ui.trial.get(id, "按下") != LogicGraph.Value.ON)));
                return;
            }
            pressed = id;
            if (ui.testing && !testingLights) {
                pressedTrial = ui.trial;
                pressedTrial.button(id, true);
                ui.dirtyInspector = true;
            }
        }
    }

    private void release() {
        if (pressedTrial != null) {
            pressedTrial.button(pressed, false);
            pressedTrial = null;
            ui.dirtyInspector = true;
        }
        pressed = "";
        dragging = false;
    }

    private void stopPen() {
        stroke = null;
        tip = null;
    }

    boolean stepStroke(boolean forward) {
        if (stroke == null) return false;
        stroke.step(forward);
        return true;
    }

    private void pen() {
        if (layout == null || ui.testing) return;
        if (stroke != null) {
            finish();
            return;
        }
        cancelTool();
        stroke = new BandStroke(layout, ui.selected);
        caption();
    }

    void finish() {
        if (stroke != null && stroke.points().size() >= 2) {
            String[] id = {""};
            ui.edit(() -> id[0] = stroke.apply(layout));
            ui.select(id[0]);
        }
        cancelTool();
    }

    private void draw(XY q, int button) {
        if (button == 0) {
            tip = BandStroke.target(layout, q, Screen.hasShiftDown());
            stroke.append(tip);
        } else if (button == 1) ui.attempt(this::finish);
    }
}
