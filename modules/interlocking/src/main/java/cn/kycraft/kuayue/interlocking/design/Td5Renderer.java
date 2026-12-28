package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.*;

/**
 * Nominal millimetres, with subpixel precision for foreshortening and the two light windows per
 * cell.
 */
public final class Td5Renderer {
    private GuiGraphics g;
    private float pixels;
    private boolean slant, flipped;
    private DesignTrial.Snapshot trial;
    private long currentTick;
    private final ButtonFlash buttons = new ButtonFlash();
    private Map<String, Long> fieldStarts;

    // The tester may open halfway through a flash. Use the physical panel's clock.
    void renderDrawing(GuiGraphics graphics, Td5Layout board, float scale,
            Map<String, Integer> lamps, Map<String, Long> starts) {
        fieldStarts = starts;
        try {
            render(graphics, board, scale, true, false, false, "", "", null, lamps, null);
        } finally {
            fieldStarts = null;
        }
    }

    private String selected, pressed;
    private Map<String, Integer> levels;
    private Map<String, Integer> former;
    private Map<String, Float> fractions;
    private float travel;

    /**
     * Deterministic lamp fades for the time-stepped preview. World controls remain instantaneous.
     */
    public void renderLesson(
            GuiGraphics graphics,
            Td5Layout board,
            float scale,
            String target,
            float depression,
            Map<String, Integer> lamps,
            Map<String, Integer> from,
            Map<String, Float> progress) {
        former = from;
        fractions = progress;
        travel = depression;
        try {
            render(graphics, board, scale, false, false, false, target, "", null, lamps, null);
        } finally {
            former = null;
            fractions = null;
            travel = 0;
        }
    }

    private int glass(String id, int red, int white) {
        int level = levels.getOrDefault(id, 0);
        int dest = level == 0 ? white & 0xffffff : level >= 3 ? red : white;
        if (former == null || !fractions.containsKey(id)) return dest;
        int prev = former.getOrDefault(id, 0);
        int src = prev == 0 ? dest & 0xffffff : prev >= 3 ? red : white;
        return net.minecraft.util.FastColor.ARGB32.lerp(fractions.get(id), src, dest);
    }

    // The dashed half-cell guides otherwise submit one quad every 5 mm across every row,
    // even for cells far outside the editor window. Bounds are in panel millimetres.
    private int gridLeft, gridTop, gridRight = Integer.MAX_VALUE, gridBottom = Integer.MAX_VALUE;

    void gridViewport(double left, double top, double right, double bottom) {
        gridLeft = Math.max(0, (int) left / 5 * 5);
        gridRight = (int) Math.ceil(right);
        gridTop = Math.max(0, (int) top / HEIGHT * HEIGHT);
        gridBottom = (int) Math.ceil(bottom);
    }

    private static final int K = 8;
    private static final int INK = 0xff242123;

    private int unit(double d) {
        return (int) Math.round(K * d);
    }

    private void rect(double x, double y, double w, double h, int color) {
        g.fill(unit(x), unit(y), unit(x + w), unit(y + h), color);
    }

    private void disk(double x, double y, double r, int color) {
        int rows = Math.clamp((int) (r * pixels * 2), 10, 48);
        for (int i = 0; i < rows; i++) {
            double f = 2 * (i + .5) / rows - 1, w = r * Math.sqrt(1 - f * f);
            rect(x - w, y + r * (2d * i / rows - 1), 2 * w, 2 * r / rows, color);
        }
    }

    private void label(Label l, boolean split) {
        var font = Minecraft.getInstance().font;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(unit(l.pos().x() * WIDTH), unit(l.pos().y() * HEIGHT), 0);
        if (flipped) pose.mulPose(Axis.ZP.rotationDegrees(180));
        // Keep the default Minecraft glyphs readable at whole-panel scale.
        float target = split ? l.size() / 9f : Math.max(l.size() / 9f, Math.min(1.4f, 1 / pixels));
        float z =
                K
                        * Math.min(
                                target,
                                (l.size() == 6 ? 15f : 39f) / Math.max(1, font.width(l.text())));
        pose.scale(z, z, 1);
        g.drawString(font, l.text(), -font.width(l.text()) / 2, -4, 0xff211f20, false);
        pose.popPose();
    }

    private boolean on(String id) {
        int level = levels.getOrDefault(id, 0);
        long start = fieldStarts == null ? buttons.start(id) : fieldStarts.getOrDefault(id, 0L);
        return ButtonFlash.lit(level, currentTick, start);
    }

    private double begin(XY a, XY b) {
        double dx = (b.x() - a.x()) * WIDTH, dy = (b.y() - a.y()) * HEIGHT;
        g.pose().pushPose();
        g.pose().translate(unit(a.x() * WIDTH), unit(a.y() * HEIGHT), 0);
        g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(dy, dx)));
        return Math.hypot(dx, dy);
    }

    private void strip(Strip s, boolean glass) {
        for (int i = 1; i < s.path().size(); i++) {
            var a = s.path().get(i - 1);
            var b = s.path().get(i);
            double length = begin(a, b);
            if (!glass) {
                if (s.element().equals(selected)) rect(-.4, -4.7, length + .8, 9.4, 0xff167ca3);
                rect(-.45, -2.55, length + .9, 5.1, INK);
            } else if (length > .0001) {
                boolean vertical = Math.abs(b.x() - a.x()) < 1e-6;
                double x = vertical ? a.y() : a.x(), z = vertical ? b.y() : b.x();
                double w = Math.min(14.7, .37 * length / Math.abs(z - x));
                for (int n = (int) Math.ceil(2 * Math.min(x, z) - .500001);
                        n < Math.ceil(2 * Math.max(x, z) - .500001);
                        n++) {
                    double cx = length * ((n + .5) / 2 - x) / (z - x);
                    rect(cx - w / 2 - .2, -1.72, w + .4, 3.44, 0xff090908);
                    rect(cx - w / 2, -1.45, w, 2.9, 0xff938f88);
                    rect(cx - w / 2 + .3, -.9, w - .6, 2.18, 0xffe2ddcf);
                    if (on(s.element()) || former != null && former.containsKey(s.element())) {
                        rect(cx - w / 2, -2.35, w, 4.7, glass(s.element(), 0x99ff4820, 0x99ffffed));
                        rect(cx - w / 2, -1.7, w, 3.4, glass(s.element(), 0xffff3124, 0xffffffe9));
                        rect(
                                cx - w / 2 + .4,
                                -.9,
                                w - .8,
                                1.8,
                                glass(s.element(), 0xffff8b61, 0xffffffff));
                    }
                }
            }
            g.pose().popPose();
        }
    }

    private void fixture(Fixture f, Element el) {
        double x = f.pos().x() * WIDTH, y = f.pos().y() * HEIGHT, r = f.radius();
        boolean cap = el.role() == Role.BUTTON, lit = on(f.element());
        int color =
                switch (f.color()) {
                    case RED -> lit ? 0xffff5344 : 0xffb61827;
                    case GREEN -> lit ? 0xff36ee75 : 0xff079b50;
                    case YELLOW -> lit ? 0xffffee66 : 0xffe1bf2d;
                    default -> lit ? 0xffffffeb : 0xffe6e2d9;
                };
        if (f.post() != 0) {
            double base = x + f.post();
            rect(Math.min(x, base), y - .7, Math.abs(f.post()), 1.4, INK);
            rect(base - .7, y - 3.8, 1.4, 7.6, INK);
        }
        if (el.name().endsWith(" LA")) rect(x - WIDTH * .5, y - 2.56, WIDTH, 5.12, INK);
        if (f.element().equals(selected)) disk(x, y, r * 1.6, 0xffdf922b);
        if (cap) {
            double lift =
                    (pressed.equals(f.element())
                                            || el.maintained()
                                                    && trial != null
                                                    && trial.get(f.element(), "按下")
                                                            == LogicGraph.Value.ON
                                    ? .1
                                    : slant ? 3 : .8)
                            * (flipped ? -1 : 1);
            if (former != null && f.element().equals(selected)) lift = 3.5 - 3.4 * travel;
            disk(x + 1, y + 1, r * 1.3, 0x80403631);
            disk(x, y, r * 1.25, INK);
            y -= lift;
            disk(x, y, r * 1.15, 0xff514944);
            disk(x, y, r, color);
            disk(x - r * .23, y - r * .37, r * .41, 0x33ffffff);
        } else {
            disk(x, y, r * 1.38, INK);
            disk(x, y, r + .43, 0xffefeada);
            disk(x, y, r, lit ? color : 0xff817d75);
            disk(x + .3, y + .35, r * .81, lit ? color : 0xffbbb5a6);
        }
        if (lit) {
            disk(x, y, 1.35 * r, (color & 0xffffff) | 0x55000000);
            disk(x, y, r * .65, 0x66fff5bb);
        }
    }

    // Trial overlay only. The panel's route lamps still come from the relay graph.
    private void proofs(Td5Layout board, InterlockingProject p) {
        for (var j : board.junctions()) {
            if (j.exitTips().isEmpty()) continue;
            var site = p.plan.sites.get(j.device());
            if (site == null) continue;
            int exit = p.provedExit(site, (d, pin) -> trial.get(d, pin) == LogicGraph.Value.ON);
            if (exit < 0) continue;
            var fork = p.plan.measured.get(site);
            if (fork == null || exit >= fork.exits().size()) continue;
            var tip = j.exitTips().get(exit);
            if (tip == null) continue;
            disk(tip.x() * WIDTH, tip.y() * HEIGHT, 3, INK);
            disk(
                    tip.x() * WIDTH,
                    tip.y() * HEIGHT,
                    2,
                    exit == fork.normal() ? 0xff6cd29c : 0xffffc16a);
        }
    }

    /**
     * Draw on the client render thread. Reuse one renderer per view for button animation.
     * The caller positions the board and applies the zoom. Scale is GUI units per nominal
     * millimetre before window scaling. Anchor is an optional grid coordinate. Supply empty
     * strings for no selection or press, current indication levels for values and a null
     * trial for live operation. The graphics pose is restored before returning.
     */
    public void render(
            GuiGraphics graphics,
            Td5Layout board,
            float scale,
            boolean grid,
            boolean slant,
            boolean flipped,
            String selected,
            String pressed,
            DesignTrial.Snapshot trial,
            Map<String, Integer> values,
            XY anchor) {
        pixels = scale * (float) Minecraft.getInstance().getWindow().getGuiScale();
        this.g = graphics;
        this.slant = slant;
        this.flipped = flipped;
        this.selected = selected;
        this.pressed = pressed;
        levels = values;
        this.trial = trial;
        var world = Minecraft.getInstance().level;
        currentTick = world == null ? net.minecraft.Util.getMillis() / 50 : world.getGameTime();
        if (fieldStarts == null) buttons.update(board.elements(), values, currentTick);
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.scale(1f / K, 1f / K, 1);
            drawBoard(board, grid, anchor);
            if (trial != null && trial.station() != null) proofs(board, trial.station());
        } finally {
            pose.popPose();
            g = null;
            this.trial = null;
        }
    }

    void draft(GuiGraphics graphics, java.util.List<XY> path, XY tip) {
        if (path.isEmpty() && tip == null) return;
        g = graphics;
        g.pose().pushPose();
        try {
            g.pose().scale(1f / K, 1f / K, 1);
            for (int i = 1; i < path.size(); i++) {
                double length = begin(path.get(i - 1), path.get(i));
                rect(0, -3, length, 6, 0xff096583);
                g.pose().popPose();
            }
            if (tip != null && !path.isEmpty()) {
                double length = begin(path.getLast(), tip);
                for (double x = 0; x < length; x += 16)
                    rect(x, -1.8, Math.min(9, length - x), 3.6, 0xff096583);
                g.pose().popPose();
            }
            for (var point : path) disk(point.x() * WIDTH, point.y() * HEIGHT, 5, 0xff125670);
            if (tip != null) {
                rect(tip.x() * WIDTH - 5, tip.y() * HEIGHT - 5, 10, 10, 0xffcf6815);
                rect(tip.x() * WIDTH - 2, tip.y() * HEIGHT - 2, 4, 4, 0xffffecc2);
            }
        } finally {
            graphics.pose().popPose();
            g = null;
        }
    }

    private void drawBoard(Td5Layout board, boolean grid, XY anchor) {
        var pose = g.pose();
        int w = board.columns() * WIDTH, h = board.rows() * HEIGHT;
        rect(-17, -17, w + 34, h + 34, 0xff767678);
        rect(-16, -16, w + 32, h + 32, 0xffd8d7d4);
        rect(-4, -4, w + 8, h + 8, 0xff777473);
        rect(0, 0, w, h, 0xffd0cfca);
        for (int x = 0; x <= w; x += WIDTH) {
            rect(x - .4, 0, .43, h, 0xffafaca7);
            rect(x, 0, .45, h, 0xffe9e8e3);
        }
        for (int y = 0; y <= h; y += HEIGHT) {
            rect(0, y - .4, w, .43, 0xffafaca7);
            rect(0, y, w, .45, 0xffe9e8e3);
        }
        for (var s : board.strips()) strip(s, false);
        for (var j : board.junctions()) {
            for (var arc : j.arcs()) {
                var a = arc.getFirst();
                var m = arc.get(1);
                var b = arc.getLast();
                var prev = a;
                for (int i = 1; i <= 8; i++) {
                    double t = i / 8d, u = 1 - t;
                    var q =
                            new XY(
                                    a.x() * u * u + 2 * m.x() * t * u + b.x() * t * t,
                                    a.y() * u * u + 2 * m.y() * t * u + b.y() * t * t);
                    double len = begin(prev, q);
                    rect(-.1, -.9, len + .2, 1.8, INK);
                    pose.popPose();
                    prev = q;
                }
            }
        }
        for (var s : board.strips()) strip(s, true);
        for (var cut : board.cuts()) {
            pose.pushPose();
            pose.translate(unit(cut.pos().x() * WIDTH), unit(cut.pos().y() * HEIGHT), 0);
            pose.mulPose(Axis.ZP.rotation((float) cut.angle()));
            rect(-.5, -2.6, 1, 5.2, 0xffc2beb7);
            pose.popPose();
        }
        for (var f : board.fixtures()) fixture(f, board.elements().get(f.element()));
        for (var l : board.labels()) {
            var runs = l.runs(flipped);
            for (var run : runs) label(run, runs.size() > 1);
        }
        if (grid) {
            for (int x = 0; x <= w; x += WIDTH) rect(x - .25, 0, .5, h, 0xbb027588);
            for (int y = 0; y <= h; y += HEIGHT) {
                rect(0, y - .25, w, .5, 0xbb027588);
                if (y < h && y >= gridTop && y <= gridBottom && pixels >= .2f)
                    for (int x = gridLeft; x < Math.min(w, gridRight); x += 5)
                        rect(x, y + HEIGHT * .5, 2, .38, 0x88027588);
            }
        }
        if (anchor != null) disk(anchor.x() * WIDTH, anchor.y() * HEIGHT, 3, 0xffffc73d);
    }
}
