package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client-side UI infrastructure for editing a laquered board (水牌).
 * Provides the 7 editable fields, endpoint mirroring, and C2S persistence.
 */
public class LaqueredBoardScreen extends AbstractContainerScreen<LaqueredBoardMenu> {

    private final LaqueredBoardData boardData;

    private EditBox leftTopBox;
    private EditBox leftBottomBox;
    private EditBox rightTopBox;
    private EditBox rightBottomBox;
    private EditBox trainNumberBox;
    private EditBox leftLevelBox;
    private EditBox rightLevelBox;

    public LaqueredBoardScreen(LaqueredBoardMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.boardData = menu.getInitialBoardData();
        this.imageWidth = 320;
        this.imageHeight = 140;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.leftPos;
        int top = this.topPos;

        leftTopBox = addField(left + 12, top + 24, 110, 18, boardData.getLeftTop(), "screen.kuayue.laquered_board.left_top");
        leftBottomBox = addField(left + 12, top + 50, 110, 18, boardData.getLeftBottom(), "screen.kuayue.laquered_board.left_bottom");

        leftLevelBox = addField(left + 130, top + 24, 24, 18, boardData.getLeftTrainLevel(), "screen.kuayue.laquered_board.left_level");
        rightLevelBox = addField(left + 166, top + 24, 24, 18, boardData.getRightTrainLevel(), "screen.kuayue.laquered_board.right_level");
        trainNumberBox = addField(left + 130, top + 50, 60, 18, boardData.getTrainNumber(), "screen.kuayue.laquered_board.train_number");

        rightTopBox = addField(left + 198, top + 24, 110, 18, boardData.getRightTop(), "screen.kuayue.laquered_board.right_top");
        rightBottomBox = addField(left + 198, top + 50, 110, 18, boardData.getRightBottom(), "screen.kuayue.laquered_board.right_bottom");

        int btnY = top + 96;
        addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.mirror"), b -> mirrorFields())
                .bounds(left + 12, btnY, 64, 20)
                .build());
        addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.confirm"), b -> saveAndClose())
                .bounds(left + imageWidth - 136, btnY, 60, 20)
                .build());
        addRenderableWidget(Button.builder(Component.translatable("screen.kuayue.laquered_board.cancel"), b -> onClose())
                .bounds(left + imageWidth - 72, btnY, 60, 20)
                .build());
    }

    private EditBox addField(int x, int y, int width, int height, String initialValue, String hintKey) {
        EditBox box = new EditBox(this.font, x, y, width, height, Component.translatable(hintKey));
        box.setMaxLength(LaqueredBoardData.MAX_STRING_LENGTH);
        box.setValue(initialValue == null ? "" : initialValue);
        addRenderableWidget(box);
        return box;
    }

    private void mirrorFields() {
        String lt = leftTopBox.getValue();
        String lb = leftBottomBox.getValue();
        leftTopBox.setValue(rightTopBox.getValue());
        leftBottomBox.setValue(rightBottomBox.getValue());
        rightTopBox.setValue(lt);
        rightBottomBox.setValue(lb);
    }

    private void saveAndClose() {
        boardData.setLeftTop(leftTopBox.getValue());
        boardData.setLeftBottom(leftBottomBox.getValue());
        boardData.setRightTop(rightTopBox.getValue());
        boardData.setRightBottom(rightBottomBox.getValue());
        boardData.setTrainNumber(trainNumberBox.getValue());
        boardData.setLeftTrainLevel(leftLevelBox.getValue());
        boardData.setRightTrainLevel(rightLevelBox.getValue());
        PacketDistributor.sendToServer(new LaqueredBoardUpdatePayload(menu.getBlockPos(), boardData.toTag()));
        onClose();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int left = this.leftPos;
        int top = this.topPos;
        guiGraphics.fill(left, top, left + imageWidth, top + imageHeight, 0xE6F5F5F5);
        int stripeColor = 0xFF000000 | (boardData.getColor() & 0xFFFFFF);
        guiGraphics.fill(left + 8, top + 46, left + 126, top + 72, stripeColor);
        guiGraphics.fill(left + 194, top + 46, left + imageWidth - 8, top + 72, stripeColor);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawCenteredString(this.font, this.title, this.imageWidth / 2, 8, 0x202020);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.getFocused() instanceof EditBox box && box.isFocused()) {
            if (keyCode == 256) { // ESC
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
