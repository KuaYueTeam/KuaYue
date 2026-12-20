package cn.kycraft.kuayue.content.booking;

import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLight;
import cn.kycraft.lattice.rendering.effect.builtin.light.WorldLights;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiInputScreen;
import cn.kycraft.lattice.scene.ScenePose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/** Presents the regular OS session on a CRT while KasugaLib owns the world pointer. */
final class TicketOfficeComputerPanel extends Screen {
    private static final int WIDTH = KuaYueDesktop.WIDTH;
    private static final int HEIGHT = KuaYueDesktop.HEIGHT;
    private static final float SCREEN_PIXEL = 12.1f / (16 * WIDTH);
    private static final double MAX_DISTANCE_SQUARED = 36;
    private static final Map<BlockPos, TicketOfficeComputerPanel> computers = new HashMap<>();
    private static ClientLevel currentLevel;
    private static TicketOfficeComputerPanel focused;

    private final BlockPos pos;
    private final Direction facing;
    private KuaYueOsSession session;
    private Screen current;
    private TicketOfficeComputerView view;
    private EffectHandle<WorldLight> screenLight;

    private TicketOfficeComputerPanel(BlockPos pos, Direction facing) {
        super(Component.translatable("block.kuayue.computer"));
        this.pos = pos.immutable();
        this.facing = facing;
    }

    static void open(BlockPos pos, Direction facing) {
        var mc = Minecraft.getInstance();
        var backend = Constants.UI_BACKEND;
        if (mc.level == null || mc.player == null || mc.screen != null || backend == null) return;
        updatePlacement();
        var panel = computers.get(pos);
        if (panel == null) {
            panel = new TicketOfficeComputerPanel(pos, facing);
            panel.init(mc, WIDTH, HEIGHT);
            computers.put(panel.pos, panel);
        }
        if (panel.session == null) panel.session = new KuaYueOsSession(null, panel);
        focused = panel;
        panel.view = new TicketOfficeComputerView();
        KuaYueOsRecovery.activate(panel.session);
        if (panel.current == null) {
            try {
                panel.session.open(null);
            } catch (RuntimeException error) {
                KuaYueOsRecovery.failedLaunch(panel.session, null, panel.session::restartAfterStop, error);
            }
        }
        if (!backend.containsRenderable(panel)) backend.addRenderable(panel, panel.placement());
        panel.updateLight(mc.level);
        backend.openPointer();
    }

    static TicketOfficeComputerView activeView() {
        return focused != null && Minecraft.getInstance().screen instanceof WorldUiInputScreen ? focused.view : null;
    }

    static void updatePlacement() {
        var mc = Minecraft.getInstance();
        if (mc.level != currentLevel) {
            for (var panel : computers.values()) panel.dispose();
            computers.clear();
            focused = null;
            currentLevel = mc.level;
        }
        if (mc.level == null || mc.player == null || Constants.UI_BACKEND == null) return;
        var iterator = computers.values().iterator();
        while (iterator.hasNext()) {
            var panel = iterator.next();
            if (mc.level.hasChunkAt(panel.pos)) {
                var state = mc.level.getBlockState(panel.pos);
                if (!state.is(TicketOfficeComputer.BLOCK.get()) || state.getValue(TicketOfficeComputer.FACING) != panel.facing) {
                    panel.dispose();
                    iterator.remove();
                    continue;
                }
            }
            boolean nearby = mc.player.distanceToSqr(Vec3.atCenterOf(panel.pos)) <= MAX_DISTANCE_SQUARED;
            var backend = Constants.UI_BACKEND;
            if (!nearby) panel.detach();
            else {
                if (panel.current != null && !backend.containsRenderable(panel)) backend.addRenderable(panel, panel.placement());
                panel.dispatchTick();
                panel.updateLight(mc.level);
            }
        }
    }

    private void dispose() {
        detach();
        if (current != null) current.removed();
    }

    private void updateLight(ClientLevel level) {
        float intensity = current instanceof KuaYueOsScreen shell ? shell.monitorLightIntensity()
                : current instanceof KuaYueStopScreen ? 1.0f : current == null ? 0 : 2.0f;
        if (intensity == 0) {
            removeLight();
            return;
        }
        if (!WorldLights.ready()) return;
        if (screenLight != null && screenLight.isActive()) {
            var light = screenLight.effect();
            if (light.source().intensity() != intensity) {
                light.source(light.source().toBuilder().intensity(intensity).build());
            }
            return;
        }

        var pose = placement();
        var center = pose.transform().transformPosition(new Vector3f(WIDTH / 2f, HEIGHT / 2f, .04f / SCREEN_PIXEL));
        Vec3 origin = pose.origin();
        float yaw = switch (facing) {
            case NORTH -> 180;
            case EAST -> 90;
            case WEST -> -90;
            default -> 0;
        };
        screenLight = WorldLights.spawn(level, LightSource.area(origin.x + center.x, origin.y + center.y, origin.z + center.z,
                        WIDTH * SCREEN_PIXEL, HEIGHT * SCREEN_PIXEL)
                .rotation(yaw, 0)
                .temperature(8000)
                .intensity(intensity)
                .range(2.5f)
                .build());
    }

    private void removeLight() {
        if (screenLight == null) return;
        screenLight.remove();
        screenLight = null;
    }

    private void detach() {
        removeLight();
        var backend = Constants.UI_BACKEND;
        if (backend != null && backend.containsRenderable(this)) backend.removeRenderable(this);
        if (focused == this) {
            focused = null;
            if (minecraft.screen instanceof WorldUiInputScreen pointer) pointer.onClose();
        }
    }

    BlockPos computerPosition() { return pos; }

    Screen currentScreen() { return current; }

    void showScreen(Screen next) {
        if (current == next) return;
        if (current != null) current.removed();
        current = next;
        if (next != null) next.init(minecraft, WIDTH, HEIGHT);
        else detach();
    }

    private ScenePose placement() {
        // The original monitor faces west. Rotate the screen with the block around its center.
        float turn = switch (facing) {
            case NORTH -> (float) (-Math.PI / 2);
            case EAST -> (float) -Math.PI;
            case SOUTH -> (float) (Math.PI / 2);
            default -> 0;
        };
        Matrix4f transform = new Matrix4f().translation(.5f, 0, .5f)
                .rotateY(turn)
                // Offset outward slightly to keep the UI in front of the CRT face at x = 0.5.
                .translate(-.03f / 16, 11.54f / 16, 0)
                .rotateY((float) (-Math.PI / 2))
                .scale(SCREEN_PIXEL, -SCREEN_PIXEL, SCREEN_PIXEL)
                .translate(-WIDTH / 2f, 0, 0);
        return new ScenePose(Vec3.atLowerCornerOf(pos), transform);
    }

    private void dispatchTick() {
        if (current != null) dispatch("Updating the workstation", screen -> {
            screen.tick();
            return true;
        });
    }

    private boolean dispatch(String phase, java.util.function.Predicate<Screen> action) {
        Screen screen = current;
        if (screen == null) return false;
        try {
            return action.test(screen);
        } catch (RuntimeException error) {
            if (!KuaYueOsRecovery.handleFailure(session, screen, phase, error)) throw error;
            return true;
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        dispatch("Drawing the workstation", screen -> {
            screen.renderWithTooltip(graphics, mouseX, mouseY, partialTick);
            return true;
        });
    }

    @Override public void mouseMoved(double x, double y) {
        dispatch("Handling pointer movement", screen -> {
            screen.mouseMoved(x, y);
            return true;
        });
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        dispatch("Handling a click", screen -> screen.mouseClicked(x, y, button));
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        return dispatch("Handling a click", screen -> screen.mouseReleased(x, y, button));
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return dispatch("Dragging a window", screen -> screen.mouseDragged(x, y, button, dx, dy));
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        return dispatch("Scrolling the workstation", screen -> screen.mouseScrolled(x, y, dx, dy));
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        return dispatch("Handling a key", screen -> screen.keyPressed(key, scan, modifiers));
    }

    @Override public boolean keyReleased(int key, int scan, int modifiers) {
        return dispatch("Handling a key", screen -> screen.keyReleased(key, scan, modifiers));
    }

    @Override public boolean charTyped(char character, int modifiers) {
        return dispatch("Entering text", screen -> screen.charTyped(character, modifiers));
    }
}
