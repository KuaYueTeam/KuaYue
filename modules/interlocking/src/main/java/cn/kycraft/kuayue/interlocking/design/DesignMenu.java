package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation;
import cn.kycraft.kuayue.interlocking.design.DesignApplication.Snapshot;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.Workstation;

import com.lowdragmc.lowdraglib2.gui.factory.PlayerUIMenuType;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;

import cn.kycraft.lattice.core.saved.ExternalNbtView;

import net.minecraft.commands.Commands;
import net.minecraft.nbt.*;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.io.*;
import java.util.*;

public final class DesignMenu implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:interlocking");
    static final UUID VIEW_ID = new UUID(0, 1);
    static final ExternalNbtView<Snapshot> VIEW =
            new ExternalNbtView<>(ID, (tag, r) -> DesignWorkspaceCodec.read(tag));

    private record Request(
            int menu, Operation op, String name, boolean first, boolean last, byte[] chunk)
            implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ID);

        public Type<Request> type() {
            return TYPE;
        }
    }

    private final Workstation computer;
    private DesignApplication workspace;
    private ByteArrayOutputStream upload;
    private String uploadName;
    private Operation uploadOp;
    private long lastPrintTick = Long.MIN_VALUE;
    private static final int CHUNK = 23500;

    public DesignMenu(Player p) {
        this(p, null);
    }

    private DesignMenu(Player p, Workstation computer) {
        this.computer = computer;
        if (p.level().isClientSide) VIEW.clear();
    }

    public static void open(ServerPlayer player, Workstation computer) {
        var holder = new DesignMenu(player, computer);
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (id, inventory, p) -> new ModularUIContainerMenu(
                        com.lowdragmc.lowdraglib2.gui.factory.LDMenuTypes.PLAYER_UI.get(), id, inventory, holder),
                net.minecraft.network.chat.Component.literal("6502 联锁设计台")),
                buf -> buf.writeResourceLocation(ID));
    }

    public static void commands(RegisterCommandsEvent event) {
        cn.kycraft.kuayue.interlocking.signal.FilamentCommand.register(event);
        event.getDispatcher()
                .register(
                        Commands.literal("kuayue")
                                .then(
                                        Commands.literal("interlocking")
                                                .requires(s -> s.hasPermission(2))
                                                .executes(
                                                        c -> {
                                                            Workstation.Programs.nearby(c.getSource().getPlayerOrException(),
                                                                    Workstation.Software.DESIGN);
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
        return p.isAlive() && (!(p instanceof ServerPlayer server) || computer != null && computer.valid(server));
    }

    @Override
    public ModularUI createUI(Player p) {
        return cn.kycraft.kuayue.spi.ui.ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
    }

    private DesignApplication workspace(ServerPlayer p) {
        if (workspace == null)
            workspace =
                    new DesignApplication(
                            new DesignApplication.Host() {
                                public cn.kycraft.kuayue.storage.WorkVolume volume() {
                                    return computer.volume();
                                }

                                public List<SurveyDocument> survey() throws IOException {
                                    return SurveyScan.read(computer.scan());
                                }

                                public Map<String, CombinationTemplate.Pack> builtin()
                                        throws IOException {
                                    return TemplateLibrary.builtin(p.server.getResourceManager());
                                }

                                public String terminalStatus(UUID id) {
                                    var lines =
                                            cn.kycraft.kuayue.interlocking.signal.line.TerminalLines
                                                    .get(p.serverLevel());
                                    var row = lines.row(id);
                                    return row == null
                                            ? "端子已失效，请复测"
                                            : row.title() + " · " + lines.diagnose(row);
                                }

                                @Override
                                public String print(String name, InterlockingProject project) {
                                    long now = p.level().getGameTime();
                                    if (lastPrintTick != Long.MIN_VALUE && now - lastPrintTick < 40)
                                        throw new IllegalArgumentException("出图过于频繁，请稍后再试");
                                    String result =
                                            RelayEquipment.print(p, name, project, computer);
                                    lastPrintTick = now;
                                    return result;
                                }
                            });
        return workspace;
    }

    private void handle(ServerPlayer p, Request r) {
        try {
            if (r.op != uploadOp) upload = null;
            byte[] data = new byte[0];
            if (switch (r.op) {
                case SAVE, PRINT, EXPORT_CBI_PLAN, EXPORT_CBI_SCREEN, STORE_TEMPLATE, EXPORT_TEMPLATE -> true;
                default -> false;
            }) {
                if (r.first) {
                    upload = new ByteArrayOutputStream();
                    uploadName = r.name;
                    uploadOp = r.op;
                }
                if (upload == null
                        || !r.name.equals(uploadName)
                        || upload.size() + r.chunk.length > 8 << 20)
                    throw new IllegalArgumentException("上传未完成，请重试");
                upload.writeBytes(r.chunk);
                if (!r.last) return;
                data = upload.toByteArray();
                upload = null;
            }
            VIEW.send(
                    p,
                    r.menu,
                    VIEW_ID,
                    DesignWorkspaceCodec.write(workspace(p).execute(r.op, r.name, data)));
        } catch (RuntimeException failure) {
            upload = null;
            var tag = new CompoundTag();
            tag.putBoolean("Error", true);
            tag.putString("Message", Objects.toString(failure.getMessage(), "工程操作失败"));
            VIEW.send(p, r.menu, VIEW_ID, tag);
        }
    }
}
