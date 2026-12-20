package cn.kycraft.kuayue.interlocking.design;

import com.lowdragmc.lowdraglib2.gui.texture.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;

import java.util.*;

final class TreeIcons {
    private static final Map<String, IGuiTexture> cache = new HashMap<>();

    static IGuiTexture texture(String key) {
        if (key.equalsIgnoreCase("indicator"))
            return (g, mx, my, x, y, w, h, t) -> {
                int u = (int) x, v = (int) y;
                g.fill(u + 1, v + 5, u + 15, v + 11, 0xff232331);
                g.fill(u + 2, v + 7, u + 7, v + 9, 0xfff6edc8);
                g.fill(u + 9, v + 7, u + 14, v + 9, 0xffe56665);
            };
        if (key.equalsIgnoreCase("bus"))
            return (g, mx, my, x, y, w, h, t) -> {
                for (int i = 0; i < 3; i++) {
                    int u = (int) x + 1, v = (int) y + 3 + 4 * i;
                    g.fill(u, v, u + 14, v + 1, 0xff75daf9);
                    g.fill(u + 2 + i * 4, v - 1, u + 5 + i * 4, v + 2, 0xffffcd71);
                }
            };
        return cache.computeIfAbsent(
                key,
                k ->
                        SpriteTexture.of(
                                "kuayue:textures/gui/interlocking/tree/"
                                        + k.toLowerCase(Locale.ROOT)
                                        + ".png"));
    }

    static UIElement icon(IGuiTexture texture, int size) {
        return new UIElement()
                .layout(l -> l.width(size).height(size).flexShrink(0))
                .style(s -> s.backgroundTexture(texture))
                .setAllowHitTest(false);
    }
}
