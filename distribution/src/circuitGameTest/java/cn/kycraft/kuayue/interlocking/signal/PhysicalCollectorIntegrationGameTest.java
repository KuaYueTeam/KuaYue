package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.coupling.attachment.*;
import cn.kycraft.kuayue.coupling.diagnostics.VehicleBus;
import cn.kycraft.kuayue.driving.*;
import cn.kycraft.lattice.create.compat.drive.ActualTrainSpeed;
import cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers;
import cn.kycraft.lattice.create.content.train.device.*;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.spawn.SableTrainSpawner;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

/** Installed acquisition boards feed real native motion into the carriage-scoped LKJ bus. */
public final class PhysicalCollectorIntegrationGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void inspectOrdinaryHullBlockWithoutRailBogeys(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = RailTestTrack.fixtureOrigin(helper).offset(152, 32, 152);
        var chunk = new net.minecraft.world.level.ChunkPos(origin);
        var forced = new HashSet<net.minecraft.world.level.ChunkPos>();
        if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
        level.setBlockAndUpdate(origin, Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(origin.above(), MonitorModule.HOST.get().defaultBlockState());
        ((MonitorEquipmentBlockEntity) level.getBlockEntity(origin.above()))
                .devices()
                .insert(0, MonitorModule.HOST_BOARD.toStack());
        var pipe = origin.west();
        level.setBlockAndUpdate(
                pipe,
                EndFittingBlock.of(TrainLine.BRAKE)
                        .defaultBlockState()
                        .setValue(EndFittingBlock.FACING, Direction.WEST));
        var fitting = (FittingEntity) level.getBlockEntity(pipe);
        fitting.install(Direction.WEST, new EndPort(TrainLine.BRAKE), false);
        var body =
                SubLevelAssemblyHelper.assembleBlocks(
                        level,
                        origin,
                        List.of(origin, origin.above(), pipe),
                        new BoundingBox3i(pipe, origin.above()));
        helper.runAtTickTime(
                14,
                () -> {
                    var hull =
                            equipment(body, MonitorEquipmentBlock.Kind.HOST).getBlockPos().below();
                    helper.assertTrue(
                            level.getBlockState(hull).is(Blocks.IRON_BLOCK),
                            "Test position was not hull");
                    var hit = ExternalTrainCarriers.inspect(level, hull);
                    helper.assertTrue(
                            hit != null
                                    && hit.id().equals(body.getUniqueId())
                                    && hit.devices() != null,
                            "Plain Sable hull could not resolve the physical CDS");
                    helper.assertTrue(
                            VehicleBus.TIS.sample(hit.devices()).devices().size() >= 2,
                            "Missing device feedback on Sable");
                    helper.assertTrue(
                            VehicleBus.TSS.sample(hit.devices()).devices().size() >= 2,
                            "Missing LKJ on Sable");
                    var valve =
                            ((FittingEntity) level.getBlockEntity(hull.west()))
                                    .port(Direction.WEST);
                    var open = VehicleBus.BRAKE.sample(hit.devices()).ends().getFirst();
                    helper.assertTrue(
                            open.open() && open.id().equals(valve.id()),
                            "Native cock doesn't identify the installed hose");
                    valve.toggleValve();
                    helper.assertTrue(
                            !VehicleBus.BRAKE.sample(hit.devices()).ends().getFirst().open(),
                            "Native valve change was not visible");
                    helper.assertTrue(
                            ExternalTrainCarriers.inspect(level, origin) == null,
                            "Stationary block matched Sable");
                    var player =
                            new net.neoforged.neoforge.common.util.FakePlayer(
                                    level,
                                    new com.mojang.authlib.GameProfile(
                                            UUID.randomUUID(), "vehicle-test")) {
                                @Override
                                public OptionalInt openMenu(
                                        net.minecraft.world.MenuProvider provider,
                                        java.util.function.Consumer<
                                                        net.minecraft.network
                                                                .RegistryFriendlyByteBuf>
                                                writer) {
                                    containerMenu = provider.createMenu(1, getInventory(), this);
                                    return OptionalInt.of(1);
                                }
                            };
                    var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
                    player.setItemInHand(hand, EndFittings.TESTER.toStack());
                    player.setPos(hit.worldPosition().add(0, -1, 2));
                    var event =
                            new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
                                    .RightClickBlock(
                                    player,
                                    hand,
                                    hull,
                                    new net.minecraft.world.phys.BlockHitResult(
                                            hull.getCenter(), Direction.SOUTH, hull, false));
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
                    helper.assertTrue(
                            event.isCanceled()
                                    && player.containerMenu
                                            instanceof
                                            com.lowdragmc.lowdraglib2.gui.holder
                                                                    .ModularUIContainerMenu
                                                            m
                                    && m.uiHolder
                                            instanceof
                                            cn.kycraft.kuayue.coupling.diagnostics.VehicleMonitor vm
                                    && vm.isStillValid(player),
                            "Right-click on moving hull did not open its monitor");
                    player.setPos(hit.worldPosition().add(0, 0, 16));
                    helper.assertTrue(
                            !player.containerMenu.stillValid(player),
                            "Monitor stayed attached after leaving the hull");
                    player.closeContainer();
                    removeBody(level, body, forced);
                    helper.succeed();
                });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 120)
    public static void simurailBoardFeedsMeasuredNativeSpeedToLkj(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = RailTestTrack.fixtureOrigin(helper).offset(120, 24, 120);
        Set<net.minecraft.world.level.ChunkPos> forced = new HashSet<>();
        ServerSubLevel body = assembleSimurail(level, origin, forced);
        MonitorDeviceSystem[] devices = new MonitorDeviceSystem[1];
        AcquisitionProbe[] probe = new AcquisitionProbe[1];
        TrainDeviceManager[] managers = new TrainDeviceManager[1];
        TrainDeviceLocation[] locations = new TrainDeviceLocation[1];
        boolean[] completed = {false};
        long[] firstSampleTick = {Long.MIN_VALUE};
        boolean[] observedMotion = {false};

        helper.runAtTickTime(
                12,
                () -> {
                    var collectorBlock = equipment(body, MonitorEquipmentBlock.Kind.SIMURAIL);
                    var ownership = ExternalTrainCarriers.ownership(collectorBlock);
                    helper.assertTrue(ownership != null, "Simurail body did not attach to TDS");
                    managers[0] = ownership.getFirst();
                    locations[0] = ownership.getSecond();
                    var inspected =
                            ExternalTrainCarriers.inspect(level, collectorBlock.getBlockPos());
                    helper.assertTrue(
                            inspected != null
                                    && inspected.devices() == managers[0].carriage(locations[0]),
                            "Vehicle tester must target the same native carriage as the installed"
                                + " equipment");
                    devices[0] = managers[0].carriage(locations[0]).getSystem(MonitorModule.DEVICE);
                    helper.assertTrue(devices[0] != null, "CDS monitor context was not registered");
                    helper.assertTrue(
                            devices[0].collectors().size() == 1,
                            "Installed Simurail board was not discovered in the moving body");
                    helper.assertTrue(
                            devices[0].hosts(locations[0].carriageId()).size() == 1,
                            "Installed LKJ host was not discovered in the same body");
                    var collector = devices[0].collectors().getFirst();
                    managers[0].security().selectProvider(locations[0], collector.id());
                    probe[0] =
                            AcquisitionProbe.install(
                                    managers[0], locations[0], devices[0], collector.kind().name());
                    RigidBodyHandle.of(body)
                            .addLinearAndAngularVelocity(
                                    new org.joml.Vector3d(4, 0, 0), new org.joml.Vector3d());
                    System.out.println(
                            "PHYSICAL_COLLECTOR fixture=simurail body=" + body.getUniqueId());
                });
        helper.onEachTick(() -> {
            if (completed[0] || probe[0] == null) return;
            if (!assertSample(helper, probe[0].latest, firstSampleTick, observedMotion)) return;
            System.out.println("PHYSICAL_COLLECTOR PASS simurail " + probe[0].latest);
            completed[0] = true;
            removeBody(level, body, forced);
            helper.succeed();
        });
        helper.runAtTickTime(100, () -> {
            if (!completed[0]) {
                var train = managers[0] == null ? null : managers[0].getTrain();
                var measured = train == null ? java.util.OptionalDouble.empty()
                        : ActualTrainSpeed.sample(train, locations[0], "SIMURAIL");
                var runtime = devices[0] == null || devices[0].collectors().isEmpty() ? null
                        : (CollectorDevice) devices[0].device(devices[0].collectors().getFirst().id());
                System.out.println("PHYSICAL_COLLECTOR simurail timeout measured=" + measured
                        + " velocity=" + body.latestLinearVelocity
                        + " activity=" + (runtime == null ? null : runtime.status().activityTick())
                        + " host=" + (devices[0] == null || locations[0] == null
                                || devices[0].hosts(locations[0].carriageId()).isEmpty() ? null
                                : devices[0].hosts(locations[0].carriageId()).getFirst().input().speedKph()));
                removeBody(level, body, forced);
                helper.fail("Simurail board did not deliver native speed to its LKJ host");
            }
        });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 320)
    public static void loconauticsBoardFeedsMeasuredRigidBodySpeedToLkj(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = RailTestTrack.fixtureOrigin(helper).offset(180, 16, 180);
        SableTrain[] cart = new SableTrain[1];
        Set<net.minecraft.world.level.ChunkPos> forced = new HashSet<>();
        TrainDeviceManager[] managers = new TrainDeviceManager[1];
        TrainDeviceLocation[] locations = new TrainDeviceLocation[1];
        MonitorDeviceSystem[] devices = new MonitorDeviceSystem[1];
        AcquisitionProbe[] probe = new AcquisitionProbe[1];
        boolean[] completed = {false};
        long[] firstSampleTick = {Long.MIN_VALUE};
        boolean[] observedMotion = {false};

        for (int z = -12; z < 24; z++) {
            var p = origin.south(z).below();
            var chunk = new net.minecraft.world.level.ChunkPos(p);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            level.setBlockAndUpdate(p.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(p,
                    AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.ZO));
        }
        helper.runAtTickTime(35, () -> {
            var structure = level.getStructureManager()
                    .get(ResourceLocation.parse("loconautics:default_cart")).orElseThrow();
            structure.placeInWorld(level, origin, origin, new StructurePlaceSettings(), level.random, 3);
            var box = origin.above(2).south();
            var host = origin.above(2).south(2);
            var cab = origin.above(2).south(3);
            level.setBlockAndUpdate(box, MonitorModule.LOCONAUTICS_BOX.get().defaultBlockState());
            level.setBlockAndUpdate(host, MonitorModule.HOST.get().defaultBlockState());
            level.setBlockAndUpdate(cab, CabModule.CAB.get().defaultBlockState()
                    .setValue(CabBlock.FACING, Direction.NORTH));
            ((MonitorEquipmentBlockEntity) level.getBlockEntity(box))
                    .devices().insert(0, MonitorModule.LOCONAUTICS_BOARD.toStack());
            ((MonitorEquipmentBlockEntity) level.getBlockEntity(host))
                    .devices().insert(0, MonitorModule.HOST_BOARD.toStack());
            level.addFreshEntity(new SuperGlueEntity(level,
                    new AABB(origin).minmax(new AABB(origin.south(5).above(3)))));
        });
        helper.runAtTickTime(125, () -> {
            var logical = SableTrainSpawner.assembleAt(level, origin,
                    new Vec3(0, 0, 1), null, "Physical collector integration");
            helper.assertTrue(logical != null, "Loconautics test vehicle did not assemble");
            cart[0] = new SableTrain(logical.id(), level, logical.car(), true);
            com.lycoris.loconautics.trainphysics.state.SableTrainRegistry.register(cart[0]);
        });
        helper.runAtTickTime(
                165,
                () -> {
                    var shadow = CreateTrainShadow.of(cart[0].id());
                    helper.assertTrue(shadow != null, "Loconautics Create shadow missing");
                    managers[0] = TrainDeviceManager.getManager(shadow);
                    var carriers = ExternalTrainCarriers.carriers(managers[0]);
                    helper.assertTrue(
                            carriers.size() == 1, "Native Loconautics carrier was not attached");
                    var carrier = carriers.getFirst();
                    locations[0] = carrier.location(BlockPos.ZERO);
                    var collectorBlock =
                            findIn(carrier.blockEntities(), MonitorEquipmentBlock.Kind.LOCONAUTICS);
                    helper.assertTrue(
                            collectorBlock.devices().entries().size() == 1,
                            "Installed Loconautics board did not move into the native body");
                    var inspected =
                            ExternalTrainCarriers.inspect(level, collectorBlock.getBlockPos());
                    helper.assertTrue(
                            inspected != null
                                    && inspected.devices() == managers[0].carriage(locations[0]),
                            "Vehicle tester must target the same native carriage as the installed"
                                + " equipment");
                    devices[0] = managers[0].carriage(locations[0]).getSystem(MonitorModule.DEVICE);
                    helper.assertTrue(
                            devices[0].collectors().size() == 1
                                    && devices[0].hosts(locations[0].carriageId()).size() == 1,
                            "Loconautics collector and LKJ host were not discovered in the same"
                                + " body");
                    var collector = devices[0].collectors().getFirst();
                    managers[0].security().selectProvider(locations[0], collector.id());
                    probe[0] =
                            AcquisitionProbe.install(
                                    managers[0], locations[0], devices[0], collector.kind().name());

                    var body =
                            (ServerSubLevel)
                                    SubLevelContainer.getContainer(level)
                                            .getSubLevel(cart[0].car().subLevelId());
                    cn.kycraft.kuayue.driving.LkjPerformanceProbe.weigh(helper, body, collectorBlock.getBlockPos());
                    var local =
                            new org.joml.Vector3d(cart[0].car().localLead())
                                    .sub(cart[0].car().localTrail())
                                    .normalize();
                    var axis =
                            body.logicalPose().transformNormal(new Vec3(local.x, local.y, local.z));
                    cart[0].setDerailed(
                            true, com.lycoris.loconautics.trainphysics.DerailReason.COMMAND);
                    RigidBodyHandle.of(body)
                            .addLinearAndAngularVelocity(
                                    new org.joml.Vector3d(axis.x, axis.y, axis.z).mul(2),
                                    new org.joml.Vector3d());
                    System.out.println(
                            "PHYSICAL_COLLECTOR fixture=loconautics body=" + body.getUniqueId());
                });
        helper.onEachTick(() -> {
            if (completed[0] || probe[0] == null) return;
            if (!assertSample(helper, probe[0].latest, firstSampleTick, observedMotion)) return;
            helper.assertTrue(cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter
                            .controls(cart[0]).isEmpty(),
                    "Derailment must still disable native driving control");
            cn.kycraft.kuayue.driving.LkjPerformanceProbe.verify(helper, devices[0].hosts(locations[0].carriageId()).getFirst());
            System.out.println("PHYSICAL_COLLECTOR PASS loconautics " + probe[0].latest);
            completed[0] = true;
            cleanupLoconautics(level, cart[0], forced);
            helper.succeed();
        });
        helper.runAtTickTime(290, () -> {
            if (!completed[0]) {
                cleanupLoconautics(level, cart[0], forced);
                helper.fail("Loconautics acquisition did not advance: "
                        + (probe[0] == null ? null : probe[0].latest));
            }
        });
    }

    private record Sample(long tick, long activityTick, OptionalDouble nativeMps,
            OptionalDouble boardKph, OptionalDouble hostKph, boolean selected,
            DeviceRuntime.Lamp lamp) {}

    /** Observe after the normal input and bus phases, without driving the control barrier. */
    private static final class AcquisitionProbe extends TrainDeviceSystem {
        private TrainDeviceLocation location;
        private MonitorDeviceSystem devices;
        private String backend;
        private Sample latest;

        private AcquisitionProbe(TrainDeviceManager manager) {
            super(manager);
        }

        static AcquisitionProbe install(TrainDeviceManager manager, TrainDeviceLocation location,
                MonitorDeviceSystem devices, String backend) {
            var id = ResourceLocation.fromNamespaceAndPath("kuayue",
                    "physical_collector_probe_" + UUID.randomUUID().toString().replace("-", ""));
            var type = TrainDeviceSystemType.of(id, AcquisitionProbe::new);
            TrainDeviceRegistry.register(id, type);
            var probe = manager.getOrCreateSystem(type);
            probe.location = location;
            probe.devices = devices;
            probe.backend = backend;
            return probe;
        }

        @Override
        public void updateMonitors(net.minecraft.world.level.Level level) {
            if (level == null || devices.collectors().isEmpty()
                    || devices.hosts(location.carriageId()).isEmpty()) return;
            var collector = devices.collectors().getFirst();
            var status = devices.device(collector.id()).status();
            latest = new Sample(level.getGameTime(), status.activityTick(),
                    ActualTrainSpeed.sample(manager.getTrain(), location, backend),
                    collector.sample().speedKph(),
                    devices.hosts(location.carriageId()).getFirst().input().speedKph(),
                    manager.security().providers(location).stream()
                            .anyMatch(p -> p.id().equals(collector.id()) && p.selected()),
                    status.lamp());
        }
    }

    private static boolean assertSample(GameTestHelper helper, Sample sample, long[] firstSampleTick,
            boolean[] observedMotion) {
        if (sample == null || sample.nativeMps().isEmpty()
                || sample.boardKph().isEmpty() || sample.hostKph().isEmpty()) return false;
        if (!observedMotion[0] && Math.abs(sample.nativeMps().getAsDouble()) >= .1) {
            observedMotion[0] = true;
            System.out.println("PHYSICAL_COLLECTOR observed motion " + sample);
        }
        helper.assertTrue(Math.abs(sample.boardKph().getAsDouble()
                        - Math.abs(sample.nativeMps().getAsDouble()) * 3.6) < 1e-6,
                "Collector changed measured body speed: " + sample);
        helper.assertTrue(Math.abs(sample.hostKph().getAsDouble()
                        - sample.boardKph().getAsDouble()) < 1e-8,
                "LKJ host did not receive the selected board sample: " + sample);
        helper.assertTrue(sample.activityTick() == sample.tick(),
                "Acquisition input stopped advancing with the server tick: " + sample);
        helper.assertTrue(sample.selected(), "Acquisition source selection was not active");
        helper.assertTrue(sample.lamp() == DeviceRuntime.Lamp.ACTIVE,
                "Installed board did not report an active input");
        if (firstSampleTick[0] == Long.MIN_VALUE) firstSampleTick[0] = sample.tick();
        return observedMotion[0] && sample.tick() - firstSampleTick[0] >= 5;
    }

    private static void cleanupLoconautics(ServerLevel level, SableTrain cart,
            Set<net.minecraft.world.level.ChunkPos> forced) {
        if (cart != null && cart.car() != null) SableTrainSpawner.remove(cart);
        forced.forEach(c -> level.setChunkForced(c.x, c.z, false));
    }

    private static ServerSubLevel assembleSimurail(ServerLevel level, BlockPos origin,
            Set<net.minecraft.world.level.ChunkPos> forced) {
        var bogey = BuiltInRegistries.BLOCK
                .get(ResourceLocation.parse("simurail:physics_bogey"))
                .defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        var chunk = new net.minecraft.world.level.ChunkPos(origin);
        if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
        var parts = new ArrayList<BlockPos>();
        level.setBlockAndUpdate(origin, bogey);
        parts.add(origin);
        var collectorPos = origin.above();
        var hostPos = origin.above(2);
        level.setBlockAndUpdate(collectorPos, MonitorModule.SIMURAIL_BOX.get().defaultBlockState());
        ((MonitorEquipmentBlockEntity) level.getBlockEntity(collectorPos))
                .devices().insert(0, MonitorModule.SIMURAIL_BOARD.toStack());
        parts.add(collectorPos);
        level.setBlockAndUpdate(hostPos, MonitorModule.HOST.get().defaultBlockState());
        ((MonitorEquipmentBlockEntity) level.getBlockEntity(hostPos))
                .devices().insert(0, MonitorModule.HOST_BOARD.toStack());
        parts.add(hostPos);
        return SubLevelAssemblyHelper.assembleBlocks(level, origin, parts,
                new BoundingBox3i(origin, hostPos));
    }

    private static void removeBody(ServerLevel level, ServerSubLevel body,
            Set<net.minecraft.world.level.ChunkPos> forced) {
        if (body != null && !body.isRemoved())
            SubLevelContainer.getContainer(level).removeSubLevel(body, SubLevelRemovalReason.REMOVED);
        forced.forEach(c -> level.setChunkForced(c.x, c.z, false));
    }

    private static MonitorEquipmentBlockEntity equipment(ServerSubLevel body,
            MonitorEquipmentBlock.Kind kind) {
        return findIn(body.getPlot().getLoadedChunks().stream()
                .flatMap(c -> c.getChunk().getBlockEntities().values().stream()).toList(), kind);
    }

    private static MonitorEquipmentBlockEntity findIn(
            Collection<net.minecraft.world.level.block.entity.BlockEntity> blockEntities,
            MonitorEquipmentBlock.Kind kind) {
        return blockEntities.stream().filter(be -> be instanceof MonitorEquipmentBlockEntity
                        && be.getBlockState().getBlock() instanceof MonitorEquipmentBlock block
                        && block.kind() == kind)
                .map(MonitorEquipmentBlockEntity.class::cast).findFirst().orElseThrow();
    }
}
