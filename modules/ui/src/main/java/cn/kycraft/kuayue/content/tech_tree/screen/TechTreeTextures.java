package cn.kycraft.kuayue.content.tech_tree.screen;

import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Textures of the blueprint table board.
 *
 * <p>Small widgets (node plates, buttons, bars) still come from the NeoKuayue GUI sheets; the large
 * 300x150 table background is gone on purpose. The board is painted straight onto the physical table
 * model, so the furniture itself is the backdrop and only the tree UI is drawn on top of it.</p>
 */
public final class TechTreeTextures {

    public static final ResourceLocation TABLE_BUTTONS =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/tech_tree/blueprint_table/blueprint_buttons.png");

    /** Sheet dimensions, hard-coded so no texture-manager probing is involved. */
    private static final int BUTTONS = 128;

    /** Group-unlock panel: its own 120x80 sheet. */
    /** Node plate sprite: one 64x32 sheet, drawn at 32x16 on the board. */
    private static final ResourceLocation NODE_PLATE =
            ResourceLocation.fromNamespaceAndPath("kuayue",
                    "textures/gui/tech_tree/blueprint_table/node_plate.png");

    private static final ResourceLocation UNLOCK_BOARD =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/tech_tree/blueprint_table/group_unlock_board.png");

    private static final ResourceLocation TABLE_SHEET =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/tech_tree/blueprint_table/blueprint_table.png");

    private static final ResourceLocation TABLE_SHEET_NO_INVENTORY =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/tech_tree/blueprint_table/blueprint_table_no_sub.png");

    private static final ResourceLocation TABLE_SHEET_COMPLETED =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/tech_tree/blueprint_table/blueprint_table_completed.png");

    private TechTreeTextures() {
    }

    public static IGuiTexture tableSheet() {
        return new SheetTexture(TABLE_SHEET_NO_INVENTORY, 300, 150, 0, 0, 300, 150);
    }

    public static IGuiTexture detailSheet(boolean unlocked) {
        return new SheetTexture(unlocked ? TABLE_SHEET_COMPLETED : TABLE_SHEET, 300, 150, 0, 0, 300, 150);
    }

    /** Board backdrop: warm parchment over the model, no sheet blit. */
    public static IGuiTexture boardPaper() {
        return new ColorRectTexture(0xF2E8D6);
    }

    /** Blueprint-table sheet background, kept for the screen host. */
    public static IGuiTexture board() {
        return boardPaper();
    }

    private static IGuiTexture slice(int x1, int y1, int x2, int y2) {
        return new SheetTexture(TABLE_BUTTONS, BUTTONS, BUTTONS, x1, y1, x2, y2);
    }

    /**
     * The board's node plate, from the project's own sprite.
     *
     * <p>Drawn at 32x16 (half the source size: an integer ratio, so the pixels stay crisp). The sprite
     * carries no state variants yet, so epic/unlocked reuse it — a later revision can add strips to the
     * sheet and slice them here.</p>
     */
    public static IGuiTexture nodePlateSprite() {
        // Resolve the texture once so the failure mode is visible in the log: LDLib's guiTexture render
        // type binds whatever the TextureManager holds for this id, and an unregistered id binds nothing —
        // the quad is then drawn with no texture and the plate appears as a hole.
        var texture = net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(NODE_PLATE, null);
        TechTreeSystem.logInfo("node_plate texture resolved: {}", texture != null);
        return new SheetTexture(NODE_PLATE, 64, 32, 0, 0, 64, 32);
    }

    /** Small node plate: plain / epic (gold). */
    public static IGuiTexture nodePlate(boolean epic, boolean done) {
        return epic ? slice(96, 16, 116, 36) : slice(0, 16, 20, 36);
    }

    public static IGuiTexture nodePlateDark(boolean epic) {
        return epic ? slice(96, 36, 116, 56) : slice(0, 36, 20, 56);
    }

    /** Group button plate: the sheet's own node plate, so no flat colour block is drawn. */
    public static IGuiTexture groupButton() {
        return nodePlate(false, true);
    }

    /**
     * 7x7 state dot from the 1.0 label sheet: white when the node is unlocked, red when a predecessor is
     * still missing (1.0 {@code TechTreeLabel.finishDotMask}, {@code (25,25)-(32,32)}).
     */
    public static IGuiTexture stateDot(boolean required) {
        return slice(25, 25, 32, 32);
    }

    /** 120x80 group-unlock panel sheet, as shipped by 1.0 ({@code group_unlock_board.png}). */
    public static IGuiTexture unlockGroupBoard() {
        return new SheetTexture(UNLOCK_BOARD, 120, 80, 0, 0, 120, 80);
    }

    /** Completion stamp drawn behind the finished description block. */
    public static IGuiTexture completedStamp() {
        return slice(0, 96, 32, 128);
    }

    // --- connection lines, UVs taken from 1.0 {@code TechTreeLine} --------------------------

    /** 1x1 line pixel, tiled along a segment. */
    public static IGuiTexture linePixel() {
        return slice(39, 32, 40, 33);
    }

    /** 8x4 connector stubs, as used by 1.0 for horizontal joins. */
    public static IGuiTexture lineUpArrow() {
        return slice(36, 32, 44, 36);
    }

    public static IGuiTexture lineDownArrow() {
        return slice(36, 44, 44, 48);
    }

    /** 4x8 connector stubs, as used by 1.0 for vertical joins. */
    public static IGuiTexture lineLeftArrow() {
        return slice(32, 36, 36, 44);
    }

    public static IGuiTexture lineRightArrow() {
        return slice(44, 36, 48, 44);
    }

    /** Scroll rail: translucent track and a light thumb, drawn as flat colours (the 1.0 sheet has no rail sprite). */
    public static IGuiTexture scrollTrack() {
        return new ColorRectTexture(0x33FFFFFF);
    }

    public static IGuiTexture scrollThumb() {
        return new ColorRectTexture(0xCC5A6B8C);
    }

    /** Experience bar: satisfied / unsatisfied. */
    public static IGuiTexture expBar(boolean enough) {
        return enough ? slice(48, 96, 57, 107) : slice(48, 112, 57, 123);
    }

    /** Light check mark in the button atlas. */
    public static IGuiTexture confirm() {
        return slice(48, 64, 64, 80);
    }

    /** Dark check mark shown on hover. */
    public static IGuiTexture confirmHover() {
        return slice(64, 64, 80, 80);
    }

    /** Back arrow used by the detail pane. */
    public static IGuiTexture backArrow() {
        return slice(32, 32, 48, 40);
    }

    /** Main progress arrow, cropped to {@code 48,48 - 48+53*p,64}. */
    public static IGuiTexture progressArrow(float percentage) {
        float clamped = Math.max(0f, Math.min(1f, percentage));
        int width = Math.round(53f * clamped);
        if (width <= 0) return IGuiTexture.EMPTY;
        return slice(48, 48, 48 + width, 64);
    }

    // --- flat helpers still used for slots -------------------------------------------------------

    public static final int SLOT_BG = 0x66000000;
    public static final int SLOT_OK = 0x5522FF22;
    public static final int SLOT_MISSING = 0x55FF2222;
    public static final int ACCENT = 0xFFC9A227;

    /** Backdrop of the player inventory strip under the board. */
    public static IGuiTexture inventoryBg() {
        return new ColorRectTexture(0xFF3A2E22);
    }

    public static IGuiTexture slot() {
        return new ColorRectTexture(SLOT_BG);
    }

    public static IGuiTexture slotMark(boolean ok) {
        return new ColorRectTexture(ok ? SLOT_OK : SLOT_MISSING);
    }

    public static IGuiTexture accent() {
        return new ColorRectTexture(ACCENT);
    }

    public static IGuiTexture outline(int color) {
        return new ColorBorderTexture(1, color);
    }
}
