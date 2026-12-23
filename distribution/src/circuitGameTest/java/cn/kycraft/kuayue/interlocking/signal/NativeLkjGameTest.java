package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.driving.*;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.spawn.SableTrainSpawner;
import com.lycoris.loconautics.trainphysics.state.CreateTrainShadow;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;

import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.compat.drive.ActualTrainSpeed;
import cn.kycraft.lattice.create.compat.drive.ExternalTrainCarriers;

import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

/** Independent game fixtures, using native bodies and actual measured velocities. */
public class NativeLkjGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 160)
    public static void simurailBodiesHaveIndependentPhysicalDevicesAndVelocity(
            GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = RailTestTrack.fixtureOrigin(helper).offset(120, 35, 120);
        var before = new HashSet<>(Create.RAILWAYS.trains.keySet());
        var bodies = new ServerSubLevel[2];
        var trainIds = new UUID[2];
        var bodyChunks = new HashSet<net.minecraft.world.level.ChunkPos>();
        var oldPort =
                new cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.DeviceConnection
                        [1];
        for (int i = 0; i < 2; i++) {
            var p = origin.offset(i * 24, 0, 0);
            var chunk = new net.minecraft.world.level.ChunkPos(p);
            if (level.setChunkForced(chunk.x, chunk.z, true)) bodyChunks.add(chunk);
            var bogeyBlock =
                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse("simurail:physics_bogey"));
            level.setBlockAndUpdate(
                    p,
                    bogeyBlock
                            .defaultBlockState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
            placeEquipment(level, p.above(), MonitorModule.SIMURAIL_BOX.get());
            placeEquipment(level, p.above(2), MonitorModule.HOST.get());
            bodies[i] =
                    SubLevelAssemblyHelper.assembleBlocks(
                            level,
                            p,
                            List.of(p, p.above(), p.above(2)),
                            new BoundingBox3i(p, p.above(2)));
        }
        helper.runAtTickTime(
                12,
                () -> {
                    for (int i = 0; i < 2; i++) {
                        var body = bodies[i];
                        var collector =
                                (MonitorEquipmentBlockEntity)
                                        equipment(body, MonitorEquipmentBlock.Kind.SIMURAIL);
                        var ownership = ExternalTrainCarriers.ownership(collector);
                        helper.assertTrue(ownership != null, "No native TDS ownership");
                        var manager = ownership.getFirst();
                        trainIds[i] = manager.getTrain().id;
                        var system = manager.carriage(ownership.getSecond()).getSystem(MonitorModule.DEVICE);
                        helper.assertTrue(
                                system != null
                                        && system.hosts(ownership.getSecond().carriageId()).size()
                                                == 1,
                                "Physical host not enumerated");
                        helper.assertTrue(
                                ownership.getSecond().carriageId().equals(body.getUniqueId()),
                                "Native body identity changed");
                        helper.assertTrue(
                                !Create.RAILWAYS.trains.containsKey(trainIds[i]),
                                "Compatibility carrier leaked into real Create trains");
                        if (i == 0)
                            manager.security()
                                    .selectProvider(
                                            ownership.getSecond(),
                                            system.collectors().getFirst().id());
                        RigidBodyHandle.of(body)
                                .addLinearAndAngularVelocity(
                                        new org.joml.Vector3d(i == 0 ? 4 : -2, 0, 0),
                                        new org.joml.Vector3d());
                    }
                    helper.assertTrue(
                            !trainIds[0].equals(trainIds[1]),
                            "Independent native bodies shared manager");
                });
        helper.runAtTickTime(
                22,
                () -> {
                    for (int i = 0; i < 2; i++) {
                        var body = bodies[i];
                        var bogey = bogey(body);
                        var collector = equipment(body, MonitorEquipmentBlock.Kind.SIMURAIL);
                        var ownership = ExternalTrainCarriers.ownership(collector);
                        var manager = ownership.getFirst();
                        var measured =
                                ActualTrainSpeed.sample(
                                        manager.getTrain(), ownership.getSecond(), "SIMURAIL");
                        double expected = body.latestLinearVelocity.dot(bogey.getDirection());
                        helper.assertTrue(
                                measured.isPresent()
                                        && Math.abs(measured.getAsDouble() - expected) < 1e-8,
                                "Collector did not sample native body velocity");
                        helper.assertTrue(
                                Math.abs(measured.getAsDouble()) > .1,
                                "Native body fixture did not move");
                        helper.assertTrue(
                                manager.security()
                                                .providers(ownership.getSecond())
                                                .getFirst()
                                                .selected()
                                        == (i == 0),
                                "Source selection crossed body boundary");
                        var saved = body.getUserDataTag().getCompound("LatticeCarriageCarrier");
                        helper.assertTrue(
                                saved.getUUID("CarriageId").equals(body.getUniqueId()),
                                "Native identity not serialized");
                        helper.assertTrue(
                                saved.getCompound("State").contains("Security"),
                                "Native safety context not serialized");
                    }
                    var oldOwn =
                            ExternalTrainCarriers.ownership(
                                    equipment(bodies[0], MonitorEquipmentBlock.Kind.SIMURAIL));
                    oldPort[0] =
                            oldOwn.getFirst()
                                    .security()
                                    .register(
                                            oldOwn.getSecond(),
                                            UUID.randomUUID(),
                                            cn.kycraft.lattice.create.content.train.security
                                                    .TrainSecuritySystem.Capability.endpoint(
                                                    "old lifetime"));
                    var savedBody =
                            dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer
                                    .toData(bodies[0], List.of());
                    SubLevelContainer.getContainer(level)
                            .removeSubLevel(bodies[0], SubLevelRemovalReason.UNLOADED);
                    SubLevelContainer.getContainer(level).processSubLevelRemovals();
                    bodies[0] =
                            dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer
                                    .fullyLoad(level, savedBody);
                    helper.assertTrue(bodies[0] != null, "Native body reload failed");
                });
        helper.runAtTickTime(
                30,
                () -> {
                    var own =
                            ExternalTrainCarriers.ownership(
                                    equipment(bodies[0], MonitorEquipmentBlock.Kind.SIMURAIL));
                    helper.assertTrue(
                            own != null && own.getFirst().getTrain().id.equals(trainIds[0]),
                            "Reload lost persistent native train identity");
                    helper.assertTrue(
                            !oldPort[0].active(), "Reload retained stale physical endpoint");
                    helper.assertTrue(
                            own.getFirst()
                                    .security()
                                    .providers(own.getSecond())
                                    .getFirst()
                                    .selected(),
                            "Reload lost source selection");
                    helper.assertTrue(
                            ExternalTrainCarriers.find(level.getServer(), trainIds[1]) != null,
                            "Other body lost its context");
                    helper.assertTrue(
                            Create.RAILWAYS.trains.keySet().equals(before),
                            "Native fixture created a world Create train");
                    SubLevelContainer.getContainer(level)
                            .removeSubLevel(bodies[0], SubLevelRemovalReason.REMOVED);
                    SubLevelContainer.getContainer(level)
                            .removeSubLevel(bodies[1], SubLevelRemovalReason.REMOVED);
                });
        helper.runAtTickTime(
                38,
                () -> {
                    helper.assertTrue(
                            ExternalTrainCarriers.find(level.getServer(), trainIds[0]) == null,
                            "Unloaded body still scheduled");
                    bodyChunks.forEach(c -> level.setChunkForced(c.x, c.z, false));
                    helper.succeed();
                });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 320)
    public static void loconauticsBodyUsesActualShadowOwnership(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = RailTestTrack.fixtureOrigin(helper).offset(180, 16, 180);
        var train = new SableTrain[1];
        for (int z = -12; z < 24; z++) {
            var p = origin.south(z).below();
            var chunk = new net.minecraft.world.level.ChunkPos(p);
            level.setChunkForced(chunk.x, chunk.z, true);
            level.setBlockAndUpdate(p.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(
                    p, AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.ZO));
        }
        helper.runAtTickTime(
                35,
                () -> {
                    var structure =
                            level.getStructureManager()
                                    .get(ResourceLocation.parse("loconautics:default_cart"))
                                    .orElseThrow();
                    structure.placeInWorld(
                            level, origin, origin, new StructurePlaceSettings(), level.random, 3);
                    placeEquipment(level, origin.above(2).south(), MonitorModule.LOCONAUTICS_BOX.get());
                    placeEquipment(level, origin.above(2).south(2), MonitorModule.HOST.get());
                    level.addFreshEntity(
                            new SuperGlueEntity(
                                    level,
                                    new AABB(origin).minmax(new AABB(origin.south(4).above(3)))));
                });
        helper.runAtTickTime(
                125,
                () -> {
                    train[0] =
                            SableTrainSpawner.assembleAt(
                                    level, origin, new Vec3(0, 0, 1), null, "LKJ native test");
                    helper.assertTrue(train[0] != null, "Native cart assembly failed");
                    // Native assembleAt builds a logical rail cart. Physics is an immutable
                    // construction choice, so register the same real assembled car in native
                    // physics mode.
                    train[0] = new SableTrain(train[0].id(), level, train[0].car(), true);
                    com.lycoris.loconautics.trainphysics.state.SableTrainRegistry.register(
                            train[0]);
                });
        helper.runAtTickTime(
                165,
                () -> {
                    var cart = train[0];
                    var shadow = CreateTrainShadow.of(cart.id());
                    helper.assertTrue(shadow != null, "Native Create mirror missing");
                    var manager =
                            cn.kycraft.lattice.create.content.train.device.TrainDeviceManager.getManager(
                                    shadow);
                    var carriers = ExternalTrainCarriers.carriers(manager);
                    helper.assertTrue(carriers.size() == 1, "Native body not linked to mirror");
                    var carrier = carriers.getFirst();
                    var ownership = carrier.location(BlockPos.ZERO);
                    helper.assertTrue(
                            ownership
                                    .carriageId()
                                    .equals(
                                            ((CarriageIdentity) carrier.carriage())
                                                    .lattice$carriageId()),
                            "Native source invented second carriage identity");
                    helper.assertTrue(
                            manager.carriage(ownership).getSystem(MonitorModule.DEVICE).collectors().size() == 1,
                            "Native collector block not scanned");
                    var body =
                            (ServerSubLevel)
                                    SubLevelContainer.getContainer(level)
                                            .getSubLevel(cart.car().subLevelId());
                    cart.setDerailed(
                            true, com.lycoris.loconautics.trainphysics.DerailReason.COMMAND);
                    RigidBodyHandle.of(body)
                            .addLinearAndAngularVelocity(
                                    new org.joml.Vector3d(0, 0, 2), new org.joml.Vector3d());
                });
        helper.runAtTickTime(
                175,
                () -> {
                    var cart = train[0];
                    var shadow = CreateTrainShadow.of(cart.id());
                    var manager =
                            cn.kycraft.lattice.create.content.train.device.TrainDeviceManager.getManager(
                                    shadow);
                    var carrier = ExternalTrainCarriers.carriers(manager).getFirst();
                    var sample =
                            ActualTrainSpeed.sample(
                                    shadow, carrier.location(BlockPos.ZERO), "LOCONAUTICS");
                    helper.assertTrue(sample.isPresent(), "Native actual speed unavailable");
                    helper.assertTrue(
                            cart.isPhysics() && !cart.isGhost(),
                            "Fixture did not enter native physics");
                    var body =
                            (ServerSubLevel)
                                    SubLevelContainer.getContainer(level)
                                            .getSubLevel(cart.car().subLevelId());
                    var local =
                            new org.joml.Vector3d(cart.car().localLead())
                                    .sub(cart.car().localTrail())
                                    .normalize();
                    var axis =
                            body.logicalPose().transformNormal(new Vec3(local.x, local.y, local.z));
                    var member =
                            CreateTrainShadow.membersOf(shadow)
                                    .get(carrier.location(BlockPos.ZERO).carriageIndex());
                    double expected =
                            body.latestLinearVelocity.dot(axis.x, axis.y, axis.z)
                                    * CreateTrainShadow.senseOf(cart, member.reversed());
                    helper.assertTrue(
                            Math.abs(sample.getAsDouble() - expected) < 1e-8,
                            "Collector did not read actual native physics velocity");
                    helper.assertTrue(
                            !carrier.manager().getTrain().id.equals(carrier.bodyId()),
                            "Body was substituted for the actual shadow train");
                    helper.succeed();
                });
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 520)
    public static void simurailCommittedReferenceCrossesOnce(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = RailTestTrack.fixtureOrigin(helper).offset(320, 0, 320);
        var body = new ServerSubLevel[1];
        var pulses =
                new ArrayList<
                        cn.kycraft.lattice.create.content.train.security.TrainInputEvents.JointPassage>();
        var forced = new HashSet<net.minecraft.world.level.ChunkPos>();
        for (int x = -16; x <= 32; x++) {
            var rail = origin.offset(x, -1, 0);
            var chunk = new net.minecraft.world.level.ChunkPos(rail);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(
                    rail,
                    AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }
        helper.runAtTickTime(
                30,
                () -> {
                    var rail = origin.offset(5, -1, 0);
                    var pos = rail.offset(0, 1, 3);
                    level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(
                            pos, SignalModule.INSULATOR.getBlock().getEntry().defaultBlockState());
                    var insulator =
                            (cn.kycraft.kuayue.interlocking.signal.circuit
                                            .TrackInsulatorBlockEntity)
                                    level.getBlockEntity(pos);
                    RailTestTrack.bind(
                            level,
                            pos,
                            rail,
                            insulator.getBehaviour(
                                    com.simibubi.create.content.trains.track.TrackTargetingBehaviour
                                            .TYPE),
                            true);
                });
        helper.runAtTickTime(
                120,
                () -> {
                    var bogey =
                            BuiltInRegistries.BLOCK
                                    .get(ResourceLocation.parse("simurail:physics_bogey"))
                                    .defaultBlockState()
                                    .setValue(
                                            BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
                    var parts = new ArrayList<BlockPos>();
                    for (int n = 0; n <= 2; n++) {
                        var p = origin.west(n);
                        level.setBlockAndUpdate(
                                p, n == 1 ? Blocks.IRON_BLOCK.defaultBlockState() : bogey);
                        parts.add(p);
                    }
                    placeEquipment(level, origin.above(), MonitorModule.SIMURAIL_BOX.get());
                    parts.add(origin.above());
                    placeEquipment(level, origin.above(2), MonitorModule.HOST.get());
                    parts.add(origin.above(2));
                    body[0] =
                            SubLevelAssemblyHelper.assembleBlocks(
                                    level,
                                    origin,
                                    parts,
                                    new BoundingBox3i(origin.west(2), origin.above(2)));
                });
        helper.runAtTickTime(
                160,
                () -> {
                    var bogeys =
                            blocks(body[0])
                                    .filter(be -> be instanceof PhysicsBogeyBlockEntity)
                                    .map(be -> (PhysicsBogeyBlockEntity) be)
                                    .sorted(
                                            java.util.Comparator.comparingInt(
                                                    be -> be.getBlockPos().getX()))
                                    .toList();
                    helper.assertTrue(bogeys.size() == 2, "Two real native bogeys required");
                    bogeys.getLast().connect(false, bogeys.getFirst(), true);
                });
        helper.runAtTickTime(
                205,
                () -> {
                    helper.assertTrue(
                            bogey(body[0]).getGroup().bogeys.size() == 2,
                            "Native fixture bogeys must have a real connector group");
                    var collector = equipment(body[0], MonitorEquipmentBlock.Kind.SIMURAIL);
                    var own = ExternalTrainCarriers.ownership(collector);
                    helper.assertTrue(own != null, "Native body ownership missing");
                    var manager = own.getFirst();
                    var location = own.getSecond();
                    var system = manager.carriage(location).getSystem(MonitorModule.DEVICE);
                    manager.security()
                            .selectProvider(location, system.collectors().getFirst().id());
                    var host = system.hosts(location.carriageId()).getFirst();
                    UUID display = UUID.randomUUID();
                    host.bindDisplay(display);
                    var observer =
                            manager.security()
                                    .register(
                                            location,
                                            display,
                                            cn.kycraft.lattice.create.content.train.security
                                                    .TrainSecuritySystem.Capability.endpoint(
                                                    "joint observer"));
                    observer.subscribe(
                            cn.kycraft.lattice.create.content.train.security.TrainInputEvents.JOINT,
                            m -> pulses.add(m.payload()));
                });
        helper.runAtTickTime(
                225,
                () -> {
                    helper.assertTrue(
                            pulses.isEmpty(), "Initial placement or rail probes emitted a passage");
                    RigidBodyHandle.of(body[0])
                            .addLinearAndAngularVelocity(
                                    new org.joml.Vector3d(4, 0, 0), new org.joml.Vector3d());
                });
        helper.runAtTickTime(
                380,
                () -> {
                    // TSS carries both end references. An aligned LKJ accepts only its own.
                    helper.assertTrue(pulses.size() == 2, "Expected both end references: " + pulses);
                    for (int direction : new int[] {1, -1}) {
                        var reference = new cn.kycraft.lattice.create.content.train.security
                                .TrainInputEvents.CabReference(UUID.randomUUID(), pulses.getFirst().frame(), direction);
                        var accepted = pulses.stream().filter(reference::accepts).toList();
                        helper.assertTrue(accepted.size() == 1,
                                "Each cab must receive one correction per passage: " + pulses);
                        helper.assertTrue(reference.passageDirection(accepted.getFirst()) == direction,
                                "Reference passage direction was reversed");
                    }
                    SubLevelContainer.getContainer(level)
                            .removeSubLevel(body[0], SubLevelRemovalReason.REMOVED);
                    forced.forEach(c -> level.setChunkForced(c.x, c.z, false));
                    helper.succeed();
                });
    }

    private static java.util.stream.Stream<net.minecraft.world.level.block.entity.BlockEntity>
            blocks(ServerSubLevel body) {
        return body.getPlot().getLoadedChunks().stream()
                .flatMap(c -> c.getChunk().getBlockEntities().values().stream())
                .filter(b -> !b.isRemoved());
    }

    private static MonitorEquipmentBlockEntity equipment(
            ServerSubLevel body, MonitorEquipmentBlock.Kind kind) {
        return blocks(body)
                .filter(
                        b ->
                                b instanceof MonitorEquipmentBlockEntity
                                        && b.getBlockState().getBlock()
                                                instanceof MonitorEquipmentBlock block
                                        && block.kind() == kind)
                .map(b -> (MonitorEquipmentBlockEntity) b)
                .findFirst()
                .orElseThrow(
                        () ->
                                new IllegalStateException(
                                        "Missing physical " + kind + " in native plot"));
    }

    private static PhysicsBogeyBlockEntity bogey(ServerSubLevel body) {
        return blocks(body)
                .filter(b -> b instanceof PhysicsBogeyBlockEntity)
                .map(b -> (PhysicsBogeyBlockEntity) b)
                .findFirst()
                .orElseThrow();
    }

    // setBlockAndUpdate alone creates an empty enclosure. Exercise the normal item placement path.
    private static void placeEquipment(net.minecraft.server.level.ServerLevel level, BlockPos pos,
                                       MonitorEquipmentBlock block) {
        var state = block.defaultBlockState();
        level.setBlockAndUpdate(pos, state);
        block.setPlacedBy(level, pos, state, null, new net.minecraft.world.item.ItemStack(block));
    }
}
