package cn.kycraft.kuayue.content.tech_tree.screen;

import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab;
import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Page;
import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Section;
import cn.kycraft.kuayue.content.tech_tree.board.BoardMetrics;
import cn.kycraft.kuayue.content.tech_tree.preview.HomeBlueprintPreviews;
import cn.kycraft.kuayue.packs.PackDisplayText;
import cn.kycraft.kuayue.packs.PackManifest;
import cn.kycraft.kuayue.packs.bootstrap.KuaYuePackBootstrap;
import cn.kycraft.kuayue.packs.bootstrap.StartupPackSnapshot;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiRenderable;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.CreativeModeTab;
import org.appliedenergistics.yoga.YogaEdge;
import org.appliedenergistics.yoga.YogaPositionType;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Blueprint table home page rendered with LDLib2 on {@code new_blueprint_table_main.png} and
 * {@code new_blueprint_buttons.png}. Header: avatar/name, close button and experience bar; centre:
 * world-space 3D model mounted by {@code TechTreeTableSurface}; footer: tree button, pack strip and
 * flattened blueprint tiles from {@link HomeBlueprintPreviews}. Input is hit-tested by
 * {@link #actionAt} and {@link #scroll} because world-space UI does not dispatch clicks to children.
 */
public final class TechTreeHomeView {

    private static final int BOARD_W = BoardMetrics.WIDTH;
    private static final int BOARD_H = BoardMetrics.HEIGHT;

    // --- backdrop frame (opaque 272x142 content centred on the 300x150 board) -------------------
    private static final int FRAME_X = (BOARD_W - TechTreeTextures.HOME_FRAME_WIDTH) / 2;
    private static final int FRAME_Y = (BOARD_H - TechTreeTextures.HOME_FRAME_HEIGHT) / 2;
    private static final int FRAME_W = TechTreeTextures.HOME_FRAME_WIDTH;
    private static final int FRAME_H = TechTreeTextures.HOME_FRAME_HEIGHT;

    // --- header bar: texture inner dark strip x=15..256, y=6..19 -> board 29..270, 10..23 --------
    private static final int HEADER_X = 29;
    private static final int HEADER_Y = 10;
    private static final int HEADER_W = 242;
    private static final int HEADER_RIGHT = HEADER_X + HEADER_W;
    private static final int BUTTON_Y = HEADER_Y + 1;
    private static final int BUTTON_H = 12;
    private static final int AVATAR_SIZE = 12;

    // --- central light-blue canvas ------------------------------------------------------------------
    private static final int MAIN_X = 25;
    private static final int MAIN_Y = 26;
    private static final int MAIN_W = 250;
    private static final int MAIN_H = 74;

    /** Board-space centre of the central light-blue canvas where the world-space 3D model rests. */
    public static final int MAIN_CENTER_X = MAIN_X + MAIN_W / 2;
    public static final int MAIN_CENTER_Y = MAIN_Y + MAIN_H / 2;

    // --- footer tech tree button: raised bump interior texture x=24..55, y=98..105 -> board 38..69, 102..109
    private static final int TREE_BUTTON_X = 38;
    private static final int TREE_BUTTON_Y = 102;
    private static final int TREE_BUTTON_W = 32;
    private static final int TREE_BUTTON_H = 8;
    private static final int[] TREE_BUTTON_RECT = {
            TREE_BUTTON_X, TREE_BUTTON_Y, TREE_BUTTON_W, TREE_BUTTON_H};

    // --- pack strip: right of the bump, texture x=61..248, y=100..107 -> board 75..262, 104..111
    private static final int PACK_BAR_X = 75;
    private static final int PACK_BAR_Y = 104;
    private static final int PACK_BAR_W = 188;
    private static final int PACK_BAR_H = 8;
    private static final int[] PACK_BAR_RECT = {PACK_BAR_X, PACK_BAR_Y, PACK_BAR_W, PACK_BAR_H};
    private static final float TAG_FONT = 8f;
    private static final int TAG_PAD = 5;
    private static final int PACK_SCROLL_STEP = 36;

    // --- footer tile row: decoration-free interior texture x=25..246, y=110..135 -> board 39..260, 114..139
    private static final int TILES_X = 39;
    private static final int TILES_Y = 114;
    private static final int TILES_W = 222;
    private static final int TILES_H = 26;
    private static final int[] TILES_RECT = {TILES_X, TILES_Y, TILES_W, TILES_H};
    private static final int TILE_W = 48;
    private static final int TILE_H = 24;
    private static final int TILE_GAP = 6;
    private static final int TILE_PAD = 4;
    private static final int TILE_TOP = 1;

    private final Runnable onClose;
    private final Runnable onEnterTree;
    private final Runnable onSelectionChanged;
    private final UIElement root;
    private final ModularUI ui;
    private final HomeBlueprintPreviews previews = new HomeBlueprintPreviews();

    private List<Section> sections = List.of();
    private List<String> packLabels = List.of();
    private List<Page> pages = List.of();
    private int selectedPack;
    private int selectedPage;
    private int packScroll;
    private int tileScroll;
    private int packContentWidth;
    private int[] tagStarts = new int[0];
    private int[] tagWidths = new int[0];
    private boolean mounted;
    private boolean dirty = true;
    private long lastPackProbeNanos;

    /**
     * @param onClose            action of the header close button
     * @param onEnterTree        action of the footer up-arrow button
     * @param onSelectionChanged called when the selected pack or parcel changes
     */
    public TechTreeHomeView(Runnable onClose, Runnable onEnterTree, Runnable onSelectionChanged) {
        this.onClose = onClose;
        this.onEnterTree = onEnterTree;
        this.onSelectionChanged = onSelectionChanged;
        root = new UIElement();
        root.setId("tech_tree_home");
        root.layout(l -> l.setWidth(BOARD_W).setHeight(BOARD_H));
        ui = ModularUI.of(UI.of(root));
    }

    /** Reloads the catalogue and schedules an element rebuild on the next frame. */
    public void show() {
        reloadSections();
        dirty = true;
    }

    /** Releases cached tile previews. Call on the render thread. */
    public void dispose() {
        previews.dispose();
    }

    // --- render -----------------------------------------------------------------------------------

    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!mounted) {
            ui.init(BOARD_W, BOARD_H);
            mounted = true;
        }
        if (!dirty && sections.isEmpty()
                && System.nanoTime() - lastPackProbeNanos > 500_000_000L) {
            lastPackProbeNanos = System.nanoTime();
            if (!creativeSections().isEmpty()) dirty = true;
        }
        if (dirty) {
            dirty = false;
            reloadSections();
            buildElements();
        }
        ui.getWidget().render(graphics, mouseX, mouseY, partialTick);
        graphics.flush();
    }

    private void reloadSections() {
        List<Section> loaded = creativeSections();
        if (sameSections(sections, loaded)) {
            Page before = selectedPage();
            pages = selectedPack >= 0 && selectedPack < sections.size()
                    ? sections.get(selectedPack).getPages() : List.of();
            clampSelection();
            if (before != selectedPage()) notifySelectionChanged();
            return;
        }
        previews.dispose();
        String packId = selectedPackId();
        String parcelId = selectedParcelId();
        int pageIndex = selectedPage;
        sections = loaded;
        List<String> labels = new ArrayList<>(sections.size());
        for (Section section : sections) {
            labels.add(packLabel(section.getPackId()));
        }
        packLabels = List.copyOf(labels);
        selectedPack = findPack(packId);
        pages = selectedPack < sections.size() ? sections.get(selectedPack).getPages() : List.of();
        selectedPage = findPage(parcelId, pageIndex);
        packScroll = 0;
        tileScroll = 0;
        packContentWidth = 0;
        clampScroll();
        notifySelectionChanged();
    }

    private void notifySelectionChanged() {
        onSelectionChanged.run();
    }

    private void clampSelection() {
        if (sections.isEmpty()) {
            selectedPack = 0;
            pages = List.of();
            selectedPage = 0;
            return;
        }
        selectedPack = Mth.clamp(selectedPack, 0, sections.size() - 1);
        pages = sections.get(selectedPack).getPages();
        selectedPage = pages.isEmpty() ? 0 : Mth.clamp(selectedPage, 0, pages.size() - 1);
    }

    private void clampScroll() {
        packScroll = Mth.clamp(packScroll, 0, Math.max(0, packContentWidth - PACK_BAR_W));
        tileScroll = Mth.clamp(tileScroll, 0, Math.max(0, tileContentWidth() - TILES_W));
    }

    private int tileContentWidth() {
        if (pages.isEmpty()) return 0;
        return TILE_PAD * 2 + pages.size() * (TILE_W + TILE_GAP) - TILE_GAP;
    }

    // --- element tree -----------------------------------------------------------------------------

    private void buildElements() {
        clear(root);
        Font font = Minecraft.getInstance().font;

        root.addChild(box(FRAME_X, FRAME_Y, FRAME_W, FRAME_H, TechTreeTextures.homeBackground()));
        buildHeader(font);
        buildMainCanvas(font);
        buildPackBar(font);
        buildTiles(font);

        UIElement hoverLayer = box(0, 0, BOARD_W, BOARD_H, (IGuiRenderable) this::renderHover);
        hoverLayer.setId("tech_tree_home_hover");
        root.addChild(hoverLayer);
    }

    private void buildHeader(Font font) {
        Component caption = Component.translatableWithFallback("tech_tree.home.close", "Close blueprint!");
        int[] close = closeBounds();

        Label closeButton = label(caption, close[0], close[1], close[2], close[3],
                0xFFFFFFFF, 9f, Horizontal.CENTER, true);
        closeButton.setId("tech_tree_home_close");
        closeButton.style(s -> s.background(TechTreeTextures.homeCloseButton()));
        root.addChild(closeButton);

        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            buildPlayerBar(font, player, close);
            buildExperienceBar(close);
        }
    }

    /** Avatar + player name, right-aligned toward the close button's left edge. */
    private void buildPlayerBar(Font font, LocalPlayer player, int[] close) {
        int leftLimit = HEADER_X + 1;
        int rightEdge = close[0] - 4;
        int maxNameWidth = rightEdge - leftLimit - AVATAR_SIZE - 2;
        String name = maxNameWidth > 0
                ? truncate(font, player.getGameProfile().getName(), maxNameWidth) : "";
        int nameWidth = name.isEmpty() ? 0 : font.width(name);
        int groupWidth = AVATAR_SIZE + (nameWidth > 0 ? 2 + nameWidth : 0);
        int avatarX = Math.max(leftLimit, rightEdge - groupWidth);

        UIElement avatar = box(avatarX, BUTTON_Y, AVATAR_SIZE, AVATAR_SIZE,
                (IGuiRenderable) (context, x, y, width, height) -> {
                    var current = context.mc.player;
                    if (current == null) return;
                    var graphics = context.graphics;
                    int left = Math.round(x);
                    int top = Math.round(y);
                    int size = Math.round(width);
                    graphics.fill(left - 1, top - 1, left + size + 1, top + size + 1, 0xFF394E91);
                    PlayerFaceRenderer.draw(graphics, current.getSkin(), left, top, size);
                });
        avatar.setId("tech_tree_home_avatar");
        root.addChild(avatar);

        if (nameWidth > 0) {
            Label nameLabel = label(Component.literal(name), avatarX + AVATAR_SIZE + 2, BUTTON_Y,
                    nameWidth, BUTTON_H, 0xFFFFFFFF, 9f, Horizontal.LEFT, true);
            nameLabel.setId("tech_tree_home_player_name");
            root.addChild(nameLabel);
        }
    }

    /** Experience group, left-aligned against the close button's right edge. */
    private void buildExperienceBar(int[] close) {
        int left = close[0] + close[2] + 4;
        int available = HEADER_RIGHT - left;
        if (available <= 0) return;
        UIElement xp = box(left, BUTTON_Y, available, BUTTON_H,
                (IGuiRenderable) (context, x, y, width, height) ->
                        renderExperience(context, Math.round(x), Math.round(x + width)));
        xp.setId("tech_tree_home_experience");
        root.addChild(xp);
    }

    private void renderExperience(GUIContext context, int left, int right) {
        var player = context.mc.player;
        if (player == null) return;
        var graphics = context.graphics;
        var font = context.mc.font;

        int needed = Math.max(1, player.getXpNeededForNextLevel());
        float progress = Mth.clamp(player.experienceProgress, 0f, 1f);
        int current = Mth.clamp((int) Math.floor(progress * needed), 0, needed);
        String levelText = Integer.toString(player.experienceLevel);
        String xpText = current + "/" + needed;

        int available = right - left;
        int levelWidth = font.width(levelText);
        int xpWidth = font.width(xpText);
        final int gap = 3;
        final int minBar = 12;
        final int maxBar = 64;
        boolean showXpText = available >= levelWidth + xpWidth + gap * 2 + minBar;
        boolean showLevelText = available >= levelWidth + gap + minBar;
        int barX = left;
        int barWidth;
        int xpX = 0;
        if (showXpText) {
            barWidth = Mth.clamp(available - levelWidth - xpWidth - gap * 2, minBar, maxBar);
            barX = left + levelWidth + gap;
            xpX = barX + barWidth + gap;
        } else if (showLevelText) {
            barWidth = Mth.clamp(available - levelWidth - gap, minBar, maxBar);
            barX = left + levelWidth + gap;
        } else {
            showLevelText = false;
            barWidth = Math.max(0, available);
        }

        int barY = BUTTON_Y + (BUTTON_H - 5) / 2;
        if (barWidth > 0) {
            int borderLeft = Math.max(left, barX - 1);
            int borderRight = Math.min(right, barX + barWidth + 1);
            graphics.fill(borderLeft, barY - 1, borderRight, barY + 6, 0xFF394E91);
            graphics.fill(barX, barY, barX + barWidth, barY + 5, 0xFF172A68);
            int fill = Math.round(barWidth * progress);
            if (fill > 0) {
                graphics.fill(barX, barY, barX + fill, barY + 5, 0xFFA0D7C1);
            }
        }
        int textY = BUTTON_Y + 2;
        if (showLevelText) {
            graphics.drawString(font, levelText, left, textY, 0xFFFFFFFF, true);
        }
        if (showXpText) {
            graphics.drawString(font, xpText, xpX, textY, 0xFFD7F1FF, true);
        }
    }

    private void buildMainCanvas(Font font) {
        Page page = selectedPage();
        if (page == null) {
            root.addChild(label(
                    Component.translatableWithFallback("tech_tree.home.empty", "No packs available"),
                    MAIN_X, MAIN_Y + 30, MAIN_W, 12, 0xFF2E4382, 9f, Horizontal.CENTER, false));
            return;
        }
        if (!hasBlueprint(page)) {
            root.addChild(label(Component.literal(truncate(font, parcelLabel(page), MAIN_W - 8)),
                    MAIN_X, MAIN_Y + 22, MAIN_W, 12, 0xFF2E4382, 9f, Horizontal.CENTER, false));
            root.addChild(label(
                    Component.translatableWithFallback("tech_tree.home.no_blueprint", "No blueprint preview"),
                    MAIN_X, MAIN_Y + 36, MAIN_W, 12, 0xFF394E91, 9f, Horizontal.CENTER, false));
        }
        // A page with a blueprint needs no element here: the model is mounted in world space above the
        // light-blue canvas by TechTreeTableSurface through BlueprintBlockRenderer.
    }

    private static boolean hasBlueprint(Page page) {
        return !page.getSchematicPaths().isEmpty() && page.getPrimarySchematic().isPresent();
    }

    private void buildPackBar(Font font) {
        IGuiTexture raised = TechTreeTextures.homeTreeButton(false);
        IGuiTexture pressed = TechTreeTextures.homeTreeButton(true);
        UIElement treeButton = box(TREE_BUTTON_X, TREE_BUTTON_Y, TREE_BUTTON_W, TREE_BUTTON_H,
                (IGuiRenderable) (context, x, y, width, height) ->
                        (inRect(context.mouseX, context.mouseY, TREE_BUTTON_RECT) ? pressed : raised)
                                .draw(context, x, y, width, height));
        treeButton.setId("tech_tree_home_open_tree");
        root.addChild(treeButton);

        UIElement bar = box(PACK_BAR_X, PACK_BAR_Y, PACK_BAR_W, PACK_BAR_H, null);
        bar.setId("tech_tree_home_pack_bar");
        bar.style(s -> s.overflowVisible(false));

        int count = sections.size();
        int[] starts = new int[count];
        int[] widths = new int[count];
        int cursor = 0;
        for (int i = 0; i < count; i++) {
            int textWidth = (int) Math.ceil(font.width(packLabels.get(i)) * TAG_FONT / 9f);
            int tagWidth = textWidth + TAG_PAD * 2;
            starts[i] = cursor;
            widths[i] = tagWidth;
            cursor += tagWidth;
        }
        tagStarts = starts;
        tagWidths = widths;
        packContentWidth = cursor;
        packScroll = Mth.clamp(packScroll, 0, Math.max(0, packContentWidth - PACK_BAR_W));

        for (int i = 0; i < count; i++) {
            int x = tagStarts[i] - packScroll;
            int tagWidth = tagWidths[i];
            if (x + tagWidth <= 0 || x >= PACK_BAR_W) continue;
            boolean selected = i == selectedPack;
            Label tag = label(Component.literal(packLabels.get(i)), x, 0, tagWidth, PACK_BAR_H,
                    selected ? 0xFFFFFFFF : 0xFFE6EEFF, TAG_FONT, Horizontal.CENTER, true);
            if (selected) {
                tag.style(s -> s.background(new ColorRectTexture(0xFF394E91)));
            }
            bar.addChild(tag);
        }

        if (count > 0) {
            UIElement hover = box(0, 0, PACK_BAR_W, PACK_BAR_H,
                    (IGuiRenderable) (context, x, y, width, height) -> {
                        int index = packIndexAt(context.mouseX, context.mouseY);
                        if (index < 0 || index == selectedPack) return;
                        int[] bounds = tagBounds(index);
                        var graphics = context.graphics;
                        graphics.fill(bounds[0], bounds[1], bounds[0] + bounds[2], bounds[1] + bounds[3],
                                0x55394E91);
                        graphics.renderOutline(bounds[0], bounds[1], bounds[2], bounds[3], 0xCCD7F1FF);
                    });
            bar.addChild(hover);
        }
        root.addChild(bar);
    }

    private void buildTiles(Font font) {
        UIElement tiles = box(TILES_X, TILES_Y, TILES_W, TILES_H, null);
        tiles.setId("tech_tree_home_tiles");
        tiles.style(s -> s.overflowVisible(false));

        tileScroll = Mth.clamp(tileScroll, 0, Math.max(0, tileContentWidth() - TILES_W));
        for (int i = 0; i < pages.size(); i++) {
            int x = TILE_PAD + i * (TILE_W + TILE_GAP) - tileScroll;
            if (x + TILE_W <= 0 || x >= TILES_W) continue;
            Page page = pages.get(i);
            UIElement tile = box(x, TILE_TOP, TILE_W, TILE_H, TechTreeTextures.homeTilePlate());
            tile.setId("tech_tree_home_tile_" + i);
            if (!page.getSchematicPaths().isEmpty()) {
                tile.style(s -> s.overlay((IGuiRenderable) (context, bx, by, bw, bh) -> {
                    int left = Math.round(bx);
                    int top = Math.round(by);
                    if (!previews.renderTile(context.graphics, page, left, top,
                            TILE_W, TILE_H, context.partialTick)) {
                        Font fallbackFont = context.mc.font;
                        String shown = truncate(fallbackFont, parcelLabel(page), TILE_W - 6);
                        context.graphics.drawString(fallbackFont, shown,
                                left + (TILE_W - fallbackFont.width(shown)) / 2,
                                top + (TILE_H - 8) / 2, 0xFFF2F6FF, true);
                    }
                }));
            } else {
                tile.addChild(label(Component.literal(truncate(font, parcelLabel(page), TILE_W - 6)),
                        0, 0, TILE_W, TILE_H, 0xFFF2F6FF, 7f, Horizontal.CENTER, true));
            }
            tiles.addChild(tile);
        }
        UIElement overlay = box(0, 0, TILES_W, TILES_H, (IGuiRenderable) this::renderTileOverlay);
        tiles.addChild(overlay);
        root.addChild(tiles);
    }

    private void renderTileOverlay(GUIContext context, float x, float y, float width, float height) {
        var graphics = context.graphics;
        int selected = selectedPage;
        if (selected >= 0 && selected < pages.size()) {
            int relX = TILE_PAD + selected * (TILE_W + TILE_GAP) - tileScroll;
            if (relX + TILE_W > 0 && relX < TILES_W) {
                int ax = TILES_X + relX;
                int ay = TILES_Y + TILE_TOP;
                graphics.fill(ax, ay, ax + TILE_W, ay + TILE_H, 0x1FFFFFFF);
                graphics.renderOutline(ax, ay, TILE_W, TILE_H, 0xFFFFFFFF);
            }
        }
        int hovered = tileIndexAt(context.mouseX, context.mouseY);
        if (hovered >= 0 && hovered != selected) {
            int relX = TILE_PAD + hovered * (TILE_W + TILE_GAP) - tileScroll;
            int ax = TILES_X + relX;
            int ay = TILES_Y + TILE_TOP;
            graphics.fill(ax, ay, ax + TILE_W, ay + TILE_H, 0x30D7F1FF);
            graphics.renderOutline(ax, ay, TILE_W, TILE_H, 0xCCD7F1FF);
        }
    }

    private void renderHover(GUIContext context, float x, float y, float width, float height) {
        int mouseX = context.mouseX;
        int mouseY = context.mouseY;
        int[] close = closeBounds();
        if (inRect(mouseX, mouseY, close)) {
            context.graphics.fill(close[0], close[1], close[0] + close[2], close[1] + close[3], 0x22FFFFFF);
            context.graphics.renderOutline(close[0], close[1], close[2], close[3], 0xFFD7F1FF);
        }
    }

    /** Board-space bounds of the header close button; also excluded from world-model click hits. */
    public static int[] closeBounds() {
        Font font = Minecraft.getInstance().font;
        String caption = Component.translatableWithFallback("tech_tree.home.close", "Close blueprint!")
                .getString();
        int width = Math.max(32, font.width(caption) + 10);
        return new int[]{BOARD_W / 2 - width / 2, BUTTON_Y, width, BUTTON_H};
    }

    // --- input ------------------------------------------------------------------------------------

    /**
     * Resolves a click in board space to the home control under it.
     *
     * @param x board-space x in GUI pixels
     * @param y board-space y in GUI pixels
     * @return the action with its highlight bounds, or {@code null} when no control is hit
     */
    @Nullable
    public TechTreeTableSurface.BoardAction actionAt(double x, double y) {
        int[] close = closeBounds();
        if (inRect(x, y, close)) {
            return new TechTreeTableSurface.BoardAction(close, onClose);
        }
        if (inRect(x, y, TREE_BUTTON_RECT)) {
            return new TechTreeTableSurface.BoardAction(TREE_BUTTON_RECT, onEnterTree);
        }
        int tag = packIndexAt(x, y);
        if (tag >= 0) {
            return new TechTreeTableSurface.BoardAction(tagBounds(tag), () -> selectPack(tag));
        }
        int tile = tileIndexAt(x, y);
        if (tile >= 0) {
            return new TechTreeTableSurface.BoardAction(tileBounds(tile), () -> clickTile(tile));
        }
        return null;
    }

    /**
     * Scrolls the pack strip or tile row horizontally when the cursor is over it.
     *
     * @param mouseX mouse x in board-space GUI pixels
     * @param mouseY mouse y in board-space GUI pixels
     * @param delta  scroll amount; positive scrolls toward earlier entries
     * @return {@code true} when the scroll position changed
     */
    public boolean scroll(double mouseX, double mouseY, double delta) {
        if (delta == 0) return false;
        if (inRect(mouseX, mouseY, PACK_BAR_RECT)) {
            int max = Math.max(0, packContentWidth - PACK_BAR_W);
            if (max <= 0) return false;
            int next = Mth.clamp(packScroll + (delta > 0 ? -PACK_SCROLL_STEP : PACK_SCROLL_STEP), 0, max);
            if (next == packScroll) return false;
            packScroll = next;
            refreshElements();
            return true;
        }
        if (inRect(mouseX, mouseY, TILES_RECT)) {
            int max = Math.max(0, tileContentWidth() - TILES_W);
            if (max <= 0) return false;
            int step = TILE_W + TILE_GAP;
            int next = Mth.clamp(tileScroll + (delta > 0 ? -step : step), 0, max);
            if (next == tileScroll) return false;
            tileScroll = next;
            refreshElements();
            return true;
        }
        return false;
    }

    private void selectPack(int index) {
        if (index < 0 || index >= sections.size() || index == selectedPack) return;
        selectedPack = index;
        pages = sections.get(index).getPages();
        selectedPage = 0;
        tileScroll = 0;
        notifySelectionChanged();
        refreshElements();
    }

    private void clickTile(int index) {
        if (index < 0 || index >= pages.size() || index == selectedPage) return;
        selectedPage = index;
        notifySelectionChanged();
        refreshElements();
    }

    private void refreshElements() {
        if (mounted) {
            buildElements();
        } else {
            dirty = true;
        }
    }

    private int packIndexAt(double x, double y) {
        if (!inRect(x, y, PACK_BAR_RECT) || tagStarts.length == 0) return -1;
        for (int i = 0; i < tagStarts.length; i++) {
            int left = PACK_BAR_X + tagStarts[i] - packScroll;
            if (x >= left && x < left + tagWidths[i]) return i;
        }
        return -1;
    }

    private int tileIndexAt(double x, double y) {
        if (!inRect(x, y, TILES_RECT) || pages.isEmpty()) return -1;
        int rel = (int) Math.floor(x - TILES_X + tileScroll - TILE_PAD);
        if (rel < 0) return -1;
        int index = rel / (TILE_W + TILE_GAP);
        if (index >= pages.size()) return -1;
        if (rel % (TILE_W + TILE_GAP) >= TILE_W) return -1;
        int top = (int) Math.floor(y - (TILES_Y + TILE_TOP));
        if (top < 0 || top >= TILE_H) return -1;
        return index;
    }

    private int[] tagBounds(int index) {
        return new int[]{
                PACK_BAR_X + tagStarts[index] - packScroll,
                PACK_BAR_Y,
                tagWidths[index],
                PACK_BAR_H
        };
    }

    private int[] tileBounds(int index) {
        return new int[]{
                TILES_X + TILE_PAD + index * (TILE_W + TILE_GAP) - tileScroll,
                TILES_Y + TILE_TOP,
                TILE_W,
                TILE_H
        };
    }

    // --- catalogue --------------------------------------------------------------------------------

    /** @return the selected parcel page, or {@code null} when the catalogue is empty */
    @Nullable
    public Page selectedPage() {
        return selectedPage >= 0 && selectedPage < pages.size() ? pages.get(selectedPage) : null;
    }

    @Nullable
    private String selectedPackId() {
        return selectedPack >= 0 && selectedPack < sections.size()
                ? sections.get(selectedPack).getPackId() : null;
    }

    @Nullable
    private String selectedParcelId() {
        Page page = selectedPage();
        return page == null ? null : page.getParcelId();
    }

    private int findPack(@Nullable String packId) {
        if (packId != null) {
            for (int i = 0; i < sections.size(); i++) {
                if (packId.equals(sections.get(i).getPackId())) return i;
            }
        }
        return 0;
    }

    private int findPage(@Nullable String parcelId, int fallback) {
        if (pages.isEmpty()) return 0;
        if (parcelId != null) {
            for (int i = 0; i < pages.size(); i++) {
                if (parcelId.equals(pages.get(i).getParcelId())) return i;
            }
        }
        return Mth.clamp(fallback, 0, pages.size() - 1);
    }

    private static List<Section> creativeSections() {
        for (CreativeModeTab tab : BuiltInRegistries.CREATIVE_MODE_TAB) {
            if (tab instanceof KuayueCreativeTab kuayueTab) {
                return kuayueTab.getSections();
            }
        }
        return List.of();
    }

    private static boolean sameSections(List<Section> first, List<Section> second) {
        if (first == second) return true;
        if (first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            if (first.get(i) != second.get(i)) return false;
        }
        return true;
    }

    /** Pack label, resolved like the creative tab's section header (display text, then name key). */
    private static String packLabel(String packId) {
        StartupPackSnapshot snapshot = KuaYuePackBootstrap.snapshot().orElse(null);
        if (snapshot == null) return packId;
        PackDisplayText display = snapshot.packDisplayText(packId);
        if (display != null) {
            String localized = display.name(currentLanguage());
            if (localized != null && !localized.isBlank()) return localized;
        }
        PackManifest manifest = snapshot.knownManifests().get(packId);
        if (manifest != null && manifest.nameKey() != null && !manifest.nameKey().isBlank()) {
            String translated = Component.translatable(manifest.nameKey()).getString();
            if (!manifest.nameKey().equals(translated)) return translated;
        }
        return packId;
    }

    /** Parcel label from its name key, falling back to the parcel id. */
    private static String parcelLabel(Page page) {
        String key = page.getNameKey();
        if (key != null && !key.isBlank()) {
            String translated = Component.translatable(key).getString();
            if (!key.equals(translated)) return translated;
        }
        return page.getParcelId();
    }

    private static String truncate(Font font, String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        String ellipsis = "...";
        int ellipsisWidth = font.width(ellipsis);
        if (ellipsisWidth >= maxWidth) return font.plainSubstrByWidth(text, maxWidth);
        return font.plainSubstrByWidth(text, maxWidth - ellipsisWidth) + ellipsis;
    }

    private static String currentLanguage() {
        var languageManager = Minecraft.getInstance().getLanguageManager();
        return languageManager == null ? "en_us" : languageManager.getSelected();
    }

    // --- helpers ----------------------------------------------------------------------------------

    private static UIElement box(float x, float y, float width, float height, @Nullable IGuiTexture background) {
        UIElement element = new UIElement();
        element.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, x).setPosition(YogaEdge.TOP, y)
                .setWidth(width).setHeight(height));
        if (background != null) {
            element.style(s -> s.background(background));
        }
        return element;
    }

    private static Label label(Component text, float x, float y, float width, float height,
                               int color, float fontSize, Horizontal horizontal, boolean shadow) {
        Label label = new Label();
        label.setText(text);
        label.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, x).setPosition(YogaEdge.TOP, y)
                .setWidth(width).setHeight(height));
        label.textStyle(t -> t.textColor(color).textShadow(shadow).fontSize(fontSize)
                .textAlignHorizontal(horizontal).textAlignVertical(Vertical.CENTER)
                .adaptiveWidth(false).adaptiveHeight(false));
        return label;
    }

    private static void clear(UIElement element) {
        for (UIElement child : new ArrayList<>(element.getChildren())) {
            element.removeChild(child);
        }
    }

    private static boolean inRect(double x, double y, int[] rect) {
        return x >= rect[0] && y >= rect[1] && x < rect[0] + rect[2] && y < rect[1] + rect[3];
    }
}
