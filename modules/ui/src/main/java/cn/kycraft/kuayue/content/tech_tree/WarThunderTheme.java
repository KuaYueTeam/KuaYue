package cn.kycraft.kuayue.content.tech_tree;

import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;

/**
 * War Thunder-inspired military-industrial color palette and composite UI textures
 * for the KuaYue blueprint tech tree.
 */
final class WarThunderTheme {

    private WarThunderTheme() {
    }

    // --- Canvas & Chrome (KuaYue Blueprint Blue) ------------------------------------------------

    /** Deep blueprint navy canvas background. */
    static final int BG_CANVAS = 0xF21C2C44;
    /** Classic KuaYue blueprint header blue. */
    static final int BG_HEADER = 0xFF243856;
    /** Left rank-indicator rail. */
    static final int BG_RANK_RAIL = 0xFF1F314B;
    /** Alternating rank row band tint (subtle blueprint blue). */
    static final int BG_RANK_BAND_EVEN = 0x1680B8FF;
    static final int BG_RANK_BAND_ODD = 0x0880B8FF;
    /** Subtle blueprint-blue divider / frame border. */
    static final int BORDER_SUBTLE = 0xFF47648A;
    static final int BORDER_BRIGHT = 0xFF6B94C7;

    // --- Typography -----------------------------------------------------------------------------

    static final int TEXT_PRIMARY = 0xFFE8F2FF;
    static final int TEXT_SECONDARY = 0xFFB0C8E6;
    static final int TEXT_GOLD = 0xFF8CD3FF;
    static final int TEXT_GREEN = 0xFF96E9BA;
    static final int TEXT_RED = 0xFFE87878;

    // --- Vehicle / Node Card States -------------------------------------------------------------

    /** Researched / unlocked: bright blueprint blue with mint-cyan completion bar. */
    static final int CARD_UNLOCKED_BG = 0xFF2B527E;
    static final int CARD_UNLOCKED_BORDER = 0xFF7CCBFF;
    static final int CARD_UNLOCKED_BAR = 0xFF96E9BA;

    /** Available / researchable: standard blueprint blue with sky-blue highlight. */
    static final int CARD_AVAILABLE_BG = 0xFF2B4366;
    static final int CARD_AVAILABLE_BORDER = 0xFF6BBFFF;
    static final int CARD_AVAILABLE_BAR = 0xFF6BBFFF;

    /** Locked (missing predecessor): muted deep navy-slate. */
    static final int CARD_LOCKED_BG = 0xFF212E42;
    static final int CARD_LOCKED_BORDER = 0xFF3E526E;
    static final int CARD_LOCKED_BAR = 0xFF52627C;

    /** Focused / hovered highlight (original KuaYue ice-blue). */
    static final int CARD_FOCUSED_BORDER = 0xFFD7F1FF;
    static final int HOVER_FILL = 0x386BBFFF;
    static final int HOVER_OUTLINE = 0xFFD7F1FF;

    // --- Connectors -----------------------------------------------------------------------------

    static final int LINE_UNLOCKED = 0xFF8CD3FF;
    static final int LINE_AVAILABLE = 0xFF5D92C7;
    static final int LINE_LOCKED = 0xFF3C5270;

    // --- Tabs & Buttons -------------------------------------------------------------------------

    static final int TAB_ACTIVE_BG = 0xFF364F78;
    static final int TAB_IDLE_BG = 0xFF2A3E5C;
    static final int TAB_LOCKED_BG = 0xFF1E2B40;
    static final int TAB_PROGRESS = 0xFF6BBFFF;
    static final int TAB_PROGRESS_COMPLETE = 0xFF96E9BA;

    static final int CLOSE_BG = 0xFF3B5273;
    static final int CLOSE_BORDER = 0xFF6E8EB8;

    // --- Stat Card / Detail Pane ----------------------------------------------------------------

    static final int STAT_CARD_BG = 0xEE233550;
    static final int STAT_CARD_BORDER = 0xFF587AA6;
    static final int STAT_HEADER_BG = 0xFF2E4669;

    // --- Texture Factories ----------------------------------------------------------------------

    static IGuiTexture canvasFrame() {
        return new GuiTextureGroup(
                new ColorRectTexture(BG_CANVAS),
                new ColorBorderTexture(1, BORDER_SUBTLE)
        );
    }

    static IGuiTexture card(boolean unlocked, boolean missingPredecessor, boolean focused) {
        int bg = unlocked ? CARD_UNLOCKED_BG : missingPredecessor ? CARD_LOCKED_BG : CARD_AVAILABLE_BG;
        int border = focused ? CARD_FOCUSED_BORDER
                : unlocked ? CARD_UNLOCKED_BORDER
                : missingPredecessor ? CARD_LOCKED_BORDER : CARD_AVAILABLE_BORDER;
        return new GuiTextureGroup(
                new ColorRectTexture(bg),
                new ColorBorderTexture(1, border)
        );
    }

    static IGuiTexture cardStatusBar(boolean unlocked, boolean missingPredecessor) {
        int color = unlocked ? CARD_UNLOCKED_BAR
                : missingPredecessor ? CARD_LOCKED_BAR : CARD_AVAILABLE_BAR;
        return new ColorRectTexture(color);
    }

    static IGuiTexture statCard() {
        return new GuiTextureGroup(
                new ColorRectTexture(STAT_CARD_BG),
                new ColorBorderTexture(1, STAT_CARD_BORDER)
        );
    }

    /** Outer frame for the 2x3 item slot trays on the detail panel. */
    static IGuiTexture trayFrame() {
        return new GuiTextureGroup(
                new ColorRectTexture(0xCC1A2A42),
                new ColorBorderTexture(1, BORDER_BRIGHT)
        );
    }

    /** Individual recessed item / experience slot box. */
    static IGuiTexture slotBox() {
        return new GuiTextureGroup(
                new ColorRectTexture(0xFF132033),
                new ColorBorderTexture(1, BORDER_SUBTLE)
        );
    }

    /** Outer frame for the right-hand output/reward 2x3 tray (teal-emerald accent). */
    static IGuiTexture resultTrayFrame() {
        return new GuiTextureGroup(
                new ColorRectTexture(0xCC152D2B),
                new ColorBorderTexture(1, 0xFF56C99E)
        );
    }

    /** Individual recessed output/reward slot box (teal-emerald tint). */
    static IGuiTexture resultSlotBox() {
        return new GuiTextureGroup(
                new ColorRectTexture(0xFF102321),
                new ColorBorderTexture(1, 0xFF3A7D66)
        );
    }

    static IGuiTexture tab(boolean selected, boolean locked) {
        int bg = selected ? TAB_ACTIVE_BG : locked ? TAB_LOCKED_BG : TAB_IDLE_BG;
        int border = selected ? TEXT_GOLD : BORDER_SUBTLE;
        return new GuiTextureGroup(
                new ColorRectTexture(bg),
                new ColorBorderTexture(1, border)
        );
    }
}
