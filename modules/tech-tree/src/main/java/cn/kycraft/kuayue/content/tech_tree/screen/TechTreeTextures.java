package cn.kycraft.kuayue.content.tech_tree.screen;

import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorBorderTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * GUI textures of the blueprint table. The blueprint home page uses the new sheets
 * ({@code new_blueprint_table_main.png}, {@code new_blueprint_buttons.png}); tree widgets use the
 * legacy {@code blueprint_buttons.png} slices; {@code new_blueprint_table_tech.png} is reserved.
 */
public final class TechTreeTextures {

    public static final ResourceLocation TABLE_BUTTONS =
            ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/tech_tree/blueprint_table/blueprint_buttons.png");

    /** Blueprint home backdrop sheet (300x150 canvas, opaque 272x142 frame at 0,0). */
    public static final ResourceLocation HOME_SHEET =
            ResourceLocation.fromNamespaceAndPath("kuayue",
                    "textures/gui/tech_tree/blueprint_table/new_blueprint_table_main.png");

    /** Blueprint home control sheet: close button at (0,0), tree button at (0,16)/(0,24), tile plate at (0,33). */
    public static final ResourceLocation HOME_BUTTONS =
            ResourceLocation.fromNamespaceAndPath("kuayue",
                    "textures/gui/tech_tree/blueprint_table/new_blueprint_buttons.png");

    /** Tech tree page backdrop sheet, reserved for the next revision. */
    public static final ResourceLocation HOME_TECH =
            ResourceLocation.fromNamespaceAndPath("kuayue",
                    "textures/gui/tech_tree/blueprint_table/new_blueprint_table_tech.png");

    /** Opaque content size of the home sheet inside its 300x150 canvas. */
    public static final int HOME_FRAME_WIDTH = 272;
    public static final int HOME_FRAME_HEIGHT = 142;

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

    /** @return the opaque 272x142 home backdrop sprite from {@link #HOME_SHEET} */
    public static IGuiTexture homeBackground() {
        return SpriteTexture.of(HOME_SHEET).setSprite(0, 0, HOME_FRAME_WIDTH, HOME_FRAME_HEIGHT);
    }

    /** @return the horizontally 3-sliced green close button (32x12 at 0,0 of {@link #HOME_BUTTONS}) */
    public static IGuiTexture homeCloseButton() {
        return SpriteTexture.of(HOME_BUTTONS).setSprite(0, 0, 32, 12).setBorder(1, 0, 1, 0);
    }

    /**
     * @param pressed {@code true} for the pressed/hover sprite at y=24, {@code false} for the raised sprite at y=16
     * @return the 32x8 green up-arrow button that opens the tech tree
     */
    public static IGuiTexture homeTreeButton(boolean pressed) {
        return SpriteTexture.of(HOME_BUTTONS).setSprite(0, pressed ? 24 : 16, 32, 8);
    }

    /** @return the 9-sliced blue footer tile plate (34x16 at 0,33 of {@link #HOME_BUTTONS}) */
    public static IGuiTexture homeTilePlate() {
        return SpriteTexture.of(HOME_BUTTONS).setSprite(0, 33, 34, 16).setBorder(1, 1, 1, 1);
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
