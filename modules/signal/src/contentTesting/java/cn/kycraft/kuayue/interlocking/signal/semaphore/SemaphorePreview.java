package cn.kycraft.kuayue.interlocking.signal.semaphore;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * In-game showcase of {@link SemaphoreModel} at the world origin. Dev-only: lives in the
 * {@code contentTesting} source set, which ships with the kuayue dev runs but never in a release.
 *
 * <p>Commands (client-side):</p>
 * <ul>
 *     <li>{@code /kuayue semaphore_preview} — mounts the default showcase and opens the preview UI
 *     ({@link SemaphorePreviewScreen}), which drives dual, light counts and control-box states</li>
 *     <li>{@code /kuayue semaphore_preview <dual 0|1> <left> [right]} — mounts (or updates) with the
 *     given pole layout; {@code right} defaults to {@code left} and is ignored for a single pole.
 *     Lights are painted red/white/blue from the bottom so every head is visible.</li>
 * </ul>
 *
 * <p>Opens the preview UI on world join with {@code -Dkuayue.semaphorePreview=true} on the client JVM.</p>
 */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class SemaphorePreview {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Upper bound for the command light-count arguments; also the default pole capacity. */
    private static final int MAX_LIGHTS = 8;
    /** Bottom-up color cycle applied to command-built poles so every head lights up. */
    private static final LightType[] COLOR_CYCLE = {LightType.RED, LightType.GREEN, LightType.YELLOW,
            LightType.BLUE, LightType.WHITE};

    private static SemaphoreModel active;
    /** Auto colour cycling: every light advances one state every 100 ticks (5 seconds). */
    private static int cycleTicks;

    private SemaphorePreview() {
    }

    /** Default showcase: dual pole, three lights left (red/white/blue), two right (white/off), the large control box. */
    public static SemaphoreModel preview(ClientLevel level) {
        return new SemaphoreModel(level, Vec3.ZERO, defaultState(), new CtrlboxDisplayModel());
    }

    private static LowerSemaphoreDisplayModel defaultState() {
        LowerSemaphoreDisplayModel display = LowerSemaphoreDisplayModel.dual(MAX_LIGHTS, 3, 2);
        display.getLight(0, true).setType(LightType.RED);
        display.getLight(1, true).setType(LightType.WHITE);
        display.getLight(2, true).setType(LightType.BLUE);
        display.getLight(0, false).setType(LightType.WHITE);
        display.getLight(1, false).setType(LightType.OFF);
//        randomFlash(display);
        return display;
    }

    /** Randomly enables flashing (20-tick cycle) on the generated showcase. */
    private static void randomFlash(LowerSemaphoreDisplayModel display) {
        for (int i = 0; i < display.getLeftCount(); i++) maybeFlash(display.getLight(i, true));
        if (display.isDual()) {
            for (int i = 0; i < display.getRightCount(); i++) maybeFlash(display.getLight(i, false));
        }
    }

    private static void maybeFlash(LightDisplayModel light) {
        if (light != null && Math.random() < 0.5) {
            light.setFlashing(true);
            light.setCycleTime(20);
        }
    }

    /** The mounted showcase, or null when none is mounted. */
    static SemaphoreModel active() {
        return active;
    }

    /** Mounts the default showcase unless one is already mounted. */
    static SemaphoreModel ensureActive(ClientLevel level) {
        if (active == null || active.isClosed()) {
            active = preview(level);
            LOGGER.info("Mounted semaphore preview at (0, 0, 0)");
        }
        return active;
    }

    /** Removes the mounted showcase and its world scene. */
    static void remove() {
        if (active != null) {
            active.close();
            active = null;
        }
    }

    /** Opens the control UI over the mounted showcase. */
    static void openScreen(Minecraft minecraft) {
        if (minecraft.level == null) return;
        SemaphoreModel model = ensureActive(minecraft.level);
        minecraft.tell(() -> minecraft.setScreen(new SemaphorePreviewScreen(model, SemaphorePreview::remove)));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (active == null) {
            if (minecraft.level != null && Boolean.getBoolean("kuayue.semaphorePreview")) {
                openScreen(minecraft);
            }
            return;
        }
        if (minecraft.level != active.level()) {
            remove();
            return;
        }
        active.tick();
//        if (++cycleTicks >= 100) {
//            cycleTicks = 0;
//            cycleLightColors();
//        }
    }

    /** Advances every mounted light to the next colour state, cycling every 5 seconds. */
    private static void cycleLightColors() {
        SemaphoreModel model = active;
        if (model == null || model.isClosed()) return;
        LowerSemaphoreDisplayModel display = model.display();
        for (int i = 0; i < display.getLeftCount(); i++) advance(display.getLight(i, true));
        if (display.isDual()) {
            for (int i = 0; i < display.getRightCount(); i++) advance(display.getLight(i, false));
        }
        model.update(display);
    }

    private static void advance(@Nullable LightDisplayModel light) {
        if (light == null) return;
        LightType[] values = LightType.values();
        light.setType(values[(light.getType().ordinal() + 1) % values.length]);
    }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("kuayue")
                .then(Commands.literal("semaphore_preview")
                        .executes(context -> open(context.getSource()))
                        .then(Commands.argument("dual", IntegerArgumentType.integer(0, 1))
                                .then(Commands.argument("left", IntegerArgumentType.integer(0, MAX_LIGHTS))
                                        .executes(context -> apply(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "dual") == 1,
                                                IntegerArgumentType.getInteger(context, "left"),
                                                IntegerArgumentType.getInteger(context, "left")))
                                        .then(Commands.argument("right", IntegerArgumentType.integer(0, MAX_LIGHTS))
                                                .executes(context -> apply(
                                                        context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "dual") == 1,
                                                        IntegerArgumentType.getInteger(context, "left"),
                                                        IntegerArgumentType.getInteger(context, "right"))))))));
    }

    /** Mounts the showcase (if needed) and opens the control UI. */
    private static int open(CommandSourceStack source) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return 0;
        openScreen(minecraft);
        source.sendSuccess(() -> Component.translatable("semaphore_preview.kuayue.opened"), false);
        return 1;
    }

    /** Mounts or updates the preview with the given pole layout, then opens the control UI. */
    private static int apply(CommandSourceStack source, boolean dual, int left, int right) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return 0;
        LowerSemaphoreDisplayModel display = dual
                ? LowerSemaphoreDisplayModel.dual(MAX_LIGHTS, left, right)
                : LowerSemaphoreDisplayModel.single(MAX_LIGHTS, left);
        paint(display);
//        randomFlash(display);
        ensureActive(minecraft.level).update(display);
        openScreen(minecraft);
        source.sendSuccess(() -> dual
                ? Component.translatable("semaphore_preview.kuayue.state_dual", dual, left, right)
                : Component.translatable("semaphore_preview.kuayue.state_single", dual, left), false);
        return 1;
    }

    /** Paints each pole bottom-up with the color cycle so every mounted head lights up. */
    static void paint(LowerSemaphoreDisplayModel display) {
        for (int i = 0; i < display.getLeftCount(); i++) {
            LightDisplayModel light = display.getLight(i, true);
            if (light != null) light.setType(COLOR_CYCLE[i % COLOR_CYCLE.length]);
        }
        if (display.isDual()) {
            for (int i = 0; i < display.getRightCount(); i++) {
                LightDisplayModel light = display.getLight(i, false);
                if (light != null) light.setType(COLOR_CYCLE[i % COLOR_CYCLE.length]);
            }
        }
    }
}
