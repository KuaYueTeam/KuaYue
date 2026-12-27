package cn.kycraft.kuayue.content.creative_tab.mixin.client;

import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab;
import cn.kycraft.kuayue.content.creative_tab.client.KuayueCreativePreviewHost;
import cn.kycraft.kuayue.content.creative_tab.client.KuayueCreativeScreenState;
import cn.kycraft.kuayue.content.creative_tab.client.KuayueCreativeTabUi;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.ModelPreviewWidget;
import com.lowdragmc.lowdraglib2.core.mixins.accessor.SlotAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.gui.CreativeTabsScreenPage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

/**
 * Replaces the creative inventory panel for {@link KuayueCreativeTab} with an LDLib2-rendered
 * panel while keeping the vanilla creative slot pipeline for the actual item stacks.
 *
 * <p>The survival inventory tab and all other creative tabs are left untouched. Mixin priority
 * is lower than the default so panel geometry is updated before other {@code selectTab}
 * listeners (such as the creative filter buttons) read {@code leftPos}/{@code topPos}.</p>
 */
@Mixin(value = CreativeModeInventoryScreen.class, priority = 900)
public abstract class CreativeModeInventoryScreenMixin
        implements KuayueCreativeScreenState, KuayueCreativePreviewHost {

    @Unique
    private static final int kuayueos$VANILLA_PANEL_HEIGHT = 136;

    @Unique
    private static final int kuayueos$HIDDEN_SLOT_COORD = -10000;

    @Shadow
    @Nullable
    private EditBox searchBox;

    @Shadow
    private float scrollOffs;

    @Shadow
    private CreativeTabsScreenPage currentPage;

    @Shadow
    private boolean ignoreTextInput;

    @Shadow
    private static CreativeModeTab selectedTab;

    @Unique
    @Nullable
    private KuayueCreativeTabUi kuayueos$ui;

    @Unique
    @Nullable
    private Slot[] kuayueos$savedSlots;

    @Unique
    @Nullable
    private int[] kuayueos$savedSlotX;

    @Unique
    @Nullable
    private int[] kuayueos$savedSlotY;

    @Unique
    private boolean kuayueos$scrollDragging;

    @Unique
    @Nullable
    private CreativeModeTab kuayueos$lastKuayueTab;

    @Unique
    private int kuayueos$sectionIndex;

    @Unique
    private int kuayueos$pageIndex;

    @Unique
    private boolean kuayueos$blueprintView = true;

    @Unique
    private boolean kuayueos$catalogView = true;

    /**
     * Last selected section/page and view state of the Kuayue tab for the current client level.
     * Kept in memory only, so reopening the creative inventory or switching away from and back
     * to the tab restores the last opened page within the same play session, while a different
     * level (leaving/rejoining the save or game) starts fresh.
     */
    @Unique
    @Nullable
    private static java.lang.ref.WeakReference<Level> kuayueos$sessionLevel;

    @Unique
    private static int kuayueos$sessionSectionIndex;

    @Unique
    private static int kuayueos$sessionPageIndex;

    @Unique
    private static boolean kuayueos$sessionBlueprintView = true;

    @Unique
    private static boolean kuayueos$sessionCatalogView = true;

    @Unique
    @Nullable
    private ModelPreviewWidget kuayueos$previewWidget;

    @Unique
    @Nullable
    private Renderable kuayueos$previewOverlay;

    @Unique
    private AbstractContainerScreenAccessor kuayueos$screenAccess() {
        return (AbstractContainerScreenAccessor) (Object) this;
    }

    @Unique
    private ScreenAccessor kuayueos$widgetAccess() {
        return (ScreenAccessor) (Object) this;
    }

    @Unique
    private CreativeModeInventoryScreen kuayueos$screen() {
        return (CreativeModeInventoryScreen) (Object) this;
    }

    @Unique
    @Nullable
    private CreativeModeInventoryScreen.ItemPickerMenu kuayueos$pickerMenu() {
        return kuayueos$screen().getMenu();
    }

    @Override
    @Unique
    public float kuayueos$scrollOffset() {
        return scrollOffs;
    }

    @Override
    @Unique
    public boolean kuayueos$scrollable() {
        CreativeModeInventoryScreen.ItemPickerMenu menu = kuayueos$pickerMenu();
        return menu != null && menu.canScroll();
    }

    @Override
    @Unique
    public int kuayueos$sectionIndex() {
        return kuayueos$sectionIndex;
    }

    @Override
    @Unique
    public void kuayueos$setSectionIndex(int index) {
        kuayueos$sectionIndex = Math.max(0, index);
    }

    @Override
    @Unique
    public int kuayueos$pageIndex() {
        return kuayueos$pageIndex;
    }

    @Override
    @Unique
    public void kuayueos$setPageIndex(int index) {
        kuayueos$pageIndex = Math.max(0, index);
    }

    @Override
    @Unique
    public boolean kuayueos$blueprintView() {
        return kuayueos$blueprintView;
    }

    @Override
    @Unique
    public void kuayueos$setBlueprintView(boolean blueprintView) {
        if (kuayueos$blueprintView == blueprintView) {
            return;
        }
        kuayueos$blueprintView = blueprintView;
        CreativeModeInventoryScreen.ItemPickerMenu menu = kuayueos$pickerMenu();
        if (selectedTab instanceof KuayueCreativeTab && menu != null) {
            kuayueos$layoutSlots(menu, true);
        }
    }

    @Override
    @Unique
    public boolean kuayueos$catalogView() {
        return kuayueos$catalogView;
    }

    @Override
    @Unique
    public void kuayueos$setCatalogView(boolean catalogView) {
        if (kuayueos$catalogView == catalogView) {
            return;
        }
        kuayueos$catalogView = catalogView;
        CreativeModeInventoryScreen.ItemPickerMenu menu = kuayueos$pickerMenu();
        if (selectedTab instanceof KuayueCreativeTab && menu != null) {
            kuayueos$layoutSlots(menu, true);
        }
    }

    @Override
    @Unique
    public void kuayueos$resetScroll() {
        scrollOffs = 0.0F;
        CreativeModeInventoryScreen.ItemPickerMenu menu = kuayueos$pickerMenu();
        if (menu != null) {
            menu.scrollTo(0.0F);
        }
    }

    @Override
    @Unique
    public void kuayueos$setPreviewWidget(@Nullable ModelPreviewWidget widget) {
        if (kuayueos$previewWidget != null) {
            kuayueos$widgetAccess().kuayueos$removeWidget(kuayueos$previewWidget);
            kuayueos$previewWidget = null;
        }
        if (widget == null) {
            return;
        }
        // Keep the overlay above the preview widget in the renderables list.
        if (kuayueos$previewOverlay != null) {
            kuayueos$widgetAccess().kuayueos$getRenderables().remove(kuayueos$previewOverlay);
        }
        kuayueos$previewWidget = widget;
        kuayueos$widgetAccess().kuayueos$addRenderableWidget(widget);
        if (kuayueos$previewOverlay != null) {
            kuayueos$widgetAccess().kuayueos$addRenderableOnly(kuayueos$previewOverlay);
        }
    }

    @Override
    @Unique
    public void kuayueos$setPreviewOverlay(@Nullable Renderable overlay) {
        if (kuayueos$previewOverlay == overlay) {
            return;
        }
        if (kuayueos$previewOverlay != null) {
            kuayueos$widgetAccess().kuayueos$getRenderables().remove(kuayueos$previewOverlay);
            kuayueos$previewOverlay = null;
        }
        if (overlay != null) {
            kuayueos$previewOverlay = overlay;
            kuayueos$widgetAccess().kuayueos$addRenderableOnly(overlay);
        }
    }

    /**
     * Reserves the taller panel height before {@code super.init()} centers the window, so the
     * initial {@code leftPos}/{@code topPos} already match the Kuayue panel bounds.
     */
    @Inject(method = "init", at = @At("HEAD"))
    private void kuayueos$reservePanelHeight(CallbackInfo ci) {
        int panelHeight = selectedTab instanceof KuayueCreativeTab
                ? KuayueCreativeTabUi.PANEL_HEIGHT
                : kuayueos$VANILLA_PANEL_HEIGHT;
        kuayueos$screenAccess().kuayueos$setImageHeight(panelHeight);
    }

    @Inject(method = "selectTab", at = @At("TAIL"))
    private void kuayueos$onSelectedTabChanged(CreativeModeTab tab, CallbackInfo ci) {
        kuayueos$rebuildUi();
    }

    @Unique
    private void kuayueos$rebuildUi() {
        CreativeModeInventoryScreen screen = kuayueos$screen();
        AbstractContainerScreenAccessor access = kuayueos$screenAccess();
        CreativeModeInventoryScreen.ItemPickerMenu menu = kuayueos$pickerMenu();

        if (kuayueos$ui != null) {
            kuayueos$widgetAccess().kuayueos$removeWidget(kuayueos$ui.widget());
            kuayueos$ui.dispose();
            kuayueos$ui = null;
        }
        kuayueos$setPreviewWidget(null);
        kuayueos$setPreviewOverlay(null);
        kuayueos$scrollDragging = false;

        boolean kuayue = selectedTab instanceof KuayueCreativeTab;
        if (kuayue) {
            // Restore the last opened page when entering the KuaYue tab (new screen or coming
            // back from another tab), but keep the live selection across rebuilds of the same
            // tab (for example when the screen is resized).
            if (selectedTab != kuayueos$lastKuayueTab) {
                kuayueos$restoreSessionState();
            }
            kuayueos$lastKuayueTab = selectedTab;
        } else {
            if (kuayueos$lastKuayueTab != null) {
                kuayueos$saveSessionState();
            }
            kuayueos$lastKuayueTab = null;
        }
        int panelHeight = kuayue ? KuayueCreativeTabUi.PANEL_HEIGHT : kuayueos$VANILLA_PANEL_HEIGHT;
        int imageWidth = access.kuayueos$getImageWidth();
        int left = (screen.width - imageWidth) / 2;
        int top = (screen.height - panelHeight) / 2;

        access.kuayueos$setImageHeight(panelHeight);
        access.kuayueos$setLeftPos(left);
        access.kuayueos$setTopPos(top);

        if (menu != null) {
            kuayueos$layoutSlots(menu, kuayue);
        }
        kuayueos$positionAuxiliaryWidgets(screen, left, top, imageWidth);

        if (kuayue) {
            KuayueCreativeTab tab = (KuayueCreativeTab) selectedTab;
            KuayueCreativeTabUi ui = KuayueCreativeTabUi.create(
                    tab, screen, menu, left, top, currentPage, this
            );
            kuayueos$ui = ui;
            kuayueos$widgetAccess().kuayueos$addRenderableWidget(ui.widget());
            ui.attachScreenWidgets(this);
        }
    }

    /**
     * Moves the vanilla creative slots into the LDLib2 panel while a Kuayue tab is selected,
     * and restores their original coordinates when another tab is selected.
     */
    @Unique
    private void kuayueos$layoutSlots(CreativeModeInventoryScreen.ItemPickerMenu menu, boolean kuayue) {
        if (!kuayue) {
            kuayueos$restoreSlots();
            return;
        }
        if (kuayueos$savedSlots == null) {
            java.util.List<Slot> slots = menu.slots;
            int size = slots.size();
            kuayueos$savedSlots = slots.toArray(new Slot[0]);
            kuayueos$savedSlotX = new int[size];
            kuayueos$savedSlotY = new int[size];
            for (int i = 0; i < size; i++) {
                Slot slot = slots.get(i);
                if (slot instanceof SlotAccessor accessor) {
                    kuayueos$savedSlotX[i] = accessor.getX();
                    kuayueos$savedSlotY[i] = accessor.getY();
                }
            }
        }
        int gridSlots = KuayueCreativeTabUi.ROWS * KuayueCreativeTabUi.COLS;
        for (int i = 0; i < kuayueos$savedSlots.length; i++) {
            Slot slot = kuayueos$savedSlots[i];
            if (!(slot instanceof SlotAccessor accessor)) {
                continue;
            }
            if (i < gridSlots) {
                if (kuayueos$blueprintView || kuayueos$catalogView) {
                    accessor.setX(kuayueos$HIDDEN_SLOT_COORD);
                    accessor.setY(kuayueos$HIDDEN_SLOT_COORD);
                } else {
                    int row = i / KuayueCreativeTabUi.COLS;
                    int column = i % KuayueCreativeTabUi.COLS;
                    accessor.setX(KuayueCreativeTabUi.GRID_SLOT_X + column * KuayueCreativeTabUi.SLOT_PITCH);
                    accessor.setY(KuayueCreativeTabUi.GRID_SLOT_Y + row * KuayueCreativeTabUi.SLOT_PITCH);
                }
            } else if (i < gridSlots + KuayueCreativeTabUi.COLS) {
                int column = i - gridSlots;
                accessor.setX(KuayueCreativeTabUi.GRID_SLOT_X + column * KuayueCreativeTabUi.SLOT_PITCH);
                accessor.setY(KuayueCreativeTabUi.HOTBAR_SLOT_Y);
            }
        }
    }

    @Unique
    private void kuayueos$restoreSlots() {
        if (kuayueos$savedSlots == null) {
            return;
        }
        for (int i = 0; i < kuayueos$savedSlots.length; i++) {
            Slot slot = kuayueos$savedSlots[i];
            if (slot instanceof SlotAccessor accessor) {
                accessor.setX(kuayueos$savedSlotX[i]);
                accessor.setY(kuayueos$savedSlotY[i]);
            }
        }
        kuayueos$savedSlots = null;
        kuayueos$savedSlotX = null;
        kuayueos$savedSlotY = null;
    }

    /**
     * Keeps the creative page buttons and the (hidden) search box aligned with the current
     * panel origin after the panel height changes.
     */
    @Unique
    private void kuayueos$positionAuxiliaryWidgets(
            CreativeModeInventoryScreen screen,
            int left,
            int top,
            int imageWidth
    ) {
        for (var child : screen.children()) {
            if (!(child instanceof AbstractWidget widget)
                    || widget.getWidth() != 20
                    || widget.getHeight() != 20) {
                continue;
            }
            String message = widget.getMessage().getString();
            if ("<".equals(message)) {
                widget.setX(left);
                widget.setY(top - 50);
            } else if (">".equals(message)) {
                widget.setX(left + imageWidth - 20);
                widget.setY(top - 50);
            }
        }
        if (searchBox != null) {
            searchBox.setY(top + 6);
            if (selectedTab.hasSearchBar()) {
                searchBox.setX(left + 82 + 89 - searchBox.getWidth());
            } else {
                searchBox.setX(left + 82);
            }
        }
    }

    /**
     * The vanilla scrollbar hit box overlaps the blueprint preview and item area of the taller
     * Kuayue panel, so it must not swallow clicks there.
     */
    @Inject(method = "insideScrollbar", at = @At("HEAD"), cancellable = true)
    private void kuayueos$disableVanillaScrollbar(double mouseX, double mouseY, CallbackInfoReturnable<Boolean> cir) {
        if (selectedTab instanceof KuayueCreativeTab) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void kuayueos$beforeRender(
            GuiGraphics graphics,
            int mouseX,
            int mouseY,
            float partialTick,
            CallbackInfo ci
    ) {
        KuayueCreativeTabUi ui = kuayueos$ui;
        if (ui != null) {
            ui.beforeRender();
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void kuayueos$renderTooltips(
            GuiGraphics graphics,
            int mouseX,
            int mouseY,
            float partialTick,
            CallbackInfo ci
    ) {
        KuayueCreativeTabUi ui = kuayueos$ui;
        if (ui != null && selectedTab instanceof KuayueCreativeTab) {
            ui.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void kuayueos$handleKeyPressed(
            int keyCode,
            int scanCode,
            int modifiers,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(selectedTab instanceof KuayueCreativeTab)) {
            return;
        }
        ignoreTextInput = false;
        // Do not steal keys (such as R) while the search box is consuming text input.
        if (searchBox != null && searchBox.isFocused() && searchBox.isVisible() && keyCode != 256) {
            return;
        }
        KuayueCreativeTabUi ui = kuayueos$ui;
        if (ui != null && ui.keyPressed(keyCode)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void kuayueos$handleCharTyped(
            char codePoint,
            int modifiers,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(selectedTab instanceof KuayueCreativeTab)) {
            return;
        }
        KuayueCreativeTabUi ui = kuayueos$ui;
        if (ui != null && ui.charTyped(codePoint, modifiers)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void kuayueos$scrollKuayueTab(
            double mouseX,
            double mouseY,
            double scrollX,
            double scrollY,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(selectedTab instanceof KuayueCreativeTab)) {
            return;
        }
        KuayueCreativeTabUi ui = kuayueos$ui;
        if (ui != null && ui.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) {
            cir.setReturnValue(true);
            return;
        }
        if (kuayueos$blueprintView || kuayueos$catalogView) {
            cir.setReturnValue(false);
            return;
        }
        cir.setReturnValue(kuayueos$scrollRowsBy(scrollY));
    }

    @Unique
    private boolean kuayueos$scrollRowsBy(double scrollY) {
        CreativeModeInventoryScreen.ItemPickerMenu menu = kuayueos$pickerMenu();
        if (menu == null || !menu.canScroll()) {
            return false;
        }
        int rows = Mth.ceil(menu.items.size() / 9f) - KuayueCreativeTabUi.ROWS;
        if (rows <= 0) {
            return false;
        }
        scrollOffs = Mth.clamp(scrollOffs - (float) (scrollY / (double) rows), 0.0F, 1.0F);
        menu.scrollTo(scrollOffs);
        return true;
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void kuayueos$handleMouseClicked(
            double mouseX,
            double mouseY,
            int button,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(selectedTab instanceof KuayueCreativeTab)) {
            return;
        }
        KuayueCreativeTabUi ui = kuayueos$ui;
        if (ui != null && ui.mouseClicked(mouseX, mouseY, button)) {
            if (searchBox != null) {
                searchBox.setFocused(false);
            }
            cir.setReturnValue(true);
            return;
        }
        if (button != 0
                || kuayueos$blueprintView
                || kuayueos$catalogView
                || !kuayueos$insideKuayueScrollbar(mouseX, mouseY)) {
            return;
        }
        CreativeModeInventoryScreen.ItemPickerMenu menu = kuayueos$pickerMenu();
        if (menu != null && menu.canScroll()) {
            kuayueos$scrollDragging = true;
            kuayueos$scrollFromMouse(mouseY);
        }
        cir.setReturnValue(true);
    }

    @Unique
    private boolean kuayueos$insideKuayueScrollbar(double mouseX, double mouseY) {
        AbstractContainerScreenAccessor access = kuayueos$screenAccess();
        int x = access.kuayueos$getLeftPos() + KuayueCreativeTabUi.SCROLLBAR_X - 1;
        int y = access.kuayueos$getTopPos() + KuayueCreativeTabUi.SCROLLBAR_Y;
        return mouseX >= (double) x
                && mouseX < (double) (x + KuayueCreativeTabUi.SCROLLBAR_WIDTH + 2)
                && mouseY >= (double) y
                && mouseY < (double) (y + KuayueCreativeTabUi.SCROLLBAR_HEIGHT);
    }

    @Unique
    private void kuayueos$scrollFromMouse(double mouseY) {
        CreativeModeInventoryScreen.ItemPickerMenu menu = kuayueos$pickerMenu();
        if (menu == null || !menu.canScroll()) {
            return;
        }
        int top = kuayueos$screenAccess().kuayueos$getTopPos() + KuayueCreativeTabUi.SCROLLBAR_Y;
        float offset = (float) (
                (mouseY - top - 7.5F) / (KuayueCreativeTabUi.SCROLLBAR_HEIGHT - 15.0F)
        );
        scrollOffs = Mth.clamp(offset, 0.0F, 1.0F);
        menu.scrollTo(scrollOffs);
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void kuayueos$handleMouseDragged(
            double mouseX,
            double mouseY,
            int button,
            double dragX,
            double dragY,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (selectedTab instanceof KuayueCreativeTab) {
            KuayueCreativeTabUi ui = kuayueos$ui;
            if (ui != null && ui.mouseDragged(mouseX, mouseY, button, dragX, dragY)) {
                cir.setReturnValue(true);
                return;
            }
        }
        if (!kuayueos$scrollDragging) {
            return;
        }
        if (button == 0 && selectedTab instanceof KuayueCreativeTab) {
            kuayueos$scrollFromMouse(mouseY);
        }
        cir.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void kuayueos$handleMouseReleased(
            double mouseX,
            double mouseY,
            int button,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (selectedTab instanceof KuayueCreativeTab) {
            KuayueCreativeTabUi ui = kuayueos$ui;
            if (ui != null && ui.mouseReleased(mouseX, mouseY, button)) {
                cir.setReturnValue(true);
                return;
            }
        }
        if (button == 0 && kuayueos$scrollDragging) {
            kuayueos$scrollDragging = false;
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "removed", at = @At("TAIL"))
    private void kuayueos$onRemoved(CallbackInfo ci) {
        if (kuayueos$lastKuayueTab != null) {
            kuayueos$saveSessionState();
        }
        if (kuayueos$ui != null) {
            kuayueos$ui.dispose();
            kuayueos$ui = null;
        }
        kuayueos$setPreviewWidget(null);
        kuayueos$setPreviewOverlay(null);
        kuayueos$scrollDragging = false;
    }

    @Unique
    private void kuayueos$restoreSessionState() {
        Level level = Minecraft.getInstance().level;
        Level sessionLevel = kuayueos$sessionLevel == null ? null : kuayueos$sessionLevel.get();
        if (level != sessionLevel) {
            kuayueos$sessionLevel = level == null ? null : new java.lang.ref.WeakReference<>(level);
            kuayueos$sessionSectionIndex = 0;
            kuayueos$sessionPageIndex = 0;
            kuayueos$sessionBlueprintView = true;
            kuayueos$sessionCatalogView = true;
        }
        kuayueos$sectionIndex = kuayueos$sessionSectionIndex;
        kuayueos$pageIndex = kuayueos$sessionPageIndex;
        kuayueos$blueprintView = kuayueos$sessionBlueprintView;
        kuayueos$catalogView = kuayueos$sessionCatalogView;
    }

    @Unique
    private void kuayueos$saveSessionState() {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        kuayueos$sessionLevel = new java.lang.ref.WeakReference<>(level);
        kuayueos$sessionSectionIndex = kuayueos$sectionIndex;
        kuayueos$sessionPageIndex = kuayueos$pageIndex;
        kuayueos$sessionBlueprintView = kuayueos$blueprintView;
        kuayueos$sessionCatalogView = kuayueos$catalogView;
    }
}
