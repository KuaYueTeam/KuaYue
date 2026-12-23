package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.KynFeed;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

final class KynArticleView {
    private static final int LEFT = 24, RIGHT = 456, CENTER = 240;
    private static final int BODY_TOP = 200, LINE_HEIGHT = 12, VISIBLE = 7;
    private final KynPortrait portraits;
    private KynFeed.Entry displayed;
    private Font laidOutFont;
    private List<FormattedCharSequence> body = List.of();
    private int first;

    KynArticleView(KynPortrait portraits) { this.portraits = portraits; }

    void reset() {
        first = 0;
    }

    void paint(GuiGraphics g, Font font, KynFeed.Entry notice) {
        if (!notice.equals(displayed) || font != laidOutFont) layout(font, notice);
        TrsSkin.text(g, font, "‹ 返回新闻", LEFT, 135, TrsSkin.SILVER_DARKER);
        var moderation = notice.moderation();
        var title = Component.literal(moderation == null ? KynObituary.heading(notice) : notice.headline())
                .withStyle(ChatFormatting.BOLD);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(CENTER, 153, 0);
        float titleScale = Math.min(1.45f, 348f / Math.max(1, font.width(title)));
        pose.scale(titleScale, titleScale, 1);
        g.drawString(font, title, -font.width(title) / 2, 0, TrsSkin.BLACK, false);
        pose.popPose();
        String edition = moderation != null ? moderation.edition() : "KYN 新闻中心　特别通稿" + (notice.deaths() > 1 ? "　连续追踪" : "");
        TrsSkin.textCentered(g, font, edition,
                CENTER, 175, TrsSkin.SILVER_DARKER);
        if (moderation == null && notice.subject() != null) portraits.paint(g, notice.subject(), 421, 148, 32);
        TrsSkin.hline(g, LEFT, 191, RIGHT - LEFT, TrsSkin.SILVER_DARKER);

        for (int i = first; i < Math.min(first + VISIBLE, body.size()); i++) {
            var line = body.get(i);
            int x = moderation == null && i == body.size() - 1 ? CENTER - font.width(line) / 2 : LEFT;
            g.drawString(font, line, x, BODY_TOP + (i - first) * LINE_HEIGHT, TrsSkin.BLACK, false);
        }

        TrsSkin.hline(g, LEFT, 291, RIGHT - LEFT, TrsSkin.SILVER_DARKER);
        TrsSkin.text(g, font, "上一屏", LEFT, 298, first > 0 ? TrsSkin.BLACK : TrsSkin.SILVER_DARK);
        TrsSkin.textCentered(g, font, "正文  " + (first + 1) + "–" + Math.min(first + VISIBLE, body.size())
                + " / " + body.size(), CENTER, 298, TrsSkin.SILVER_DARKER);
        TrsSkin.textRight(g, font, "下一屏", RIGHT, 298, first < last() ? TrsSkin.BLACK : TrsSkin.SILVER_DARK);
    }

    private void layout(Font font, KynFeed.Entry notice) {
        displayed = notice;
        laidOutFont = font;
        var lines = new ArrayList<FormattedCharSequence>();
        var moderation = notice.moderation();
        var paragraphs = moderation == null ? KynObituary.paragraphs(notice) : moderation.paragraphs(notice);
        for (var paragraph : paragraphs) {
            lines.addAll(font.split(Component.literal("　　" + paragraph), RIGHT - LEFT));
            lines.add(FormattedCharSequence.EMPTY);
        }
        if (moderation == null) {
            lines.add(Component.literal(KynObituary.closing(notice)).withStyle(ChatFormatting.BOLD).getVisualOrderText());
        } else {
            lines.removeLast();
        }
        body = List.copyOf(lines);
        move(0);
    }

    private int last() { return Math.max(0, body.size() - VISIBLE); }

    private void move(int rows) { first = Math.clamp(first + rows, 0, last()); }

    void click(float x, float y, Runnable back) {
        if (x >= LEFT && x < 99 && y >= 131 && y < 149) back.run();
        else if (y >= 293 && y < 311) {
            if (x >= LEFT && x < 82) move(-VISIBLE);
            else if (x > 398 && x <= RIGHT) move(VISIBLE);
        }
    }

    void scroll(int step) { move(step * 3); }

    boolean key(int key) {
        switch (key) {
            case GLFW.GLFW_KEY_PAGE_UP -> move(-VISIBLE);
            case GLFW.GLFW_KEY_PAGE_DOWN -> move(VISIBLE);
            case GLFW.GLFW_KEY_UP -> move(-1);
            case GLFW.GLFW_KEY_DOWN -> move(1);
            case GLFW.GLFW_KEY_HOME -> first = 0;
            case GLFW.GLFW_KEY_END -> first = last();
            default -> { return false; }
        }
        return true;
    }
}
