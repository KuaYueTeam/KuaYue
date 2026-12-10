package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.signage.data.SimpleSignData;
import cn.kycraft.kuayue.signage.menu.SimpleSignMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import cn.kycraft.kuayue.ui.screen.FloatingResizableScreen;
import cn.kycraft.kuayue.ui.widget.BlueprintButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/**
 * Resizable, non-fullscreen floating editor for {@code EditType.SPEED} and {@code EditType.NUM} signage.
 */
public class SimpleSignScreen extends FloatingResizableScreen<SimpleSignMenu> {

    private final SimpleSignData data;
    private EditBox contentBox;
    private EditBox hexColorBox;
    private Button confirmButton;
    private Button cancelButton;

    public SimpleSignScreen(SimpleSignMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, 240, 124, 180, 112);
        this.data = menu.getInitialData();
    }

    @Override
    protected void initWidgets() {
        contentBox = new EditBox(this.font, 0, 0, 160, 18, Component.empty());
        contentBox.setMaxLength(SimpleSignData.MAX_STRING_LENGTH);
        contentBox.setValue(data.getContent());
        contentBox.setResponder(data::setContent);
        addRenderableWidget(contentBox);

        hexColorBox = new EditBox(this.font, 0, 0, 88, 18, Component.translatable("screen.kuayue.laquered_board.hex_color"));
        hexColorBox.setMaxLength(7);
        hexColorBox.setValue(String.format(Locale.ROOT, "#%06X", data.getColor() & 0xFFFFFF));
        hexColorBox.setResponder(this::onHexChanged);
        addRenderableWidget(hexColorBox);

        confirmButton = addRenderableWidget(BlueprintButton.confirm(
                Component.translatable("screen.kuayue.laquered_board.confirm"),
                b -> saveAndClose()
        ));
        cancelButton = addRenderableWidget(new BlueprintButton(
                0, 0, 60, 20,
                Component.translatable("screen.kuayue.laquered_board.cancel"),
                b -> onClose(),
                BlueprintButton.Variant.STANDARD
        ));
    }

    @Override
    protected void layoutWidgets() {
        int left = this.leftPos;
        int top = this.topPos;
        int pad = 14;
        int innerW = this.imageWidth - pad * 2;

        contentBox.setPosition(left + pad, top + TITLE_BAR_HEIGHT + 8);
        contentBox.setWidth(innerW);

        hexColorBox.setPosition(left + pad, top + TITLE_BAR_HEIGHT + 34);
        hexColorBox.setWidth(Math.min(96, innerW));

        int footerY = top + this.imageHeight - 26;
        confirmButton.setPosition(left + this.imageWidth - 134, footerY);
        cancelButton.setPosition(left + this.imageWidth - 70, footerY);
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
        PacketDistributor.sendToServer(new LaqueredBoardUpdatePayload(
                menu.getBlockPos(),
                menu.getTypeId(),
                menu.getExpectedRevision(),
                data.toTag()
        ));
        onClose();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        renderWindowFrame(guiGraphics, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawCenteredString(this.font, this.title, this.imageWidth / 2, 6, 0xFFF0F4F8);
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
