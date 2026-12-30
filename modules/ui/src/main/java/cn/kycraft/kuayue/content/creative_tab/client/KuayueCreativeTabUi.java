package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab;
import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Page;
import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab.Section;
import cn.kycraft.kuayue.packs.PackDisplayText;
import cn.kycraft.kuayue.packs.PackManifest;
import cn.kycraft.kuayue.packs.bootstrap.KuaYuePackBootstrap;
import cn.kycraft.kuayue.packs.bootstrap.StartupPackSnapshot;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import dev.vfyjxf.taffy.style.TaffyPosition;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.client.gui.CreativeTabsScreenPage;
import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * LDLib2 user interface for a {@link KuayueCreativeTab}.
 *
 * <p>The panel uses the custom textures drawn for the tab ({@code tab_items_catalog.png},
 * {@code tab_items_blueprint.png} and {@code tab_items_ky.png}), all laid out as a 221x136
 * creative inventory window: a 195x136 vanilla panel whose main origin is offset 26 pixels from
 * the left edge of the texture, plus the vertical chin attached to the left of the main
 * panel.</p>
 * <ul>
 *     <li>the catalog view is the default view when the tab opens: the blue canvas lists
 *     sections (train packs) rendered with the expanded/collapsed section controls, expanded
 *     sections reveal their pages (models), the title strip hosts a search box filtering pages
 *     by display name and parcel ID, and the left sidebar holds favorite page shortcuts;</li>
 *     <li>the title strip of the page views shows the current pack's display name and the
 *     previous/next buttons for pages, with the view toggle and catalog button sitting to the
 *     left of the page navigation so the navigation buttons never move when the toggle is
 *     hidden; the current page's favorite button sits at the rightmost end of the title
 *     controls;</li>
 *     <li>in blueprint view the blue preview area hosts Lattice's
 *     {@link cn.kycraft.lattice.rendering.models.mc.backend.ui.ModelPreviewWidget} for the
 *     current parcel's selected schematic, while the creative grid slots are hidden; when the
 *     parcel has multiple schematics a switch button in the bottom-right corner of the frame
 *     cycles through them; clicking a block in the preview puts the block's item on the carried
 *     stack, and clicking empty preview space while carrying an item discards it;</li>
 *     <li>in item view the vanilla creative item grid and hotbar are rendered by the vanilla
 *     slot pipeline over the item texture, with a vanilla-style scrollbar;</li>
 *     <li>the vertical chin on the left shows the current parcel's display name rotated along
 *     the sidebar and holds the blue quick-acquire slot for the selected blueprint's
 *     server-created Create schematic item at its bottom.</li>
 * </ul>
 */
public final class KuayueCreativeTabUi {

    /** Width of the vanilla creative main panel; the texture adds the left chin on top. */
    public static final int PANEL_WIDTH = 195;
    public static final int PANEL_HEIGHT = 136;
    public static final int ROWS = 5;
    public static final int COLS = 9;
    public static final int SLOT_PITCH = 18;

    /** Horizontal offset of the main panel inside the full background texture (left chin width). */
    private static final int MAIN_PANEL_LEFT = 26;
    private static final int TEXTURE_WIDTH = MAIN_PANEL_LEFT + PANEL_WIDTH;

    /** Inner item position of the first creative grid slot, relative to the main panel origin. */
    public static final int GRID_SLOT_X = 9;
    public static final int GRID_SLOT_Y = 18;
    /** Inner item position of the first hotbar slot, relative to the main panel origin. */
    public static final int HOTBAR_SLOT_Y = 112;

    /** Scrollbar X relative to the main panel origin. */
    public static final int SCROLLBAR_X = 175;
    public static final int SCROLLBAR_Y = 18;
    public static final int SCROLLBAR_WIDTH = 12;
    public static final int SCROLLBAR_HEIGHT = 110;
    public static final int SCROLLBAR_THUMB_HEIGHT = 15;

    private static final int PREVIEW_LEFT = 9;
    private static final int PREVIEW_TOP = 18;
    private static final int PREVIEW_WIDTH = 160;
    private static final int PREVIEW_HEIGHT = 88;
    private static final int BLUEPRINT_SWITCH_MARGIN = 3;

    // Catalog canvas (the blue blueprint area) in full-texture coordinates.
    private static final int CATALOG_CANVAS_LEFT = MAIN_PANEL_LEFT + PREVIEW_LEFT;
    private static final int CATALOG_CANVAS_TOP = PREVIEW_TOP;
    private static final int CATALOG_CANVAS_WIDTH = PREVIEW_WIDTH;
    private static final int CATALOG_CANVAS_HEIGHT = PREVIEW_HEIGHT;

    // Catalog section row sprites stored below the main panel in tab_items_catalog.png.
    private static final int EXPANDED_SECTION_ROW_Y = 144;
    private static final int EXPANDED_SECTION_ROW_HEIGHT = 32;
    private static final int COLLAPSED_SECTION_ROW_Y = 176;
    private static final int COLLAPSED_SECTION_ROW_HEIGHT = 16;
    private static final int CATALOG_SECTION_GAP = 2;
    private static final int CATALOG_SCROLL_STEP = 16;

    // Model buttons arranged inside the right gray block of an expanded section row.
    private static final int EXPANDED_TITLE_WIDTH = 16;
    private static final int SECTION_BUTTON_AREA_X = 16;
    private static final int SECTION_BUTTON_Y = 1;
    private static final int SECTION_BUTTON_WIDTH = 28;
    private static final int SECTION_BUTTON_HEIGHT = 30;
    private static final int SECTION_BUTTON_PREVIEW_SIZE = 28;
    private static final int SECTION_BUTTON_GAP = 2;
    private static final int SECTION_BUTTON_CAPACITY = 4;
    private static final int SECTION_ARROW_Y = 3;
    private static final int SECTION_ARROW_HEIGHT = 26;
    private static final int SECTION_ARROW_WIDTH = 10;
    private static final int SECTION_ARROW_LEFT_X = 16;
    private static final int SECTION_ARROW_RIGHT_X = 149;
    private static final int FAVORITE_OVERLAY_SIZE = 10;
    private static final int FAVORITE_OVERLAY_OFFSET_X = 17;
    private static final int FAVORITE_OVERLAY_OFFSET_Y = 1;

    // Baked search box in the title strip of tab_items_catalog.png (full-texture coordinates).
    private static final int SEARCH_BOX_X = 106;
    private static final int SEARCH_BOX_Y = 4;
    private static final int SEARCH_BOX_WIDTH = 90;
    private static final int SEARCH_BOX_HEIGHT = 12;
    private static final int SEARCH_TEXT_X = 109;
    private static final int SEARCH_TEXT_Y = 6;
    private static final int SEARCH_TEXT_WIDTH = 84;
    private static final int MAX_QUERY_LENGTH = 64;
    private static final int PENDING_QUICK_CLICK_TIMEOUT_TICKS = 100;

    // Favorite shortcut buttons in the catalog's left sidebar (full-texture coordinates).
    private static final int FAVORITE_SLOT_X = 13;
    private static final int FAVORITE_SLOT_Y = 18;
    private static final int FAVORITE_SLOT_SIZE = 12;
    private static final int FAVORITE_SLOT_PITCH = 14;

    // Title strip coordinates are relative to the full texture (main panel origin at x=26).
    private static final int TITLE_TEXT_X = MAIN_PANEL_LEFT + 8;
    private static final int TITLE_TEXT_Y = 6;
    private static final int TITLE_CONTROLS_RIGHT = MAIN_PANEL_LEFT + 189;
    private static final int TITLE_BUTTON_Y = 4;
    private static final int TITLE_BUTTON_HEIGHT = 12;
    private static final int TITLE_ARROW_WIDTH = 12;
    private static final int TITLE_FAVORITE_SIZE = 12;
    private static final int TITLE_BUTTON_GAP = 2;
    private static final int TITLE_ARROW_GAP = 1;

    // Vertical chin on the left side of the main panel, in full-texture coordinates.
    private static final int SIDEBAR_LABEL_LEFT = 13;
    private static final int SIDEBAR_LABEL_RIGHT = 26;
    private static final int SIDEBAR_LABEL_TOP = 16;
    private static final int SIDEBAR_LABEL_BOTTOM = 111;
    /** X coordinate of the glyph top edge before rotating the label 90 degrees clockwise. */
    private static final int VERTICAL_TEXT_X = 24;
    private static final int VERTICAL_TEXT_TOP = 17;
    private static final int VERTICAL_TEXT_MAX_LENGTH =
            SIDEBAR_LABEL_BOTTOM - 2 - VERTICAL_TEXT_TOP;

    private static final int QUICK_SLOT_X = 6;
    private static final int QUICK_SLOT_Y = 111;
    private static final int QUICK_SLOT_SIZE = 18;
    private static final int QUICK_ITEM_X = 7;
    private static final int QUICK_ITEM_Y = 112;
    private static final int QUICK_ITEM_SIZE = 16;

    private static final int LABEL_COLOR = 0x404040;
    private static final int BUTTON_TEXT_COLOR = 0xFFFFFF;
    private static final int BUTTON_BORDER = 0xFF000000;
    private static final int BUTTON_BG = 0xFFC6C6C6;
    private static final int BUTTON_BG_HOVER = 0xFFB8D0F4;
    private static final int BUTTON_HIGHLIGHT = 0xFFFFFFFF;
    private static final int BUTTON_SHADOW = 0xFF555555;
    private static final int SLOT_HOVER = 0x80FFFFFF;
    private static final int FAVORITE_BG_ACTIVE = 0xFFFFE08A;
    private static final int CATALOG_TEXT_LIGHT = 0xFFFFFFFF;
    private static final int CATALOG_HOVER = 0x40FFFFFF;
    private static final int SEARCH_TEXT_COLOR = 0xFFFFFFFF;
    private static final int SEARCH_PLACEHOLDER_COLOR = 0xFFDCDCDC;

    private static final ResourceLocation SCROLLER_SPRITE = ResourceLocation.withDefaultNamespace(
            "container/creative_inventory/scroller"
    );
    private static final ResourceLocation SCROLLER_DISABLED_SPRITE = ResourceLocation.withDefaultNamespace(
            "container/creative_inventory/scroller_disabled"
    );
    private static final int TAB_WIDTH = 26;
    private static final int TAB_HEIGHT = 32;

    private static final ResourceLocation[] SELECTED_TOP_TABS = selectedTabSprites("top");
    private static final ResourceLocation[] SELECTED_BOTTOM_TABS = selectedTabSprites("bottom");

    private final ModularUI modularUI;
    private final KuayueCreativeTab tab;
    private final KuayueCreativeScreenState state;
    private final BlueprintPreviewController preview;
    @Nullable
    private final CreativeModeInventoryScreen.ItemPickerMenu menu;
    private final int panelLeft;
    private final int panelTop;

    private String titleText = "";
    private String modeButtonLabel = "";
    private String sidebarLabelText = "";
    @Nullable
    private Component chinName;
    @Nullable
    private Component chinDescription;
    @Nullable
    private Rect modeButtonRect;
    @Nullable
    private Rect catalogButtonRect;
    @Nullable
    private Rect favoriteButtonRect;
    private String catalogButtonLabel = "";
    @Nullable
    private Rect prevPageButtonRect;
    @Nullable
    private Rect nextPageButtonRect;
    @Nullable
    private Rect blueprintSwitchRect;
    private String blueprintSwitchLabel = "";
    private List<String> blueprintPaths = List.of();
    private int blueprintIndex;
    @Nullable
    private String blueprintPageKey;
    @Nullable
    private SchematicQuickItem quickItem;
    @Nullable
    private PendingQuickClick pendingQuickClick;
    private boolean quickSlotLocked;
    private final ItemStack lockedQuickItem = new ItemStack(Items.BARRIER);
    private final Set<String> expandedSections = new LinkedHashSet<>();
    private final Map<String, Integer> sectionPageOffsets = new HashMap<>();
    private final CatalogBlueprintThumbnails catalogThumbnails = new CatalogBlueprintThumbnails();
    private String searchQuery = "";
    private boolean searchFocused;
    private int catalogScroll;
    private int catalogMaxScroll;
    private int consumedMouseButtons;
    private boolean disposed;

    private KuayueCreativeTabUi(
            KuayueCreativeTab tab,
            CreativeModeInventoryScreen screen,
            CreativeModeInventoryScreen.ItemPickerMenu menu,
            int panelLeft,
            int panelTop,
            @Nullable CreativeTabsScreenPage page,
            KuayueCreativeScreenState state
    ) {
        this.tab = tab;
        this.state = state;
        this.menu = menu;
        this.panelLeft = panelLeft;
        this.panelTop = panelTop;

        UIElement root = new UIElement();
        root.layout(l -> l.widthPercent(100).heightPercent(100));

        PanelElement panel = new PanelElement();
        panel.layout(l -> l
                .positionType(TaffyPosition.ABSOLUTE)
                .left(panelLeft - MAIN_PANEL_LEFT)
                .top(panelTop)
                .width(TEXTURE_WIDTH)
                .height(PANEL_HEIGHT));
        root.addChild(panel);

        // Lattice's preview widget and its overlay are added to the screen on top of the panel
        // once the panel widget is mounted.
        preview = new BlueprintPreviewController(
                panelLeft + PREVIEW_LEFT,
                panelTop + PREVIEW_TOP,
                PREVIEW_WIDTH,
                PREVIEW_HEIGHT,
                this::handlePickedBlock,
                this::handlePreviewBlankClick
        );
        preview.setOverlayRenderer(this::renderBlueprintSwitchOverlay);

        // Re-draw the selected tab button after the panel, so its overlap with the panel edge
        // looks like the vanilla screen and sits below slot items and tooltips. The element is
        // added to the root (not the panel) because it extends outside the panel bounds.
        if (page != null && page.getVisibleTabs().contains(tab)) {
            boolean top = page.isTop(tab);
            int column = page.getColumn(tab);
            int tabX = 27 * column;
            if (tab.isAlignedRight()) {
                tabX = PANEL_WIDTH - 27 * (7 - column) + 1;
            }
            final int tabScreenX = panelLeft + tabX;
            final int tabScreenY = panelTop - (top ? 28 : -(PANEL_HEIGHT - 4));
            SelectedTabElement selectedTab = new SelectedTabElement(tab, top, column);
            selectedTab.layout(l -> l
                    .positionType(TaffyPosition.ABSOLUTE)
                    .left(tabScreenX)
                    .top(tabScreenY)
                    .width(TAB_WIDTH)
                    .height(TAB_HEIGHT));
            root.addChild(selectedTab);
        }

        expandInitialSection();
        refreshSelection();
        syncMenuItems();

        ModularUI modularUI = ModularUI.of(UI.of(root), Minecraft.getInstance().player);
        modularUI.setAllowDebugMode(false);
        // Only bind the menu to this ModularUI; do not publish it to the menu holder, so the
        // vanilla creative screen keeps its own slot hit testing and slot rendering.
        modularUI.setMenu(menu);
        modularUI.setScreenAndInit(screen);
        this.modularUI = modularUI;
    }

    /**
     * Builds and initializes the LDLib2 UI for one KuaYue creative tab.
     *
     * @param tab       the selected KuaYue tab
     * @param screen    the creative inventory screen owning this UI
     * @param menu      the creative item picker menu
     * @param panelLeft panel origin X in screen coordinates (the screen's {@code leftPos})
     * @param panelTop  panel origin Y in screen coordinates (the screen's {@code topPos})
     * @param page      the creative tab page containing the selected tab, or {@code null}
     * @param state     live scroll, view mode, and section/page selection state owned by the
     *                  screen
     * @return the initialized UI wrapper
     */
    public static KuayueCreativeTabUi create(
            KuayueCreativeTab tab,
            CreativeModeInventoryScreen screen,
            CreativeModeInventoryScreen.ItemPickerMenu menu,
            int panelLeft,
            int panelTop,
            @Nullable CreativeTabsScreenPage page,
            KuayueCreativeScreenState state
    ) {
        return new KuayueCreativeTabUi(tab, screen, menu, panelLeft, panelTop, page, state);
    }

    /** Returns the screen widget that renders and receives events for this UI. */
    public ModularUI.ModularUIWidget widget() {
        return modularUI.getWidget();
    }

    /**
     * Mounts the Lattice preview widget and its overlay on the screen. Must be called after
     * {@link #widget()} has been added to the screen so the preview renders above the panel.
     */
    public void attachScreenWidgets(KuayueCreativePreviewHost host) {
        preview.attach(host);
    }

    /** Rebuilds the Lattice preview if it was closed by a client level change. */
    public void beforeRender() {
        preview.beforeRender();
        applyPendingQuickClick();
    }

    private void applyPendingQuickClick() {
        PendingQuickClick pending = pendingQuickClick;
        if (pending == null) {
            return;
        }
        if (disposed || state.kuayueos$catalogView() || pending.isExpired()) {
            pendingQuickClick = null;
            return;
        }
        SchematicQuickItem item = quickItem;
        if (item == null || !item.matches(pending.key()) || menu == null) {
            pendingQuickClick = null;
            return;
        }
        ItemStack reference = item.cachedStack();
        if (reference == null || reference.isEmpty()) {
            return;
        }
        // Only replay the click when the cursor is still what the player had when clicking;
        // otherwise the delayed response would alter an item picked up in the meantime.
        if (!ItemStack.matches(menu.getCarried(), pending.expectedCarried())) {
            pendingQuickClick = null;
            return;
        }
        pendingQuickClick = null;
        applyQuickSlotReference(reference, pending.button(), pending.shift());
    }

    /** Draws hover tooltips for the panel controls, the quick-acquire slot and the chin. */
    public void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (disposed) {
            return;
        }
        int relX = mouseX - (panelLeft - MAIN_PANEL_LEFT);
        int relY = mouseY - panelTop;
        Font font = Minecraft.getInstance().font;
        if (state.kuayueos$catalogView()) {
            renderCatalogTooltip(graphics, font, relX, relY, mouseX, mouseY);
            return;
        }
        if (favoriteButtonRect != null && favoriteButtonRect.contains(relX, relY)) {
            Page page = currentPage(currentSection());
            if (page != null) {
                boolean favorite = CatalogFavorites.isFavorite(page.getPackId(), page.getParcelId());
                graphics.renderTooltip(
                        font,
                        Component.translatable(favorite
                                ? "gui.kuayue.creative_tab.favorite_remove"
                                : "gui.kuayue.creative_tab.favorite_add"),
                        mouseX,
                        mouseY
                );
            }
            return;
        }
        if (catalogButtonRect != null && catalogButtonRect.contains(relX, relY)) {
            graphics.renderTooltip(
                    font,
                    Component.translatable("gui.kuayue.creative_tab.open_catalog.tooltip"),
                    mouseX,
                    mouseY
            );
            return;
        }
        if (modeButtonRect != null && modeButtonRect.contains(relX, relY)) {
            Component tooltip = Component.translatable(state.kuayueos$blueprintView()
                    ? "gui.kuayue.creative_tab.show_items.tooltip"
                    : "gui.kuayue.creative_tab.show_blueprint.tooltip");
            graphics.renderTooltip(font, tooltip, mouseX, mouseY);
            return;
        }
        if (prevPageButtonRect != null && prevPageButtonRect.contains(relX, relY)) {
            graphics.renderTooltip(
                    font,
                    Component.translatable("gui.kuayue.creative_tab.prev_page"),
                    mouseX,
                    mouseY
            );
            return;
        }
        if (nextPageButtonRect != null && nextPageButtonRect.contains(relX, relY)) {
            graphics.renderTooltip(
                    font,
                    Component.translatable("gui.kuayue.creative_tab.next_page"),
                    mouseX,
                    mouseY
            );
            return;
        }
        if (blueprintSwitchRect != null && blueprintSwitchRect.contains(relX, relY)) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.kuayue.creative_tab.switch_blueprint")
                    .withStyle(ChatFormatting.WHITE));
            if (blueprintIndex >= 0 && blueprintIndex < blueprintPaths.size()) {
                lines.add(Component.literal(blueprintPaths.get(blueprintIndex))
                        .withStyle(ChatFormatting.GRAY));
            }
            graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
            return;
        }
        if (insideQuickSlot(relX, relY)) {
            if (quickSlotLocked) {
                graphics.renderTooltip(
                        font,
                        Component.translatable("gui.kuayue.creative_tab.no_blueprint"),
                        mouseX,
                        mouseY
                );
                return;
            }
            ItemStack stack = quickItem == null ? null : quickItem.cachedStack();
            if (stack != null && !stack.isEmpty()) {
                Minecraft minecraft = Minecraft.getInstance();
                List<Component> lines = new ArrayList<>(stack.getTooltipLines(
                        Item.TooltipContext.of(minecraft.level),
                        minecraft.player,
                        TooltipFlag.Default.NORMAL
                ));
                lines.add(Component.translatable("gui.kuayue.creative_tab.quick_acquire")
                        .withStyle(ChatFormatting.GRAY));
                graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
            }
            return;
        }
        if (relX >= SIDEBAR_LABEL_LEFT
                && relX < SIDEBAR_LABEL_RIGHT
                && relY >= SIDEBAR_LABEL_TOP
                && relY < SIDEBAR_LABEL_BOTTOM) {
            List<Component> lines = new ArrayList<>();
            if (chinName != null) {
                lines.add(chinName.copy().withStyle(ChatFormatting.WHITE));
            }
            if (chinDescription != null) {
                lines.add(chinDescription.copy().withStyle(ChatFormatting.GRAY));
            }
            if (!lines.isEmpty()) {
                graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
            }
        }
    }

    /**
     * Routes a mouse click to the panel controls, the quick-acquire slot, and then the
     * blueprint preview. Consumed presses are remembered so the matching release is also
     * consumed instead of falling through to the vanilla container screen.
     *
     * @return {@code true} when the UI consumed the click
     */
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        boolean handled = handleMouseClicked(mouseX, mouseY, button);
        if (handled && button >= 0 && button < Integer.SIZE) {
            consumedMouseButtons |= 1 << button;
        }
        return handled;
    }

    private boolean handleMouseClicked(double mouseX, double mouseY, int button) {
        int relX = Mth.floor(mouseX) - (panelLeft - MAIN_PANEL_LEFT);
        int relY = Mth.floor(mouseY) - panelTop;
        if (relX < 0 || relY < 0 || relX >= TEXTURE_WIDTH || relY >= PANEL_HEIGHT) {
            return false;
        }
        if (state.kuayueos$catalogView()) {
            return handleCatalogClick(relX, relY, button);
        }
        if (favoriteButtonRect != null && favoriteButtonRect.contains(relX, relY)) {
            if (button == 0) {
                Page page = currentPage(currentSection());
                if (page != null) {
                    CatalogFavorites.toggle(page.getPackId(), page.getParcelId());
                }
            }
            return true;
        }
        if (catalogButtonRect != null && catalogButtonRect.contains(relX, relY)) {
            if (button == 0) {
                openCatalog();
            }
            return true;
        }
        if (modeButtonRect != null && modeButtonRect.contains(relX, relY)) {
            if (button == 0) {
                toggleView();
            }
            return true;
        }
        if (prevPageButtonRect != null && prevPageButtonRect.contains(relX, relY)) {
            if (button == 0) {
                stepPage(-1);
            }
            return true;
        }
        if (nextPageButtonRect != null && nextPageButtonRect.contains(relX, relY)) {
            if (button == 0) {
                stepPage(1);
            }
            return true;
        }
        if (blueprintSwitchRect != null && blueprintSwitchRect.contains(relX, relY)) {
            if (button == 0) {
                cycleBlueprint();
            }
            return true;
        }
        if (insideQuickSlot(relX, relY)) {
            handleQuickSlotClick(button);
            return true;
        }
        return preview.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * Routes a mouse drag to the blueprint preview.
     *
     * @return {@code true} when the preview consumed the drag
     */
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return preview.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    /**
     * Routes a mouse release to the blueprint preview and consumes releases matching presses
     * this UI handled. Consuming the release prevents the vanilla container screen from
     * treating clicks on the custom panel/quick slot as an outside click and dropping the
     * carried stack.
     *
     * @return {@code true} when the UI consumed the release
     */
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        boolean previewHandled = preview.mouseReleased(mouseX, mouseY, button);
        if (button >= 0 && button < Integer.SIZE && (consumedMouseButtons & (1 << button)) != 0) {
            consumedMouseButtons &= ~(1 << button);
            return true;
        }
        return previewHandled;
    }

    /**
     * Routes a mouse wheel event to the blueprint preview first, then to the LDLib2 widget.
     *
     * @return {@code true} when the preview or an LDLib2 element consumed it
     */
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (state.kuayueos$catalogView()) {
            int relX = Mth.floor(mouseX) - (panelLeft - MAIN_PANEL_LEFT);
            int relY = Mth.floor(mouseY) - panelTop;
            if (insideCatalogCanvas(relX, relY)) {
                CatalogLayout layout = catalogLayout();
                int maxScroll = layout.maxScroll();
                if (maxScroll > 0) {
                    catalogScroll = Mth.clamp(
                            catalogScroll - (int) Math.round(scrollY * CATALOG_SCROLL_STEP),
                            0,
                            maxScroll
                    );
                }
                return true;
            }
            return false;
        }
        if (preview.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) {
            return true;
        }
        return modularUI.getWidget().mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /**
     * Routes a key press to the catalog search box or to the blueprint preview.
     *
     * @return {@code true} when the search box or preview consumed it (reset view on {@code R})
     */
    public boolean keyPressed(int keyCode) {
        if (state.kuayueos$catalogView()) {
            if (!searchFocused) {
                return false;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!searchQuery.isEmpty()) {
                    int start = searchQuery.offsetByCodePoints(searchQuery.length(), -1);
                    searchQuery = searchQuery.substring(0, start);
                    catalogScroll = 0;
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                return false;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                searchFocused = false;
                return true;
            }
            return true;
        }
        return preview.keyPressed(keyCode);
    }

    /**
     * Handles a typed character for the catalog search box.
     *
     * @return {@code true} when the search box consumed the character
     */
    public boolean charTyped(int codePoint, int modifiers) {
        if (!state.kuayueos$catalogView() || !searchFocused) {
            return false;
        }
        if (codePoint < 32 || codePoint == 127 || codePoint == 167) {
            return false;
        }
        if (searchQuery.length() >= MAX_QUERY_LENGTH) {
            return true;
        }
        searchQuery += Character.toString(codePoint);
        catalogScroll = 0;
        return true;
    }

    /** Releases resources owned by the UI. Safe to call more than once. */
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        pendingQuickClick = null;
        preview.dispose();
        catalogThumbnails.dispose();
    }

    private boolean insideQuickSlot(int relX, int relY) {
        return relX >= QUICK_SLOT_X
                && relX < QUICK_SLOT_X + QUICK_SLOT_SIZE
                && relY >= QUICK_SLOT_Y
                && relY < QUICK_SLOT_Y + QUICK_SLOT_SIZE;
    }

    /**
     * Mirrors the vanilla creative item slot interaction for the synthetic quick-acquire slot:
     * clicking takes a copy of the server-created schematic item, clicking with the same item
     * grows or shrinks the carried stack, shift-click takes the maximum stack, and middle-click
     * clones it. When the server response has not arrived yet, the click is replayed once the
     * server-created item stack becomes available.
     */
    private void handleQuickSlotClick(int button) {
        if (menu == null || quickSlotLocked || quickItem == null) {
            return;
        }
        boolean shift = Screen.hasShiftDown();
        ItemStack reference = quickItem.cachedStack();
        if (reference == null || reference.isEmpty()) {
            quickItem.request();
            SchematicQuickItem.Key key = quickItem.key();
            if (key != null) {
                pendingQuickClick = new PendingQuickClick(
                        key,
                        button,
                        shift,
                        menu.getCarried().copy(),
                        currentTick() + PENDING_QUICK_CLICK_TIMEOUT_TICKS
                );
            }
            return;
        }
        applyQuickSlotReference(reference, button, shift);
    }

    private void applyQuickSlotReference(ItemStack reference, int button, boolean shift) {
        if (menu == null || reference.isEmpty()) {
            return;
        }
        ItemStack carried = menu.getCarried();
        if (button == 2) {
            if (carried.isEmpty()) {
                setCreativeCarried(reference.copyWithCount(reference.getMaxStackSize()));
            }
            return;
        }
        if (button != 0 && button != 1) {
            return;
        }
        if (!carried.isEmpty() && ItemStack.isSameItemSameComponents(carried, reference)) {
            ItemStack updated = carried.copy();
            if (button == 0) {
                if (shift) {
                    updated.setCount(updated.getMaxStackSize());
                } else if (updated.getCount() < updated.getMaxStackSize()) {
                    updated.grow(1);
                }
            } else {
                updated.shrink(1);
            }
            setCreativeCarried(updated);
        } else if (carried.isEmpty()) {
            int count = shift ? reference.getMaxStackSize() : reference.getCount();
            setCreativeCarried(reference.copyWithCount(count));
        } else if (button == 0) {
            setCreativeCarried(ItemStack.EMPTY);
        } else {
            ItemStack updated = carried.copy();
            updated.shrink(1);
            setCreativeCarried(updated);
        }
    }

    private void cycleBlueprint() {
        Page page = currentPage(currentSection());
        if (page == null) {
            return;
        }
        int count = page.getSchematicPaths().size();
        if (count <= 1) {
            return;
        }
        blueprintIndex = Math.floorMod(blueprintIndex + 1, count);
        pendingQuickClick = null;
        refreshSelection();
    }

    /**
     * Draws the blueprint switch button in the bottom-right corner of the blueprint frame above
     * the Lattice preview widget (the panel background is rendered below the preview).
     */
    private void renderBlueprintSwitchOverlay(
            GuiGraphics graphics,
            int mouseX,
            int mouseY,
            float partialTick
    ) {
        Rect rect = blueprintSwitchRect;
        if (disposed || rect == null || state.kuayueos$catalogView()) {
            return;
        }
        int screenX = panelLeft - MAIN_PANEL_LEFT + rect.x();
        int screenY = panelTop + rect.y();
        boolean hovered = mouseX >= screenX
                && mouseX < screenX + rect.width()
                && mouseY >= screenY
                && mouseY < screenY + rect.height();
        drawButton(
                graphics,
                Minecraft.getInstance().font,
                screenX,
                screenY,
                rect.width(),
                rect.height(),
                blueprintSwitchLabel,
                hovered
        );
    }

    /**
     * Gives the block picked in the blueprint preview to the player by placing its item on the
     * creative menu's carried stack, mirroring the quick-acquire slot: shift-click fills a
     * stack, and clicking the same item already carried grows it.
     */
    private void handlePickedBlock(ItemStack picked) {
        if (menu == null || picked.isEmpty()) {
            return;
        }
        boolean shift = Screen.hasShiftDown();
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty() && ItemStack.isSameItemSameComponents(carried, picked)) {
            ItemStack updated = carried.copy();
            if (shift) {
                updated.setCount(updated.getMaxStackSize());
            } else if (updated.getCount() < updated.getMaxStackSize()) {
                updated.grow(1);
            }
            setCreativeCarried(updated);
            return;
        }
        ItemStack given = picked.copy();
        if (shift) {
            given.setCount(given.getMaxStackSize());
        }
        setCreativeCarried(given);
    }

    /**
     * Drops the item on the carried stack when the player clicks empty blueprint preview space.
     * This follows the vanilla creative inventory outside-click path: the client drops the stack
     * and sends the creative slot drop packet to the server so both sides stay in sync.
     */
    private void handlePreviewBlankClick(int button) {
        if (menu == null || button != 0 || menu.getCarried().isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.gameMode == null) {
            return;
        }
        ItemStack carried = menu.getCarried();
        minecraft.player.drop(carried, true);
        minecraft.gameMode.handleCreativeModeItemDrop(carried);
        setCreativeCarried(ItemStack.EMPTY);
    }

    /**
     * Updates the creative inventory cursor stack through the player's {@code inventoryMenu},
     * the same menu vanilla creative picker slots use. Cursor mutations stay client-side like
     * vanilla's creative item picker, and are committed to the server through the normal
     * vanilla creative slot packet when the stack is placed into an inventory slot or dropped.
     */
    private void setCreativeCarried(ItemStack stack) {
        if (menu == null) {
            return;
        }
        ItemStack carried = stack == null ? ItemStack.EMPTY : stack;
        menu.setCarried(carried);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.player.inventoryMenu.broadcastChanges();
        }
    }

    private static int currentTick() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player == null ? 0 : minecraft.player.tickCount;
    }

    private void expandInitialSection() {
        List<Section> sections = tab.getSections();
        if (!sections.isEmpty()) {
            int index = Mth.clamp(state.kuayueos$sectionIndex(), 0, sections.size() - 1);
            expandOnlySection(sections.get(index).getPackId());
        }
    }

    /** Expands the given section, collapsing every other section first. */
    private void expandOnlySection(String packId) {
        expandedSections.clear();
        expandedSections.add(packId);
    }

    private void openCatalog() {
        if (state.kuayueos$catalogView()) {
            return;
        }
        searchFocused = false;
        state.kuayueos$setCatalogView(true);
        refreshSelection();
    }

    private void openPage(int sectionIndex, int pageIndex) {
        Section target = sectionAt(sectionIndex);
        if (target != null) {
            expandOnlySection(target.getPackId());
        }
        state.kuayueos$setSectionIndex(sectionIndex);
        state.kuayueos$setPageIndex(pageIndex);
        state.kuayueos$setBlueprintView(true);
        state.kuayueos$setCatalogView(false);
        searchFocused = false;
        refreshSelection();
        syncMenuItems();
    }

    private void renderCatalogTooltip(
            GuiGraphics graphics,
            Font font,
            int relX,
            int relY,
            int mouseX,
            int mouseY
    ) {
        List<FavoriteTarget> favorites = favoriteTargets();
        for (int i = 0; i < favorites.size() && i < CatalogFavorites.MAX_FAVORITES; i++) {
            if (!favoriteSlotRect(i).contains(relX, relY)) {
                continue;
            }
            FavoriteTarget target = favorites.get(i);
            Section section = sectionAt(target.sectionIndex());
            List<Component> lines = new ArrayList<>();
            lines.add(pageName(target.page()).copy().withStyle(ChatFormatting.WHITE));
            if (section != null) {
                lines.add(sectionName(section).copy().withStyle(ChatFormatting.GRAY));
            }
            lines.add(Component.translatable("gui.kuayue.creative_tab.favorite_open")
                    .withStyle(ChatFormatting.GRAY));
            graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
            return;
        }
        if (!insideCatalogCanvas(relX, relY)) {
            return;
        }
        CatalogLayout layout = catalogLayout();
        int localX = relX - CATALOG_CANVAS_LEFT;
        int localY = relY - CATALOG_CANVAS_TOP + catalogScroll;
        CatalogRow row = layout.rowAt(localY);
        if (row == null) {
            return;
        }
        Section section = sectionAt(row.sectionIndex());
        if (section == null) {
            return;
        }
        int rowLocalY = localY - row.y();
        if (row.kind() == RowKind.COLLAPSED_SECTION) {
            graphics.renderTooltip(font, sectionName(section), mouseX, mouseY);
            return;
        }
        if (localX < EXPANDED_TITLE_WIDTH) {
            graphics.renderTooltip(font, sectionName(section), mouseX, mouseY);
            return;
        }
        SectionButtonLayout buttons = sectionButtonsLayout(section, row.visiblePages());
        for (SectionButton button : buttons.buttons()) {
            if (!button.rect().contains(localX, rowLocalY)) {
                continue;
            }
            Page page = section.getPage(button.pageIndex());
            if (page == null) {
                return;
            }
            if (button.favoriteRect().contains(localX, rowLocalY)) {
                boolean favorite = CatalogFavorites.isFavorite(page.getPackId(), page.getParcelId());
                graphics.renderTooltip(
                        font,
                        Component.translatable(favorite
                                ? "gui.kuayue.creative_tab.favorite_remove"
                                : "gui.kuayue.creative_tab.favorite_add"),
                        mouseX,
                        mouseY
                );
                return;
            }
            renderPageTooltip(graphics, font, page, mouseX, mouseY);
            return;
        }
    }

    private static void renderPageTooltip(
            GuiGraphics graphics,
            Font font,
            Page page,
            int mouseX,
            int mouseY
    ) {
        List<Component> lines = new ArrayList<>();
        lines.add(pageName(page).copy().withStyle(ChatFormatting.WHITE));
        Component description = translatedComponent(page.getDescriptionKey());
        if (description != null) {
            lines.add(description.copy().withStyle(ChatFormatting.GRAY));
        }
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private boolean handleCatalogClick(int relX, int relY, int button) {
        if (searchBoxRect().contains(relX, relY)) {
            searchFocused = true;
            return true;
        }
        List<FavoriteTarget> favorites = favoriteTargets();
        for (int i = 0; i < favorites.size() && i < CatalogFavorites.MAX_FAVORITES; i++) {
            if (!favoriteSlotRect(i).contains(relX, relY)) {
                continue;
            }
            searchFocused = false;
            if (button == 0) {
                FavoriteTarget target = favorites.get(i);
                openPage(target.sectionIndex(), target.pageIndex());
            }
            return true;
        }
        if (!insideCatalogCanvas(relX, relY)) {
            searchFocused = false;
            return false;
        }
        searchFocused = false;
        if (button != 0) {
            return true;
        }
        CatalogLayout layout = catalogLayout();
        int localX = relX - CATALOG_CANVAS_LEFT;
        int localY = relY - CATALOG_CANVAS_TOP + catalogScroll;
        CatalogRow row = layout.rowAt(localY);
        if (row == null) {
            return true;
        }
        Section section = sectionAt(row.sectionIndex());
        if (section == null) {
            return true;
        }
        if (row.kind() == RowKind.COLLAPSED_SECTION) {
            if (!isSearching()) {
                toggleSection(section.getPackId());
            }
            return true;
        }
        int rowLocalY = localY - row.y();
        if (localX < EXPANDED_TITLE_WIDTH) {
            if (!isSearching()) {
                toggleSection(section.getPackId());
            }
            return true;
        }
        SectionButtonLayout buttons = sectionButtonsLayout(section, row.visiblePages());
        if (buttons.leftArrow() != null
                && buttons.leftArrow().contains(localX, rowLocalY)) {
            sectionPageOffsets.put(section.getPackId(), Math.max(0, buttons.offset() - 1));
            return true;
        }
        if (buttons.rightArrow() != null
                && buttons.rightArrow().contains(localX, rowLocalY)) {
            sectionPageOffsets.put(
                    section.getPackId(),
                    Math.min(buttons.maxOffset(), buttons.offset() + 1)
            );
            return true;
        }
        for (SectionButton sectionButton : buttons.buttons()) {
            if (!sectionButton.rect().contains(localX, rowLocalY)) {
                continue;
            }
            Page page = section.getPage(sectionButton.pageIndex());
            if (page == null) {
                return true;
            }
            if (sectionButton.favoriteRect().contains(localX, rowLocalY)) {
                CatalogFavorites.toggle(page.getPackId(), page.getParcelId());
            } else {
                openPage(row.sectionIndex(), sectionButton.pageIndex());
            }
            return true;
        }
        return true;
    }

    private void toggleSection(String packId) {
        if (expandedSections.remove(packId)) {
            return;
        }
        expandOnlySection(packId);
    }

    private SectionButtonLayout sectionButtonsLayout(Section section, List<Integer> visiblePages) {
        int count = visiblePages.size();
        boolean paged = count > SECTION_BUTTON_CAPACITY;
        int maxOffset = Math.max(0, count - SECTION_BUTTON_CAPACITY);
        int offset = Mth.clamp(
                sectionPageOffsets.getOrDefault(section.getPackId(), 0),
                0,
                maxOffset
        );
        int shown = Math.min(SECTION_BUTTON_CAPACITY, Math.max(0, count - offset));
        int startX;
        Rect leftArrow = null;
        Rect rightArrow = null;
        if (paged) {
            leftArrow = new Rect(
                    SECTION_ARROW_LEFT_X,
                    SECTION_ARROW_Y,
                    SECTION_ARROW_WIDTH,
                    SECTION_ARROW_HEIGHT
            );
            rightArrow = new Rect(
                    SECTION_ARROW_RIGHT_X,
                    SECTION_ARROW_Y,
                    SECTION_ARROW_WIDTH,
                    SECTION_ARROW_HEIGHT
            );
            startX = SECTION_BUTTON_AREA_X + SECTION_ARROW_WIDTH + 1;
        } else {
            startX = SECTION_BUTTON_AREA_X;
        }
        List<SectionButton> buttons = new ArrayList<>();
        for (int i = 0; i < shown; i++) {
            int pageIndex = visiblePages.get(offset + i);
            int x = startX + i * (SECTION_BUTTON_WIDTH + SECTION_BUTTON_GAP);
            Rect rect = new Rect(x, SECTION_BUTTON_Y, SECTION_BUTTON_WIDTH, SECTION_BUTTON_HEIGHT);
            Rect favoriteRect = new Rect(
                    x + FAVORITE_OVERLAY_OFFSET_X,
                    SECTION_BUTTON_Y + FAVORITE_OVERLAY_OFFSET_Y,
                    FAVORITE_OVERLAY_SIZE,
                    FAVORITE_OVERLAY_SIZE
            );
            buttons.add(new SectionButton(rect, favoriteRect, pageIndex));
        }
        return new SectionButtonLayout(leftArrow, rightArrow, buttons, offset, maxOffset);
    }

    private static boolean insideCatalogCanvas(int relX, int relY) {
        return relX >= CATALOG_CANVAS_LEFT
                && relX < CATALOG_CANVAS_LEFT + CATALOG_CANVAS_WIDTH
                && relY >= CATALOG_CANVAS_TOP
                && relY < CATALOG_CANVAS_TOP + CATALOG_CANVAS_HEIGHT;
    }

    private static Rect searchBoxRect() {
        return new Rect(SEARCH_BOX_X, SEARCH_BOX_Y, SEARCH_BOX_WIDTH, SEARCH_BOX_HEIGHT);
    }

    private static Rect favoriteSlotRect(int index) {
        return new Rect(
                FAVORITE_SLOT_X,
                FAVORITE_SLOT_Y + index * FAVORITE_SLOT_PITCH,
                FAVORITE_SLOT_SIZE,
                FAVORITE_SLOT_SIZE
        );
    }

    private List<FavoriteTarget> favoriteTargets() {
        List<CatalogFavorites.Key> keys = CatalogFavorites.favorites();
        if (keys.isEmpty()) {
            return List.of();
        }
        List<FavoriteTarget> targets = new ArrayList<>();
        List<Section> sections = tab.getSections();
        for (CatalogFavorites.Key key : keys) {
            if (targets.size() >= CatalogFavorites.MAX_FAVORITES) {
                break;
            }
            for (int sectionIndex = 0; sectionIndex < sections.size(); sectionIndex++) {
                Section section = sections.get(sectionIndex);
                if (!section.getPackId().equals(key.packId())) {
                    continue;
                }
                List<Page> pages = section.getPages();
                for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
                    Page page = pages.get(pageIndex);
                    if (page.getParcelId().equals(key.parcelId())) {
                        targets.add(new FavoriteTarget(sectionIndex, pageIndex, page));
                        break;
                    }
                }
                break;
            }
        }
        return targets;
    }

    private static String favoriteLabel(Page page) {
        String name = pageName(page).getString();
        if (name.isEmpty()) {
            return "?";
        }
        return new String(Character.toChars(name.codePointAt(0))).toUpperCase(Locale.ROOT);
    }

    private boolean isSearching() {
        return !searchQuery.trim().isEmpty();
    }

    private static boolean matchesSearch(Page page, String normalizedQuery) {
        String candidate = (pageName(page).getString() + " " + page.getParcelId())
                .toLowerCase(Locale.ROOT);
        for (String token : normalizedQuery.split("\\s+")) {
            if (!token.isEmpty() && !candidate.contains(token)) {
                return false;
            }
        }
        return true;
    }

    private CatalogLayout catalogLayout() {
        List<CatalogRow> rows = new ArrayList<>();
        List<Section> sections = tab.getSections();
        String query = searchQuery.trim().toLowerCase(Locale.ROOT);
        boolean searching = !query.isEmpty();
        int y = 0;
        for (int sectionIndex = 0; sectionIndex < sections.size(); sectionIndex++) {
            Section section = sections.get(sectionIndex);
            List<Page> pages = section.getPages();
            List<Integer> visiblePages = new ArrayList<>();
            for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
                if (!searching || matchesSearch(pages.get(pageIndex), query)) {
                    visiblePages.add(pageIndex);
                }
            }
            if (searching && visiblePages.isEmpty()) {
                continue;
            }
            if (!rows.isEmpty()) {
                y += CATALOG_SECTION_GAP;
            }
            boolean expanded = searching || expandedSections.contains(section.getPackId());
            if (expanded) {
                rows.add(new CatalogRow(
                        RowKind.EXPANDED_SECTION,
                        sectionIndex,
                        y,
                        EXPANDED_SECTION_ROW_HEIGHT,
                        List.copyOf(visiblePages)
                ));
                y += EXPANDED_SECTION_ROW_HEIGHT;
            } else {
                rows.add(new CatalogRow(
                        RowKind.COLLAPSED_SECTION,
                        sectionIndex,
                        y,
                        COLLAPSED_SECTION_ROW_HEIGHT,
                        List.of()
                ));
                y += COLLAPSED_SECTION_ROW_HEIGHT;
            }
        }
        CatalogLayout layout = new CatalogLayout(rows, y);
        catalogMaxScroll = layout.maxScroll();
        catalogScroll = Mth.clamp(catalogScroll, 0, catalogMaxScroll);
        return layout;
    }

    @Nullable
    private Section sectionAt(int index) {
        List<Section> sections = tab.getSections();
        return index >= 0 && index < sections.size() ? sections.get(index) : null;
    }

    private void drawCatalog(
            GuiGraphics graphics,
            Font font,
            int x,
            int y,
            int relX,
            int relY,
            float partialTick
    ) {
        boolean showPlaceholder = searchQuery.isEmpty() && !searchFocused;
        String text = showPlaceholder
                ? truncate(
                        font,
                        Component.translatable("gui.kuayue.creative_tab.search_placeholder").getString(),
                        SEARCH_TEXT_WIDTH
                )
                : searchQuery;
        if (!showPlaceholder && font.width(text) > SEARCH_TEXT_WIDTH) {
            text = tailByWidth(font, text, SEARCH_TEXT_WIDTH);
        }
        graphics.drawString(
                font,
                text,
                x + SEARCH_TEXT_X,
                y + SEARCH_TEXT_Y,
                showPlaceholder ? SEARCH_PLACEHOLDER_COLOR : SEARCH_TEXT_COLOR,
                false
        );
        if (searchFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            int cursorX = x + SEARCH_TEXT_X + Math.min(font.width(text), SEARCH_TEXT_WIDTH);
            graphics.drawString(font, "_", cursorX, y + SEARCH_TEXT_Y, SEARCH_TEXT_COLOR, false);
        }

        List<FavoriteTarget> favorites = favoriteTargets();
        for (int i = 0; i < favorites.size() && i < CatalogFavorites.MAX_FAVORITES; i++) {
            Rect rect = favoriteSlotRect(i);
            drawButton(
                    graphics,
                    font,
                    x + rect.x(),
                    y + rect.y(),
                    rect.width(),
                    rect.height(),
                    favoriteLabel(favorites.get(i).page()),
                    rect.contains(relX, relY),
                    LABEL_COLOR
            );
        }

        CatalogLayout layout = catalogLayout();
        int canvasX = x + CATALOG_CANVAS_LEFT;
        int canvasY = y + CATALOG_CANVAS_TOP;
        graphics.enableScissor(
                canvasX,
                canvasY,
                canvasX + CATALOG_CANVAS_WIDTH,
                canvasY + CATALOG_CANVAS_HEIGHT
        );
        if (layout.rows().isEmpty()) {
            if (isSearching()) {
                String empty = Component.translatable("gui.kuayue.creative_tab.search_empty").getString();
                graphics.drawString(
                        font,
                        empty,
                        canvasX + (CATALOG_CANVAS_WIDTH - font.width(empty)) / 2,
                        canvasY + (CATALOG_CANVAS_HEIGHT - 8) / 2,
                        CATALOG_TEXT_LIGHT,
                        true
                );
            }
        } else {
            int localMouseX = relX - CATALOG_CANVAS_LEFT;
            int localMouseY = relY - CATALOG_CANVAS_TOP + catalogScroll;
            for (CatalogRow row : layout.rows()) {
                int rowY = canvasY + row.y() - catalogScroll;
                if (rowY + row.height() <= canvasY || rowY >= canvasY + CATALOG_CANVAS_HEIGHT) {
                    continue;
                }
                if (row.kind() == RowKind.EXPANDED_SECTION) {
                    drawExpandedSection(
                            graphics,
                            font,
                            canvasX,
                            rowY,
                            row,
                            localMouseX,
                            localMouseY,
                            partialTick
                    );
                } else {
                    drawCollapsedSection(graphics, font, canvasX, rowY, row.sectionIndex());
                }
            }
        }
        graphics.disableScissor();

        boolean scrollable = catalogMaxScroll > 0;
        ResourceLocation scroller = scrollable ? SCROLLER_SPRITE : SCROLLER_DISABLED_SPRITE;
        int thumbY = SCROLLBAR_Y;
        if (scrollable) {
            float offset = Mth.clamp((float) catalogScroll / (float) catalogMaxScroll, 0.0F, 1.0F);
            thumbY += Math.round((SCROLLBAR_HEIGHT - SCROLLBAR_THUMB_HEIGHT) * offset);
        }
        graphics.blitSprite(
                scroller,
                x + MAIN_PANEL_LEFT + SCROLLBAR_X,
                y + thumbY,
                SCROLLBAR_WIDTH,
                SCROLLBAR_THUMB_HEIGHT
        );
    }

    private void drawExpandedSection(
            GuiGraphics graphics,
            Font font,
            int rowX,
            int rowY,
            CatalogRow row,
            int localMouseX,
            int localMouseY,
            float partialTick
    ) {
        graphics.blit(
                KuayueCreativeTab.CATALOG_BACKGROUND,
                rowX,
                rowY,
                0,
                EXPANDED_SECTION_ROW_Y,
                CATALOG_CANVAS_WIDTH,
                EXPANDED_SECTION_ROW_HEIGHT
        );
        Section section = sectionAt(row.sectionIndex());
        if (section == null) {
            return;
        }
        String title = truncate(
                font,
                sectionName(section).getString(),
                EXPANDED_SECTION_ROW_HEIGHT - 6
        );
        graphics.pose().pushPose();
        graphics.pose().translate(rowX + 12, rowY + 3, 0.0F);
        graphics.pose().mulPose(new Quaternionf().rotationZ((float) (Math.PI / 2.0)));
        graphics.drawString(font, title, 0, 0, LABEL_COLOR, false);
        graphics.pose().popPose();

        SectionButtonLayout buttons = sectionButtonsLayout(section, row.visiblePages());
        int rowLocalMouseX = localMouseX;
        int rowLocalMouseY = localMouseY - row.y();
        if (buttons.leftArrow() != null && buttons.rightArrow() != null) {
            boolean canGoLeft = buttons.offset() > 0;
            boolean canGoRight = buttons.offset() < buttons.maxOffset();
            drawButton(
                    graphics,
                    font,
                    rowX + buttons.leftArrow().x(),
                    rowY + buttons.leftArrow().y(),
                    buttons.leftArrow().width(),
                    buttons.leftArrow().height(),
                    "<",
                    canGoLeft && buttons.leftArrow().contains(rowLocalMouseX, rowLocalMouseY),
                    canGoLeft ? LABEL_COLOR : BUTTON_SHADOW
            );
            drawButton(
                    graphics,
                    font,
                    rowX + buttons.rightArrow().x(),
                    rowY + buttons.rightArrow().y(),
                    buttons.rightArrow().width(),
                    buttons.rightArrow().height(),
                    ">",
                    canGoRight && buttons.rightArrow().contains(rowLocalMouseX, rowLocalMouseY),
                    canGoRight ? LABEL_COLOR : BUTTON_SHADOW
            );
        }
        for (SectionButton button : buttons.buttons()) {
            Page page = section.getPage(button.pageIndex());
            if (page == null) {
                continue;
            }
            boolean hovered = button.rect().contains(rowLocalMouseX, rowLocalMouseY);
            boolean favoriteHovered = button.favoriteRect().contains(rowLocalMouseX, rowLocalMouseY);
            drawPageButton(
                    graphics,
                    font,
                    rowX + button.rect().x(),
                    rowY + button.rect().y(),
                    page,
                    hovered,
                    favoriteHovered,
                    partialTick
            );
        }
    }

    private void drawCollapsedSection(
            GuiGraphics graphics,
            Font font,
            int rowX,
            int rowY,
            int sectionIndex
    ) {
        graphics.blit(
                KuayueCreativeTab.CATALOG_BACKGROUND,
                rowX,
                rowY,
                0,
                COLLAPSED_SECTION_ROW_Y,
                CATALOG_CANVAS_WIDTH,
                COLLAPSED_SECTION_ROW_HEIGHT
        );
        graphics.drawString(font, ">", rowX + 4, rowY + 4, LABEL_COLOR, false);
        Section section = sectionAt(sectionIndex);
        String title = section == null
                ? ""
                : truncate(font, sectionName(section).getString(), CATALOG_CANVAS_WIDTH - 20);
        graphics.drawString(font, title, rowX + 14, rowY + 4, LABEL_COLOR, false);
    }

    /**
     * Draws one model button inside an expanded section row without any button background: a
     * static blueprint preview of the page's primary schematic when the page has a blueprint,
     * otherwise the page name wrapped inside the button area.
     */
    private void drawPageButton(
            GuiGraphics graphics,
            Font font,
            int x,
            int y,
            Page page,
            boolean hovered,
            boolean favoriteHovered,
            float partialTick
    ) {
        boolean drewBlueprint = false;
        if (page.getPrimarySchematicPath().isPresent()) {
            int previewX = x + (SECTION_BUTTON_WIDTH - SECTION_BUTTON_PREVIEW_SIZE) / 2;
            int previewY = y + (SECTION_BUTTON_HEIGHT - SECTION_BUTTON_PREVIEW_SIZE) / 2;
            drewBlueprint = catalogThumbnails.render(
                    graphics,
                    page,
                    previewX,
                    previewY,
                    SECTION_BUTTON_PREVIEW_SIZE,
                    partialTick
            );
        }
        if (!drewBlueprint) {
            drawButtonName(
                    graphics,
                    font,
                    pageName(page).getString(),
                    x,
                    y,
                    SECTION_BUTTON_WIDTH,
                    SECTION_BUTTON_HEIGHT
            );
        }
        boolean favorite = CatalogFavorites.isFavorite(page.getPackId(), page.getParcelId());
        if (favorite || hovered) {
            drawFavoriteButton(
                    graphics,
                    font,
                    x + FAVORITE_OVERLAY_OFFSET_X,
                    y + FAVORITE_OVERLAY_OFFSET_Y,
                    FAVORITE_OVERLAY_SIZE,
                    favorite,
                    favoriteHovered
            );
        }
    }

    private static void drawButtonName(
            GuiGraphics graphics,
            Font font,
            String name,
            int x,
            int y,
            int width,
            int height
    ) {
        List<FormattedCharSequence> lines = font.split(
                Component.literal(name),
                Math.max(1, width - 4)
        );
        int lineCount = Math.min(lines.size(), 2);
        int startY = y + Math.max(1, (height - lineCount * 9) / 2);
        for (int i = 0; i < lineCount; i++) {
            var line = lines.get(i);
            graphics.drawString(
                    font,
                    line,
                    x + (width - font.width(line)) / 2,
                    startY + i * 9,
                    CATALOG_TEXT_LIGHT,
                    true
            );
        }
    }

    private static void drawFavoriteButton(
            GuiGraphics graphics,
            Font font,
            int x,
            int y,
            int size,
            boolean favorite,
            boolean hovered
    ) {
        int fill = hovered
                ? BUTTON_BG_HOVER
                : (favorite ? FAVORITE_BG_ACTIVE : BUTTON_BG);
        drawButtonBackground(graphics, x, y, size, size, fill);
        graphics.drawCenteredString(
                font,
                favorite ? "*" : "+",
                x + size / 2,
                y + (size - 8) / 2,
                LABEL_COLOR
        );
    }

    private static String tailByWidth(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        int start = 0;
        while (start < text.length() && font.width(text.substring(start)) > maxWidth) {
            start = text.offsetByCodePoints(start, 1);
        }
        return text.substring(start);
    }

    private void toggleView() {
        state.kuayueos$setBlueprintView(!state.kuayueos$blueprintView());
        refreshSelection();
    }

    private void stepPage(int delta) {
        Section section = currentSection();
        if (section == null) {
            return;
        }
        List<Page> pages = section.getPages();
        if (pages.size() <= 1) {
            return;
        }
        int current = Mth.clamp(state.kuayueos$pageIndex(), 0, pages.size() - 1);
        int next = Math.floorMod(current + delta, pages.size());
        state.kuayueos$setPageIndex(next);
        refreshSelection();
        syncMenuItems();
    }

    /** Replaces the creative picker items with the current page's items and resets scrolling. */
    private void syncMenuItems() {
        if (menu == null) {
            return;
        }
        Page page = currentPage(currentSection());
        menu.items.clear();
        if (page != null) {
            for (ItemStack stack : page.getItems()) {
                menu.items.add(stack.copy());
            }
        }
        state.kuayueos$resetScroll();
    }

    /**
     * Re-clamps the selected section/page and refreshes the title, control layout, chin label,
     * quick schematic item, menu items, and blueprint preview to match the selection.
     *
     * <p>Pages without a usable blueprint always fall back to the item grid view: the blueprint
     * view toggle is hidden and the item slots are shown instead of an empty blueprint canvas.</p>
     */
    private void refreshSelection() {
        Font font = Minecraft.getInstance().font;
        List<Section> sections = tab.getSections();
        Section section = currentSection();
        List<Page> pages = section == null ? List.of() : section.getPages();
        Page page = currentPage(section);
        String pageKey = page == null ? null : page.getPackId() + "\u0000" + page.getParcelId();
        if (!Objects.equals(blueprintPageKey, pageKey)) {
            blueprintPageKey = pageKey;
            blueprintIndex = 0;
            pendingQuickClick = null;
        }
        List<String> paths = page == null ? List.of() : page.getSchematicPaths();
        blueprintPaths = paths;
        if (!paths.isEmpty()) {
            if (blueprintIndex < 0 || blueprintIndex >= paths.size()) {
                blueprintIndex = Math.floorMod(blueprintIndex, paths.size());
            }
        } else {
            blueprintIndex = 0;
        }
        String selectedPath = paths.isEmpty() ? null : paths.get(blueprintIndex);
        StructureTemplate selectedBlueprint = page == null || selectedPath == null
                ? null
                : page.getSchematic(selectedPath).orElse(null);
        boolean hasBlueprint = selectedBlueprint != null;
        if (!hasBlueprint && state.kuayueos$blueprintView()) {
            state.kuayueos$setBlueprintView(false);
        }
        boolean blueprintView = state.kuayueos$blueprintView();
        boolean catalogView = state.kuayueos$catalogView();

        quickItem = page == null || selectedPath == null
                ? null
                : SchematicQuickItem.forPage(page, selectedPath);
        if (quickItem != null && !catalogView) {
            quickItem.request();
        }
        quickSlotLocked = !hasBlueprint;

        if (catalogView) {
            modeButtonLabel = "";
            modeButtonRect = null;
            catalogButtonLabel = "";
            catalogButtonRect = null;
            favoriteButtonRect = null;
            prevPageButtonRect = null;
            nextPageButtonRect = null;
            blueprintSwitchRect = null;
            blueprintSwitchLabel = "";
            titleText = truncate(
                    font,
                    tab.getDisplayName().getString(),
                    SEARCH_BOX_X - 4 - TITLE_TEXT_X
            );
            sidebarLabelText = "";
            chinName = null;
            chinDescription = null;
            preview.setActive(false);
            preview.setBlueprint(selectedBlueprint);
            return;
        }

        // Controls are anchored to the right edge: the current page's favorite button occupies
        // the rightmost slot, page navigation buttons sit immediately to its left, and the view
        // toggle and catalog button sit to the left of the page navigation so the navigation
        // buttons never move when the toggle appears or disappears on blueprint-less pages.
        boolean multiplePages = pages.size() > 1;
        int cursor = TITLE_CONTROLS_RIGHT;
        if (page != null) {
            int favoriteX = cursor - TITLE_FAVORITE_SIZE;
            favoriteButtonRect = new Rect(
                    favoriteX,
                    TITLE_BUTTON_Y,
                    TITLE_FAVORITE_SIZE,
                    TITLE_FAVORITE_SIZE
            );
            cursor = favoriteX - TITLE_BUTTON_GAP;
        } else {
            favoriteButtonRect = null;
        }
        if (multiplePages) {
            int nextX = cursor - TITLE_ARROW_WIDTH;
            int prevX = nextX - TITLE_ARROW_GAP - TITLE_ARROW_WIDTH;
            prevPageButtonRect = new Rect(prevX, TITLE_BUTTON_Y, TITLE_ARROW_WIDTH, TITLE_BUTTON_HEIGHT);
            nextPageButtonRect = new Rect(nextX, TITLE_BUTTON_Y, TITLE_ARROW_WIDTH, TITLE_BUTTON_HEIGHT);
            cursor = prevX - TITLE_BUTTON_GAP;
        } else {
            prevPageButtonRect = null;
            nextPageButtonRect = null;
        }
        if (hasBlueprint) {
            modeButtonLabel = Component.translatable(blueprintView
                    ? "gui.kuayue.creative_tab.show_items"
                    : "gui.kuayue.creative_tab.show_blueprint").getString();
            int toggleWidth = Math.max(24, font.width(modeButtonLabel) + 8);
            int toggleX = cursor - toggleWidth;
            modeButtonRect = new Rect(toggleX, TITLE_BUTTON_Y, toggleWidth, TITLE_BUTTON_HEIGHT);
            cursor = toggleX - TITLE_BUTTON_GAP;
        } else {
            modeButtonLabel = "";
            modeButtonRect = null;
        }
        if (!sections.isEmpty()) {
            catalogButtonLabel = Component.translatable("gui.kuayue.creative_tab.catalog").getString();
            int catalogWidth = Math.max(24, font.width(catalogButtonLabel) + 8);
            int catalogX = cursor - catalogWidth;
            catalogButtonRect = new Rect(catalogX, TITLE_BUTTON_Y, catalogWidth, TITLE_BUTTON_HEIGHT);
            cursor = catalogX - TITLE_BUTTON_GAP;
        } else {
            catalogButtonLabel = "";
            catalogButtonRect = null;
        }
        int titleRight = cursor;
        String rawTitle = (section == null ? tab.getDisplayName() : sectionName(section)).getString();
        titleText = truncate(font, rawTitle, titleRight - 4 - TITLE_TEXT_X);

        if (page == null) {
            chinName = Component.translatable("gui.kuayue.creative_tab.no_page");
            chinDescription = null;
            sidebarLabelText = truncate(font, chinName.getString(), VERTICAL_TEXT_MAX_LENGTH);
        } else {
            chinName = pageName(page);
            chinDescription = translatedComponent(page.getDescriptionKey());
            String label = chinName.getString();
            if (multiplePages) {
                int displayIndex = Mth.clamp(state.kuayueos$pageIndex(), 0, pages.size() - 1) + 1;
                label = label + " (" + displayIndex + "/" + pages.size() + ")";
            }
            sidebarLabelText = truncate(font, label, VERTICAL_TEXT_MAX_LENGTH);
        }

        blueprintSwitchRect = null;
        blueprintSwitchLabel = "";
        if (blueprintView && paths.size() > 1) {
            String label = (blueprintIndex + 1) + "/" + paths.size();
            int switchWidth = Math.max(18, font.width(label) + 8);
            int switchX = MAIN_PANEL_LEFT + PREVIEW_LEFT + PREVIEW_WIDTH
                    - BLUEPRINT_SWITCH_MARGIN - switchWidth;
            int switchY = PREVIEW_TOP + PREVIEW_HEIGHT
                    - BLUEPRINT_SWITCH_MARGIN - TITLE_BUTTON_HEIGHT;
            blueprintSwitchRect = new Rect(switchX, switchY, switchWidth, TITLE_BUTTON_HEIGHT);
            blueprintSwitchLabel = label;
        }
        preview.setActive(blueprintView);
        preview.setBlueprint(selectedBlueprint);
    }

    @Nullable
    private Section currentSection() {
        List<Section> sections = tab.getSections();
        if (sections.isEmpty()) {
            state.kuayueos$setSectionIndex(0);
            state.kuayueos$setPageIndex(0);
            return null;
        }
        int raw = state.kuayueos$sectionIndex();
        int index = Mth.clamp(raw, 0, sections.size() - 1);
        if (index != raw) {
            state.kuayueos$setSectionIndex(index);
        }
        return sections.get(index);
    }

    @Nullable
    private Page currentPage(@Nullable Section section) {
        if (section == null || section.getPages().isEmpty()) {
            state.kuayueos$setPageIndex(0);
            return null;
        }
        List<Page> pages = section.getPages();
        int raw = state.kuayueos$pageIndex();
        int index = Mth.clamp(raw, 0, pages.size() - 1);
        if (index != raw) {
            state.kuayueos$setPageIndex(index);
        }
        return pages.get(index);
    }

    /**
     * Resolves the section title following the same rule as the pack settings UI: the pack
     * display text for the current language, then the translated manifest name key, then the
     * pack ID.
     */
    private static Component sectionName(Section section) {
        String packId = section.getPackId();
        StartupPackSnapshot snapshot = KuaYuePackBootstrap.snapshot().orElse(null);
        if (snapshot == null) {
            return Component.literal(packId);
        }
        PackDisplayText displayText = snapshot.packDisplayText(packId);
        if (displayText != null) {
            String localized = displayText.name(currentLanguage());
            if (localized != null && !localized.isBlank()) {
                return Component.literal(localized);
            }
        }
        PackManifest manifest = snapshot.knownManifests().get(packId);
        if (manifest != null) {
            String translated = Component.translatable(manifest.nameKey()).getString();
            if (!manifest.nameKey().equals(translated)) {
                return Component.literal(translated);
            }
        }
        return Component.literal(packId);
    }

    /**
     * Resolves a page label from the parcel name key, falling back to the parcel ID when the
     * key has no translation.
     */
    private static Component pageName(Page page) {
        Component translated = translatedComponent(page.getNameKey());
        return translated != null ? translated : Component.literal(page.getParcelId());
    }

    @Nullable
    private static Component translatedComponent(@Nullable String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String translated = Component.translatable(key).getString();
        if (key.equals(translated)) {
            return null;
        }
        return Component.literal(translated);
    }

    private static String truncate(Font font, String text, int maxWidth) {
        if (maxWidth <= 0) {
            return "";
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int ellipsisWidth = font.width(ellipsis);
        if (ellipsisWidth >= maxWidth) {
            return font.plainSubstrByWidth(text, maxWidth);
        }
        return font.plainSubstrByWidth(text, maxWidth - ellipsisWidth) + ellipsis;
    }

    private static String currentLanguage() {
        var languageManager = Minecraft.getInstance().getLanguageManager();
        return languageManager == null ? "en_us" : languageManager.getSelected();
    }

    private static ResourceLocation[] selectedTabSprites(String row) {
        ResourceLocation[] sprites = new ResourceLocation[7];
        for (int i = 0; i < sprites.length; i++) {
            sprites[i] = ResourceLocation.withDefaultNamespace(
                    "container/creative_inventory/tab_" + row + "_selected_" + (i + 1)
            );
        }
        return sprites;
    }

    private static void drawButton(
            GuiGraphics graphics,
            Font font,
            int x,
            int y,
            int width,
            int height,
            String label,
            boolean hovered
    ) {
        drawButton(graphics, font, x, y, width, height, label, hovered, BUTTON_TEXT_COLOR);
    }

    private static void drawButton(
            GuiGraphics graphics,
            Font font,
            int x,
            int y,
            int width,
            int height,
            String label,
            boolean hovered,
            int textColor
    ) {
        drawButtonBackground(graphics, x, y, width, height, hovered ? BUTTON_BG_HOVER : BUTTON_BG);
        graphics.drawCenteredString(
                font,
                label,
                x + width / 2,
                y + (height - 8) / 2,
                textColor
        );
    }

    private static void drawButtonBackground(
            GuiGraphics graphics,
            int x,
            int y,
            int width,
            int height,
            int fill
    ) {
        graphics.fill(x, y, x + width, y + height, BUTTON_BORDER);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, fill);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, BUTTON_HIGHLIGHT);
        graphics.fill(x + 1, y + 1, x + 2, y + height - 1, BUTTON_HIGHLIGHT);
        graphics.fill(x + 1, y + height - 2, x + width - 1, y + height - 1, BUTTON_SHADOW);
        graphics.fill(x + width - 2, y + 1, x + width - 1, y + height - 1, BUTTON_SHADOW);
    }

    private enum RowKind {
        EXPANDED_SECTION,
        COLLAPSED_SECTION
    }

    private record CatalogRow(
            RowKind kind,
            int sectionIndex,
            int y,
            int height,
            List<Integer> visiblePages
    ) {
    }

    private record SectionButton(Rect rect, Rect favoriteRect, int pageIndex) {
    }

    private record SectionButtonLayout(
            @Nullable Rect leftArrow,
            @Nullable Rect rightArrow,
            List<SectionButton> buttons,
            int offset,
            int maxOffset
    ) {
    }

    private record CatalogLayout(List<CatalogRow> rows, int contentHeight) {

        int maxScroll() {
            return Math.max(0, contentHeight - CATALOG_CANVAS_HEIGHT);
        }

        @Nullable
        CatalogRow rowAt(int y) {
            for (CatalogRow row : rows) {
                if (y >= row.y() && y < row.y() + row.height()) {
                    return row;
                }
            }
            return null;
        }
    }

    private record FavoriteTarget(int sectionIndex, int pageIndex, Page page) {
    }

    private record PendingQuickClick(
            SchematicQuickItem.Key key,
            int button,
            boolean shift,
            ItemStack expectedCarried,
            int expiresAtTick
    ) {
        private boolean isExpired() {
            return currentTick() > expiresAtTick;
        }
    }

    private record Rect(int x, int y, int width, int height) {

        boolean contains(int px, int py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }
    }

    /** Panel background texture, text, controls, quick slot, and scrollbar. */
    private final class PanelElement extends UIElement {

        @Override
        public void drawBackgroundAdditional(GUIContext context) {
            GuiGraphics graphics = context.graphics;
            int x = Math.round(getContentX());
            int y = Math.round(getContentY());
            boolean catalogView = state.kuayueos$catalogView();
            boolean blueprintView = state.kuayueos$blueprintView();
            ResourceLocation background = catalogView
                    ? KuayueCreativeTab.CATALOG_BACKGROUND
                    : (blueprintView
                            ? KuayueCreativeTab.BLUEPRINT_BACKGROUND
                            : KuayueCreativeTab.ITEMS_BACKGROUND);
            graphics.blit(
                    background,
                    x,
                    y,
                    0,
                    0,
                    TEXTURE_WIDTH,
                    PANEL_HEIGHT
            );

            Font font = context.mc.font;
            int relX = context.mouseX - x;
            int relY = context.mouseY - y;

            graphics.drawString(
                    font,
                    titleText,
                    x + TITLE_TEXT_X,
                    y + TITLE_TEXT_Y,
                    LABEL_COLOR,
                    false
            );
            if (catalogButtonRect != null) {
                drawButton(
                        graphics,
                        font,
                        x + catalogButtonRect.x(),
                        y + catalogButtonRect.y(),
                        catalogButtonRect.width(),
                        catalogButtonRect.height(),
                        catalogButtonLabel,
                        catalogButtonRect.contains(relX, relY)
                );
            }
            if (modeButtonRect != null) {
                drawButton(
                        graphics,
                        font,
                        x + modeButtonRect.x(),
                        y + modeButtonRect.y(),
                        modeButtonRect.width(),
                        modeButtonRect.height(),
                        modeButtonLabel,
                        modeButtonRect.contains(relX, relY)
                );
            }
            if (prevPageButtonRect != null) {
                drawButton(
                        graphics,
                        font,
                        x + prevPageButtonRect.x(),
                        y + prevPageButtonRect.y(),
                        prevPageButtonRect.width(),
                        prevPageButtonRect.height(),
                        "<",
                        prevPageButtonRect.contains(relX, relY)
                );
            }
            if (nextPageButtonRect != null) {
                drawButton(
                        graphics,
                        font,
                        x + nextPageButtonRect.x(),
                        y + nextPageButtonRect.y(),
                        nextPageButtonRect.width(),
                        nextPageButtonRect.height(),
                        ">",
                        nextPageButtonRect.contains(relX, relY)
                );
            }
            if (favoriteButtonRect != null) {
                Page page = currentPage(currentSection());
                boolean favorite = page != null
                        && CatalogFavorites.isFavorite(page.getPackId(), page.getParcelId());
                drawFavoriteButton(
                        graphics,
                        font,
                        x + favoriteButtonRect.x(),
                        y + favoriteButtonRect.y(),
                        favoriteButtonRect.width(),
                        favorite,
                        favoriteButtonRect.contains(relX, relY)
                );
            }

            if (catalogView) {
                drawCatalog(graphics, font, x, y, relX, relY, context.partialTick);
                return;
            }

            if (!sidebarLabelText.isEmpty()) {
                graphics.pose().pushPose();
                graphics.pose().translate(x + VERTICAL_TEXT_X, y + VERTICAL_TEXT_TOP, 0.0F);
                graphics.pose().mulPose(new Quaternionf().rotationZ((float) (Math.PI / 2.0)));
                graphics.drawString(font, sidebarLabelText, 0, 0, LABEL_COLOR, false);
                graphics.pose().popPose();
            }

            ItemStack quick = quickSlotLocked
                    ? lockedQuickItem
                    : (quickItem == null ? null : quickItem.cachedStack());
            if (quick != null && !quick.isEmpty()) {
                int itemX = x + QUICK_ITEM_X;
                int itemY = y + QUICK_ITEM_Y;
                graphics.renderItem(quick, itemX, itemY);
                graphics.renderItemDecorations(font, quick, itemX, itemY);
                if (relX >= QUICK_ITEM_X
                        && relX < QUICK_ITEM_X + QUICK_ITEM_SIZE
                        && relY >= QUICK_ITEM_Y
                        && relY < QUICK_ITEM_Y + QUICK_ITEM_SIZE) {
                    graphics.fill(
                            itemX,
                            itemY,
                            itemX + QUICK_ITEM_SIZE,
                            itemY + QUICK_ITEM_SIZE,
                            SLOT_HOVER
                    );
                }
            }

            boolean scrollable = !blueprintView && state.kuayueos$scrollable();
            ResourceLocation scroller = scrollable ? SCROLLER_SPRITE : SCROLLER_DISABLED_SPRITE;
            int thumbY = SCROLLBAR_Y;
            if (scrollable) {
                float offset = Mth.clamp(state.kuayueos$scrollOffset(), 0.0F, 1.0F);
                thumbY += Math.round((SCROLLBAR_HEIGHT - SCROLLBAR_THUMB_HEIGHT) * offset);
            }
            graphics.blitSprite(
                    scroller,
                    x + MAIN_PANEL_LEFT + SCROLLBAR_X,
                    y + thumbY,
                    SCROLLBAR_WIDTH,
                    SCROLLBAR_THUMB_HEIGHT
            );
        }
    }

    /** Selected tab button drawn on top of the LDLib2 panel (mirrors vanilla rendering). */
    private static final class SelectedTabElement extends UIElement {

        private final CreativeModeTab tab;
        private final boolean top;
        private final int column;

        private SelectedTabElement(CreativeModeTab tab, boolean top, int column) {
            this.tab = tab;
            this.top = top;
            this.column = column;
        }

        @Override
        public void drawBackgroundAdditional(GUIContext context) {
            GuiGraphics graphics = context.graphics;
            int x = Math.round(getContentX());
            int y = Math.round(getContentY());
            ResourceLocation[] sprites = top ? SELECTED_TOP_TABS : SELECTED_BOTTOM_TABS;
            graphics.blitSprite(
                    sprites[Mth.clamp(column, 0, sprites.length - 1)],
                    x,
                    y,
                    TAB_WIDTH,
                    TAB_HEIGHT
            );
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 100.0F);
            ItemStack icon = tab.getIconItem();
            int iconX = x + 5;
            int iconY = y + 8 + (top ? 1 : -1);
            graphics.renderItem(icon, iconX, iconY);
            graphics.renderItemDecorations(context.mc.font, icon, iconX, iconY);
            graphics.pose().popPose();
        }
    }
}
