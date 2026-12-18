package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import com.mojang.math.Axis;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;

import java.util.function.BiConsumer;

/** Exact same lamp symbols in the editor and the surveyed track plan. */
public final class PaperSymbolRenderer {
    private PaperSymbolRenderer() {}

    public static void preview(
            GuiGraphics graphics, SignalConfiguration value, int centre, int railY) {
        var marker =
                new PaperSymbols.Marker(
                        Vec3.ZERO, new Vec3(1, 0, 0), PaperSymbols.Kind.SIGNAL, "", value);
        var glyph = marker.project(new PaperDiagram.View(0, 0, 1, 1, 0, 0), 0, 0, 1, 1.2);
        graphics.fill(centre - 60, railY, centre + 60, railY + 1, 0xff87898e);
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(centre - glyph.caption().x(), railY, 0);
        drawSymbol(graphics, glyph, 0xff000000 | PaperDiagram.WHITE);
        pose.popPose();
    }

    public static void installed(
            GuiGraphics graphics,
            SurveyRails.Gate gate,
            Vec3 direction,
            double x,
            double y,
            int color,
            BiConsumer<Integer, Integer> lensHit) {
        var symbol =
                new PaperSymbols.Marker(
                        Vec3.ZERO,
                        direction,
                        PaperSymbols.Kind.SIGNAL,
                        gate.number(),
                        gate.configuration());
        var glyph = symbol.project(new PaperDiagram.View(0, 0, 1, 1, 0, 0), x, y, 1, .65);
        drawSymbol(graphics, glyph, color);
        // Use the actual projected lenses, including reversed signals and staggered heads.
        for (var lens : glyph.circles())
            if (lens.radius() > 2)
                lensHit.accept(
                        (int) Math.round(lens.centre().x()), (int) Math.round(lens.centre().y()));
    }

    static void drawSymbol(GuiGraphics g, PaperSymbols.Glyph glyph, int color) {
        for (var line : glyph.lines())
            symbolLine(g, line.a().x(), line.a().y(), line.b().x(), line.b().y(), 1, color);
        for (var c : glyph.circles()) {
            double cx = c.centre().x(), cy = c.centre().y(), r = c.radius();
            if (c.filled()) {
                for (double dy = -r; dy < r; dy += .5) {
                    double half = Math.sqrt(Math.max(0, r * r - (dy + .25) * (dy + .25)));
                    symbolLine(g, cx - half, cy + dy + .25, cx + half, cy + dy + .25, .5, color);
                }
            } else
                for (int i = 0; i < 24; i++) {
                    double a = i * Math.PI / 12, b = (i + 1) * Math.PI / 12;
                    symbolLine(
                            g,
                            cx + r * Math.cos(a),
                            cy + r * Math.sin(a),
                            cx + r * Math.cos(b),
                            cy + r * Math.sin(b),
                            .8,
                            color);
                }
        }
    }

    private static void symbolLine(
            GuiGraphics g,
            double x0,
            double y0,
            double x1,
            double y1,
            double thickness,
            int color) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x0, y0, 0);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(y1 - y0, x1 - x0)));
        pose.scale((float) Math.hypot(x1 - x0, y1 - y0), (float) thickness, 1);
        pose.translate(0, -.5, 0);
        g.fill(0, 0, 1, 1, color);
        pose.popPose();
    }
}
