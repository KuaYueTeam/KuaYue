package cn.kycraft.kuayue.content.scheduling.diagram;

import cn.kycraft.kuayue.spi.ui.SharedPanel;
import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.core.ui.SharedFrames;
import net.minecraft.nbt.CompoundTag;
import cn.kycraft.kuayue.storage.SoftwareReg;
import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import cn.kycraft.kuayue.spi.ui.ClientUiHooks;
import cn.kycraft.kuayue.storage.Workstation;

import com.lowdragmc.lowdraglib2.gui.factory.*;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;

import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;
import jakarta.inject.*;

import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.io.*;
import java.util.*;

public final class DiagramMenu implements PlayerUIMenuType.PlayerUIHolder, SharedPanel.Holder {
    private final SharedPanel panel;
    @Override public SharedPanel panel() { return panel; }

    private static final ResourceLocation ID = ResourceLocation.parse("kuayue:timetable");
    private static final int PART = SharedFrames.PART;
    private final SharedFrames.Receiver frames = new SharedFrames.Receiver(2 << 20, 4L << 20);
    private final Workstation pc;
    private final DiagramFile file;
    private final Upload upload = new Upload();
    public DiagramFile.Workspace workspace;
    public String error = "";
    public boolean pending, modified;
    private long revision;

    private DiagramMenu(Workstation pc) {
        panel = new SharedPanel(pc);
        this.pc = pc;
        file = pc == null ? null : pc.shared(DiagramFile.class, () -> new DiagramFile(pc));
    }

    @Context
    public static final class Installation {
        @Inject
        @Named("modEventBus")
        IEventBus bus;

        @PostConstruct
        public void install() {
            bus.addListener(RegisterPayloadHandlersEvent.class, DiagramMenu::register);
            PlayerUIMenuType.register(ID, p -> new DiagramMenu(null));
            SoftwareReg.of("timetable", "列车运行图编制", 6, DiagramMenu::open).setParent(KuaYue.REGISTRY);
        }
    }

    private static void open(ServerPlayer p, Workstation pc) {
        var holder = new DiagramMenu(pc);
        try {
            byte[] data = holder.file.join();
            p.openMenu(
                            new SimpleMenuProvider(
                                    (id, inv, player) ->
                                            new ModularUIContainerMenu(
                                                    LDMenuTypes.PLAYER_UI.get(), id, inv, holder),
                                    Component.literal("列车运行图编制")),
                            buf -> buf.writeResourceLocation(ID))
                    .ifPresent(id -> holder.sendView(p, id, data, ""));
        } catch (IOException e) {
            throw new IllegalArgumentException("读取运行图失败 " + e.getMessage());
        }
    }

    @Override
    public boolean isStillValid(Player p) {
        return p.isAlive() && (!(p instanceof ServerPlayer sp) || pc != null && pc.valid(sp));
    }

    @Override
    public ModularUI createUI(Player p) {
        var ui = ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
        if (pc == null) ui.ui.rootElement.addEventListener(
                com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents.TICK, e -> {
                    if (frames.expire()) interrupted();
                });
        return ui;
    }

    record Write(int id, long revision, boolean edit, boolean first, boolean last, byte[] data)
            implements CustomPacketPayload {
        static final Type<Write> TYPE = new Type<>(ID.withSuffix("_write"));

        public Type<Write> type() {
            return TYPE;
        }
    }

    private record View(int id, CompoundTag part) implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(ID.withSuffix("_view"));

        public Type<View> type() {
            return TYPE;
        }
    }

    private static DiagramMenu current(Player p, int id) {
        return p.containerMenu instanceof ModularUIContainerMenu m
                        && m.containerId == id
                        && m.uiHolder instanceof DiagramMenu h
                        && h.isStillValid(p)
                ? h
                : null;
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(
                Write.TYPE,
                StreamCodec.of(
                        (b, r) -> {
                            b.writeVarInt(r.id);
                            b.writeVarLong(r.revision);
                            b.writeBoolean(r.edit);
                            b.writeBoolean(r.first);
                            b.writeBoolean(r.last);
                            b.writeByteArray(r.data);
                        },
                        b ->
                                new Write(
                                        b.readVarInt(),
                                        b.readVarLong(),
                                        b.readBoolean(),
                                        b.readBoolean(),
                                        b.readBoolean(),
                                        b.readByteArray(PART))),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    if (c.player() instanceof ServerPlayer p) {
                                        var menu = current(p, r.id);
                                        if (menu != null) menu.write(p, r);
                                    }
                                }));
        registrar.playToClient(
                View.TYPE,
                StreamCodec.of(
                        (b, r) -> {
                            b.writeVarInt(r.id);
                            b.writeNbt(r.part);
                        },
                        b -> new View(b.readVarInt(), b.readNbt())),
                (r, c) -> c.enqueueWork(() -> {
                    var menu = current(c.player(), r.id);
                    if (menu != null) menu.receive(r.part);
                }));
    }

    private void receive(CompoundTag part) {
        try {
            var tag = frames.accept(part);
            if (tag == null || tag.getLong("Revision") < revision) return;
            var bytes = tag.getByteArray("Diagram");
            var next = bytes.length == 0 ? workspace : DiagramFile.decode(bytes);
            revision = tag.getLong("Revision");
            modified = tag.getBoolean("Modified");
            workspace = next;
            pending = false;
            error = tag.getString("Error");
        } catch (IOException | IllegalArgumentException invalid) {
            interrupted();
        }
    }

    private void interrupted() {
        pending = false;
        error = "运行图传输中断，请重新打开";
    }

    /** Rebuild the shared working diagram without publishing a disk file. */
    public void edit(Player p, List<Route> routes, Job job) {
        submit(p, routes, job, true);
    }

    /** Discard the displayed revision only, preserving intervening changes by other users. */
    public void discard(Player p) {
        if (current(p, p.containerMenu.containerId) == this)
            PacketDistributor.sendToServer(new Write(p.containerMenu.containerId, revision, true, true, true, new byte[0]));
    }

    public void save(Player p, List<Route> routes, Job job) {
        submit(p, routes, job, false);
    }

    private void submit(Player p, List<Route> routes, Job job, boolean edit) {
        send(p, DiagramFile.Submission.from(workspace.catalog(), routes, job), edit);
    }

    public void saveStocks(Player p, StockLibrary stocks) {
        send(p, new DiagramFile.Submission(stocks), false);
    }

    private void send(Player p, DiagramFile.Submission submission, boolean edit) {
        if (current(p, p.containerMenu.containerId) != this) return;
        byte[] data = DiagramFile.encode(submission);
        error = "";
        pending = true;
        for (int start = 0; start < data.length; start += PART) {
            int end = Math.min(data.length, start + PART);
            PacketDistributor.sendToServer(
                    new Write(
                            p.containerMenu.containerId,
                            revision, edit, start == 0,
                            end == data.length,
                            Arrays.copyOfRange(data, start, end)));
        }
    }

    private void sendView(ServerPlayer player, int id, byte[] reply, String message) {
        var tag = new CompoundTag();
        tag.putLong("Revision", file.revision());
        tag.putBoolean("Modified", file.modified());
        tag.putByteArray("Diagram", reply);
        tag.putString("Error", message);
        SharedFrames.encode(tag).send(part -> PacketDistributor.sendToPlayer(player, new View(id, part)));
    }

    /** Per-menu upload. A closed or replaced menu cannot complete another menu's partial file. */
    static final class Upload {
        private ByteArrayOutputStream writing;
        private long revision;
        private boolean editing;

        byte[] accept(DiagramFile file, Write cmd, boolean spectator) throws IOException {
            try {
                if (spectator) {
                    writing = null;
                    if (!cmd.last) return null;
                    throw new IllegalArgumentException("旁观者只读");
                }
                if (cmd.first) {
                    writing = new ByteArrayOutputStream();
                    revision = cmd.revision;
                    editing = cmd.edit;
                }
                if (writing == null || revision != cmd.revision || editing != cmd.edit
                        || cmd.data.length > DiagramFile.MAX - writing.size()) throw new IOException("写入中断");
                writing.writeBytes(cmd.data);
                if (!cmd.last) return null;
                return file.submit(revision, writing.toByteArray(), editing);
            } catch (IOException | RuntimeException failure) {
                writing = null;
                throw failure;
            } finally {
                if (cmd.last) writing = null;
            }
        }
    }

    private void write(ServerPlayer p, Write cmd) {
        String message = "";
        byte[] reply;
        try {
            reply = upload.accept(file, cmd, p.isSpectator());
            if (reply == null) return;
            for (var other : p.serverLevel().players()) {
                if (other == p) continue;
                int id = other.containerMenu.containerId;
                var viewer = current(other, id);
                if (viewer != null && viewer.file == file)
                    sendView(other, id, reply, "");
            }
        } catch (IOException | RuntimeException e) {
            reply = file.view();
            message = "未保存 · " + (e.getMessage() == null ? "运行图输入无效" : e.getMessage());
            p.sendSystemMessage(Component.literal(message));
        }
        sendView(p, cmd.id, reply, message);
    }
}
