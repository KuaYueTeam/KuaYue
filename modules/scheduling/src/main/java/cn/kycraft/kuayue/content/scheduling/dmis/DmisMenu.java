package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.storage.Workstation.Software.*;

import static java.nio.charset.StandardCharsets.UTF_8;

import cn.kycraft.kuayue.interlocking.dispatch.StationFeed;
import cn.kycraft.kuayue.interlocking.dispatch.StationMonitor;
import cn.kycraft.kuayue.radio.GsmEquipment;
import cn.kycraft.kuayue.radio.RadioDispatch;
import cn.kycraft.kuayue.spi.ui.ClientUiHooks;
import cn.kycraft.kuayue.storage.ServerRacks;
import cn.kycraft.kuayue.storage.Workstation;
import cn.kycraft.kuayue.time.RailwayClock;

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
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.io.*;
import java.util.*;

public final class DmisMenu implements PlayerUIMenuType.PlayerUIHolder, StationMonitor.Holder {
    private static final ResourceLocation ID = ResourceLocation.parse("kuayue:dmis");
    private static final int PART = 24000;
    private final Workstation pc;
    private final DeskConnection remote;

    // Before software login the server exposes only the wired machine names.
    // The optional file operation stays server-side until the user confirms.
    private record Login(Workstation.Software app, String operation, String path) {}

    private final Login login;
    public DeskConnection.View network;
    private int menuId;
    private String lastState = "";
    private long lastTime;
    private final StationMonitor.Session monitor;

    @Override
    public StationMonitor.Session stationMonitor() {
        return monitor;
    }

    private final PlanFile file;
    private ByteArrayOutputStream writing;
    public DispatchPlan plan;
    public String error = "";
    public int pending;
    public String terminal = "查询中", radioMessage = "";
    public long clock;
    public Map<UUID, Receipt> receipts = Map.of();

    public record Receipt(
            String station,
            String radio,
            long received,
            String signer,
            long signed,
            String train,
            String advice) {}

    private record RadioView(
            int id, String terminal, long clock, String message, Map<UUID, Receipt> rows)
            implements CustomPacketPayload {
        static final Type<RadioView> TYPE = new Type<>(ID.withSuffix("_radio"));

        public Type<RadioView> type() {
            return TYPE;
        }
    }

    private static void refresh(PlayerTickEvent.Post tick) {
        if (tick.getEntity() instanceof ServerPlayer player && player.tickCount % 20 == 0) {
            var menu = current(player, player.containerMenu.containerId);
            if (menu != null) {
                if (menu.login != null) {
                    menu.sync(player, false, "");
                    return;
                }
                if (menu.remote != null) menu.sync(player, false, "");
                if (menu.remote == null || menu.remote.app == DMIS) menu.radio(player, "");
            }
        }
    }

    private void radio(ServerPlayer p, String message) {
        var port =
                remote == null ? GsmEquipment.access(p.serverLevel(), pc) : remote.radio(List.of());
        String status =
                port == null
                        ? "未接终端"
                        : "G"
                                + port.number()
                                + " "
                                + port.channelName()
                                + (port.available() ? "" : " 离线");
        var entries = new LinkedHashMap<UUID, Receipt>();
        var history =
                RadioDispatch.get(p.serverLevel())
                        .history(remote == null ? pc.diskId() : remote.rack.id());
        int skip = history.size() - 512;
        for (var item : history) {
            if (skip-- > 0) continue;
            entries.put(
                    item.revision(),
                    new Receipt(
                            item.origin(),
                            item.radio(),
                            item.received(),
                            item.signer(),
                            item.signed(),
                            item.train(),
                            item.advice()));
        }
        if (message.isEmpty() && terminal.equals(status) && receipts.equals(entries)) return;
        terminal = status;
        receipts = entries;
        PacketDistributor.sendToPlayer(
                p,
                new RadioView(
                        p.containerMenu.containerId,
                        status,
                        RailwayClock.millis(),
                        message,
                        entries));
    }

    private DmisMenu(Workstation pc, DeskConnection remote, Login login) {
        this.login = login;
        this.pc = pc;
        this.remote = remote;
        monitor =
                login != null
                        ? null
                        : remote == null
                                ? StationMonitor.open(pc)
                                : remote.monitor((p, msg) -> sync(p, false, msg));
        file = pc == null || remote != null || login != null ? null : new PlanFile(pc.volume());
    }

    @Context
    public static final class Installation {
        @Inject
        @Named("modEventBus")
        IEventBus bus;

        @PostConstruct
        public void install() {
            bus.addListener(RegisterPayloadHandlersEvent.class, DmisMenu::register);
            NeoForge.EVENT_BUS.addListener(PlayerTickEvent.Post.class, DmisMenu::refresh);
            PlayerUIMenuType.register(ID, p -> new DmisMenu(null, null, null));
            for (var app : List.of(DMIS, STPC, DMIS_MAINT))
                Workstation.Programs.register(app, (p, pc) -> open(p, pc, app));
            Workstation.Programs.publisher(DmisMenu::publish);
            NeoForge.EVENT_BUS.addListener(
                    net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class,
                    DeskConnection::tick);
            ServerRacks.onPurge(
                    (level, rackId) -> {
                        if (level != null) WiredStations.get(level).onRackPurged(rackId);
                    });
            StationFeed.registerAdvice(new WiredStations.Radio());
        }
    }

    private static String publish(ServerPlayer player, Workstation pc, String op, String path)
            throws IOException {
        if (!pc.valid(player) || player.isSpectator()) throw new IllegalArgumentException("电脑已断开");
        if (op.equals("package") || !WiredStations.needsChoice(pc))
            return DeskConnection.publish(player, pc, op, path, null);
        var app =
                switch (op) {
                    case "board", "usb_board" -> STPC;
                    case "import" -> DMIS_MAINT;
                    case "publish" -> TIMETABLE;
                    default -> throw new IllegalArgumentException("无法识别的文件操作");
                };
        new DmisMenu(pc, null, new Login(app, op, path)).show(player, app);
        return "";
    }

    private static void open(ServerPlayer p, Workstation pc, Workstation.Software app) {
        boolean standalone = app == DMIS && pc.racks().isEmpty() && pc.selectedRack() == null;
        var local = app == STPC ? WiredStations.get(p.serverLevel()).local(pc) : null;
        // Keep an offline station usable if another cabinet was attached during the outage,
        // but only while the recorded cabinet still exists in ServerRacks (not purged).
        boolean offline =
                WiredStations.isOfflineBinding(local, pc, ServerRacks.get(p.serverLevel()));
        if (WiredStations.needsChoice(pc) && !offline) {
            new DmisMenu(pc, null, new Login(app, "", "")).show(p, app);
            return;
        }
        var connection = standalone ? null : new DeskConnection(p, pc, app, null);
        new DmisMenu(pc, connection, null).show(p, app);
    }

    private void show(ServerPlayer p, Workstation.Software app) {
        try {
            byte[] data = file == null ? null : file.load();
            p.openMenu(
                            new SimpleMenuProvider(
                                    (id, inv, player) ->
                                            new ModularUIContainerMenu(
                                                    LDMenuTypes.PLAYER_UI.get(), id, inv, this),
                                    Component.literal(app.title)),
                            buf -> buf.writeResourceLocation(ID))
                    .ifPresent(
                            id -> {
                                menuId = id;
                                if (file != null)
                                    PacketDistributor.sendToPlayer(p, new View(id, data, ""));
                                else sync(p, true, "");
                                if (login == null && app == DMIS) radio(p, "");
                            });
        } catch (IOException e) {
            throw new IllegalArgumentException("读取阶段计划失败 " + e.getMessage());
        }
    }

    private void connect(ServerPlayer p, List<String> args) throws IOException {
        if (args.size() != 2) throw new IllegalArgumentException("参数数量有误");
        UUID requested;
        int shift;
        try {
            requested = UUID.fromString(args.getFirst());
            shift = Integer.parseInt(args.get(1));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("请核对调度中心和班别");
        }
        if (shift < 0 || shift > 1) throw new IllegalArgumentException("请核对班别");
        if (p.isSpectator()) throw new IllegalArgumentException("旁观者不能切换调度中心");
        if (login != null && !login.operation().isEmpty()) {
            var message = DeskConnection.publish(p, pc, login.operation(), login.path(), requested);
            p.closeContainer();
            p.displayClientMessage(Component.literal(message), false);
            return;
        }
        var app = login == null ? remote.app : login.app();
        var next = new DeskConnection(p, pc, app, requested);
        next.login(shift);
        // A fresh menu id fences off delayed writes and subscriptions from the previous desk.
        new DmisMenu(pc, next, null).show(p, app);
    }

    @Override
    public boolean isStillValid(Player p) {
        return p.isAlive()
                && (!(p instanceof ServerPlayer sp)
                        || pc != null && pc.valid(sp) && (remote == null || remote.valid()));
    }

    @Override
    public ModularUI createUI(Player p) {
        return ClientUiHooks.create(
                this, p, () -> ModularUI.of(UI.of(new UIElement(), List.of(), size -> size), p));
    }

    private record Request(int id, String op, List<String> args, long expected)
            implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ID.withSuffix("_request"));

        public Type<Request> type() {
            return TYPE;
        }
    }

    private record State(int id, byte[] data) implements CustomPacketPayload {
        static final Type<State> TYPE = new Type<>(ID.withSuffix("_state"));

        public Type<State> type() {
            return TYPE;
        }
    }

    public void command(String op, String... args) {
        if (network != null)
            PacketDistributor.sendToServer(
                    new Request(menuId, op, List.of(args), plan == null ? -1 : plan.revision));
    }

    private void sync(ServerPlayer p, boolean initial, String message) {
        boolean changed = remote != null && remote.hasPlan() && (initial || remote.dayChanged());
        byte[] planData = changed ? PlanFile.encode(remote.readDay()) : null;
        DeskConnection.View v;
        if (login != null) {
            v = new DeskConnection.View();
            v.selecting = true;
            v.mode = login.app().name();
            v.today = RailwayClock.date().toString();
            v.time = RailwayClock.millis();
            v.centres = DeskConnection.choices(pc);
            v.selected = pc.selectedRack();
        } else v = remote.view(initial);
        v.notice = message;
        long now = v.time;
        v.time = 0;
        String json = DispatchCentre.JSON.toJson(v);
        v.time = now;
        if (!json.equals(lastState) || !message.isEmpty()) {
            var bytes = DispatchCentre.JSON.toJson(v).getBytes(UTF_8);
            if (bytes.length > 1800000) {
                p.sendSystemMessage(Component.literal("车站记录超出单次传输上限"));
                return;
            }
            PacketDistributor.sendToPlayer(p, new State(menuId, bytes));
            lastState = json;
        } else if (lastTime != now) {
            PacketDistributor.sendToPlayer(
                    p,
                    new State(
                            menuId, java.nio.ByteBuffer.allocate(Long.BYTES).putLong(now).array()));
        }
        lastTime = now;
        if (changed) PacketDistributor.sendToPlayer(p, new View(menuId, planData, ""));
    }

    private record Write(int id, boolean first, boolean last, int issue, byte[] data)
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

    private static DmisMenu current(Player p, int id) {
        return p.containerMenu instanceof ModularUIContainerMenu m
                        && m.containerId == id
                        && m.uiHolder instanceof DmisMenu h
                        && h.isStillValid(p)
                ? h
                : null;
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(
                Request.TYPE,
                StreamCodec.of(
                        (b, r) -> {
                            b.writeVarInt(r.id);
                            b.writeUtf(r.op, 24);
                            b.writeLong(r.expected);
                            b.writeVarInt(r.args.size());
                            for (String s : r.args) b.writeUtf(s, 2048);
                        },
                        b -> {
                            int id = b.readVarInt();
                            String op = b.readUtf(24);
                            long expected = b.readLong();
                            int n = b.readVarInt();
                            if (n < 0 || n > 514) throw new IllegalArgumentException("参数过多");
                            var args = new ArrayList<String>();
                            for (int i = 0; i < n; i++) args.add(b.readUtf(2048));
                            return new Request(id, op, args, expected);
                        }),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    if (!(c.player() instanceof ServerPlayer p)) return;
                                    var h = current(p, r.id);
                                    if (h == null || h.remote == null && h.login == null) return;
                                    String result;
                                    try {
                                        if (r.op.equals("connect")) {
                                            h.connect(p, r.args);
                                            return;
                                        }
                                        if (h.login != null)
                                            throw new IllegalArgumentException("请先选择调度中心");
                                        if (r.op.equals("unbind")) {
                                            String message =
                                                    h.remote.command(r.op, r.args, r.expected);
                                            p.closeContainer();
                                            p.displayClientMessage(
                                                    Component.literal(message), false);
                                            return;
                                        }
                                        result = h.remote.command(r.op, r.args, r.expected);
                                    } catch (IOException | RuntimeException ex) {
                                        result = Objects.toString(ex.getMessage(), "请核对输入");
                                    }
                                    h.sync(p, false, result);
                                }));
        registrar.playToClient(
                State.TYPE,
                StreamCodec.of(
                        (b, r) -> {
                            b.writeVarInt(r.id);
                            b.writeByteArray(r.data);
                        },
                        b -> new State(b.readVarInt(), b.readByteArray(1800000))),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    var h = current(c.player(), r.id);
                                    if (h == null) return;
                                    if (r.data.length == Long.BYTES) {
                                        if (h.network != null)
                                            h.network.time =
                                                    java.nio.ByteBuffer.wrap(r.data).getLong();
                                        return;
                                    }
                                    var view =
                                            DispatchCentre.JSON.fromJson(
                                                    new String(r.data, UTF_8),
                                                    DeskConnection.View.class);
                                    if (view.basic == null && h.network != null)
                                        view.basic = h.network.basic;
                                    h.network = view;
                                    h.menuId = r.id;
                                    if (h.plan == null
                                            && (view.selecting
                                                    || view.mode.equals("STPC")
                                                    || view.mode.equals("DMIS_MAINT")))
                                        h.plan = new DispatchPlan();
                                    if (!view.notice.isBlank()) h.radioMessage = view.notice;
                                }));
        registrar.playToServer(
                Write.TYPE,
                StreamCodec.of(
                        (b, r) -> {
                            b.writeVarInt(r.id);
                            b.writeBoolean(r.first);
                            b.writeBoolean(r.last);
                            b.writeVarInt(r.issue);
                            b.writeByteArray(r.data);
                        },
                        b ->
                                new Write(
                                        b.readVarInt(),
                                        b.readBoolean(),
                                        b.readBoolean(),
                                        b.readVarInt(),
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
                RadioView.TYPE,
                StreamCodec.of(
                        (b, r) -> {
                            b.writeVarInt(r.id);
                            b.writeUtf(r.terminal);
                            b.writeLong(r.clock);
                            b.writeUtf(r.message);
                            b.writeVarInt(r.rows.size());
                            r.rows.forEach(
                                    (id, row) -> {
                                        b.writeUUID(id);
                                        b.writeUtf(row.station);
                                        b.writeUtf(row.radio);
                                        b.writeLong(row.received);
                                        b.writeUtf(row.signer);
                                        b.writeLong(row.signed);
                                        b.writeUtf(row.train, 10);
                                        b.writeUtf(row.advice, 192);
                                    });
                        },
                        b -> {
                            int id = b.readVarInt();
                            String terminal = b.readUtf();
                            long clock = b.readLong();
                            String message = b.readUtf();
                            int count = b.readVarInt();
                            if (count < 0 || count > 512)
                                throw new IllegalArgumentException("回执数量异常");
                            var rows = new HashMap<UUID, Receipt>();
                            for (int i = 0; i < count; i++)
                                rows.put(
                                        b.readUUID(),
                                        new Receipt(
                                                b.readUtf(),
                                                b.readUtf(),
                                                b.readLong(),
                                                b.readUtf(),
                                                b.readLong(),
                                                b.readUtf(10),
                                                b.readUtf(192)));
                            return new RadioView(id, terminal, clock, message, Map.copyOf(rows));
                        }),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    var h = current(c.player(), r.id);
                                    if (h == null) return;
                                    h.terminal = r.terminal;
                                    h.clock = r.clock;
                                    h.receipts = r.rows;
                                    if (!r.message.isBlank()) h.radioMessage = r.message;
                                }));
        registrar.playToClient(
                View.TYPE,
                StreamCodec.of(
                        (b, r) -> {
                            b.writeVarInt(r.id);
                            b.writeByteArray(r.bytes);
                            b.writeUtf(r.error);
                        },
                        b -> new View(b.readVarInt(), b.readByteArray(PlanFile.MAX), b.readUtf())),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    var h = current(c.player(), r.id);
                                    if (h == null) return;
                                    if (r.bytes.length != 0) h.plan = PlanFile.decode(r.bytes);
                                    else h.pending = Math.max(0, h.pending - 1);
                                    h.error = r.error;
                                }));
    }

    public void save(Player p) {
        save(p, 0);
    }

    /** A wireless issue request is part of the same ordered write as the command revision. */
    public void save(Player p, int issue) {
        if (current(p, p.containerMenu.containerId) != this) return;
        byte[] data = PlanFile.encode(plan);
        pending++;
        for (int start = 0; start < data.length; start += PART) {
            int end = Math.min(data.length, start + PART);
            PacketDistributor.sendToServer(
                    new Write(
                            p.containerMenu.containerId,
                            start == 0,
                            end == data.length,
                            end == data.length ? issue : 0,
                            Arrays.copyOfRange(data, start, end)));
        }
    }

    private void write(ServerPlayer p, Write cmd) {
        if (login != null) return;
        if (p.isSpectator()) {
            writing = null;
            if (!cmd.last) return;
            String message = "未保存 · 旁观者只读";
            p.sendSystemMessage(Component.literal(message));
            PacketDistributor.sendToPlayer(p, new View(cmd.id, new byte[0], message));
            return;
        }
        String message = "";
        try {
            if (cmd.first) writing = new ByteArrayOutputStream();
            if (writing == null || writing.size() + cmd.data.length > PlanFile.MAX)
                throw new IOException("写入中断");
            writing.writeBytes(cmd.data);
            if (!cmd.last) return;
            var bytes = writing.toByteArray();
            if (remote == null) file.save(bytes);
            else remote.save(bytes);
            if (cmd.issue != 0) {
                try {
                    if (p.isSpectator()) throw new IllegalArgumentException("旁观者不能发令");
                    var plan = PlanFile.decode(bytes);
                    if (cmd.issue < 0 && remote != null) {
                        var order =
                                plan.orders.stream()
                                        .filter(o -> o.number() == -cmd.issue)
                                        .findFirst()
                                        .orElseThrow(
                                                () -> new IllegalArgumentException("请核对命令号"));
                        message =
                                remote.command(
                                        "order",
                                        List.of(order.revision().toString()),
                                        remote.revision);
                    } else {
                        if (!"调度命令".equals(plan.notes.get("命令/" + cmd.issue + "/wire")))
                            throw new IllegalArgumentException("无线发送仅支持调度命令");
                        var orders =
                                plan.orders.stream().filter(o -> o.number() == cmd.issue).toList();
                        if (orders.size() != 1) throw new IllegalArgumentException("请核对命令号");
                        var o = orders.getFirst();
                        var result =
                                RadioDispatch.get(p.serverLevel())
                                        .issue(
                                                remote == null
                                                        ? GsmEquipment.access(p.serverLevel(), pc)
                                                        : remote.radio(o.receivers()),
                                                remote == null ? pc.diskId() : remote.rack.id(),
                                                o.revision(),
                                                o.train().strip().toUpperCase(Locale.ROOT),
                                                o.number(),
                                                o.type(),
                                                o.dispatcher(),
                                                p.getGameProfile().getName(),
                                                o.engine().strip(),
                                                o.text());
                        radio(
                                p,
                                "第 "
                                        + cmd.issue
                                        + " 号 · "
                                        + o.train()
                                        + " "
                                        + (result.confirmed() ? "已签收" : "已接收，待司机签收"));
                    }
                } catch (IllegalArgumentException e) {
                    radio(p, "已保存，未发送 · " + e.getMessage());
                }
            }
        } catch (IOException | RuntimeException e) {
            message = "未保存 · " + e.getMessage();
            p.sendSystemMessage(Component.literal(message));
        }
        writing = null;
        if (remote != null && remote.hasPlan()) {
            PacketDistributor.sendToPlayer(
                    p, new View(cmd.id, PlanFile.encode(remote.readDay()), ""));
            sync(p, false, message);
        }
        PacketDistributor.sendToPlayer(p, new View(cmd.id, new byte[0], message));
    }
}
