package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import cn.kycraft.kuayue.storage.Workstation;
import cn.kycraft.kuayue.driving.card.LkjCardItem;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/** A removable LKJ display, independent of the console and radio. */
public final class LkjInstrument implements InstrumentRuntime {
    private final InstrumentNavigation navigation = new InstrumentNavigation();

    @Override
    public boolean acceptsEpoch(String key, long input) {
        return navigation.permits(key, input, epoch());
    }

    private final UUID id;
    private final LkjDisplayState state = new LkjDisplayState();
    private final LkjSession session = state.session;
    private Context context;
    private final DisplayReader reader = new DisplayReader();

    /** Keep the entire card stack, including custom names, in this removable display. */
    private static final class DisplayReader implements Workstation.Reader {
        CompoundTag saved;
        ItemStack stack = ItemStack.EMPTY;
        long revision;
        public long revision() { return revision; }
        public boolean connected() { return true; }
        public ItemStack card() { return stack; }

        void load(ServerPlayer player) {
            if (saved != null && stack.isEmpty())
                stack = ItemStack.parseOptional(player.registryAccess(), saved);
        }
    }

    public boolean cardInserted() { return reader.saved != null; }

    private void exchangeCard(ServerPlayer player) {
        var menu = player.containerMenu;
        var carried = menu.getCarried();
        reader.load(player);
        if (cardInserted()) {
            if (!carried.isEmpty() || reader.stack.isEmpty()) return;
            menu.setCarried(reader.stack);
            reader.saved = null;
            reader.stack = ItemStack.EMPTY;
        } else {
            if (!(carried.getItem() instanceof LkjCardItem) || carried.getCount() != 1) return;
            LkjCardItem.identity(carried, true);
            reader.saved = (CompoundTag) carried.save(player.registryAccess());
            reader.stack = carried;
            menu.setCarried(ItemStack.EMPTY);
        }
        if (!cardInserted()) session.cardRemoved();
        reader.revision++;
        session.epoch++;
        session.maintenance.changedCard(player, reader);
        menu.broadcastChanges();
    }

    private static final class Observer {
        final LkjCurveSync.Sender sender = new LkjCurveSync.Sender();
        LkjDisplayData.View view;
        CompoundTag payload;
        boolean historySent;
        long epoch = -1;
        List<UUID> hosts = List.of();
    }

    private final Map<UUID, Observer> observers = new HashMap<>();

    public LkjInstrument(UUID id, CompoundTag data) {
        this.id = id;
        if (data.contains("Card", net.minecraft.nbt.Tag.TAG_COMPOUND)) reader.saved = data.getCompound("Card").copy();
        if (data.hasUUID("Host")) state.displayHostId = data.getUUID("Host");
    }

    LkjDisplayState state() {
        return state;
    }

    public UUID deviceId() {
        return id;
    }

    private cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager manager() {
        return context == null ? null : context.manager();
    }

    private cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location() {
        return context == null ? null : context.location();
    }

    public void connect(Context context) {
        this.context = context;
        var target = host();
        if (state.watching()) state.display.connect(target, context.location(), id);
        else if (target != null) target.locateDisplay(context.location(), id);
    }

    private LkjMonitorHost host() {
        if (context == null) return null;
        var hosts = MonitorModule.hosts(context.manager(), context.location().carriageId());
        if (state.displayHostId == null && hosts.size() == 1)
            state.displayHostId = hosts.getFirst().id();
        return hosts.stream()
                .filter(h -> h.id().equals(state.displayHostId) && h.online())
                .findFirst()
                .orElse(null);
    }

    private int observedSpeed() {
        return !state.display.ready() || !state.display.status().inputValid()
                ? -1
                : (int) Math.floor(Math.abs(state.display.status().signedSpeed()) * 3.6);
    }

    private LkjState monitoringState() {
        var value = new LkjState();
        value.settings = state.display.settings();
        return value;
    }

    private void request(LkjHostEvents.Action action, int value, List<String> settings) {
        if (context != null) state.display.request(action, value, settings, now);
    }

    private long now;

    public long epoch() {
        return session.epoch;
    }

    public String interactionContext() {
        var m = session.maintenance.view();
        return session.context()
                + "/"
                + m.active()
                + "/"
                + m.download()
                + "/"
                + m.confirmation()
                + "/"
                + m.confirmAccept()
                + "/"
                + m.choosingFiles()
                + "/"
                + m.focus() + "/" + session.maintenance.offset() + "/" + m.cursor();
    }

    public void action(ServerPlayer player, String action, int value) {
        now = player.level().getGameTime();
        if ("lkj_card_slot".equals(action)) {
            exchangeCard(player);
            return;
        }
        long source = epoch();
        var menu = session.navigationTarget();
        var before = interactionContext();
        apply(player, action, value);
        if (!before.equals(interactionContext()) || action.equals("confirm")) session.epoch++;
        navigation.advance(action, source, epoch(), menu != null && menu.equals(session.navigationTarget()));
    }

    private void apply(ServerPlayer player, String action, int value) {
        if (action.startsWith("lkj_bind:")) {
            var currentHost = host();
            if (currentHost != null && !currentHost.deviceError(deviceId()).isEmpty()) {
                session.panels.notice(currentHost.deviceError(deviceId()));
                return;
            }
            try {
                UUID id = UUID.fromString(action.substring(9));
                if (id.equals(state.displayHostId) || session.maintenance.busy()) return;
                var manager = manager();
                if (manager == null) return;
                var system = manager.getSystem(MonitorModule.DEVICE);
                var target = system == null ? null : system.host(location().carriageId(), id);
                if (target != null) {
                    if (!target.deviceError(deviceId()).isEmpty()) {
                        session.panels.notice(target.deviceError(deviceId()));
                        return;
                    }
                    var old = host();
                    if (old != null) old.unbindDisplay(deviceId());
                    session.maintenance.unbound();
                    session.panels.open(LkjPanels.Page.NONE);
                    session.page = LkjSession.Page.MAIN;
                    session.duty = null;
                    session.draft = new LkjSettings();
                    session.focus = 0;
                    session.selecting = session.invalid = false;
                    session.epoch++;
                    state.displayHostId = id;
                    state.display.close();
                    connect(context);
                }
            } catch (IllegalArgumentException ignored) {
            }
            return;
        }
        var host = host();
        if (session.maintenance.active()) {
            if (host == null || context == null) {
                session.maintenance.observersClosed();
                session.panels.notice("主机离线");
                return;
            }
            session.maintenance.action(
                    action,
                    value,
                    player,
                    host.fileArea(),
                    host::filesChanged,
                    () -> request(LkjHostEvents.Action.RESTART, 0, List.of()));
            return;
        }
        state.display.syncNotices(now);
        if (!session.panels.messageVisible()
                && (session.page == LkjSession.Page.MAIN || session.pendingCount >= 0)
                && session.panels.notices.key(
                        action,
                        value,
                        host != null && !host.stoppedForMaintenance(),
                        change -> state.display.releaseNotice(change, now))) return;
        if (action.equals("resetBreak") && session.page == LkjSession.Page.MAIN
                && !session.panels.active()) {
            request(LkjHostEvents.Action.RELEASE_BRAKE, 0, List.of());
            return;
        }
        if (action.equals("settings")
                && !session.panels.active()
                && session.page == LkjSession.Page.MAIN
                && cardInserted()) {
            try {
                reader.load(player);
                var card =
                        cn.kycraft.kuayue.driving.card.LkjCardService.readDuty(
                                player.server,
                                cn.kycraft.kuayue.driving.card.BoundItemSlot.bind(reader));
                if (card != null) {
                    String error =
                            host != null && !host.stoppedForMaintenance()
                                    ? "停车后方可读卡"
                                    : maintenanceError(host);
                    if (!error.isEmpty()) throw new IllegalArgumentException(error);
                    session.key(action, monitoringState());
                    session.duty = card;
                    session.draft = card.duty().settings();
                    session.focus(LkjSettings.Field.SPEED_CLASS.ordinal());
                    return;
                }
            } catch (Exception e) {
                session.panels.open(LkjPanels.Page.MESSAGE);
                session.panels.notice(
                        e instanceof IllegalArgumentException
                                        && e.getMessage() != null
                                        && e.getMessage().length() < 64
                                ? e.getMessage()
                                : "出勤卡读取失败");
                return;
            }
        }
        if (action.equals("store")
                && !session.panels.active()
                && session.page == LkjSession.Page.MAIN) {
            openMaintenance(player);
            return;
        }
        if (session.panels.page() == LkjPanels.Page.MAINTENANCE && action.equals("confirm")
                && !session.panels.messageVisible()) {
            request(LkjHostEvents.Action.MAINTENANCE, 0,
                    session.panels.view().values().subList(0, LkjPerformance.SIZE));
            return;
        }
        if (action.equals("activate")) {
            session.focus(value);
            apply(player, "confirm", 0);
        } else if (!session.panels.active()
                && session.page == LkjSession.Page.SETTINGS
                && (action.equals("settings") || action.equals("confirm") && session.focus == 24)) {
            var invalid = session.draft.invalidField();
            session.invalid = invalid.isPresent();
            if (invalid.isPresent()) session.focus = invalid.get().ordinal();
            else state.display.submit(session, now);
        } else if (session.panels.view().page() == LkjPanels.Page.ROUTE
                && action.equals("confirm")) {
            try {
                state.display.requestRoute(
                        session.panels.routeSelection(), player.level().getGameTime());
            } catch (IllegalArgumentException invalid) {
                session.panels.notice("请输入有效进路号");
            }
        } else if (session.page == LkjSession.Page.MAIN
                && !session.panels.active()
                && action.matches("[1234678]")) {
            switch (action) {
                case "7" -> request(LkjHostEvents.Action.START, 0, List.of());
                case "2" ->
                        request(
                                state.display.status() != null && state.display.status().shunting()
                                        ? LkjHostEvents.Action.EXIT_SHUNTING
                                        : LkjHostEvents.Action.ENTER_SHUNTING,
                                0,
                                List.of());
                case "1", "3", "6", "8" ->
                        request(
                                LkjHostEvents.Action.CORRECT,
                                action.equals("1") ? 1 : action.equals("6") ? -1 : 0,
                                List.of());
                case "4" -> {
                    var runtime =
                            state.display.status() == null
                                    ? null
                                    : state.display.status().runtime();
                    boolean branch = false, siding = false;
                    if (runtime != null)
                        for (var permission : runtime.permissions()) {
                            if (permission.kind()
                                    == cn.kycraft.kuayue.driving.data.LkjData.ChoiceKind.BRANCH)
                                branch = true;
                            else siding = true;
                        }
                    session.panels.openRoute(runtime == null ? List.of() : runtime.permissions());
                    if (!branch && !siding) {
                        session.panels.open(LkjPanels.Page.MESSAGE);
                        session.panels.notice("当前分区不允许支线／侧线输入");
                    }
                }
            }
        } else if (action.equals("choice")) {
            if (session.selecting && LkjSession.fieldIndex(session.focus) >= 0) {
                session.draft.set(
                        LkjSettings.Field.values()[LkjSession.fieldIndex(session.focus)],
                        Integer.toString(value));
                session.selecting = false;
            }
        } else if (action.equals("panel_focus")) session.panels.focus(value);
        else if (action.equals("focus")) session.focus(value);
        else {
            session.speed = observedSpeed();
            var previous = session.panels.page();
            session.key(action, monitoringState());
            var page = session.panels.page();
            if (host != null && page != previous
                    && (page == LkjPanels.Page.MAINTENANCE || page == LkjPanels.Page.MAINTENANCE_QUERY))
                session.panels.loadMaintenance(host.maintenanceFields());
            if (session.page != LkjSession.Page.SETTINGS) session.duty = null;
            if (session.panels.view().page() == LkjPanels.Page.SYSTEM_FILES)
                openMaintenance(player);
        }
    }

    private String maintenanceError(LkjMonitorHost host) {
        if (host == null) return "未绑定可用主机";
        if (!host.storageAvailable()) return "主机数据格式错误，原件已保留";
        String error = host.deviceError(deviceId());
        if (!error.isEmpty()) return error;
        if (!host.hasAuthority(deviceId())) return "屏显未绑定或无操作权";
        return host.fileMaintenanceError();
    }

    public void openMaintenance(ServerPlayer player) {
        var host = host();
        String error = maintenanceError(host);
        if (!error.isEmpty()) {
            session.panels.open(LkjPanels.Page.MESSAGE);
            session.panels.notice(error);
            return;
        }
        reader.load(player);
        session.maintenance.open(player, host.fileArea(), reader);
        session.maintenance.operationError(() -> maintenanceError(host));
        session.maintenance.target(
                () ->
                        host.online() && host == host()
                                && context != null
                                && Objects.equals(state.displayHostId, host.id()));
        session.epoch++;
    }

    private final CabScreenSync broadcast = new CabScreenSync();
    private Observer screen;

    @Override
    public void worldTick(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos) {
        broadcast.stationary(level, pos, id, this);
    }

    CabScreenSync broadcast() {
        return broadcast;
    }

    CompoundTag screen(long tick, boolean initialize) {
        if (initialize || screen == null) screen = new Observer();
        state.screenVisible = true;
        return snapshot(screen, tick);
    }

    void stopScreen() {
        screen = null;
        state.screenVisible = false;
        state.display.release();
    }

    public CompoundTag snapshot(ServerPlayer player) {
        var observer = observers.computeIfAbsent(player.getUUID(), key -> new Observer());
        state.observers = observers.size();
        return snapshot(observer, player.level().getGameTime());
    }

    private CompoundTag snapshot(Observer observer, long tick) {
        now = tick;
        if (context != null) connect(context);
        state.display.syncNotices(now);
        if (session.panels.page() == LkjPanels.Page.MAINTENANCE_QUERY) {
            var target = host();
            if (target != null) session.panels.loadMaintenance(target.maintenanceFields());
        }
        var view =
                LkjDisplayData.View.of(
                        monitoringState(), session, context != null, observedSpeed());
        var route = state.display.route().withCorrection(state.display.correction(now));
        if (context == null || !context.hasController()) route = route.withFault("机车控制器故障！");
        else if (host() == null) route = route.withFault("监控主机通信故障！");
        view =
                new LkjDisplayData.View(
                        view.dashboard(),
                        state.display.curve(),
                        route,
                        session.maintenance.view(),
                        state.display.history());
        var hosts =
                context == null
                        ? List.<UUID>of()
                        : MonitorModule.hosts(context.manager(), context.location().carriageId())
                                .stream()
                                .map(LkjMonitorHost::id)
                                .toList();
        // A cached instrument can be re-sent when only another cab control changes. Replace
        // the initial history window with a cursor-only packet before caching at rest.
        if (!observer.historySent && view.equals(observer.view)
                && epoch() == observer.epoch && hosts.equals(observer.hosts))
            return observer.payload.copy();
        var buffer =
                new net.minecraft.network.RegistryFriendlyByteBuf(
                        io.netty.buffer.Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
        try {
            var snapshot = new LkjDisplayData.Snapshot(0, view, observer.sender, epoch());
            LkjDisplayData.write(buffer, snapshot);
            observer.historySent = !snapshot.history().additions().isEmpty();
            var bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            var tag = new CompoundTag();
            tag.putByteArray("View", bytes);
            tag.putBoolean("Card", cardInserted());
            var rows = new net.minecraft.nbt.ListTag();
            for (var host : hosts) {
                var row = new CompoundTag();
                row.putUUID("Id", host);
                rows.add(row);
            }
            tag.put("Hosts", rows);
            observer.view = view;
            observer.epoch = epoch();
            observer.hosts = hosts;
            observer.payload = tag;
            return tag.copy();
        } finally {
            buffer.release();
        }
    }

    public CompoundTag save() {
        var data = new CompoundTag();
        if (cardInserted()) data.put("Card", reader.saved.copy());
        if (state.displayHostId != null) data.putUUID("Host", state.displayHostId);
        return data;
    }

    private final Set<UUID> operators = new HashSet<>();

    public void observe(ServerPlayer player) {
        operators.add(player.getUUID());
        observers.put(player.getUUID(), new Observer());
        state.observers = observers.size();
        if (context != null) connect(context);
    }

    public void releaseObserver(ServerPlayer player) {
        releaseReadOnly(player);
        if (operators.remove(player.getUUID()) && operators.isEmpty()) session.maintenance.observersClosed();
    }

    @Override
    public void releaseReadOnly(ServerPlayer player) {
        observers.remove(player.getUUID());
        state.observers = observers.size();
        state.display.release();
    }

    public void close() {
        observers.clear();
        operators.clear();
        state.observers = 0;
        state.screenVisible = false;
        broadcast.clear();
        screen = null;
        state.display.close();
        session.maintenance.observersClosed();
        context = null;
    }

    public void removed() {
        var host = host();
        if (host != null) host.unbindDisplay(id);
        close();
    }

    public Status status() {
        if (context == null || !context.hasController())
            return new Status(Lamp.FAULT, "机车控制器故障！", Long.MIN_VALUE);
        var host = host();
        return host == null
                ? new Status(Lamp.FAULT, "未接通监控主机", Long.MIN_VALUE)
                : new Status(host.status() == LkjMonitorHost.Status.FAULT
                        || host.status() == LkjMonitorHost.Status.INPUT_UNAVAILABLE ? Lamp.FAULT : Lamp.READY,
                        host.displayStatus(), Long.MIN_VALUE);
    }
    @Override public void refresh(Context context) { connect(context); }

}
