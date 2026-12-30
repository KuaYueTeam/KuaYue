package cn.kycraft.kuayue.interlocking.client;

import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Shared station drawing toolbar. All coordinates are local to the clipped drawing surface. */
public final class DrawingToolbar {
    private static final int MARGIN = 5, STEP = 22;
    private static final Map<String, SpriteTexture> textures = new HashMap<>();

    private DrawingToolbar() {}

    /** A drawing mode with a tooltip and a 16 px sprite in gui/interlocking/operations. */
    public interface Tool {
        String title();
        String icon();
        default boolean enabled() { return true; }
    }

    private static int rows(int height) {
        return Math.max(1, (height - 2 * MARGIN) / STEP);
    }

    /** Width to leave clear when fitting track geometry, including wrapped columns. */
    public static int width(int count, int height) {
        return count == 0 ? 0 : 2 * MARGIN + STEP * Math.ceilDiv(count, rows(height));
    }

    /** Returns the tool under the pointer, including disabled tools which still cover the map. */
    public static <T> T hit(List<T> tools, int height, int x, int y) {
        if (x < MARGIN || y < MARGIN || y >= height) return null;
        int row = (y - MARGIN) / STEP;
        int rows = rows(height);
        int index = (x - MARGIN) / STEP * rows + row;
        return row < rows && index < tools.size() ? tools.get(index) : null;
    }

    /** Paint after the diagram, using the same local pointer and height as hit testing. */
    public static void draw(GuiGraphics g, List<? extends Tool> tools, Tool selected,
            int height, int mx, int my) {
        int rows = rows(height);
        var hover = hit(tools, height, mx, my);
        for (int i = 0; i < tools.size(); i++) {
            var tool = tools.get(i);
            int x = MARGIN + 1 + STEP * (i / rows);
            int y = MARGIN + 1 + STEP * (i % rows);
            g.fill(x - 1, y - 1, x + 21, y + 21, 0xcc11151b);
            g.fill(x, y, x + 20, y + 20, selected == tool ? 0xff296990
                    : hover == tool && tool.enabled() ? 0xff4d5466 : 0xff373844);
            textures.computeIfAbsent(tool.icon(), key ->
                    SpriteTexture.of("kuayue:textures/gui/interlocking/operations/" + key + ".png"))
                    .draw(g, mx, my, x + 2, y + 2, 16, 16, 0);
            if (!tool.enabled()) g.fill(x, y, x + 20, y + 20, 0x99252932);
        }
        if (hover != null) {
            var font = Minecraft.getInstance().font;
            int x = width(tools.size(), height) + 2;
            int y = MARGIN + 11 + STEP * (tools.indexOf(hover) % rows);
            g.fill(x - 3, y - 6, x + font.width(hover.title()) + 3, y + 6, 0xef121721);
            g.drawString(font, hover.title(), x, y - 4, 0xffdce4ee, false);
        }
    }
}
