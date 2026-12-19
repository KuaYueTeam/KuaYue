package cn.kycraft.kuayue.interlocking.signal;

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

        helper.runAtTickTime(12, () -> {
            var collectorBlock = equipment(body, MonitorEquipmentBlock.Kind.SIMURAIL);
            var ownership = ExternalTrainCarriers.ownership(collectorBlock);
            helper.assertTrue(ownership != null, "Simurail body did not attach to TDS");
            managers[0] = ownership.getFirst();
            locations[0] = ownership.getSecond();
            devices[0] = managers[0].getSystem(MonitorModule.DEVICE);
            helper.assertTrue(devices[0] != null, "TDS monitor context was not registered");
            helper.assertTrue(devices[0].collectors().size() == 1,
                    "Installed Simurail board was not discovered in the moving body");
            helper.assertTrue(devices[0].hosts(locations[0].carriageId()).size() == 1,
                    "Installed LKJ host was not discovered in the same body");
            var collector = devices[0].collectors().getFirst();
            managers[0].security().selectProvider(locations[0], collector.id());
            probe[0] = AcquisitionProbe.install(
                    managers[0], locations[0], devices[0], collector.kind().name());
            RigidBodyHandle.of(body).addLinearAndAngularVelocity(
                    new org.joml.Vector3d(4, 0, 0), new org.joml.Vector3d());
            System.out.println("PHYSICAL_COLLECTOR fixture=simurail body=" + body.getUniqueId());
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
        helper.runAtTickTime(165, () -> {
            var shadow = CreateTrainShadow.of(cart[0].id());
            helper.assertTrue(shadow != null, "Loconautics Create shadow missing");
            managers[0] = TrainDeviceManager.getManager(shadow);
            var carriers = ExternalTrainCarriers.carriers(managers[0]);
            helper.assertTrue(carriers.size() == 1, "Native Loconautics carrier was not attached");
            var carrier = carriers.getFirst();
            locations[0] = carrier.location(BlockPos.ZERO);
            var collectorBlock = findIn(carrier.blockEntities(), MonitorEquipmentBlock.Kind.LOCONAUTICS);
            helper.assertTrue(collectorBlock.devices().entries().size() == 1,
                    "Installed Loconautics board did not move into the native body");
            devices[0] = managers[0].getSystem(MonitorModule.DEVICE);
            helper.assertTrue(devices[0].collectors().size() == 1
                            && devices[0].hosts(locations[0].carriageId()).size() == 1,
                    "Loconautics collector and LKJ host were not discovered in the same body");
            var collector = devices[0].collectors().getFirst();
            managers[0].security().selectProvider(locations[0], collector.id());
            probe[0] = AcquisitionProbe.install(
                    managers[0], locations[0], devices[0], collector.kind().name());

            var body = (ServerSubLevel) SubLevelContainer.getContainer(level)
                    .getSubLevel(cart[0].car().subLevelId());
            var local = new org.joml.Vector3d(cart[0].car().localLead())
                    .sub(cart[0].car().localTrail()).normalize();
            var axis = body.logicalPose().transformNormal(new Vec3(local.x, local.y, local.z));
            cart[0].setDerailed(true, com.lycoris.loconautics.trainphysics.DerailReason.COMMAND);
            RigidBodyHandle.of(body).addLinearAndAngularVelocity(
                    new org.joml.Vector3d(axis.x, axis.y, axis.z).mul(2), new org.joml.Vector3d());
            System.out.println("PHYSICAL_COLLECTOR fixture=loconautics body=" + body.getUniqueId());
        });
        helper.onEachTick(() -> {
            if (completed[0] || probe[0] == null) return;
            if (!assertSample(helper, probe[0].latest, firstSampleTick, observedMotion)) return;
            helper.assertTrue(cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter
                            .controls(cart[0]).isEmpty(),
                    "Derailment must still disable native driving control");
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
