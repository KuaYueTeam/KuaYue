package cn.kycraft.kuayue.content.scheduling.semaphore;

import com.mojang.logging.LogUtils;
import lib.kasuga.rendering.lighting.LightColor;
import lib.kasuga.rendering.models.mc.backend.UmlPreviewSource;
import lib.kasuga.rendering.models.mc.component.ModelComponents;
import lib.kasuga.rendering.models.mc.component.ModelComponentsData;
import lib.kasuga.rendering.models.mc.registry.PipelineRegistry;
import lib.kasuga.rendering.models.mc.scene.display.ModelDisplayTarget;
import lib.kasuga.rendering.models.mc.scene.display.WorldDisplayScene;
import lib.kasuga.rendering.models.mc.scene.display.WorldLightTarget;
import lib.kasuga.rendering.models.uml.dynamic.ModelInstance;
import lib.kasuga.rendering.models.uml.math.QuaternionHelper;
import lib.kasuga.rendering.models.uml.math.Transform;
import lib.kasuga.rendering.models.uml.structure.Model;
import lib.kasuga.scene.SceneModels;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Combines the shipped semaphore models ({@code semaphore_basis}, {@code semaphore_basis_wide},
 * {@code semaphore_ctrl_box}, {@code semaphore_ctrl_box2}, {@code semaphore_ctrl_box3},
 * {@code semaphore_light} and the four {@code semaphore_bulb_*} variants) into one world-space
 * assembly through Kasuga's scene API.
 *
 * <p>The models themselves are never loaded here: {@code assets/kuayue/models/model_proxy.json}
 * declares them, and Kasuga's resource pipeline parses and publishes them (including the
 * {@code kasuga_lib} light metadata inside {@code semaphore_light}). The light sources are taken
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
    private static final ResourceLocation BASIS_WIDE = model("semaphore_basis_wide");
    private static final ResourceLocation CTRL_BOX = model("semaphore_ctrl_box");
    private static final ResourceLocation CTRL_BOX_2 = model("semaphore_ctrl_box2");
    private static final ResourceLocation CTRL_BOX_3 = model("semaphore_ctrl_box3");
    private static final ResourceLocation LIGHT = model("semaphore_light");

    /** Bulb variant for each light state; geometry is a 4x4x2 px box around the head's bulb socket. */
    private static final Map<LightType, ResourceLocation> BULBS = Map.of(
            LightType.WHITE, bulb("semaphore_bulb_white"),
            LightType.RED, bulb("semaphore_bulb_red"),
            LightType.GREEN, bulb("semaphore_bulb_green"),
            LightType.YELLOW, bulb("semaphore_bulb_yellow"),
            LightType.BLUE, bulb("semaphore_bulb_blue"),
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

    private static ResourceLocation model(String name) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", "models/semaphore/" + name + ".bbmodel");
    }

    private static ResourceLocation bulb(String name) {
        return ResourceLocation.fromNamespaceAndPath("kuayue", "models/semaphore/bulb/" + name + ".bbmodel");
    }

    /** Stretch factor of a pole carrying {@code count} heads, about its base. */
    private static float poleScale(int count) {
        if (count <= 0) return 1f;
        float top = FIRST_LIGHT_Y_PX + LIGHT_PITCH_PX * count;
        return 1f + (top - POLE_TOP_PX) / (POLE_TOP_PX - POLE_BASE_PX);
    }

    private final ClientLevel level;
    private final SceneModels scene;
    private final WorldDisplayScene root;
    private final ModelDisplayTarget basis;
    private final ModelDisplayTarget basisWide;
    private final ModelDisplayTarget ctrlBox;
    private final ModelDisplayTarget smallCtrlBox;
    private final ModelDisplayTarget ctrlBox3;
    /** Sources whose pole bones are stretched; created lazily on the render thread. */
    private final UmlPreviewSource basisSource = UmlPreviewSource.forWorld(() -> pipelineModel(BASIS));
    private final UmlPreviewSource basisWideSource = UmlPreviewSource.forWorld(() -> pipelineModel(BASIS_WIDE));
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
        this.level = level;
        this.display = display;
        this.boxes = boxes;
        scene = SceneModels.open(level);
        root = new WorldDisplayScene();
        scene.add(root, position);
        LOGGER.info("Opened semaphore preview scene at ({}, {}, {})", position.x, position.y, position.z);
        basis = staticPart(basisSource, new Matrix4f());
        basisWide = staticPart(basisWideSource, new Matrix4f());
        this.ctrlBox = staticPart(UmlPreviewSource.forWorld(() -> pipelineModel(CTRL_BOX)), new Matrix4f());
        this.smallCtrlBox = staticPart(UmlPreviewSource.forWorld(() -> pipelineModel(CTRL_BOX_2)), new Matrix4f());
        this.ctrlBox3 = staticPart(UmlPreviewSource.forWorld(() -> pipelineModel(CTRL_BOX_3)), new Matrix4f());
        applyBoxes();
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
            LOGGER.info("Assembled semaphore preview: dual={}, left={}, right={}",
                    display.isDual(), display.getLeftCount(), display.getRightCount());
        }
        applyPoles();
        return true;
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
    public lib.kasuga.rendering.models.mc.scene.MinecraftModelSource borrowedSource() {
        return root.borrowedSource();
    }

    /** Closes the scene, which also closes every owned model source and light effect. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        scene.close();
    }

    private void applyDisplay() {
        basis.visible(!display.isDual());
        basisWide.visible(display.isDual());
        for (WorldDisplayScene head : lightHeads) root.remove(head);
        lightHeads.clear();
        float leftX = display.isDual() ? -DUAL_POLE_X_PX / 16f : 0f;
        addPole(leftX, display.getLeftCount(), true);
        if (display.isDual()) addPole(DUAL_POLE_X_PX / 16f, display.getRightCount(), false);
        // The whole assembly (base, heads, boxes and their lights) follows the yaw.
        root.transform(new Matrix4f().rotateY((float) Math.toRadians(-display.getYaw())));
        // Counts changed: force the pole stretches to be re-applied.
        lastSingleK = lastLeftK = lastRightK = Float.NaN;
    }

    private void addPole(float x, int count, boolean leftOrRight) {
        for (int index = 0; index < count; index++) {
            LightDisplayModel light = display.getLight(index, leftOrRight);
            if (light == null) continue;
            WorldDisplayScene head = new WorldDisplayScene();
            head.transform(new Matrix4f().translation(x, (FIRST_LIGHT_Y_PX + index * LIGHT_PITCH_PX) / 16f, 0f));
            head.add(new ModelDisplayTarget(UmlPreviewSource.forWorld(() -> pipelineModel(LIGHT))));
            ModelDisplayTarget bulb = new ModelDisplayTarget(
                    UmlPreviewSource.forWorld(() -> pipelineModel(BULBS.get(light.getType()))));
            bulb.transform(BULB_PLACEMENT);
            head.add(bulb);
            addLight(head, light.getType());
            lightHeads.add(head);
            root.add(head);
        }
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
            // Display poles map to model bones by x: left (-4 px) is pole_r, right (+4 px) is pole_l.
            lastLeftK = stretch(wide, "pole_r", display.getLeftCount(), lastLeftK, changed);
            lastRightK = stretch(wide, "pole_l", display.getRightCount(), lastRightK, changed);
            lastWideInstance = wide;
        } else {
            ModelInstance single = basisSource.instance();
            if (single == null) return;
            lastSingleK = stretch(single, "pole", display.getLeftCount(), lastSingleK,
                    single != lastSingleInstance);
            lastSingleInstance = single;
        }
    }

    /** Applies the bone stretch unless nothing changed; returns the factor that is now applied. */
    private static float stretch(ModelInstance instance, String bone, int count,
                                 float lastK, boolean instanceChanged) {
        float k = poleScale(count);
        if (k == lastK && !instanceChanged) return lastK;
        Matrix4f matrix = k == 1f ? new Matrix4f() : new Matrix4f()
                .translate(0f, POLE_BASE_PX / 16f * (1f - k), 0f)
                .scale(1f, k, 1f);
        instance.getSkeletonInstance().transform(bone, new Transform().set(matrix));
        return k;
    }

    /**
     * Attaches the Kasuga light configured in the model for the given state. Definitions come from
     * the published model's own component data; matching by authored light color keeps the state
     * correct even if the model reorders its lights.
     */
    private void addLight(WorldDisplayScene head, LightType type) {
        if (!LightType.isOn(type)) return;
        Model model = pipelineModel(LIGHT);
        if (model == null || !(model.getModelData() instanceof ModelComponentsData data)) return;
        for (ModelComponents.LightDefinition definition : data.components().lights()) {
            if (!definition.enabled() || !matches(type, definition.source().color())) continue;
            WorldLightTarget target = new WorldLightTarget(definition.source());
            target.transform(new Matrix4f()
                    .translate(definition.position().div(16))
                    .rotate(QuaternionHelper.fromZYXDegrees(definition.rotation())));
            head.add(target);
        }
    }

    private static boolean matches(LightType type, LightColor color) {
        float r = color.red(), g = color.green(), b = color.blue();
        return switch (type) {
            case WHITE -> r > .8f && g > .8f && b > .8f;
            case RED -> r > .8f && g < .35f && b < .35f;
            case GREEN -> g > .8f && r < .35f && b < .45f;
            case YELLOW -> r > .8f && g > .8f && b < .35f;
            case BLUE -> b > .8f && r < .35f && g < .6f;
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
}
