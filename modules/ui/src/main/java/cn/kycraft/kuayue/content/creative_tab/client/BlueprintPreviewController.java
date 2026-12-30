package cn.kycraft.kuayue.content.creative_tab.client;

import cn.kycraft.lattice.create.client.model.CreateModelSources;
import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.ModelPreviewWidget;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.BlockHitResult;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nullable;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Drives the Lattice {@link GuiModelPreview}/{@link ModelPreviewWidget} shown inside the
 * creative tab's blueprint frame.
 *
 * <p>The preview control itself is Lattice's {@link ModelPreviewWidget}, backed by
 * {@link CreateModelSources#schematic(Level, StructureTemplate)}. This class only owns its
 * lifecycle and provides the same screen-level input hooks as Lattice's
 * {@code MinecraftModelPreviewScreen}: left-drag orbits, middle-drag pans, the mouse wheel
 * zooms, {@code R} resets the view, and a short left click picks a block and forwards the
 * picked block's item stack to the supplied handler. A short left click on empty preview space
 * invokes the blank-area handler instead. The initial zoom (and the zoom restored by {@code R})
 * is fitted to the blueprint's rendered block bounds so the model fills the viewport.</p>
 */
final class BlueprintPreviewController {

    private static final Logger LOGGER = LoggerFactory.getLogger(BlueprintPreviewController.class);

    /** Matches the default view and limits used by Lattice's model preview viewer. */
    private static final float DEFAULT_YAW = -.55f;
    private static final float DEFAULT_PITCH = .25f;
    private static final float DEFAULT_ZOOM = 1.0f;
    private static final float PITCH_LIMIT = 1.5f;
    private static final float MIN_ZOOM = .1f;
    private static final float MAX_ZOOM = 10.0f;
    private static final double CLICK_DRAG_THRESHOLD = 3.0;

    private final int x;
    private final int y;
    private final int width;
    private final int height;
    private final Overlay overlay;
    private final Consumer<ItemStack> blockPickHandler;
    private final IntConsumer blankClickListener;
    @Nullable
    private Renderable overlayRenderer;

    @Nullable
    private KuayueCreativePreviewHost host;
    @Nullable
    private StructureTemplate blueprint;
    @Nullable
    private GuiModelPreview preview;
    @Nullable
    private ModelPreviewWidget widget;
    private boolean failed;
    private boolean active = true;
    private float yaw = DEFAULT_YAW;
    private float pitch = DEFAULT_PITCH;
    private float zoom = DEFAULT_ZOOM;
    private float fitZoom = DEFAULT_ZOOM;
    private boolean fitZoomPending;
    private float panX;
    private float panY;
    private int dragButton = -1;
    private double dragDistance;

    BlueprintPreviewController(
            int x,
            int y,
            int width,
            int height,
            Consumer<ItemStack> blockPickHandler,
            IntConsumer blankClickListener
    ) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.blockPickHandler = blockPickHandler;
        this.blankClickListener = blankClickListener;
        this.overlay = new Overlay(this);
    }

    /**
     * Sets the schematic to preview. Passing the current schematic again is a no-op; passing a
     * different schematic releases the old preview and resets the camera.
     */
    void setBlueprint(@Nullable StructureTemplate template) {
        if (blueprint == template) {
            return;
        }
        blueprint = template;
        failed = false;
        dragButton = -1;
        dragDistance = 0;
        yaw = DEFAULT_YAW;
        pitch = DEFAULT_PITCH;
        zoom = DEFAULT_ZOOM;
        fitZoom = DEFAULT_ZOOM;
        fitZoomPending = template != null;
        panX = 0;
        panY = 0;
        rebuildPreview();
    }

    /**
     * Sets an extra renderer drawn on top of the preview widget and its hint overlay (for
     * controls such as the blueprint switch button that must sit above the model preview).
     *
     * @param renderer decorator renderer, or {@code null} to clear it
     */
    void setOverlayRenderer(@Nullable Renderable renderer) {
        this.overlayRenderer = renderer;
    }

    /**
     * Activates or deactivates the preview rendering and input hooks. While inactive the
     * preview widget and overlay are detached from the screen, but the preview itself is kept
     * alive so switching views does not reload the schematic.
     */
    void setActive(boolean active) {
        if (this.active == active) {
            return;
        }
        this.active = active;
        if (!active) {
            dragButton = -1;
            dragDistance = 0;
            if (host != null) {
                host.kuayueos$setPreviewWidget(null);
                host.kuayueos$setPreviewOverlay(null);
            }
            return;
        }
        if (host == null) {
            return;
        }
        host.kuayueos$setPreviewOverlay(overlay);
        if (blueprint != null
                && !failed
                && (widget == null || preview == null || preview.isClosed())) {
            rebuildPreview();
        } else if (widget != null) {
            host.kuayueos$setPreviewWidget(widget);
        }
    }

    /**
     * Mounts the current preview widget and overlay onto the screen. Must be called after the
     * LDLib2 panel widget has been added so the preview renders above the panel.
     */
    void attach(KuayueCreativePreviewHost host) {
        if (this.host != null) {
            this.host.kuayueos$setPreviewWidget(null);
            this.host.kuayueos$setPreviewOverlay(null);
        }
        this.host = host;
        if (!active) {
            return;
        }
        host.kuayueos$setPreviewOverlay(overlay);
        if (widget != null) {
            host.kuayueos$setPreviewWidget(widget);
        }
    }

    /**
     * Rebuilds a preview that Lattice closed because the client level changed. Called before
     * the screen renders its renderables so the widget list is not modified while iterating.
     */
    void beforeRender() {
        if (!active || blueprint == null || failed) {
            return;
        }
        if (preview == null || preview.isClosed()) {
            rebuildPreview();
        }
    }

    /** Releases the Lattice preview and detaches all screen-side widgets. */
    void dispose() {
        if (host != null) {
            host.kuayueos$setPreviewWidget(null);
            host.kuayueos$setPreviewOverlay(null);
            host = null;
        }
        releasePreview();
    }

    private void rebuildPreview() {
        releasePreview();
        if (blueprint == null) {
            return;
        }
        try {
            ModelPreviewWidget created = createPreviewWidget(blueprint);
            if (created != null && active && host != null) {
                host.kuayueos$setPreviewWidget(created);
            }
        } catch (RuntimeException failure) {
            LOGGER.warn("Unable to build blueprint preview", failure);
            failed = true;
            releasePreview();
        }
    }

    @Nullable
    private ModelPreviewWidget createPreviewWidget(StructureTemplate template) {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            failed = true;
            return null;
        }
        MinecraftModelSource source = CreateModelSources.schematic(level, template);
        GuiModelPreview created;
        try {
            if (fitZoomPending) {
                float aspect = (float) width / Math.max(1, height);
                fitZoom = Mth.clamp(
                        BlueprintPreviewFraming.fitZoom(source, aspect, DEFAULT_YAW, DEFAULT_PITCH),
                        MIN_ZOOM,
                        MAX_ZOOM
                );
                zoom = fitZoom;
                fitZoomPending = false;
            }
            created = new GuiModelPreview(source);
        } catch (RuntimeException failure) {
            try {
                source.close();
            } catch (RuntimeException ignored) {
                // Keep the construction failure as the reported cause.
            }
            throw failure;
        }
        created.setView(yaw, pitch, zoom, panX, panY);
        preview = created;
        widget = new ModelPreviewWidget(x, y, width, height, created);
        return widget;
    }

    private void releasePreview() {
        if (host != null) {
            host.kuayueos$setPreviewWidget(null);
        }
        ModelPreviewWidget oldWidget = widget;
        GuiModelPreview oldPreview = preview;
        widget = null;
        preview = null;
        try {
            if (oldWidget != null) {
                oldWidget.close();
            } else if (oldPreview != null) {
                oldPreview.close();
            }
        } catch (RuntimeException failure) {
            LOGGER.warn("Unable to close blueprint preview", failure);
        }
    }

    private boolean inside(double mouseX, double mouseY) {
        return width > 0
                && height > 0
                && mouseX >= x
                && mouseX < x + width
                && mouseY >= y
                && mouseY < y + height;
    }

    private void updateView() {
        if (preview != null && !preview.isClosed()) {
            preview.setView(yaw, pitch, zoom, panX, panY);
        }
    }

    private void resetView() {
        yaw = DEFAULT_YAW;
        pitch = DEFAULT_PITCH;
        zoom = fitZoom;
        panX = 0;
        panY = 0;
        updateView();
    }

    boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active) {
            return false;
        }
        if ((button != 0 && button != 2) || !inside(mouseX, mouseY)) {
            return false;
        }
        if (blueprint == null || failed) {
            return false;
        }
        dragButton = button;
        dragDistance = 0;
        return true;
    }

    boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!active || dragButton != button) {
            return false;
        }
        if (button == 0) {
            dragDistance += Math.hypot(dragX, dragY);
            yaw += (float) dragX * .01f;
            pitch = Mth.clamp(pitch + (float) dragY * .01f, -PITCH_LIMIT, PITCH_LIMIT);
            updateView();
            return true;
        }
        if (button == 2) {
            panX += (float) (dragX / Math.max(1, width));
            panY += (float) (dragY / Math.max(1, height));
            updateView();
            return true;
        }
        return false;
    }

    boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!active || button != dragButton) {
            return false;
        }
        if (button == 0
                && dragDistance <= CLICK_DRAG_THRESHOLD
                && inside(mouseX, mouseY)
                && preview != null
                && !preview.isClosed()) {
            double fractionX = (mouseX - x) / Math.max(1, width);
            double fractionY = (mouseY - y) / Math.max(1, height);
            MinecraftModelSource.BlockHit hit = preview.pick(fractionX, fractionY).orElse(null);
            if (hit != null) {
                ItemStack pickedItem = blockItemStack(hit);
                if (!pickedItem.isEmpty()) {
                    blockPickHandler.accept(pickedItem);
                }
            } else {
                blankClickListener.accept(button);
            }
        }
        dragButton = -1;
        dragDistance = 0;
        return true;
    }

    /**
     * Resolves the item stack representing a picked schematic block. The block may come from a
     * schematic rather than the live world, so block implementations that depend on world state
     * fall back to the block's plain item form.
     */
    private static ItemStack blockItemStack(MinecraftModelSource.BlockHit hit) {
        Minecraft minecraft = Minecraft.getInstance();
        Level level = minecraft.level;
        BlockState state = hit.state();
        if (level != null) {
            try {
                BlockHitResult target = new BlockHitResult(
                        hit.location(),
                        hit.face(),
                        hit.position(),
                        false
                );
                ItemStack stack = state.getCloneItemStack(
                        target,
                        level,
                        hit.position(),
                        minecraft.player
                );
                if (!stack.isEmpty()) {
                    return stack;
                }
            } catch (RuntimeException failure) {
                LOGGER.debug("Unable to resolve picked block item for {}", state, failure);
            }
        }
        Item item = state.getBlock().asItem();
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    boolean mouseScrolled(double mouseX, double mouseY, double horizontalScroll, double verticalScroll) {
        if (!active || !inside(mouseX, mouseY) || blueprint == null || failed) {
            return false;
        }
        zoom = Mth.clamp(zoom * (float) Math.exp(verticalScroll * .1), MIN_ZOOM, MAX_ZOOM);
        updateView();
        return true;
    }

    boolean keyPressed(int keyCode) {
        if (!active || keyCode != GLFW.GLFW_KEY_R || blueprint == null || failed) {
            return false;
        }
        dragButton = -1;
        dragDistance = 0;
        resetView();
        return true;
    }

    private void renderOverlay(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!active) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        int centerX = x + width / 2;
        int centerY = y + height / 2 - 4;
        if (blueprint == null) {
            graphics.drawCenteredString(
                    minecraft.font,
                    Component.translatable("gui.kuayue.creative_tab.no_blueprint"),
                    centerX,
                    centerY,
                    0xFFFFFFFF
            );
        } else if (failed || (preview != null && preview.failure() != null)) {
            graphics.drawCenteredString(
                    minecraft.font,
                    Component.translatable("gui.kuayue.creative_tab.preview_failed"),
                    centerX,
                    centerY,
                    0xFFFFFFFF
            );
        }
        if (overlayRenderer != null) {
            overlayRenderer.render(graphics, mouseX, mouseY, partialTick);
        }
    }

    /** Render-only overlay for empty/error hints. */
    private static final class Overlay implements Renderable {

        private final BlueprintPreviewController controller;

        private Overlay(BlueprintPreviewController controller) {
            this.controller = controller;
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            controller.renderOverlay(graphics, mouseX, mouseY, partialTick);
        }
    }
}
