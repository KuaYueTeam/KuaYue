package cn.kycraft.kuayue.content.tech_tree.screen;

import cn.kycraft.kuayue.content.creative_tab.KuayueCreativeTab;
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
import cn.kycraft.kuayue.content.tech_tree.TechTreeSystem;
import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;
import cn.kycraft.kuayue.content.tech_tree.VehicleSeries;

import cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiInputScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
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
 * World-space host of the blueprint table UI. Owns the table lifecycle (mount, cull, RPC, preview
 * model), routes world-space input between the blueprint home page ({@link TechTreeHomeView}) and
 * the tech tree board ({@link BoardView}), and reports the active view to
 * {@link ViewPortController} through {@link #activeTableView()}.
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

    /** World size of one GUI pixel; also used by {@link ViewPortController} to frame the board. */
    static final float PIXEL = 0.0045f * 0.875f * BoardMetrics.UI_SCALE * 0.875f;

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

    /** Which page the focused table shows: the blueprint home or the tech tree board. */
    private enum View { HOME, TREE }

    private final BlueprintTableBlockEntity table;
    private final TechTreeHomeView home;
    private View view = View.HOME;
    private Renderable attached;
    private boolean closed = true;
    private final ResearchBoardHints researchHints = new ResearchBoardHints();

    @Nullable
    private static TechTreeTableSurface pointerTable;
    @Nullable
    private static WorldUiInputScreen pointerScreen;
    private static boolean serverSessionOpen;

    private static final int CLOSE_WIDTH = 62;
    private static final int[] CENTER_CLOSE_HIT = {(BoardMetrics.WIDTH - CLOSE_WIDTH) / 2, 2, CLOSE_WIDTH, 13};

    /** Board-space centre of the 3D preview pane in the tech tree view. */
    private static final float TREE_PREVIEW_X = BoardMetrics.WIDTH * 0.75f;
    private static final float TREE_PREVIEW_Y = BoardMetrics.HEIGHT * 0.43f;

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
    /** Page whose primary schematic is currently mounted for the home view. */
    @Nullable
    private KuayueCreativeTab.Page homePreviewPage;
    /** True while the home page is being rendered, so preview rebinds are deferred out of the pass. */
    private boolean renderingHome;

    /** Last distance check result; the backend asks every frame, the check only runs on movement. */
    private double lastCullCheck = -1;
    private boolean visibleInRange;

    private TechTreeTableSurface(BlueprintTableBlockEntity table) {
        this.table = table;
        this.home = new TechTreeHomeView(this::closeBoard, this::enterTree, this::homeSelectionChanged);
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
        surface.view = View.HOME;
        surface.home.show();
        surface.closed = false;
        surface.attach();
        boolean lampFlickered = table.onUiOpened();
        ensureSnapshot();
        pointerTable = surface;
        ViewPortController.beginIntro(lampFlickered);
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

    /**
     * Camera frame of the currently focused table view for {@link ViewPortController}.
     *
     * @return board center, preview center and table yaw, or {@code null} when no table is open
     */
    @Nullable
    static ViewPortController.TableView activeTableView() {
        if (pointerTable == null || !pointerTable.isCurrentTable()) return null;
        BlueprintTableBlockEntity table = pointerTable.table;
        Matrix4f transform = tableTransform(table);
        Vector3f center = transform.transformPosition(
                BoardMetrics.WIDTH * 0.5f, BoardMetrics.HEIGHT * 0.5f, 0, new Vector3f());
        Vector3f previewCenter = pointerTable.view == View.HOME
                ? transform.transformPosition(
                        TechTreeHomeView.MAIN_CENTER_X, TechTreeHomeView.MAIN_CENTER_Y, 0, new Vector3f())
                : transform.transformPosition(TREE_PREVIEW_X, TREE_PREVIEW_Y, 0, new Vector3f());
        return new ViewPortController.TableView(
                new Vec3(center.x, center.y, center.z),
                new Vec3(previewCenter.x, previewCenter.y, previewCenter.z),
                table.yaw());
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
        ViewPortController.reset();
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
        researchHints.reset();
        closePreview();
        home.dispose();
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
            if (!surface.closed && surface.isCurrentTable()) {
                if (surface.view == View.HOME) {
                    surface.updateHomePreview();
                } else {
                    surface.updateDetailPreview(file);
                }
            } else {
                surface.closePreview();
            }
        }
    }

    private void updateDetailPreview(@Nullable ResourceLocation file) {
        if (java.util.Objects.equals(previewFile, file) && homePreviewPage == null) return;
        previewFile = file;
        homePreviewPage = null;
        if (file == null) {
            detailPreview.close();
        } else {
            Vector3f previewCenter = tableTransform(table).transformPosition(
                    TREE_PREVIEW_X, TREE_PREVIEW_Y, 0, new Vector3f());
            Vec3 anchor = new Vec3(previewCenter.x,
                    table.getBlockPos().getY() + TechTreeBoard.TOP_Y + BlueprintBlockRenderer.TOP_LIFT,
                    previewCenter.z);
            detailPreview.bind(table.getBlockPos(), file, table.yaw(), anchor);
        }
    }

    /** Re-mounts the home preview after a pack/parcel selection change, deferred while rendering. */
    private void homeSelectionChanged() {
        if (view != View.HOME || closed) return;
        if (renderingHome) {
            Minecraft.getInstance().execute(this::updateHomePreview);
        } else {
            updateHomePreview();
        }
    }

    /** Mounts the selected home-page parcel blueprint above the central canvas. */
    private void updateHomePreview() {
        if (view != View.HOME || closed) return;
        KuayueCreativeTab.Page target = home.selectedPage();
        if (homePreviewPage == target && previewFile == null) return;
        homePreviewPage = target;
        previewFile = null;
        detailPreview.close();
        if (target == null || target.getSchematicPaths().isEmpty()) return;
        StructureTemplate template = target.getPrimarySchematic().orElse(null);
        if (template == null) return;
        Vector3f previewCenter = tableTransform(table).transformPosition(
                TechTreeHomeView.MAIN_CENTER_X, TechTreeHomeView.MAIN_CENTER_Y, 0, new Vector3f());
        Vec3 anchor = new Vec3(previewCenter.x,
                table.getBlockPos().getY() + TechTreeBoard.TOP_Y + BlueprintBlockRenderer.TOP_LIFT,
                previewCenter.z);
        detailPreview.bind(table.getBlockPos(), template, table.yaw(), anchor);
    }

    /** Drops whichever preview (tree blueprint or home model) is mounted and resets its key. */
    private void closePreview() {
        previewFile = null;
        homePreviewPage = null;
        detailPreview.close();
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
        if (view == View.HOME) {
            renderingHome = true;
            try {
                home.render(graphics, mouseX, mouseY, partialTick);
            } finally {
                renderingHome = false;
            }
            graphics.flush();
            return;
        }
        BODY.render(graphics, mouseX, mouseY, partialTick);
        renderHeader(graphics);
        BoardAction hovered = actionAt(mouseX, mouseY);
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
        graphics.flush();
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
        ViewPortController.beginExit();
        table.onUiClosed();
        detach();
        if (wasOpen) notifyServerClose();
        TechTreeScreen.clearMenuFocus();
        refresh();
    }

    private void enterTree() {
        closePreview();
        home.dispose();
        view = View.TREE;
        TechTreeScreen.clearMenuFocus();
        ClientTreeState.selectGroup(VehicleSeries.GROUP);
        BODY.selectMaterials();
        resetTreeScroll();
        refresh();
    }

    private void showHome() {
        view = View.HOME;
        TechTreeScreen.clearMenuFocus();
        closePreview();
        researchHints.reset();
        home.show();
        refresh();
    }

    /**
     * Returns the focused board from the tech tree page to the blueprint home page.
     *
     * @return {@code true} when the board switched back to the home page
     */
    public static boolean escapeToHome() {
        TechTreeTableSurface surface = pointerTable;
        if (surface == null || surface.view == View.HOME) return false;
        surface.showHome();
        return true;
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

    /**
     * Enters free view when the screen-space click lands on the mounted 3D preview model.
     *
     * @param mouseX mouse X in screen GUI pixels
     * @param mouseY mouse Y in screen GUI pixels
     * @return {@code true} when the click hit the preview and free view was entered
     */
    public static boolean tryEnterFreeViewFromPreview(double mouseX, double mouseY) {
        TechTreeTableSurface surface = pointerTable;
        if (!isPointerOpen() || surface == null || !surface.isCurrentTable()
                || ViewPortController.isFreeView() || Constants.UI_BACKEND == null) {
            return false;
        }
        var router = Constants.UI_BACKEND.getInputRouter();
        router.move(mouseX, mouseY);
        var hit = router.positionOn(surface);
        if (hit == null || inRect(hit.x, hit.y, closeBoundsFor(surface))) return false;
        Vector3f point = tableTransform(surface.table).transformPosition(hit.x, hit.y, 0, new Vector3f());
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (!surface.detailPreview.hit(eye, new Vec3(point.x, point.y, point.z))) return false;
        return ViewPortController.enterFreeView();
    }

    private static int[] closeBoundsFor(TechTreeTableSurface surface) {
        return surface.view == View.HOME ? TechTreeHomeView.closeBounds() : closeBounds();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!isPointerOpen() || pointerTable != this || !isCurrentTable() || scrollY == 0) {
            return false;
        }
        if (view == View.HOME) {
            return home.scroll(mouseX, mouseY, scrollY);
        }
        return manualScroll(mouseX, mouseY, scrollY);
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
        if (view == View.HOME) return home.actionAt(x, y);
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
