package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.signage.menu.LaqueredBoardMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import cn.kycraft.kuayue.ui.screen.FloatingResizableScreen;
import cn.kycraft.kuayue.ui.theme.KuaYueBlueprintPalette;
import cn.kycraft.kuayue.ui.widget.BlueprintButton;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Resizable, non-fullscreen floating editor for laquered boards (水牌).
 */
public class LaqueredBoardScreen extends FloatingResizableScreen<LaqueredBoardMenu> {

    private static final ResourceLocation LOGO_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "textures/laquered_board/laquered_board_logo.png");

    private static final float BOARD_ASPECT_RATIO = 0.23f / 1.3f;
    private static final float OFFSET_MIN = -0.5f;
    private static final float OFFSET_MAX = 0.5f;

    private record ColorPreset(int rgb, String label) {
    }

    private static final ColorPreset[] PRESET_COLORS = {
            new ColorPreset(0xE82E18, "红"), // 25G Red
            new ColorPreset(0x0056CC, "蓝"), // 25K Blue
            new ColorPreset(0x072576, "靛"), // 25T Deep Blue
            new ColorPreset(0x60A0B0, "青"), // 25Z Cyan-Blue
            new ColorPreset(0x2B4CA1, "湛"), // CM1 Blue
            new ColorPreset(0xFFFF00, "黄"), // 25B Yellow
            new ColorPreset(0xFFFFFF, "白"), // Freight White
            new ColorPreset(0x0C0C0C, "黑")  // Classic Black
    };

    private record BoardPreset(
            String label,
            String leftTop,
            String leftBottom,
            String rightTop,
            String rightBottom,
            String trainNumber,
            String leftLevel,
            String rightLevel,
            int color
    ) {
    }

    private static final BoardPreset[] BOARD_PRESETS = {
            new BoardPreset("普快", "上海", "SHANGHAI", "北京", "BEIJING", "1462/1", "普", "快", 0xE82E18),
            new BoardPreset("普速", "北京", "BEIJING", "沈阳", "SHENYANG", "4417/8", "普", "速", 0xE82E18),
            new BoardPreset("快速", "北京", "BEIJING", "丹东", "DANDONG", "K27/28", "快", "速", 0x0056CC),
            new BoardPreset("特快", "北京西", "BEIJINGXI", "成都西", "CHENGDUXI", "T7/8", "特", "快", 0x0056CC),
            new BoardPreset("直达", "北京", "BEIJING", "上海", "SHANGHAI", "Z22/1", "直", "达", 0x072576),
            new BoardPreset("旅游", "北京", "BEIJING", "延庆", "YANQING", "Y511/2", "旅", "游", 0x60A0B0)
    };

    private enum Mode {
        TEXT,
        COLOR,
        OFFSET
    }

    private final LaqueredBoardData boardData;
    private Mode mode = Mode.TEXT;

    private EditBox leftTopBox;
    private EditBox leftBottomBox;
    private EditBox rightTopBox;
    private EditBox rightBottomBox;
    private EditBox trainNumberBox;
    private EditBox leftLevelBox;
    private EditBox rightLevelBox;
    private Button mirrorButton;
    private final List<Button> boardPresetButtons = new ArrayList<>();

    private EditBox hexColorBox;
    private final List<Button> presetColorButtons = new ArrayList<>();

    private Button resetOffsetButton;
    private int offsetPadX;
    private int offsetPadY;
    private int offsetPadSize = 68;
    private boolean draggingOffset;

    private Button textTabButton;
    private Button colorTabButton;
    private Button offsetTabButton;
    private Button confirmButton;
    private Button cancelButton;

    private int previewX;
    private int previewY;
    private int previewW;
    private int previewH;

    public LaqueredBoardScreen(LaqueredBoardMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, 340, 212, 260, 184);
        this.boardData = menu.getInitialBoardData();
    }

    @Override
    protected void initWidgets() {
        textTabButton = addRenderableWidget(BlueprintButton.tab(
                Component.translatable("screen.kuayue.laquered_board.tab_text"),
                b -> switchMode(Mode.TEXT)
        ));

        colorTabButton = addRenderableWidget(BlueprintButton.tab(
                Component.translatable("screen.kuayue.laquered_board.tab_color"),
                b -> switchMode(Mode.COLOR)
        ));

        offsetTabButton = addRenderableWidget(BlueprintButton.tab(
                Component.translatable("screen.kuayue.laquered_board.tab_offset"),
                b -> switchMode(Mode.OFFSET)
        ));

        leftTopBox = createField(boardData.getLeftTop(), "screen.kuayue.laquered_board.left_top", boardData::setLeftTop);
        leftBottomBox = createField(boardData.getLeftBottom(), "screen.kuayue.laquered_board.left_bottom", boardData::setLeftBottom);
        leftLevelBox = createField(boardData.getLeftTrainLevel(), "screen.kuayue.laquered_board.left_level", boardData::setLeftTrainLevel);
        rightLevelBox = createField(boardData.getRightTrainLevel(), "screen.kuayue.laquered_board.right_level", boardData::setRightTrainLevel);
        trainNumberBox = createField(boardData.getTrainNumber(), "screen.kuayue.laquered_board.train_number", boardData::setTrainNumber);
        rightTopBox = createField(boardData.getRightTop(), "screen.kuayue.laquered_board.right_top", boardData::setRightTop);
        rightBottomBox = createField(boardData.getRightBottom(), "screen.kuayue.laquered_board.right_bottom", boardData::setRightBottom);

        mirrorButton = addRenderableWidget(BlueprintButton.standard(
                Component.translatable("screen.kuayue.laquered_board.mirror"),
                b -> mirrorFields()
        ));

        boardPresetButtons.clear();
        for (BoardPreset preset : BOARD_PRESETS) {
            Button btn = addRenderableWidget(BlueprintButton.standard(
                    Component.literal(preset.label()),
                    b -> applyBoardPreset(preset)
            ));
            boardPresetButtons.add(btn);
        }

        presetColorButtons.clear();
        for (ColorPreset preset : PRESET_COLORS) {
            Component text = Component.literal(preset.label())
                    .withStyle(Style.EMPTY.withColor(preset.rgb()));
            Button swatch = addRenderableWidget(BlueprintButton.standard(
                    text,
                    b -> applyColor(preset.rgb())
            ));
            presetColorButtons.add(swatch);
        }

        hexColorBox = new EditBox(this.font, 0, 0, 96, 18, Component.translatable("screen.kuayue.laquered_board.hex_color"));
        hexColorBox.setMaxLength(7);
        hexColorBox.setValue(formatHex(boardData.getColor()));
        hexColorBox.setResponder(this::onHexInputChanged);
        addRenderableWidget(hexColorBox);

        resetOffsetButton = addRenderableWidget(BlueprintButton.standard(
                Component.translatable("screen.kuayue.laquered_board.offset_reset"),
                b -> {
                    boardData.setOffsetX(0.0f);
                    boardData.setOffsetY(0.0f);
                }
        ));
        resetOffsetButton.setWidth(84);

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

        updateModeVisibility();
    }

    @Override
    protected void layoutWidgets() {
        int left = this.leftPos;
        int top = this.topPos;
        int pad = 12;
        int innerW = this.imageWidth - pad * 2;
        int footerH = 30;
        int tabH = 22;

        // Live preview scales smoothly with window width while respecting vertical room
        int maxPreviewH = Math.max(38, this.imageHeight - TITLE_BAR_HEIGHT - footerH - tabH - 86);
        this.previewW = innerW;
        this.previewH = Mth.clamp(Math.round(this.previewW * BOARD_ASPECT_RATIO), 38, maxPreviewH);
        this.previewX = left + pad;
        this.previewY = top + TITLE_BAR_HEIGHT + 6;

        int tabY = previewY + previewH + 6;
        int tabW = Math.min(76, (innerW - 8) / 3);
        textTabButton.setPosition(left + pad, tabY);
        textTabButton.setWidth(tabW);
        colorTabButton.setPosition(left + pad + tabW + 4, tabY);
        colorTabButton.setWidth(tabW);
        offsetTabButton.setPosition(left + pad + (tabW + 4) * 2, tabY);
        offsetTabButton.setWidth(tabW);

        int contentY = tabY + 22;
        int contentBottom = top + this.imageHeight - footerH - 4;
        int contentH = Math.max(48, contentBottom - contentY);

        // Text mode responsive 3-column layout
        int gap = 6;
        int centerW = Mth.clamp(innerW / 4, 62, 104);
        int sideW = Math.max(60, (innerW - centerW - gap * 2) / 2);
        int leftColX = left + pad;
        int centerColX = leftColX + sideW + gap;
        int rightColX = centerColX + centerW + gap;

        int row2Y = contentY + 22;
        setBoxBounds(leftTopBox, leftColX, contentY, sideW, 18);
        setBoxBounds(leftBottomBox, leftColX, row2Y, sideW, 18);

        int halfCenter = Math.max(24, (centerW - 4) / 2);
        setBoxBounds(leftLevelBox, centerColX, contentY, halfCenter, 18);
        setBoxBounds(rightLevelBox, centerColX + centerW - halfCenter, contentY, halfCenter, 18);
        setBoxBounds(trainNumberBox, centerColX, row2Y, centerW, 18);

        setBoxBounds(rightTopBox, rightColX, contentY, sideW, 18);
        setBoxBounds(rightBottomBox, rightColX, row2Y, sideW, 18);

        int row3Y = Math.min(row2Y + 22, contentBottom - 18);
        int mirrorW = Math.min(48, Math.max(36, innerW / 7));
        mirrorButton.setPosition(leftColX, row3Y);
        mirrorButton.setWidth(mirrorW);

        int presetAreaX = leftColX + mirrorW + 4;
        int presetAreaW = Math.max(120, innerW - mirrorW - 4);
        int presetStep = Math.max(22, presetAreaW / BOARD_PRESETS.length);
        int presetBtnW = Math.max(20, presetStep - 2);
        for (int i = 0; i < boardPresetButtons.size(); i++) {
            Button btn = boardPresetButtons.get(i);
            btn.setPosition(presetAreaX + i * presetStep, row3Y);
            btn.setWidth(presetBtnW);
        }

        // Color mode responsive swatches
        int swatchStep = Math.min(26, Math.max(20, innerW / PRESET_COLORS.length));
        int swatchSize = Math.min(22, swatchStep - 2);
        for (int i = 0; i < presetColorButtons.size(); i++) {
            Button btn = presetColorButtons.get(i);
            btn.setPosition(left + pad + i * swatchStep, contentY);
            btn.setWidth(swatchSize);
            btn.setHeight(swatchSize);
        }
        setBoxBounds(hexColorBox, left + pad, contentY + swatchSize + 8, Math.min(110, innerW - 48), 18);

        // Offset mode responsive pad
        this.offsetPadX = left + pad;
        this.offsetPadY = contentY;
        this.offsetPadSize = Mth.clamp(contentH - 4, 48, Math.min(110, innerW - 110));
        resetOffsetButton.setPosition(offsetPadX + offsetPadSize + 12, offsetPadY + Math.max(30, offsetPadSize - 20));

        // Footer buttons anchored to bottom-right
        int footerY = top + this.imageHeight - 26;
        confirmButton.setPosition(left + this.imageWidth - 134, footerY);
        cancelButton.setPosition(left + this.imageWidth - 70, footerY);
    }

    private static void setBoxBounds(EditBox box, int x, int y, int width, int height) {
        box.setPosition(x, y);
        box.setWidth(width);
        box.setHeight(height);
    }

    private EditBox createField(String initialValue, String hintKey, java.util.function.Consumer<String> onChange) {
        EditBox box = new EditBox(this.font, 0, 0, 80, 18, Component.translatable(hintKey));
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
        for (Button btn : boardPresetButtons) {
            btn.visible = textMode;
        }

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

    private void applyBoardPreset(BoardPreset preset) {
        boardData.setLeftTop(preset.leftTop());
        boardData.setLeftBottom(preset.leftBottom());
        boardData.setRightTop(preset.rightTop());
        boardData.setRightBottom(preset.rightBottom());
        boardData.setTrainNumber(preset.trainNumber());
        boardData.setLeftTrainLevel(preset.leftLevel());
        boardData.setRightTrainLevel(preset.rightLevel());
        applyColor(preset.color());

        leftTopBox.setValue(preset.leftTop());
        leftBottomBox.setValue(preset.leftBottom());
        rightTopBox.setValue(preset.rightTop());
        rightBottomBox.setValue(preset.rightBottom());
        trainNumberBox.setValue(preset.trainNumber());
        leftLevelBox.setValue(preset.leftLevel());
        rightLevelBox.setValue(preset.rightLevel());
    }

    private void applyColor(int rgb) {
        boardData.setColor(rgb);
        String hex = formatHex(rgb);
        if (!hex.equalsIgnoreCase(hexColorBox.getValue())) {
            hexColorBox.setValue(hex);
        }
    }

    private void onHexInputChanged(String raw) {
        if (raw == null) return;
        String cleaned = raw.trim();
        if (cleaned.startsWith("#")) cleaned = cleaned.substring(1);
        if (cleaned.length() == 6) {
            try {
                boardData.setColor(Integer.parseInt(cleaned, 16) & 0xFFFFFF);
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
        PacketDistributor.sendToServer(new LaqueredBoardUpdatePayload(
                menu.getBlockPos(),
                SignageTypes.LAQUERED_BOARD,
                menu.getExpectedRevision(),
                boardData.toTag()
        ));
        onClose();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        renderWindowFrame(guiGraphics, mouseX, mouseY);
        renderBoardPreview(guiGraphics);

        if (mode == Mode.COLOR) {
            for (int i = 0; i < presetColorButtons.size(); i++) {
                Button btn = presetColorButtons.get(i);
                int rgb = PRESET_COLORS[i].rgb() & 0xFFFFFF;
                int swatchColor = 0xFF000000 | rgb;
                guiGraphics.fill(btn.getX() + 1, btn.getY() + btn.getHeight() - 3, btn.getX() + btn.getWidth() - 1, btn.getY() + btn.getHeight() - 1, swatchColor);
                if ((boardData.getColor() & 0xFFFFFF) == rgb) {
                    guiGraphics.renderOutline(btn.getX() - 1, btn.getY() - 1, btn.getWidth() + 2, btn.getHeight() + 2, 0xFFFFFFFF);
                }
            }
            int currentColor = 0xFF000000 | (boardData.getColor() & 0xFFFFFF);
            int previewBoxX = hexColorBox.getX() + hexColorBox.getWidth() + 8;
            guiGraphics.fill(previewBoxX, hexColorBox.getY(), previewBoxX + 36, hexColorBox.getY() + 18, currentColor);
            guiGraphics.renderOutline(previewBoxX, hexColorBox.getY(), 36, 18, 0xFFFFFFFF);
        }

        if (mode == Mode.OFFSET) {
            guiGraphics.fill(offsetPadX, offsetPadY, offsetPadX + offsetPadSize, offsetPadY + offsetPadSize, KuaYueBlueprintPalette.BG_SLOT);
            guiGraphics.renderOutline(offsetPadX, offsetPadY, offsetPadSize, offsetPadSize, KuaYueBlueprintPalette.BORDER_BRIGHT);
            int cx = offsetPadX + offsetPadSize / 2;
            int cy = offsetPadY + offsetPadSize / 2;
            guiGraphics.hLine(offsetPadX + 1, offsetPadX + offsetPadSize - 2, cy, 0x668CD3FF);
            guiGraphics.vLine(cx, offsetPadY + 1, offsetPadY + offsetPadSize - 2, 0x668CD3FF);

            float normX = (Mth.clamp(boardData.getOffsetX(), OFFSET_MIN, OFFSET_MAX) - OFFSET_MIN) / (OFFSET_MAX - OFFSET_MIN);
            float normY = (Mth.clamp(boardData.getOffsetY(), OFFSET_MIN, OFFSET_MAX) - OFFSET_MIN) / (OFFSET_MAX - OFFSET_MIN);
            int dotX = offsetPadX + Math.round(normX * (offsetPadSize - 4)) + 2;
            int dotY = offsetPadY + Math.round((1.0f - normY) * (offsetPadSize - 4)) + 2;
            guiGraphics.fill(dotX - 2, dotY - 2, dotX + 3, dotY + 3, KuaYueBlueprintPalette.TEXT_GREEN);

            int infoX = offsetPadX + offsetPadSize + 12;
            guiGraphics.drawString(this.font, Component.translatable("screen.kuayue.laquered_board.offset_hint"), infoX, offsetPadY + 2, KuaYueBlueprintPalette.TEXT_SECONDARY, false);
            guiGraphics.drawString(this.font, String.format(Locale.ROOT, "X: %+.2f  Y: %+.2f", boardData.getOffsetX(), boardData.getOffsetY()), infoX, offsetPadY + 16, KuaYueBlueprintPalette.TEXT_PRIMARY, false);
        }
    }

    private void renderBoardPreview(GuiGraphics guiGraphics) {
        guiGraphics.fill(previewX, previewY, previewX + previewW, previewY + previewH, 0xFFF7F7F7);
        guiGraphics.renderOutline(previewX, previewY, previewW, previewH, 0xFF333333);

        int stripeW = Math.round(previewW * (0.5f / 1.3f));
        int stripeH = Math.round(previewH * (0.07f / 0.23f));
        int stripeY = previewY + Math.round(previewH * (0.152f / 0.23f));
        int stripeColor = (Math.clamp(Math.round(boardData.getAlpha() * 255.0f), 0, 255) << 24)
                | (boardData.getColor() & 0xFFFFFF);

        guiGraphics.fill(previewX, stripeY, previewX + stripeW, Math.min(previewY + previewH, stripeY + stripeH), stripeColor);
        guiGraphics.fill(previewX + previewW - stripeW, stripeY, previewX + previewW, Math.min(previewY + previewH, stripeY + stripeH), stripeColor);

        int logoSize = Math.max(12, Math.min(previewH - stripeH - 2, Math.round(previewW * (0.168f / 1.3f))));
        int logoX = previewX + (previewW - logoSize) / 2;
        int logoY = previewY + Math.round(previewH * (0.0075f / 0.23f));
        RenderSystem.enableBlend();
        guiGraphics.blit(LOGO_TEXTURE, logoX, logoY, 0, 0, logoSize, logoSize, logoSize, logoSize);
        RenderSystem.disableBlend();

        int topBandH = Math.max(10, stripeY - previewY);

        drawScaledCentered(guiGraphics, boardData.getLeftTop(), previewX + 4, previewY, stripeW - 8, topBandH, 0.72f, 0xFF0C0C0C);
        drawScaledCentered(guiGraphics, boardData.getLeftBottom(), previewX + 4, stripeY, stripeW - 8, stripeH, 0.68f, 0xFFFFFFFF);
        drawScaledCentered(guiGraphics, boardData.getRightTop(), previewX + previewW - stripeW + 4, previewY, stripeW - 8, topBandH, 0.72f, 0xFF0C0C0C);
        drawScaledCentered(guiGraphics, boardData.getRightBottom(), previewX + previewW - stripeW + 4, stripeY, stripeW - 8, stripeH, 0.68f, 0xFFFFFFFF);

        int centerBandW = previewW - stripeW * 2;
        drawScaledCentered(guiGraphics, boardData.getTrainNumber(), previewX + stripeW + 2, stripeY, Math.max(16, centerBandW - 4), stripeH, 0.68f, 0xFF0C0C0C);

        int leftSlotX = previewX + stripeW + 2;
        int leftSlotW = Math.max(8, logoX - leftSlotX - 2);
        int rightSlotX = logoX + logoSize + 2;
        int rightSlotW = Math.max(8, (previewX + previewW - stripeW - 2) - rightSlotX);
        int levelBoxY = previewY + 2;
        int levelBoxH = Math.max(8, Math.round(logoSize * 0.55f));
        drawScaledCentered(guiGraphics, boardData.getLeftTrainLevel(), leftSlotX, levelBoxY, leftSlotW, levelBoxH, 0.85f, true, 0xFF0C0C0C);
        drawScaledCentered(guiGraphics, boardData.getRightTrainLevel(), rightSlotX, levelBoxY, rightSlotW, levelBoxH, 0.85f, true, 0xFF0C0C0C);
    }

    private void drawScaledCentered(
            GuiGraphics guiGraphics,
            String text,
            int boxX,
            int boxY,
            int boxW,
            int boxH,
            float heightFillRatio,
            int color
    ) {
        drawScaledCentered(guiGraphics, text, boxX, boxY, boxW, boxH, heightFillRatio, false, color);
    }

    private void drawScaledCentered(
            GuiGraphics guiGraphics,
            String text,
            int boxX,
            int boxY,
            int boxW,
            int boxH,
            float heightFillRatio,
            boolean uniformScale,
            int color
    ) {
        if (text == null || text.isEmpty() || boxW <= 4 || boxH <= 4) return;
        int textWidth = font.width(text);
        int textHeight = Math.max(1, font.lineHeight);
        if (textWidth <= 0) return;

        float scaleY = Math.max(0.45f, (boxH * heightFillRatio) / (float) textHeight);
        float scaleX = Math.min(scaleY, (float) boxW / (float) textWidth);
        if (uniformScale) {
            scaleY = scaleX;
        }

        float drawW = textWidth * scaleX;
        float drawH = textHeight * scaleY;
        float drawX = boxX + (boxW - drawW) / 2.0f;
        float drawY = boxY + (boxH - drawH) / 2.0f;

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(drawX, drawY, 0.0f);
        guiGraphics.pose().scale(scaleX, scaleY, 1.0f);
        guiGraphics.drawString(font, text, 0, 0, color, false);
        guiGraphics.pose().popPose();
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
