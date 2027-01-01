package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Read-only toolbar and naming examples. Never replace the player's hand, session or screen. */
public final class SurveyLessonView {
    public static void mainline(GuiGraphics g, boolean finish) {
        hint(g, finish ? "核对径路，点击「确认」" : "站场图 → 定正线 → 选择起端");
    }

    private static void hint(GuiGraphics g, String message) {
        g.drawCenteredString(Minecraft.getInstance().font, message,
                g.guiWidth() / 2, g.guiHeight() - 90, 0xfff2e9bd);
    }

    public void direction(GuiGraphics g, boolean up, boolean save, float partial) {
        int x = g.guiWidth()-170;
        int y = 30;
        var font = Minecraft.getInstance().font;
        g.fill(x,y,x+162,y+96,0xff17252c);
        g.drawString(font, "清河线 · 第 1 次", x+9, y+8, SurveyCanvas.MAIN, false);
        g.drawString(font, "拖动定正线", x+9, y+30, SurveyCanvas.TEXT, false);
        g.drawString(font, "进站机 ↔ 进站机 / 站中心", x+9, y+52, SurveyCanvas.TEXT, false);
    }

    private EditBox name, code;
    private Button done;

    public static void tools(GuiGraphics g, boolean stock, boolean finish, boolean view) {
        if (view) hint(g, "右键打开站点平面图");
        else if (stock) hint(g, finish ? "属性 → 保存股道" : "站场图 → 股道 → 点选钢轨");
        else hint(g, "空白图纸 · 右键钢轨开始测绘");
    }

    public void naming(GuiGraphics g, double t, float partial) {
        hint(g, t < 1 ? "属性 → 股道名称" : "股道名称  3  →  保存股道");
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
