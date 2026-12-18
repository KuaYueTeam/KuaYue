package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.driving.card.LkjCardService;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.interlocking.survey.*;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;

import lib.kasuga.core.saved.ExternalNbtView;

import net.minecraft.commands.Commands;
import net.minecraft.nbt.*;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.io.*;
import java.util.*;

/** Only the source atlas held when opening this menu and the player's work volume are readable. */
public final class DesignMenu implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:interlocking");
    static final UUID VIEW_ID = new UUID(0, 1);
    static final ExternalNbtView<Snapshot> VIEW =
            new ExternalNbtView<>(ID, (tag, r) -> Snapshot.read(tag));

    enum Operation {
        LIST,
        IMPORT,
        OPEN,
        UPDATE,
        APPLY,
        SAVE,
        PRINT,
        CANCEL,
        STORE_TEMPLATE,
        EXPORT_TEMPLATE,
        DELETE_TEMPLATE,
        LIBRARY
    }

    record Snapshot(
            String name,
            String message,
            List<String> files,
            InterlockingProject project,
            boolean imported,
            boolean error,
            boolean update,
            boolean saved,
            boolean applied,
            boolean cancelled,
            TemplateLibrary.Catalog catalog,
            boolean stored) {
        static Snapshot read(CompoundTag tag) {
            return new Snapshot(
                    tag.getString("Name"),
                    tag.getString("Message"),
                    tag.getList("Files", Tag.TAG_STRING).stream().map(Tag::getAsString).toList(),
                    tag.contains("Project") ? DesignFiles.decode(tag.getCompound("Project")) : null,
                    tag.getBoolean("Imported"),
                    tag.getBoolean("Error"),
                    tag.getBoolean("Update"),
                    tag.getBoolean("Saved"),
                    tag.getBoolean("Applied"),
                    tag.getBoolean("Cancelled"),
                    tag.contains("Library")
                            ? TemplateLibrary.decode(
                                    tag.getByteArray("Library"), TemplateLibrary.Catalog.class)
                            : null,
                    tag.getBoolean("Stored"));
        }
    }

    private record Request(
            int menu, Operation op, String name, boolean first, boolean last, byte[] chunk)
            implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ID);

        public Type<Request> type() {
            return TYPE;
        }
    }

    private final ItemStack original;
    private final UUID archive;
    private final int slot;
    private InterlockingProject current, pending;
    private String name = "";
    private ByteArrayOutputStream upload;
    private String uploadName;
    private Operation uploadOp;
    private static final int CHUNK = 23500;

    public DesignMenu(Player p) {
        original = p.getMainHandItem();
        slot = p.getInventory().selected;
        archive = PaperArchive.id(original);
        if (p.level().isClientSide) VIEW.clear();
    }

    public static void commands(RegisterCommandsEvent event) {
        cn.kycraft.kuayue.interlocking.signal.FilamentCommand.register(event);
        event.getDispatcher()
                .register(
                        Commands.literal("kuayue")
                                .then(
                                        Commands.literal("interlocking")
                                                .executes(
                                                        c -> {
                                                            PlayerUIMenuType.openUI(
                                                                    c.getSource()
                                                                            .getPlayerOrException(),
                                                                    ID);
                                                            return 1;
                                                        })));
    }

    public static void register(RegisterPayloadHandlersEvent e) {
        RelayMenu.register(e);
        RelayRackSync.register(e);
        e.registrar("1")
                .playToServer(
                        Request.TYPE,
                        StreamCodec.of(
                                (b, r) -> {
                                    b.writeVarInt(r.menu);
                                    b.writeEnum(r.op);
                                    b.writeUtf(r.name, 64);
                                    b.writeBoolean(r.first);
                                    b.writeBoolean(r.last);
                                    b.writeByteArray(r.chunk);
                                },
                                b ->
                                        new Request(
                                                b.readVarInt(),
                                                b.readEnum(Operation.class),
                                                b.readUtf(64),
                                                b.readBoolean(),
                                                b.readBoolean(),
                                                b.readByteArray(CHUNK))),
                        (r, c) ->
                                c.enqueueWork(
                                        () -> {
                                            if (c.player() instanceof ServerPlayer p
                                                    && p.containerMenu
                                                            instanceof ModularUIContainerMenu menu
                                                    && menu.containerId == r.menu
                                                    && menu.uiHolder instanceof DesignMenu h
                                                    && h.isStillValid(p)) h.handle(p, r);
                                        }));
    }

    static void request(Player p, Operation op, String name, InterlockingProject.Edits data) {
        if (name.length() > 55) throw new IllegalArgumentException("工程名太长");
        byte[] bytes = data == null ? new byte[0] : DesignFiles.edits(data);
        send(p, op, name, bytes);
    }

    static void send(Player p, Operation op, String name, byte[] bytes) {
        if (bytes.length > 8 << 20) throw new IllegalArgumentException("设计文件过大");
        for (int i = 0; i <= bytes.length; i += CHUNK) {
            int end = Math.min(bytes.length, i + CHUNK);
            PacketDistributor.sendToServer(
                    new Request(
                            p.containerMenu.containerId,
                            op,
                            name,
                            i == 0,
                            end == bytes.length,
                            Arrays.copyOfRange(bytes, i, end)));
            if (end == bytes.length) break;
        }
    }

    @Override
    public boolean isStillValid(Player p) {
        return p.isAlive();
    }

    @Override
    public ModularUI createUI(Player p) {
        return p.level().isClientSide
                ? DesignLayout.build(p)
                : ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p);
    }

    private List<SurveyDocument> source(ServerPlayer p) {
        // @TODO: Replacing with computer block
        if (p.getInventory().selected != slot
                || p.getMainHandItem() != original
                || !original.is(SignalModule.RAILWAY_ATLAS.getEntry())
                || archive == null
                || !archive.equals(PaperArchive.id(original)))
            throw new IllegalArgumentException("请手持铁路路网图打开设计软件");
        var items =
                PaperArchive.contents(p.serverLevel(), archive)
                        .orElseThrow(() -> new IllegalArgumentException("图册无法读取"));
        var docs = new ArrayList<SurveyDocument>();
        for (var item : items) {
            var id = PaperArchive.id(item);
            if (id == null || !SurveyPaper.isSheet(item))
                throw new IllegalArgumentException("图册含空白图幅");
            docs.add(
                    PaperArchive.read(p.serverLevel(), id)
                            .orElseThrow(() -> new IllegalArgumentException("图幅档案缺失")));
        }
        return docs;
    }

    private void handle(ServerPlayer p, Request r) {
        // @TODO: Replacing with computer block
        var volume = LkjCardService.playerVolume(p.server, p.getUUID());
        var disk = new DesignFiles(volume);
        // @TODO: Replacing with computer block
        var library = new TemplateLibrary(volume);
        var tag = new CompoundTag();
        try {
            InterlockingProject send = null;
            String message;
            if (r.op != uploadOp) upload = null;
            switch (r.op) {
                case LIST -> message = "导入手中铁路路网图，或打开已保存工程";
                case IMPORT, UPDATE -> {
                    boolean update = r.op == Operation.UPDATE;
                    var replacement =
                            new InterlockingProject(source(p), new InterlockingProject.Edits());
                    if (update) {
                        pending = replacement;
                        tag.putBoolean("Update", true);
                    } else {
                        tag.putBoolean("Imported", true);
                        current = replacement;
                        pending = null;
                        name = "";
                    }
                    send = replacement;
                    message = update ? "请核对底图差异" : "已导入 " + replacement.sheets.size() + " 幅图";
                }
                case APPLY -> {
                    if (pending == null) throw new IllegalArgumentException("请重新预览底图");
                    current = pending;
                    pending = null;
                    tag.putBoolean("Applied", true);
                    message = "已应用底图，保存后生效";
                }
                case CANCEL -> {
                    pending = null;
                    tag.putBoolean("Cancelled", true);
                    message = "已取消更新";
                }
                case OPEN -> {
                    send = disk.open(r.name);
                    name = r.name;
                    current = send;
                    pending = null;
                    message = "已打开 " + name;
                }
                case LIBRARY -> message = "组合库已刷新";
                case DELETE_TEMPLATE -> {
                    library.delete(r.name);
                    message = "已从个人库移除";
                }
                case SAVE, PRINT, STORE_TEMPLATE, EXPORT_TEMPLATE -> {
                    if ((r.op == Operation.SAVE || r.op == Operation.PRINT)
                            && (current == null || pending != null))
                        throw new IllegalArgumentException("请先导入或完成底图更新");
                    if (r.first) {
                        upload = new ByteArrayOutputStream();
                        uploadName = r.name;
                        uploadOp = r.op;
                    }
                    if (upload == null
                            || !r.name.equals(uploadName)
                            || upload.size() + r.chunk.length > 8 << 20)
                        throw new IllegalArgumentException("保存未完成，请重试");
                    upload.writeBytes(r.chunk);
                    if (!r.last) return;
                    if (r.op != Operation.SAVE && r.op != Operation.PRINT) {
                        var pack =
                                TemplateLibrary.decode(
                                        upload.toByteArray(), CombinationTemplate.Pack.class);
                        boolean exchange = r.op == Operation.EXPORT_TEMPLATE;
                        library.save(pack, exchange);
                        upload = null;
                        tag.putBoolean("Stored", !exchange);
                        message =
                                exchange
                                        ? "已导出到组合交换/" + pack.root() + ".nbt"
                                        : "已保存模板 " + pack.main().name;
                        break;
                    }
                    var edits = DesignFiles.decodeEdits(upload.toByteArray());
                    if (edits.draft != null) throw new IllegalArgumentException("模板不能覆盖站场工程");
                    upload = null;
                    var toSave = new InterlockingProject(current.sheets, edits);
                    if (r.op == Operation.PRINT) {
                        message = RelayEquipment.print(p, name, toSave);
                        break;
                    }
                    disk.save(r.name, toSave);
                    current = toSave;
                    name = r.name;
                    message = "已保存 " + name;
                    tag.putBoolean("Saved", true);
                }
                default -> throw new IllegalArgumentException();
            }
            if (switch (r.op) {
                case LIST, LIBRARY, STORE_TEMPLATE, EXPORT_TEMPLATE, DELETE_TEMPLATE -> true;
                default -> false;
            })
                tag.putByteArray(
                        "Library",
                        TemplateLibrary.encode(
                                new TemplateLibrary.Catalog(
                                        TemplateLibrary.builtin(p.server.getResourceManager()),
                                        library.list(false),
                                        library.list(true))));
            var names = new ListTag();
            disk.list().forEach(n -> names.add(StringTag.valueOf(n)));
            tag.put("Files", names);
            tag.putString("Name", name);
            tag.putString("Message", message);
            if (send != null) tag.put("Project", DesignFiles.encode(send));
        } catch (IOException | RuntimeException ex) {
            upload = null;
            tag = new CompoundTag();
            tag.putBoolean("Error", true);
            tag.putString(
                    "Message",
                    ex instanceof IllegalArgumentException && ex.getMessage() != null
                            ? ex.getMessage()
                            : "工程读写失败，请检查工作盘");
        }
        VIEW.send(p, r.menu, VIEW_ID, tag);
    }
}
