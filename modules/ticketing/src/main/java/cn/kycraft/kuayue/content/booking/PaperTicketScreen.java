package cn.kycraft.kuayue.content.booking;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

final class PaperTicketScreen extends Screen {
    private final CompoundTag ticket;

    PaperTicketScreen(CompoundTag ticket) {
        super(Component.literal("车票检视"));
        this.ticket = ticket.copy();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xA0000000);
        int paperWidth = 296;
        int paperHeight = 196;
        float scale = Math.min((width - 20f) / paperWidth, (height - 28f) / paperHeight);
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate((width - paperWidth * scale) / 2, (height - paperHeight * scale) / 2, 0);
        pose.scale(scale, scale, 1);
        PaperTicketFace.paint(graphics, font, ticket, paperWidth, paperHeight);
        pose.popPose();
        graphics.drawCenteredString(font, "Esc  关闭", width / 2, height - 14, 0xFFFFFFFF);
    }
}
