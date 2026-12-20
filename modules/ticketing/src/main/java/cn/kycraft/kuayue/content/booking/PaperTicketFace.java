package cn.kycraft.kuayue.content.booking;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;


final class PaperTicketFace {
    private static final ResourceLocation PAPER = ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/paper_ticket.png");
    static void paint(GuiGraphics graphics, Font font, CompoundTag ticket, int width, int height) {
        graphics.blit(PAPER, 0, 0, width, height, 0, 0, 571, 379, 571, 379);
        if (!PaperTicketData.valid(ticket)) return;
        boolean through = !ticket.getString("via").isEmpty();
        float left = 18, right = width - 18, center = width / 2f;
        int detailOffset = through ? 12 : 0;
        TrsSkin.text(graphics, font, ticket.getString("number"), left, 12, TrsSkin.TICKET_RED);
        if (through) TrsSkin.textRight(graphics, font, ticket.getString("seller"), right, 12, TrsSkin.BLACK);
        paintTicketRouteText(graphics, font, ticket.getString("from"), 62, 29);
        paintTicketRouteText(graphics, font, ticket.getString("train"), center, 29);
        paintTicketRouteText(graphics, font, ticket.getString("destination"), width - 62, 29);
        TrsSkin.hline(graphics, center - 20, 45, 40, TrsSkin.BLACK);
        TrsSkin.textCentered(graphics, font, ticket.getString("fromPinyin"), 62, 47, TrsSkin.BLACK);
        TrsSkin.textCentered(graphics, font, ticket.getString("toPinyin"), width - 62, 47, TrsSkin.BLACK);
        if (through) {
            TrsSkin.text(graphics, font, ticket.getString("via"), left, 59, TrsSkin.BLACK);
            TrsSkin.textRight(graphics, font, ticket.getString("throughType"), right, 59, TrsSkin.BLACK);
        }
        TrsSkin.text(graphics, font, ticket.getString("departure"), left, 62 + detailOffset, TrsSkin.BLACK);
        TrsSkin.textRight(graphics, font, ticket.getString("seat"), right, 62 + detailOffset, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, ticket.getString("price"), left, 76 + detailOffset, TrsSkin.BLACK);
        if (!ticket.getString("fareMark").isEmpty()) paintTicketFareMark(graphics, font, ticket.getString("fareMark"), center, 80 + detailOffset);
        TrsSkin.textRight(graphics, font, ticket.getString("seatClass"), right, 76 + detailOffset, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, ticket.getString("notice"), left, 91 + detailOffset, TrsSkin.BLACK);
        paintTicketFooter(graphics, font, ticket, left, right, 107 + detailOffset, ticket.getString("seller"));
    }

    private static void paintTicketFooter(GuiGraphics graphics, Font font, CompoundTag ticket, float left, float right, float y, String seller) {
        String identity = ticket.getString("identity");
        float boxWidth = right - left - 50;
        float textScale = Math.min(1f, boxWidth / Math.max(1, font.width(identity)));
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(left, y + 1, 0);
        pose.scale(textScale, textScale, 1f);
        TrsSkin.text(graphics, font, identity, 0, 0, TrsSkin.BLACK);
        pose.popPose();

        float boxTop = y + 14;
        int boxHeight = 28;
        for (int offset = 0; offset < boxWidth; offset += 6) {
            float dash = Math.min(4, boxWidth - offset);
            TrsSkin.hline(graphics, left + offset, boxTop, dash, TrsSkin.BLACK);
            TrsSkin.hline(graphics, left + offset, boxTop + boxHeight - 1, dash, TrsSkin.BLACK);
        }
        for (int offset = 0; offset < boxHeight; offset += 6) {
            int dash = Math.min(4, boxHeight - offset);
            TrsSkin.vline(graphics, left, boxTop + offset, dash, TrsSkin.BLACK);
            TrsSkin.vline(graphics, left + boxWidth - 1, boxTop + offset, dash, TrsSkin.BLACK);
        }
        float center = left + boxWidth / 2;
        TrsSkin.textCentered(graphics, font, "买票请到12306  发货请到95306", center, boxTop + 4, TrsSkin.BLACK);
        TrsSkin.textCentered(graphics, font, "中国铁路祝您旅途愉快", center, boxTop + 16, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, ticket.getString("orderNumber") + ticket.getString("number"), left, y + 49, TrsSkin.BLACK);
        TrsSkin.textRight(graphics, font, seller, right, y + 49, TrsSkin.BLACK);
        paintTicketCodeDecoration(graphics, right - 38, y + 2, ticket.getString("number"));
    }

    private static void paintTicketCodeDecoration(GuiGraphics graphics, float x, float y, String ticketNumber) {
        // Decorative pixel pattern. It carries no encoded ticket or passenger data.
        var pattern = new java.util.Random(ticketNumber.hashCode());
        for (int row = 0; row < 19; row++) {
            for (int column = 0; column < 19; column++) {
                if ((row < 7 && (column < 7 || column >= 12)) || (row >= 12 && column < 7)) continue;
                if (pattern.nextBoolean()) TrsSkin.rect(graphics, x + column * 2, y + row * 2, 2, 2, TrsSkin.BLACK);
            }
        }
        for (int corner = 0; corner < 3; corner++) {
            float px = x + (corner == 1 ? 26 : 0);
            float py = y + (corner == 2 ? 26 : 0);
            TrsSkin.rect(graphics, px, py, 12, 12, TrsSkin.BLACK);
            TrsSkin.rect(graphics, px + 2, py + 2, 8, 8, TrsSkin.WHITE);
            TrsSkin.rect(graphics, px + 4, py + 4, 4, 4, TrsSkin.BLACK);
        }
    }

    private static void paintTicketRouteText(GuiGraphics graphics, Font font, String value, float center, float y) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(center, y, 0);
        pose.scale(1.5f, 1.5f, 1f);
        TrsSkin.textCentered(graphics, font, value, 0, 0, TrsSkin.BLACK);
        pose.popPose();
    }

    private static void paintTicketFareMark(GuiGraphics graphics, Font font, String mark, float center, float y) {
        for (int dy = -7; dy <= 7; dy++) {
            int outer = (int) Math.sqrt(56 - dy * dy);
            if (Math.abs(dy) >= 7) {
                TrsSkin.hline(graphics, center - outer, y + dy, outer * 2 + 1, TrsSkin.BLACK);
            } else {
                int inner = (int) Math.sqrt(42 - dy * dy);
                TrsSkin.hline(graphics, center - outer, y + dy, outer - inner + 1, TrsSkin.BLACK);
                TrsSkin.hline(graphics, center + inner, y + dy, outer - inner + 1, TrsSkin.BLACK);
            }
        }
        TrsSkin.textInCentered(graphics, font, mark, center, y - 7, 15, TrsSkin.BLACK);
    }

}
