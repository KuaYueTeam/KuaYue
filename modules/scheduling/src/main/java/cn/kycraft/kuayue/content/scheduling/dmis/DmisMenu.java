package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.spi.ui.SharedPanel;
import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.storage.SoftwareReg;
import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.content.scheduling.dmis.SchedulingSoftware.*;

import static java.nio.charset.StandardCharsets.UTF_8;

import cn.kycraft.kuayue.dispatch.StationFeed;
import cn.kycraft.kuayue.dispatch.StationMonitor;
import cn.kycraft.kuayue.radio.RadioDispatch;
import cn.kycraft.kuayue.spi.ui.ClientUiHooks;
import cn.kycraft.kuayue.storage.ServerRacks;
import cn.kycraft.kuayue.storage.UsbDrives;
import cn.kycraft.kuayue.storage.Workstation;
import cn.kycraft.kuayue.time.RailwayClock;

import com.lowdragmc.lowdraglib2.gui.factory.*;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;

import io.micronaut.context.annotation.Context;

import jakarta.annotation.PostConstruct;
import jakarta.inject.*;

import net.minecraft.network.FriendlyByteBuf;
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

public final class DmisMenu implements PlayerUIMenuType.PlayerUIHolder, StationMonitor.Holder, SharedPanel.Holder {
    private final SharedPanel panel;
    @Override public SharedPanel panel() { return panel; }

    private static final ResourceLocation ID = ResourceLocation.parse("kuayue:dmis");
    private static final int PART = 24000;
    private static final class Display {
        int box = 2, page;
        String keyword = "", from = "", to = "";
    }
    private final Incoming viewData = new Incoming(PlanFile.MAX);
    private static final int STATE_MAX = PlanFile.MAX + 1800000;
    private final Incoming stateData = new Incoming(STATE_MAX);

    /** Only a complete, ordered transfer may replace the visible version. */
    static final class Incoming {
        private final int max;
        private ByteArrayOutputStream data;

        Incoming(int max) { this.max = max; }

        byte[] accept(int offset, boolean last, byte[] part) {
            if (offset == 0) data = new ByteArrayOutputStream();
            if (data == null || offset != data.size() || part.length > max - offset) {
                data = null;
                throw new IllegalArgumentException("调度台数据不完整，请重新读取");
            }
            data.writeBytes(part);
            if (!last) return null;
            byte[] bytes = data.toByteArray();
            data = null;
            return bytes;
        }
    }
    private final Display display;
    private final Workstation pc;
    private final DeskConnection remote;

    // Before software login the server exposes only the wired machine names.
    // The optional file operation stays server-side until the user confirms.
    private record Login(ResourceLocation app, String operation, String path, UUID usb) {}

    private final Login login;
    public DeskConnection.View network;
    private int menuId;
    private List<?> lastState;
    private long outstanding = -1;
    private int resendAt;
    private boolean recoveryRequested;
    private boolean sheetRecovery;
    private DispatchPlan offered;
    private boolean keepDraft;
    private long lastTime;
    private final StationMonitor.Session monitor;

    @Override
    public StationMonitor.Session stationMonitor() {
        return monitor;
    }

    private ByteArrayOutputStream writing;
    public DispatchPlan plan;
    public String error = "";
    public int pending;
    public String terminal = "查询中", radioMessage = "";
    public long clock;
    public Map<UUID, Receipt> receipts = Map.of();
    public DispatchOrders.Page orders = DispatchOrders.Page.EMPTY;
    private record Query(DispatchCentre centre, long receipts, long radio, long issued,
                         List<DispatchPlan.Order> drafts, int box, int page, String keyword, String from, String to) {}
    private Query lastQuery;

    /** Browse a page from the originating centre. */
    public void history(int box, int page, String keyword, String from, String to) {
        command("order_page", "" + box, "" + page, keyword, from, to);
    }

    private UUID desk() { return remote.rack.id(); }

    public record Receipt(
            String station,
            String radio,
            long received,
            String signer,
            long signed,
            String train,
            String advice) {}

    private record RadioView(
            int id, String terminal, long clock, String message, Map<UUID, Receipt> rows, DispatchOrders.Page orders)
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
                if (menu.remote != null && DMIS.equals(menu.remote.app)) menu.radio(player, "");
            }
        }
    }

    private void radio(ServerPlayer p, String message) {
        String status = remote.radioStatus();
        var radio = RadioDispatch.get(p.serverLevel());
        var book = DispatchOrders.get(p.serverLevel());
        var db = remote.centre();
        DispatchPlan current = remote.currentPlan();
        var query = new Query(db, db == null ? 0 : db.orderChanges(), radio.changes(desk()), book.changes(),
                current == null ? List.of() : List.copyOf(current.orders), display.box, display.page, display.keyword, display.from, display.to);
        if (message.isEmpty() && status.equals(terminal) && query.equals(lastQuery)) return;
        lastQuery = query;
        var entries = new LinkedHashMap<UUID, Receipt>();
        var history = radio.history(desk());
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
        var next = current == null ? DispatchOrders.Page.EMPTY :
                book.page(desk(), current, db, radio, display.box, display.page, display.keyword, display.from, display.to);
        if (message.isEmpty() && terminal.equals(status) && receipts.equals(entries) && orders.equals(next)) return;
        orders = next;
        terminal = status;
        receipts = entries;
        PacketDistributor.sendToPlayer(
                p,
                new RadioView(
                        p.containerMenu.containerId,
                        status,
                        RailwayClock.millis(),
                        message,
                        entries, next));
    }

    static DmisMenu client() { return new DmisMenu(null, null, null); }

    private DmisMenu(Workstation pc, DeskConnection remote, Login login) {
        panel = new SharedPanel(pc);
        this.login = login;
        this.pc = pc;
        display = pc == null ? null : pc.shared(Display.class, Display::new);
        this.remote = remote;
        monitor = remote == null ? null : remote.monitor((p, msg) -> sync(p, false, msg));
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
            PlayerUIMenuType.register(ID, p -> client());
            SoftwareReg.of(DMIS.getPath(), "DMIS 行调台", 7, (p, pc) -> open(p, pc, DMIS))
                    .setParent(KuaYue.REGISTRY);
            SoftwareReg.of(STPC.getPath(), "车务终端", 8, (p, pc) -> open(p, pc, STPC))
                    .setParent(KuaYue.REGISTRY);
            SoftwareReg.of(DMIS_MAINT.getPath(), "DMIS 系统维护", 9, (p, pc) -> open(p, pc, DMIS_MAINT))
                    .setParent(KuaYue.REGISTRY);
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

    private static String publish(ServerPlayer player, Workstation.Terminal terminal, String op, String path)
            throws IOException {
        var app =
                switch (op) {
                    case "board", "usb_board" -> STPC;
                    case "import" -> DMIS_MAINT;
                    case "publish", "package" -> TIMETABLE;
                    default -> throw new IllegalArgumentException("无法识别的文件操作");
                };
        var pc = terminal.connect(app);
        if (pc == null) throw new IllegalArgumentException("缺少对应软件");
        if (!pc.valid(player) || player.isSpectator()) throw new IllegalArgumentException("电脑已断开");
        if (op.equals("package") || !WiredStations.needsChoice(pc))
            return DeskConnection.publish(player, pc, op, path, null);
        UUID usb = null;
        if (op.equals("usb_board") || op.equals("import")) {
            var drive = pc.usb();
            if (drive == null) throw new IllegalArgumentException("U 盘已移除");
            usb = drive.id();
        }
        new DmisMenu(pc, null, new Login(app, op, path, usb)).show(player, app);
        return "";
    }

    private static void open(ServerPlayer p, Workstation pc, ResourceLocation app) {
        var local = STPC.equals(app) ? WiredStations.get(p.serverLevel()).local(pc) : null;
        // Keep an offline station usable if another cabinet was attached during the outage,
        // but only while the recorded cabinet still exists in ServerRacks (not purged).
        boolean offline =
                WiredStations.isOfflineBinding(local, pc, ServerRacks.get(p.serverLevel()));
        if (WiredStations.needsChoice(pc) && !offline) {
            new DmisMenu(pc, null, new Login(app, "", "", null)).show(p, app);
            return;
        }
        var connection = new DeskConnection(p, pc, app, null);
        new DmisMenu(pc, connection, null).show(p, app);
    }

    private void show(ServerPlayer p, ResourceLocation app) {
        p.openMenu(
                new SimpleMenuProvider(
                        (id, inv, player) -> new ModularUIContainerMenu(LDMenuTypes.PLAYER_UI.get(), id, inv, this),
                        Component.literal(SoftwareReg.require(app).title())),
                buf -> buf.writeResourceLocation(ID))
            .ifPresent(id -> {
                menuId = id;
                pc.menuChanged(p);
                sync(p, true, "");
                if (login == null && DMIS.equals(app)) radio(p, "");
            });
    }

    private void connect(ServerPlayer p, List<String> args) throws IOException {
        if (args.size() != 2 && args.size() != 3) throw new IllegalArgumentException("参数数量有误");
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
            if (login.usb() != null) {
                var current = pc.usb();
                UsbDrives.requireCurrent(login.usb(), current == null ? null : current.id());
            }
            var message = DeskConnection.publish(p, pc, login.operation(), login.path(), requested);
            p.closeContainer();
            p.displayClientMessage(Component.literal(message), false);
            return;
        }
        var app = login == null ? remote.app : login.app();
        var next = new DeskConnection(p, pc, app, requested);
        next.login(shift, args.size() == 3 ? args.get(2) : "");
        // A fresh menu id fences off delayed writes and subscriptions from the previous desk.
        new DmisMenu(pc, next, null).show(p, app);
        // Selecting a centre moves this display once. Each operator still uses their own permissions.
        for (var other : p.serverLevel().players()) {
            if (other == p || !(other.containerMenu instanceof ModularUIContainerMenu menu)
                    || !(menu.uiHolder instanceof DmisMenu view) || view.display != display
                    || !view.pc.valid(other) || view.login != null && !view.login.operation().isEmpty()) continue;
            try {
                var connection = new DeskConnection(other, view.pc, app, requested);
                new DmisMenu(view.pc, connection, null).show(other, app);
            } catch (IllegalArgumentException invalid) {
                other.displayClientMessage(Component.literal(invalid.getMessage()), false);
            }
        }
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

    private static int argumentLimit(String op, int index) {
        if ("memo".equals(op)) {
            if (index == 1) return DeskConnection.TITLE_LIMIT;
            if (index == 2) return DeskConnection.BODY_LIMIT;
        }
        return 2048;
    }

    static void writeArgs(FriendlyByteBuf buf, String op, List<String> args) {
        buf.writeVarInt(args.size());
        for (int i = 0; i < args.size(); i++) buf.writeUtf(args.get(i), argumentLimit(op, i));
    }

    static List<String> readArgs(FriendlyByteBuf buf, String op) {
        int count = buf.readVarInt();
        if (count < 0 || count > 514) throw new IllegalArgumentException("参数过多");
        var args = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) args.add(buf.readUtf(argumentLimit(op, i)));
        return args;
    }

    private record Request(int id, String op, List<String> args, long expected)
            implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ID.withSuffix("_request"));

        public Type<Request> type() {
            return TYPE;
        }
    }

    private record State(int id, int offset, boolean last, byte[] data) implements CustomPacketPayload {
        static final Type<State> TYPE = new Type<>(ID.withSuffix("_state"));

        public Type<State> type() {
            return TYPE;
        }
    }

    public void command(String op, String... args) {
        if (network != null || op.equals("order_page") || op.equals("reread"))
            PacketDistributor.sendToServer(
                    new Request(menuId, op, List.of(args), plan == null ? -1 : plan.revision));
    }

    // Only the latest completed sheet may replace an editor's draft.
    void receiveSheet(DispatchPlan value) {
        if (pending > 0) offered = value;
        else if (!keepDraft) plan = value;
    }

    void completed(String result) {
        pending = Math.max(0, pending - 1);
        if (!result.isEmpty()) {
            offered = null;
            keepDraft = true;
            error = result + " · Ctrl+R 放弃草稿并重读";
        } else if (pending == 0 && offered != null) {
            plan = offered;
            offered = null;
            keepDraft = false;
            error = "";
        }
    }

    public void reload() {
        if (pending != 0) return;
        keepDraft = false;
        offered = null;
        error = "";
        command("reread");
    }

    private void recover(int id, boolean sheet) {
        if (!keepDraft) error = "调度台数据不完整，Ctrl+R 重新读取";
        if (sheet ? sheetRecovery : recoveryRequested) return;
        if (sheet) sheetRecovery = true;
        else recoveryRequested = true;
        PacketDistributor.sendToServer(new Request(id, "reread", List.of(), -1));
    }

    private void sync(ServerPlayer p, boolean initial, String message) {
        sync(p, initial, message, false);
    }

    private void sync(ServerPlayer p, boolean initial, String message, boolean saved) {
        boolean changed = remote != null && remote.hasPlan() && (initial || saved || remote.dayChanged()
                || outstanding >= 0 && p.tickCount - resendAt >= 0);
        byte[] planData = changed ? PlanFile.encode(remote.readDay()) : null;
        DeskConnection.View v;
        if (login != null) {
            v = new DeskConnection.View();
            v.selecting = true;
            v.mode = login.app().getPath().toUpperCase(java.util.Locale.ROOT);
            v.today = RailwayClock.date().toString();
            v.time = RailwayClock.millis();
            v.centres = DeskConnection.choices(pc);
            v.selected = pc.selectedRack();
        } else v = remote.view(initial);
        v.notice = message;
        long now = v.time;
        var visible = v.visibleState();
        if (initial || !visible.equals(lastState) || !message.isEmpty()) {
            var bytes = RailwayNbt.write(RailwayNbt.fields(v));
            if (bytes.length > STATE_MAX) {
                p.displayClientMessage(Component.literal("调度台数据超限，请缩小查询范围"), false);
                return;
            }
            for (int start = 0; start < bytes.length; start += PART) {
                int end = Math.min(bytes.length, start + PART);
                PacketDistributor.sendToPlayer(p,
                        new State(menuId, start, end == bytes.length, Arrays.copyOfRange(bytes, start, end)));
            }
            lastState = visible;
        } else if (lastTime != now) {
            PacketDistributor.sendToPlayer(
                    p,
                    new State(
                            menuId, 0, true, java.nio.ByteBuffer.allocate(Long.BYTES).putLong(now).array()));
        }
        lastTime = now;
        if (changed) {
            sendSheet(p, menuId, planData);
            outstanding = remote.revision;
            resendAt = p.tickCount + 100;
        }
    }

    private static void sendSheet(ServerPlayer p, int id, byte[] data) {
        for (int offset = 0; offset < data.length; offset += PART) {
            int end = Math.min(offset + PART, data.length);
            PacketDistributor.sendToPlayer(p, new View(id, Arrays.copyOfRange(data, offset, end), "",
                    offset, end == data.length));
        }
    }

    private record Write(int id, long base, boolean first, boolean last, int issue, byte[] data)
            implements CustomPacketPayload {
        static final Type<Write> TYPE = new Type<>(ID.withSuffix("_write"));

        public Type<Write> type() {
            return TYPE;
        }
    }

    private record View(int id, byte[] bytes, String error, int offset, boolean last) implements CustomPacketPayload {
        View(int id, byte[] bytes, String error) { this(id, bytes, error, 0, true); }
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
                            writeArgs(b, r.op, r.args);
                        },
                        b -> {
                            int id = b.readVarInt();
                            String op = b.readUtf(24);
                            long expected = b.readLong();
                            return new Request(id, op, readArgs(b, op), expected);
                        }),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    if (!(c.player() instanceof ServerPlayer p)) return;
                                    var h = current(p, r.id);
                                    if (h == null) return;
                                    if (r.op.equals("sheet_ack")) {
                                        if (h.outstanding == r.expected) h.outstanding = -1;
                                        return;
                                    }
                                    if (r.op.equals("reread")) {
                                        h.sync(p, true, "");
                                        return;
                                    }
                                    if (r.op.equals("order_page") && h.login == null
                                            && (h.remote != null && h.remote.hasPlan() && h.remote.wired())) {
                                        if (r.args.size() != 5) return;
                                        try {
                                            h.display.box = Math.clamp(Integer.parseInt(r.args.get(0)), 0, 5);
                                            h.display.page = Math.clamp(Integer.parseInt(r.args.get(1)), 0, 100000);
                                        } catch (NumberFormatException invalid) { return; }
                                        h.display.keyword = r.args.get(2);
                                        h.display.from = r.args.get(3);
                                        h.display.to = r.args.get(4);
                                        h.radio(p, "");
                                        return;
                                    }
                                    if (h.remote == null && h.login == null) return;
                                    String result;
                                    try {
                                        if (r.op.equals("connect")) {
                                            h.connect(p, r.args);
                                            return;
                                        }
                                        if (h.login != null)
                                            throw new IllegalArgumentException("请先选择调度中心");
                                        if (r.op.equals("unbind") || r.op.equals("transfer_out")) {
                                            String message =
                                                    h.remote.command(r.op, r.args, r.expected);
                                            p.closeContainer();
                                            p.displayClientMessage(
                                                    Component.literal(message), false);
                                            return;
                                        }
                                        if (r.op.equals("order"))
                                            throw new IllegalArgumentException("请从命令窗口核对本次签发内容");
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
                            b.writeVarInt(r.offset);
                            b.writeBoolean(r.last);
                            b.writeByteArray(r.data);
                        },
                        b -> new State(b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readByteArray(PART))),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    var h = current(c.player(), r.id);
                                    if (h == null) return;
                                    h.menuId = r.id;
                                    DeskConnection.View view;
                                    try {
                                        var bytes = h.stateData.accept(r.offset, r.last, r.data);
                                        if (bytes == null) return;
                                        if (bytes.length == Long.BYTES) {
                                            if (h.network != null)
                                                h.network.time = java.nio.ByteBuffer.wrap(bytes).getLong();
                                            else h.recover(r.id, false);
                                            return;
                                        }
                                        view = RailwayNbt.model(RailwayNbt.read(bytes), DeskConnection.View.class);
                                    } catch (RuntimeException invalid) {
                                        h.recover(r.id, false);
                                        return;
                                    }
                                    if (h.recoveryRequested && !h.keepDraft) h.error = "";
                                    h.recoveryRequested = false;
                                    if (view.basic == null && h.network != null)
                                        view.basic = h.network.basic;
                                    h.network = view;
                                    if (h.plan == null
                                            && (view.selecting
                                                    || view.mode.equals("MONITOR")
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
                            b.writeVarLong(r.base);
                            b.writeBoolean(r.first);
                            b.writeBoolean(r.last);
                            b.writeVarInt(r.issue);
                            b.writeByteArray(r.data);
                        },
                        b ->
                                new Write(
                                        b.readVarInt(),
                                        b.readVarLong(),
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
                            b.writeByteArray(DispatchCentre.JSON.toJson(r.orders).getBytes(UTF_8));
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
                            var orders = DispatchCentre.JSON.fromJson(new String(b.readByteArray(1500000), UTF_8),
                                    DispatchOrders.Page.class);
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
                            return new RadioView(id, terminal, clock, message, Map.copyOf(rows), orders);
                        }),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    var h = current(c.player(), r.id);
                                    if (h == null) return;
                                    h.terminal = r.terminal;
                                    h.clock = r.clock;
                                    h.receipts = r.rows;
                                    h.orders = r.orders;
                                    if (!r.message.isBlank()) h.radioMessage = r.message;
                                }));
        registrar.playToClient(
                View.TYPE,
                StreamCodec.of(
                        (b, r) -> {
                            b.writeVarInt(r.id);
                            b.writeByteArray(r.bytes);
                            b.writeUtf(r.error);
                            b.writeVarInt(r.offset);
                            b.writeBoolean(r.last);
                        },
                        b -> new View(b.readVarInt(), b.readByteArray(PART), b.readUtf(), b.readVarInt(), b.readBoolean())),
                (r, c) ->
                        c.enqueueWork(
                                () -> {
                                    var h = current(c.player(), r.id);
                                    if (h == null) return;
                                    if (r.bytes.length != 0) {
                                        DispatchPlan received;
                                        try {
                                            var data = h.viewData.accept(r.offset, r.last, r.bytes);
                                            if (data == null) return;
                                            received = PlanFile.decode(data);
                                        } catch (RuntimeException invalid) {
                                            h.recover(r.id, true);
                                            return;
                                        }
                                        if (h.sheetRecovery && !h.keepDraft) h.error = "";
                                        h.sheetRecovery = false;
                                        h.receiveSheet(received);
                                        PacketDistributor.sendToServer(new Request(r.id, "sheet_ack", List.of(), received.revision));
                                    } else h.completed(r.error);
                                }));
    }

    private static final int ADJUST = 3;
    private long writeBase;

    public void save(Player p, boolean reversible) {
        send(p, reversible ? ADJUST : 0, PlanFile.encode(plan));
    }

    /** Submit only the reviewed order and its previous revision, independent of the chart edit buffer. */
    public void order(Player player, DispatchOrders.Edit edit, int mode) {
        if (pending != 0) throw new IllegalArgumentException("请等待上一次保存完成");
        send(player, mode == 0 ? 2 : mode, DispatchCentre.JSON.toJson(edit).getBytes(UTF_8));
    }

    private void send(Player p, int issue, byte[] data) {
        if (current(p, p.containerMenu.containerId) != this) return;
        error = "";
        pending++;
        for (int start = 0; start < data.length; start += PART) {
            int end = Math.min(data.length, start + PART);
            PacketDistributor.sendToServer(
                    new Write(
                            p.containerMenu.containerId,
                            plan == null ? -1 : plan.revision, start == 0,
                            end == data.length,
                            end == data.length ? issue : 0,
                            Arrays.copyOfRange(data, start, end)));
        }
    }

    private void write(ServerPlayer p, Write cmd) {
        if (remote == null || !remote.hasPlan()) return;
        if (p.isSpectator()) {
            writing = null;
            if (!cmd.last) return;
            String message = "未保存 · 旁观者只读";
            p.sendSystemMessage(Component.literal(message));
            PacketDistributor.sendToPlayer(p, new View(cmd.id, new byte[0], message));
            return;
        }
        String message = "";
        boolean savedPlan = false;
        try {
            if (cmd.first) {
                writing = new ByteArrayOutputStream();
                writeBase = cmd.base;
            }
            if (cmd.base != writeBase) throw new IOException("运行图版本不一致");
            if (writing == null || writing.size() + cmd.data.length > PlanFile.MAX)
                throw new IOException("写入中断");
            writing.writeBytes(cmd.data);
            if (!cmd.last) return;
            var bytes = writing.toByteArray();
            DispatchOrders.Edit edit = null;
            if (cmd.issue != 0 && cmd.issue != ADJUST) {
                if (cmd.issue != -1 && cmd.issue != 1 && cmd.issue != 2)
                    throw new IllegalArgumentException("请核对发送方式");
                edit = DispatchCentre.JSON.fromJson(new String(bytes, UTF_8), DispatchOrders.Edit.class);
                var current = PlanFile.decode(PlanFile.encode(remote.readDay()));
                edit.apply(current);
                bytes = PlanFile.encode(current);
            }
            remote.save(bytes, cmd.issue == ADJUST);
            savedPlan = true;
            if (edit != null && cmd.issue != 2) {
                try {
                    var saved = remote.currentPlan();
                    var o = edit.order();
                    if (!saved.orders.contains(o)) throw new IllegalArgumentException("命令版本已变化，请重新核对");
                    boolean wireless = cmd.issue == 1;
                    UUID relay = edit.relay().isEmpty() ? null : saved.siteId(edit.relay());
                    if (!wireless) {
                        if (remote == null) throw new IllegalArgumentException("未连接车站终端");
                        message = remote.command("order", List.of(o.revision().toString()), remote.revision);
                    } else {
                        if (!"调度命令".equals(edit.fields().get("wire")))
                            throw new IllegalArgumentException("无线发送仅支持调度命令");
                        var result = RadioDispatch.get(p.serverLevel()).issue(
                                remote.radio(edit.relay()),
                                desk(), o.revision(), o.train(), o.number(), o.type(), o.dispatcher(),
                                p.getGameProfile().getName(), o.engine().strip(), o.text());
                        message = "第 " + o.number() + " 号 · " + o.train()
                                + (result.confirmed() ? "已签收" : "已接收，待司机签收");
                    }
                    if (wireless) DispatchOrders.get(p.serverLevel()).issued(desk(), saved, o, true, edit.retain(), relay,
                            p.getGameProfile().getName(), RailwayClock.millis());
                } catch (IllegalArgumentException e) {
                    message = "已保存，未发送 · " + e.getMessage();
                }
            }
            if (edit != null) radio(p, message);
        } catch (IOException | RuntimeException e) {
            message = "未保存 · " + e.getMessage();
            p.sendSystemMessage(Component.literal(message));
        }
        writing = null;
        if (!cmd.last) return;
        if (savedPlan && remote.hasPlan()) sync(p, false, message, true);
        PacketDistributor.sendToPlayer(p, new View(cmd.id, new byte[0],
                message.startsWith("未保存") ? message : ""));
    }
}
