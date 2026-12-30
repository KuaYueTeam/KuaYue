package cn.kycraft.kuayue.content.booking.client;

import net.minecraft.resources.ResourceLocation;
import cn.kycraft.kuayue.content.booking.ComputerNetwork;
import cn.kycraft.kuayue.content.booking.DesktopCommands;
import cn.kycraft.kuayue.content.booking.DesktopFiles;
import cn.kycraft.lattice.core.ui.SharedFrames;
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

import cn.kycraft.kuayue.storage.SoftwareReg;
import cn.kycraft.kuayue.storage.UsbDrives;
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
    private UUID usbDisk;
    private long used;
    private List<String> usbPaths = List.of();
    private final Set<ResourceLocation> installed = new HashSet<>();
    String selected = "";
    boolean printer;
    private boolean world;
    private boolean awaitingMenu;
    private boolean inApp;
    private boolean refreshing;
    private long revision;
    private CompoundTag shown;
    private int waitTicks;
    private UUID attachment;
    private long application;
    private long latestWrite;
    private boolean recovering;
    private CompoundTag confirmed = new CompoundTag();
    private final Map<Long, ListTag> pending = new LinkedHashMap<>();
    private static CompoundTag opening;
    private static int retries;
    private static final SharedFrames.Receiver frames = new SharedFrames.Receiver();
    private record Pointer(int x, int y, long until) {}
    private final Map<String, Pointer> pointers = new HashMap<>();
    private int mouseX = -1, mouseY = -1, nextPointer;

    /** Accept a part on the client thread. Only a complete frame can change an open desktop. */
    public static void receive(CompoundTag part) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mc.level != currentLevel) updatePlacement();
        if (part.hasUUID("Opening") && part.hasUUID("Disk")) {
            opening = ComputerNetwork.header(BlockPos.of(part.getLong("Pos")), part.getUUID("Disk"), "retryOpen", "");
            opening.putUUID("View", part.getUUID("Opening"));
        }
        try {
            var tag = frames.accept(part);
            if (tag == null) return;
            opening = null;
            retries = 0;
            apply(mc, tag);
        } catch (IOException | IllegalArgumentException failure) {
            retryTransfer();
        }
    }

    private static void retryTransfer() {
        if (++retries > 2) {
            opening = null;
            Minecraft.getInstance().player.displayClientMessage(Component.literal("电脑同步失败，请重新打开"), true);
        } else if (opening != null) PacketDistributor.sendToServer(new ComputerNetwork.Action(opening));
        else if (focused != null) focused.refresh();
    }

    private static void apply(Minecraft mc, CompoundTag tag) {
        var pos = BlockPos.of(tag.getLong("Pos"));
        var disk = tag.getUUID("Disk");
        String op = tag.getString("Op"), value = tag.getString("Value");
        if (!op.equals("open") && !op.equals("install")) {
            var target = computers.get(pos);
            if (target == null || focused != target || !disk.equals(target.disk)
                    || !tag.hasUUID("View") || !tag.getUUID("View").equals(target.attachment)) return;
        }
        if (op.equals("boards")) {
            if (focused.session != null && focused.application == tag.getLong("Application")) focused.session.boards(tag);
            return;
        }
        if (op.equals("scanner")) {
            if (focused.application == tag.getLong("Application") && mc.screen instanceof DrawingScreen scanner)
                scanner.follow(tag);
            return;
        }
        if (op.equals("pointer")) {
            focused.pointers.put(value, new Pointer(tag.getInt("X"), tag.getInt("Y"), net.minecraft.Util.getMillis() + 1700));
            return;
        }
        if (op.equals("patch") || op.equals("restore") || op.equals("foreground")) {
            var panel = computers.get(pos);
            if (panel == null || focused != panel || !disk.equals(panel.disk) || panel.session == null) return;
            panel.follow(tag);
            if (op.equals("foreground")) {
                if (tag.getString("Foreground").equals("SCANNER")) {
                    panel.inApp = true;
                    panel.awaitingMenu = false;
                    var scanner = new DrawingScreen(panel);
                    mc.setScreen(scanner);
                    scanner.follow(tag);
                } else {
                    panel.awaitingMenu = true;
                    panel.waitTicks = 0;
                }
            }
            return;
        }
        var state = mc.level.getBlockState(pos);
        if (!state.is(TicketOfficeComputer.BLOCK.get()) || mc.player.distanceToSqr(pos.getCenter()) > MAX_DISTANCE_SQUARED) return;
        if (op.equals("install")) {
            var app = SoftwareReg.parse(value);
            mc.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(ok -> {
                mc.setScreen(null);
                if (ok) PacketDistributor.sendToServer(new ComputerNetwork.Action(ComputerNetwork.header(pos, disk, "install", value)));
            }, Component.literal("安装软件"), Component.literal("将 " + app.title() + " 安装到此电脑？")));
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
        if (op.equals("open")) {
            panel.attachment = tag.getUUID("View");
            panel.pending.clear();
            panel.pointers.clear();
            panel.latestWrite = 0;
            panel.shown = null;
            panel.recovering = false;
        }
        if (tag.getLong("Completed") == panel.latestWrite || panel.recovering) panel.latestWrite = 0;
        if (panel.latestWrite == 0) panel.desktop = tag.getByteArray("Shell");
        panel.used = tag.getLong("Used");
        panel.paths = tag.getList("Files", Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
        panel.usbPresent = tag.getBoolean("UsbPresent");
        panel.usbDisk = UsbDrives.readIdentity(tag);
        panel.usbPaths = tag.getList("UsbFiles", Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
        panel.selected = tag.getString("Selected");
        panel.printer = tag.getBoolean("Printer");
        var previous = Set.copyOf(panel.installed);
        panel.installed.clear();
        for (var app : SoftwareReg.entries()) if (tag.getBoolean(SoftwareReg.key(app.id()))) panel.installed.add(app.id());
        if (panel.session != null && panel.session.files != null) {
            try {
                panel.session.files.reload();
                panel.session.updateDesktopFiles();
                if (!panel.installed.equals(previous)) panel.session.open(null);
            } catch (IOException e) { mc.player.displayClientMessage(Component.literal(e.getMessage()), true); }
        }
        if (op.equals("open") || op.equals("resume")) {
            if (op.equals("resume") && focused == panel && mc.screen instanceof DrawingScreen) mc.setScreen(null);
            if (mc.screen == null) panel.enter();
            if (focused == panel) panel.follow(tag);
        } else if (mc.screen instanceof DrawingScreen scanner) {
            if (panel.application == tag.getLong("Application")) scanner.refresh(value, tag);
        }
        else {
            panel.follow(tag);
            if (op.equals("sync")) return;
            panel.awaitingMenu = false;
            mc.player.displayClientMessage(Component.literal(value), true);
        }
    }

    private void refresh() {
        if (attachment == null) return;
        recovering = true;
        frames.reset();
        request("refresh", "");
    }

    private void follow(CompoundTag tag) {
        if (session == null) return;
        boolean patch = tag.getString("Op").equals("patch");
        long next = tag.getLong("Revision");
        if (patch && (recovering || next <= revision)) return;
        if (patch && next != revision + 1) {
            refresh();
            return;
        }
        // Preserve local gestures that were made between client ticks.
        if (shown != null && interactive() && !recovering && patch) publish();
        try {
            confirmed = patch
                    ? DesktopCommands.apply(confirmed, tag.getList("Commands", Tag.TAG_COMPOUND))
                    : tag.getCompound("Desktop");
            revision = next;
            application = tag.getLong("Application");
            if (recovering) pending.clear();
            recovering = false;
            pending.remove(tag.getLong("Completed"));
            CompoundTag visible = confirmed;
            for (var commands : pending.values()) {
                try { visible = DesktopCommands.apply(visible, commands); }
                catch (IllegalArgumentException conflict) { break; }
            }
            if (!visible.equals(shown)) session.follow(visible);
            session.boards(tag);
            shown = session.capture();
        } catch (IOException | IllegalArgumentException failure) {
            if (patch) refresh();
            else minecraft.player.displayClientMessage(Component.literal("读取桌面失败 " + failure.getMessage()), true);
        }
    }

    private void publish() {
        if (session == null || shown == null || recovering || !interactive()) return;
        var next = session.capture();
        if (next.equals(shown)) return;
        var commands = DesktopCommands.between(shown, next);
        shown = next;
        if (commands.isEmpty()) return;
        var tag = action("operate", "");
        tag.put("Commands", commands);
        pending.put(send(tag), commands);
    }

    public boolean interactive() {
        return focused == this && !inApp && (world ? minecraft.screen instanceof WorldUiInputScreen : minecraft.screen == this);
    }

    public byte[] desktop() { return desktop; }
    public List<String> paths() { return paths; }
    @Override public boolean usbPresent() { return usbPresent; }
    @Override public String usbId() { return UsbDrives.shortId(usbDisk); }
    @Override public long usedBytes() { return used; }
    @Override public List<String> usbPaths() { return usbPaths; }

    @Override public void write(byte[] bytes) throws IOException {
        if (bytes.length > ComputerNetwork.MAX_DESKTOP) throw new IOException("桌面文件太大");
        var changes = DesktopFiles.changes(desktop, bytes);
        if (changes.isEmpty()) return;
        var tag = action("files", "");
        tag.put("Changes", changes);
        latestWrite = send(tag);
        used += bytes.length - desktop.length;
        desktop = bytes;
    }

    private long send(CompoundTag command) {
        long key = cn.kycraft.lattice.core.ui.SharedAttachment.requestKey();
        SharedFrames.encode(command).send(part -> {
            var tag = ComputerNetwork.header(pos, disk, "input", "");
            tag.putUUID("View", attachment);
            tag.putLong("Request", key);
            tag.put("Input", part);
            PacketDistributor.sendToServer(new ComputerNetwork.Action(tag));
        });
        return key;
    }

    boolean installed(ResourceLocation software) { return installed.contains(software); }
    private CompoundTag action(String op, String value) {
        var tag = ComputerNetwork.header(pos, disk, op, value);
        tag.putLong("Application", application);
        if (usbDisk != null) tag.putUUID(UsbDrives.DISK_KEY, usbDisk);
        return tag;
    }

    void request(String op, String value) { send(action(op, value)); }

    Runnable copyOrConfirm(String path, boolean intoComputer) {
        var tag = action(intoComputer ? "usb_copy_in" : "usb_copy_out", path);
        if (!(intoComputer ? paths : usbPaths).contains(path)) {
            send(tag);
            return null;
        }
        tag.putBoolean("Replace", true);
        return () -> send(tag);
    }
    void gameInput(Screen window, String key, int[] values) {
        if (!interactive() || minecraft.player.isSpectator()) return;
        publish();
        String id = session.mountOf(window);
        if (id.isEmpty()) return;
        var tag = action("game", key);
        tag.putUUID("Window", java.util.UUID.fromString(id));
        tag.putIntArray("Args", values);
        send(tag);
    }

    long scanName(String name) { return send(action("scan_name", name)); }

    void scanPage(int page) {
        var command = action("scan_page", "");
        command.putInt("Page", page);
        send(command);
    }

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
        publish();
        awaitingMenu = true;
        waitTicks = 0;
        request("launch", app.equals(KuaYueOsSession.SCANNER) ? "SCANNER" : app.software().toString());
    }

    private void enter() {
        inApp = awaitingMenu = refreshing = false;
        var mc = Minecraft.getInstance();
        boolean wasWorld = world;
        world = ComputerSettings.world() && Constants.UI_BACKEND != null;
        if (!world) removeDisplay();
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
            width = WIDTH;
            height = HEIGHT;
            if (!wasWorld || current != null && (current.width != WIDTH || current.height != HEIGHT)) {
                session.resizeWindows(current);
                if (current != null) initializeWindow(current);
            }
            var backend = Constants.UI_BACKEND;
            if (!backend.containsRenderable(this)) backend.addRenderable(this, placement());
            updateLight(mc.level);
            backend.openPointer();
        }
    }

    @Override protected void init() {
        if (world || session == null) return;
        session.resizeWindows(current);
        if (current != null) current.resize(minecraft, width, height);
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
            frames.reset();
            opening = null;
            retries = 0;
            focused = null;
            currentLevel = mc.level;
        }
        if (mc.level == null || mc.player == null) return;
        if (frames.expire()) retryTransfer();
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
                if (mc.player.isSpectator()) {
                    panel.detach();
                    continue;
                }
                panel.refreshing = true;
                panel.request("resume", "");
            }
            if (!panel.inApp && !panel.awaitingMenu && !panel.interactive()) {
                panel.request("leave", "");
                focused = null;
                continue;
            }
            if (panel.interactive()) {
                panel.dispatchTick();
                panel.publish();
                if (++panel.nextPointer >= 3 && !mc.player.isSpectator()) {
                    panel.nextPointer = 0;
                    var point = panel.action("pointer", "");
                    point.putInt("X", panel.mouseX);
                    point.putInt("Y", panel.mouseY);
                    panel.send(point);
                }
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

    private void removeDisplay() {
        removeLight();
        var backend = Constants.UI_BACKEND;
        if (backend != null && backend.containsRenderable(this)) backend.removeRenderable(this);
    }

    // Leaving the viewer never requests application shutdown. A normal in-program exit does.
    static void leaveViewer(net.neoforged.neoforge.client.event.ScreenEvent.KeyPressed.Pre event) {
        var panel = focused;
        if (panel == null || event.getKeyCode() != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE
                || panel.minecraft.player == null || !panel.inApp
                || (!Screen.hasShiftDown() && !panel.minecraft.player.isSpectator())) return;
        event.setCanceled(true);
        panel.detach();
        if (panel.minecraft.screen == event.getScreen()) event.getScreen().onClose();
    }

    private void detach() {
        removeDisplay();
        if (focused == this) {
            if (currentLevel == minecraft.level && minecraft.player != null && disk != null) request("leave", "");
            focused = null;
            if (minecraft.screen instanceof WorldUiInputScreen pointer) pointer.onClose();
            if (minecraft.screen == this || inApp && minecraft.screen instanceof DrawingScreen) minecraft.setScreen(null);
            awaitingMenu = inApp = refreshing = false;
        }
    }

    Screen currentScreen() { return current; }

    void initializeWindow(Screen screen) {
        if (world) physicalFrameDepth++;
        try { screen.init(minecraft, width, height); }
        finally { if (world) physicalFrameDepth--; }
    }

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
            var viewport = KuaYueDesktop.viewport(width, height);
            this.mouseX = (int) ((mouseX - viewport.x()) / viewport.scale());
            this.mouseY = (int) ((mouseY - viewport.y()) / viewport.scale());
            pointers.values().removeIf(p -> p.until() < net.minecraft.Util.getMillis());
            pointers.forEach((name, p) -> {
                if (p.x() < 0 || p.y() < 0) return;
                int x = Math.round(viewport.x() + p.x() * viewport.scale());
                int y = Math.round(viewport.y() + p.y() * viewport.scale());
                graphics.pose().pushPose();
                graphics.pose().translate(0, 0, 900);
                graphics.fill(x, y, x + 5, y + 2, 0xff55ffff);
                graphics.fill(x, y, x + 2, y + 5, 0xff55ffff);
                graphics.drawString(font, name, x + 5, y + 4, 0xff55ffff);
                graphics.pose().popPose();
            });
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
        if (!world && key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE
                && !(current instanceof KuaYueOsScreen shell && shell.hasOverlay())
                && !(current instanceof DesktopUtilityScreen utility && utility.hasOverlay())) {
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
