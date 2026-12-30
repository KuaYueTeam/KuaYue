package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.spi.ui.SharedPanel;
import cn.kycraft.kuayue.storage.SoftwareReg;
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

public final class DesignMenu implements PlayerUIMenuType.PlayerUIHolder, SharedPanel.Holder {
    private final SharedPanel panel;
    @Override public SharedPanel panel() { return panel; }

    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:interlocking");
    static final UUID VIEW_ID = new UUID(0, 1);
    static final UUID MIRROR = new UUID(0, 2);
    static final UUID FOCUS = new UUID(0, 3);
    record Frame(long revision, boolean dirty, Snapshot result, InterlockingProject preview, String focus,
            byte[] choices, long document, String scanTitle) {
        static Frame read(CompoundTag tag) {
            return new Frame(tag.getLong("Revision"), tag.getBoolean("Dirty"),
                    DesignWorkspaceCodec.read(tag), tag.contains("Preview")
                    ? DesignWorkspaceCodec.read(tag.getCompound("Preview")).project() : null, tag.getString("Focus"), tag.getByteArray("Choices"),
                    tag.getLong("Document"), tag.getString("ScanTitle"));
        }
    }
    static final ExternalNbtView<Frame> VIEW = new ExternalNbtView<>(ID, (tag, r) -> Frame.read(tag));

    private static final class ScreenState {
        final DesignApplication.State work = new DesignApplication.State();
        String focus = "";
    }
    private final ScreenState screen;
    private long revision;
    private long uploadRevision;

    private record Request(
            int menu, long revision, Operation op, String name, boolean first, boolean last, byte[] chunk)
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
    private static final int CHUNK = 23500;

    /** UI factory path without a physical computer. It cannot serve a server-side work disk. */
    public DesignMenu(Player p) {
        this(p, null);
    }

    private DesignMenu(Player p, Workstation computer) {
        panel = new SharedPanel(computer);
        this.computer = computer;
        this.screen = computer == null ? null : computer.shared(ScreenState.class, ScreenState::new);
        if (p.level().isClientSide) VIEW.clear();
    }

    /** Open from an installed application on a verified server computer. Operators share its screen. */
    public static void open(ServerPlayer player, Workstation computer) {
        var holder = new DesignMenu(player, computer);
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (id, inventory, p) -> new ModularUIContainerMenu(
                        com.lowdragmc.lowdraglib2.gui.factory.LDMenuTypes.PLAYER_UI.get(), id, inventory, holder),
                net.minecraft.network.chat.Component.literal("6502 联锁设计台")),
                buf -> buf.writeResourceLocation(ID));
    }

    /** Register shortcuts which look for a nearby computer with the application installed. */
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
                                                                    SoftwareReg.builtin("design"));
                                                            return 1;
                                                        })));
    }

    /** Register the design menu request and response payloads on the mod bus. */
    public static void register(RegisterPayloadHandlersEvent e) {
        RelayMenu.register(e);
        CbiPlanMenu.register(e);
        RelayRackSync.register(e);
        e.registrar("1")
                .playToServer(
                        Request.TYPE,
                        StreamCodec.of(
                                (b, r) -> {
                                    b.writeVarInt(r.menu);
                                    b.writeVarLong(r.revision);
                                    b.writeEnum(r.op);
                                    b.writeUtf(r.name, 1024);
                                    b.writeBoolean(r.first);
                                    b.writeBoolean(r.last);
                                    b.writeByteArray(r.chunk);
                                },
                                b ->
                                        new Request(
                                                b.readVarInt(),
                                                b.readVarLong(),
                                                b.readEnum(Operation.class),
                                                b.readUtf(1024),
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
        if (name.length() > 1024) throw new IllegalArgumentException("工程名太长");
        byte[] bytes = data == null ? new byte[0] : DesignFiles.edits(data);
        send(p, op, name, bytes);
    }

    static DesignMenu holder(Player p) {
        return p.containerMenu instanceof ModularUIContainerMenu menu && menu.uiHolder instanceof DesignMenu design
                ? design : null;
    }

    void received(long value) { revision = value; }

    static void send(Player p, Operation op, String name, byte[] bytes) {
        if (bytes.length > 8 << 20) throw new IllegalArgumentException("设计文件过大");
        var holder = holder(p);
        if (holder == null) throw new IllegalArgumentException("设计台未连接");
        for (int i = 0; i <= bytes.length; i += CHUNK) {
            int end = Math.min(bytes.length, i + CHUNK);
            PacketDistributor.sendToServer(
                    new Request(
                            p.containerMenu.containerId,
                            holder.revision,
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

                                public cn.kycraft.kuayue.storage.WorkVolume usb() { return computer.usb(); }

                                public List<String> scans() throws IOException { return computer.scans(); }
                                public void selectScan(String path) throws IOException { computer.selectScan(path); }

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
                                    if (screen.work.lastPrintTick != Long.MIN_VALUE && now - screen.work.lastPrintTick < 40)
                                        throw new IllegalArgumentException("出图过于频繁，请稍后再试");
                                    String result =
                                            RelayEquipment.print(p, name, project, computer);
                                    screen.work.lastPrintTick = now;
                                    return result;
                                }
                            }, screen.work);
        return workspace;
    }

    private void broadcast(ServerPlayer actor, UUID channel, java.util.function.Supplier<CompoundTag> encode) {
        CompoundTag tag = null;
        for (var other : actor.serverLevel().players()) {
            if (other == actor) continue;
            var menu = holder(other);
            if (menu == null || menu.screen != screen || !menu.isStillValid(other)) continue;
            if (tag == null) tag = encode.get();
            VIEW.send(other, other.containerMenu.containerId, channel, tag);
        }
    }

    private CompoundTag frame(Snapshot result, boolean includePreview) {
        var tag = DesignWorkspaceCodec.write(result);
        tag.putLong("Revision", screen.work.revision);
        tag.putBoolean("Dirty", screen.work.session.modified());
        tag.putString("Focus", screen.focus);
        tag.putLong("Document", screen.work.document);
        tag.putString("ScanTitle", screen.work.scanTitle);
        if (includePreview && workspace.preview() != null) {
            tag.putByteArray("Choices", workspace.choices());
            tag.put("Preview", DesignWorkspaceCodec.write(new Snapshot("", "", List.of(), workspace.preview(),
                    false, false, true, false, false, false, null, false)));
        }
        return tag;
    }

    private void handle(ServerPlayer p, Request r) {
        try {
            if (r.op == Operation.FOCUS) {
                if (r.revision == screen.work.revision && !r.name.equals(screen.focus)) {
                    screen.focus = r.name;
                    var tag = new CompoundTag();
                    tag.putLong("Revision", r.revision);
                    tag.putString("Focus", r.name);
                    broadcast(p, FOCUS, () -> tag);
                }
                return;
            }
            if (r.op != uploadOp) upload = null;
            if (switch (r.op) {
                case IMPORT, UPDATE, OPEN, SAVE, IMPORT_TEMPLATE, EXPORT_TEMPLATE,
                        EXPORT_CBI_SCREEN, EXPORT_CBI_PLAN -> true;
                default -> false;
            } && !cn.kycraft.kuayue.storage.VolumeFile.selected(r.name))
                throw new IllegalArgumentException("请先选择磁盘和文件");
            byte[] data = new byte[0];
            if (switch (r.op) {
                case CHOOSE, EDIT, UPDATE, APPLY, UNDO_SURVEY, REDO_SURVEY, SAVE, PRINT, PRINT_BLOCK_CABINET, EXPORT_CBI_PLAN, EXPORT_CBI_SCREEN, STORE_TEMPLATE, EXPORT_TEMPLATE -> true;
                default -> false;
            }) {
                if (r.first) {
                    upload = new ByteArrayOutputStream();
                    uploadName = r.name;
                    uploadOp = r.op;
                    uploadRevision = r.revision;
                }
                if (upload == null
                        || uploadRevision != r.revision || !r.name.equals(uploadName)
                        || upload.size() + r.chunk.length > 8 << 20)
                    throw new IllegalArgumentException("上传未完成，请重试");
                upload.writeBytes(r.chunk);
                if (!r.last) return;
                data = upload.toByteArray();
                upload = null;
            }
            var app = workspace(p);
            long before = screen.work.revision;
            // Apply only the choices last acknowledged by this computer.
            if (r.op == Operation.APPLY && data.length != 0) throw new IllegalArgumentException("请先同步底图选项");
            var result = app.submit(r.revision, r.op, r.name, data);
            boolean changed = before != screen.work.revision;
            if (changed && (r.op == Operation.IMPORT || r.op == Operation.OPEN)) screen.focus = "";
            VIEW.send(p, r.menu, VIEW_ID, frame(result, r.op == Operation.LIST || result.error()));
            if (changed) {
                var view = app.currentView(result.message(), false, result.catalog());
                broadcast(p, MIRROR, () -> frame(view, true));
            }
        } catch (RuntimeException failure) {
            upload = null;
            var tag = new CompoundTag();
            tag.putLong("Revision", screen.work.revision);
            tag.putBoolean("Error", true);
            tag.putString("Message", Objects.toString(failure.getMessage(), "工程操作失败"));
            VIEW.send(p, r.menu, VIEW_ID, tag);
        }
    }
}
