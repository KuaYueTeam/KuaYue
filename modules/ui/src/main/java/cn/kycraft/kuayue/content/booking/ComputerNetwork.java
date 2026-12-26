package cn.kycraft.kuayue.content.booking;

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

    private record Upload(UUID disk, UUID version, ByteArrayOutputStream bytes) {}
    private static final Map<ServerPlayer, Upload> UPLOADS = new WeakHashMap<>();
    public static final String SCANS = OfficeDevice.SCANS;
    public static final int MAX_DESKTOP = 8 << 20;
    public static final int CHUNK = 24000;
    private static final Map<ServerPlayer, Upload> SCENES = new WeakHashMap<>();
    private static final int MAX_SCENE = 256 << 10;
    private static final int MAX_INDEX_BYTES = 450000;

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

    // Bound each packet independently. A large directory must remain accessible for cleanup.
    static void sendIndex(List<String> paths, boolean usb, java.util.function.Consumer<ListTag> send) {
        var names = new ListTag();
        int size = 0;
        for (var path : paths) {
            if (!usb && path.startsWith("系统/")) continue;
            int length = 4 + path.length() * 3;
            if (!names.isEmpty() && size + length > MAX_INDEX_BYTES) {
                send.accept(names);
                names = new ListTag();
                size = 0;
            }
            size += length;
            names.add(StringTag.valueOf(path));
        }
        if (!names.isEmpty()) send.accept(names);
    }

    private static void index(ServerPlayer player, OfficeDevice pc, List<String> paths, boolean usb) {
        sendIndex(paths, usb, names -> {
            var page = header(pc.getBlockPos(), pc.disk, "index", "");
            page.putBoolean("Usb", usb);
            page.put("Files", names);
            PacketDistributor.sendToPlayer(player, new Snapshot(page));
        });
    }

    /** Split even a full Chinese notepad document below the serverbound packet limit. */
    public static void sendScene(BlockPos pos, UUID disk, long revision, CompoundTag scene,
                                 java.util.function.Consumer<CompoundTag> send) throws IOException {
        var bytes = new ByteArrayOutputStream();
        NbtIo.write(scene, new DataOutputStream(bytes));
        var data = bytes.toByteArray();
        if (data.length > MAX_SCENE) throw new IOException("桌面窗口资料过大");
        for (int i = 0; i < data.length; i += CHUNK) {
            var tag = header(pos, disk, "scene", "");
            tag.putLong("Revision", revision);
            tag.putBoolean("First", i == 0);
            tag.putBoolean("Last", i + CHUNK >= data.length);
            tag.putByteArray("Data", Arrays.copyOfRange(data, i, Math.min(data.length, i + CHUNK)));
            send.accept(tag);
        }
    }

    private static CompoundTag receiveScene(ServerPlayer player, OfficeDevice pc, CompoundTag tag) throws IOException {
        var version = new UUID(0, tag.getLong("Revision"));
        if (tag.getBoolean("First")) SCENES.put(player, new Upload(pc.disk, version, new ByteArrayOutputStream()));
        var upload = SCENES.remove(player);
        var chunk = tag.getByteArray("Data");
        if (upload == null || !upload.disk.equals(pc.disk) || !upload.version.equals(version)
                || chunk.length > CHUNK || upload.bytes.size() + chunk.length > MAX_SCENE)
            throw new IOException("桌面同步中断");
        upload.bytes.writeBytes(chunk);
        if (!tag.getBoolean("Last")) {
            SCENES.put(player, upload);
            return null;
        }
        return Objects.requireNonNull(NbtIo.read(new DataInputStream(new ByteArrayInputStream(
                upload.bytes.toByteArray())), NbtAccounter.create(2L << 20)));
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
        pc.desk.write(tag);
        PacketDistributor.sendToPlayer(player, new Snapshot(tag));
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
        } catch (RuntimeException failure) {
            pc.desk.foreground("");
            scene(player, pc, "scene");
            throw failure;
        }
        for (var other : viewers(pc)) {
            if (other == player) continue;
            try { openApp(other, pc, program); }
            catch (RuntimeException failure) { show(other, pc, "error", failure.getMessage()); }
        }
    }

    private static void resume(ServerPlayer player, OfficeDevice pc, long expected) {
        if (!pc.desk.watching(player.getUUID()) || expected != pc.desk.revision()) return;
        pc.closeProgram();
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
        try {
            var tag = header(pc.getBlockPos(), pc.disk, op, value);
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
                PacketDistributor.sendToPlayer(player,
                        new Snapshot(header(pc.getBlockPos(), pc.disk, "begin", "")));
                index(player, pc, paths, false);
                index(player, pc, usbPaths, true);
                for (int i = 0; i < desktop.length; i += CHUNK) {
                    var chunk = header(pc.getBlockPos(), pc.disk, "chunk", "");
                    chunk.putByteArray("Data", Arrays.copyOfRange(desktop, i, Math.min(desktop.length, i + CHUNK)));
                    PacketDistributor.sendToPlayer(player, new Snapshot(chunk));
                }
                tag.putInt("Bytes", desktop.length);
                if (op.equals("open")) pc.desk.enter(player.getUUID());
                pc.desk.write(tag);
            }
            PacketDistributor.sendToPlayer(player, new Snapshot(tag));
            if (op.equals("open") && !pc.desk.foreground().isEmpty()) openApp(player, pc, pc.desk.foreground());
            if (op.equals("update"))
                for (var other : viewers(pc)) if (other != player) show(other, pc, "sync", value);
        } catch (IOException | RuntimeException e) {
            player.sendSystemMessage(Component.literal("打开硬盘失败 · " + e.getMessage()));
        }
    }

    static void handle(ServerPlayer player, CompoundTag tag) {
        var pos = BlockPos.of(tag.getLong("Pos"));
        if (!tag.hasUUID("Disk") || !player.level().hasChunkAt(pos)
                || !(player.level().getBlockEntity(pos) instanceof OfficeDevice pc)
                || !pc.computer() || !pc.nearby(player) || !pc.disk.equals(tag.getUUID("Disk"))) return;
        String value = tag.getString("Value");
        try {
            String op = tag.getString("Op");
            if (player.isSpectator() && !op.equals("leave")) {
                if (op.equals("scene")) scene(player, pc, "scene");
                return;
            }
            if (op.startsWith("usb_") || op.equals("import") || op.equals("package"))
                UsbDrives.requireCurrent(UsbDrives.readIdentity(tag), pc.usbId());
            switch (op) {
                case "leave" -> { pc.desk.leave(player.getUUID()); return; }
                case "scene" -> {
                    if (!pc.desk.watching(player.getUUID())) return;
                    var incoming = receiveScene(player, pc, tag);
                    if (incoming == null) return;
                    boolean accepted = pc.desk.change(player.getUUID(), tag.getLong("Revision"), incoming);
                    if (accepted) {
                        for (var other : viewers(pc)) scene(other, pc, other == player ? "ack" : "scene");
                    } else scene(player, pc, "scene");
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
                case "desktop" -> { saveDesktop(player, pc, tag); return; }
                case "scan" -> pc.scan(value.strip());
                case "select" -> pc.select(value);
                case "print" -> pc.printScan();
                case "usb_copy_in" -> pc.copyFromUsb(value, tag.getBoolean("Replace"));
                case "usb_copy_out" -> pc.copyToUsb(value, tag.getBoolean("Replace"));
                case "usb_delete" -> pc.deleteFromUsb(value);
                case "usb_eject" -> {
                    if (!pc.ejectUsb(player)) throw new IllegalArgumentException("当前未插入 U 盘");
                }
                case "resume" -> { resume(player, pc, tag.getLong("Revision")); return; }
                default -> { return; }
            }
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
            UPLOADS.remove(player);
            show(player, pc, "error", Objects.toString(error.getMessage(), "电脑操作失败"));
        }
    }

    private static void saveDesktop(ServerPlayer player, OfficeDevice pc, CompoundTag tag) throws IOException {
        var version = tag.getUUID("Version");
        if (tag.getBoolean("First")) UPLOADS.put(player, new Upload(pc.disk, version, new ByteArrayOutputStream()));
        var upload = UPLOADS.get(player);
        var chunk = tag.getByteArray("Data");
        if (upload == null || !upload.disk.equals(pc.disk) || !upload.version.equals(version)
                || chunk.length > CHUNK || upload.bytes.size() + chunk.length > MAX_DESKTOP)
            throw new IOException("桌面写入已中断");
        upload.bytes.writeBytes(chunk);
        if (!tag.getBoolean("Last")) return;
        UPLOADS.remove(player);
        var volume = pc.volume();
        var old = volume.paths().contains(OfficeDevice.SHELL) ? volume.read(OfficeDevice.SHELL) : new byte[0];
        if (!UUID.nameUUIDFromBytes(old).equals(version)) throw new IOException("其他用户已修改桌面，已重新加载");
        var data = upload.bytes.toByteArray();
        KuaYueFiles.validateDesktop(data);
        volume.write(OfficeDevice.SHELL, data);
        for (var other : viewers(pc)) if (other != player) show(other, pc, "sync", "");
    }
}
