package cn.kycraft.kuayue.signage.client;

import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import cn.kycraft.kuayue.signage.menu.CarriageTypeSignMenu;
import cn.kycraft.kuayue.signage.network.LaqueredBoardUpdatePayload;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import cn.kycraft.kuayue.ui.screen.FloatingResizableScreen;
import cn.kycraft.kuayue.ui.widget.BlueprintButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Resizable, non-fullscreen floating editor for carriage type signage ({@code EditType.TYPE}),
 * featuring:
 * <ul>
 *   <li>Live WYSIWYG preview matching {@code CarriageTypeSignRenderer}</li>
 *   <li>Text editing with quick carriage-type presets (YZ/YW/RW/CA/XL/KD) and direction revert</li>
 *   <li>Color editor with preset carriage-series palette and HEX input</li>
 *   <li>Draggable 2D XY offset editor in {@code [-0.5, 0.5]} with reset</li>
 * </ul>
 */
public class CarriageTypeSignScreen extends FloatingResizableScreen<CarriageTypeSignMenu> {

    private static final float OFFSET_MIN = -0.5f;
    private static final float OFFSET_MAX = 0.5f;

    private record ColorPreset(int rgb, String label) {
    }

    private static final ColorPreset[] PRESET_COLORS = {
            new ColorPreset(0xFFFF00, "黄"), // 25B Yellow
            new ColorPreset(0xE82E18, "红"), // 25G Red
            new ColorPreset(0x0056CC, "蓝"), // 25K Blue
            new ColorPreset(0x072576, "靛"), // 25T Deep Blue
            new ColorPreset(0x60A0B0, "青"), // 25Z Cyan-Blue
            new ColorPreset(0x2B4CA1, "湛"), // CM1 Blue
            new ColorPreset(0xFFFFFF, "白"), // Freight White
            new ColorPreset(0x0C0C0C, "黑")  // Classic Black
    };

    private record TypePreset(String code, String zh, String pinyin) {
    }

    private static final TypePreset[] TYPE_PRESETS = {
            new TypePreset("YZ", "硬座车", "YINGZUOCHE"),
            new TypePreset("YW", "硬卧车", "YINGWOCHE"),
            new TypePreset("RW", "软卧车", "RUANWOCHE"),
            new TypePreset("CA", "餐车", "CANCHE"),
            new TypePreset("XL", "行李车", "XINGLICHE"),
            new TypePreset("KD", "空调发电车", "KONGTIAOFADIANCHE")
    };

    private enum Mode {
        TEXT,
        COLOR,
        OFFSET
    }

    private final CarriageTypeSignData data;
    private Mode mode = Mode.TEXT;

    // Mode tabs
    private Button textTabButton;
    private Button colorTabButton;
    private Button offsetTabButton;

    // Text mode widgets
    private final EditBox[] boxes = new EditBox[5];
    private Button revertButton;
    private final List<Button> presetTypeButtons = new ArrayList<>();

    // Color mode widgets
    private EditBox hexColorBox;
    private final List<Button> presetColorButtons = new ArrayList<>();

    // Offset mode widgets
    private Button resetOffsetButton;
    private int offsetPadX;
    private int offsetPadY;
    private int offsetPadSize = 68;
    private boolean draggingOffset;

    // Footer
    private Button confirmButton;
    private Button cancelButton;

    // Preview geometry
    private int previewX;
    private int previewY;
    private int previewW;
    private int previewH;

    public CarriageTypeSignScreen(CarriageTypeSignMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title, 340, 224, 256, 196);
        this.data = menu.getInitialData();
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

        // Text mode
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            EditBox box = new EditBox(this.font, 0, 0, 80, 18, Component.empty());
            box.setMaxLength(CarriageTypeSignData.MAX_STRING_LENGTH);
            box.setValue(data.getField(i));
            box.setResponder(v -> data.setField(idx, v));
            addRenderableWidget(box);
            boxes[i] = box;
        }

        revertButton = addRenderableWidget(BlueprintButton.standard(revertLabel(), b -> {
            data.setRevert(!data.isRevert());
            b.setMessage(revertLabel());
        }));

        presetTypeButtons.clear();
        for (TypePreset preset : TYPE_PRESETS) {
            Button btn = addRenderableWidget(BlueprintButton.standard(
                    Component.literal(preset.code()),
                    b -> applyTypePreset(preset)
            ));
            presetTypeButtons.add(btn);
        }

        // Color mode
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
        hexColorBox.setValue(formatHex(data.getColor()));
        hexColorBox.setResponder(this::onHexChanged);
        addRenderableWidget(hexColorBox);

        // Offset mode
        resetOffsetButton = addRenderableWidget(BlueprintButton.standard(
                Component.translatable("screen.kuayue.laquered_board.offset_reset"),
                b -> {
                    data.setOffsetX(0.0f);
                    data.setOffsetY(0.0f);
                }
        ));
        resetOffsetButton.setWidth(84);

        // Footer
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

        // Live preview area
        int maxPreviewH = Math.max(36, this.imageHeight - TITLE_BAR_HEIGHT - footerH - tabH - 86);
        this.previewW = innerW;
        this.previewH = Mth.clamp(Math.round(innerW * 0.19f), 36, maxPreviewH);
        this.previewX = left + pad;
        this.previewY = top + TITLE_BAR_HEIGHT + 6;

        // Mode tabs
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

        // Text mode layout
        int gap = 6;
        int leftColW = Math.max(70, (innerW - gap) * 4 / 9);
        int rightColW = Math.max(70, innerW - leftColW - gap);
        int rightColX = left + pad + leftColW + gap;
        int halfRight = Math.max(30, (rightColW - 4) / 2);

        int row2Y = contentY + 22;
        int row3Y = Math.min(row2Y + 22, contentBottom - 18);

        setBox(boxes[0], left + pad, contentY, leftColW);
        setBox(boxes[1], left + pad, row2Y, leftColW);
        setBox(boxes[2], rightColX, contentY, halfRight);
        setBox(boxes[3], rightColX + rightColW - halfRight, contentY, halfRight);
        setBox(boxes[4], rightColX, row2Y, rightColW);

        int revertW = Math.min(76, leftColW);
        revertButton.setPosition(left + pad, row3Y);
        revertButton.setWidth(revertW);

        int presetAreaX = left + pad + revertW + 6;
        int presetAreaW = Math.max(60, innerW - revertW - 6);
        int presetStep = Math.max(22, presetAreaW / TYPE_PRESETS.length);
        int presetBtnW = Math.max(20, presetStep - 2);
        for (int i = 0; i < presetTypeButtons.size(); i++) {
            Button btn = presetTypeButtons.get(i);
            btn.setPosition(presetAreaX + i * presetStep, row3Y);
            btn.setWidth(presetBtnW);
        }

        // Color mode layout
        int swatchStep = Math.min(26, Math.max(20, innerW / PRESET_COLORS.length));
        int swatchSize = Math.min(22, swatchStep - 2);
        for (int i = 0; i < presetColorButtons.size(); i++) {
            Button btn = presetColorButtons.get(i);
            btn.setPosition(left + pad + i * swatchStep, contentY);
            btn.setWidth(swatchSize);
            btn.setHeight(swatchSize);
        }
        setBox(hexColorBox, left + pad, contentY + swatchSize + 8, Math.min(110, innerW - 48));

        // Offset mode layout
        this.offsetPadX = left + pad;
        this.offsetPadY = contentY;
        this.offsetPadSize = Mth.clamp(contentH - 4, 48, Math.min(110, innerW - 110));
        resetOffsetButton.setPosition(offsetPadX + offsetPadSize + 12, offsetPadY + Math.max(30, offsetPadSize - 20));

        // Footer
        int footerY = top + this.imageHeight - 26;
        confirmButton.setPosition(left + this.imageWidth - 134, footerY);
        cancelButton.setPosition(left + this.imageWidth - 70, footerY);
    }

    private static void setBox(EditBox box, int x, int y, int width) {
        box.setPosition(x, y);
        box.setWidth(width);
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

        for (EditBox box : boxes) {
            box.visible = textMode;
        }
        revertButton.visible = textMode;
        for (Button btn : presetTypeButtons) {
            btn.visible = textMode;
        }

        hexColorBox.visible = colorMode;
        for (Button btn : presetColorButtons) {
            btn.visible = colorMode;
        }

        resetOffsetButton.visible = offsetMode;
    }

    private void applyTypePreset(TypePreset preset) {
        data.setField(0, preset.zh());
        data.setField(1, preset.pinyin());
        data.setField(2, preset.code());
        boxes[0].setValue(preset.zh());
        boxes[1].setValue(preset.pinyin());
        boxes[2].setValue(preset.code());
    }

    private void applyColor(int rgb) {
        data.setColor(rgb);
        String hex = formatHex(rgb);
        if (!hex.equalsIgnoreCase(hexColorBox.getValue())) {
            hexColorBox.setValue(hex);
        }
    }

    private static String formatHex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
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
        PacketDistributor.sendToServer(new LaqueredBoardUpdatePayload(
                menu.getBlockPos(),
                SignageTypes.CARRIAGE_TYPE,
                menu.getExpectedRevision(),
                data.toTag()
        ));
        onClose();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        renderWindowFrame(guiGraphics, mouseX, mouseY);
        renderLivePreview(guiGraphics);

        if (mode == Mode.COLOR) {
            for (int i = 0; i < presetColorButtons.size(); i++) {
                Button btn = presetColorButtons.get(i);
                int rgb = PRESET_COLORS[i].rgb() & 0xFFFFFF;
                int swatchColor = 0xFF000000 | rgb;
                guiGraphics.fill(btn.getX() + 1, btn.getY() + btn.getHeight() - 3, btn.getX() + btn.getWidth() - 1, btn.getY() + btn.getHeight() - 1, swatchColor);
                if ((data.getColor() & 0xFFFFFF) == rgb) {
                    guiGraphics.renderOutline(btn.getX() - 1, btn.getY() - 1, btn.getWidth() + 2, btn.getHeight() + 2, 0xFFFFFFFF);
                }
            }
            int currentColor = 0xFF000000 | (data.getColor() & 0xFFFFFF);
            int previewBoxX = hexColorBox.getX() + hexColorBox.getWidth() + 8;
            guiGraphics.fill(previewBoxX, hexColorBox.getY(), previewBoxX + 36, hexColorBox.getY() + 18, currentColor);
            guiGraphics.renderOutline(previewBoxX, hexColorBox.getY(), 36, 18, 0xFFFFFFFF);
        }

        if (mode == Mode.OFFSET) {
            guiGraphics.fill(offsetPadX, offsetPadY, offsetPadX + offsetPadSize, offsetPadY + offsetPadSize, 0xFF14161A);
            guiGraphics.renderOutline(offsetPadX, offsetPadY, offsetPadSize, offsetPadSize, 0xFF7B8596);
            int cx = offsetPadX + offsetPadSize / 2;
            int cy = offsetPadY + offsetPadSize / 2;
            guiGraphics.hLine(offsetPadX + 1, offsetPadX + offsetPadSize - 2, cy, 0x66FFFFFF);
            guiGraphics.vLine(cx, offsetPadY + 1, offsetPadY + offsetPadSize - 2, 0x66FFFFFF);

            float normX = (Mth.clamp(data.getOffsetX(), OFFSET_MIN, OFFSET_MAX) - OFFSET_MIN) / (OFFSET_MAX - OFFSET_MIN);
            float normY = (Mth.clamp(data.getOffsetY(), OFFSET_MIN, OFFSET_MAX) - OFFSET_MIN) / (OFFSET_MAX - OFFSET_MIN);
            int dotX = offsetPadX + Math.round(normX * (offsetPadSize - 4)) + 2;
            int dotY = offsetPadY + Math.round((1.0f - normY) * (offsetPadSize - 4)) + 2;
            guiGraphics.fill(dotX - 2, dotY - 2, dotX + 3, dotY + 3, 0xFFFFCC33);

            int infoX = offsetPadX + offsetPadSize + 12;
            guiGraphics.drawString(this.font, Component.translatable("screen.kuayue.laquered_board.offset_hint"), infoX, offsetPadY + 2, 0xFFD0D6E0, false);
            guiGraphics.drawString(this.font, String.format(Locale.ROOT, "X: %+.2f  Y: %+.2f", data.getOffsetX(), data.getOffsetY()), infoX, offsetPadY + 16, 0xFFFFFFFF, false);
        }
    }

    private void renderLivePreview(GuiGraphics guiGraphics) {
        guiGraphics.fill(previewX, previewY, previewX + previewW, previewY + previewH, 0xFF1A2A22);
        guiGraphics.renderOutline(previewX, previewY, previewW, previewH, 0xFF4F5D57);

        String zh = safe(data.getField(0));
        String py = safe(data.getField(1));
        String code = safe(data.getField(2));
        String model = safe(data.getField(3));
        String num = safe(data.getField(4));

        int argb = 0xFF000000 | (data.getColor() & 0xFFFFFF);
        int lineH = Math.max(1, font.lineHeight);

        float unitH = previewH * 0.78f;
        float sZh = (unitH * 0.56f) / lineH;
        float sPy = (unitH * 0.30f) / lineH;
        float sCode = (unitH * 0.94f) / lineH;
        float sModel = (unitH * 0.42f) / lineH;
        float sNum = (unitH * 0.94f) / lineH;

        float blockGap = unitH * 0.30f;
        float subGap = unitH * 0.12f;

        float wZh = font.width(zh) * sZh;
        float wPy = font.width(py) * sPy;
        float blockAW = Math.max(wZh, wPy);

        float wCode = font.width(code) * sCode;
        float wModel = font.width(model) * sModel;
        float wNum = font.width(num) * sNum;
        float blockBW = wCode
                + (wCode > 0 && wModel > 0 ? subGap : 0.0f) + wModel
                + ((wCode > 0 || wModel > 0) && wNum > 0 ? subGap * 1.4f : 0.0f) + wNum;

        float hasBothGap = (blockAW > 0 && blockBW > 0) ? blockGap : 0.0f;
        float totalW = blockAW + hasBothGap + blockBW;
        if (totalW <= 0.0f) return;

        float maxW = Math.max(16.0f, previewW - 14.0f);
        float fit = totalW > maxW ? (maxW / totalW) : 1.0f;

        float centerX = previewX + previewW / 2.0f;
        float centerY = previewY + previewH / 2.0f;

        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(centerX, centerY, 0.0f);
        guiGraphics.pose().scale(fit, fit, 1.0f);

        boolean revert = data.isRevert();
        float startX = -totalW / 2.0f;
        float blockAX = revert ? (startX + blockBW + hasBothGap) : startX;
        float blockBX = revert ? startX : (startX + blockAW + hasBothGap);

        float blockACenterX = blockAX + blockAW / 2.0f;
        drawPreviewCentered(guiGraphics, zh, argb, blockACenterX, -unitH * 0.20f, sZh);
        drawPreviewCentered(guiGraphics, py, argb, blockACenterX, unitH * 0.28f, sPy);

        float cursorX = blockBX;
        if (wCode > 0) {
            drawPreviewLeft(guiGraphics, code, argb, cursorX, 0.0f, sCode);
            cursorX += wCode + subGap;
        }
        if (wModel > 0) {
            drawPreviewLeft(guiGraphics, model, argb, cursorX, unitH * 0.25f, sModel);
            cursorX += wModel + subGap * 1.4f;
        }
        if (wNum > 0) {
            drawPreviewLeft(guiGraphics, num, argb, cursorX, 0.0f, sNum);
        }

        guiGraphics.pose().popPose();
    }

    private void drawPreviewCentered(GuiGraphics guiGraphics, String text, int argb, float cx, float cy, float scale) {
        if (text.isEmpty()) return;
        int w = font.width(text);
        int h = Math.max(1, font.lineHeight);
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(cx - (w * scale) / 2.0f, cy - (h * scale) / 2.0f, 0.0f);
        guiGraphics.pose().scale(scale, scale, 1.0f);
        guiGraphics.drawString(font, text, 0, 0, argb, false);
        guiGraphics.pose().popPose();
    }

    private void drawPreviewLeft(GuiGraphics guiGraphics, String text, int argb, float leftX, float cy, float scale) {
        if (text.isEmpty()) return;
        int h = Math.max(1, font.lineHeight);
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(leftX, cy - (h * scale) / 2.0f, 0.0f);
        guiGraphics.pose().scale(scale, scale, 1.0f);
        guiGraphics.drawString(font, text, 0, 0, argb, false);
        guiGraphics.pose().popPose();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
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
        data.setOffsetX(Mth.lerp(normX, OFFSET_MIN, OFFSET_MAX));
        data.setOffsetY(Mth.lerp(1.0f - normY, OFFSET_MIN, OFFSET_MAX));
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
