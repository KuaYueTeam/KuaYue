package cn.kycraft.kuayue.content.scheduling.diagram;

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

public final class DiagramMenu implements PlayerUIMenuType.PlayerUIHolder {
    private static final ResourceLocation ID = ResourceLocation.parse("kuayue:timetable");
    private static final int PART = 24000;
    private final Workstation pc;
    private final DiagramFile file;
    private ByteArrayOutputStream writing;
    public DiagramFile.Workspace workspace;
    public String error = "";
    public boolean pending;

    private DiagramMenu(Workstation pc) {
        this.pc = pc;
        file = pc == null ? null : new DiagramFile(pc);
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
            Workstation.Programs.register(Workstation.Software.TIMETABLE, DiagramMenu::open);
        }
    }

    private static void open(ServerPlayer p, Workstation pc) {
        var holder = new DiagramMenu(pc);
        try {
            byte[] data = holder.file.load();
            p.openMenu(
                            new SimpleMenuProvider(
                                    (id, inv, player) ->
                                            new ModularUIContainerMenu(
                                                    LDMenuTypes.PLAYER_UI.get(), id, inv, holder),
                                    Component.literal("列车运行图编制")),
                            buf -> buf.writeResourceLocation(ID))
                    .ifPresent(id -> PacketDistributor.sendToPlayer(p, new View(id, data, "")));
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
        return ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
    }

    private record Write(int id, boolean first, boolean last, byte[] data)
            implements CustomPacketPayload {
        static final Type<Write> TYPE = new Type<>(ID.withSuffix("_write"));

        public Type<Write> type() {
            return TYPE;
        }
    }

    private record View(int id, byte[] bytes, String error) implements CustomPacketPayload {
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
                            b.writeBoolean(r.first);
                            b.writeBoolean(r.last);
                            b.writeByteArray(r.data);
                        },
                        b ->
                                new Write(
                                        b.readVarInt(),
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
                            b.writeByteArray(r.bytes);
                            b.writeUtf(r.error);
                        },
                        b ->
                                new View(
                                        b.readVarInt(),
                                        b.readByteArray(DiagramFile.MAX),
                                        b.readUtf())),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    var h = current(c.player(), r.id);
                                    if (h == null) return;
                                    if (r.bytes.length != 0)
                                        h.workspace = DiagramFile.decode(r.bytes);
                                    h.pending = false;
                                    h.error = r.error;
                                }));
    }

    public void save(Player p, List<Route> routes, Job job) {
        var options = workspace.catalog();
        var indices = routes.stream().map(options::indexOf).toList();
        send(p, new DiagramFile.Submission(indices, job));
    }

    public void saveStocks(Player p, StockLibrary stocks) {
        send(p, new DiagramFile.Submission(stocks));
    }

    private void send(Player p, DiagramFile.Submission submission) {
        if (current(p, p.containerMenu.containerId) != this) return;
        byte[] data = DiagramFile.encode(submission);
        error = "";
        pending = true;
        for (int start = 0; start < data.length; start += PART) {
            int end = Math.min(data.length, start + PART);
            PacketDistributor.sendToServer(
                    new Write(
                            p.containerMenu.containerId,
                            start == 0,
                            end == data.length,
                            Arrays.copyOfRange(data, start, end)));
        }
    }

    private void write(ServerPlayer p, Write cmd) {
        String message = "";
        byte[] reply = new byte[0];
        try {
            if (cmd.first) writing = new ByteArrayOutputStream();
            if (writing == null || writing.size() + cmd.data.length > DiagramFile.MAX)
                throw new IOException("写入中断");
            writing.writeBytes(cmd.data);
            if (!cmd.last) return;
            reply = file.save(writing.toByteArray());
        } catch (IOException | RuntimeException e) {
            message = "未保存 · " + (e.getMessage() == null ? "运行图输入无效" : e.getMessage());
            p.sendSystemMessage(Component.literal(message));
        }
        writing = null;
        PacketDistributor.sendToPlayer(p, new View(cmd.id, reply, message));
    }
}
