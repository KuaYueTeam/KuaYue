package cn.kycraft.kuayue.coupling.client;

import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;
import cn.kycraft.kuayue.ui.theme.KuaYueBlueprintPalette;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.appliedenergistics.yoga.YogaAlign;
import org.appliedenergistics.yoga.YogaFlexDirection;
import org.appliedenergistics.yoga.YogaJustify;

import java.util.Locale;
import java.util.UUID;

/**
 * LDLib2-based carriage vertical height adjustment screen styled with {@link KuaYueBlueprintPalette},
 * matching KuaYue's signage and tech-tree UI aesthetic.
 */
public final class CarriageHeightScreen extends ModularUIScreen {

    public static final float MIN_OFFSET = CouplingInteractionValidator.MIN_HEIGHT_OFFSET;
    public static final float MAX_OFFSET = CouplingInteractionValidator.MAX_HEIGHT_OFFSET;

    private static final int PANEL_W = 248;
    private static final int PANEL_H = 128;

    private final UUID trainId;
    private final int carriageIndex;
    private float currentOffset;
    private Label valueLabel;
    private UIElement barFill;

    public CarriageHeightScreen(UUID trainId, int carriageIndex, float initialOffset) {
        super(
                ModularUI.of(UI.of(new UIElement())),
                Component.translatable("gui.kuayue.carriage_height.title")
        );
        this.trainId = trainId;
        this.carriageIndex = carriageIndex;
        this.currentOffset = clampOffset(initialOffset);
        buildUi();
    }

    private void buildUi() {
        UIElement root = this.modularUI.ui.rootElement;
        root.clearAllChildren();
        root.layout(l -> l
                .width(PANEL_W)
                .height(PANEL_H)
                .flexDirection(YogaFlexDirection.COLUMN)
        );
        root.style(s -> s.backgroundTexture(frameTexture(
                KuaYueBlueprintPalette.BG_CANVAS,
                KuaYueBlueprintPalette.BORDER_BRIGHT
        )));

        // Header bar
        UIElement header = new UIElement();
        header.layout(l -> l
                .height(22)
                .flexDirection(YogaFlexDirection.ROW)
                .alignItems(YogaAlign.CENTER)
                .justifyContent(YogaJustify.SPACE_BETWEEN)
                .paddingHorizontal(8)
        );
        header.style(s -> s.backgroundTexture(frameTexture(
                KuaYueBlueprintPalette.BG_HEADER,
                KuaYueBlueprintPalette.BORDER_SUBTLE
        )));

        Label titleLabel = new Label();
        titleLabel.setText(Component.translatable("gui.kuayue.carriage_height.title"));
        titleLabel.textStyle(ts -> ts.textColor(KuaYueBlueprintPalette.TEXT_PRIMARY));
        header.addChild(titleLabel);

        Label carriageBadge = new Label();
        carriageBadge.setText(Component.translatable("gui.kuayue.carriage_height.carriage", carriageIndex + 1));
        carriageBadge.textStyle(ts -> ts.textColor(KuaYueBlueprintPalette.TEXT_ACCENT));
        header.addChild(carriageBadge);

        Button closeBtn = makeButton(Component.literal("X"), 16, 16,
                KuaYueBlueprintPalette.CLOSE_BG, KuaYueBlueprintPalette.CLOSE_BORDER, this::onClose);
        header.addChild(closeBtn);
        root.addChild(header);

        // Body
        UIElement body = new UIElement();
        body.layout(l -> l
                .flexGrow(1)
                .flexDirection(YogaFlexDirection.COLUMN)
                .justifyContent(YogaJustify.SPACE_BETWEEN)
                .paddingAll(10)
        );

        // Value readout card + progress bar
        UIElement card = new UIElement();
        card.layout(l -> l
                .flexDirection(YogaFlexDirection.COLUMN)
                .paddingAll(6)
                .gapAll(4)
        );
        card.style(s -> s.backgroundTexture(frameTexture(
                KuaYueBlueprintPalette.STAT_CARD_BG,
                KuaYueBlueprintPalette.STAT_CARD_BORDER
        )));

        this.valueLabel = new Label();
        this.valueLabel.textStyle(ts -> ts.textColor(KuaYueBlueprintPalette.TEXT_PRIMARY));
        card.addChild(this.valueLabel);

        UIElement barTrack = new UIElement();
        barTrack.layout(l -> l.height(6).widthPercent(100));
        barTrack.style(s -> s.backgroundTexture(new ColorRectTexture(KuaYueBlueprintPalette.BG_RANK_RAIL)));

        this.barFill = new UIElement();
        this.barFill.layout(l -> l.height(6));
        this.barFill.style(s -> s.backgroundTexture(new ColorRectTexture(KuaYueBlueprintPalette.TAB_ACCENT_BAR)));
        barTrack.addChild(this.barFill);
        card.addChild(barTrack);

        body.addChild(card);

        // Step adjustment buttons row
        UIElement buttonRow = new UIElement();
        buttonRow.layout(l -> l
                .height(20)
                .flexDirection(YogaFlexDirection.ROW)
                .justifyContent(YogaJustify.SPACE_BETWEEN)
                .alignItems(YogaAlign.CENTER)
        );
        buttonRow.addChild(makeStepButton("-0.10", -0.10f));
        buttonRow.addChild(makeStepButton("-0.05", -0.05f));
        buttonRow.addChild(makeStepButton("-0.01", -0.01f));
        buttonRow.addChild(makeButton(
                Component.translatable("gui.kuayue.carriage_height.reset"),
                34, 18,
                KuaYueBlueprintPalette.TAB_ACTIVE_BG,
                KuaYueBlueprintPalette.BORDER_BRIGHT,
                () -> setOffset(0.0f)
        ));
        buttonRow.addChild(makeStepButton("+0.01", 0.01f));
        buttonRow.addChild(makeStepButton("+0.05", 0.05f));
        buttonRow.addChild(makeStepButton("+0.10", 0.10f));
        body.addChild(buttonRow);

        // Footer
        UIElement footer = new UIElement();
        footer.layout(l -> l
                .height(20)
                .flexDirection(YogaFlexDirection.ROW)
                .justifyContent(YogaJustify.FLEX_END)
                .alignItems(YogaAlign.CENTER)
        );
        footer.addChild(makeButton(
                CommonComponents.GUI_DONE,
                64, 18,
                KuaYueBlueprintPalette.TAB_ACTIVE_BG,
                KuaYueBlueprintPalette.BORDER_FOCUSED,
                this::onClose
        ));
        body.addChild(footer);

        root.addChild(body);
        refreshVisuals();
    }

    private Button makeStepButton(String text, float delta) {
        return makeButton(
                Component.literal(text),
                30, 18,
                KuaYueBlueprintPalette.TAB_IDLE_BG,
                KuaYueBlueprintPalette.BORDER_SUBTLE,
                () -> setOffset(currentOffset + delta)
        );
    }

    private static Button makeButton(
            Component label,
            int width,
            int height,
            int bgColor,
            int borderColor,
            Runnable onClick
    ) {
        Button button = new Button();
        button.setText(label);
        button.setOnClick(e -> onClick.run());
        button.layout(l -> l.width(width).height(height));
        button.buttonStyle(bs -> bs
                .baseTexture(frameTexture(bgColor, borderColor))
                .hoverTexture(frameTexture(KuaYueBlueprintPalette.HOVER_FILL, KuaYueBlueprintPalette.HOVER_OUTLINE))
                .pressedTexture(frameTexture(KuaYueBlueprintPalette.TAB_ACTIVE_BG, KuaYueBlueprintPalette.BORDER_FOCUSED))
        );
        return button;
    }

    private static IGuiTexture frameTexture(int bg, int border) {
        return new GuiTextureGroup(new ColorRectTexture(bg), new ColorBorderTexture(1, border));
    }

    private void setOffset(float newOffset) {
        float clamped = clampOffset(Math.round(newOffset * 100.0f) / 100.0f);
        if (Math.abs(clamped - this.currentOffset) < 1e-6f) {
            return;
        }
        this.currentOffset = clamped;
        refreshVisuals();
        PacketDistributor.sendToServer(
                new TrainCouplingPayloads.CarriageHeightUpdatePayload(trainId, carriageIndex, currentOffset)
        );
    }

    private void refreshVisuals() {
        if (this.valueLabel != null) {
            this.valueLabel.setText(Component.translatable(
                    "gui.kuayue.carriage_height.value",
                    String.format(Locale.ROOT, "%+.2f", currentOffset)
            ));
        }
        if (this.barFill != null) {
            float pct = Mth.clamp((currentOffset - MIN_OFFSET) / (MAX_OFFSET - MIN_OFFSET), 0.0f, 1.0f) * 100.0f;
            this.barFill.layout(l -> l.widthPercent(pct));
        }
    }

    private static float clampOffset(float value) {
        return Mth.clamp(value, MIN_OFFSET, MAX_OFFSET);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
