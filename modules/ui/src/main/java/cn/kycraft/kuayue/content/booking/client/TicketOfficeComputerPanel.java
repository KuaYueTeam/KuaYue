package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.ComputerNetwork;
import cn.kycraft.kuayue.content.booking.ComputerSettings;
import cn.kycraft.kuayue.content.booking.KuaYueFiles;
import cn.kycraft.kuayue.content.booking.TicketOfficeComputer;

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

import cn.kycraft.kuayue.storage.Workstation.Software;
import java.io.*;
import java.util.*;
import net.minecraft.nbt.*;
import net.neoforged.neoforge.network.PacketDistributor;


/** Presents the regular OS session on a CRT while KasugaLib owns the world pointer. */
public final class TicketOfficeComputerPanel extends Screen implements KuaYueFiles.Disk {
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

    private UUID disk;
    private byte[] desktop = new byte[0];
    private List<String> paths = List.of();
    private boolean usbPresent;
    private String usbId = "";
    private List<String> usbPaths = List.of();
    private final EnumSet<Software> installed = EnumSet.noneOf(Software.class);
    String selected = "";
    boolean printer;
    private boolean world;
    private boolean awaitingMenu;
    private boolean inApp;
    private boolean refreshing;
    private int waitTicks;
    private static final Map<UUID, ByteArrayOutputStream> chunks = new HashMap<>();

    public static void receive(CompoundTag tag) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mc.level != currentLevel) updatePlacement();
        var pos = BlockPos.of(tag.getLong("Pos"));
        var disk = tag.getUUID("Disk");
        String op = tag.getString("Op"), value = tag.getString("Value");
        if (op.equals("chunk")) {
            if (tag.getBoolean("First")) chunks.put(disk, new ByteArrayOutputStream());
            var buffer = chunks.get(disk);
            if (buffer != null) buffer.writeBytes(tag.getByteArray("Data"));
            return;
        }
        var buffer = chunks.remove(disk);
        var state = mc.level.getBlockState(pos);
        if (!state.is(TicketOfficeComputer.BLOCK.get()) || mc.player.distanceToSqr(pos.getCenter()) > MAX_DISTANCE_SQUARED) return;
        if (op.equals("install")) {
            var app = Software.valueOf(value);
            mc.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(ok -> {
                mc.setScreen(null);
                if (ok) send(ComputerNetwork.header(pos, disk, "install", value));
            }, Component.literal("安装软件"), Component.literal("将 " + app.title + " 安装到此电脑？")));
            return;
        }
        updatePlacement();
        var panel = computers.get(pos);
        if (panel != null && !disk.equals(panel.disk)) {
            panel.dispose();
            computers.remove(pos);
            panel = null;
        }
        if (panel == null) {
            if (!op.equals("open")) return;
            panel = new TicketOfficeComputerPanel(pos, state.getValue(TicketOfficeComputer.FACING));
            panel.disk = disk;
            panel.init(mc, WIDTH, HEIGHT);
            computers.put(pos, panel);
        }
        panel.desktop = buffer == null ? new byte[0] : buffer.toByteArray();
        if (panel.desktop.length != tag.getInt("Bytes")) return;
        panel.paths = tag.getList("Files", Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
        panel.usbPresent = tag.getBoolean("UsbPresent");
        panel.usbId = panel.usbPresent ? tag.getString("UsbId") : "";
        panel.usbPaths = panel.usbPresent
                ? tag.getList("UsbFiles", Tag.TAG_STRING).stream().map(Tag::getAsString).toList()
                : List.of();
        panel.selected = tag.getString("Selected");
        panel.printer = tag.getBoolean("Printer");
        var previous = panel.installed.clone();
        for (var app : Software.values()) if (tag.getBoolean(app.key())) panel.installed.add(app);
        if (panel.session != null && panel.session.files != null) {
            try {
                panel.session.files.reload();
                panel.session.updateDesktopFiles();
                if (!panel.installed.equals(previous)) panel.session.open(null);
            } catch (IOException e) { mc.player.displayClientMessage(Component.literal(e.getMessage()), true); }
        }
        if (op.equals("open") || op.equals("resume")) {
            if (mc.screen == null) panel.enter();
        } else if (mc.screen instanceof DrawingScreen scanner) scanner.refresh(value);
        else {
            panel.awaitingMenu = false;
            mc.player.displayClientMessage(Component.literal(value), true);
        }
    }

    public boolean interactive() {
        return focused == this && !inApp && (world ? minecraft.screen instanceof WorldUiInputScreen : minecraft.screen == this);
    }

    public byte[] desktop() { return desktop; }
    public List<String> paths() { return paths; }
    @Override public boolean usbPresent() { return usbPresent; }
    @Override public String usbId() { return usbId; }
    @Override public List<String> usbPaths() { return usbPaths; }

    public void write(byte[] bytes) throws IOException {
        if (bytes.length > ComputerNetwork.MAX_DESKTOP) throw new IOException("桌面文件太大");
        var version = UUID.nameUUIDFromBytes(desktop);
        for (int i = 0; i < bytes.length; i += ComputerNetwork.CHUNK) {
            var t = ComputerNetwork.header(pos, disk, "desktop", "");
            t.putUUID("Version", version);
            t.putBoolean("First", i == 0);
            int end = Math.min(bytes.length, i + ComputerNetwork.CHUNK);
            t.putBoolean("Last", end == bytes.length);
            t.putByteArray("Data", Arrays.copyOfRange(bytes, i, end));
            send(t);
        }
        desktop = bytes;
    }

    private static void send(CompoundTag tag) {
        PacketDistributor.sendToServer(new ComputerNetwork.Action(tag));
    }

    boolean installed(Software software) { return installed.contains(software); }
    void request(String op, String value) { send(ComputerNetwork.header(pos, disk, op, value)); }
    void choose(String path) { request("select", path); }

    // Publishing or importing can enter the railway software's login window.
    void fileAction(String op, String path) {
        if (awaitingMenu || inApp) return;
        awaitingMenu = true;
        waitTicks = 0;
        request(op, path);
    }

    void launch(KuaYueOsSession.Program app) {
        if (awaitingMenu || inApp) return;
        if (app.equals(KuaYueOsSession.SCANNER)) {
            inApp = true;
            minecraft.setScreen(new DrawingScreen(this));
        } else {
            awaitingMenu = true;
            waitTicks = 0;
            request("launch", app.software().name());
        }
    }

    private void enter() {
        inApp = awaitingMenu = refreshing = false;
        var mc = Minecraft.getInstance();
        boolean wasWorld = world;
        world = ComputerSettings.world() && Constants.UI_BACKEND != null;
        if (!world) detach();
        if (session == null) session = new KuaYueOsSession(null, this);
        focused = this;
        view = new TicketOfficeComputerView();
        KuaYueOsRecovery.activate(session);
        if (!world) mc.setScreen(this);
        if (current == null) {
            try { session.open(null); }
            catch (RuntimeException e) { KuaYueOsRecovery.failedLaunch(session, null, session::restartAfterStop, e); }
        }
        if (world) {
            if (current != null && (!wasWorld || current.width != WIDTH || current.height != HEIGHT)) current.resize(mc, WIDTH, HEIGHT);
            width = WIDTH;
            height = HEIGHT;
            var backend = Constants.UI_BACKEND;
            if (!backend.containsRenderable(this)) backend.addRenderable(this, placement());
            updateLight(mc.level);
            backend.openPointer();
        }
    }

    @Override protected void init() {
        if (!world && current != null) current.resize(minecraft, width, height);
    }

    @Override public boolean isPauseScreen() { return false; }

    private static int physicalFrameDepth;

    static boolean renderingPhysicalFrame() {
        return physicalFrameDepth > 0;
    }

    static TicketOfficeComputerView activeView() {
        return focused != null && focused.world && focused.interactive() ? focused.view : null;
    }

    static void updatePlacement() {
        var mc = Minecraft.getInstance();
        if (mc.level != currentLevel) {
            for (var panel : computers.values()) panel.dispose();
            computers.clear();
            chunks.clear();
            focused = null;
            currentLevel = mc.level;
        }
        if (mc.level == null || mc.player == null) return;
        var iterator = computers.values().iterator();
        while (iterator.hasNext()) {
            var panel = iterator.next();
            if (!mc.level.hasChunkAt(panel.pos) || !mc.level.getBlockState(panel.pos).is(TicketOfficeComputer.BLOCK.get())
                    || mc.level.getBlockState(panel.pos).getValue(TicketOfficeComputer.FACING) != panel.facing) {
                panel.dispose();
                iterator.remove();
                continue;
            }
            if (mc.player.distanceToSqr(panel.pos.getCenter()) > MAX_DISTANCE_SQUARED) {
                panel.detach();
                continue;
            }
            if (panel != focused) continue;
            if (panel.awaitingMenu) {
                if (mc.player.containerMenu instanceof com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu) {
                    panel.awaitingMenu = false;
                    panel.inApp = true;
                } else if (++panel.waitTicks > 200) panel.awaitingMenu = false;
            }
            if (panel.inApp && mc.screen == null && !panel.refreshing && mc.player.isAlive()) {
                panel.refreshing = true;
                panel.request("resume", "");
            }
            if (!panel.inApp && !panel.awaitingMenu && !panel.interactive()) {
                focused = null;
                continue;
            }
            if (panel.interactive()) {
                panel.dispatchTick();
                if (panel.world) panel.updateLight(mc.level);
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
            if (minecraft.screen == this || inApp && minecraft.screen instanceof DrawingScreen) minecraft.setScreen(null);
            awaitingMenu = inApp = refreshing = false;
        }
    }

    Screen currentScreen() { return current; }

    void showScreen(Screen next) {
        if (current == next) return;
        if (current != null) current.removed();
        current = next;
        if (next != null) {
            if (world) {
                physicalFrameDepth++;
                try {
                    next.init(minecraft, WIDTH, HEIGHT);
                } finally {
                    physicalFrameDepth--;
                }
            } else {
                next.init(minecraft, width, height);
            }
        } else detach();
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
        if (world) physicalFrameDepth++;
        try {
            return action.test(screen);
        } catch (RuntimeException error) {
            if (!KuaYueOsRecovery.handleFailure(session, screen, phase, error)) throw error;
            return true;
        } finally {
            if (world) physicalFrameDepth--;
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!interactive()) {
            graphics.fill(0, 0, width, height, 0xff173437);
            graphics.drawCenteredString(minecraft.font, "KuaYueOS 2000", width / 2, height / 2, 0xffcde9ed);
            return;
        }
        dispatch("Drawing the workstation", screen -> {
            screen.renderWithTooltip(graphics, mouseX, mouseY, partialTick);
            return true;
        });
    }

    @Override public void mouseMoved(double x, double y) {
        if (!interactive()) return;
        dispatch("Handling pointer movement", screen -> {
            screen.mouseMoved(x, y);
            return true;
        });
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (!interactive()) return false;
        dispatch("Handling a click", screen -> screen.mouseClicked(x, y, button));
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        return interactive() && dispatch("Handling a click", screen -> screen.mouseReleased(x, y, button));
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return interactive() && dispatch("Dragging a window", screen -> screen.mouseDragged(x, y, button, dx, dy));
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        return interactive() && dispatch("Scrolling the workstation", screen -> screen.mouseScrolled(x, y, dx, dy));
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (!world && key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            minecraft.setScreen(null);
            return true;
        }
        return interactive() && dispatch("Handling a key", screen -> screen.keyPressed(key, scan, modifiers));
    }

    @Override public boolean keyReleased(int key, int scan, int modifiers) {
        return interactive() && dispatch("Handling a key", screen -> screen.keyReleased(key, scan, modifiers));
    }

    @Override public boolean charTyped(char character, int modifiers) {
        return interactive() && dispatch("Entering text", screen -> screen.charTyped(character, modifiers));
    }
}
