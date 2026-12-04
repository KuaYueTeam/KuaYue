package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import cn.kycraft.kuayue.signage.menu.CarriageTypeSignMenu;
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
 * Client-side editor screen for carriage type signage ({@code EditType.TYPE}).
 */
public class CarriageTypeSignScreen extends AbstractContainerScreen<CarriageTypeSignMenu> {

    private final CarriageTypeSignData data;
    private final EditBox[] boxes = new EditBox[5];
    private EditBox hexColorBox;
    private Button revertButton;

    public CarriageTypeSignScreen(CarriageTypeSignMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.data = menu.getInitialData();
        this.imageWidth = 300;
        this.imageHeight = 156;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.leftPos;
        int top = this.topPos;

        boxes[0] = addField(left + 12, top + 24, 96, 18, data.getField(0), 0);
        boxes[1] = addField(left + 12, top + 48, 96, 18, data.getField(1), 1);
        boxes[2] = addField(left + 116, top + 24, 52, 18, data.getField(2), 2);
        boxes[3] = addField(left + 174, top + 24, 52, 18, data.getField(3), 3);
        boxes[4] = addField(left + 116, top + 48, 110, 18, data.getField(4), 4);

        hexColorBox = new EditBox(this.font, left + 12, top + 78, 84, 18, Component.translatable("screen.kuayue.laquered_board.hex_color"));
        hexColorBox.setMaxLength(7);
        hexColorBox.setValue(String.format(Locale.ROOT, "#%06X", data.getColor() & 0xFFFFFF));
        hexColorBox.setResponder(this::onHexChanged);
        addRenderableWidget(hexColorBox);

        revertButton = addRenderableWidget(Button.builder(revertLabel(), b -> {
            data.setRevert(!data.isRevert());
            b.setMessage(revertLabel());
        }).bounds(left + 108, top + 78, 84, 18).build());

        int footerY = top + this.imageHeight - 28;
        addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.confirm"), b -> saveAndClose())
                .bounds(left + this.imageWidth - 136, footerY, 60, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.cancel"), b -> onClose())
                .bounds(left + this.imageWidth - 72, footerY, 60, 20).build());
    }

    private EditBox addField(int x, int y, int width, int height, String value, int index) {
        EditBox box = new EditBox(this.font, x, y, width, height, Component.empty());
        box.setMaxLength(CarriageTypeSignData.MAX_STRING_LENGTH);
        box.setValue(value == null ? "" : value);
        box.setResponder(v -> data.setField(index, v));
        addRenderableWidget(box);
        return box;
    }

    private Component revertLabel() {
        return Component.translatable(data.isRevert()
                ? "screen.kuayue.carriage_type.revert_on"
                : "screen.kuayue.carriage_type.revert_off");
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
        for (int i = 0; i < 5; i++) {
            data.setField(i, boxes[i].getValue());
        }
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
