package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;

/** Read-only toolbar and naming examples. Never replace the player's hand, session or screen. */
public final class SurveyLessonView {
    private SurveyDialog stock, direction;
    private RouteService.Direction directionValue;
    private int directionWidth, directionHeight;

    public static void mainline(GuiGraphics g, boolean finish) {
        SurveyClient.drawToolbar(g, true, snapshot(SurveyToolState.Tool.MAINLINE, finish, ""));
    }

    public void direction(GuiGraphics g, boolean up, boolean save, float partial) {
        direction(g, up ? RouteService.Direction.UP : RouteService.Direction.DOWN, save, partial);
    }

    public void direction(
            GuiGraphics g, RouteService.Direction value, boolean save, float partial) {
        if (direction == null
                || value != directionValue
                || directionWidth != g.guiWidth()
                || directionHeight != g.guiHeight()) {
            directionValue = value;
            directionWidth = g.guiWidth();
            directionHeight = g.guiHeight();
            var state =
                    new SurveyToolState(
                            new UUID(0, 0),
                            SurveyToolState.Tool.MAINLINE,
                            SurveyToolState.Action.FINISH,
                            false,
                            "",
                            "",
                            0,
                            "context",
                            new UUID(0, 1) + "/" + value.token,
                            List.of(new SurveyDocument.Line(new UUID(0, 1), "清河线")));
            direction = new SurveyDialog(state);
            direction.init(Minecraft.getInstance(), directionWidth, directionHeight);
        }
        direction.preview(g, "", save, partial);
    }

    private int w, h;
    private EditBox name, code;
    private Button done;

    private static SurveyToolState snapshot(
            SurveyToolState.Tool tool, boolean finish, String text) {
        return new SurveyToolState(
                new UUID(0, 0),
                tool,
                SurveyToolState.Action.FINISH,
                finish,
                SurveyClient.TOOL_KEY.getTranslatedKeyMessage().getString(),
                "",
                0,
                "stock",
                text,
                List.of());
    }

    public static void tools(GuiGraphics g, boolean stock, boolean finish, boolean view) {
        var tool =
                view
                        ? SurveyToolState.Tool.VIEW
                        : stock ? SurveyToolState.Tool.STOCK : SurveyToolState.Tool.SURVEY;
        SurveyClient.drawToolbar(g, true, snapshot(tool, finish, ""));
    }

    public void naming(GuiGraphics g, double t, float partial) {
        if (stock == null || w != g.guiWidth() || h != g.guiHeight()) {
            w = g.guiWidth();
            h = g.guiHeight();
            stock = new SurveyDialog(snapshot(SurveyToolState.Tool.STOCK, true, ""));
            stock.init(Minecraft.getInstance(), w, h);
        }
        stock.preview(g, t >= 1 ? "3" : "", t > 2, partial);
    }

    public void field(GuiGraphics g, SurveyDocument station, double t, float partial) {
        var mc = Minecraft.getInstance();
        int x = g.guiWidth() / 2 - 113, y = g.guiHeight() / 2 - 51;
        if (name == null || name.getX() != x + 65 || name.getY() != y + 23) {
            name = new EditBox(mc.font, x + 65, y + 23, 145, 18, Component.literal("站名"));
            code = new EditBox(mc.font, x + 65, y + 45, 145, 18, Component.literal("车站码"));
            code.setHint(Component.literal("选填 · 2–8 位 A–Z / 0–9"));
            done =
                    Button.builder(Component.literal("完成"), b -> {})
                            .bounds(x + 142, y + 68, 68, 20)
                            .build();
        }
        g.fill(x, y, x + 226, y + 98, 0xf420252b);
        g.drawString(mc.font, "站名", x + 10, y + 27, 0xffffff);
        g.drawString(mc.font, "车站码", x + 10, y + 49, 0xffffff);
        name.setValue(
                station.name.substring(0, Math.clamp((int) (t * 2.5), 0, station.name.length())));
        code.setValue(
                station.stationCode.substring(
                        0, Math.clamp((int) ((t - 1.35) * 2.5), 0, station.stationCode.length())));
        name.render(g, -1, -1, partial);
        code.render(g, -1, -1, partial);
        done.render(g, t >= 3.15 ? x + 160 : -1, y + 76, partial);
    }
}
