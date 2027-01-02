package cn.kycraft.kuayue.content.tech_tree.screen;

import cn.kycraft.kuayue.client.ClientCameraPose;
import cn.kycraft.kuayue.content.tech_tree.board.BoardMetrics;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Controls the player's camera while a blueprint table viewport is active: intro, locked table
 * framing, free-view orbit camera and exit animation. {@link TechTreeTableSurface} calls
 * {@link #beginIntro(boolean)}/{@link #beginExit()}; {@link #pointerCamera(Camera)} is installed as
 * the {@link ClientCameraPose} provider. Both locked and free views use {@link OrbitParameters}.
 */
public final class ViewPortController {

    /** Delay before the intro starts while the table lamp finishes flickering. */
    private static final long INTRO_DELAY_MS = 800L;
    /** Duration of the intro from the player's eye to the open table view. */
    private static final long INTRO_DURATION_MS = 1100L;
    /** Duration of the exit from the last table view pose back to the player's eye. */
    private static final long EXIT_DURATION_MS = 850L;
    /** Duration of the animation from the locked view into the default free view. */
    private static final long FREE_ENTER_DURATION_MS = 450L;
    /** Duration of the reset-camera animation inside free view. */
    private static final long FREE_RESET_DURATION_MS = 350L;
    /** Duration of the exit animation from free view back to the locked table view. */
    private static final long FREE_EXIT_DURATION_MS = 500L;

    /** Camera pitch looking down at the board. */
    private static final float BOARD_PITCH = 75f;
    /** Fraction of the viewport the board fills at the open pose. */
    private static final double BOARD_VIEWPORT_FILL = 0.95;

    /** Extra height of the intro path at its midpoint, in world blocks. */
    private static final double INTRO_ARC = 0.20;
    /** Extra height of the exit path at its midpoint, in world blocks. */
    private static final double EXIT_ARC = 0.12;

    // --- free view ----------------------------------------------------------------------------
    /** Camera pitch is always kept inside this range so the view never flips over the poles. */
    private static final double HARD_MIN_PITCH = -89.0;
    private static final double HARD_MAX_PITCH = 89.0;
    /** Zoom factor safety range; normal callers bound zoom more tightly through limits. */
    private static final double HARD_MIN_ZOOM = 1.0e-3;
    private static final double HARD_MAX_ZOOM = 1.0e3;
    /** Lower bound for orbit distances so the camera never sits on its pivot. */
    private static final double MIN_ORBIT_DISTANCE = 1.0e-4;

    /** Space left around the screen-space free-view HUD, in GUI pixels. */
    private static final int HUD_MARGIN = 10;
    private static final int HUD_PANEL_HEIGHT = 18;
    private static final int HUD_PADDING = 7;
    private static final int HUD_GAP = 8;
    private static final int HUD_RESET_HEIGHT = 14;
    private static final int HUD_RESET_MIN_WIDTH = 44;
    private static final int HUD_BACKGROUND = 0xCC132033;

    // --- intro state --------------------------------------------------------------------------
    private static long introStartMillis;
    private static long introDelayMillis;
    @Nullable
    private static Vec3 introStartPos;
    private static float introStartYaw;
    private static float introStartPitch;

    // --- exit state ---------------------------------------------------------------------------
    private static long exitStartMillis;
    @Nullable
    private static Vec3 exitStartPos;
    private static float exitStartYaw;
    private static float exitStartPitch;

    /** Last pose applied for the open table; the exit transition starts from it. */
    @Nullable
    private static Vec3 lastTablePos;
    private static float lastTableYaw;
    private static float lastTablePitch;

    // --- free view state ----------------------------------------------------------------------
    private static boolean freeViewActive;
    @Nullable
    private static Vec3 freeViewDefaultCenter;
    @Nullable
    private static OrbitParameters freeViewOrbit;
    @Nullable
    private static FreeViewTransition freeViewTransition;
    /** Distance corresponding to zoom factor {@code 1.0} for the active free view. */
    private static double freeViewBaseDistance;
    private static FreeViewLimits freeViewLimits = FreeViewLimits.DEFAULT;

    // --- free-to-locked return state ----------------------------------------------------------
    private static long returnStartMillis;
    @Nullable
    private static OrbitParameters returnStartOrbit;

    private ViewPortController() {
    }

    /**
     * Snapshot of the open table view for one camera frame.
     *
     * @param center        world-space board-plane center; the locked view orbits this point
     * @param previewCenter world-space center of the active view's 3D preview widget
     * @param tableYaw      table yaw in degrees
     */
    public record TableView(Vec3 center, Vec3 previewCenter, float tableYaw) {
    }

    /**
     * Orbit-camera parameters: the camera sits {@code distance} from {@code center} on the sphere
     * given by vanilla yaw/pitch (degrees) and looks at {@code center}.
     *
     * @param center   world-space orbit pivot
     * @param yaw      camera yaw in degrees
     * @param pitch    camera pitch in degrees
     * @param distance positive distance from pivot to camera
     */
    public record OrbitParameters(Vec3 center, double yaw, double pitch, double distance) {

        public OrbitParameters {
            Objects.requireNonNull(center, "center");
            if (!Double.isFinite(yaw) || !Double.isFinite(pitch)) {
                throw new IllegalArgumentException("yaw and pitch must be finite");
            }
            if (!Double.isFinite(distance) || distance <= 0.0) {
                throw new IllegalArgumentException("distance must be positive and finite: " + distance);
            }
        }

        /** @return world-space camera position on the orbit sphere */
        public Vec3 cameraPosition() {
            return center.subtract(Vec3.directionFromRotation((float) pitch, (float) yaw).scale(distance));
        }

        /** @return camera pose looking at the orbit pivot */
        public ClientCameraPose pose() {
            return new ClientCameraPose(cameraPosition(), (float) yaw, (float) pitch);
        }
    }

    /** Free-view orbit animation from {@code from} to {@code to} over {@code durationMillis}. */
    private record FreeViewTransition(OrbitParameters from, OrbitParameters to,
                                      long startMillis, long durationMillis) {
    }

    /**
     * Optional per-axis bounds for the free-view camera; {@code null} leaves that side unbounded.
     * Yaw/pitch are degrees in the vanilla camera convention; zoom is a factor relative to the
     * entry distance ({@code >1} closer, {@code <1} farther). Pitch is always clamped to
     * {@code (-90, 90)} and zoom stays positive.
     *
     * @param minYaw   minimum yaw in degrees, or {@code null}
     * @param maxYaw   maximum yaw in degrees, or {@code null}
     * @param minPitch minimum pitch in degrees, or {@code null}
     * @param maxPitch maximum pitch in degrees, or {@code null}
     * @param minZoom  minimum zoom factor, or {@code null}
     * @param maxZoom  maximum zoom factor, or {@code null}
     */
    public record FreeViewLimits(@Nullable Double minYaw, @Nullable Double maxYaw,
                                 @Nullable Double minPitch, @Nullable Double maxPitch,
                                 @Nullable Double minZoom, @Nullable Double maxZoom) {

        /** Default bounds: free yaw, pitch {@code 10..89} degrees, zoom {@code 0.25..4.0}. */
        public static final FreeViewLimits DEFAULT =
                new FreeViewLimits(null, null, 10.0, 89.0, 0.25, 4.0);

        /** No configured bounds beyond the controller's hard pitch and zoom safety limits. */
        public static final FreeViewLimits UNLIMITED =
                new FreeViewLimits(null, null, null, null, null, null);

        public FreeViewLimits {
            requireFinite("minYaw", minYaw);
            requireFinite("maxYaw", maxYaw);
            requireFinite("minPitch", minPitch);
            requireFinite("maxPitch", maxPitch);
            requirePositive("minZoom", minZoom);
            requirePositive("maxZoom", maxZoom);
            requireOrder("yaw", minYaw, maxYaw);
            requireOrder("pitch", minPitch, maxPitch);
            requireOrder("zoom", minZoom, maxZoom);
        }

        /**
         * @param min minimum yaw in degrees
         * @param max maximum yaw in degrees
         * @return copy with yaw bounds replaced
         */
        public FreeViewLimits withYawLimit(double min, double max) {
            return withYawLimit(Double.valueOf(min), Double.valueOf(max));
        }

        /**
         * @param min minimum yaw in degrees, or {@code null}
         * @param max maximum yaw in degrees, or {@code null}
         * @return copy with yaw bounds replaced
         */
        public FreeViewLimits withYawLimit(@Nullable Double min, @Nullable Double max) {
            return new FreeViewLimits(min, max, minPitch, maxPitch, minZoom, maxZoom);
        }

        /**
         * @param min minimum pitch in degrees
         * @param max maximum pitch in degrees
         * @return copy with pitch bounds replaced
         */
        public FreeViewLimits withPitchLimit(double min, double max) {
            return withPitchLimit(Double.valueOf(min), Double.valueOf(max));
        }

        /**
         * @param min minimum pitch in degrees, or {@code null}
         * @param max maximum pitch in degrees, or {@code null}
         * @return copy with pitch bounds replaced
         */
        public FreeViewLimits withPitchLimit(@Nullable Double min, @Nullable Double max) {
            return new FreeViewLimits(minYaw, maxYaw, min, max, minZoom, maxZoom);
        }

        /**
         * @param min minimum zoom factor
         * @param max maximum zoom factor
         * @return copy with zoom bounds replaced
         */
        public FreeViewLimits withZoomLimit(double min, double max) {
            return withZoomLimit(Double.valueOf(min), Double.valueOf(max));
        }

        /**
         * @param min minimum zoom factor, or {@code null}
         * @param max maximum zoom factor, or {@code null}
         * @return copy with zoom bounds replaced
         */
        public FreeViewLimits withZoomLimit(@Nullable Double min, @Nullable Double max) {
            return new FreeViewLimits(minYaw, maxYaw, minPitch, maxPitch, min, max);
        }

        private static void requireFinite(String name, @Nullable Double value) {
            if (value != null && !Double.isFinite(value)) {
                throw new IllegalArgumentException(name + " must be finite: " + value);
            }
        }

        private static void requirePositive(String name, @Nullable Double value) {
            if (value != null && (!Double.isFinite(value) || value <= 0.0)) {
                throw new IllegalArgumentException(name + " must be positive: " + value);
            }
        }

        private static void requireOrder(String axis, @Nullable Double min, @Nullable Double max) {
            if (min != null && max != null && min > max) {
                throw new IllegalArgumentException(
                        axis + " min limit " + min + " exceeds max limit " + max);
            }
        }
    }

    /**
     * Starts the camera intro from the current camera pose onto the table.
     *
     * @param delayed whether to wait for the table lamp flicker before moving
     */
    public static void beginIntro(boolean delayed) {
        Minecraft minecraft = Minecraft.getInstance();
        Camera camera = minecraft.gameRenderer.getMainCamera();
        clearFreeViewState();
        clearReturnState();
        exitStartPos = null;
        introStartPos = camera.getPosition();
        introStartYaw = camera.getYRot();
        introStartPitch = camera.getXRot();
        lastTablePos = introStartPos;
        lastTableYaw = introStartYaw;
        lastTablePitch = introStartPitch;
        introDelayMillis = delayed ? INTRO_DELAY_MS : 0L;
        introStartMillis = System.currentTimeMillis();
    }

    /** Starts the exit transition from the last table pose back to the player's eye, cancelling other transitions. */
    public static void beginExit() {
        if (lastTablePos != null) {
            exitStartPos = lastTablePos;
            exitStartYaw = lastTableYaw;
            exitStartPitch = lastTablePitch;
            exitStartMillis = System.currentTimeMillis();
        } else {
            exitStartPos = null;
            exitStartMillis = 0L;
        }
        introStartPos = null;
        clearFreeViewState();
        clearReturnState();
    }

    /** Drops every transition, free-view state and cached table pose, e.g. on world unload. */
    public static void reset() {
        clearFreeViewState();
        clearReturnState();
        introStartPos = null;
        introStartMillis = 0L;
        introDelayMillis = 0L;
        exitStartPos = null;
        exitStartMillis = 0L;
        lastTablePos = null;
        lastTableYaw = 0f;
        lastTablePitch = 0f;
    }

    // --- free view ----------------------------------------------------------------------------

    /**
     * Enters free view around the 3D preview widget's center with {@link FreeViewLimits#DEFAULT},
     * animating from the current camera pose over {@value #FREE_ENTER_DURATION_MS} ms.
     *
     * @return {@code true} when free view is active
     */
    public static boolean enterFreeView() {
        return enterFreeView(FreeViewLimits.DEFAULT);
    }

    /**
     * Enters free view around the 3D preview widget's center with the given limits.
     *
     * @param limits per-axis bounds; {@code null} selects {@link FreeViewLimits#DEFAULT}
     * @return {@code true} when free view is active
     */
    public static boolean enterFreeView(@Nullable FreeViewLimits limits) {
        return enterFreeView(null, limits);
    }

    /**
     * Enters free view around {@code center} with the given limits, animating from the current
     * camera pose. Returns {@code false} when no valid table is open; returns {@code true} if free
     * view is already active.
     *
     * @param center orbit pivot, or {@code null} for the active view's 3D preview widget center
     * @param limits per-axis bounds; {@code null} selects {@link FreeViewLimits#DEFAULT}
     * @return {@code true} when free view is active
     */
    public static boolean enterFreeView(@Nullable Vec3 center, @Nullable FreeViewLimits limits) {
        if (!TechTreeTableSurface.isPointerOpen()) return false;
        TableView view = TechTreeTableSurface.activeTableView();
        if (view == null) return false;
        if (freeViewActive) return true;

        Minecraft minecraft = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        FreeViewLimits effective = limits == null ? FreeViewLimits.DEFAULT : limits;
        Vec3 pivot = center != null ? center : view.previewCenter();
        double baseDistance = Math.max(boardCameraDistance(minecraft), MIN_ORBIT_DISTANCE);
        OrbitParameters target = defaultFreeOrbit(view, pivot, baseDistance, effective);

        // Derive an orbit that reproduces the visible camera pose exactly at t = 0: the orbit
        // centre is placed one target-distance along the current look direction.
        Camera camera = minecraft.gameRenderer.getMainCamera();
        Vec3 cameraPos = camera.getPosition();
        float cameraYaw = camera.getYRot();
        float cameraPitch = camera.getXRot();
        Vec3 look = Vec3.directionFromRotation(cameraPitch, cameraYaw);
        OrbitParameters start = new OrbitParameters(
                cameraPos.add(look.scale(target.distance())),
                cameraYaw,
                cameraPitch,
                target.distance());

        clearFreeViewState();
        clearReturnState();
        introStartPos = null;
        freeViewActive = true;
        freeViewDefaultCenter = pivot;
        freeViewBaseDistance = baseDistance;
        freeViewLimits = effective;
        freeViewOrbit = target;
        freeViewTransition = new FreeViewTransition(start, target, now, FREE_ENTER_DURATION_MS);
        return true;
    }

    /**
     * Animates free view back to its default pivot, yaw, pitch and zoom while staying in free view.
     * Does nothing unless free view is active.
     */
    public static void resetFreeViewCamera() {
        if (!freeViewActive || freeViewOrbit == null) return;
        TableView view = TechTreeTableSurface.activeTableView();
        if (view == null) return;
        long now = System.currentTimeMillis();
        OrbitParameters current = sampleFreeViewOrbit(now);
        Vec3 center = freeViewDefaultCenter != null ? freeViewDefaultCenter : view.previewCenter();
        OrbitParameters target = defaultFreeOrbit(view, center, freeViewBaseDistance, freeViewLimits);
        freeViewOrbit = target;
        freeViewTransition = new FreeViewTransition(current, target, now, FREE_RESET_DURATION_MS);
    }

    /**
     * Leaves free view and animates back to the locked table view from the currently visible pose.
     * Does nothing when free view is not active.
     */
    public static void exitFreeView() {
        if (!freeViewActive) return;
        long now = System.currentTimeMillis();
        returnStartOrbit = sampleFreeViewOrbit(now);
        returnStartMillis = now;
        clearFreeViewState();
    }

    /** @return whether the free-view orbit camera is currently active */
    public static boolean isFreeView() {
        return freeViewActive;
    }

    /**
     * Rotates around the free-view pivot, clamped to the active limits.
     *
     * @param deltaYawDegrees   yaw change in degrees (positive follows increasing vanilla yaw)
     * @param deltaPitchDegrees pitch change in degrees (positive raises the camera)
     */
    public static void rotateFreeView(double deltaYawDegrees, double deltaPitchDegrees) {
        if (!freeViewActive) return;
        long now = System.currentTimeMillis();
        commitFreeViewTransition(now);
        OrbitParameters orbit = freeViewOrbit;
        if (orbit == null) return;
        double yaw = orbit.yaw();
        double pitch = orbit.pitch();
        if (Double.isFinite(deltaYawDegrees)) {
            yaw = clampYaw(yaw + deltaYawDegrees, freeViewLimits);
        }
        if (Double.isFinite(deltaPitchDegrees)) {
            pitch = clampPitch(pitch + deltaPitchDegrees, freeViewLimits);
        }
        freeViewOrbit = new OrbitParameters(orbit.center(), yaw, pitch, orbit.distance());
    }

    /**
     * Sets the free-view yaw, clamped to the active limits. Ignored unless free view is active.
     *
     * @param yawDegrees absolute yaw in degrees
     */
    public static void setFreeViewYaw(double yawDegrees) {
        if (!freeViewActive || !Double.isFinite(yawDegrees)) return;
        long now = System.currentTimeMillis();
        commitFreeViewTransition(now);
        OrbitParameters orbit = freeViewOrbit;
        if (orbit == null) return;
        freeViewOrbit = new OrbitParameters(
                orbit.center(), clampYaw(yawDegrees, freeViewLimits), orbit.pitch(), orbit.distance());
    }

    /**
     * Sets the free-view pitch, clamped to the active limits. Ignored unless free view is active.
     *
     * @param pitchDegrees absolute pitch in degrees
     */
    public static void setFreeViewPitch(double pitchDegrees) {
        if (!freeViewActive || !Double.isFinite(pitchDegrees)) return;
        long now = System.currentTimeMillis();
        commitFreeViewTransition(now);
        OrbitParameters orbit = freeViewOrbit;
        if (orbit == null) return;
        freeViewOrbit = new OrbitParameters(
                orbit.center(), orbit.yaw(), clampPitch(pitchDegrees, freeViewLimits), orbit.distance());
    }

    /**
     * Multiplies the free-view zoom factor, clamped to the active limits ({@code >1} moves closer).
     *
     * @param factor positive zoom multiplier
     */
    public static void zoomFreeView(double factor) {
        if (!freeViewActive || !Double.isFinite(factor) || factor <= 0.0) return;
        long now = System.currentTimeMillis();
        commitFreeViewTransition(now);
        OrbitParameters orbit = freeViewOrbit;
        if (orbit == null) return;
        double zoom = (freeViewBaseDistance / orbit.distance()) * factor;
        if (!Double.isFinite(zoom)) {
            zoom = zoom > 0.0 ? HARD_MAX_ZOOM : HARD_MIN_ZOOM;
        }
        freeViewOrbit = orbitWithZoom(orbit, zoom);
    }

    /**
     * Sets the absolute free-view zoom factor, clamped to the active limits.
     *
     * @param zoom zoom factor relative to the default free-view distance
     */
    public static void setFreeViewZoom(double zoom) {
        if (!freeViewActive || Double.isNaN(zoom)) return;
        long now = System.currentTimeMillis();
        commitFreeViewTransition(now);
        OrbitParameters orbit = freeViewOrbit;
        if (orbit == null) return;
        freeViewOrbit = orbitWithZoom(orbit, zoom);
    }

    /** @return current free-view yaw in degrees */
    public static double freeViewYaw() {
        if (!freeViewActive) return 0.0;
        return sampleFreeViewOrbit(System.currentTimeMillis()).yaw();
    }

    /** @return current free-view pitch in degrees */
    public static double freeViewPitch() {
        if (!freeViewActive) return 0.0;
        return sampleFreeViewOrbit(System.currentTimeMillis()).pitch();
    }

    /** @return current free-view zoom factor relative to the default free-view distance */
    public static double freeViewZoom() {
        if (!freeViewActive || freeViewBaseDistance <= 0.0) return 1.0;
        double distance = sampleFreeViewOrbit(System.currentTimeMillis()).distance();
        if (distance <= 0.0) return 1.0;
        return freeViewBaseDistance / distance;
    }

    /** @return the world-space orbit pivot while free view is active, otherwise {@code null} */
    @Nullable
    public static Vec3 freeViewCenter() {
        if (!freeViewActive) return null;
        return sampleFreeViewOrbit(System.currentTimeMillis()).center();
    }

    /** @return the limits in force for the active free view */
    public static FreeViewLimits freeViewLimits() {
        return freeViewLimits;
    }

    /**
     * Handles a free-view click: resets the camera when the HUD reset button is clicked and consumes
     * every click so it cannot reach the board beneath.
     *
     * @param mouseX mouse X in GUI pixels
     * @param mouseY mouse Y in GUI pixels
     * @return {@code true} when free view was active and consumed the click
     */
    public static boolean handleFreeViewClick(double mouseX, double mouseY) {
        if (!freeViewActive || !TechTreeTableSurface.isPointerOpen()) return false;
        HudLayout layout = hudLayout();
        if (mouseX >= layout.resetX() && mouseX < layout.resetX() + layout.resetWidth()
                && mouseY >= layout.resetY() && mouseY < layout.resetY() + layout.resetHeight()) {
            resetFreeViewCamera();
        }
        return true;
    }

    /**
     * Draws the screen-space free-view HUD: title, reset button and controls hint.
     *
     * @param graphics GUI graphics to draw into
     * @param mouseX   mouse X in GUI pixels, for reset button hover feedback
     * @param mouseY   mouse Y in GUI pixels, for reset button hover feedback
     */
    public static void renderFreeViewOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!freeViewActive) return;
        var font = Minecraft.getInstance().font;
        Component title = Component.translatableWithFallback("tech_tree.free_view.title", "Free View");
        Component reset = Component.translatableWithFallback("tech_tree.free_view.reset", "Reset Camera");
        Component hint = Component.translatableWithFallback(
                "tech_tree.free_view.hint",
                "Drag to rotate · Scroll to zoom · ESC to exit");
        HudLayout layout = hudLayout();

        graphics.fill(layout.panelX, layout.panelY,
                layout.panelX + layout.panelWidth, layout.panelY + layout.panelHeight,
                HUD_BACKGROUND);
        graphics.renderOutline(layout.panelX, layout.panelY,
                layout.panelWidth, layout.panelHeight, WarThunderTheme.BORDER_BRIGHT);
        graphics.drawString(font, title,
                layout.panelX + HUD_PADDING,
                layout.panelY + (HUD_PANEL_HEIGHT - 8) / 2,
                WarThunderTheme.TEXT_PRIMARY, false);

        boolean hover = mouseX >= layout.resetX && mouseX < layout.resetX + layout.resetWidth
                && mouseY >= layout.resetY && mouseY < layout.resetY + layout.resetHeight;
        graphics.fill(layout.resetX, layout.resetY,
                layout.resetX + layout.resetWidth, layout.resetY + layout.resetHeight,
                hover ? WarThunderTheme.HOVER_FILL : WarThunderTheme.CLOSE_BG);
        graphics.renderOutline(layout.resetX, layout.resetY,
                layout.resetWidth, layout.resetHeight,
                hover ? WarThunderTheme.HOVER_OUTLINE : WarThunderTheme.BORDER_BRIGHT);
        graphics.drawString(font, reset,
                layout.resetX + (layout.resetWidth - font.width(reset)) / 2,
                layout.resetY + (HUD_RESET_HEIGHT - 8) / 2,
                hover ? WarThunderTheme.TEXT_GOLD : WarThunderTheme.TEXT_PRIMARY, false);

        graphics.drawString(font, hint,
                layout.panelX,
                layout.panelY + HUD_PANEL_HEIGHT + 4,
                WarThunderTheme.TEXT_SECONDARY, false);
    }

    private record HudLayout(int panelX, int panelY, int panelWidth, int panelHeight,
                             int resetX, int resetY, int resetWidth, int resetHeight) {
    }

    private static HudLayout hudLayout() {
        var font = Minecraft.getInstance().font;
        Component title = Component.translatableWithFallback("tech_tree.free_view.title", "Free View");
        Component reset = Component.translatableWithFallback("tech_tree.free_view.reset", "Reset Camera");
        int titleWidth = font.width(title);
        int resetWidth = Math.max(HUD_RESET_MIN_WIDTH, font.width(reset) + 12);
        int panelWidth = HUD_PADDING + titleWidth + HUD_GAP + resetWidth + HUD_PADDING;
        int panelX = HUD_MARGIN;
        int panelY = HUD_MARGIN;
        int resetX = panelX + HUD_PADDING + titleWidth + HUD_GAP;
        int resetY = panelY + (HUD_PANEL_HEIGHT - HUD_RESET_HEIGHT) / 2;
        return new HudLayout(panelX, panelY, panelWidth, HUD_PANEL_HEIGHT,
                resetX, resetY, resetWidth, HUD_RESET_HEIGHT);
    }

    private static void clearFreeViewState() {
        freeViewActive = false;
        freeViewDefaultCenter = null;
        freeViewOrbit = null;
        freeViewTransition = null;
        freeViewBaseDistance = 0.0;
        freeViewLimits = FreeViewLimits.DEFAULT;
    }

    private static void clearReturnState() {
        returnStartOrbit = null;
        returnStartMillis = 0L;
    }

    /** Default free-view orbit parameters around {@code center}, clamped to {@code limits}. */
    private static OrbitParameters defaultFreeOrbit(TableView view, Vec3 center,
                                                    double baseDistance, FreeViewLimits limits) {
        double zoom = clampZoom(1.0, limits);
        double distance = baseDistance / zoom;
        if (!Double.isFinite(distance) || distance <= 0.0) distance = baseDistance;
        return new OrbitParameters(
                center,
                clampYaw(180.0 - view.tableYaw(), limits),
                clampPitch(BOARD_PITCH, limits),
                distance);
    }

    /**
     * Samples the camera orbit currently shown by free view, advancing any running enter or reset
     * transition and clearing it once finished.
     */
    private static OrbitParameters sampleFreeViewOrbit(long now) {
        FreeViewTransition transition = freeViewTransition;
        if (transition == null) {
            return freeViewOrbit != null
                    ? freeViewOrbit
                    : new OrbitParameters(Vec3.ZERO, 0.0, BOARD_PITCH, 1.0);
        }
        long elapsed = now - transition.startMillis();
        if (elapsed >= transition.durationMillis()) {
            freeViewTransition = null;
            freeViewOrbit = transition.to();
            return freeViewOrbit;
        }
        float raw = Mth.clamp(elapsed / (float) transition.durationMillis(), 0f, 1f);
        return lerpOrbit(transition.from(), transition.to(), smoothStep(raw));
    }

    /** Turns the current animated pose into the live free-view orbit so input can take over. */
    private static void commitFreeViewTransition(long now) {
        if (freeViewTransition == null) return;
        freeViewOrbit = sampleFreeViewOrbit(now);
        freeViewTransition = null;
    }

    private static OrbitParameters orbitWithZoom(OrbitParameters orbit, double zoom) {
        double clampedZoom = clampZoom(zoom, freeViewLimits);
        double distance = freeViewBaseDistance / clampedZoom;
        if (!Double.isFinite(distance) || distance <= MIN_ORBIT_DISTANCE) {
            distance = MIN_ORBIT_DISTANCE;
        }
        return new OrbitParameters(orbit.center(), orbit.yaw(), orbit.pitch(), distance);
    }

    private static double clampYaw(double yaw, FreeViewLimits limits) {
        double value = yaw;
        if (limits.minYaw() != null) value = Math.max(limits.minYaw(), value);
        if (limits.maxYaw() != null) value = Math.min(limits.maxYaw(), value);
        if (limits.minYaw() == null && limits.maxYaw() == null) {
            return Mth.wrapDegrees(value);
        }
        return value;
    }

    private static double clampPitch(double pitch, FreeViewLimits limits) {
        double value = pitch;
        if (limits.minPitch() != null) value = Math.max(limits.minPitch(), value);
        if (limits.maxPitch() != null) value = Math.min(limits.maxPitch(), value);
        return Math.max(HARD_MIN_PITCH, Math.min(HARD_MAX_PITCH, value));
    }

    private static double clampZoom(double zoom, FreeViewLimits limits) {
        double value = zoom;
        if (limits.minZoom() != null) value = Math.max(limits.minZoom(), value);
        if (limits.maxZoom() != null) value = Math.min(limits.maxZoom(), value);
        return Math.max(HARD_MIN_ZOOM, Math.min(HARD_MAX_ZOOM, value));
    }

    /**
     * Resolves the player camera pose for this frame; installed as the client camera pose provider.
     *
     * @param camera camera being set up by the client; only the main camera is handled
     * @return the pose to apply, or {@code null} to leave the vanilla camera untouched
     */
    @Nullable
    public static ClientCameraPose pointerCamera(Camera camera) {
        Minecraft minecraft = Minecraft.getInstance();
        if (camera != minecraft.gameRenderer.getMainCamera()) return null;
        long now = System.currentTimeMillis();
        if (!TechTreeTableSurface.isPointerOpen()) {
            clearFreeViewState();
            clearReturnState();
            return exitPose(minecraft, now);
        }
        TableView view = TechTreeTableSurface.activeTableView();
        if (view == null) return null;
        if (freeViewActive) return freeViewPose(now);
        if (returnStartOrbit != null) {
            ClientCameraPose returning = returnPose(minecraft, view, now);
            if (returning != null) return returning;
        }
        return tablePose(minecraft, view, now);
    }

    /** Locked table view expressed with the same orbit parameters as free view. */
    private static OrbitParameters lockedOrbit(Minecraft minecraft, TableView view) {
        return new OrbitParameters(
                view.center(),
                180.0 - view.tableYaw(),
                BOARD_PITCH,
                boardCameraDistance(minecraft));
    }

    private static ClientCameraPose freeViewPose(long now) {
        ClientCameraPose pose = sampleFreeViewOrbit(now).pose();
        lastTablePos = pose.position();
        lastTableYaw = pose.yaw();
        lastTablePitch = pose.pitch();
        return pose;
    }

    @Nullable
    private static ClientCameraPose returnPose(Minecraft minecraft, TableView view, long now) {
        OrbitParameters start = returnStartOrbit;
        if (start == null) return null;
        long elapsed = now - returnStartMillis;
        float raw = Mth.clamp(elapsed / (float) FREE_EXIT_DURATION_MS, 0f, 1f);
        if (raw >= 1f) {
            clearReturnState();
            return null;
        }
        OrbitParameters target = lockedOrbit(minecraft, view);
        ClientCameraPose pose = lerpOrbit(start, target, smoothStep(raw)).pose();
        lastTablePos = pose.position();
        lastTableYaw = pose.yaw();
        lastTablePitch = pose.pitch();
        return pose;
    }

    @Nullable
    private static ClientCameraPose exitPose(Minecraft minecraft, long now) {
        if (exitStartPos == null || minecraft.player == null) return null;
        float raw = Math.min(1f, (now - exitStartMillis) / (float) EXIT_DURATION_MS);
        if (raw >= 1f) {
            exitStartPos = null;
            return null;
        }
        ClientCameraPose player = new ClientCameraPose(
                minecraft.player.getEyePosition(),
                minecraft.player.getYRot(),
                minecraft.player.getXRot());
        return blend(new ClientCameraPose(exitStartPos, exitStartYaw, exitStartPitch),
                player, raw, EXIT_ARC);
    }

    private static ClientCameraPose tablePose(Minecraft minecraft, TableView view, long now) {
        OrbitParameters locked = lockedOrbit(minecraft, view);
        Vec3 position = locked.cameraPosition();
        float yaw = (float) locked.yaw();
        float pitch = (float) locked.pitch();

        if (introStartPos != null && introStartMillis > 0L) {
            long elapsed = now - introStartMillis - introDelayMillis;
            if (elapsed <= 0L) {
                position = introStartPos;
                yaw = introStartYaw;
                pitch = introStartPitch;
            } else {
                float raw = Math.min(1f, elapsed / (float) INTRO_DURATION_MS);
                if (raw < 1f) {
                    ClientCameraPose blended = blend(
                            new ClientCameraPose(introStartPos, introStartYaw, introStartPitch),
                            new ClientCameraPose(position, yaw, pitch), raw, INTRO_ARC);
                    position = blended.position();
                    yaw = blended.yaw();
                    pitch = blended.pitch();
                } else {
                    introStartPos = null;
                }
            }
        }

        lastTablePos = position;
        lastTableYaw = yaw;
        lastTablePitch = pitch;
        return new ClientCameraPose(position, yaw, pitch);
    }

    /**
     * Interpolates two orbit parameter sets: the pivot moves linearly, yaw takes the shortest arc,
     * pitch is linear and distance is interpolated geometrically so zooming feels uniform.
     */
    private static OrbitParameters lerpOrbit(OrbitParameters from, OrbitParameters to, float t) {
        Vec3 center = from.center().lerp(to.center(), t);
        double yaw = from.yaw() + Mth.wrapDegrees((float) (to.yaw() - from.yaw())) * t;
        double pitch = from.pitch() + (to.pitch() - from.pitch()) * t;
        double distance = from.distance() * Math.pow(to.distance() / from.distance(), t);
        return new OrbitParameters(center, yaw, pitch, distance);
    }

    /** Distance from the board centre that fits the whole board inside the current viewport. */
    private static double boardCameraDistance(Minecraft minecraft) {
        var window = minecraft.getWindow();
        double aspect = (double) Math.max(1, window.getWidth()) / Math.max(1, window.getHeight());
        double verticalSlope = Math.tan(Math.toRadians(minecraft.options.fov().get() * 0.5));
        double pitchRadians = Math.toRadians(BOARD_PITCH);
        double halfWidth = BoardMetrics.WIDTH * TechTreeTableSurface.PIXEL * 0.5;
        double halfHeight = BoardMetrics.HEIGHT * TechTreeTableSurface.PIXEL * 0.5;
        double distanceForWidth = halfWidth / (verticalSlope * aspect * BOARD_VIEWPORT_FILL);
        double distanceForHeight = halfHeight * Math.sin(pitchRadians) / (verticalSlope * BOARD_VIEWPORT_FILL);
        // The nearer edge projects larger because the camera is tilted.
        double depthToNearEdge = halfHeight * Math.cos(pitchRadians);
        return depthToNearEdge + Math.max(distanceForWidth, distanceForHeight);
    }

    /**
     * Eases and interpolates between two camera poses along a vertical arc.
     *
     * @param from starting pose
     * @param to   destination pose
     * @param raw  linear progress in [0, 1]
     * @param arc  arc height at the midpoint, in world blocks
     * @return blended pose
     */
    static ClientCameraPose blend(ClientCameraPose from, ClientCameraPose to, float raw, double arc) {
        float t = smoothStep(Mth.clamp(raw, 0f, 1f));
        double arcY = arc * Math.sin(Math.PI * t);
        Vec3 position = from.position().lerp(to.position(), t).add(0.0, arcY, 0.0);
        float yaw = from.yaw() + Mth.wrapDegrees(to.yaw() - from.yaw()) * t;
        float pitch = from.pitch() + (to.pitch() - from.pitch()) * t;
        return new ClientCameraPose(position, yaw, pitch);
    }

    static float smoothStep(float t) {
        return t * t * (3f - 2f * t);
    }
}
