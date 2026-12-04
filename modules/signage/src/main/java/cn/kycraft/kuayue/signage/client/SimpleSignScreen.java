package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.signage.data.SimpleSignData;
import cn.kycraft.kuayue.signage.menu.SimpleSignMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/**
 * Client-side editor screen for {@code EditType.SPEED} and {@code EditType.NUM} signage.
 */
public class SimpleSignScreen extends AbstractContainerScreen<SimpleSignMenu> {

    private final SimpleSignData data;
    private EditBox contentBox;
    private EditBox hexColorBox;

    public SimpleSignScreen(SimpleSignMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.data = menu.getInitialData();
        this.imageWidth = 240;
        this.imageHeight = 120;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.leftPos;
        int top = this.topPos;

        contentBox = new EditBox(this.font, left + 16, top + 28, this.imageWidth - 32, 18, Component.empty());
        contentBox.setMaxLength(SimpleSignData.MAX_STRING_LENGTH);
        contentBox.setValue(data.getContent());
        contentBox.setResponder(data::setContent);
        addRenderableWidget(contentBox);

        hexColorBox = new EditBox(this.font, left + 16, top + 54, 88, 18, Component.translatable("screen.kuayue.laquered_board.hex_color"));
        hexColorBox.setMaxLength(7);
        hexColorBox.setValue(String.format(Locale.ROOT, "#%06X", data.getColor() & 0xFFFFFF));
        hexColorBox.setResponder(this::onHexChanged);
        addRenderableWidget(hexColorBox);

        int footerY = top + this.imageHeight - 28;
        addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.confirm"), b -> saveAndClose())
                .bounds(left + this.imageWidth - 136, footerY, 60, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.cancel"), b -> onClose())
                .bounds(left + this.imageWidth - 72, footerY, 60, 20).build());
    }

    private void onHexChanged(String raw) {
        if (raw == null) return;
        String s = raw.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() == 6) {
            try {
                data.setColor(Integer.parseInt(s, 16) & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private void saveAndClose() {
        data.setContent(contentBox.getValue());
        PacketDistributor.sendToServer(new LaqueredBoardUpdatePayload(menu.getBlockPos(), data.toTag()));
        onClose();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        guiGraphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xEE22252A);
        guiGraphics.renderOutline(leftPos, topPos, imageWidth, imageHeight, 0xFF5A6270);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawCenteredString(this.font, this.title, this.imageWidth / 2, 8, 0xFFF0F4F8);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.getFocused() instanceof EditBox box && box.isFocused()) {
            if (keyCode == 256) {
                onClose();
                return true;
            }
            if (box.keyPressed(keyCode, scanCode, modifiers) || box.canConsumeInput()) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
