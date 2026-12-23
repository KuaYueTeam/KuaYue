package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.storage.UsbDrives;
import cn.kycraft.kuayue.storage.Workstation;
import cn.kycraft.kuayue.storage.Workstation.Software;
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

    private static ListTag encodeIndex(List<String> paths, boolean skipSystem) throws IOException {
        var names = new ListTag();
        int size = 0;
        for (var path : paths) {
            if (skipSystem && path.startsWith("系统/")) continue;
            size += 4 + path.length() * 3;
            if (size > MAX_INDEX_BYTES) throw new IOException("文件索引太大");
            names.add(StringTag.valueOf(path));
        }
        return names;
    }

    static void show(ServerPlayer player, OfficeDevice pc, String op, String value) {
        if (!pc.nearby(player)) return;
        try {
            var tag = header(pc.getBlockPos(), pc.disk, op, value);
            if (!op.equals("install")) {
                for (var program : pc.installed) tag.putBoolean(program.key(), true);
                tag.putString("Selected", pc.selected);
                tag.putBoolean("Printer", pc.peripheral(false) != null);
                tag.putBoolean("Reader", pc.peripheral(true) != null);
                tag.putInt(
                        "LinkedCount",
                        cn.kycraft.kuayue.storage.DeviceLinks.connectedPositions(
                                        pc.getLevel(), pc.getBlockPos(), pc)
                                .size());
                var paths = pc.volume().paths();
                tag.put("Files", encodeIndex(paths, true));

                boolean hasUsb = pc.hasUsb();
                tag.putBoolean("UsbPresent", hasUsb);
                if (hasUsb) {
                    UUID usbId = pc.usbId();
                    if (usbId != null) tag.putString("UsbId", UsbDrives.shortId(usbId));
                    var usb = pc.usbVolume();
                    tag.put("UsbFiles", usb == null ? new ListTag() : encodeIndex(usb.paths(), false));
                }

                var desktop = paths.contains(OfficeDevice.SHELL) ? pc.volume().read(OfficeDevice.SHELL) : new byte[0];
                if (desktop.length > MAX_DESKTOP) throw new IOException("桌面文件过大");
                for (int i = 0; i < desktop.length; i += CHUNK) {
                    var chunk = header(pc.getBlockPos(), pc.disk, "chunk", "");
                    chunk.putBoolean("First", i == 0);
                    chunk.putByteArray("Data", Arrays.copyOfRange(desktop, i, Math.min(desktop.length, i + CHUNK)));
                    PacketDistributor.sendToPlayer(player, new Snapshot(chunk));
                }
                tag.putInt("Bytes", desktop.length);
            }
            PacketDistributor.sendToPlayer(player, new Snapshot(tag));
        } catch (IOException | RuntimeException e) {
            player.sendSystemMessage(Component.literal("打开硬盘失败 · " + e.getMessage()));
        }
    }

    private static void handle(ServerPlayer player, CompoundTag tag) {
        var pos = BlockPos.of(tag.getLong("Pos"));
        if (!tag.hasUUID("Disk") || !player.level().hasChunkAt(pos)
                || !(player.level().getBlockEntity(pos) instanceof OfficeDevice pc)
                || !pc.computer() || !pc.nearby(player) || !pc.disk.equals(tag.getUUID("Disk"))) return;
        String value = tag.getString("Value");
        try {
            switch (tag.getString("Op")) {
                case "install" -> {
                    var program = Software.valueOf(value);
                    if (!player.isHolding(stack -> stack.getItem() instanceof ComputerHardware.Floppy f && f.program == program))
                        throw new IllegalArgumentException("请保持手持对应的软件软盘");
                    pc.installed.add(program);
                    pc.setChanged();
                    player.displayClientMessage(Component.literal(program.title + " 已安装"), true);
                    return;
                }
                case "publish", "package", "import", "board", "usb_board" -> {
                    boolean usb = tag.getString("Op").equals("import");
                    var host = pc.connect(tag.getString("Op").endsWith("board") ? Software.STPC : usb?Software.DMIS_MAINT:Software.TIMETABLE);
                    if (host == null || !host.valid(player)) throw new IllegalArgumentException("缺少对应软件");
                    String result = Workstation.Programs.publish(player, host, tag.getString("Op"),value);
                    if (!result.isEmpty()) show(player,pc,"update",result);
                    return;
                }
                case "launch" -> {
                    var app = Software.valueOf(value);
                    var host = pc.connect(app);
                    if (host == null) throw new IllegalArgumentException("请先安装软件");
                    Workstation.Programs.launch(app, player, host);
                    return;
                }
                case "desktop" -> { saveDesktop(player, pc, tag); return; }
                case "scan" -> pc.scan(value.strip());
                case "select" -> pc.select(value);
                case "print" -> pc.printScan();
                case "usb_copy_in" -> pc.copyFromUsb(value);
                case "usb_copy_out" -> pc.copyToUsb(value);
                case "usb_delete" -> pc.deleteFromUsb(value);
                case "usb_eject" -> {
                    if (!pc.ejectUsb(player)) throw new IllegalArgumentException("当前未插入 U 盘");
                }
                case "resume" -> { show(player, pc, "resume", ""); return; }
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
    }
}
