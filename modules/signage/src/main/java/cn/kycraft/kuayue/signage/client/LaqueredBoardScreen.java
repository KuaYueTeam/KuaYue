package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Complete client-side editor for laquered boards (水牌):
 * <ul>
 *   <li>Live 1.3 : 0.23 proportional board preview with railway logo, colored stripes, and 7 text fields</li>
 *   <li>Text editing mode with one-click left/right endpoint mirroring</li>
 *   <li>Color editing mode with preset carriage-series palette and HEX input</li>
 *   <li>2D offset editor in {@code [-0.5, 0.5]} with drag support and reset</li>
 * </ul>
 */
public class LaqueredBoardScreen extends AbstractContainerScreen<LaqueredBoardMenu> {

    private static final ResourceLocation LOGO_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "textures/laquered_board/laquered_board_logo.png");

    private static final float BOARD_ASPECT_RATIO = 0.23f / 1.3f;
    private static final float OFFSET_MIN = -0.5f;
    private static final float OFFSET_MAX = 0.5f;

    private static final int[] PRESET_COLORS = {
            0xE82E18, // 25G Red
            0x0056CC, // 25K Blue
            0x072576, // 25T Deep Blue
            0x60A0B0, // 25Z Cyan-Blue
            0x2B4CA1, // CM1 Blue
            0xFFFF00, // 25B Yellow
            0xFFFFFF, // Freight White
            0x0C0C0C  // Classic Black
    };

    private enum Mode {
        TEXT,
        COLOR,
        OFFSET
    }

    private final LaqueredBoardData boardData;
    private Mode mode = Mode.TEXT;

    // Text mode widgets
    private EditBox leftTopBox;
    private EditBox leftBottomBox;
    private EditBox rightTopBox;
    private EditBox rightBottomBox;
    private EditBox trainNumberBox;
    private EditBox leftLevelBox;
    private EditBox rightLevelBox;
    private Button mirrorButton;

    // Color mode widgets
    private EditBox hexColorBox;
    private final List<Button> presetColorButtons = new ArrayList<>();

    // Offset mode widgets
    private Button resetOffsetButton;
    private int offsetPadX;
    private int offsetPadY;
    private int offsetPadSize = 76;
    private boolean draggingOffset;

    // Mode tabs
    private Button textTabButton;
    private Button colorTabButton;
    private Button offsetTabButton;

    // Preview geometry
    private int previewX;
    private int previewY;
    private int previewW;
    private int previewH;

    public LaqueredBoardScreen(LaqueredBoardMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.boardData = menu.getInitialBoardData();
        this.imageWidth = 340;
        this.imageHeight = 208;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.leftPos;
        int top = this.topPos;

        // Proportional live preview area (1.3 : 0.23)
        this.previewW = this.imageWidth - 24;
        this.previewH = Math.max(46, Math.round(this.previewW * BOARD_ASPECT_RATIO));
        this.previewX = left + 12;
        this.previewY = top + 20;

        int tabY = previewY + previewH + 8;
        textTabButton = addRenderableWidget(Button.builder(
                Component.translatable("screen.kuayue.laquered_board.tab_text"),
                b -> switchMode(Mode.TEXT)
        ).bounds(left + 12, tabY, 72, 18).build());

        colorTabButton = addRenderableWidget(Button.builder(
                Component.translatable("screen.kuayue.laquered_board.tab_color"),
                b -> switchMode(Mode.COLOR)
        ).bounds(left + 88, tabY, 72, 18).build());

        offsetTabButton = addRenderableWidget(Button.builder(
                Component.translatable("screen.kuayue.laquered_board.tab_offset"),
                b -> switchMode(Mode.OFFSET)
        ).bounds(left + 164, tabY, 72, 18).build());

        int contentY = tabY + 24;

        // --- Text Mode ---
        leftTopBox = addField(left + 12, contentY, 112, 18, boardData.getLeftTop(), "screen.kuayue.laquered_board.left_top", boardData::setLeftTop);
        leftBottomBox = addField(left + 12, contentY + 24, 112, 18, boardData.getLeftBottom(), "screen.kuayue.laquered_board.left_bottom", boardData::setLeftBottom);

        leftLevelBox = addField(left + 132, contentY, 26, 18, boardData.getLeftTrainLevel(), "screen.kuayue.laquered_board.left_level", boardData::setLeftTrainLevel);
        rightLevelBox = addField(left + 182, contentY, 26, 18, boardData.getRightTrainLevel(), "screen.kuayue.laquered_board.right_level", boardData::setRightTrainLevel);
        trainNumberBox = addField(left + 132, contentY + 24, 76, 18, boardData.getTrainNumber(), "screen.kuayue.laquered_board.train_number", boardData::setTrainNumber);

        rightTopBox = addField(left + 216, contentY, 112, 18, boardData.getRightTop(), "screen.kuayue.laquered_board.right_top", boardData::setRightTop);
        rightBottomBox = addField(left + 216, contentY + 24, 112, 18, boardData.getRightBottom(), "screen.kuayue.laquered_board.right_bottom", boardData::setRightBottom);

        mirrorButton = addRenderableWidget(Button.builder(
                Component.translatable("screen.kuayue.laquered_board.mirror"),
                b -> mirrorFields()
        ).bounds(left + 12, contentY + 48, 72, 18).build());

        // --- Color Mode ---
        presetColorButtons.clear();
        for (int i = 0; i < PRESET_COLORS.length; i++) {
            int preset = PRESET_COLORS[i];
            int bx = left + 12 + (i * 26);
            Button swatch = addRenderableWidget(Button.builder(Component.empty(), b -> applyColor(preset))
                    .bounds(bx, contentY, 22, 22)
                    .build());
            presetColorButtons.add(swatch);
        }
        hexColorBox = new EditBox(
                this.font,
                left + 12,
                contentY + 30,
                96,
                18,
                Component.translatable("screen.kuayue.laquered_board.hex_color")
        );
        hexColorBox.setMaxLength(7);
        hexColorBox.setValue(formatHex(boardData.getColor()));
        hexColorBox.setResponder(this::onHexInputChanged);
        addRenderableWidget(hexColorBox);

        // --- Offset Mode ---
        this.offsetPadX = left + 12;
        this.offsetPadY = contentY;
        this.offsetPadSize = 68;
        resetOffsetButton = addRenderableWidget(Button.builder(
                Component.translatable("screen.kuayue.laquered_board.offset_reset"),
                b -> {
                    boardData.setOffsetX(0.0f);
                    boardData.setOffsetY(0.0f);
                }
        ).bounds(offsetPadX + offsetPadSize + 14, offsetPadY + 46, 84, 18).build());

        // --- Bottom Action Bar ---
        int footerY = top + this.imageHeight - 26;
        addRenderableWidget(Button.builder(
                Component.translatable("screen.kuayue.laquered_board.confirm"),
                b -> saveAndClose()
        ).bounds(left + this.imageWidth - 136, footerY, 60, 20).build());

        addRenderableWidget(Button.builder(
                Component.translatable("screen.kuayue.laquered_board.cancel"),
                b -> onClose()
        ).bounds(left + this.imageWidth - 72, footerY, 60, 20).build());

        updateModeVisibility();
    }

    private EditBox addField(
            int x,
            int y,
            int width,
            int height,
            String initialValue,
            String hintKey,
            java.util.function.Consumer<String> onChange
    ) {
        EditBox box = new EditBox(this.font, x, y, width, height, Component.translatable(hintKey));
        box.setMaxLength(LaqueredBoardData.MAX_STRING_LENGTH);
        box.setValue(initialValue == null ? "" : initialValue);
        box.setResponder(onChange);
        addRenderableWidget(box);
        return box;
    }

    private void switchMode(Mode target) {
        this.mode = target;
        this.draggingOffset = false;
        updateModeVisibility();
    }

    private void updateModeVisibility() {
        boolean textMode = mode == Mode.TEXT;
        boolean colorMode = mode == Mode.COLOR;
        boolean offsetMode = mode == Mode.OFFSET;

        textTabButton.active = !textMode;
        colorTabButton.active = !colorMode;
        offsetTabButton.active = !offsetMode;

        leftTopBox.visible = textMode;
        leftBottomBox.visible = textMode;
        rightTopBox.visible = textMode;
        rightBottomBox.visible = textMode;
        trainNumberBox.visible = textMode;
        leftLevelBox.visible = textMode;
        rightLevelBox.visible = textMode;
        mirrorButton.visible = textMode;

        hexColorBox.visible = colorMode;
        for (Button btn : presetColorButtons) {
            btn.visible = colorMode;
        }

        resetOffsetButton.visible = offsetMode;
    }

    private void mirrorFields() {
        boardData.mirrorEndpoints();
        leftTopBox.setValue(boardData.getLeftTop());
        leftBottomBox.setValue(boardData.getLeftBottom());
        rightTopBox.setValue(boardData.getRightTop());
        rightBottomBox.setValue(boardData.getRightBottom());
    }

    private void applyColor(int rgb) {
        boardData.setColor(rgb);
        String hex = formatHex(rgb);
        if (!hex.equalsIgnoreCase(hexColorBox.getValue())) {
            hexColorBox.setValue(hex);
        }
    }

    private void onHexInputChanged(String raw) {
        if (raw == null) {
            return;
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("#")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.length() == 6) {
            try {
                int parsed = Integer.parseInt(cleaned, 16) & 0xFFFFFF;
                boardData.setColor(parsed);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private static String formatHex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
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

        // Main panel frame
        guiGraphics.fill(left, top, left + imageWidth, top + imageHeight, 0xEE22252A);
        guiGraphics.renderOutline(left, top, imageWidth, imageHeight, 0xFF5A6270);

        // Live proportional laquered board preview
        renderBoardPreview(guiGraphics);

        // Color swatches overlay
        if (mode == Mode.COLOR) {
            for (int i = 0; i < presetColorButtons.size(); i++) {
                Button btn = presetColorButtons.get(i);
                int swatchColor = 0xFF000000 | (PRESET_COLORS[i] & 0xFFFFFF);
                guiGraphics.fill(btn.getX() + 2, btn.getY() + 2, btn.getX() + btn.getWidth() - 2, btn.getY() + btn.getHeight() - 2, swatchColor);
                if ((boardData.getColor() & 0xFFFFFF) == (PRESET_COLORS[i] & 0xFFFFFF)) {
                    guiGraphics.renderOutline(btn.getX() - 1, btn.getY() - 1, btn.getWidth() + 2, btn.getHeight() + 2, 0xFFFFFFFF);
                }
            }
            int currentColor = 0xFF000000 | (boardData.getColor() & 0xFFFFFF);
            int previewBoxX = hexColorBox.getX() + hexColorBox.getWidth() + 8;
            guiGraphics.fill(previewBoxX, hexColorBox.getY(), previewBoxX + 36, hexColorBox.getY() + 18, currentColor);
            guiGraphics.renderOutline(previewBoxX, hexColorBox.getY(), 36, 18, 0xFFFFFFFF);
        }

        // 2D offset pad
        if (mode == Mode.OFFSET) {
            guiGraphics.fill(offsetPadX, offsetPadY, offsetPadX + offsetPadSize, offsetPadY + offsetPadSize, 0xFF14161A);
            guiGraphics.renderOutline(offsetPadX, offsetPadY, offsetPadSize, offsetPadSize, 0xFF7B8596);
            int cx = offsetPadX + offsetPadSize / 2;
            int cy = offsetPadY + offsetPadSize / 2;
            guiGraphics.hLine(offsetPadX + 1, offsetPadX + offsetPadSize - 2, cy, 0x66FFFFFF);
            guiGraphics.vLine(cx, offsetPadY + 1, offsetPadY + offsetPadSize - 2, 0x66FFFFFF);

            float normX = (Mth.clamp(boardData.getOffsetX(), OFFSET_MIN, OFFSET_MAX) - OFFSET_MIN) / (OFFSET_MAX - OFFSET_MIN);
            float normY = (Mth.clamp(boardData.getOffsetY(), OFFSET_MIN, OFFSET_MAX) - OFFSET_MIN) / (OFFSET_MAX - OFFSET_MIN);
            int dotX = offsetPadX + Math.round(normX * (offsetPadSize - 4)) + 2;
            int dotY = offsetPadY + Math.round((1.0f - normY) * (offsetPadSize - 4)) + 2;
            guiGraphics.fill(dotX - 2, dotY - 2, dotX + 3, dotY + 3, 0xFFFFCC33);

            int infoX = offsetPadX + offsetPadSize + 14;
            guiGraphics.drawString(
                    this.font,
                    Component.translatable("screen.kuayue.laquered_board.offset_hint"),
                    infoX,
                    offsetPadY + 2,
                    0xFFD0D6E0,
                    false
            );
            guiGraphics.drawString(
                    this.font,
                    String.format(Locale.ROOT, "X: %+.2f   Y: %+.2f", boardData.getOffsetX(), boardData.getOffsetY()),
                    infoX,
                    offsetPadY + 20,
                    0xFFFFFFFF,
                    false
            );
        }
    }

    private void renderBoardPreview(GuiGraphics guiGraphics) {
        // White board background
        guiGraphics.fill(previewX, previewY, previewX + previewW, previewY + previewH, 0xFFF7F7F7);
        guiGraphics.renderOutline(previewX, previewY, previewW, previewH, 0xFF333333);

        // Left & right colored stripes (0.5 / 1.3 width, 0.07 / 0.23 height)
        int stripeW = Math.round(previewW * (0.5f / 1.3f));
        int stripeH = Math.round(previewH * (0.07f / 0.23f));
        int stripeY = previewY + Math.round(previewH * (0.152f / 0.23f));
        int stripeColor = (Math.clamp(Math.round(boardData.getAlpha() * 255.0f), 0, 255) << 24)
                | (boardData.getColor() & 0xFFFFFF);

        guiGraphics.fill(previewX, stripeY, previewX + stripeW, Math.min(previewY + previewH, stripeY + stripeH), stripeColor);
        guiGraphics.fill(previewX + previewW - stripeW, stripeY, previewX + previewW, Math.min(previewY + previewH, stripeY + stripeH), stripeColor);

        // Center railway logo (0.168 / 1.3)
        int logoSize = Math.max(12, Math.round(previewW * (0.168f / 1.3f)));
        int logoX = previewX + (previewW - logoSize) / 2;
        int logoY = previewY + Math.round(previewH * (0.0075f / 0.23f));
        RenderSystem.enableBlend();
        guiGraphics.blit(LOGO_TEXTURE, logoX, logoY, 0, 0, logoSize, logoSize, logoSize, logoSize);
        RenderSystem.disableBlend();

        // Live preview text (7 fields)
        int topTextY = previewY + Math.max(4, (stripeY - previewY - font.lineHeight) / 2);
        int bottomTextY = stripeY + Math.max(1, (stripeH - font.lineHeight) / 2);

        drawFittedCentered(guiGraphics, boardData.getLeftTop(), previewX + 4, topTextY, stripeW - 8, 0xFF0C0C0C);
        drawFittedCentered(guiGraphics, boardData.getLeftBottom(), previewX + 4, bottomTextY, stripeW - 8, 0xFFFFFFFF);
        drawFittedCentered(guiGraphics, boardData.getRightTop(), previewX + previewW - stripeW + 4, topTextY, stripeW - 8, 0xFF0C0C0C);
        drawFittedCentered(guiGraphics, boardData.getRightBottom(), previewX + previewW - stripeW + 4, bottomTextY, stripeW - 8, 0xFFFFFFFF);

        int centerBandW = previewW - stripeW * 2;
        drawFittedCentered(guiGraphics, boardData.getTrainNumber(), previewX + stripeW + 2, bottomTextY, Math.max(16, centerBandW - 4), 0xFF0C0C0C);

        String leftLvl = boardData.getLeftTrainLevel();
        String rightLvl = boardData.getRightTrainLevel();
        int leftSlotX = previewX + stripeW + 2;
        int leftSlotW = Math.max(8, logoX - leftSlotX - 2);
        int rightSlotX = logoX + logoSize + 2;
        int rightSlotW = Math.max(8, (previewX + previewW - stripeW - 2) - rightSlotX);
        drawFittedCentered(guiGraphics, leftLvl, leftSlotX, logoY + 2, leftSlotW, 0xFF0C0C0C);
        drawFittedCentered(guiGraphics, rightLvl, rightSlotX, logoY + 2, rightSlotW, 0xFF0C0C0C);
    }

    private void drawFittedCentered(GuiGraphics guiGraphics, String text, int x, int y, int maxWidth, int color) {
        if (text == null || text.isEmpty() || maxWidth <= 4) {
            return;
        }
        int textWidth = font.width(text);
        if (textWidth <= maxWidth) {
            guiGraphics.drawString(font, text, x + (maxWidth - textWidth) / 2, y, color, false);
            return;
        }
        float scale = (float) maxWidth / (float) textWidth;
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(x, y + (font.lineHeight * (1.0f - scale)) / 2.0f, 0.0f);
        guiGraphics.pose().scale(scale, scale, 1.0f);
        guiGraphics.drawString(font, text, 0, 0, color, false);
        guiGraphics.pose().popPose();
    }

    private static String firstChar(String value) {
        if (value == null || value.isEmpty()) return "";
        return value.length() >= 2 ? value.substring(0, 1) : value;
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawCenteredString(this.font, this.title, this.imageWidth / 2, 6, 0xFFF0F4F8);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mode == Mode.OFFSET && button == 0 && isInsideOffsetPad(mouseX, mouseY)) {
            draggingOffset = true;
            updateOffsetFromMouse(mouseX, mouseY);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (mode == Mode.OFFSET && draggingOffset && button == 0) {
            updateOffsetFromMouse(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingOffset) {
            draggingOffset = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private boolean isInsideOffsetPad(double mouseX, double mouseY) {
        return mouseX >= offsetPadX && mouseX <= offsetPadX + offsetPadSize
                && mouseY >= offsetPadY && mouseY <= offsetPadY + offsetPadSize;
    }

    private void updateOffsetFromMouse(double mouseX, double mouseY) {
        float normX = Mth.clamp((float) (mouseX - offsetPadX) / (float) offsetPadSize, 0.0f, 1.0f);
        float normY = Mth.clamp((float) (mouseY - offsetPadY) / (float) offsetPadSize, 0.0f, 1.0f);
        boardData.setOffsetX(Mth.lerp(normX, OFFSET_MIN, OFFSET_MAX));
        boardData.setOffsetY(Mth.lerp(1.0f - normY, OFFSET_MIN, OFFSET_MAX));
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
