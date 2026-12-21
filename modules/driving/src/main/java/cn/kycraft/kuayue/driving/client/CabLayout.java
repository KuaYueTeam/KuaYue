package cn.kycraft.kuayue.driving.client;

import cn.kycraft.kuayue.driving.*;

import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

import java.util.*;
import java.util.function.BiConsumer;

/** LKJ device surface, shared with the world-mounted display. */
public final class CabLayout {
    public static final int KEY_TOP = LkjDisplay.HEIGHT + 8;
    public static final int HEIGHT = KEY_TOP + 15 + 12;
    private static final ResourceLocation DEVICES =
            ResourceLocation.parse("kuayue:textures/gui/lkj2000/devices.png");
    private static final Style FONT = Style.EMPTY.withFont(ResourceLocation.parse("kuayue:lkj"));

    public static ModularUI build(CabMenu menu, Player player) {
        return CabUiWrapper.build(menu, player);
    }

    private record Key(
            int x, int y, int w, int h, String label, String digit, String action, int v) {}

    private static final List<Key> KEYS = keys();

    private static List<Key> keys() {
        var keys = new ArrayList<Key>();
        keys.add(new Key(15, KEY_TOP + 2, 22, 22, "警惕", "", "confirmAlarm", 0));
        keys.add(new Key(40, KEY_TOP, 19, 12, "解锁", "", "unlock", 51));
        keys.add(new Key(40, KEY_TOP + 15, 19, 12, "缓解", "", "resetBreak", 51));
        String[] labels = {"向前", "调车", "车位", "进路号", "定标", "向后", "开车", "校正", "出入库", "巡检"};
        for (int i = 0; i < 10; i++)
            keys.add(
                    new Key(
                            60 + i % 5 * 20,
                            KEY_TOP + i / 5 * 15,
                            19,
                            12,
                            labels[i],
                            "" + (i + 1) % 10,
                            "" + (i + 1) % 10,
                            1));
        String[] common = {"查询", " ↑", "转储", "设定", " ←", " ↓", " →", "确认"};
        String[] actions = {"query", "up", "store", "settings", "left", "down", "right", "confirm"};
        for (int i = 0; i < 8; i++)
            keys.add(
                    new Key(
                            160 + i % 4 * 20,
                            KEY_TOP + i / 4 * 15,
                            19,
                            12,
                            common[i],
                            "",
                            actions[i],
                            26));
        return List.copyOf(keys);
    }

    public static void clickLkj(
            float x, float y, LkjDisplayData.View view, BiConsumer<String, Integer> send) {
        for (var k : KEYS)
            if (inside(x, y, k.x, k.y, k.w, k.h)) {
                send.accept(k.action, 0);
                return;
            }
        if (y < LkjDisplay.HEIGHT) LkjDisplay.click(x, y, view, send);
    }

    private static boolean inside(float x, float y, int bx, int by, int w, int h) {
        return x >= bx && x < bx + w && y >= by && y < by + h;
    }

    public static void drawLkj(GuiGraphics g, LkjDisplayData.View v, LkjCurve.View curve) {
        drawLkj(g, v, curve, false);
    }

    static boolean cardHit(float x, float y) {
        return x >= 256 && x < 268 && y >= 55 && y < 137;
    }

    static void drawLkj(GuiGraphics g, LkjDisplayData.View v, LkjCurve.View curve, boolean card) {
        rect(g, 0, 0, 256, HEIGHT, 0xff28292c);
        LkjDisplay.draw(g, v, curve, card);
        for (var k : KEYS) {
            atlas(
                    g,
                    DEVICES,
                    k.x,
                    k.y,
                    k.w,
                    k.h,
                    k.w == 22 ? 212 : 173,
                    k.v,
                    k.w == 22 ? 44 : 38,
                    k.w == 22 ? 44 : 24,
                    256);
            boolean release = k.action.equals("resetBreak") && v.route().brakes().releaseAllowed();
            if (release) rect(g, k.x + 1, k.y + 1, k.w - 2, k.h - 2, 0xff57ff57);
            if (!k.digit.isEmpty()) {
                text(g, k.label, k.x + 2, k.y + 2, 5, 2f / k.label.length(), 0, 0, 0xffeeeeee);
                text(g, k.digit, k.x + 14, k.y + 7, 4, 1, 0, 0, 0xffffffff);
            } else {
                text(
                        g,
                        k.label,
                        k.x + (k.w == 22 ? 4 : 3),
                        k.y + (k.w == 22 ? 7 : 3),
                        k.w == 22 ? 7 : 6,
                        1,
                        0,
                        0,
                        release ? 0xff0000a8 : 0xffeeeeee);
            }
        }
    }

    private static void rect(GuiGraphics g, int x, int y, int w, int h, int c) {
        g.fill(x, y, x + w, y + h, c);
    }

    /** Explicit TSX anchor and fontWidth; the 8-unit em is independent of line spacing. */
    private static void text(
            GuiGraphics g,
            String text,
            float x,
            float y,
            float size,
            float widthScale,
            float pivotX,
            float pivotY,
            int color) {
        var font = Minecraft.getInstance().font;
        var content = Component.literal(text).withStyle(FONT);
        float sy = size / 8, sx = sy * widthScale;
        g.pose().pushPose();
        g.pose()
                .translate(
                        x - font.width(content) * sx * pivotX,
                        y - font.lineHeight * sy * pivotY,
                        1);
        g.pose().scale(sx, sy, 1);
        g.drawString(font, content, 0, 0, color, false);
        g.pose().popPose();
    }

    private static void atlas(
            GuiGraphics g,
            ResourceLocation texture,
            int x,
            int y,
            int w,
            int h,
            int u,
            int v,
            int tw,
            int th,
            int size) {
        g.blit(texture, x, y, w, h, u, v, tw, th, size, size);
    }
}
