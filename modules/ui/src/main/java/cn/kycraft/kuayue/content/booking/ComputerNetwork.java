package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.spi.ui.SharedPanel;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import cn.kycraft.lattice.core.ui.SharedFrames;
import cn.kycraft.kuayue.storage.UsbDrives;
import cn.kycraft.kuayue.storage.Workstation;
import cn.kycraft.kuayue.storage.SoftwareReg;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.io.*;
import java.util.*;

/** Clients choose an operation. Paths, software ownership, USB drives and peripherals are resolved on the server. */
public final class ComputerNetwork {
    public record Action(CompoundTag data) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(ResourceLocation.parse("kuayue:computer_action"));
        @Override public Type<Action> type() { return TYPE; }
    }
    record Snapshot(CompoundTag data) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.parse("kuayue:computer_view"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public static final String SCANS = OfficeDevice.SCANS;
    public static final int MAX_DESKTOP = 8 << 20;

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Action.TYPE, StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, Action::data, Action::new),
                (r,c) -> c.enqueueWork(() -> handle((ServerPlayer)c.player(), r.data())));
        registrar.playToClient(Snapshot.TYPE, StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, Snapshot::data, Snapshot::new),
                (r,c) -> c.enqueueWork(() -> cn.kycraft.kuayue.content.booking.client.TicketOfficeComputerPanel.receive(r.data())));
    }

    public static CompoundTag header(BlockPos pos, UUID disk, String op, String value) {
        var t = new CompoundTag();
        t.putLong("Pos",pos.asLong());
        t.putUUID("Disk",disk);
        t.putString("Op",op);
        t.putString("Value",value);
        return t;
    }

    static ListTag index(List<String> paths, boolean usb) {
        var names = new ListTag();
        for (var path : paths) if (usb || !path.startsWith("系统/")) names.add(StringTag.valueOf(path));
        return names;
    }

    private static void send(ServerPlayer player, CompoundTag tag) {
        SharedFrames.encode(tag).send(part -> {
            // The first full desktop can itself be fragmented. Supply a return route even before
            // the receiver has a panel, so it can request another copy without applying a prefix.
            if (part != tag && tag.getString("Op").equals("open")) {
                part.putLong("Pos", tag.getLong("Pos"));
                part.putUUID("Disk", tag.getUUID("Disk"));
                part.putUUID("Opening", tag.getUUID("View"));
            }
            PacketDistributor.sendToPlayer(player, new Snapshot(part));
        });
    }

    private static List<ServerPlayer> viewers(OfficeDevice pc) {
        var players = new ArrayList<ServerPlayer>();
        for (var id : pc.desk.viewers()) {
            if (pc.getLevel().getPlayerByUUID(id) instanceof ServerPlayer p && pc.nearby(p)) players.add(p);
            else pc.desk.leave(id);
        }
        return players;
    }

    private static void scene(ServerPlayer player, OfficeDevice pc, String op) {
        var tag = header(pc.getBlockPos(), pc.disk, op, "");
        pc.desk.write(player.getUUID(), tag);
        send(player, tag);
    }

    private static void openApp(ServerPlayer player, OfficeDevice pc, String program) {
        if (!player.containerMenu.equals(player.inventoryMenu)) return;
        scene(player, pc, "foreground");
        if (program.equals("SCANNER")) return;
        var app = SoftwareReg.parse(program).id();
        var host = pc.connect(app);
        if (host == null) throw new IllegalArgumentException("请先安装软件");
        Workstation.Programs.launch(app, player, host);
        if (player.containerMenu != player.inventoryMenu)
            pc.desk.menu(player.getUUID(), player.containerMenu.containerId);
    }

    static void launch(ServerPlayer player, OfficeDevice pc, String program) {
        if (player.isSpectator() || !pc.desk.watching(player.getUUID()) || !pc.desk.foreground().isEmpty()) return;
        if (!program.equals("SCANNER")) {
            var app = SoftwareReg.parse(program);
            if (!app.standalone()) throw new IllegalArgumentException("请从桌面打开具体业务窗口");
            if (!pc.installed.contains(app.id())) throw new IllegalArgumentException("请先安装软件");
        }
        pc.desk.foreground(program);
        try {
            openApp(player, pc, program);
            pc.updateMonitor();
        } catch (RuntimeException failure) {
            pc.desk.foreground("");
            scene(player, pc, "restore");
            throw failure;
        }
        for (var other : viewers(pc)) {
            if (other == player) continue;
            try { openApp(other, pc, program); }
            catch (RuntimeException failure) { show(other, pc, "error", failure.getMessage()); }
        }
    }

    private static void resume(ServerPlayer player, OfficeDevice pc, long expected) {
        if (!pc.desk.watching(player.getUUID()) || expected != pc.desk.application() || pc.desk.foreground().isEmpty()) return;
        if (pc.desk.menu(player.getUUID()) >= 0 && player.containerMenu != player.inventoryMenu) return;
        pc.closeProgram();
        scheduleGame(pc);
        for (var other : viewers(pc)) {
            int menu = pc.desk.menu(other.getUUID());
            if (menu >= 0 && other.containerMenu != other.inventoryMenu && other.containerMenu.containerId == menu)
                other.closeContainer();
            pc.desk.menu(other.getUUID(), -1);
            show(other, pc, "resume", "");
        }
    }

    static void show(ServerPlayer player, OfficeDevice pc, String op, String value) {
        if (!pc.nearby(player)) return;
        if (op.equals("open")) {
            pc.desk.enter(player.getUUID());
            pc.updateMonitor();
        }
        else if (!op.equals("install") && !pc.desk.watching(player.getUUID())) return;
        try {
            var tag = header(pc.getBlockPos(), pc.disk, op, value);
            if (op.equals("open")) tag.putBoolean("UseMonitor", player.isShiftKeyDown());
            if (!op.equals("install")) {
                for (var program : pc.installed) tag.putBoolean(SoftwareReg.key(program), true);
                tag.putString("Selected", pc.selected);
                tag.putBoolean("Printer", pc.peripheral(false) != null);
                tag.putBoolean("Reader", pc.peripheral(true) != null);
                tag.putInt(
                        "LinkedCount",
                        cn.kycraft.kuayue.storage.DeviceLinks.connectedPositions(
                                        pc.getLevel(), pc.getBlockPos(), pc)
                                .size());
                var paths = pc.volume().paths();
                tag.putLong("Used", pc.volume().usedBytes());
                var usb = pc.usbVolume();
                tag.putBoolean("UsbPresent", usb != null);
                if (usb != null) tag.putUUID(UsbDrives.DISK_KEY, usb.id());
                var usbPaths = usb == null ? List.<String>of() : usb.paths();

                var desktop = paths.contains(OfficeDevice.SHELL) ? pc.volume().read(OfficeDevice.SHELL) : new byte[0];
                if (desktop.length > MAX_DESKTOP) throw new IOException("桌面文件过大");
                tag.put("Files", index(paths, false));
                tag.put("UsbFiles", index(usbPaths, true));
                tag.putByteArray("Shell", desktop);
                pc.desk.write(player.getUUID(), tag);
            }
            send(player, tag);
            if (op.equals("open") && !pc.desk.foreground().isEmpty()) openApp(player, pc, pc.desk.foreground());
            if (op.equals("update"))
                for (var other : viewers(pc)) if (other != player) show(other, pc, "sync", value);
        } catch (IOException | RuntimeException e) {
            player.sendSystemMessage(Component.literal("打开硬盘失败 · " + e.getMessage()));
        }
    }

    static void gameTick(OfficeDevice pc) {
        if (!pc.desk.foreground().isEmpty()) return;
        if (pc.desk.games.tick()) boards(pc, null, null);
        scheduleGame(pc);
    }

    private static void scheduleGame(OfficeDevice pc) {
        if (pc.desk.games.running() && pc.desk.foreground().isEmpty() && pc.getLevel() != null)
            pc.getLevel().scheduleTick(pc.getBlockPos(), pc.getBlockState().getBlock(), 1);
    }

    private static void boards(OfficeDevice pc, ServerPlayer actor, java.util.UUID window) {
        for (var other : viewers(pc)) {
            var state = header(pc.getBlockPos(), pc.disk, "boards", "");
            pc.desk.header(other.getUUID(), state);
            pc.desk.games.write(state);
            if (other == actor) state.getCompound(window.toString()).putBoolean("Actor", true);
            send(other, state);
        }
    }

    // The wire format accepts only one fixed raster. No file codecs, operator tokens or menu
    // payloads cross from an application to a bystander.
    private static Snapshot picture(OfficeDevice pc, ComputerPreview preview) {
        var tag = new CompoundTag();
        tag.putString("Op", "picture");
        tag.putLong("Pos", pc.getBlockPos().asLong());
        tag.putUUID("Screen", preview.id);
        tag.putByteArray("Pixels", preview.pixels());
        return new Snapshot(tag);
    }

    private static void publish(ServerPlayer player, OfficeDevice pc, CompoundTag tag) {
        var desk = pc.desk;
        var preview = desk.preview;
        if (player.isSpectator() || preview == null || !tag.hasUUID("Screen")
                || !preview.id.equals(tag.getUUID("Screen"))) return;
        if (desk.foreground().equals("SCANNER")) {
            if (player.containerMenu != player.inventoryMenu) return;
        } else if (!(player.containerMenu instanceof ModularUIContainerMenu menu)
                || menu.containerId != desk.menu(player.getUUID()) || !(menu.uiHolder instanceof SharedPanel.Holder)) return;
        var level = player.serverLevel();
        if (!preview.publish(player.getUUID(), level.getGameTime(), tag.getByteArray("Pixels"))) return;
        var image = picture(pc, preview);
        for (var observer : level.players()) {
            if (pc.nearby(observer)) PacketDistributor.sendToPlayer(observer, image);
        }
    }

    static void handle(ServerPlayer player, CompoundTag tag) {
        var pos = BlockPos.of(tag.getLong("Pos"));
        if (!player.level().hasChunkAt(pos) || !(player.level().getBlockEntity(pos) instanceof OfficeDevice pc)
                || !pc.computer() || !pc.nearby(player)) return;
        if (tag.getString("Op").equals("monitor")) {
            var preview = pc.desk.preview;
            if (preview != null && preview.pixels() != null && tag.hasUUID("Screen")
                    && preview.id.equals(tag.getUUID("Screen")))
                PacketDistributor.sendToPlayer(player, picture(pc, preview));
            return;
        }
        if (!tag.hasUUID("Disk") || !pc.disk.equals(tag.getUUID("Disk"))) return;
        var view = pc.desk.view(player.getUUID());
        try {
            if (!tag.getString("Op").equals("install")) {
                if (view == null || !tag.hasUUID("View") || !view.attachment.id().equals(tag.getUUID("View"))) return;
                if ("picture".equals(tag.getString("Op"))) {
                    publish(player, pc, tag);
                    return;
                }
                if ("retryOpen".equals(tag.getString("Op"))) {
                    show(player, pc, "open", "");
                    return;
                }
                tag = view.read(tag.getUUID("View"), tag.getLong("Request"), tag.getCompound("Input"));
                if (tag == null) return;
                if ("install".equals(tag.getString("Op"))) return;
            }
            String value = tag.getString("Value");
            String op = tag.getString("Op");
            if (op.equals("leave")) { pc.desk.leave(player.getUUID()); return; }
            if (op.equals("refresh")) { show(player, pc, "sync", ""); return; }
            if (player.isSpectator()) {
                if (view != null) scene(player, pc, "restore");
                return;
            }
            if (!op.equals("install") && (tag.getLong("Application") != pc.desk.application()
                    || !pc.desk.foreground().isEmpty() && !op.equals("resume")
                            && !(pc.desk.foreground().equals("SCANNER")
                                && Set.of("scan", "print", "select", "scan_name", "scan_page").contains(op)))) {
                scene(player, pc, "restore");
                return;
            }
            if (op.startsWith("usb_") || op.equals("import") || op.equals("package"))
                UsbDrives.requireCurrent(UsbDrives.readIdentity(tag), pc.usbId());
            switch (op) {
                case "game" -> {
                    if (tag.hasUUID("Window") && pc.desk.games.input(tag.getUUID("Window"), value, tag.getIntArray("Args"))) {
                        boards(pc, player, tag.getUUID("Window"));
                        scheduleGame(pc);
                    }
                    return;
                }
                case "shutdown" -> {
                    for (var other : viewers(pc)) scene(other, pc, "shutdown");
                    pc.desk.powerOff();
                    pc.updateMonitor();
                    return;
                }
                case "operate" -> {
                    var commands = tag.getList("Commands", Tag.TAG_COMPOUND);
                    pc.desk.apply(commands);
                    pc.updateMonitor();
                    scheduleGame(pc);
                    for (var other : viewers(pc)) {
                        var patch = header(pos, pc.disk, "patch", "");
                        pc.desk.header(other.getUUID(), patch);
                        patch.put("Commands", commands);
                        pc.desk.games.write(patch);
                        send(other, patch);
                    }
                    return;
                }
                case "pointer" -> {
                    var point = header(pos, pc.disk, "pointer", player.getGameProfile().getName());
                    point.putInt("X", Math.clamp(tag.getInt("X"), -1, 479));
                    point.putInt("Y", Math.clamp(tag.getInt("Y"), -1, 359));
                    for (var other : viewers(pc)) if (other != player) {
                        var copy = point.copy();
                        copy.putUUID("View", pc.desk.view(other.getUUID()).attachment.id());
                        send(other, copy);
                    }
                    return;
                }
                case "install" -> {
                    var program = SoftwareReg.parse(value);
                    if (!player.isHolding(stack -> stack.is(program.floppy().getEntry())))
                        throw new IllegalArgumentException("请保持手持对应的软件软盘");
                    pc.installed.add(program.id());
                    pc.setChanged();
                    for (var other : viewers(pc)) show(other, pc, "sync", "");
                    player.displayClientMessage(Component.literal(program.title() + " 已安装"), true);
                    return;
                }
                case "publish", "package", "import", "board", "usb_board" -> {
                    String result = Workstation.Programs.publish(player, pc, op, value);
                    if (!result.isEmpty()) show(player,pc,"update",result);
                    return;
                }
                case "launch" -> { launch(player, pc, value); return; }
                case "files" -> {
                    var volume = pc.volume();
                    byte[] current = volume.paths().contains(OfficeDevice.SHELL) ? volume.read(OfficeDevice.SHELL) : new byte[0];
                    var updated = DesktopFiles.apply(current, tag.getList("Changes", Tag.TAG_COMPOUND));
                    volume.write(OfficeDevice.SHELL, updated);
                    for (var other : viewers(pc)) show(other, pc, "sync", "");
                    return;
                }
                case "scan_name", "scan_page" -> {
                    pc.desk.scanner(op.equals("scan_name") ? value : null,
                            op.equals("scan_page") ? tag.getInt("Page") : null);
                    for (var other : viewers(pc)) {
                        var state = header(pos, pc.disk, "scanner", "");
                        pc.desk.header(other.getUUID(), state);
                        send(other, state);
                    }
                    return;
                }
                case "scan" -> pc.scan(value.strip());
                case "select" -> pc.select(value);
                case "print" -> pc.printScan();
                case "usb_copy_in" -> pc.copyFromUsb(value, tag.getBoolean("Replace"));
                case "usb_copy_out" -> pc.copyToUsb(value, tag.getBoolean("Replace"));
                case "usb_delete" -> pc.deleteFromUsb(value);
                case "usb_eject" -> {
                    if (!pc.ejectUsb(player)) throw new IllegalArgumentException("当前未插入 U 盘");
                }
                case "resume" -> { resume(player, pc, tag.getLong("Application")); return; }
                default -> { return; }
            }
            if (pc.desk.foreground().equals("SCANNER") && (op.equals("scan") || op.equals("select")))
                pc.desk.scanner(null, -1);
            show(player, pc, "update", switch (tag.getString("Op")) {
                case "scan" -> "扫描完成";
                case "print" -> "已出图，请取走成品";
                case "usb_copy_in" -> "已从 U 盘拷入 " + value;
                case "usb_copy_out" -> "已拷出到 U 盘 " + value;
                case "usb_delete" -> "已从 U 盘删除 " + value;
                case "usb_eject" -> "已弹出 U 盘";
                default -> "已选择扫描件";
            });
        } catch (IOException | RuntimeException error) {
            if (view != null) view.commands.reset();
            show(player, pc, "error", Objects.toString(error.getMessage(), "电脑操作失败"));
        }
    }

}
