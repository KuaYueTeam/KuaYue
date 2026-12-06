package cn.kycraft.kuayue.content.tech_tree.screen;

import cn.kycraft.kuayue.ui.theme.KuaYueBlueprintPalette;
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;

/**
 * War Thunder-inspired military-industrial color palette and composite UI textures
 * for the KuaYue blueprint tech tree.
 */
public final class WarThunderTheme {

    private WarThunderTheme() {
    }

    // --- Canvas & Chrome (delegated to shared KuaYueBlueprintPalette in :modules:ui) -------------

    public static final int BG_CANVAS = KuaYueBlueprintPalette.BG_CANVAS;
    public static final int BG_HEADER = KuaYueBlueprintPalette.BG_HEADER;
    public static final int BG_RANK_RAIL = KuaYueBlueprintPalette.BG_RANK_RAIL;
    public static final int BG_RANK_BAND_EVEN = KuaYueBlueprintPalette.BG_RANK_BAND_EVEN;
    public static final int BG_RANK_BAND_ODD = KuaYueBlueprintPalette.BG_RANK_BAND_ODD;
    public static final int BORDER_SUBTLE = KuaYueBlueprintPalette.BORDER_SUBTLE;
    public static final int BORDER_BRIGHT = KuaYueBlueprintPalette.BORDER_BRIGHT;

    // --- Typography -----------------------------------------------------------------------------

    public static final int TEXT_PRIMARY = KuaYueBlueprintPalette.TEXT_PRIMARY;
    public static final int TEXT_SECONDARY = KuaYueBlueprintPalette.TEXT_SECONDARY;
    public static final int TEXT_GOLD = KuaYueBlueprintPalette.TEXT_ACCENT;
    public static final int TEXT_GREEN = KuaYueBlueprintPalette.TEXT_GREEN;
    public static final int TEXT_RED = KuaYueBlueprintPalette.TEXT_RED;

    // --- Vehicle / Node Card States -------------------------------------------------------------

    public static final int CARD_UNLOCKED_BG = KuaYueBlueprintPalette.CARD_UNLOCKED_BG;
    public static final int CARD_UNLOCKED_BORDER = KuaYueBlueprintPalette.CARD_UNLOCKED_BORDER;
    public static final int CARD_UNLOCKED_BAR = KuaYueBlueprintPalette.CARD_UNLOCKED_BAR;

    public static final int CARD_AVAILABLE_BG = KuaYueBlueprintPalette.CARD_AVAILABLE_BG;
    public static final int CARD_AVAILABLE_BORDER = KuaYueBlueprintPalette.CARD_AVAILABLE_BORDER;
    public static final int CARD_AVAILABLE_BAR = KuaYueBlueprintPalette.CARD_AVAILABLE_BAR;

    public static final int CARD_LOCKED_BG = KuaYueBlueprintPalette.CARD_LOCKED_BG;
    public static final int CARD_LOCKED_BORDER = KuaYueBlueprintPalette.CARD_LOCKED_BORDER;
    public static final int CARD_LOCKED_BAR = KuaYueBlueprintPalette.CARD_LOCKED_BAR;

    public static final int CARD_FOCUSED_BORDER = KuaYueBlueprintPalette.BORDER_FOCUSED;
    public static final int HOVER_FILL = KuaYueBlueprintPalette.HOVER_FILL;
    public static final int HOVER_OUTLINE = KuaYueBlueprintPalette.HOVER_OUTLINE;

    // --- Connectors -----------------------------------------------------------------------------

    public static final int LINE_UNLOCKED = KuaYueBlueprintPalette.LINE_UNLOCKED;
    public static final int LINE_AVAILABLE = KuaYueBlueprintPalette.LINE_AVAILABLE;
    public static final int LINE_LOCKED = KuaYueBlueprintPalette.LINE_LOCKED;

    // --- Tabs & Buttons -------------------------------------------------------------------------

    public static final int TAB_ACTIVE_BG = KuaYueBlueprintPalette.TAB_ACTIVE_BG;
    public static final int TAB_IDLE_BG = KuaYueBlueprintPalette.TAB_IDLE_BG;
    public static final int TAB_LOCKED_BG = KuaYueBlueprintPalette.TAB_LOCKED_BG;
    public static final int TAB_PROGRESS = KuaYueBlueprintPalette.TAB_ACCENT_BAR;
    public static final int TAB_PROGRESS_COMPLETE = KuaYueBlueprintPalette.TAB_COMPLETE_BAR;

    public static final int CLOSE_BG = KuaYueBlueprintPalette.CLOSE_BG;
    public static final int CLOSE_BORDER = KuaYueBlueprintPalette.CLOSE_BORDER;

    // --- Stat Card / Detail Pane ----------------------------------------------------------------

    public static final int STAT_CARD_BG = KuaYueBlueprintPalette.STAT_CARD_BG;
    public static final int STAT_CARD_BORDER = KuaYueBlueprintPalette.STAT_CARD_BORDER;
    public static final int STAT_HEADER_BG = KuaYueBlueprintPalette.STAT_HEADER_BG;

    // --- Texture Factories ----------------------------------------------------------------------

    public static IGuiTexture canvasFrame() {
        return new GuiTextureGroup(
                new ColorRectTexture(BG_CANVAS),
                new ColorBorderTexture(1, BORDER_SUBTLE)
        );
    }

    public static IGuiTexture card(boolean unlocked, boolean missingPredecessor, boolean focused) {
        int bg = unlocked ? CARD_UNLOCKED_BG : missingPredecessor ? CARD_LOCKED_BG : CARD_AVAILABLE_BG;
        int border = focused ? CARD_FOCUSED_BORDER
                : unlocked ? CARD_UNLOCKED_BORDER
                : missingPredecessor ? CARD_LOCKED_BORDER : CARD_AVAILABLE_BORDER;
        return new GuiTextureGroup(
                new ColorRectTexture(bg),
                new ColorBorderTexture(1, border)
        );
    }

    public static IGuiTexture cardStatusBar(boolean unlocked, boolean missingPredecessor) {
        int color = unlocked ? CARD_UNLOCKED_BAR
                : missingPredecessor ? CARD_LOCKED_BAR : CARD_AVAILABLE_BAR;
        return new ColorRectTexture(color);
    }

    public static IGuiTexture statCard() {
        return new GuiTextureGroup(
                new ColorRectTexture(STAT_CARD_BG),
                new ColorBorderTexture(1, STAT_CARD_BORDER)
        );
    }

    /** Outer frame for the 2x3 item slot trays on the detail panel. */
    public static IGuiTexture trayFrame() {
        return new GuiTextureGroup(
                new ColorRectTexture(0xCC1A2A42),
                new ColorBorderTexture(1, BORDER_BRIGHT)
        );
    }

    /** Individual recessed item / experience slot box. */
    public static IGuiTexture slotBox() {
        return new GuiTextureGroup(
                new ColorRectTexture(0xFF132033),
                new ColorBorderTexture(1, BORDER_SUBTLE)
        );
    }

    /** Outer frame for the right-hand output/reward 2x3 tray (teal-emerald accent). */
    public static IGuiTexture resultTrayFrame() {
        return new GuiTextureGroup(
                new ColorRectTexture(0xCC152D2B),
                new ColorBorderTexture(1, 0xFF56C99E)
        );
    }

    /** Individual recessed output/reward slot box (teal-emerald tint). */
    public static IGuiTexture resultSlotBox() {
        return new GuiTextureGroup(
                new ColorRectTexture(0xFF102321),
                new ColorBorderTexture(1, 0xFF3A7D66)
        );
    }

    public static IGuiTexture tab(boolean selected, boolean locked) {
        int bg = selected ? TAB_ACTIVE_BG : locked ? TAB_LOCKED_BG : TAB_IDLE_BG;
        int border = selected ? TEXT_GOLD : BORDER_SUBTLE;
        return new GuiTextureGroup(
                new ColorRectTexture(bg),
                new ColorBorderTexture(1, border)
        );
    }
}
