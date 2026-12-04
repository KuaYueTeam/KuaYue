package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import cn.kycraft.kuayue.signage.menu.CarriageTypeSignMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Locale;

/**
 * Resizable, non-fullscreen floating editor for carriage type signage ({@code EditType.TYPE}).
 */
public class CarriageTypeSignScreen extends ResizableSignageScreen<CarriageTypeSignMenu> {

    private final CarriageTypeSignData data;
    private final EditBox[] boxes = new EditBox[5];
    private EditBox hexColorBox;
    private Button revertButton;
    private Button confirmButton;
    private Button cancelButton;

    public CarriageTypeSignScreen(CarriageTypeSignMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, 300, 156, 230, 140);
        this.data = menu.getInitialData();
    }

    @Override
    protected void initWidgets() {
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            EditBox box = new EditBox(this.font, 0, 0, 80, 18, Component.empty());
            box.setMaxLength(CarriageTypeSignData.MAX_STRING_LENGTH);
            box.setValue(data.getField(i));
            box.setResponder(v -> data.setField(idx, v));
            addRenderableWidget(box);
            boxes[i] = box;
        }

        hexColorBox = new EditBox(this.font, 0, 0, 84, 18, Component.translatable("screen.kuayue.laquered_board.hex_color"));
        hexColorBox.setMaxLength(7);
        hexColorBox.setValue(String.format(Locale.ROOT, "#%06X", data.getColor() & 0xFFFFFF));
        hexColorBox.setResponder(this::onHexChanged);
        addRenderableWidget(hexColorBox);

        revertButton = addRenderableWidget(Button.builder(revertLabel(), b -> {
            data.setRevert(!data.isRevert());
            b.setMessage(revertLabel());
        }).bounds(0, 0, 84, 18).build());

        confirmButton = addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.confirm"), b -> saveAndClose())
                .bounds(0, 0, 60, 20).build());
        cancelButton = addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.cancel"), b -> onClose())
                .bounds(0, 0, 60, 20).build());
    }

    @Override
    protected void layoutWidgets() {
        int left = this.leftPos;
        int top = this.topPos;
        int pad = 12;
        int innerW = this.imageWidth - pad * 2;
        int gap = 6;
        int leftColW = Math.max(70, (innerW - gap) * 4 / 9);
        int rightColW = Math.max(70, innerW - leftColW - gap);
        int rightColX = left + pad + leftColW + gap;
        int halfRight = Math.max(30, (rightColW - 4) / 2);

        int row1Y = top + TITLE_BAR_HEIGHT + 8;
        int row2Y = row1Y + 24;
        int row3Y = row2Y + 26;

        setBox(boxes[0], left + pad, row1Y, leftColW);
        setBox(boxes[1], left + pad, row2Y, leftColW);
        setBox(boxes[2], rightColX, row1Y, halfRight);
        setBox(boxes[3], rightColX + rightColW - halfRight, row1Y, halfRight);
        setBox(boxes[4], rightColX, row2Y, rightColW);

        setBox(hexColorBox, left + pad, row3Y, Math.min(90, leftColW));
        revertButton.setPosition(left + pad + hexColorBox.getWidth() + 8, row3Y);

        int footerY = top + this.imageHeight - 26;
        confirmButton.setPosition(left + this.imageWidth - 134, footerY);
        cancelButton.setPosition(left + this.imageWidth - 70, footerY);
    }

    private static void setBox(EditBox box, int x, int y, int width) {
        box.setPosition(x, y);
        box.setWidth(width);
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
