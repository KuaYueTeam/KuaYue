package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.CircuitPanelState.shortHostId;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import com.lowdragmc.lowdraglib2.gui.factory.*;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.math.Size;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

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
    private final boolean controller;
    private BlockPos pos;
    private MenuInstallation installation;
    private int entity = -1;
    private DriverSeatAccess.Seat seat;
    private final Player owner;
    private final cn.kycraft.lattice.core.ui.SharedAttachment.RecentRequests requests =
            new cn.kycraft.lattice.core.ui.SharedAttachment.RecentRequests();
    private boolean observer;
    private boolean instrumentsOnly;
    public CabPackets.View view = CabPackets.View.empty();
    private Runnable refreshInstruments = () -> {};
    private CabPackets.View last;
    private final java.util.Map<UUID, InstrumentRuntime> observed = new java.util.HashMap<>();

    private CabMenu(Player owner) {
        this(owner, false);
    }

    private CabMenu(Player owner, boolean controller) {
        this.controller = controller;
        this.owner = owner;
    }

    public void onInstrumentUpdate(Runnable refresh) {
        refreshInstruments = refresh;
    }

    void receive(CabPackets.View next) {
        view = next;
        // Initialization and distance deltas may arrive in the same client UI tick.
        refreshInstruments.run();
    }

    static void register() {
        PlayerUIMenuType.register(ID, CabMenu::new);
    }

    // Controller settings share the equipment container's lifetime and installation.
    // The cab and its controller already have a common action and snapshot protocol.
    static CabMenu controller(Player owner, BlockPos pos, int entity, MenuInstallation installation) {
        var holder = new CabMenu(owner, true);
        holder.pos = pos;
        holder.entity = entity;
        holder.installation = installation;
        return holder;
    }

    static CabMenu current(Player player) {
        if (player.containerMenu instanceof EquipmentContainer mount) return mount.controller;
        return player.containerMenu instanceof ModularUIContainerMenu menu
                && menu.uiHolder instanceof CabMenu cab ? cab : null;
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
        holder.installation = MenuInstallation.capture(player, pos, entity);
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
        openNonDriver(player, pos, entity, true, false, "LKJ 屏显观察");
    }

    // Instrument-only harness for in-package carriage tests. No command or packet opens this.
    static void openInstruments(ServerPlayer player, BlockPos pos, int entity) {
        openNonDriver(player, pos, entity, false, true, "设备面板");
    }

    private static void openNonDriver(
            ServerPlayer player,
            BlockPos pos,
            int entity,
            boolean observer,
            boolean instrumentsOnly,
            String title) {
        var holder = new CabMenu(player);
        holder.pos = pos.immutable();
        holder.entity = entity;
        holder.installation = MenuInstallation.capture(player, pos, entity);
        holder.observer = observer;
        holder.instrumentsOnly = instrumentsOnly;
        if (!holder.isStillValid(player)) return;
        player.openMenu(
                new SimpleMenuProvider(
                        (id, inventory, p) ->
                                new ModularUIContainerMenu(
                                        LDMenuTypes.PLAYER_UI.get(), id, inventory, holder),
                        Component.literal(title)),
                b -> b.writeResourceLocation(ID));
    }

    private List<DeviceInventory.Entry> installed() {
        var access = DeviceAccess.find(owner, pos, entity);
        return access == null ? List.of() : access.inventory().entries();
    }

    private InstrumentRuntime instrument(DeviceInventory.Entry item) {
        var manager = manager();
        if (manager != null) {
            var system = manager.getSystem(MonitorModule.DEVICE);
            return system != null && system.device(item.id()) instanceof InstrumentRuntime runtime
                    ? runtime
                    : null;
        }
        var access = DeviceAccess.find(owner, pos, entity);
        return access != null
                        && access.inventory().stationaryRuntime(item.id())
                                instanceof InstrumentRuntime runtime
                ? runtime
                : null;
    }

    private void observe(UUID id, InstrumentRuntime runtime) {
        if (observed.get(id) == runtime) return;
        var previous = observed.put(id, runtime);
        if (previous != null) release(previous);
        if (!observer) runtime.observe((ServerPlayer) owner);
    }

    private void release(InstrumentRuntime runtime) {
        if (observer) runtime.releaseReadOnly((ServerPlayer) owner);
        else runtime.releaseObserver((ServerPlayer) owner);
    }

    private void releaseObserver() {
        observed.values().forEach(this::release);
        observed.clear();
    }

    private CarriageContraptionEntity carriage() {
        return owner.level().getEntity(entity) instanceof CarriageContraptionEntity c
                        && c.getCarriage() != null
                ? c
                : null;
    }

    private cn.kycraft.lattice.structure.Pair<TrainDeviceManager, TrainDeviceLocation> external() {
        return entity < 0
                        && pos != null
                        && owner.level().getBlockEntity(pos) instanceof DeviceContainerEntity
                ? cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.ownership(owner.level().getBlockEntity(pos))
                : null;
    }

    private CarriageDeviceManager manager() {
        var address = entity < 0 ? external() : TrainDeviceManager.getManager(carriage(), pos);
        return address == null ? null : address.getFirst().carriage(address.getSecond());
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

    private TrainDeviceLocation location(CarriageDeviceManager car) {
        // A physical plot's storage coordinates differ from its local device coordinates.
        return entity < 0 ? external().getSecond() : car.location(pos);
    }

    private LocomotiveController controller(CarriageDeviceManager manager) {
        if (!controller || manager == null) return null;
        var system = manager.getSystem(MonitorModule.DEVICE);
        return system == null ? null : system.controller(location(manager).carriageId());
    }

    private CircuitPanelState circuitView() {
        var manager = manager();
        if (controller(manager) == null) return CircuitPanelState.disconnected();
        var circuit = manager.circuit();
        var address = location(manager);
        var devices = new ArrayList<CircuitPanelState.Device>();
        var cabs = circuit.cabPlacements(address);
        var hosts = bandHosts(manager);
        var selection = signalHostSelection(manager, hosts);
        var host = selection.host();
        var receiverIds = new java.util.HashSet<UUID>();
        for (var receiver : hosts) receiverIds.add(receiver.id());
        var names = new java.util.HashMap<UUID, String>();
        for (var endpoint : manager.information().endpoints())
            if (!endpoint.name().isBlank()) names.put(endpoint.id(), endpoint.name());
        boolean master = false;
        for (var device : circuit.devices(address)) {
            String position = cabs.stream().filter(c -> c.id().equals(device.id()))
                    .map(c -> " (" + c.location().position().toShortString() + ")").findFirst().orElse("");
            master |= device.selected();
            devices.add(
                    new CircuitPanelState.Device(
                            device.id(),
                            (receiverIds.contains(device.id()) ? names.getOrDefault(device.id(), device.label())
                                    : device.label()) + position,
                            device.bypassed(),
                            device.selected(),
                            false,
                            host != null && host.id().equals(device.id()),
                            receiverIds.contains(device.id()),
                            device.connected()));
        }
        var sources = manager.security().providers(address);
        int sourceIndex = 0;
        for (var source : sources)
            devices.add(
                    new CircuitPanelState.Device(
                            source.id(),
                            (sources.size() > 1 ? (++sourceIndex) + " " : "")
                                    + names.getOrDefault(source.id(), source.label()),
                            source.bypassed(),
                            false,
                            true,
                            false,
                            false,
                            true));
        var result = circuit.resolution(address);
        String status;
        if (result.emergency()) status = "紧急制动保持";
        else if (circuit.controlConflict(address)) status = "双主控冲突，请拔出一端钥匙";
        else if (circuit.protectionFault(address)) status = "保护计算故障 · 牵引封锁";
        else if (result.command().brake() > 0) status = "制动作用";
        else if (circuit.following(address)) status = "补机 · 跟随本务";
        else if (result.tractionBlocked() || circuit.tractionResetRequired()) status = "牵引封锁";
        else status = master ? "主控钥匙已插入" : "无主控钥匙";
        return new CircuitPanelState(
                true,
                circuit.tractionMode(address) == TrainCircuitSystem.TractionMode.LATTICE,
                master,
                result.emergency(),
                host != null,
                host != null && host.signalBand() == LkjData.LineDirection.UP,
                selection.label(),
                status,
                devices);
    }

    record SignalHostSelection(LkjMonitorHost host, String label) {}

    static SignalHostSelection selectSignalHost(
            List<LkjMonitorHost> hosts, List<UUID> boundHostIds) {
        boolean hasExplicitBinding = false;
        LkjMonitorHost selected = null;
        for (var boundId : boundHostIds) {
            if (boundId == null) continue;
            hasExplicitBinding = true;
            for (var host : hosts) {
                if (host.id().equals(boundId)) {
                    if (selected != null && !selected.id().equals(boundId))
                        return new SignalHostSelection(null, "请选择主机");
                    selected = host;
                }
            }
        }
        if (selected != null) return new SignalHostSelection(selected, shortHostId(selected.id()));
        if (hosts.isEmpty()) return new SignalHostSelection(null, "");
        if (hasExplicitBinding) return new SignalHostSelection(null, "绑定主机缺失");
        if (hosts.size() == 1) {
            var host = hosts.getFirst();
            return new SignalHostSelection(host, shortHostId(host.id()));
        }
        return new SignalHostSelection(null, "未绑定主机");
    }

    static LkjMonitorHost resolveSignalHost(List<LkjMonitorHost> hosts, List<UUID> boundHostIds) {
        return selectSignalHost(hosts, boundHostIds).host();
    }

    private List<LkjMonitorHost> bandHosts(CarriageDeviceManager manager) {
        var system = manager.getSystem(MonitorModule.DEVICE);
        if (system == null) return List.of();
        return system.hosts(location(manager).carriageId()).stream().filter(LkjMonitorHost::online).toList();
    }

    private SignalHostSelection signalHostSelection(CarriageDeviceManager manager, List<LkjMonitorHost> hosts) {
        var selectedBandHost = controller(manager).desk.bandHost;
        return selectSignalHost(hosts,
                selectedBandHost == null ? List.of() : List.of(selectedBandHost));
    }

    private void circuitAction(String action, int value) {
        var manager = manager();
        var unit = controller(manager);
        if (unit == null) return;
        if (action.startsWith("tcs_band_host:")) {
            for (var option : bandHosts(manager))
                if (action.equals("tcs_band_host:" + option.id())) unit.desk.bandHost = option.id();
            return;
        }
        if (action.startsWith("tcs_signal_band:")) {
            if (value != 0 && value != 1) return;
            var host = signalHostSelection(manager, bandHosts(manager)).host();
            if (host == null || !action.equals("tcs_signal_band:" + host.id())) return;
            host.signalBand(value == 1 ? LkjData.LineDirection.UP : LkjData.LineDirection.DOWN);
            manager.getSystem(MonitorModule.DEVICE).flush(host.id());
            return;
        }
        CircuitPanelActions.apply(
                manager.circuit(),
                manager.security(),
                location(manager),
                action,
                value);
    }

    @Override
    public boolean isStillValid(Player p) {
        if (!p.isAlive() || p != owner) return false;
        if (p.level().isClientSide) return true;
        if (installation == null || !installation.current(p, pos, entity)) return false;
        if (pos == null || (!controller && !observer && !Objects.equals(seat, DriverSeatAccess.current(p))))
            return false;
        Vec3 target;
        if (entity < 0) {
            if (!p.level().hasChunkAt(pos)
                    || !p.level().getBlockState(pos).is(controller ? MonitorModule.CONTROLLER.get() : CabModule.CAB.get())) return false;
            target = Vec3.atCenterOf(pos);
            var external = external();
            if (external != null)
                for (var carrier :
                        cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers.carriers(
                                external.getFirst()))
                    if (carrier.location(BlockPos.ZERO)
                            .carriageId()
                            .equals(external.getSecond().carriageId()))
                        target = carrier.worldPosition(pos);
        } else {
            var c = carriage();
            if (c == null || c.isRemoved() || c.getContraption() == null) return false;
            var block = c.getContraption().getBlocks().get(pos);
            if (block == null || !block.state().is(controller ? MonitorModule.CONTROLLER.get() : CabModule.CAB.get())) return false;
            target = c.toGlobalVector(Vec3.atCenterOf(pos), 1);
        }
        return p.distanceToSqr(target) <= CabScreenSync.START_SQUARED;
    }

    public static com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot inventorySlot(
            Player p, int i) {
        return new com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot(
                new net.minecraft.world.inventory.Slot(
                        p.getInventory(), i < 27 ? i + 9 : i - 27, 0, 0));
    }

    @Override
    public ModularUI createUI(Player p) {
        return cn.kycraft.kuayue.spi.ui.ClientUiHooks.create(
                this,
                p,
                () -> {
                    var root = new UIElement().setId("cab").layout(l -> l.width(512).height(300));
                    for (int i = 0; i < 36; i++) root.addChild(inventorySlot(p, i));
                    return ModularUI.of(UI.of(root, List.of(), s -> Size.of(512, 300)), p);
                });
    }

    void action(UUID device, String action, int value, long epoch, long request) {
        if (!requests.add(request) || !(owner instanceof ServerPlayer player) || !isStillValid(player)) return;
        if (observer) return;
        if (controller) {
            if (device != null || player.isSpectator()) return;
            if (action.equals("window_page")) {
                var unit = controller(manager());
                if (unit != null) unit.desk.apply(null, action, value);
            } else if (action.startsWith("tcs_")) circuitAction(action, value);
            return;
        }
        if (action.startsWith("window_")) {
            var cab = state();
            if (cab != null && (device == null || installed().stream().anyMatch(e -> e.id().equals(device))))
                cab.desk.apply(device, action, value);
            return;
        }
        if (device == null) {
            if (instrumentsOnly) return;
            if (action.equals("driver_key") && (value == 0 || value == 1)) {
                var car = manager();
                if (car != null) car.getOrCreateSystem(CabModule.DEVICE).key(player, deviceId(), value == 1);
                else if (entity < 0 && player.level().getBlockEntity(pos) instanceof CabBlockEntity be)
                    DriverKey.exchange(player, be.state, value == 1, false, be::setChanged);
                return;
            }
            if (action.matches("handle[0-3]")) {
                var car = manager();
                if (player.isSpectator()) return;
                int handle = action.charAt(6) - '0';
                if (car != null) car.getOrCreateSystem(CabModule.DEVICE).control(deviceId(), handle, value);
                else if (state() != null) state().control(handle, value);
                if (entity < 0 && owner.level().getBlockEntity(pos) instanceof CabBlockEntity be)
                    be.setChanged();
            }
            return;
        }
        var item = installed().stream().filter(e -> e.id().equals(device)).findFirst().orElse(null);
        if (item == null) return;
        var runtime = instrument(item);
        if (runtime == null) return;
        if (!runtime.acceptsEpoch(action, epoch)) {
            last = null;
            return;
        }
        if (!runtime.acceptsAction(action, value)) return;
        observe(item.id(), runtime);
        runtime.action(player, action, value);
        persist(item.id(), runtime);
    }

    private void persist(UUID id, InstrumentRuntime runtime) {
        var manager = manager();
        if (manager != null) {
            manager.getSystem(MonitorModule.DEVICE).flush(id);
            return;
        }
        var access = DeviceAccess.find(owner, pos, entity);
        if (access != null) {
            access.inventory().state(id, runtime.save());
            access.save().accept(access.inventory());
        }
    }

    private CabPackets.View snapshot(ServerPlayer player) {
        if (controller) {
            var unit = controller(manager());
            var circuit = circuitView();
            return new CabPackets.View(CabPackets.Controls.empty(), circuit, List.of(),
                    unit == null ? CabPresentation.EMPTY : unit.desk.view(java.util.Set.of(), circuit.devices().size()));
        }
        var items = new ArrayList<CabPackets.Instrument>();
        var present = new java.util.HashSet<UUID>();
        for (var item : installed()) {
            var runtime = instrument(item);
            if (runtime == null) continue;
            present.add(item.id());
            observe(item.id(), runtime);
            items.add(
                    new CabPackets.Instrument(
                            item.id(),
                            item.type().id(),
                            item.slot(),
                            runtime.epoch(),
                            runtime.snapshot(player),
                            runtime.status()));
        }
        for (var id : java.util.Set.copyOf(observed.keySet()))
            if (!present.contains(id)) {
                release(observed.remove(id));
            }
        var cab = state();
        var circuit = CircuitPanelState.disconnected();
        return new CabPackets.View(
                cab == null ? CabPackets.Controls.empty() : CabPackets.Controls.of(cab), circuit,
                items, cab == null ? CabPresentation.EMPTY : cab.desk.view(present, circuit.devices().size()));
    }

    /** Disconnect may precede the container close event. Releasing an empty roster is safe. */
    static void loggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && player.containerMenu instanceof ModularUIContainerMenu container
                && container.uiHolder instanceof CabMenu menu) menu.releaseObserver();
    }

    public static void closed(PlayerContainerEvent.Close event) {
        if (event.getContainer() instanceof ModularUIContainerMenu container
                && container.uiHolder instanceof CabMenu menu) menu.releaseObserver();
        if (event.getEntity() instanceof ServerPlayer p
                && event.getContainer() instanceof ModularUIContainerMenu m
                && m.uiHolder instanceof CabMenu menu
                && !menu.observer && !menu.controller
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
        var menu = current(p);
        if (menu == null) return;
        if (!menu.isStillValid(p)) {
            p.closeContainer();
            return;
        }
        var next = menu.snapshot(p);
        if (!next.equals(menu.last)) {
            menu.last = next;
            menu.view = next;
            PacketDistributor.sendToPlayer(p, new CabPackets.Snapshot(p.containerMenu.containerId, next));
        }
    }
}
