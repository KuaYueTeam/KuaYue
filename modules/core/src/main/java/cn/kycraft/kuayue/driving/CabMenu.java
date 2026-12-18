package cn.kycraft.kuayue.driving;

import com.lowdragmc.lowdraglib2.gui.factory.*;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.math.Size;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import lib.kasuga.create.content.train.circuit.TrainCircuitSystem;
import lib.kasuga.create.content.train.device.TrainDeviceManager;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class CabMenu implements PlayerUIMenuType.PlayerUIHolder {
    public static final ResourceLocation ID = ResourceLocation.parse("kuayue:driving_cab");
    private BlockPos pos;
    private int entity = -1;
    private DriverSeatAccess.Seat seat;
    private final Player owner;
    public LkjSession session = new LkjSession();
    public CirSession cir = new CirSession();
    public long viewEpoch;
    public long nextRequest;
    private long lastRequest = -1;
    private long lastEpoch = -1;
    private boolean observer;
    private CabState observedState;
    public CabPackets.View view = CabPackets.View.empty();
    private CabPackets.View last;
    private final LkjCurveSync.Sender curveSender = new LkjCurveSync.Sender();
    final LkjCurveSync.Receiver curveReceiver = new LkjCurveSync.Receiver();
    private final LkjCurveCalculators.Cache curveCache = new LkjCurveCalculators.Cache();

    public LkjCurve.View displayCurve() {
        return curveCache.view(view.curve());
    }

    private CabMenu(Player owner) {
        this.owner = owner;
    }

    static void register() {
        PlayerUIMenuType.register(ID, CabMenu::new);
    }

    public static void open(ServerPlayer player, BlockPos pos, int entity) {
        var seat = DriverSeatAccess.current(player);
        if (seat == null || !pos.equals(DriverSeatAccess.console(player, seat))) return;
        int expected =
                player.getVehicle() instanceof CarriageContraptionEntity ? seat.vehicle() : -1;
        if (entity != expected) return;
        var holder = new CabMenu(player);
        holder.seat = seat;
        holder.pos = pos.immutable();
        holder.entity = entity;
        if (!holder.isStillValid(player)) return;
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) ->
                                new ModularUIContainerMenu(
                                        LDMenuTypes.PLAYER_UI.get(), id, inventory, holder),
                        Component.translatable(
                                "block.kuayue.internal_combustion_drive_controller")),
                b -> b.writeResourceLocation(ID));
    }

    /** Explicit observer entry; never creates a driver or submits traction. */
    public static void observe(ServerPlayer player, BlockPos pos, int entity) {
        var holder = new CabMenu(player);
        holder.pos = pos.immutable();
        holder.entity = entity;
        holder.observer = true;
        if (!holder.isStillValid(player)) return;
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) ->
                                new ModularUIContainerMenu(
                                        LDMenuTypes.PLAYER_UI.get(), id, inventory, holder),
                        Component.literal("LKJ 屏显观察")),
                b -> b.writeResourceLocation(ID));
    }

    private void bindSession() {
        var state = state();
        if (state != null) {
            if (observedState != state) {
                releaseObserver();
                observedState = state;
                state.observers++;
            }
            session = state.session;
            cir = state.cir;
            var host = host();
            if (location() != null) state.display.connect(host, location(), deviceId());
        }
    }

    private CarriageContraptionEntity carriage() {
        return owner.level().getEntity(entity) instanceof CarriageContraptionEntity c
                        && c.getCarriage() != null
                ? c
                : null;
    }

    private lib.kasuga.structure.Pair<
                    TrainDeviceManager, lib.kasuga.create.content.train.device.TrainDeviceLocation>
            external() {
        return entity < 0
                        && pos != null
                        && owner.level().getBlockEntity(pos) instanceof CabBlockEntity be
                ? lib.kasuga.create.compat.drive.ExternalTrainCarriers.ownership(be)
                : null;
    }

    private TrainDeviceManager manager() {
        var c = carriage();
        if (c != null) return TrainDeviceManager.getManager(c.getCarriage().train);
        var external = external();
        return external == null ? null : external.getFirst();
    }

    private UUID deviceId() {
        if (entity >= 0) return MountedCabDevices.identity(carriage(), pos);
        return owner.level().getBlockEntity(pos) instanceof CabBlockEntity be ? be.deviceId : null;
    }

    public CabState state() {
        var manager = manager();
        if (manager != null) return manager.getOrCreateSystem(CabModule.DEVICE).state(deviceId());
        return entity < 0
                        && pos != null
                        && owner.level().getBlockEntity(pos) instanceof CabBlockEntity be
                ? be.state
                : null;
    }

    private lib.kasuga.create.content.train.device.TrainDeviceLocation location() {
        var c = carriage();
        if (c == null) {
            var external = external();
            return external == null ? null : external.getSecond();
        }
        if (!(c.getCarriage()
                instanceof lib.kasuga.create.compat.createconsist.CarriageIdentity identity))
            return null;
        var car = c.getCarriage();
        return new lib.kasuga.create.content.train.device.TrainDeviceLocation(
                car.train.id, car.train.carriages.indexOf(car), identity.kasuga$carriageId(), pos);
    }

    private void releaseObserver() {
        if (observedState != null && --observedState.observers <= 0) {
            observedState.observers = 0;
            observedState.display.release();
            observedState.session.maintenance.observersClosed();
        }
        observedState = null;
    }

    private LkjMonitorHost host() {
        var state = state();
        var location = location();
        var manager = manager();
        if (manager == null || state == null || location == null) return null;
        var system = manager.getSystem(MonitorModule.DEVICE);
        if (system == null) return null;
        var hosts = system.hosts(location.carriageId());
        if (state.displayHostId == null && hosts.size() == 1)
            state.displayHostId = hosts.getFirst().id();
        var bound =
                state.displayHostId == null
                        ? null
                        : system.host(location.carriageId(), state.displayHostId);
        return bound != null && bound.online() ? bound : null;
    }

    private int observedSpeed() {
        var state = state();
        if (state == null || !state.display.ready() || !state.display.status().inputValid())
            return -1;
        return (int) Math.floor(Math.abs(state.display.status().signedSpeed()) * 3.6);
    }

    private CabState monitoringState() {
        var physical = state();
        if (physical == null) return new CabState();
        var presentation = new CabState();
        presentation.settings = physical.display.settings();
        return presentation;
    }

    private void request(LkjHostEvents.Action action, int value, List<String> settings) {
        var state = state();
        if (state != null)
            state.display.request(action, value, settings, owner.level().getGameTime());
    }

    private CircuitPanelState circuitView() {
        var manager = manager();
        if (manager == null) return CircuitPanelState.disconnected();
        var circuit = manager.circuit();
        var devices = new ArrayList<CircuitPanelState.Device>();
        UUID here = deviceId();
        boolean master = false;
        for (var device : circuit.devices(location())) {
            boolean local = device.id().equals(here);
            master |= local && device.selected();
            devices.add(
                    new CircuitPanelState.Device(
                            device.id(),
                            device.label()
                                    + (local ? " (本端)" : "")
                                    + (device.connected() ? "" : " [离线]"),
                            device.bypassed(),
                            device.selected(),
                            false,
                            false));
        }
        for (var source : manager.security().providers(location()))
            devices.add(
                    new CircuitPanelState.Device(
                            source.id(),
                            source.label(),
                            source.bypassed(),
                            false,
                            true,
                            source.selected()));
        var result = circuit.resolution(location());
        String status =
                result.emergency()
                        ? "紧急制动保持"
                        : result.tractionBlocked() ? "牵引封锁 / 制动作用" : master ? "本端主控" : "本端非主控";
        var system = manager.getSystem(MonitorModule.DEVICE);
        if (system != null)
            for (var hostDevice : system.hosts(location().carriageId()))
                devices.add(
                        new CircuitPanelState.Device(
                                hostDevice.id(),
                                "LKJ 主机 " + hostDevice.id().toString().substring(0, 8),
                                false,
                                false,
                                false,
                                Objects.equals(state().displayHostId, hostDevice.id()),
                                true));
        var host = host();
        status += host == null ? " · 无监控主机" : " · " + host.displayStatus();
        return new CircuitPanelState(
                true,
                circuit.tractionMode(location()) == TrainCircuitSystem.TractionMode.KASUGA,
                master,
                result.emergency(),
                status,
                devices);
    }

    private void circuitAction(String action, int value) {
        var manager = manager();
        if (manager == null) return;
        CircuitPanelActions.apply(
                manager.circuit(), manager.security(), location(), deviceId(), action, value);
    }

    @Override
    public boolean isStillValid(Player p) {
        if (!p.isAlive() || p != owner) return false;
        if (p.level().isClientSide) return true;
        if (pos == null || (!observer && !Objects.equals(seat, DriverSeatAccess.current(p))))
            return false;
        Vec3 target;
        if (entity < 0) {
            if (!p.level().hasChunkAt(pos)
                    || !(p.level().getBlockEntity(pos) instanceof CabBlockEntity)) return false;
            target = Vec3.atCenterOf(pos);
            var external = external();
            if (external != null)
                for (var carrier :
                        lib.kasuga.create.compat.drive.ExternalTrainCarriers.carriers(
                                external.getFirst()))
                    if (carrier.location(BlockPos.ZERO)
                            .carriageId()
                            .equals(external.getSecond().carriageId()))
                        target = carrier.worldPosition(pos);
        } else {
            var c = carriage();
            if (c == null || c.isRemoved() || c.getContraption() == null) return false;
            var block = c.getContraption().getBlocks().get(pos);
            if (block == null || !block.state().is(CabModule.CAB.get())) return false;
            target = c.toGlobalVector(Vec3.atCenterOf(pos), 1);
        }
        return p.distanceToSqr(target) <= 64;
    }

    @Override
    public ModularUI createUI(Player p) {
        if (p.level().isClientSide)
            return cn.kycraft.kuayue.driving.client.CabLayout.build(this, p);
        var root = new UIElement().setId("cab").layout(l -> l.width(512).height(300));
        return ModularUI.of(UI.of(root, List.of(), s -> Size.of(512, 300)), p);
    }

    void action(String action, int value, long epoch, long request) {
        bindSession();
        if (request <= lastRequest) return;
        lastRequest = request;
        if (epoch != session.epoch) {
            last = null;
            return;
        }
        if (observer && (action.startsWith("handle") || action.equals("tcs_master"))) return;
        String before = interactionContext();
        applyAction(action, value);
        if (!before.equals(interactionContext())
                || action.equals("confirm")
                || action.equals("cir_confirm")) session.epoch++;
    }

    private String interactionContext() {
        var maintenance = session.maintenance.view();
        var radio = cir.view();
        return session.context()
                + ":"
                + maintenance.active()
                + ":"
                + maintenance.download()
                + ":"
                + maintenance.confirmation()
                + ":"
                + maintenance.confirmAccept()
                + ":"
                + maintenance.choosingFiles()
                + ":"
                + maintenance.focus()
                + ":"
                + radio.page()
                + ":"
                + radio.focus();
    }

    void action(String action, int value) {
        action(action, value, session.epoch, lastRequest + 1);
    }

    private void applyAction(String action, int value) {
        var state = state();
        if (state == null) return;
        if (action.startsWith("lkj_bind:")) {
            var currentHost = host();
            if (currentHost != null && !currentHost.deviceError(deviceId()).isEmpty()) {
                session.panels.notice(currentHost.deviceError(deviceId()));
                return;
            }
            try {
                UUID id = UUID.fromString(action.substring(9));
                var manager = manager();
                if (manager == null) return;
                var system = manager.getSystem(MonitorModule.DEVICE);
                if (system != null && system.host(location().carriageId(), id) != null) {
                    var target = system.host(location().carriageId(), id);
                    if (!target.deviceError(deviceId()).isEmpty()) {
                        session.panels.notice(target.deviceError(deviceId()));
                        return;
                    }
                    var old = host();
                    if (old != null) old.unbindDisplay(deviceId());
                    state.displayHostId = id;
                    state.display.close();
                    bindSession();
                }
            } catch (IllegalArgumentException ignored) {
            }
            return;
        }
        var host = host();
        if (session.maintenance.active()) {
            if (host == null) {
                session.panels.notice("主机离线");
                return;
            }
            UUID physicalDisplay = deviceId();
            session.maintenance.operationError(() -> host.deviceError(physicalDisplay));
            session.maintenance.target(
                    () ->
                            host.online()
                                    && state() != null
                                    && Objects.equals(state().displayHostId, host.id()));
            session.maintenance.action(
                    action,
                    value,
                    (ServerPlayer) owner,
                    host.fileArea(),
                    host::filesChanged,
                    () -> request(LkjHostEvents.Action.RESTART, 0, List.of()));
            return;
        }
        if (action.equals("store")) {
            openMaintenance();
            return;
        }
        if (action.equals("activate")) {
            session.focus(value);
            applyAction("confirm", 0);
        } else if (action.equals("confirm")
                && session.page == LkjSession.Page.SETTINGS
                && session.focus == 24) {
            var invalid = session.draft.invalidField();
            session.invalid = invalid.isPresent();
            if (invalid.isPresent()) session.focus = invalid.get().ordinal();
            else request(LkjHostEvents.Action.SETTINGS, 0, session.draft.values());
        } else if (session.panels.view().page() == LkjPanels.Page.ROUTE
                && action.equals("confirm")) {
            try {
                state.display.requestRoute(session.panels.routeSelection(), owner.level().getGameTime());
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
            if (session.selecting && session.focus < LkjSettings.Field.values().length) {
                session.draft.set(
                        LkjSettings.Field.values()[session.focus], Integer.toString(value));
                session.selecting = false;
            }
        } else if (action.startsWith("tcs_")) {
            circuitAction(action, value);
        } else if (action.startsWith("handle")
                && action.length() == 7
                && action.charAt(6) >= '0'
                && action.charAt(6) <= '3') {
            var manager = manager();
            if (manager == null) state.control(action.charAt(6) - '0', value);
            else
                manager.getOrCreateSystem(CabModule.DEVICE)
                        .control(deviceId(), action.charAt(6) - '0', value);
        } else if (action.equals("cir_focus")) cir.focus(value);
        else if (action.startsWith("cir_")) cir.key(action.substring(4));
        else if (action.equals("panel_focus")) session.panels.focus(value);
        else if (action.equals("focus")) session.focus(value);
        else {
            session.speed = observedSpeed();
            session.key(action, monitoringState());
            if (session.panels.view().page() == LkjPanels.Page.SYSTEM_FILES) openMaintenance();
        }
        if (entity < 0 && owner.level().getBlockEntity(pos) instanceof CabBlockEntity be)
            be.setChanged();
    }

    public void openMaintenance() {
        bindSession();
        var host = host();
        if (host == null) {
            session.panels.open(LkjPanels.Page.MESSAGE);
            session.panels.notice("未绑定可用主机");
            return;
        }
        session.maintenance.open((ServerPlayer) owner, host.fileArea());
        UUID physicalDisplay = deviceId();
        session.maintenance.operationError(() -> host.deviceError(physicalDisplay));
        session.maintenance.target(
                () ->
                        host.online()
                                && state() != null
                                && Objects.equals(state().displayHostId, host.id()));
        session.epoch++;
    }

    public static void closed(PlayerContainerEvent.Close event) {
        if (event.getContainer() instanceof ModularUIContainerMenu container
                && container.uiHolder instanceof CabMenu menu) menu.releaseObserver();
        if (event.getEntity() instanceof ServerPlayer p
                && event.getContainer() instanceof ModularUIContainerMenu m
                && m.uiHolder instanceof CabMenu menu
                && !menu.observer
                && Objects.equals(menu.seat, DriverSeatAccess.current(p))) p.stopRiding();
    }

    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (p.containerMenu == p.inventoryMenu && p.isAlive()) {
            var seat = DriverSeatAccess.current(p);
            if (seat != null) {
                var console = DriverSeatAccess.console(p, seat);
                if (console != null)
                    open(
                            p,
                            console,
                            p.getVehicle() instanceof CarriageContraptionEntity
                                    ? seat.vehicle()
                                    : -1);
            }
        }
        if (!(p.containerMenu instanceof ModularUIContainerMenu m)
                || !(m.uiHolder instanceof CabMenu menu)) return;
        if (!menu.isStillValid(p)) {
            p.closeContainer();
            return;
        }
        menu.bindSession();
        var c = menu.carriage();
        var state = menu.state();
        if (state == null) return;
        var next =
                CabPackets.View.of(
                                menu.monitoringState(),
                                menu.session,
                                menu.cir,
                                menu.manager() != null,
                                menu.observedSpeed())
                        .withHandles(state)
                        .withCircuit(menu.circuitView());
        next =
                new CabPackets.View(next.dashboard(), state.display.curve())
                        .withDisplay(
                                state.display
                                        .route()
                                        .withCorrection(
                                                state.display.correction(
                                                        p.serverLevel().getGameTime())),
                                menu.session.maintenance.view());
        if (!next.equals(menu.last) || menu.lastEpoch != menu.session.epoch) {
            menu.lastEpoch = menu.session.epoch;
            menu.last = next;
            PacketDistributor.sendToPlayer(
                    p,
                    new CabPackets.Snapshot(
                            m.containerId, next, menu.curveSender, menu.session.epoch));
        }
    }
}
