package cn.kycraft.kuayue.interlocking.signal.semaphore;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.SignalFlash;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.rendering.lighting.LightColor;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.backend.UmlPreviewSource;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsData;
import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource.Part;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource.Snapshot;
import cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds;
import cn.kycraft.lattice.rendering.models.mc.scene.display.ModelDisplayTarget;
import cn.kycraft.lattice.rendering.models.mc.scene.display.WorldDisplayScene;
import cn.kycraft.lattice.rendering.models.mc.scene.display.WorldDisplayTarget;
import cn.kycraft.lattice.rendering.models.mc.scene.display.WorldLightTarget;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.QuaternionHelper;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.scene.SceneModels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Combines the shipped semaphore models ({@code semaphore_basis}, {@code semaphore_basis_wide},
 * {@code semaphore_ctrl_box}, {@code semaphore_ctrl_box2}, {@code semaphore_ctrl_box3},
 * {@code semaphore_light} and the four {@code semaphore_bulb_*} variants) into one world-space
 * assembly through Lattice's scene API.
 *
 * <p>The models themselves are never loaded here: {@code assets/kuayue/models/model_proxy.json}
 * declares them, and Lattice's resource pipeline parses and publishes them (including the
 * {@code lattice} light metadata inside {@code semaphore_light}). The light sources are taken
 * from the published model data, and {@link SceneModels} automatically mounts, frames and removes
 * the resulting world lights.</p>
 *
 * <p>Layout (Blockbench pixels, 16 px = 1 block): the pole column pierces each light head and
 * sticks out 1 px above the top head; the first head sits 2 px above the concrete top (y = 10.5),
 * heads are 6 px tall with 1 px gaps (7 px pitch), so the pole is stretched by scaling its bone
 * from its base (y = 9.5) to {@code 12.5 + 7 * count} px. Each head carries the bulb variant
 * matching its {@link LightType}.</p>
 *
 * <p>Must be created on the render thread, while a {@link ClientLevel} is loaded. The scene is
 * closed automatically when the level changes; the caller then creates a new model.</p>
 */
public final class SemaphoreModel implements AutoCloseable {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final ResourceLocation BASIS = model("semaphore_basis");
    private static final ResourceLocation HIGH_POST = model("semaphore_high_post");
    private static final ResourceLocation BACKBOARD = model("semaphore_backboard");
    private static final ResourceLocation BASIS_WIDE = model("semaphore_basis_wide");
    private static final ResourceLocation CTRL_BOX = model("semaphore_ctrl_box");
    private static final ResourceLocation CTRL_BOX_2 = model("semaphore_ctrl_box2");
    private static final ResourceLocation CTRL_BOX_3 = model("semaphore_ctrl_box3");
    private static final ResourceLocation LIGHT = model("semaphore_light");
    private static final ResourceLocation INDICATOR_MOUNT = model("semaphore_indicator_mount");
    private static final ResourceLocation SIGN = model("semaphore_sign");

    /** Bulb variant for each light state; geometry is a 4x4x2 px box around the head's bulb socket. */
    private static final Map<LightType, ResourceLocation> BULBS = Map.of(
            LightType.WHITE, bulb("semaphore_bulb_white"),
            LightType.RED, bulb("semaphore_bulb_red"),
            LightType.GREEN, bulb("semaphore_bulb_green"),
            LightType.YELLOW, bulb("semaphore_bulb_yellow"),
            LightType.BLUE, bulb("semaphore_bulb_blue"),
            LightType.PURPLE, bulb("semaphore_bulb_purple"),
            LightType.OFF, bulb("semaphore_bulb_off"));

    /** Placement offsets in Blockbench pixels (16 px = 1 block), derived from the shipped models. */
    /** Top of the concrete block ("bottom" group) on both bases; the signal box ends at y = 11.5. */
    private static final float CONCRETE_TOP_PX = 10.5f;
    /** Gap between the concrete top and the first head; the head pierces the signal box. */
    private static final float FIRST_LIGHT_GAP_PX = 2f;
    private static final float FIRST_LIGHT_Y_PX = CONCRETE_TOP_PX + FIRST_LIGHT_GAP_PX;
    /** One head is 6 px tall; adjacent heads keep a 1 px gap. */
    private static final float LIGHT_PITCH_PX = 7f;
    /** Pole column base and unstretched top (one head, top sticks 1 px above it) on both bases. */
    private static final float POLE_BASE_PX = 9.5f;
    private static final float POLE_TOP_PX = 19.5f;
    /** Lateral offset of each pole column on the wide base. */
    private static final float DUAL_POLE_X_PX = 4f;
    /**
     * Control-box attachment origin: on the ground, one block directly behind the base (the
     * semaphore faces -z; the base's back face is at z = +4 px, 12 px in front of this point).
     * {@link CtrlboxDisplayModel} positions are offsets from here.
     */
    private static final Vec3 CTRL_BOX_ORIGIN = new Vec3(0d, 0d, 1d);
    /** The bulb socket inside the head: the bulb model's local centre is (0, ~0, -0.083). */
    private static final Matrix4f BULB_PLACEMENT = new Matrix4f().translation(0f, 3f / 16f, -5f / 16f);
    /** The sign plate (22x6 px, front face at local z = 0) sits 2 px in front of the base, lifted 4 px. */
    private static final Matrix4f SIGN_PLACEMENT = new Matrix4f().translation(0f, 6f / 16f, -5f / 16f);
    /** UI head-number label: beside the head and slightly in front of its front face (pixels). */
    static final float HEAD_LABEL_SIDE_PX = 4.8f;
    static final float HEAD_LABEL_Z_PX = -10.08333f - 0.96f;

    private static ResourceLocation model(String name) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", "models/semaphore/" + name + ".bbmodel");
    }

    private static ResourceLocation bulb(String name) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", "models/semaphore/bulb/" + name + ".bbmodel");
    }

    /** Stretch factor of a pole carrying {@code count} heads lifted by {@code yOffsetPx}, about its base. */
    private static float poleScale(int count, float yOffsetPx) {
        if (count <= 0) return 1f;
        float top = FIRST_LIGHT_Y_PX + yOffsetPx + LIGHT_PITCH_PX * count;
        return 1f + (top - POLE_TOP_PX) / (POLE_TOP_PX - POLE_BASE_PX);
    }

    /** The type a head currently shows: flickering heads use their live toggled state. */
    private static LightType effectiveType(LightDisplayModel light) {
        return light.isFlashing() ? light.getCurrentLightType() : light.getType();
    }

    private final ClientLevel level;
    private final SceneModels ownedScene;
    private final SceneModels.Entry entry;
    private final WorldDisplayScene root;
    private final ModelDisplayTarget basis;
    private final ModelDisplayTarget highPost;
    private final UmlPreviewSource highSource;
    private final ModelDisplayTarget basisWide;
    private final ModelDisplayTarget ctrlBox;
    private final ModelDisplayTarget smallCtrlBox;
    private final ModelDisplayTarget ctrlBox3;
    /** Sources whose pole bones are stretched; created lazily on the render thread. */
    private final UmlPreviewSource basisSource;
    private final UmlPreviewSource basisWideSource;
    private record FlashingLens(WorldDisplayScene lit, ModelDisplayTarget dark) {
        void show(boolean on) {
            lit.visible(on);
            dark.visible(!on);
        }
    }
    private record BoundLight(WorldLightTarget target, LightSource base, float scale) {
        void apply(float intensity) {
            boolean on = intensity > 0f;
            target.visible(on);
            if (on) target.source(base.toBuilder().intensity(base.intensity() * intensity * scale).build());
        }
    }
    private record LampHandle(String id, WorldDisplayScene litGroup, ModelDisplayTarget darkBulb, List<BoundLight> lights) {
        void apply(float intensity) {
            boolean on = intensity > 0f;
            litGroup.visible(on);
            darkBulb.visible(!on);
            for (var light : lights) light.apply(intensity);
        }
    }
    private final List<FlashingLens> flashingLenses = new ArrayList<>();
    private final List<LampHandle> lampHandles = new ArrayList<>();
    private final List<UmlPreviewSource> previewBulbs = new ArrayList<>();
    private final List<WorldDisplayScene> lightHeads = new ArrayList<>();
    private LowerSemaphoreDisplayModel display;
    private CtrlboxDisplayModel boxes;
    private boolean applied;
    private boolean warnedWaiting;
    private boolean closed;
    /** Last applied pole stretches, so bones are only rewritten when the state changes. */
    private float lastSingleK = Float.NaN, lastLeftK = Float.NaN, lastRightK = Float.NaN;
    private ModelInstance lastSingleInstance, lastWideInstance;

    public SemaphoreModel(ClientLevel level, Vec3 position, LowerSemaphoreDisplayModel display,
                          CtrlboxDisplayModel boxes) {
        this(level, position, display, boxes, null);
    }

    /** A detached assembly. Its sources and lights never join the level scene. */
    public static SemaphoreModel preview(ClientLevel level, SignalConfiguration configuration) {
        var boxes = new CtrlboxDisplayModel();
        boxes.getCtrlBox().setRendered(false);
        return new SemaphoreModel(level, null, SignalInstallationDisplay.preview(configuration), boxes, null);
    }

    SemaphoreModel(ClientLevel level, @Nullable Vec3 position, LowerSemaphoreDisplayModel display,
                   CtrlboxDisplayModel boxes, @Nullable SceneModels sharedScene) {
        this.level = level;
        this.display = display;
        this.boxes = boxes;
        ownedScene = position != null && sharedScene == null ? SceneModels.open(level) : null;
        root = new WorldDisplayScene();
        entry = position == null ? null : (sharedScene == null ? ownedScene : sharedScene).add(root, position);
        basisSource = source(BASIS);
        basisWideSource = source(BASIS_WIDE);
        highSource = source(HIGH_POST);
        highPost = staticPart(highSource, new Matrix4f());
        basis = staticPart(basisSource, new Matrix4f());
        basisWide = staticPart(basisWideSource, new Matrix4f());
        this.ctrlBox = staticPart(source(CTRL_BOX), new Matrix4f());
        this.smallCtrlBox = staticPart(source(CTRL_BOX_2), new Matrix4f());
        this.ctrlBox3 = staticPart(source(CTRL_BOX_3), new Matrix4f());
        SignTarget sign = new SignTarget(() -> this.display.getSignText(),
                source(SIGN));
        sign.transform(SIGN_PLACEMENT);
        root.add(sign);
        applyBoxes();
    }

    private UmlPreviewSource source(ResourceLocation key) {
        return entry == null ? new UmlPreviewSource(() -> pipelineModel(key))
                : UmlPreviewSource.forWorld(() -> pipelineModel(key));
    }

    private ModelDisplayTarget staticPart(UmlPreviewSource source, Matrix4f transform) {
        ModelDisplayTarget target = new ModelDisplayTarget(source);
        target.transform(transform);
        root.add(target);
        return target;
    }

    /**
     * Called once per client tick while the model is alive. Rebuilds the light heads as soon as
     * the {@code semaphore_light} model has been published by the resource pipeline, and keeps the
     * pole bones stretched to the current light counts.
     *
     * @return whether the display state has been applied to the scene
     */
    public boolean tick() {
        if (closed) return false;
        if (!applied) {
            if (pipelineModel(LIGHT) == null) {
                if (!warnedWaiting) {
                    warnedWaiting = true;
                    LOGGER.warn("Semaphore preview is waiting for the resource pipeline to publish {} "
                            + "(check that kuayue:models/model_proxy.json is present and reload resources with F3+T)",
                            LIGHT);
                }
                return false;
            }
            applyDisplay();
            applied = true;
            LOGGER.debug("Assembled semaphore: dual={}, left={}, right={}",
                    display.isDual(), display.getLeftCount(), display.getRightCount());
        }
        applyPoles();
        // The GUI has no scene lights. Only lift the lenses to full brightness, not the housings.
        for (var bulb : previewBulbs) {
            var instance = bulb.instance();
            if (instance != null) instance.setAmbientLightEnhancement(5f);
        }
        if (!(display instanceof SignalInstallationDisplay)) applyFlicker();
        else if (!flashingLenses.isEmpty()) {
            boolean on = SignalFlash.lit(level.getGameTime());
            for (var lens : flashingLenses) lens.show(on);
        }
        return true;
    }

    /** Advances the flicker clocks and rebuilds the heads when any light toggled. */
    private void applyFlicker() {
        display.tick();
        boolean dirty = false;
        for (LightDisplayModel light : display.getLights()) {
            if (light != null && light.isDirty()) {
                dirty = true;
                break;
            }
        }
        if (dirty) applyDisplay();
    }

    /** Replaces the pole layout and light states; safe to call before the models are published. */
    public void update(LowerSemaphoreDisplayModel display) {
        if (closed) throw new IllegalStateException("Semaphore model is closed");
        this.display = display;
        if (pipelineModel(LIGHT) != null) {
            applyDisplay();
            applied = true;
            applyPoles();
        }
    }

    /** Updates lamp visibility and light intensity in place; rebuilds if AUTO indicator geometry changed. */
    public void updateLevels(Map<String, Integer> levels) {
        if (closed) return;
        boolean maskChanged = false;
        if (display instanceof SignalInstallationDisplay installed) {
            int previousMask = installed.indicatorMask();
            installed.levels(levels);
            maskChanged = installed.indicatorMask() != previousMask;
        }
        if (!applied) return;
        if (maskChanged) {
            applyDisplay();
            applyPoles();
            return;
        }
        for (var handle : lampHandles) {
            float intensity = levels == null ? 1f : Math.max(0f, levels.getOrDefault(handle.id(), 0) / 100f);
            handle.apply(intensity);
        }
    }

    /** Replaces the control-box rendering state and positions. */
    public void boxes(CtrlboxDisplayModel boxes) {
        requireOpen();
        this.boxes = boxes;
        applyBoxes();
    }

    private void applyBoxes() {
        placeBox(ctrlBox, boxes.getCtrlBox());
        placeBox(smallCtrlBox, boxes.getSmallCtrlBox());
        placeBox(ctrlBox3, boxes.getCtrlBox3());
    }

    private static void placeBox(ModelDisplayTarget target, CtrlboxDisplayModel.CtrlBox state) {
        target.visible(state.isRendered());
        Vec3 offset = CTRL_BOX_ORIGIN.add(state.getPosition());
        target.transform(new Matrix4f().translation((float) offset.x, (float) offset.y, (float) offset.z));
    }

    private SemaphoreModel requireOpen() {
        if (closed) throw new IllegalStateException("Semaphore model is closed");
        return this;
    }

    public ClientLevel level() {
        return level;
    }

    public boolean isClosed() {
        return closed;
    }

    /** The current pole layout and light states; the live instance {@link #update} replaces. */
    public LowerSemaphoreDisplayModel display() {
        return display;
    }

    /** The current control-box states; the live instance {@link #boxes} replaces. */
    public CtrlboxDisplayModel boxes() {
        return boxes;
    }

    /** Borrowed view for a GUI canvas: closing it never destroys the mounted assembly. */
    public cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource borrowedSource() {
        return root.borrowedSource();
    }

    /** Closes the scene, which also closes every owned model source and light effect. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (entry == null) root.close();
        else if (ownedScene == null) entry.close();
        else ownedScene.close();
    }

    private void applyDisplay() {
        boolean side = display instanceof SignalInstallationDisplay d && d.sideMounted();
        highPost.visible(side);
        basis.visible(!display.isDual() && !side);
        basisWide.visible(display.isDual());
        for (WorldDisplayScene head : lightHeads) root.remove(head);
        lightHeads.clear();
        previewBulbs.clear();
        flashingLenses.clear();
        lampHandles.clear();
        addPole(display.getLeftCount(), true);
        if (display.isDual()) addPole(display.getRightCount(), false);
        if (display instanceof SignalInstallationDisplay installed && installed.indicatorMask() != 0)
            addIndicator(installed);
        // The whole assembly (base, heads, boxes and their lights) follows the yaw.
        root.transform(new Matrix4f().rotateY((float) Math.toRadians(-display.getYaw())));
        // Counts changed: force the pole stretches to be re-applied.
        lastSingleK = lastLeftK = lastRightK = Float.NaN;
    }

    /** The same hood, socket and lens as a main head. The low mounting projects beyond the base. */
    private void addIndicator(SignalInstallationDisplay installed) {
        final float pitch = SignalInstallationDisplay.INDICATOR_PITCH;
        final float scale = .625f;
        float z = installed.lowPost() ? -5f : -2.75f;
        int mask = installed.indicatorMask();
        WorldDisplayScene group = new WorldDisplayScene();
        for (int row = 0; row < 2; row++) {
            int lenses = (mask >> (row * 3)) & 7;
            if (lenses == 0) continue;
            float bottom = FIRST_LIGHT_Y_PX + display.getYOffset() - (row + 1) * pitch;
            float width = lenses == 2 && !display.isDual() ? 4 : 12;
            group.add(new ModelDisplayTarget(source(INDICATOR_MOUNT))).transform(new Matrix4f()
                    .translation(0, (bottom - .35f) / 16f, 0)
                    .scale(width, .9f, 1 - z));
            for (int column = 0; column < 3; column++) {
                if ((lenses & (1 << column)) == 0) continue;
                float intensity = installed.indicatorIntensity(row * 3 + column);
                // The viewer looks along +Z, so the left lens is at positive X.
                var head = group.add(new WorldDisplayScene());
                head.transform(new Matrix4f().translation((1 - column) * pitch / 16f,
                        bottom / 16f, z / 16f).scale(scale));
                head.add(new ModelDisplayTarget(source(LIGHT)));
                var lens = source(BULBS.get(LightType.WHITE));
                if (entry == null) previewBulbs.add(lens);
                var litGroup = head.add(new WorldDisplayScene());
                litGroup.add(new ModelDisplayTarget(lens)).transform(BULB_PLACEMENT);
                var darkBulb = head.add(new ModelDisplayTarget(source(BULBS.get(LightType.OFF))));
                darkBulb.transform(BULB_PLACEMENT);
                var boundLights = entry != null ? addLight(litGroup, LightType.WHITE, scale) : List.<BoundLight>of();
                var handle = new LampHandle(RouteIndicator.lens(row * 3 + column), litGroup, darkBulb, boundLights);
                handle.apply(intensity);
                lampHandles.add(handle);
            }
        }
        lightHeads.add(group);
        root.add(group);
    }

    private void addPole(int count, boolean leftOrRight) {
        for (int index = 0; index < count; index++) {
            LightDisplayModel light = display.getLight(index, leftOrRight);
            if (light == null) continue;
            LightType type = effectiveType(light);
            var installed = display instanceof SignalInstallationDisplay d ? d : null;
            var centre = headCenter(display, index, leftOrRight);
            WorldDisplayScene head = new WorldDisplayScene();
            head.transform(new Matrix4f().translation((float) centre.x, (float) centre.y - 3f / 16f, 0f));
            if (installed != null) {
                int size = installed.backboardSize(index, leftOrRight);
                if (size > 0) {
                    float span = (size - 1) * LIGHT_PITCH_PX;
                    head.add(new ModelDisplayTarget(source(BACKBOARD))).transform(new Matrix4f()
                            .translation(0, (3 + span / 2) / 16f, 0)
                            .scale(display.isDual() ? .7f : 1, (span + 9) / 9, 1));
                    if (installed.sideMounted())
                        head.add(new ModelDisplayTarget(source(INDICATOR_MOUNT))).transform(new Matrix4f()
                                .translation(3f / 16f, 3f / 16f, .5f / 16f).scale(7, 1.2f, 1));
                }
            }
            head.add(new ModelDisplayTarget(source(LIGHT)));
            var lamp = installed == null ? null : installed.lens(index, leftOrRight);
            if (lamp == null || lamp.color() != SignalConfiguration.Color.K) {
                if (installed != null) {
                    LightType litType = switch (lamp.color()) {
                        case L -> LightType.GREEN;
                        case U -> LightType.YELLOW;
                        case H -> LightType.RED;
                        case B -> LightType.WHITE;
                        case A -> LightType.BLUE;
                        case Z -> LightType.PURPLE;
                        case K -> LightType.OFF;
                    };
                    var litGroup = head.add(new WorldDisplayScene());
                    var lens = source(BULBS.get(litType));
                    if (entry == null && LightType.isOn(litType)) previewBulbs.add(lens);
                    litGroup.add(new ModelDisplayTarget(lens)).transform(BULB_PLACEMENT);
                    var darkBulb = head.add(new ModelDisplayTarget(source(BULBS.get(LightType.OFF))));
                    darkBulb.transform(BULB_PLACEMENT);
                    var boundLights = entry != null ? addLight(litGroup, litType, 1f) : List.<BoundLight>of();
                    var handle = new LampHandle(lamp.id(), litGroup, darkBulb, boundLights);
                    float intensity = installed.intensity(lamp);
                    handle.apply(intensity);
                    lampHandles.add(handle);
                    if (entry == null && lamp.flashing() && intensity > 0f) {
                        flashingLenses.add(new FlashingLens(litGroup, darkBulb));
                    }
                } else {
                    var active = head;
                    if (entry == null && light.isFlashing() && LightType.isOn(type)) {
                        active = head.add(new WorldDisplayScene());
                        var dark = head.add(new ModelDisplayTarget(source(BULBS.get(LightType.OFF))));
                        dark.transform(BULB_PLACEMENT);
                        flashingLenses.add(new FlashingLens(active, dark));
                    }
                    var lens = source(BULBS.get(type));
                    if (entry == null && LightType.isOn(type)) previewBulbs.add(lens);
                    active.add(new ModelDisplayTarget(lens)).transform(BULB_PLACEMENT);
                    if (entry != null) addLight(active, type, 1f);
                }
            }
            lightHeads.add(head);
            root.add(head);
        }
    }

    /** Root-space centre of one head, matching the placement in {@link #addPole}; used by UI labels. */
    static Vec3 headCenter(LowerSemaphoreDisplayModel display, int index, boolean leftOrRight) {
        float x = display.isDual() ? (leftOrRight ? -DUAL_POLE_X_PX : DUAL_POLE_X_PX) / 16f : 0f;
        int gap = 0;
        if (display instanceof SignalInstallationDisplay d) {
            if (d.sideMounted()) x = -5.5f / 16f;
            gap = d.groupLift(index, leftOrRight);
        }
        float y = (FIRST_LIGHT_Y_PX + display.getYOffset() + alignmentLift(display, leftOrRight)
                + gap + index * LIGHT_PITCH_PX + 3f) / 16f;
        return new Vec3(x, y, 0d);
    }

    private static float columnHeight(LowerSemaphoreDisplayModel display, boolean left) {
        if (display instanceof SignalInstallationDisplay d) return d.fullHeight(left, (int) LIGHT_PITCH_PX);
        return (left ? display.getLeftCount() : display.getRightCount()) * LIGHT_PITCH_PX;
    }

    private static float alignmentLift(LowerSemaphoreDisplayModel display, boolean left) {
        if (!display.isDual() || !display.isAlignHead()) return 0;
        return Math.max(0, columnHeight(display, !left) - columnHeight(display, left));
    }

    private float poleOffset(boolean left) {
        int count = left ? display.getLeftCount() : display.getRightCount();
        return display.getYOffset() + alignmentLift(display, left) + columnHeight(display, left) - count * LIGHT_PITCH_PX;
    }

    /**
     * Stretches the pole bones to the current light counts. The pole group's pivot sits at the
     * model ground (0, 0, 0), so the stretch is a scale about the column base (y = 9.5 px):
     * {@code translate(0, base * (1 - k), 0) * scale(1, k, 1)}.
     */
    private void applyPoles() {
        if (display.isDual()) {
            ModelInstance wide = basisWideSource.instance();
            if (wide == null) return;
            boolean changed = wide != lastWideInstance;
            // Model bones are named from the front, with pole_r at negative X.
            lastLeftK = stretch(wide, "pole_r", display.getLeftCount(), poleOffset(true), lastLeftK, changed);
            lastRightK = stretch(wide, "pole_l", display.getRightCount(), poleOffset(false), lastRightK, changed);
            lastWideInstance = wide;
        } else {
            ModelInstance single = display instanceof SignalInstallationDisplay d && d.sideMounted()
                    ? highSource.instance() : basisSource.instance();
            if (single == null) return;
            lastSingleK = stretch(single, "pole", display.getLeftCount(), poleOffset(true), lastSingleK,
                    single != lastSingleInstance);
            lastSingleInstance = single;
        }
    }

    /** Applies the bone stretch unless nothing changed; returns the factor that is now applied. */
    private static float stretch(ModelInstance instance, String bone, int count, float yOffsetPx,
                                 float lastK, boolean instanceChanged) {
        float k = poleScale(count, yOffsetPx);
        if (k == lastK && !instanceChanged) return lastK;
        Matrix4f matrix = k == 1f ? new Matrix4f() : new Matrix4f()
                .translate(0f, POLE_BASE_PX / 16f * (1f - k), 0f)
                .scale(1f, k, 1f);
        instance.getSkeletonInstance().transform(bone, new Transform().set(matrix));
        return k;
    }

    /**
     * Attaches the Lattice light configured in the model for the given state. Definitions come from
     * the published model's own component data; matching by authored light color keeps the state
     * correct even if the model reorders its lights.
     */
    private List<BoundLight> addLight(WorldDisplayScene head, LightType type, float scale) {
        if (!LightType.isOn(type)) return List.of();
        Model model = pipelineModel(LIGHT);
        if (model == null || !(model.getModelData() instanceof ModelComponentsData data)) return List.of();
        var bound = new ArrayList<BoundLight>();
        for (ModelComponents.LightDefinition definition : data.components().lights()) {
            if (!definition.enabled() || !matches(type, definition.source().color())) continue;
            var base = definition.source();
            WorldLightTarget target = new WorldLightTarget(
                    base.toBuilder().intensity(base.intensity() * scale).build());
            target.transform(new Matrix4f()
                    .translate(definition.position().div(16))
                    .rotate(QuaternionHelper.fromZYXDegrees(definition.rotation())));
            head.add(target);
            bound.add(new BoundLight(target, base, scale));
        }
        return List.copyOf(bound);
    }

    private static boolean matches(LightType type, LightColor color) {
        float r = color.red(), g = color.green(), b = color.blue();
        return switch (type) {
            case WHITE -> r > .8f && g > .8f && b > .8f;
            case RED -> r > .8f && g < .35f && b < .35f;
            case GREEN -> g > .8f && r < .35f && b < .45f;
            case YELLOW -> r > .8f && g > .8f && b < .35f;
            case BLUE -> b > .8f && r < .35f && g < .6f;
            case PURPLE -> b > .8f && r > .45f && g < .55f;
            case OFF -> false;
        };
    }

    /** The pipeline-published model, or null until the resource reload has published it. */
    @Nullable
    private static Model pipelineModel(ResourceLocation key) {
        if (!PipelineRegistry.isInitialized()) return null;
        var pipeline = PipelineRegistry.resolve(key);
        return pipeline == null ? null : pipeline.getModel(key);
    }

    /** The sign plate plus a text part that paints {@code signText} on its front face. */
    private static final class SignTarget extends WorldDisplayTarget {
        private final MinecraftModelSource source;
        private final java.util.function.Supplier<String> text;

        private SignTarget(java.util.function.Supplier<String> text, MinecraftModelSource source) {
            this.source = source;
            this.text = text;
        }

        @Override
        protected Snapshot contentSnapshot(LayerLayout layout, float partialTick) {
            Snapshot snapshot = source.snapshot(layout, partialTick);
            if (snapshot == null) return null;
            String value = text.get();
            if (value.isEmpty()) return snapshot;
            List<Part> parts = new ArrayList<>(snapshot.parts());
            parts.add(signTextPart(value));
            return new Snapshot(snapshot.bounds(), parts);
        }

        /** Plate-centred text on the plate's front face (local z = 0), readable from the front. */
        private Part signTextPart(String value) {
            Matrix4f placement = new Matrix4f().translate(0f, 0f, -0.02f);
            ModelBounds bounds = new ModelBounds(-11d / 16d, -3d / 16d, -0.03d, 11d / 16d, 3d / 16d, -0.01d);
            return new Part("sign_text", 0, bounds, context -> {
                context.pose().pushPose();
                try {
                    context.pose().mulPose(placement);
                    // 4 px glyphs (<= 6 px plate height) with 1 px side margins on the 22 px plate.
                    drawText(context, value, 20f / 16f, 4f / 16f, 0xFF10151C);
                } finally {
                    context.pose().popPose();
                }
            });
        }

        @Override
        protected void closeContent() {
            source.close();
        }
    }

    /**
     * Paints {@code text} centred on the current pose origin, facing the local -z side and readable
     * from there: the mirror matches a face painted on the plate's front (the front viewer's left is
     * +x). A 9 px glyph is scaled so the text fits within {@code maxWidthBlocks} x
     * {@code maxHeightBlocks} blocks.
     */
    static void drawText(MinecraftModelSource.Context context, String text, float maxWidthBlocks,
                         float maxHeightBlocks, int color) {
        Font font = Minecraft.getInstance().font;
        float scale = Math.min(maxHeightBlocks / 9f, maxWidthBlocks / Math.max(1f, font.width(text)));
        PoseStack pose = new PoseStack();
        pose.last().pose().set(context.pose().last().pose()).scale(-scale, -scale, -scale);
        font.drawInBatch(
                text,
                -font.width(text) / 2f,
                -4.5f,
                color,
                false,
                pose.last().pose(),
                context.buffers(),
                Font.DisplayMode.NORMAL,
                0,
                LightTexture.FULL_BRIGHT);
    }
}
