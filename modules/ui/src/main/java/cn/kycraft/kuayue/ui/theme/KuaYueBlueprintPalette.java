package cn.kycraft.kuayue.ui.theme;

/**
 * Shared KuaYue Blueprint Blue color palette used across {@code tech-tree}, {@code signage},
 * and other KuaYue UI modules.
 */
public final class KuaYueBlueprintPalette {

    private KuaYueBlueprintPalette() {
    }

    // --- Canvas & Chrome ------------------------------------------------------------------------

    /** Deep blueprint navy canvas background. */
    public static final int BG_CANVAS = 0xF21C2C44;
    /** Classic KuaYue blueprint header blue. */
    public static final int BG_HEADER = 0xFF243856;
    /** Left rank-indicator rail. */
    public static final int BG_RANK_RAIL = 0xFF1F314B;
    /** Alternating rank row band tints. */
    public static final int BG_RANK_BAND_EVEN = 0x1680B8FF;
    public static final int BG_RANK_BAND_ODD = 0x0880B8FF;
    /** Recessed tray and slot backgrounds. */
    public static final int BG_TRAY = 0xCC1A2A42;
    public static final int BG_SLOT = 0xFF132033;
    /** Blueprint frame borders. */
    public static final int BORDER_SUBTLE = 0xFF47648A;
    public static final int BORDER_BRIGHT = 0xFF6B94C7;
    public static final int BORDER_FOCUSED = 0xFFD7F1FF;

    // --- Typography -----------------------------------------------------------------------------

    public static final int TEXT_PRIMARY = 0xFFE8F2FF;
    public static final int TEXT_SECONDARY = 0xFFB0C8E6;
    public static final int TEXT_ACCENT = 0xFF8CD3FF;
    public static final int TEXT_GREEN = 0xFF96E9BA;
    public static final int TEXT_RED = 0xFFE87878;

    // --- Card & Node States ---------------------------------------------------------------------

    public static final int CARD_UNLOCKED_BG = 0xFF2B527E;
    public static final int CARD_UNLOCKED_BORDER = 0xFF7CCBFF;
    public static final int CARD_UNLOCKED_BAR = 0xFF96E9BA;

    public static final int CARD_AVAILABLE_BG = 0xFF2B4366;
    public static final int CARD_AVAILABLE_BORDER = 0xFF6BBFFF;
    public static final int CARD_AVAILABLE_BAR = 0xFF6BBFFF;

    public static final int CARD_LOCKED_BG = 0xFF212E42;
    public static final int CARD_LOCKED_BORDER = 0xFF3E526E;
    public static final int CARD_LOCKED_BAR = 0xFF52627C;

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
    public static final int TAB_ACCENT_BAR = 0xFF6BBFFF;
    public static final int TAB_COMPLETE_BAR = 0xFF96E9BA;

    public static final int BTN_HOVER_BG = 0xFF34527A;
    public static final int BTN_CONFIRM_BG = 0xFF1F4B43;
    public static final int BTN_CONFIRM_HOVER_BG = 0xFF286157;
    public static final int BTN_CONFIRM_BORDER = 0xFF56C99E;

    public static final int CLOSE_BG = 0xFF3B5273;
    public static final int CLOSE_BORDER = 0xFF6E8EB8;

    // --- Stat / Detail Pane ---------------------------------------------------------------------

    public static final int STAT_CARD_BG = 0xEE233550;
    public static final int STAT_CARD_BORDER = 0xFF587AA6;
    public static final int STAT_HEADER_BG = 0xFF2E4669;
}
