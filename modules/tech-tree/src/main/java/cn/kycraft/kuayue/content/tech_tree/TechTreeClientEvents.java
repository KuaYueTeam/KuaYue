package cn.kycraft.kuayue.content.tech_tree;

import cn.kycraft.kuayue.content.tech_tree.block.BlueprintTableBlockEntity;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeScreen;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeTableSurface;
import cn.kycraft.kuayue.content.tech_tree.screen.ViewPortController;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc;

/**
 * Client event glue for the tech tree: snapshot warm-up, board mounting/refresh, pointer input and
 * free-view drag/scroll/HUD handling. All game-bus listeners are registered once by {@link #register()}.
 */
public final class TechTreeClientEvents {

    private static final int REFRESH_TICKS = 10;
    /** Mount/prune cadence, in ticks (2 seconds). */
    private static final int MOUNT_TICKS = 40;

    /** Free-view orbit sensitivity, in degrees per GUI pixel of mouse drag. */
    private static final double FREE_VIEW_ROTATE_SPEED = 0.3;
    /** Free-view zoom multiplier per scroll notch. */
    private static final double FREE_VIEW_ZOOM_STEP = 1.2;

    private static int tickCounter;
    private static int refreshCounter;
    private static boolean registered;

    private TechTreeClientEvents() {
    }

    /** Diagnostic switch: set {@code -Dkuayue.disableTechTree=true} to skip every client hook. */
    private static final boolean ENABLED = !Boolean.getBoolean("kuayue.disableTechTree");

    /** Registers all game-bus listeners and the camera pose provider; idempotent. */
    public static synchronized void register() {
        if (registered) return;
        registered = true;
        if (!ENABLED) {
            TechTreeSystem.logWarn("Tech tree client hooks DISABLED (-Dkuayue.disableTechTree=true)");
            return;
        }
        cn.kycraft.kuayue.client.ClientCameraPose.setProvider(ViewPortController::pointerCamera);
        var bus = net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
        bus.addListener(TechTreeClientEvents::onPlayerTick);
        bus.addListener(TechTreeClientEvents::onClientLogin);
        bus.addListener(TechTreeClientEvents::onClientLogout);
        bus.addListener(TechTreeClientEvents::onChunkLoad);
        bus.addListener(TechTreeClientEvents::onPointerClosing);
        bus.addListener(TechTreeClientEvents::onPointerKeyPressed);
        bus.addListener(TechTreeClientEvents::onPointerOverlay);
        bus.addListener(TechTreeClientEvents::onPreviewPress);
        bus.addListener(TechTreeClientEvents::onPreviewRelease);
        bus.addListener(TechTreeClientEvents::onFreeViewDrag);
        bus.addListener(TechTreeClientEvents::onFreeViewScroll);
        bus.addListener(TechTreeClientEvents::hidePointerCrosshair);
        bus.addListener(TechTreeClientEvents::hidePointerHands);
        TechTreeSystem.logInfo("Tech tree client hooks registered on the game bus");
    }

    private static void onPointerOverlay(net.neoforged.neoforge.client.event.ScreenEvent.Render.Pre event) {
        if (!TechTreeTableSurface.isPointerOpen() || !ViewPortController.isFreeView()) return;
        ViewPortController.renderFreeViewOverlay(
                event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
    }

    private static void onPreviewPress(net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre event) {
        if (TechTreeTableSurface.isPointerOpen()
                && ViewPortController.handleFreeViewClick(event.getMouseX(), event.getMouseY())) {
            event.setCanceled(true);
            return;
        }
        if (event.getButton() == 0
                && TechTreeTableSurface.tryEnterFreeViewFromPreview(event.getMouseX(), event.getMouseY())) {
            event.setCanceled(true);
        }
    }

    private static void onPreviewRelease(net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonReleased.Pre event) {
        if (TechTreeTableSurface.isPointerOpen() && ViewPortController.isFreeView()) {
            event.setCanceled(true);
        }
    }

    private static void onFreeViewDrag(net.neoforged.neoforge.client.event.ScreenEvent.MouseDragged.Pre event) {
        if (!TechTreeTableSurface.isPointerOpen() || !ViewPortController.isFreeView()) return;
        event.setCanceled(true);
        int button = event.getMouseButton();
        if (button == org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT
                || button == org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            ViewPortController.rotateFreeView(
                    event.getDragX() * FREE_VIEW_ROTATE_SPEED,
                    event.getDragY() * FREE_VIEW_ROTATE_SPEED);
        }
    }

    private static void onFreeViewScroll(net.neoforged.neoforge.client.event.ScreenEvent.MouseScrolled.Pre event) {
        if (!TechTreeTableSurface.isPointerOpen() || !ViewPortController.isFreeView()) return;
        event.setCanceled(true);
        double delta = net.minecraft.util.Mth.clamp(event.getScrollDeltaY(), -10.0, 10.0);
        if (delta != 0.0) {
            ViewPortController.zoomFreeView(Math.pow(FREE_VIEW_ZOOM_STEP, delta));
        }
    }

    private static void onPointerClosing(net.neoforged.neoforge.client.event.ScreenEvent.Closing event) {
        TechTreeTableSurface.pointerClosing(event.getScreen());
    }

    private static void onPointerKeyPressed(net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre event) {
        if (!TechTreeTableSurface.isPointerOpen()) return;
        int key = event.getKeyCode();
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            if (ViewPortController.isFreeView()) {
                ViewPortController.exitFreeView();
                event.setCanceled(true);
            } else if (TechTreeScreen.getMenuFocus() != null) {
                TechTreeTableSurface.backToTree();
                event.setCanceled(true);
            } else if (TechTreeTableSurface.escapeToHome()) {
                event.setCanceled(true);
            }
            return;
        }
        if (ViewPortController.isFreeView()) {
            // Free view owns the screen until it is left; keep keyboard navigation off the board.
            event.setCanceled(true);
        }
    }

    private static void hidePointerHands(RenderHandEvent event) {
        if (TechTreeTableSurface.isPointerOpen()) event.setCanceled(true);
    }

    private static void hidePointerCrosshair(net.neoforged.neoforge.client.event.RenderGuiLayerEvent.Pre event) {
        if (TechTreeTableSurface.isPointerOpen()
                && net.neoforged.neoforge.client.gui.VanillaGuiLayers.CROSSHAIR.equals(event.getName())) {
            event.setCanceled(true);
        }
    }

    /** Queues blueprint tables from a chunk that just loaded for mounting. */
    private static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (!ENABLED) return;
        if (!(event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel)) return;
        if (!(event.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk chunk)) return;
        chunk.getBlockEntities().forEach((pos, entity) -> {
            if (entity instanceof BlueprintTableBlockEntity) TechTreeTableSurface.announce(pos);
        });
    }

    /** Resets live state, mounts existing tables and prefetches the tree snapshot on join. */
    public static void onClientLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        if (!ENABLED) return;
        tickCounter = 0;
        refreshCounter = 0;
        // The board is permanent furniture, so every table already in the level has to be mounted on join
        // instead of on first use.
        Minecraft.getInstance().execute(TechTreeTableSurface::mountLoadedChunks);
        // Warm the tree cache on join: the board renders from ClientTreeState and has nothing to lay out
        // until the first snapshot arrives.
        TechTreeRpc.open().run(new TechTreeRpc.OpenPayload(false))
                .thenAccept(snapshot -> Minecraft.getInstance().execute(() -> {
                    ClientTreeState.apply(snapshot);
                    TechTreeTableSurface.invalidateVisibility();
                }));
    }

    /** Drops all mounted boards, focus and cached tree state on disconnect. */
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (!ENABLED) return;
        TechTreeTableSurface.closeAll();
        TechTreeScreen.clearMenuFocus();
        ClientTreeState.reset();
    }

    /** Throttled mount/prune pass and snapshot refresh of visible boards. */
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!ENABLED) return;
        if (!event.getEntity().level().isClientSide()) return;
        if (event.getEntity() != Minecraft.getInstance().player) return;

        if (++tickCounter % MOUNT_TICKS != 0) return;
        TechTreeTableSurface.pruneStale();
        TechTreeTableSurface.mountNearby();

        // Walking back into range has to repaint once; the boards were skipped while nobody looked.
        TechTreeTableSurface.repaintOnApproach();

        // Refreshing the whole tree every 10 ticks costs a full snapshot round trip and a repaint per
        // answer, whether or not anything changed. It only matters when the board is actually being read,
        // so the poll is limited to a mounted board inside the draw distance.
        if (!TechTreeTableSurface.hasVisibleBoard()) return;
        if (++refreshCounter % REFRESH_TICKS != 0) return;
        TechTreeRpc.open().run(new TechTreeRpc.OpenPayload(false))
                .thenAccept(snapshot -> Minecraft.getInstance().execute(() -> {
                    if (ClientTreeState.applyIfChanged(snapshot)) {
                        TechTreeTableSurface.invalidateVisibility();
                    }
                }));
    }
}
