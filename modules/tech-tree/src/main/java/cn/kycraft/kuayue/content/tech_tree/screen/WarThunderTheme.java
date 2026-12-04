package cn.kycraft.kuayue.content.tech_tree.screen;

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

    // --- Canvas & Chrome (KuaYue Blueprint Blue) ------------------------------------------------

    /** Deep blueprint navy canvas background. */
    public static final int BG_CANVAS = 0xF21C2C44;
    /** Classic KuaYue blueprint header blue. */
    public static final int BG_HEADER = 0xFF243856;
    /** Left rank-indicator rail. */
    public static final int BG_RANK_RAIL = 0xFF1F314B;
    /** Alternating rank row band tint (subtle blueprint blue). */
    public static final int BG_RANK_BAND_EVEN = 0x1680B8FF;
    public static final int BG_RANK_BAND_ODD = 0x0880B8FF;
    /** Subtle blueprint-blue divider / frame border. */
    public static final int BORDER_SUBTLE = 0xFF47648A;
    public static final int BORDER_BRIGHT = 0xFF6B94C7;

    // --- Typography -----------------------------------------------------------------------------

    public static final int TEXT_PRIMARY = 0xFFE8F2FF;
    public static final int TEXT_SECONDARY = 0xFFB0C8E6;
    public static final int TEXT_GOLD = 0xFF8CD3FF;
    public static final int TEXT_GREEN = 0xFF96E9BA;
    public static final int TEXT_RED = 0xFFE87878;

    // --- Vehicle / Node Card States -------------------------------------------------------------

    /** Researched / unlocked: bright blueprint blue with mint-cyan completion bar. */
    public static final int CARD_UNLOCKED_BG = 0xFF2B527E;
    public static final int CARD_UNLOCKED_BORDER = 0xFF7CCBFF;
    public static final int CARD_UNLOCKED_BAR = 0xFF96E9BA;

    /** Available / researchable: standard blueprint blue with sky-blue highlight. */
    public static final int CARD_AVAILABLE_BG = 0xFF2B4366;
    public static final int CARD_AVAILABLE_BORDER = 0xFF6BBFFF;
    public static final int CARD_AVAILABLE_BAR = 0xFF6BBFFF;

    /** Locked (missing predecessor): muted deep navy-slate. */
    public static final int CARD_LOCKED_BG = 0xFF212E42;
    public static final int CARD_LOCKED_BORDER = 0xFF3E526E;
    public static final int CARD_LOCKED_BAR = 0xFF52627C;

    /** Focused / hovered highlight (original KuaYue ice-blue). */
    public static final int CARD_FOCUSED_BORDER = 0xFFD7F1FF;
    public static final int HOVER_FILL = 0x386BBFFF;
    public static final int HOVER_OUTLINE = 0xFFD7F1FF;

    // --- Connectors -----------------------------------------------------------------------------

    public static final int LINE_UNLOCKED = 0xFF8CD3FF;
    public static final int LINE_AVAILABLE = 0xFF5D92C7;
    public static final int LINE_LOCKED = 0xFF3C5270;

    // --- Tabs & Buttons -------------------------------------------------------------------------

    public static final int TAB_ACTIVE_BG = 0xFF364F78;
    public static final int TAB_IDLE_BG = 0xFF2A3E5C;
    public static final int TAB_LOCKED_BG = 0xFF1E2B40;
    public static final int TAB_PROGRESS = 0xFF6BBFFF;
    public static final int TAB_PROGRESS_COMPLETE = 0xFF96E9BA;

    public static final int CLOSE_BG = 0xFF3B5273;
    public static final int CLOSE_BORDER = 0xFF6E8EB8;

    // --- Stat Card / Detail Pane ----------------------------------------------------------------

    public static final int STAT_CARD_BG = 0xEE233550;
    public static final int STAT_CARD_BORDER = 0xFF587AA6;
    public static final int STAT_HEADER_BG = 0xFF2E4669;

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
