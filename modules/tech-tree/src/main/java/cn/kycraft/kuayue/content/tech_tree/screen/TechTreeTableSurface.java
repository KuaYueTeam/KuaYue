package cn.kycraft.kuayue.content.tech_tree.screen;

import cn.kycraft.kuayue.content.tech_tree.preview.BlueprintBlockRenderer;
import cn.kycraft.kuayue.content.tech_tree.preview.BlueprintPreview;
import cn.kycraft.kuayue.content.tech_tree.block.BlueprintTableBlock;
import cn.kycraft.kuayue.content.tech_tree.block.BlueprintTableBlockEntity;
import cn.kycraft.kuayue.content.tech_tree.board.BoardConnectors;
import cn.kycraft.kuayue.content.tech_tree.board.BoardMetrics;
import cn.kycraft.kuayue.content.tech_tree.board.BoardPlates;
import cn.kycraft.kuayue.content.tech_tree.board.BoardView;
import cn.kycraft.kuayue.content.tech_tree.CheckResult;
import cn.kycraft.kuayue.content.tech_tree.ClientTreeState;
import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.board.ResearchBoardHints;
import cn.kycraft.kuayue.content.tech_tree.board.TechTreeBoard;
import cn.kycraft.kuayue.content.tech_tree.TechTreeKeyMappings;
import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;
import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;
import cn.kycraft.kuayue.content.tech_tree.VehicleSeries;

import cn.kycraft.kuayue.client.ClientCameraPose;
import cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiInputScreen;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The blueprint table's world-space host.
 *
 * <p>Owns the lifecycle (mount, cull, RPC) and the {@link BoardView} that draws the tree.
 * Geometry lives in {@link BoardMetrics}, a single plate in {@link BoardPlates}, an edge in
 * {@link BoardConnectors} — this class is the wiring between them and the world-UI backend.</p>
 *
 * <p>The surface is the registered {@link Renderable}; the backend asks it for its pixel viewport
 * ({@link LayoutElement}) and its input surface ({@link GuiEventListener}) by identity, so a lambda would
 * lose both.</p>
 */
public final class TechTreeTableSurface implements LayoutElement, GuiEventListener, Renderable {

    /**
     * Distance at which the board stops being drawn.
     *
     * <p>Every mounted board costs a full offscreen pass per frame. Text at ~5 mm per pixel is unreadable
     * past a few blocks anyway, so distant boards are skipped entirely; the surface stays registered, so
     * nothing has to be remounted when the player walks back.</p>
     */
    private static final double RENDER_DISTANCE = 24.0;

    /** Look vector threshold below which the board is skipped (clearly behind the player). */
    private static final double BACKFACING_DOT = -0.35;

    /** World size of one GUI pixel; the same scale the car-model panel used. */
    private static final float PIXEL = 0.0045f * 0.875f * BoardMetrics.UI_SCALE * 0.875f;

    /** Fraction of the viewport available to the board, leaving a small margin at the edges. */
    private static final double BOARD_VIEWPORT_FILL = 0.95;

    /**
     * Height above the block origin where the board plane sits.
     *
     * <p>The drawn model surface is above the collision box, so the plane is lifted like the blueprint
     * scene is.</p>
     */
    private static final float SURFACE_Y = 1.175f;

    /** Offset from the table center toward its far edge, in blocks. */
    private static final float SURFACE_BACK = 1f / 16f - 1f / 4f;

    /** How far the plane is lowered, in blocks (1/32). */
    private static final float SURFACE_DROP = 1f / 16f - 1f / 32f;

    /** Live boards by table position. The surface is a client-side singleton per table. */
    private static final Map<BlockPos, TechTreeTableSurface> OPEN = new HashMap<>();

    /** Tables announced by a chunk load, mounted on the next client tick. */
    private static final Set<BlockPos> PENDING_MOUNTS = new LinkedHashSet<>();


    /** Whether any board was in range on the previous check; drives the single approach repaint. */
    private static boolean lastVisible;

    /** First row currently shown, and the row counts that bound it. */
    private static int scrollRow;
    private static int rowsTotal;
    private static int rowsVisible;

    /** The board element tree, shared by every mounted table. */
    private static final BoardView BODY = new BoardView();

    private final BlueprintTableBlockEntity table;
    private Renderable attached;
    private boolean closed = true;
    private final ResearchBoardHints researchHints = new ResearchBoardHints();
    private boolean draggingPreview;
    private double previewMouseX;

    @Nullable
    private static TechTreeTableSurface pointerTable;
    @Nullable
    private static WorldUiInputScreen pointerScreen;
    private static boolean serverSessionOpen;

    /** Smooth camera lift-up / return transitions when entering and leaving the blueprint table UI. */
    private static final long OPEN_CAM_DELAY_NS = 800_000_000L;
    private static final long OPEN_CAM_DURATION_NS = 1_100_000_000L;
    private static final long CLOSE_CAM_DURATION_NS = 850_000_000L;
    private static long openCamStartNanos;
    private static long openCamDelayNanos;
    @Nullable
    private static Vec3 openCamStartPos;
    private static float openCamStartYaw;
    private static float openCamStartPitch;

    private static long closeCamStartNanos;
    @Nullable
    private static Vec3 closeCamStartPos;
    private static float closeCamStartYaw;
    private static float closeCamStartPitch;

    @Nullable
    private static Vec3 lastTableCamPos;
    private static float lastTableCamYaw;
    private static float lastTableCamPitch;

    private static final int CLOSE_WIDTH = 62;
    private static final int[] CENTER_CLOSE_HIT = {(BoardMetrics.WIDTH - CLOSE_WIDTH) / 2, 2, CLOSE_WIDTH, 13};

    private static int[] closeBounds() {
        return CENTER_CLOSE_HIT;
    }

    public record BoardAction(int[] bounds, Runnable action, @Nullable TreeSnapshot.NodeView node, float hoverScale) {
        public BoardAction(int[] bounds, Runnable action, @Nullable TreeSnapshot.NodeView node) {
            this(bounds, action, node, 1f);
        }

        public BoardAction(int[] bounds, Runnable action) {
            this(bounds, action, null);
        }
    }
    private final BlueprintBlockRenderer detailPreview = new BlueprintBlockRenderer();
    @Nullable
    private ResourceLocation previewFile;

    /** Last distance check result; the backend asks every frame, the check only runs on movement. */
    private double lastCullCheck = -1;
    private boolean visibleInRange;

    private TechTreeTableSurface(BlueprintTableBlockEntity table) {
        this.table = table;
    }

    // --- lifecycle -----------------------------------------------------------------------------

    /**
     * Mounts the board on one table and keeps it there.
     *
     * <p>The board is furniture, not a modal: it is painted on the table top for as long as the block
     * exists. Mounting is idempotent, and the same element tree is reused so Yoga only reads changed
     * values.</p>
     */
    public static void mount(BlueprintTableBlockEntity table) {
        if (Constants.UI_BACKEND == null) {
            TechTreeSystem.logWarn("World UI backend is not available; the blueprint table stays empty");
            return;
        }
        BlockPos pos = table.getBlockPos().immutable();
        TechTreeTableSurface surface = OPEN.get(pos);
        if (surface != null && surface.table == table) {
            if (!surface.closed && !Constants.UI_BACKEND.containsRenderable(surface)) surface.attach();
            return;
        }
        forget(pos);
        surface = new TechTreeTableSurface(table);
        OPEN.put(pos, surface);

    }

    /** The client entity tick also catches placements missed by the load notifications. */
    public static void ensureMounted(BlueprintTableBlockEntity table) {
        if (Constants.UI_BACKEND != null && Minecraft.getInstance().player != null) mount(table);
    }

    /** Fetches the tree and opens the server session whenever a board transitions from closed to open. */
    private static void ensureSnapshot() {
        if (!ClientTreeState.groups().isEmpty() && serverSessionOpen) return;
        var player = Minecraft.getInstance().player;
        serverSessionOpen = true;
        TechTreeRpc.open().run(new TechTreeRpc.OpenPayload(player != null && player.isCreative()))
                .whenComplete((snapshot, error) -> {
                    if (error != null) {
                        TechTreeSystem.logWarn("Tech tree snapshot request failed", error);
                        return;
                    }
                    Minecraft.getInstance().execute(() -> {
                        ClientTreeState.applyIfChanged(snapshot);
                        invalidateVisibility();
                    });
                });
    }

    /** Sends a single close RPC when transitioning from an open server session to closed. */
    private static void notifyServerClose() {
        if (!serverSessionOpen) return;
        serverSessionOpen = false;
        if (Minecraft.getInstance().getConnection() != null) {
            TechTreeRpc.close().send();
        }
    }

    /** True when at least one mounted board is inside the draw distance. */
    private static boolean anyInRange() {
        for (TechTreeTableSurface surface : OPEN.values()) {
            if (surface.inRange()) return true;
        }
        return false;
    }

    /** True when a board is mounted and close enough to be drawn; the cache refresh keys off this. */
    public static boolean hasVisibleBoard() {
        return !OPEN.isEmpty() && anyInRange();
    }

    /** True once the client has anything mounted. */
    public static boolean isMounted() {
        return !OPEN.isEmpty();
    }

    /**
     * Mounts tables of every chunk already loaded around the player, once.
     *
     * <p>Used on join: chunk-load events fired before the client had a player are missed, and walking the
     * level's loaded chunks (not a block cube) is the cheap way to catch up.</p>
     */
    public static void mountLoadedChunks() {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || Constants.UI_BACKEND == null) return;
        var origin = mc.player.blockPosition();
        int chunkRadius = 8;
        int centerX = origin.getX() >> 4;
        int centerZ = origin.getZ() >> 4;
        for (int cx = centerX - chunkRadius; cx <= centerX + chunkRadius; cx++) {
            for (int cz = centerZ - chunkRadius; cz <= centerZ + chunkRadius; cz++) {
                // getChunkNow only returns chunks already in memory: the join hook must not force a load.
                var chunk = mc.level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                chunk.getBlockEntities().forEach((pos, entity) -> {
                    if (entity instanceof BlueprintTableBlockEntity) announce(pos);
                });
            }
        }
        drainPendingMounts();
    }

    /** Records a blueprint table found while a chunk was loading; mounted on the next client tick. */
    public static void announce(BlockPos pos) {
        if (pos != null) PENDING_MOUNTS.add(pos.immutable());
    }

    /**
     * Mounts boards announced since the last pass and drops mounts whose table is gone.
     *
     * <p>Replaces the 129x129x129 block scan the first version used (2.1 million {@code getBlockEntity}
     * calls per pass). The steady-state cost is now proportional to the number of tables.</p>
     */
    public static void mountNearby() {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null) {
            PENDING_MOUNTS.clear();
            return;
        }
        if (mc.player == null || Constants.UI_BACKEND == null) return;
        drainPendingMounts();
        for (BlockPos pos : new ArrayList<>(OPEN.keySet())) {
            if (!OPEN.get(pos).isCurrentTable()) forget(pos);
        }
    }

    private static void drainPendingMounts() {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            PENDING_MOUNTS.clear();
            return;
        }
        for (BlockPos pos : PENDING_MOUNTS) {
            if (level.getBlockEntity(pos) instanceof BlueprintTableBlockEntity table) mount(table);
        }
        PENDING_MOUNTS.clear();
    }

    /** Mounts the board on a table the player right-clicked. */
    public static void focusTable(BlueprintTableBlockEntity table) {
        if (table == null) return;
        var minecraft = Minecraft.getInstance();
        if (Constants.UI_BACKEND == null || minecraft.player == null || minecraft.screen != null) return;
        mount(table);
        TechTreeTableSurface surface = OPEN.get(table.getBlockPos());
        if (surface == null || !surface.isCurrentTable()) return;
        if (pointerTable != null && pointerTable != surface) {
            pointerTable.closeBoard();
        }

        TechTreeScreen.clearMenuFocus();
        ClientTreeState.selectGroup(VehicleSeries.GROUP);
        BODY.selectMaterials();
        resetTreeScroll();
        surface.closed = false;
        surface.attach();
        boolean lampFlickered = table.onUiOpened();
        ensureSnapshot();
        pointerTable = surface;
        var mainCamera = minecraft.gameRenderer.getMainCamera();
        closeCamStartPos = null;
        openCamStartPos = mainCamera.getPosition();
        openCamStartYaw = mainCamera.getYRot();
        openCamStartPitch = mainCamera.getXRot();
        openCamDelayNanos = lampFlickered ? OPEN_CAM_DELAY_NS : 0L;
        openCamStartNanos = System.nanoTime();
        pointerScreen = Constants.UI_BACKEND.openPointer();
    }

    public static boolean isPointerOpen() {
        return pointerScreen != null && Minecraft.getInstance().screen == pointerScreen;
    }

    public static void pointerClosing(net.minecraft.client.gui.screens.Screen screen) {
        if (pointerTable == null || screen != pointerScreen) return;
        TechTreeTableSurface surface = pointerTable;
        pointerScreen = null;
        pointerTable = null;
        surface.closeBoard();
    }

    private void closePointer() {
        if (pointerTable != this) return;
        var minecraft = Minecraft.getInstance();
        WorldUiInputScreen screen = pointerScreen;
        pointerScreen = null;
        pointerTable = null;
        if (screen != null && minecraft.screen == screen) screen.onClose();
    }

    @Nullable
    public static ClientCameraPose pointerCamera(Camera camera) {
        var minecraft = Minecraft.getInstance();
        if (camera != minecraft.gameRenderer.getMainCamera()) return null;
        if (!isPointerOpen()) {
            if (closeCamStartPos == null || minecraft.player == null) return null;
            float raw = Math.min(1f, (System.nanoTime() - closeCamStartNanos) / (float) CLOSE_CAM_DURATION_NS);
            if (raw >= 1f) {
                closeCamStartPos = null;
                return null;
            }
            float t = raw * raw * (3f - 2f * raw);
            Vec3 playerEye = minecraft.player.getEyePosition();
            float playerYaw = minecraft.player.getYRot();
            float playerPitch = minecraft.player.getXRot();
            double arcY = 0.12 * Math.sin(Math.PI * t);
            Vec3 pos = closeCamStartPos.lerp(playerEye, t).add(0.0, arcY, 0.0);
            float yaw = closeCamStartYaw + net.minecraft.util.Mth.wrapDegrees(playerYaw - closeCamStartYaw) * t;
            float pitch = closeCamStartPitch + (playerPitch - closeCamStartPitch) * t;
            return new ClientCameraPose(pos, yaw, pitch);
        }
        if (pointerTable == null || !pointerTable.isCurrentTable()) return null;

        BlueprintTableBlockEntity table = pointerTable.table;
        Vector3f center = tableTransform(table).transformPosition(
                BoardMetrics.WIDTH * 0.5f, BoardMetrics.HEIGHT * 0.5f, 0, new Vector3f());
        float yaw = 180f - table.yaw();
        float pitch = 75f;
        Vec3 target = new Vec3(center.x, center.y, center.z);
        Vec3 look = Vec3.directionFromRotation(pitch, yaw);
        var window = minecraft.getWindow();
        double aspect = (double) Math.max(1, window.getWidth()) / Math.max(1, window.getHeight());
        double verticalSlope = Math.tan(Math.toRadians(minecraft.options.fov().get() * 0.5));
        double pitchRadians = Math.toRadians(pitch);
        double halfWidth = BoardMetrics.WIDTH * PIXEL * 0.5;
        double halfHeight = BoardMetrics.HEIGHT * PIXEL * 0.5;
        double distanceForWidth = halfWidth / (verticalSlope * aspect * BOARD_VIEWPORT_FILL);
        double distanceForHeight = halfHeight * Math.sin(pitchRadians) / (verticalSlope * BOARD_VIEWPORT_FILL);
        // The nearer edge projects larger because the camera is tilted.
        double depthToNearEdge = halfHeight * Math.cos(pitchRadians);
        double distance = depthToNearEdge + Math.max(distanceForWidth, distanceForHeight);
        Vec3 position = target.subtract(look.scale(distance));

        // Smooth lift-up camera transition when entering the tech tree (waits for lamp flicker if needed).
        if (openCamStartPos != null && openCamStartNanos > 0L) {
            long elapsed = System.nanoTime() - openCamStartNanos - openCamDelayNanos;
            if (elapsed <= 0L) {
                position = openCamStartPos;
                yaw = openCamStartYaw;
                pitch = openCamStartPitch;
            } else {
                float raw = Math.min(1f, elapsed / (float) OPEN_CAM_DURATION_NS);
                if (raw < 1f) {
                    float t = raw * raw * (3f - 2f * raw);
                    double arcY = 0.20 * Math.sin(Math.PI * t);
                    position = openCamStartPos.lerp(position, t).add(0.0, arcY, 0.0);
                    float deltaYaw = net.minecraft.util.Mth.wrapDegrees(yaw - openCamStartYaw);
                    yaw = openCamStartYaw + deltaYaw * t;
                    pitch = openCamStartPitch + (pitch - openCamStartPitch) * t;
                } else {
                    openCamStartPos = null;
                }
            }
        }

        float inspectT = pointerTable.detailPreview.inspectBlend();
        if (inspectT > 0f) {
            Vec3 modelCenter = pointerTable.detailPreview.inspectFocusPoint();
            float inspectPitch = 0f;
            Vec3 levelLook = Vec3.directionFromRotation(inspectPitch, yaw);
            Vec3 inspectCamPos = modelCenter.subtract(levelLook.scale(0.55));
            position = position.lerp(inspectCamPos, inspectT);
            pitch = pitch + (inspectPitch - pitch) * inspectT;
        }
        lastTableCamPos = position;
        lastTableCamYaw = yaw;
        lastTableCamPitch = pitch;
        return new ClientCameraPose(position, yaw, pitch);
    }

    /**
     * Unmounts a table immediately, without waiting for {@link #pruneStale()}.
     *
     * <p>{@code Block.onRemove} is not guaranteed to run before the block entity disappears, and the
     * throttled prune is seconds away, so breaking a table used to leave its board hanging in the air.</p>
     */
    public static void pruneNow(BlockPos pos) {
        if (pos == null) return;
        PENDING_MOUNTS.remove(pos);
        forget(pos.immutable());
        refresh();
    }

    /**
     * Drops boards whose table no longer exists.
     *
     * <p>{@code onRemove} cannot be relied on (chunk unload, datapack changes), so mounts are validated
     * against the level on a slow tick as well.</p>
     */
    public static void pruneStale() {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            closeAll();
            return;
        }
        for (BlockPos pos : new ArrayList<>(OPEN.keySet())) {
            if (!OPEN.get(pos).isCurrentTable()) forget(pos);
        }
    }

    /** Unmounts one table. */
    public static void forget(BlockPos pos) {
        if (pos == null) return;
        TechTreeTableSurface surface = OPEN.remove(pos);
        if (surface != null) surface.detach();
    }

    /** Unmounts every board on the client, e.g. on logout. */
    public static void closeAll() {
        for (TechTreeTableSurface surface : OPEN.values()) surface.detach();
        OPEN.clear();
        PENDING_MOUNTS.clear();
        pointerScreen = null;
        pointerTable = null;
        notifyServerClose();
        lastVisible = false;
    }

    private void attach() {
        if (attached == null) attached = this;
        Constants.UI_BACKEND.addRenderable(attached, tableTransform(table));
        BODY.mountTree(BoardMetrics.WIDTH, BoardMetrics.HEIGHT);
        refresh();
    }

    private void detach() {
        boolean wasOpen = pointerTable == this || !closed;
        closed = true;
        closePointer();
        if (wasOpen) notifyServerClose();
        if (attached != null && Constants.UI_BACKEND != null) Constants.UI_BACKEND.removeRenderable(attached);
        attached = null;
        draggingPreview = false;
        researchHints.reset();
        detailPreview.close();
        previewFile = null;
    }

    // --- repaint -------------------------------------------------------------------------------

    /**
     * Repaints once when a board that was skipped comes back into view.
     *
     * <p>{@link #refresh()} returns early while the player is far away, so the tree shown on approach can be
     * stale.</p>
     */
    public static void repaintOnApproach() {
        if (OPEN.isEmpty()) return;
        boolean visible = anyInRange();
        if (visible && !lastVisible) refresh();
        lastVisible = visible;
    }

    /** Repaints every mounted board from the current client state. */
    public static void refresh() {
        if (OPEN.isEmpty()) return;
        BODY.repaint(scrollRow, rowsTotal, rowsVisible);
        NodeLocation focus = TechTreeScreen.getMenuFocus();
        TreeSnapshot.NodeView node = focus == null ? null : ClientTreeState.nodes().get(focus);
        ResourceLocation file = node == null || TechTreeGroupPublishPanel.needsPublish(focus.groupId())
                ? null : BlueprintPreview.vehicleFile(node);
        for (TechTreeTableSurface surface : OPEN.values()) {
            surface.updateDetailPreview(!surface.closed && surface.isCurrentTable() ? file : null);
        }
    }

    private void updateDetailPreview(@Nullable ResourceLocation file) {
        if (java.util.Objects.equals(previewFile, file)) return;
        previewFile = file;
        draggingPreview = false;
        if (file == null) {
            detailPreview.close();
        } else {
            Vector3f previewCenter = tableTransform(table).transformPosition(
                    BoardMetrics.WIDTH * 0.75f, BoardMetrics.HEIGHT * 0.43f, 0, new Vector3f());
            Vec3 anchor = new Vec3(previewCenter.x,
                    table.getBlockPos().getY() + TechTreeBoard.TOP_Y + BlueprintBlockRenderer.TOP_LIFT,
                    previewCenter.z);
            detailPreview.bind(table.getBlockPos(), file, table.yaw(), anchor);
        }
    }

    /** Re-evaluates which nodes may be drawn (unlock changed, advancement earned, group published). */
    public static void invalidateVisibility() {
        refresh();
    }

    // --- world placement -----------------------------------------------------------------------

    /**
     * Pixel space of the board to its world plane.
     *
     * <p>Local +X right, local +Y down; the XY plane is laid onto the table's XZ plane.</p>
     */
    public static Matrix4f tableTransform(BlueprintTableBlockEntity table) {
        BlockPos pos = table.getBlockPos();
        double yaw = Math.toRadians(table.yaw());
        // The shift is applied in the table's own frame, so it stays "toward the far edge" at any facing.
        var facing = table.getBlockState().getValue(BlueprintTableBlock.FACING);
        float dx = -facing.getStepX() * SURFACE_BACK;
        float dz = -facing.getStepZ() * SURFACE_BACK;
        return new Matrix4f()
                .translate(pos.getX() + 0.5f + dx, pos.getY() + SURFACE_Y - SURFACE_DROP, pos.getZ() + 0.5f + dz)
                .rotateY((float) yaw)
                .rotateX((float) Math.toRadians(90.0f))
                .scale(PIXEL, PIXEL, PIXEL)
                .translate(-BoardMetrics.WIDTH * 0.5f, -BoardMetrics.HEIGHT * 0.5f, 0f);
    }

    // --- Renderable / LayoutElement / GuiEventListener ------------------------------------------

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!inRange()) return;
        updatePreviewDrag();
        updateInspectControls();
        BODY.render(graphics, mouseX, mouseY, partialTick);
        renderHeader(graphics);
        BoardAction hovered = detailPreview.isInspecting() ? null : actionAt(mouseX, mouseY);
        if (hovered != null) {
            int[] rect = hovered.bounds();
            int width = Math.round(rect[2] * hovered.hoverScale());
            int height = Math.round(rect[3] * hovered.hoverScale());
            int left = rect[0] + (rect[2] - width) / 2;
            int top = rect[1] + (rect[3] - height) / 2;
            graphics.fill(left, top, left + width, top + height, WarThunderTheme.HOVER_FILL);
            graphics.renderOutline(left, top, width, height, WarThunderTheme.HOVER_OUTLINE);
        }
        researchHints.render(graphics, BODY, hovered == null ? null : hovered.node(), mouseX, mouseY, scrollRow, partialTick);
        float inspectT = detailPreview.inspectBlend();
        if (inspectT > 0f) {
            int dimAlpha = Math.round(inspectT * 185f);
            graphics.fill(0, 0, BoardMetrics.WIDTH, BoardMetrics.HEIGHT, (dimAlpha << 24) | 0x070D17);
            if (detailPreview.isInspecting()) {
                renderInspectHint(graphics);
            }
        }
        graphics.flush();
    }

    private void updateInspectControls() {
        var minecraft = Minecraft.getInstance();
        long window = minecraft.getWindow().getWindow();
        boolean active = isPointerOpen() && minecraft.isWindowActive() && detailPreview.isInspecting();
        boolean rollLeft = active && (TechTreeKeyMappings.isPressed(window, TechTreeKeyMappings.ROLL_LEFT)
                || org.lwjgl.glfw.GLFW.glfwGetKey(window, org.lwjgl.glfw.GLFW.GLFW_KEY_KP_9) == org.lwjgl.glfw.GLFW.GLFW_PRESS);
        boolean rollRight = active && (TechTreeKeyMappings.isPressed(window, TechTreeKeyMappings.ROLL_RIGHT)
                || org.lwjgl.glfw.GLFW.glfwGetKey(window, org.lwjgl.glfw.GLFW.GLFW_KEY_KP_3) == org.lwjgl.glfw.GLFW.GLFW_PRESS);
        detailPreview.tickInspect(
                active && TechTreeKeyMappings.isPressed(window, TechTreeKeyMappings.PITCH_UP),
                active && TechTreeKeyMappings.isPressed(window, TechTreeKeyMappings.PITCH_DOWN),
                active && TechTreeKeyMappings.isPressed(window, TechTreeKeyMappings.YAW_LEFT),
                active && TechTreeKeyMappings.isPressed(window, TechTreeKeyMappings.YAW_RIGHT),
                rollLeft,
                rollRight
        );
    }

    private void renderInspectHint(GuiGraphics graphics) {
        var font = Minecraft.getInstance().font;
        String text = "WASD / PgUp / PgDn 旋转 · ESC 放下";
        int w = font.width(text) + 10;
        int x = (BoardMetrics.WIDTH - w) / 2;
        int y = BoardMetrics.HEIGHT - 16;
        graphics.fill(x, y, x + w, y + 13, 0xE618263C);
        graphics.renderOutline(x, y, w, 13, WarThunderTheme.BORDER_BRIGHT);
        graphics.drawString(font, text, x + 5, y + 3, WarThunderTheme.TEXT_PRIMARY, false);
    }

    private void renderHeader(GuiGraphics graphics) {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player == null) return;
        var font = minecraft.font;
        // War Thunder dark top header bar with metallic bottom divider.
        graphics.fill(1, 1, BoardMetrics.WIDTH - 1, 16, WarThunderTheme.BG_HEADER);
        graphics.fill(1, 16, BoardMetrics.WIDTH - 1, 17, WarThunderTheme.BORDER_SUBTLE);

        graphics.renderOutline(30, 1, 14, 14, WarThunderTheme.BORDER_BRIGHT);
        net.minecraft.client.gui.components.PlayerFaceRenderer.draw(graphics, player.getSkin(), 31, 2, 12);
        int[] close = closeBounds();
        int nameWidth = Math.min(88, close[0] - 47 - 4);
        String name = font.plainSubstrByWidth(player.getGameProfile().getName(), nameWidth);
        graphics.drawString(font, name, 47, 4, WarThunderTheme.TEXT_PRIMARY, false);
        graphics.fill(close[0], close[1], close[0] + close[2], close[1] + close[3],
                WarThunderTheme.CLOSE_BG);
        graphics.renderOutline(close[0], close[1], close[2], close[3], WarThunderTheme.CLOSE_BORDER);
        var caption = net.minecraft.network.chat.Component.translatableWithFallback("tech_tree.board.close", "Close");
        graphics.drawString(font, caption, close[0] + (close[2] - font.width(caption)) / 2,
                close[1] + 2, WarThunderTheme.TEXT_PRIMARY, false);
    }

    private void closeBoard() {
        boolean wasOpen = !closed || pointerTable == this;
        closed = true;
        if (lastTableCamPos != null) {
            closeCamStartPos = lastTableCamPos;
            closeCamStartYaw = lastTableCamYaw;
            closeCamStartPitch = lastTableCamPitch;
            closeCamStartNanos = System.nanoTime();
        }
        openCamStartPos = null;
        table.onUiClosed();
        detach();
        if (wasOpen) notifyServerClose();
        TechTreeScreen.clearMenuFocus();
        refresh();
    }

    private boolean isCurrentTable() {
        var level = Minecraft.getInstance().level;
        return level != null && !table.isRemoved()
                && level.getBlockState(table.getBlockPos()).getBlock() instanceof BlueprintTableBlock
                && level.getBlockEntity(table.getBlockPos()) == table;
    }

    /**
     * Culls by camera distance.
     *
     * <p>Cheap camera-space check without a frustum pass: a board on the far side of a wall still costs its
     * offscreen pass, but one 200 blocks away costs nothing. Re-evaluated at most every 500 ms.</p>
     */
    private boolean inRange() {
        if (closed || !isCurrentTable()) return false;
        if (pointerTable == this && pointerScreen != null && Minecraft.getInstance().screen == pointerScreen) return true;
        var player = Minecraft.getInstance().player;
        if (player == null) return false;
        long now = System.nanoTime();
        if (lastCullCheck >= 0 && now - (long) lastCullCheck < 500_000_000L) return visibleInRange;
        lastCullCheck = now;
        var center = table.getBlockPos().getCenter();
        var eye = player.getEyePosition();
        var toBoard = center.subtract(eye).normalize();
        if (player.getLookAngle().dot(toBoard) < BACKFACING_DOT) {
            visibleInRange = false;
            return false;
        }
        visibleInRange = eye.distanceToSqr(center) <= RENDER_DISTANCE * RENDER_DISTANCE;
        return visibleInRange;
    }

    @Override
    public int getX() {
        return 0;
    }

    @Override
    public int getY() {
        return 0;
    }

    @Override
    public void setX(int x) {
    }

    @Override
    public void setY(int y) {
    }

    @Override
    public int getWidth() {
        return BoardMetrics.WIDTH;
    }

    @Override
    public int getHeight() {
        return BoardMetrics.HEIGHT;
    }

    @Override
    public void visitWidgets(java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget> consumer) {
    }

    @Override
    public ScreenRectangle getRectangle() {
        return new ScreenRectangle(0, 0, BoardMetrics.WIDTH, BoardMetrics.HEIGHT);
    }

    private boolean focused;

    @Override
    public void setFocused(boolean focused) {
        this.focused = focused;
    }

    @Override
    public boolean isFocused() {
        return focused;
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        boolean handled = isCurrentTable() && manualClick(mouseX, mouseY, button);
        int listeners = Constants.UI_BACKEND == null ? -1 : Constants.UI_BACKEND.listenerSize();
        TechTreeSystem.logInfo("Board click at ({}, {}) button={} handled={} listeners={}",
                mouseX, mouseY, button, handled, listeners);
        return handled;
    }

    public static boolean isInspectingModel() {
        return pointerTable != null && pointerTable.detailPreview.isInspecting();
    }

    public static float inspectBlend() {
        return pointerTable == null ? 0f : pointerTable.detailPreview.inspectBlend();
    }

    public static void stopInspectingModel() {
        if (pointerTable != null) {
            pointerTable.detailPreview.setInspecting(false);
        }
    }

    public static boolean tryToggleModelInspect(double mouseX, double mouseY) {
        TechTreeTableSurface surface = pointerTable;
        if (!isPointerOpen() || surface == null || !surface.isCurrentTable() || Constants.UI_BACKEND == null) {
            return false;
        }
        if (surface.detailPreview.isInspecting()) {
            surface.detailPreview.setInspecting(false);
            return true;
        }
        var router = Constants.UI_BACKEND.getInputRouter();
        router.move(mouseX, mouseY);
        var hit = router.positionOn(surface);
        if (hit == null || inRect(hit.x, hit.y, closeBounds())) return false;
        Vector3f point = tableTransform(surface.table).transformPosition(hit.x, hit.y, 0, new Vector3f());
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (!surface.detailPreview.hit(eye, new Vec3(point.x, point.y, point.z))) return false;
        surface.draggingPreview = false;
        surface.detailPreview.setInspecting(true);
        return true;
    }

    public static boolean beginPreviewDrag(double mouseX, double mouseY) {
        TechTreeTableSurface surface = pointerTable;
        if (!isPointerOpen() || surface == null || !surface.isCurrentTable()
                || surface.detailPreview.isInspecting() || Constants.UI_BACKEND == null) {
            return false;
        }
        var router = Constants.UI_BACKEND.getInputRouter();
        router.move(mouseX, mouseY);
        var hit = router.positionOn(surface);
        if (hit == null || inRect(hit.x, hit.y, closeBounds())) return false;
        Vector3f point = tableTransform(surface.table).transformPosition(hit.x, hit.y, 0, new Vector3f());
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (!surface.detailPreview.hit(eye, new Vec3(point.x, point.y, point.z))) return false;
        surface.draggingPreview = true;
        surface.previewMouseX = Minecraft.getInstance().mouseHandler.xpos();
        return true;
    }

    private void updatePreviewDrag() {
        if (!draggingPreview) return;
        var minecraft = Minecraft.getInstance();
        var window = minecraft.getWindow();
        if (!isPointerOpen() || !minecraft.isWindowActive()
                || org.lwjgl.glfw.GLFW.glfwGetMouseButton(window.getWindow(), 1) != org.lwjgl.glfw.GLFW.GLFW_PRESS) {
            draggingPreview = false;
            return;
        }
        double x = minecraft.mouseHandler.xpos();
        double delta = (x - previewMouseX) * window.getGuiScaledWidth() / window.getScreenWidth();
        previewMouseX = x;
        if (delta != 0) detailPreview.rotate(delta);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return isPointerOpen() && pointerTable == this && isCurrentTable()
                && scrollY != 0 && manualScroll(mouseX, mouseY, scrollY);
    }

    // --- hit testing ---------------------------------------------------------------------------

    private boolean manualClick(double mouseX, double mouseY, int button) {
        if (closed || !isPointerOpen() || pointerTable != this || (button != 0 && button != 1)) {
            return false;
        }
        BoardAction action = actionAt(mouseX, mouseY);
        if (action == null) return false;
        action.action().run();
        return true;
    }

    @Nullable
    private BoardAction actionAt(double x, double y) {
        int[] close = closeBounds();
        if (inRect(x, y, close)) return new BoardAction(close, this::closeBoard);
        BoardAction vehicle = BODY.vehicleAction(x, y);
        if (vehicle != null) return vehicle;

        NodeLocation focused = TechTreeScreen.getMenuFocus();
        if (focused != null && ClientTreeState.nodes().containsKey(focused)
                && !TechTreeGroupPublishPanel.needsPublish(focused.groupId())) {
            TreeSnapshot.NodeView node = ClientTreeState.nodes().get(focused);
            if (node == null) return null;
            if (inRect(x, y, TechTreeDetailPanel.BACK_HIT)) {
                return new BoardAction(TechTreeDetailPanel.BACK_HIT, TechTreeTableSurface::backToTree);
            }
            VehicleSeries prerequisite = ResearchBoardHints.linkAt(node, x, y);
            if (prerequisite != null) {
                return new BoardAction(ResearchBoardHints.linkBounds(node, prerequisite),
                        () -> BODY.selectSeries(prerequisite));
            }
            CheckResult check = node.location().equals(ClientTreeState.checkedNode()) ? ClientTreeState.lastCheck() : null;
            if (!ClientTreeState.unlocked(focused) && (check == null || check.unlockable())
                    && inRect(x, y, TechTreeDetailPanel.CONFIRM_HIT)) {
                return new BoardAction(TechTreeDetailPanel.CONFIRM_HIT, () -> confirm(node));
            }
            return null;
        }

        ResourceLocation selected = ClientTreeState.selectedGroup();
        if (TechTreeGroupPublishPanel.needsPublish(selected)) {
            return inRect(x, y, TechTreeGroupPublishPanel.CONFIRM_HIT)
                    ? new BoardAction(TechTreeGroupPublishPanel.CONFIRM_HIT, () -> publish(selected)) : null;
        }

        int[] rail = {BoardMetrics.SCROLL_X, BODY.gridY(), BoardMetrics.SCROLL_W, BODY.windowHeight()};
        if (rowsTotal > rowsVisible && inRect(x, y, rail)) {
            return new BoardAction(rail, () -> clickRail(x, y));
        }

        if (selected == null || x < 0 || y < 0) return null;
        Map<NodeLocation, int[]> layout = BODY.displayedLayout();
        for (NodeLocation location : layout.keySet()) {
            TreeSnapshot.NodeView node = ClientTreeState.nodes().get(location);
            if (node == null || !BODY.isNodeDrawable(location)) continue;
            int[] at = BoardMetrics.positionOf(layout, location);
            int screenY = at[1] - scrollRow * BoardMetrics.STEP_Y;
            if (!BoardMetrics.indexable(at) || !BoardMetrics.inWindow(screenY, BODY.windowHeight())) continue;
            int[] rect = {BoardMetrics.GRID_X + at[0] - BoardMetrics.HIT_PAD,
                    BODY.gridY() + screenY - BoardMetrics.HIT_PAD,
                    BoardMetrics.CELL_HIT_W, BoardMetrics.CELL_HIT_H};
            if (inRect(x, y, rect)) return new BoardAction(rect, () -> focus(node), node);
        }
        return null;
    }

    private static boolean inRect(double x, double y, int[] rect) {
        return x >= rect[0] && y >= rect[1] && x < rect[0] + rect[2] && y < rect[1] + rect[3];
    }

    // --- scrolling -----------------------------------------------------------------------------

    /**
     * Moves the plate window by whole rows.
     *
     * <p>Rows, not pixels: plates sit on a STEP_Y grid, so a pixel scroll would clip half a plate at the
     * window edge.</p>
     */
    public static boolean scrollBy(int rows) {
        int max = Math.max(0, rowsTotal - rowsVisible);
        int next = Math.max(0, Math.min(max, scrollRow + rows));
        if (next == scrollRow) return false;
        scrollRow = next;
        refresh();
        return true;
    }

    public static void resetTreeScroll() {
        scrollRow = 0;
    }

    /** Rows the window can still move. */
    public static int scrollRange() {
        return Math.max(0, rowsTotal - rowsVisible);
    }

    /** Rail hit test: click above/below the thumb pages, on the thumb jumps proportionally. */
    public static boolean clickRail(double mouseX, double mouseY) {
        if (rowsTotal <= rowsVisible) return false;
        if (mouseX < BoardMetrics.SCROLL_X || mouseX >= BoardMetrics.SCROLL_X + BoardMetrics.SCROLL_W) return false;
        if (mouseY < BODY.gridY() || mouseY >= BODY.gridY() + BODY.windowHeight()) return false;

        int thumbH = Math.max(BoardMetrics.SCROLL_MIN_THUMB,
                BODY.windowHeight() * rowsVisible / Math.max(1, rowsTotal));
        int travel = BODY.windowHeight() - thumbH;
        int thumbY = travel * scrollRow / Math.max(1, rowsTotal - rowsVisible);
        double local = mouseY - BODY.gridY();

        if (local >= thumbY && local <= thumbY + thumbH) {
            int target = travel == 0 ? 0
                    : (int) Math.round((local - thumbH / 2.0) / travel * (rowsTotal - rowsVisible));
            scrollRow = Math.max(0, Math.min(rowsTotal - rowsVisible, target));
        } else {
            int page = Math.max(1, rowsVisible - 1);
            scrollRow = Math.max(0, Math.min(rowsTotal - rowsVisible,
                    scrollRow + (local < thumbY ? -page : page)));
        }
        refresh();
        return true;
    }

    /** Wheel scrolling over the plate window; one notch is one row. */
    public static boolean manualScroll(double mouseX, double mouseY, double delta) {
        if (TechTreeScreen.getMenuFocus() != null) return false;
        if (rowsTotal <= rowsVisible) return false;
        if (mouseX < BoardMetrics.GRID_X || mouseX >= BoardMetrics.WIDTH - 4) return false;
        if (mouseY < BODY.gridY() || mouseY >= BODY.gridY() + BODY.windowHeight()) return false;
        return scrollBy(delta > 0 ? -1 : 1);
    }

    /**
     * Recomputes the row counts the window depends on, then repaints.
     *
     * <p>Called by the board after every change that can affect how many rows a group needs.</p>
     */
    public static void noteRowCounts(int total, int shown) {
        rowsTotal = total;
        rowsVisible = Math.max(1, shown);
        scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, rowsTotal - rowsVisible)));
    }

    // --- actions -------------------------------------------------------------------------------

    /**
     * Focuses a node, or returns to the tree when it is already focused.
     *
     * <p>The pre-check request colours the slots and fills the progress arrow, so it is issued here rather
     * than on the plate: one round trip per focus change.</p>
     */
    public static void focus(TreeSnapshot.NodeView node) {
        if (node.location().equals(TechTreeScreen.getMenuFocus())) {
            backToTree();
            return;
        }
        TechTreeScreen.setMenuFocus(node.location());
        refresh();
        TechTreeRpc.canUnlock().request(node.location().toString()).thenAccept(result -> {
            ClientTreeState.applyCheck(node.location(), result);
            Minecraft.getInstance().execute(TechTreeTableSurface::refresh);
        });
    }

    /** Leaves the detail pane; the board keeps its group. */
    public static void backToTree() {
        TechTreeScreen.clearMenuFocus();
        refresh();
    }

    /** Confirms the focused node; the answer is the authoritative snapshot. */
    public static void confirm(TreeSnapshot.NodeView node) {
        TechTreeRpc.unlockNode().request(node.location().toString()).whenComplete((snapshot, error) -> {
            if (error != null) {
                TechTreeSystem.logWarn("Tech tree unlock failed for " + node.location(), error);
                return;
            }
            Minecraft.getInstance().execute(() -> {
                ClientTreeState.apply(snapshot);
                ClientTreeState.applyCheck(node.location(), CheckResult.empty());
                refresh();
            });
        });
    }

    /** Publishes the selected group (the tree's one group-level action). */
    public static void publish(@Nullable ResourceLocation group) {
        if (group == null) return;
        TechTreeRpc.unlockGroup().request(group.toString()).whenComplete((snapshot, error) -> {
            if (error != null) {
                TechTreeSystem.logWarn("Tech tree group publish failed for " + group, error);
                return;
            }
            Minecraft.getInstance().execute(() -> {
                ClientTreeState.apply(snapshot);
                refresh();
            });
        });
    }
}
