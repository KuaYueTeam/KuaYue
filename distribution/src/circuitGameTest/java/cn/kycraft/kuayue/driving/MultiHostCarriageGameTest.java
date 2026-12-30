package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.storage.WorkFiles;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu;
import com.mojang.authlib.GameProfile;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.entity.*;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.*;

import cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.drive.TrainDynamicsSystem;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.network.*;
import net.minecraft.network.protocol.*;
import net.minecraft.server.level.*;
import net.minecraft.server.network.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.util.*;

/**
 * Repeatable one-carriage/two-LKJ example. Two real hosts, three real display blocks and one
 * explicitly selected Create collector share an assembled carriage. Host A uses a 4 km/h route;
 * host B uses an 8 km/h route. Display C starts deliberately unbound.
 */
public final class MultiHostCarriageGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 1000)
    public static void twoHostsKeepTheirBindingsDataAuthorityAndProtection(GameTestHelper helper) {
        new Example(helper).run();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void monitorSystemRerouteUnobservedCarrierAndExplicitDetach(
            GameTestHelper helper) {
        var cars = new ArrayList<Carriage>();
        cars.add(new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
        cars.add(new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
        var train =
                new Train(UUID.randomUUID(), null, null, cars, List.of(4), true, 0);
        var manager = TrainDeviceManager.getManager(train);
        var carA = manager.carriages().get(0);
        var monitors = carA.getSystem(MonitorModule.DEVICE);

        UUID hostId = UUID.randomUUID();
        BlockPos pos = new BlockPos(1, 2, 3);
        var flushed = new java.util.concurrent.atomic.AtomicReference<CompoundTag>();
        var entry =
                new MountedCabDevices.Mounted(
                        hostId,
                        carA.id(),
                        pos,
                        null,
                        new CompoundTag(),
                        null,
                        0,
                        BuiltinDevices.HOST,
                        "LKJ主机",
                        carA.carriage(),
                        null,
                        CompoundTag::new,
                        flushed::set);
        monitors.reconcile(new MountedCabDevices.Observation(List.of(entry), false));
        var host = monitors.host(carA.id(), hostId);
        helper.assertTrue(host != null, "host should mount on external carrier observation");
        helper.assertTrue(
                carA.store().write().contains("Device/" + hostId),
                "device state should be stored");

        // Feed live speed so unintended detach() wipes sourceValid/speedTick -> INPUT_UNAVAILABLE.
        UUID probeId = UUID.randomUUID();
        var providerLoc = carA.location(BlockPos.ZERO);
        var emitter =
                carA.security()
                        .register(
                                providerLoc,
                                probeId,
                                new TrainSecuritySystem.Capability(
                                        "sensor",
                                        cn.kycraft.lattice.create.content.train.security
                                                        .TrainSignalProvider.Input
                                                ::unavailable));
        carA.security().selectProvider(providerLoc, probeId);
        emitter.emit(
                cn.kycraft.lattice.create.content.train.security.TrainInputEvents.SPEED,
                new cn.kycraft.lattice.create.content.train.security.TrainInputEvents.Speed(20.0),
                1);
        carA.security().sample(1);
        host.tick(1);
        helper.assertTrue(
                host.status() == LkjMonitorHost.Status.CURVE_UNAVAILABLE,
                "host should observe valid speed before reroute");

        // Reorder carriages [A, B] -> [B, A] in the same train (invokes MonitorDeviceSystem.rerouted).
        emitter.emit(
                cn.kycraft.lattice.create.content.train.security.TrainInputEvents.SPEED,
                new cn.kycraft.lattice.create.content.train.security.TrainInputEvents.Speed(20.0),
                2);
        carA.security().sample(2);
        Collections.reverse(train.carriages);
        manager.markConsistDirty();
        manager.remapConsistIfNeeded();
        helper.assertTrue(carA.index() == 1, "carA should reindex to 1");
        monitors.reconcile(new MountedCabDevices.Observation(List.of(entry), false));
        host.tick(2);
        helper.assertTrue(
                monitors.host(carA.id(), hostId) == host
                        && host.status() == LkjMonitorHost.Status.CURVE_UNAVAILABLE,
                "pure carriage reindex must relocate host without calling detach()");

        // Unloaded external carrier chunks (observed=false, empty) must preserve runtime and Store.
        monitors.reconcile(new MountedCabDevices.Observation(List.of(), false));
        helper.assertTrue(
                monitors.host(carA.id(), hostId) == host
                        && carA.store().write().contains("Device/" + hostId),
                "unloaded external carrier chunks must not erase live host or Store");

        // Explicit detach (onRemove / onSneakWrenched) must flush latest state even after suspended.
        host.state().settings.set(LkjSettings.Field.DRIVER, "777");
        monitors.suspended();
        var loc = carA.location(pos);
        monitors.detachDevice(loc, hostId);
        helper.assertTrue(
                flushed.get() != null
                        && "777"
                                .equals(
                                        new LkjMonitorHost(hostId, flushed.get())
                                                .state()
                                                .settings
                                                .get(LkjSettings.Field.DRIVER)),
                "detachDevice must flush latest runtime state even after suspended()");
        helper.assertTrue(
                monitors.host(carA.id(), hostId) == null
                        && !carA.store().write().contains("Device/" + hostId),
                "detachDevice must release runtime and clean Store");
        monitors.detachDevice(loc, hostId);
        helper.succeed();
    }

    private static final class Example {
        final GameTestHelper h;
        final ServerLevel level;
        final BlockPos start;
        final Set<ChunkPos> chunks = new HashSet<>();
        final List<String> checks = new ArrayList<>();
        GpsReceiver.Reading gps;
        final List<LkjHostEvents.Result> wrongHostResults = new ArrayList<>();
        final List<LkjHostEvents.Result> faultyDisplayResults = new ArrayList<>();
        final Map<Integer, List<LkjHostEvents.Result>> operationResults = new HashMap<>();
        final Map<Integer, LkjHostEvents.Action> requestedActions = new HashMap<>();
        UUID healthyBatchBeforeFault;
        double healthyPositionBeforeFault;
        final ServerPlayer[] observers = new ServerPlayer[3];
        final CabMenu[] menus = new CabMenu[3];
        final LkjMonitorHost[] hosts = new LkjMonitorHost[2];
        List<MountedCabDevices.Mounted> displays, equipment;
        StationBlockEntity station;
        Train train;
        CarriageContraptionEntity entity;
        TrainDeviceManager manager;
        MonitorDeviceSystem monitors;
        WorkFiles[] loadedFiles;

        Example(GameTestHelper helper) {
            h = helper;
            level = helper.getLevel();
            var origin = helper.absolutePos(BlockPos.ZERO);
            start =
                    new BlockPos(
                            Math.floorMod(origin.getX(), 160) * 64 + 1100,
                            104,
                            Math.floorMod(origin.getZ(), 160) * 128 + 1100);
        }

        void run() {
            for (int x = -60; x <= 60; x++) {
                var rail = start.east(x).below();
                var chunk = new ChunkPos(rail);
                if (level.setChunkForced(chunk.x, chunk.z, true)) chunks.add(chunk);
                level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(
                        rail,
                        AllBlocks.TRACK
                                .getDefaultState()
                                .setValue(TrackBlock.SHAPE, TrackShape.XO));
            }
            h.startSequence()
                    .thenIdle(40)
                    .thenExecute(this::station)
                    .thenIdle(65)
                    .thenExecute(this::assemble)
                    .thenIdle(45)
                    .thenExecute(this::discoverAndBind)
                    .thenIdle(4)
                    .thenExecute(() -> {
                        checkGps();
                        for (int i = -5; i <= 5; i++)
                            level.setBlockAndUpdate(start.east(i).above(6), Blocks.STONE.defaultBlockState());
                        gps = null;
                    })
                    .thenIdle(4)
                    .thenExecute(() -> {
                        check(gps != null && gps.forward() == null && gps.reverse() == null,
                                "no stale positions under cover");
                        for (int i = -5; i <= 5; i++) level.removeBlock(start.east(i).above(6), false);
                    })
                    .thenIdle(4)
                    .thenExecute(this::checkGps)
                    .thenExecute(() -> manager.security().minimumSources(displays.getFirst().location(), 2))
                    .thenIdle(4)
                    .thenExecute(() -> {
                        check(hosts[0].input().speedKph().isPresent() && hosts[1].input().speedKph().isPresent(),
                                "Create and Lattice boards agree on the same motion frame");
                        bypassCollector(true);
                    })
                    .thenIdle(4)
                    .thenExecute(this::downloadAndRestart)
                    .thenIdle(4)
                    .thenExecute(() -> manager.security().minimumSources(displays.getFirst().location(), 1))
                    .thenIdle(4)
                    .thenExecute(() -> {
                        check(hosts[0].input().speedKph().isPresent() && hosts[1].input().speedKph().isPresent(),
                                "remaining board recovers automatically when one vote suffices");
                        bypassCollector(false);
                    })
                    .thenIdle(4)
                    .thenExecute(this::initialize)
                    .thenIdle(4)
                    .thenExecute(this::settings)
                    .thenIdle(4)
                    .thenExecute(this::startHosts)
                    .thenIdle(4)
                    .thenExecute(this::checkIndependenceAndRejectWrongHost)
                    .thenIdle(4)
                    .thenExecute(this::bindAndTurnThirdDisplaySideways)
                    .thenIdle(6)
                    .thenExecute(this::checkLocalDisplayFaultAndRejectRequests)
                    .thenIdle(6)
                    .thenExecute(this::checkLocalFaultRequestsDidNotRestartHost)
                    .thenExecute(this::checkRejectedAndDrive)
                    .thenWaitUntil(
                            () ->
                                    h.assertTrue(
                                            hosts[0].output().minimumBrake() == 1
                                                    && hosts[1].output()
                                                            .equals(LkjMonitorHost.CLEAR),
                                            "Waiting for stricter host A at actual moving speed"))
                    .thenExecute(this::stricterHostStopsPower)
                    .thenWaitUntil(
                            () ->
                                    h.assertTrue(
                                            hosts[1].output().minimumBrake() == 1,
                                            "Waiting for host B protection after bypassing A"))
                    .thenExecute(this::bothConstraintsAndRemoval)
                    .thenWaitUntil(
                            () ->
                                    h.assertTrue(
                                            Math.abs(train.speed) < 1e-7,
                                            "Waiting for real carriage to stop"))
                    .thenExecute(this::checkSurvivorAndPersistence)
                    .thenExecute(this::cleanup)
                    .thenSucceed();
        }

        void check(boolean condition, String message) {
            h.assertTrue(condition, message);
            checks.add(message);
            System.out.println("LKJ_MULTI_HOST PASS " + message);
        }

        void station() {
            var pos = start.south(2);
            level.setBlockAndUpdate(pos, AllBlocks.TRACK_STATION.getDefaultState());
            station = (StationBlockEntity) level.getBlockEntity(pos);
            var tag = new CompoundTag();
            station.edgePoint.write(tag, level.registryAccess(), false);
            tag.put("TargetTrack", NbtUtils.writeBlockPos(start.below().subtract(pos)));
            tag.putBoolean("TargetDirection", true);
            station.edgePoint.read(tag, level.registryAccess(), false);
        }

        void checkGps() {
            check(gps != null && gps.forward() != null && gps.reverse() != null,
                    "a mounted GPS receiver reports both reference axles under open sky");
            var bogey = train.carriages.getFirst().bogeys.getFirst();
            var contact = bogey.leading();
            var point = contact.edge.getPosition(null, contact.position / contact.edge.getLength());
            check(gps.forward().dimension().equals(level.dimension().location().toString())
                            && gps.forward().point().distanceTo(point) < 1e-5
                            && !gps.reverse().point().equals(gps.forward().point()),
                    "GPS reports rail coordinates for the selected end on a separate carriage message");
        }

        void assemble() {
            check(station.enterAssemblyMode(null), "station enters assembly mode");
            var direction = station.getAssemblyDirection();
            var bogey = start.relative(direction);
            level.setBlockAndUpdate(
                    bogey,
                    AllBlocks.SMALL_BOGEY
                            .getDefaultState()
                            .setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.X));
            level.setBlockAndUpdate(
                    bogey.above(),
                    AllBlocks.TRAIN_CONTROLS
                            .getDefaultState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, direction));
            var cab = bogey.above().relative(direction);
            for (int z = -1; z <= 1; z++)
                level.setBlockAndUpdate(
                        cab.south(z),
                        CabModule.CAB
                                .get()
                                .defaultBlockState()
                                .setValue(CabBlock.FACING, direction));
            level.setBlockAndUpdate(
                    bogey.above().north(), MonitorModule.HOST.get().defaultBlockState());
            level.setBlockAndUpdate(
                    bogey.above().south(), MonitorModule.HOST.get().defaultBlockState());
            level.setBlockAndUpdate(
                    bogey.above().relative(direction.getOpposite()),
                    MonitorModule.CREATE_BOX.get().defaultBlockState());
            var unit = MonitorModule.CONTROLLER.get();
            var control = bogey.above().relative(direction.getOpposite()).south();
            level.setBlockAndUpdate(control, unit.defaultBlockState());
            unit.setPlacedBy(level, control, level.getBlockState(control), null, unit.asItem().getDefaultInstance());
            var second = bogey.above().relative(direction.getOpposite()).north();
            var receiver = bogey.above(2);
            level.setBlockAndUpdate(receiver, MonitorModule.GPS.get().defaultBlockState());
            ((DeviceContainerEntity) level.getBlockEntity(receiver)).devices()
                    .insert(0, MonitorModule.GPS_BOARD.toStack());
            level.setBlockAndUpdate(second, MonitorModule.LATTICE_BOX.get().defaultBlockState());
            ((DeviceContainerEntity) level.getBlockEntity(second)).devices()
                    .insert(0, MonitorModule.LATTICE_BOARD.toStack());
            for (int z = -1; z <= 1; z++)
                ((DeviceContainerEntity) level.getBlockEntity(cab.south(z)))
                        .devices()
                        .insert(0, MonitorModule.LKJ_DISPLAY.toStack());
            ((DeviceContainerEntity) level.getBlockEntity(bogey.above().north()))
                    .devices()
                    .insert(0, MonitorModule.HOST_BOARD.toStack());
            ((DeviceContainerEntity) level.getBlockEntity(bogey.above().south()))
                    .devices()
                    .insert(0, MonitorModule.HOST_BOARD.toStack());
            ((DeviceContainerEntity)
                            level.getBlockEntity(bogey.above().relative(direction.getOpposite())))
                    .devices()
                    .insert(0, MonitorModule.CREATE_BOARD.toStack());
            level.addFreshEntity(
                    new SuperGlueEntity(
                            level,
                            new AABB(
                                    Vec3.atLowerCornerOf(bogey.offset(-3, 0, -2)),
                                    Vec3.atLowerCornerOf(bogey.offset(4, 3, 3)))));
            station.assemble(UUID.randomUUID());
            station.exitAssemblyMode();
        }

        void discoverAndBind() {
            train = station.getStation().getPresentTrain();
            check(
                    train != null && train.carriages.size() == 1,
                    "one real Create carriage assembled");
            manager = TrainDeviceManager.getManager(train);
            monitors = manager.carriages().getFirst().getSystem(MonitorModule.DEVICE);
            var mounted = MountedCabDevices.observe(manager.carriages().getFirst(), level).mounted();
            var receiver = mounted.stream().filter(m -> m.type() == BuiltinDevices.GPS).findFirst().orElseThrow();
            displays =
                    mounted.stream()
                            .filter(m -> m.type() == BuiltinDevices.LKJ_DISPLAY)
                            .sorted(Comparator.comparingLong(m -> m.localPos().asLong()))
                            .toList();
            equipment =
                    mounted.stream()
                            .filter(m -> m.type() == BuiltinDevices.HOST)
                            .sorted(Comparator.comparingLong(m -> m.localPos().asLong()))
                            .toList();
            check(
                    displays.size() == 3
                            && equipment.size() == 2
                            && monitors.collectors().size() == 2,
                    "three physical displays, two hosts and two collectors discovered without"
                            + " menus");
            var collectorRuntime = monitors.device(monitors.collectors().getFirst().id());
            check(
                    collectorRuntime.status().lamp() == DeviceRuntime.Lamp.ACTIVE,
                    "actual Create collector publishes an active board lamp without an open menu");
            entity = displays.getFirst().entity();
            check(entity != null, "equipment belongs to an actual carriage entity");
            for (int i = 0; i < 2; i++)
                hosts[i] = monitors.host(equipment.get(i).carriageId(), equipment.get(i).id());
            check(
                    hosts[0] != null && hosts[1] != null && !hosts[0].id().equals(hosts[1].id()),
                    "two distinct host identities in the same carriage");
            check(manager.security().providers(displays.getFirst().location()).size() == 2
                            && hosts[0].input().speedKph().isPresent() && hosts[1].input().speedKph().isPresent(),
                    "both hosts receive carriage input without panel selection");
            for (int i = 0; i < 3; i++) {
                observers[i] = observer("LKJExample" + i, displays.get(i));
                menus[i] = (CabMenu) ((ModularUIContainerMenu) observers[i].containerMenu).uiHolder;
                poll(i);
                check(
                        displayState(i).displayHostId == null && !displayState(i).display.ready(),
                        "display " + i + " does not choose the first of multiple hosts");
            }
            menus[0].action(
                    displays.get(0).id(),
                    "lkj_bind:" + hosts[0].id(),
                    0,
                    displayState(0).session.epoch,
                    cn.kycraft.lattice.core.ui.SharedAttachment.requestKey());
            menus[1].action(
                    displays.get(1).id(),
                    "lkj_bind:" + hosts[1].id(),
                    0,
                    displayState(1).session.epoch,
                    cn.kycraft.lattice.core.ui.SharedAttachment.requestKey());
            check(
                    hosts[0].id().equals(displayState(0).displayHostId)
                            && hosts[1].id().equals(displayState(1).displayHostId),
                    "display menus explicitly bind different hosts");
            poll(2);
            check(
                    displayState(2).displayHostId == null,
                    "unbound display remains unbound after other displays select hosts");
            for (int i = 0; i < 2; i++) {
                final int display = i;
                operationResults.put(i, new ArrayList<>());
                var endpoint =
                        manager.security()
                                .register(
                                        displays.get(i).location(),
                                        displays.get(i).id(),
                                        TrainSecuritySystem.Capability.endpoint(
                                                "startup result observer"));
                if (i == 0) endpoint.subscribe(GpsReceiver.POSITION, receiver.id(), m -> gps = m.payload());
                endpoint.subscribe(
                        LkjHostEvents.RESULT,
                        hosts[i].id(),
                        message -> {
                            var result = message.payload();
                            if (!result.displayId().equals(displays.get(display).id())) return;
                            operationResults.get(display).add(result);
                            System.out.println(
                                    "LKJ_MULTI_HOST RESULT display="
                                            + display
                                            + " action="
                                            + requestedActions.get(display)
                                            + " accepted="
                                            + result.accepted()
                                            + " reason="
                                            + result.reason()
                                            + " positioned="
                                            + hosts[display].runtime().positioned()
                                            + " authority="
                                            + hosts[display].authorizedDisplayId()
                                            + " selectedCab="
                                            + manager.circuit()
                                                    .selectedCab(displays.get(display).location()));
                        });
            }
            // START captures the actual selected cab's placement. Select it while still stopped,
            // before requesting alignment; traction handles remain untouched until the drive stage.
            observers[0].getInventory().add(CabModule.KEY.toStack());
            var keys = manager.carriages().getFirst().getSystem(CabModule.DEVICE);
            check(keys.control(controlId(1), 0, 7) && keys.state(controlId(1)).power == 7,
                    "unkeyed desk accepts a local handle movement");
            var location = displays.getFirst().location();
            var controller = monitors.controller(location.carriageId());
            check(controller != null, "physical controller mounted on this car");
            controller.updateInputs(level.getGameTime());
            check(manager.circuit().selectedCab(displays.getFirst().location()).isEmpty(),
                    "moving an unkeyed handle cannot take control");
            keys.key(observers[0], controlId(0), true);
            observers[1].getInventory().add(CabModule.KEY.toStack());
            keys.key(observers[1], controlId(1), true);
            check(keys.state(controlId(0)).keyed() && !keys.state(controlId(1)).keyed()
                    && observers[1].getInventory().contains(CabModule.KEY.toStack()), "second key stays with driver");
            check(manager.circuit().selectedCab(location).isEmpty(),
                    "inserting a key does not bypass controller arbitration");
            controller.updateInputs(level.getGameTime());
            check(manager.circuit().selectedCab(location).orElseThrow().id().equals(controlId(0)),
                    "controller selects the keyed desk even with opposite handle in P7");
            keys.key(observers[0], controlId(0), false);
            controller.updateInputs(level.getGameTime());
            check(manager.circuit().selectedCab(location).isEmpty(),
                    "controller releases the desk on key withdrawal");
            keys.key(observers[1], controlId(1), true);
            controller.updateInputs(level.getGameTime());
            check(manager.circuit().selectedCab(location).orElseThrow().id().equals(controlId(1)),
                    "controller follows the key to the opposite physical desk");
            var unit = mounted.stream().filter(m -> m.type() == BuiltinDevices.CONTROLLER)
                    .findFirst().orElseThrow();
            var fitter = cn.kycraft.kuayue.GameTestPlayers.player(h, "ControllerTest", start);
            // Driver controls were available in adventure mode before moving into the settings layer.
            fitter.setGameMode(net.minecraft.world.level.GameType.ADVENTURE);
            fitter.setPos(entity.toGlobalVector(Vec3.atCenterOf(unit.localPos()), 1).add(0, 0, 2));
            EquipmentMenu.open(fitter, unit.localPos(), entity.getId());
            try {
                var panel = (EquipmentContainer) fitter.containerMenu;
                CabMenu.tick(new PlayerTickEvent.Post(fitter));
                var circuit = panel.controllerView().circuit();
                check(circuit.connected() && circuit.offersHostChoice() && !circuit.hasSignalBand(),
                        "two receivers require an explicit carrier target");
                for (var host : hosts) {
                    var rows = circuit.devices().stream().filter(d -> d.id().equals(host.id())).toList();
                    check(rows.size() == 1 && rows.getFirst().host() && rows.getFirst().connected(),
                            "a physical LKJ must have just one row for bypass and carrier selection");
                }
                var selected = hosts[1].id();
                CabMenu.current(fitter).action(null, "tcs_band_host:" + selected, 1, 0, 1);
                CabMenu.tick(new PlayerTickEvent.Post(fitter));
                var updated = panel.controllerView().circuit();
                check(updated.devices().stream().filter(CircuitPanelState.Device::bandTarget)
                                .map(CircuitPanelState.Device::id).toList().equals(List.of(selected))
                                && updated.signalBandHost().equals(CircuitPanelState.shortHostId(selected)),
                        "the carrier selector and the actual rack slot identify the same device");
            } finally {
                fitter.closeContainer();
            }
            monitors.detachDevice(unit.location(), unit.id());
            check(manager.circuit().selectedCab(location).isEmpty()
                            && manager.circuit().cabPlacements(location).isEmpty(),
                    "disconnecting the controller removes its selection and all its TCS ports");
            check(keys.control(controlId(1), 0, 3) && keys.state(controlId(1)).power == 3
                            && manager.circuit().selectedCab(location).isEmpty(),
                    "keyed desk without a controller stores local position only");
            monitors.reconcile(new MountedCabDevices.Observation(mounted, true));
            controller = monitors.controller(location.carriageId());
            check(controller != null, "controller reconnected");
            controller.updateInputs(level.getGameTime());
            check(manager.circuit().selectedCab(location).orElseThrow().id().equals(controlId(1)),
                    "reconnected controller samples current key");
            keys.key(observers[1], controlId(1), false);
            keys.key(observers[0], controlId(0), true);
            controller.updateInputs(level.getGameTime());
            check(manager.circuit().selectedCab(location).orElseThrow().id().equals(controlId(0)),
                    "actual main cab selected before host startup");
        }

        void bypassCollector(boolean bypass) {
            manager.security().setBypassed(displays.getFirst().location(),
                    monitors.collectors().getFirst().id(), bypass);
        }

        void downloadAndRestart() {
            check(hosts[0].input().speedKph().isEmpty() && !hosts[0].stoppedForMaintenance(),
                    "bypass must not provide a standstill pulse");
            var display = (LkjInstrument) monitors.device(displays.getFirst().id());
            display.openMaintenance(observers[0]);
            check(displayState(0).session.maintenance.active(),
                    "stationary Create train can service files without a speed pulse");
            display.action(observers[0], "cancel", 0);
            check(!displayState(0).session.maintenance.active(), "file service closes normally");
            try {
                loadedFiles = new WorkFiles[] {routeFiles(1, 4, 100), routeFiles(2, 8, 200)};
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            for (int i = 0; i < 2; i++) {
                check(
                        displayState(i).display.ready(),
                        "bound display " + i + " receives typed state");
                var decoded = LkjDataCodec.load(loadedFiles[i]);
                check(decoded.valid(), "example batch " + i + " independently decodes");
                var route = decoded.data().routes().getFirst();
                check(
                        route.stations().getFirst().at() == 0
                                && route.stations().getFirst().alignmentAt() == (i + 1) * 100
                                && route.limits().getFirst().kmh() == (i + 1) * 4,
                        "compiled batch " + i + " preserves distinct alignment and speed limit");
                for (var entry : loadedFiles[i].list()) hosts[i].fileArea().put(entry);
                hosts[i].filesChanged();
                request(i, LkjHostEvents.Action.RESTART, List.of());
            }
        }

        void initialize() {
            for (int i = 0; i < 2; i++) {
                accepted(i, LkjHostEvents.Action.RESTART);
                check(hosts[i].filesValid(), "host " + i + " loads its own file area");
                var instrument = (LkjInstrument) monitors.device(displays.get(i).id());
                var panels = instrument.state().session.panels;
                instrument.action(observers[i], "settings", 0);
                instrument.action(observers[i], "activate", 22);
                instrument.action(observers[i], "confirm", 0);
                check(panels.page() == LkjPanels.Page.MAINTENANCE
                                && panels.view().values().equals(hosts[i].maintenanceFields()),
                        "maintenance opens with host " + i + " ratings before any query");
                instrument.action(observers[i], "confirm", 0);
                instrument.action(observers[i], "panel_focus", LkjPerformance.MODE);
                instrument.action(observers[i], "1", 0);
                check(panels.view().values().get(LkjPerformance.MODE).equals("1")
                                && hosts[i].maintenanceFields().get(LkjPerformance.MODE).equals("0"),
                        "editing a draft leaves host " + i + " in automatic mode");
                instrument.action(observers[i], "cancel", 0);
                instrument.action(observers[i], "cancel", 0);
                instrument.action(observers[i], "query", 0);
                instrument.action(observers[i], "5", 0);
                check(panels.page() == LkjPanels.Page.MAINTENANCE_QUERY
                                && panels.view().values().equals(hosts[i].maintenanceFields()),
                        "query shows live host " + i + " data after cancelling a draft");
                instrument.action(observers[i], "cancel", 0);
            }
        }

        void settings() {
            for (int i = 0; i < 2; i++)
                request(i, LkjHostEvents.Action.SETTINGS, parameters(i + 1).values());
        }

        void startHosts() {
            for (int i = 0; i < 2; i++) {
                accepted(i, LkjHostEvents.Action.SETTINGS);
                check(
                        !hosts[i].runtime().positioned(),
                        "host " + i + " settings do not substitute for start alignment");
                request(i, LkjHostEvents.Action.START, List.of());
            }
        }

        void checkIndependenceAndRejectWrongHost() {
            for (int i = 0; i < 2; i++) {
                accepted(i, LkjHostEvents.Action.START);
                check(
                        hosts[i].authorizedDisplayId().equals(displays.get(i).id()),
                        "host " + i + " owns only its explicitly bound display authority");
                check(
                        displayState(i).display.status().hostId().equals(hosts[i].id()),
                        "same-type state subscription " + i + " stays source-filtered");
                check(
                        displayState(i)
                                .display
                                .settings()
                                .get(LkjSettings.Field.DRIVER)
                                .equals(i == 0 ? "111" : "222"),
                        "display " + i + " shows only its host parameters");
                check(
                        hosts[i].runtime().position() == (i + 1) * 100,
                        "host "
                                + i
                                + " retains its independent alignment coordinate; position="
                                + hosts[i].runtime().position()
                                + ", actual train speed="
                                + train.speed
                                + ", input km/h="
                                + hosts[i].input().speedKph());
                check(
                        !displayState(i).display.route().features().isEmpty(),
                        "display " + i + " receives its host route layers");
                check(
                        displayState(i).display.route().trainLengthMeters() == (i == 0 ? 11 : 22),
                        "display " + i + " receives only its host settings train length");
            }
            check(
                    !hosts[0].runtime()
                            .data()
                            .batchId()
                            .equals(hosts[1].runtime().data().batchId()),
                    "two independently compiled batches coexist");
            check(
                    hosts[0].runtime().trainLength() == 11
                            && hosts[1].runtime().trainLength() == 22,
                    "settings lengths do not overwrite each other");
            var port =
                    manager.security()
                            .register(
                                    displays.get(0).location(),
                                    displays.get(0).id(),
                                    TrainSecuritySystem.Capability.endpoint("example observer"));
            port.subscribe(
                    LkjHostEvents.RESULT, hosts[1].id(), m -> wrongHostResults.add(m.payload()));
            port.emit(
                    LkjHostEvents.REQUEST,
                    new LkjHostEvents.Request(
                            UUID.randomUUID(),
                            hosts[1].id(),
                            LkjHostEvents.Action.SETTINGS,
                            parameters(1).values(),
                            0),
                    level.getGameTime());
        }

        void bindAndTurnThirdDisplaySideways() {
            menus[2].action(
                    displays.get(2).id(),
                    "lkj_bind:" + hosts[0].id(),
                    0,
                    displayState(2).session.epoch,
                    cn.kycraft.lattice.core.ui.SharedAttachment.requestKey());
            poll(2);
            check(
                    hosts[0].id().equals(displayState(2).displayHostId),
                    "third physical display explicitly binds host A");
            var endpoint =
                    manager.security()
                            .register(
                                    displays.get(2).location(),
                                    displays.get(2).id(),
                                    TrainSecuritySystem.Capability.endpoint(
                                            "local fault observer"));
            endpoint.subscribe(
                    LkjHostEvents.RESULT,
                    hosts[0].id(),
                    m -> faultyDisplayResults.add(m.payload()));
            var pos = displays.get(2).localPos();
            var block = entity.getContraption().getBlocks().get(pos);
            var sideways =
                    block.state()
                            .setValue(
                                    CabBlock.FACING,
                                    block.state().getValue(CabBlock.FACING).getClockWise());
            entity.getContraption()
                    .getBlocks()
                    .put(
                            pos,
                            new net.minecraft.world.level.levelgen.structure.templatesystem
                                    .StructureTemplate.StructureBlockInfo(
                                    pos, sideways, block.nbt()));
            healthyBatchBeforeFault = hosts[0].runtime().data().batchId();
            healthyPositionBeforeFault = hosts[0].runtime().position();
        }

        void checkLocalDisplayFaultAndRejectRequests() {
            for (int i = 0; i < 3; i++) poll(i);
            check(
                    "控制台方向错误".equals(hosts[0].deviceError(displays.get(2).id())),
                    "actual sideways CabBlock faults only its device identity");
            check(
                    "控制台方向错误".equals(displayState(2).display.route().inputError()),
                    "only third display receives the local input error");
            for (int i = 0; i < 2; i++) {
                check(
                        displayState(i).display.route().inputError().isEmpty(),
                        "healthy display " + i + " remains clear during another screen fault");
                check(
                        hosts[i].runtime().positioned()
                                && hosts[i].authorizedDisplayId().equals(displays.get(i).id()),
                        "host "
                                + i
                                + " retains running alignment and authority during local display"
                                + " fault");
            }
            request(2, LkjHostEvents.Action.START, List.of());
            request(2, LkjHostEvents.Action.RESTART, List.of());
        }

        void checkLocalFaultRequestsDidNotRestartHost() {
            check(
                    faultyDisplayResults.size() == 2
                            && faultyDisplayResults.stream()
                                    .allMatch(r -> !r.accepted() && r.reason().equals("控制台方向错误")),
                    "faulty physical display START and RESTART both receive the precise local"
                        + " rejection");
            check(
                    hosts[0].runtime().positioned()
                            && hosts[0].runtime().position() == healthyPositionBeforeFault
                            && hosts[0].runtime().data().batchId().equals(healthyBatchBeforeFault),
                    "faulty screen cannot restart, reposition or replace healthy host data");
            check(
                    hosts[0].state().settings.get(LkjSettings.Field.DRIVER).equals("111")
                            && hosts[1].state()
                                    .settings
                                    .get(LkjSettings.Field.DRIVER)
                                    .equals("222"),
                    "local fault leaves both host settings intact");
        }

        void checkRejectedAndDrive() {
            check(
                    wrongHostResults.size() == 1 && !wrongHostResults.getFirst().accepted(),
                    "display A cannot change host B through a same-carriage request");
            check(
                    hosts[1].state().settings.get(LkjSettings.Field.DRIVER).equals("222"),
                    "rejected cross-host request leaves host B parameters intact");
            check(
                    hosts[0].authorizedDisplayId().equals(displays.get(0).id())
                            && hosts[1].authorizedDisplayId().equals(displays.get(1).id()),
                    "independent operation authorities survive rejected requests");
            // On level track the LKJ unloads traction before the service threshold.
            // A descending vehicle can still accelerate while coasting. Feed only the
            // dynamics model, leaving the speed probe and both LKJ inputs unmodified.
            manager.carriages().getFirst().reportDynamics(new TrainDynamicsSystem.CarEquipment(
                    40_000, List.of(new TrainDynamicsSystem.Axle(80_000, 120_000)), 0, 400, -30));
            check(manager.circuit().selectedCab(displays.get(0).location()).orElseThrow().id().equals(controlId(0)),
                    "cab retains its key and ignores the unkeyed desk");
            var cabs = manager.carriages().getFirst().getSystem(CabModule.DEVICE);
            cabs.control(controlId(0), 1, 0);
            cabs.control(controlId(0), 0, 8);
        }

        void stricterHostStopsPower() {
            check(
                    "控制台方向错误".equals(hosts[0].deviceError(displays.get(2).id())),
                    "healthy hosts continue real moving protection while third display stays"
                        + " faulty");
            var result = manager.circuit().resolution(displays.get(0).location());
            check(
                    train.speed != 0 && hosts[0].input().speedKph().orElse(0) > 4,
                    "stricter host reacts to actual train speed, not synthetic handle input");
            check(!hosts[0].fileMaintenanceError().isEmpty(), "in-motion file service denied");
            check(
                    result.tractionBlocked()
                            && result.command().brakeD() == 1
                            && result.activeMonitors().contains(hosts[0].id()),
                    "TCS applies stricter host A while host B remains clear");
            manager.circuit().setBypassed(equipment.get(0).location(), hosts[0].id(), true);
        }

        void bothConstraintsAndRemoval() {
            var scope = displays.get(0).location();
            var circuit = manager.circuit();
            check(
                    hosts[0].output().minimumBrake() == 1 && hosts[1].output().minimumBrake() == 1,
                    "both hosts independently request braking at the higher actual speed");
            circuit.setBypassed(scope, hosts[0].id(), false);
            circuit.resolve();
            check(
                    circuit.resolution(scope)
                                    .activeMonitors()
                                    .containsAll(List.of(hosts[0].id(), hosts[1].id()))
                            && circuit.resolution(scope).command().brakeD() == 1,
                    "one carriage TCS combines both host constraints without choosing a host");
            circuit.setBypassed(scope, hosts[0].id(), true);
            circuit.resolve();
            check(
                    circuit.resolution(scope).activeMonitors().contains(hosts[1].id())
                            && !circuit.resolution(scope).activeMonitors().contains(hosts[0].id())
                            && circuit.resolution(scope).command().brakeD() == 1,
                    "bypassing host A cannot release host B braking");
            for (int i = 0; i < 2; i++) {
                var restored = new LkjMonitorHost(hosts[i].id(), hosts[i].save());
                check(
                        restored.filesValid()
                                && restored.runtime().positioned()
                                && restored.authorizedDisplayId().equals(displays.get(i).id()),
                        "host " + i + " independently saves files, aligned runtime and authority");
                check(
                        restored.runtime()
                                .data()
                                .batchId()
                                .equals(hosts[i].runtime().data().batchId()),
                        "host " + i + " restores its own batch");
            }
            var bBytes = hosts[1].fileArea().read("2KDATA.DAT").orElseThrow().bytes();
            entity.getContraption().getBlocks().remove(equipment.get(0).localPos());
            monitors.removeDevice(equipment.get(0).location(), hosts[0].id());
            circuit.resolve();
            check(
                    !hosts[0].online()
                            && hosts[1].online()
                            && monitors.hosts(scope.carriageId()).size() == 1,
                    "physical host A removal leaves host B online");
            check(
                    circuit.resolution(scope).activeMonitors().contains(hosts[1].id())
                            && circuit.resolution(scope).command().brakeD() == 1,
                    "host A removal cannot withdraw host B active constraint");
            check(
                    Arrays.equals(
                            bBytes, hosts[1].fileArea().read("2KDATA.DAT").orElseThrow().bytes()),
                    "removing host A does not modify host B file bytes");
            var cabs = manager.carriages().getFirst().getSystem(CabModule.DEVICE);
            cabs.control(controlId(0), 0, 0);
            cabs.control(controlId(0), 3, 8);
        }

        void checkSurvivorAndPersistence() {
            poll(1);
            check(
                    hosts[1].runtime().positioned()
                            && hosts[1].authorizedDisplayId().equals(displays.get(1).id()),
                    "surviving host preserves position and operation authority after several real"
                            + " ticks");
            check(
                    displayState(1).display.ready()
                            && displayState(1).display.status().hostId().equals(hosts[1].id()),
                    "host B display subscription remains active after removing A");
            var saved =
                    ((CarriageDeviceState) train.carriages.getFirst()).lattice$deviceState().write();
            check(
                    !saved.contains("Device/" + hosts[0].id())
                            && saved.contains("Device/" + hosts[1].id()),
                    "physical carriage persistence removes only the unloaded host");
            System.out.println(
                    "LKJ_MULTI_HOST checks="
                            + checks.size()
                            + " carriage="
                            + equipment.get(0).carriageId()
                            + " hosts="
                            + hosts[0].id()
                            + ","
                            + hosts[1].id());
            checks.forEach(line -> System.out.println("LKJ_MULTI_HOST PASS " + line));
        }

        void accepted(int display, LkjHostEvents.Action action) {
            var results = operationResults.get(display);
            check(
                    requestedActions.get(display) == action && results.size() == 1,
                    "display "
                            + display
                            + " received exactly one "
                            + action
                            + " result: "
                            + results);
            check(
                    results.getFirst().accepted(),
                    "display "
                            + display
                            + " "
                            + action
                            + " accepted: "
                            + results.getFirst().reason());
        }

        void request(int display, LkjHostEvents.Action action, List<String> values) {
            requestedActions.put(display, action);
            if (operationResults.containsKey(display)) operationResults.get(display).clear();
            displayState(display).display.request(action, 0, values, level.getGameTime());
        }

        LkjDisplayState displayState(int index) {
            return ((LkjInstrument) monitors.device(displays.get(index).id())).state();
        }

        UUID controlId(int index) {
            return MountedCabDevices.identity(entity, displays.get(index).localPos());
        }

        void poll(int display) {
            CabMenu.tick(new PlayerTickEvent.Post(observers[display]));
        }

        ServerPlayer observer(String name, MountedCabDevices.Mounted display) {
            var player =
                    new ServerPlayer(
                            level.getServer(),
                            level,
                            new GameProfile(UUID.randomUUID(), name),
                            ClientInformation.createDefault());
            player.connection =
                    new ServerGamePacketListenerImpl(
                            level.getServer(),
                            new Connection(PacketFlow.SERVERBOUND),
                            player,
                            CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
                        @Override
                        public void send(Packet<?> packet) {}

                        @Override
                        public void send(Packet<?> packet, PacketSendListener listener) {}
                    };
            player.setPos(
                    entity.toGlobalVector(Vec3.atCenterOf(display.localPos()), 1).add(0, 0, 2));
            CabMenu.openInstruments(player, display.localPos(), entity.getId());
            check(
                    player.containerMenu instanceof ModularUIContainerMenu,
                    "actual server maintenance menu opens for " + name);
            return player;
        }

        void cleanup() {
            for (var player : observers) if (player != null) player.closeContainer();
            train.disassemble(
                    station.getAssemblyDirection() == null
                            ? Direction.EAST
                            : station.getAssemblyDirection(),
                    start);
            chunks.forEach(c -> level.setChunkForced(c.x, c.z, false));
        }
    }

    /** Independent example data for a future tutorial; no world position enters the runtime. */
    public static WorkFiles routeFiles(int number, double limit, double alignment)
            throws IOException {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), route = UUID.randomUUID();
        var data =
                new LkjData.Route(
                        route,
                        number,
                        "Host " + number + " example",
                        1000,
                        LkjData.Direction.FORWARD,
                        a,
                        b,
                        List.of(new LkjData.Mileage(0, 1000, number * 10, 1)),
                        List.of(new LkjData.Grade(0, 1000, 0)),
                        List.of(new LkjData.SpeedLimit(0, 1000, limit)),
                        List.of(
                                new LkjData.Signal(
                                        UUID.randomUUID(),
                                        "HOST-" + number,
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        600,
                                        null)),
                        List.of(
                                new LkjData.StationPoint(a, 0, alignment),
                                new LkjData.StationPoint(b, 900, 900)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        return LkjDataCodec.compile(
                new LkjData.Project(
                        UUID.randomUUID(),
                        "Host " + number,
                        "example",
                        List.of(
                                new LkjData.Station(a, number, "Start " + number),
                                new LkjData.Station(b, number + 10, "End " + number)),
                        List.of(data),
                        Set.of(route)));
    }

    private static LkjSettings parameters(int number) {
        var settings = new LkjSettings();
        settings.set(LkjSettings.Field.DRIVER, number == 1 ? "111" : "222");
        settings.set(LkjSettings.Field.SECTION, Integer.toString(number));
        settings.set(LkjSettings.Field.STATION, Integer.toString(number));
        settings.set(LkjSettings.Field.TRAIN_NUMBER, Integer.toString(number));
        settings.set(LkjSettings.Field.WEIGHT, "40");
        settings.set(LkjSettings.Field.CARS, "1");
        settings.set(LkjSettings.Field.LENGTH, number == 1 ? "10" : "20");
        return settings;
    }
}
