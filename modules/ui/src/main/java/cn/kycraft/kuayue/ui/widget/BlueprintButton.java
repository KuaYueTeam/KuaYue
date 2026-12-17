package cn.kycraft.kuayue.ui.widget;

import cn.kycraft.kuayue.ui.theme.KuaYueBlueprintPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * Flat blueprint-blue button shared across KuaYue UI modules.
 */
public class BlueprintButton extends Button {

    public enum Variant {
        STANDARD,
        TAB,
        CONFIRM
    }

    private final Variant variant;

    public BlueprintButton(int x, int y, int width, int height, Component message, OnPress onPress, Variant variant) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        this.variant = variant;
    }

    public static BlueprintButton standard(Component message, OnPress onPress) {
        return new BlueprintButton(0, 0, 60, 18, message, onPress, Variant.STANDARD);
    }

    public static BlueprintButton tab(Component message, OnPress onPress) {
        return new BlueprintButton(0, 0, 70, 18, message, onPress, Variant.TAB);
    }

    public static BlueprintButton confirm(Component message, OnPress onPress) {
        return new BlueprintButton(0, 0, 60, 20, message, onPress, Variant.CONFIRM);
    }

    @Override
    protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        int x = getX();
        int y = getY();
        int w = getWidth();
        int h = getHeight();
        boolean selectedTab = (variant == Variant.TAB && !this.active);
        boolean hovered = this.isHoveredOrFocused() && this.active;

        int bg;
        int border;
        if (variant == Variant.CONFIRM) {
            bg = hovered ? KuaYueBlueprintPalette.BTN_CONFIRM_HOVER_BG : KuaYueBlueprintPalette.BTN_CONFIRM_BG;
            border = hovered ? KuaYueBlueprintPalette.TEXT_GREEN : KuaYueBlueprintPalette.BTN_CONFIRM_BORDER;
        } else if (selectedTab) {
            bg = KuaYueBlueprintPalette.TAB_ACTIVE_BG;
            border = KuaYueBlueprintPalette.TEXT_ACCENT;
        } else {
            bg = hovered ? KuaYueBlueprintPalette.BTN_HOVER_BG : KuaYueBlueprintPalette.TAB_IDLE_BG;
            border = hovered ? KuaYueBlueprintPalette.BORDER_FOCUSED : KuaYueBlueprintPalette.BORDER_SUBTLE;
        }

        guiGraphics.fill(x, y, x + w, y + h, bg);
        guiGraphics.renderOutline(x, y, w, h, border);

        if (selectedTab) {
            guiGraphics.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, KuaYueBlueprintPalette.TAB_ACCENT_BAR);
        }

        Font font = Minecraft.getInstance().font;
        int textColor = variant == Variant.CONFIRM ? KuaYueBlueprintPalette.TEXT_GREEN : KuaYueBlueprintPalette.TEXT_PRIMARY;
        guiGraphics.drawCenteredString(font, getMessage(), x + w / 2, y + (h - font.lineHeight) / 2, textColor);
    }
}
