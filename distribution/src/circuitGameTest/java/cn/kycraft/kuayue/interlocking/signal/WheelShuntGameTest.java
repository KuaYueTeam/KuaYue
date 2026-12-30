package cn.kycraft.kuayue.interlocking.signal;


import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitOccupancyChangedEvent;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitRemovedEvent;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrainSignalCollector;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulator;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulatorBlockEntity;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.signal.TrainSignals;
import com.lycoris.loconautics.trainphysics.spawn.SableTrainSpawner;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.signal.SignalBlockEntity;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.event.RailContactOwner;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import cn.kycraft.lattice.create.content.train.signal.CustomSegmentUtil;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public class WheelShuntGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 925)
    public static void wheelShunts(GameTestHelper helper) {
        var level = helper.getLevel();
        var anchor = RailTestTrack.fixtureOrigin(helper);
        var forced = new HashSet<ChunkPos>();
        for (int x = -23; x <= 23; x++) {
            var rail = anchor.offset(x, -1, 0);
            var chunk = new ChunkPos(rail);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(
                    rail,
                    AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }

        var joints = new TrackTargetingBehaviour<?>[2];
        var signals = new SignalBlockEntity[2];
        var body = new ServerSubLevel[1];
        helper.runAtTickTime(
                30,
                () -> {
                    for (int side = 0; side < 2; side++) {
                        var rail = anchor.offset(side == 0 ? -5 : 5, -1, 0);
                        var pos = rail.offset(0, 1, 3);
                        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                        level.setBlockAndUpdate(
                                pos,
                                SignalModule.INSULATOR.getBlock().getEntry().defaultBlockState());
                        var insulator = (TrackInsulatorBlockEntity) level.getBlockEntity(pos);
                        joints[side] = insulator.getBehaviour(TrackTargetingBehaviour.TYPE);
                        RailTestTrack.bind(level, pos, rail, joints[side], true);

                        var signalRail = anchor.offset(-13, -1, 0);
                        var signalPos = signalRail.offset(0, 1, side == 0 ? 2 : -2);
                        level.setBlockAndUpdate(
                                signalPos.below(), Blocks.STONE.defaultBlockState());
                        level.setBlockAndUpdate(
                                signalPos, AllBlocks.TRACK_SIGNAL.getDefaultState());
                        signals[side] = (SignalBlockEntity) level.getBlockEntity(signalPos);
                        RailTestTrack.bind(
                                level, signalPos, signalRail, signals[side].edgePoint, side == 0);
                    }
                });
        helper.runAtTickTime(
                120,
                () -> {
                    check(helper, joints, Set.of());
                    body[0] = assemble(level, anchor, 2);
                });
        helper.runAtTickTime(
                230,
                () -> {
                    var circuit =
                            check(
                                    helper,
                                    joints,
                                    Set.of(RailContactOwner.simurail(body[0].getUniqueId())));
                    verifyAxes(helper, body[0], 2, circuit, true);
                    var bogey = bogey(level, body[0], 0);
                    var axle = bogey.getAxle(true);
                    var point = axle.getTrackPoint();
                    var captureAt =
                            new com.simibubi.create.content.trains.graph.TrackGraphLocation();
                    captureAt.graph = axle.getTrackGraph();
                    captureAt.edge =
                            net.createmod.catnip.data.Couple.create(
                                    point.node1.getLocation(), point.node2.getLocation());
                    captureAt.position = point.position;
                    var measured =
                            cn.kycraft.kuayue.interlocking.survey.CreateSurveyRails.capture(
                                    captureAt);
                    var nativeSignals =
                            measured.gates.stream()
                                    .filter(
                                            g ->
                                                    g.kind()
                                                                    == cn.kycraft.kuayue
                                                                            .interlocking.survey
                                                                            .SurveyRails.SignalKind
                                                                            .BLOCK
                                                            || g.kind()
                                                                    == cn.kycraft.kuayue
                                                                            .interlocking.survey
                                                                            .SurveyRails.SignalKind
                                                                            .CHAIN)
                                    .toList();
                    helper.assertTrue(
                            nativeSignals.size() == 2
                                    && nativeSignals
                                            .get(0)
                                            .point()
                                            .equals(nativeSignals.get(1).point())
                                    && nativeSignals.get(0).forward()
                                            != nativeSignals.get(1).forward(),
                            "survey must preserve both actual Create signal sides");
                    var groupId =
                            point.edge
                                    .getEdgeData()
                                    .getGroupAtPosition(axle.getTrackGraph(), point.position);
                    var group = com.simibubi.create.Create.RAILWAYS.signalEdgeGroups.get(groupId);
                    var red =
                            signals[0].getState() == SignalBlockEntity.SignalState.RED
                                    ? signals[0]
                                    : signals[1];
                    helper.assertTrue(
                            red.getState() == SignalBlockEntity.SignalState.RED
                                    && group.isOccupiedUnless(red.getSignal()),
                            "expected a red Create signal");
                    SubLevelContainer.getContainer(level)
                            .removeSubLevel(body[0], SubLevelRemovalReason.REMOVED);
                });
        helper.runAtTickTime(
                270,
                () -> {
                    check(helper, joints, Set.of());
                    body[0] = assemble(level, anchor.east(8), 16);
                });
        helper.runAtTickTime(
                320,
                () -> bogey(level, body[0], 0).connect(false, bogey(level, body[0], 16), true));
        helper.runAtTickTime(
                420,
                () -> {
                    var circuit = check(helper, joints, Set.of());
                    verifyAxes(helper, body[0], 16, circuit, false);
                    var front = bogey(level, body[0], 0);
                    var rear = bogey(level, body[0], 16);
                    helper.assertTrue(
                            front.getGroup() == rear.getGroup(), "bogeys must be coupled");
                    SubLevelContainer.getContainer(level)
                            .removeSubLevel(body[0], SubLevelRemovalReason.REMOVED);
                });
        var loco = new SableTrain[1];
        var locoGroups = new HashSet<UUID>();
        var changes = new ArrayList<TrackCircuitOccupancyChangedEvent>();
        var watched = new TrackCircuitSegment[1];
        Consumer<TrackCircuitOccupancyChangedEvent> listener =
                event -> {
                    var segment =
                            Lattice.getBean(RailwayManager.class)
                                    .getData()
                                    .getSegment(SignalModule.INSULATOR_SEGMENT_ID, event.circuitId);
                    if (event.server == level.getServer() && segment == watched[0])
                        changes.add(event);
                };
        helper.runAtTickTime(
                460,
                () -> {
                    watched[0] = check(helper, joints, Set.of());
                    NeoForge.EVENT_BUS.addListener(
                            TrackCircuitOccupancyChangedEvent.class, listener);
                    level.setBlockAndUpdate(
                            anchor,
                            AllBlocks.SMALL_BOGEY
                                    .getDefaultState()
                                    .setValue(
                                            BlockStateProperties.HORIZONTAL_AXIS,
                                            Direction.Axis.X));
                    loco[0] =
                            SableTrainSpawner.assembleAt(
                                    level,
                                    anchor,
                                    new net.minecraft.world.phys.Vec3(1, 0, 0),
                                    null,
                                    "Circuit test");
                    helper.assertTrue(
                            loco[0] != null,
                            "Loconautics assembly must produce a registered train");
                });
        helper.runAtTickTime(
                550,
                () -> {
                    check(helper, joints, Set.of(RailContactOwner.create(loco[0].id())));
                    locoGroups.addAll(TrainSignals.groupsOf(loco[0].id()));
                    helper.assertTrue(
                            !locoGroups.isEmpty(),
                            "Loconautics train should shunt a native signal group");
                    for (var id : locoGroups) {
                        var group = com.simibubi.create.Create.RAILWAYS.signalEdgeGroups.get(id);
                        helper.assertTrue(
                                TrainSignals.occupantsOf(id).contains(loco[0].id()),
                                "missing native occupant");
                        helper.assertTrue(
                                TrainSignals.blockedFor(group, Set.of()),
                                "another train must see this group blocked");
                    }
                    helper.assertTrue(
                            signals[0].getState() == SignalBlockEntity.SignalState.RED
                                    ^ signals[1].getState() == SignalBlockEntity.SignalState.RED,
                            "one protecting signal must be red");
                    System.out.println(
                            "LOCONAUTICS_TRAIN nativeOccupied=true redSignal=true groups="
                                    + locoGroups);
                    var pos = anchor.west(4);
                    var block =
                            BuiltInRegistries.BLOCK.get(
                                    ResourceLocation.parse("simurail:physics_bogey"));
                    level.setBlockAndUpdate(
                            pos,
                            block.defaultBlockState()
                                    .setValue(
                                            BlockStateProperties.HORIZONTAL_FACING,
                                            Direction.EAST));
                    body[0] =
                            SubLevelAssemblyHelper.assembleBlocks(
                                    level, pos, List.of(pos), new BoundingBox3i(pos, pos));
                });
        helper.runAtTickTime(
                585,
                () -> {
                    check(
                            helper,
                            joints,
                            Set.of(
                                    RailContactOwner.create(loco[0].id()),
                                    RailContactOwner.simurail(body[0].getUniqueId())));
                    SableTrainSpawner.remove(loco[0]);
                });
        helper.runAtTickTime(
                605,
                () -> {
                    check(helper, joints, Set.of(RailContactOwner.simurail(body[0].getUniqueId())));
                    SubLevelContainer.getContainer(level)
                            .removeSubLevel(body[0], SubLevelRemovalReason.REMOVED);
                });
        var station = new StationBlockEntity[1];
        helper.runAtTickTime(
                620,
                () -> {
                    check(helper, joints, Set.of());
                    NeoForge.EVENT_BUS.unregister(listener);
                    var first = RailContactOwner.create(loco[0].id());
                    var second = RailContactOwner.simurail(body[0].getUniqueId());
                    var expected =
                            List.of(
                                    Set.<RailContactOwner>of(),
                                    Set.of(first),
                                    Set.of(first, second),
                                    Set.of(second),
                                    Set.<RailContactOwner>of());
                    helper.assertTrue(
                            changes.size() == 4,
                            "expected exactly four circuit transitions, got " + changes.size());
                    for (int i = 0; i < changes.size(); i++) {
                        var change = changes.get(i);
                        helper.assertTrue(
                                change.previousOwners.equals(expected.get(i))
                                        && change.currentOwners.equals(expected.get(i + 1)),
                                "unexpected occupancy change "
                                        + change.previousOwners
                                        + " -> "
                                        + change.currentOwners);
                    }
                    System.out.println("CIRCUIT_EVENTS owners=0,1,2,1,0");
                    for (var id : locoGroups)
                        helper.assertTrue(
                                !TrainSignals.occupantsOf(id).contains(loco[0].id()),
                                "removed train still present");
                    helper.assertTrue(
                            signals[0].getState() == SignalBlockEntity.SignalState.GREEN
                                    && signals[1].getState() == SignalBlockEntity.SignalState.GREEN,
                            "expected both signals to clear");
                    System.out.println("LOCONAUTICS_TRAIN cleared=true greenSignals=true");
                    var rail = anchor.below();
                    var pos = rail.offset(0, 1, 3);
                    level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(pos, AllBlocks.TRACK_STATION.getDefaultState());
                    station[0] = (StationBlockEntity) level.getBlockEntity(pos);
                    RailTestTrack.bind(level, pos, rail, station[0].edgePoint, true);
                });
        helper.runAtTickTime(
                685,
                () -> {
                    var be = station[0];
                    helper.assertTrue(
                            be.enterAssemblyMode(null), "station must enter assembly mode");
                    var direction = be.getAssemblyDirection();
                    var bogey = anchor.relative(direction);
                    level.setBlockAndUpdate(
                            bogey,
                            AllBlocks.SMALL_BOGEY
                                    .getDefaultState()
                                    .setValue(
                                            BlockStateProperties.HORIZONTAL_AXIS,
                                            Direction.Axis.X));
                    level.setBlockAndUpdate(
                            bogey.above(),
                            AllBlocks.TRAIN_CONTROLS
                                    .getDefaultState()
                                    .setValue(BlockStateProperties.HORIZONTAL_FACING, direction));
                    level.addFreshEntity(
                            new SuperGlueEntity(
                                    level,
                                    new net.minecraft.world.phys.AABB(bogey)
                                            .minmax(
                                                    new net.minecraft.world.phys.AABB(
                                                            bogey.above()))));
                    be.assemble(UUID.randomUUID());
                    be.exitAssemblyMode();
                });
        var removed = new ArrayList<UUID>();
        Consumer<TrackCircuitRemovedEvent> onRemoved = event -> removed.add(event.circuitId);
        var oldCircuit = new UUID[1];
        helper.runAtTickTime(
                765,
                () -> {
                    var train = station[0].getStation().getPresentTrain();
                    helper.assertTrue(
                            train != null && !train.carriages.isEmpty(),
                            "Create station must assemble a train");
                    var circuit = check(helper, joints, Set.of(RailContactOwner.create(train.id)));
                    var manager = TrainDeviceManager.getManager(train);
                    var car = train.carriages.getFirst();
                    train.carriages.add(car);
                    try {
                        manager.remapConsistIfNeeded();
                        helper.assertTrue(manager.carriages().isEmpty(), "duplicate ID must isolate control");
                        helper.assertTrue(
                                TrainSignalCollector.collectOccupiedSegments(train).contains(circuit.id()),
                                "duplicate ID must not remove the physical shunt");
                    } finally {
                        train.carriages.removeLast();
                        manager.remapConsistIfNeeded();
                    }
                    helper.assertTrue(!manager.carriages().isEmpty(), "identity repair must restore control");
                    var graph = train.graph;
                    var readings = new ArrayList<Boolean>();
                    Consumer<ServerTickEvent.Post> observe = tick -> {
                        if (circuit.getOwners().isEmpty())
                            readings.add(circuit.isAbnormal() && circuit.hasOccupied());
                    };
                    NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, observe);
                    train.graph = null;
                    helper.runAfterDelay(3, () -> {
                        train.graph = graph;
                        NeoForge.EVENT_BUS.unregister(observe);
                        helper.assertTrue(!readings.isEmpty() && !readings.contains(false),
                                "missing graph must hold the circuit without a fictitious owner: " + readings);
                    });
                });
        helper.runAtTickTime(
                775,
                () -> {
                    var train = station[0].getStation().getPresentTrain();
                    check(helper, joints, Set.of(RailContactOwner.create(train.id)));
                    System.out.println("CREATE_TRAIN shunted=true duplicateId=true missedTicksHeld=true recovered=true");
                    helper.assertTrue(
                            station[0].tryDisassembleTrain(null),
                            "station must disassemble the train");
                });
        var middle = new TrackTargetingBehaviour<?>[1];
        var splitCircuit = new UUID[1];
        helper.runAtTickTime(
                800,
                () -> {
                    oldCircuit[0] = check(helper, joints, Set.of()).id();
                    NeoForge.EVENT_BUS.addListener(TrackCircuitRemovedEvent.class, onRemoved);
                    var rail = anchor.below();
                    var pos = anchor.south(3);
                    level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(
                            pos, SignalModule.INSULATOR.getBlock().getEntry().defaultBlockState());
                    middle[0] =
                            ((TrackInsulatorBlockEntity) level.getBlockEntity(pos))
                                    .getBehaviour(TrackTargetingBehaviour.TYPE);
                    RailTestTrack.bind(level, pos, rail, middle[0], true);
                });
        helper.runAtTickTime(
                850,
                () -> {
                    helper.assertTrue(
                            Collections.frequency(removed, oldCircuit[0]) == 1,
                            "Split must retire the original circuit once");
                    splitCircuit[0] =
                            check(
                                            helper,
                                            new TrackTargetingBehaviour<?>[] {joints[0], middle[0]},
                                            Set.of())
                                    .id();
                    level.removeBlock(anchor.south(3), false);
                });
        helper.runAtTickTime(
                900,
                () -> {
                    NeoForge.EVENT_BUS.unregister(onRemoved);
                    helper.assertTrue(
                            Collections.frequency(removed, splitCircuit[0]) == 1,
                            "Removing a joint must retire the split circuit once");
                    check(helper, joints, Set.of());
                    for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
                    helper.succeed();
                });
    }

    private static ServerSubLevel assemble(ServerLevel level, BlockPos front, int spacing) {
        var bogey =
                BuiltInRegistries.BLOCK
                        .get(ResourceLocation.parse("simurail:physics_bogey"))
                        .defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        var parts = new ArrayList<BlockPos>();
        for (int i = 0; i <= spacing; i++) {
            var pos = front.west(i);
            level.setBlockAndUpdate(
                    pos, i == 0 || i == spacing ? bogey : Blocks.IRON_BLOCK.defaultBlockState());
            parts.add(pos);
        }
        return SubLevelAssemblyHelper.assembleBlocks(
                level, front, parts, new BoundingBox3i(front.west(spacing), front));
    }

    private static PhysicsBogeyBlockEntity bogey(
            ServerLevel level, ServerSubLevel body, int offset) {
        return (PhysicsBogeyBlockEntity)
                level.getBlockEntity(body.getPlot().getCenterBlock().west(offset));
    }

    static TrackCircuitSegment check(
            GameTestHelper helper,
            TrackTargetingBehaviour<?>[] joints,
            Set<RailContactOwner> owners) {
        var left = (TrackInsulator) joints[0].getEdgePoint();
        var right = (TrackInsulator) joints[1].getEdgePoint();
        helper.assertTrue(left != null && right != null, "both joints must be on the graph");
        var common = new HashSet<>(Arrays.asList(left.getGroupId(true), left.getGroupId(false)));
        common.retainAll(Arrays.asList(right.getGroupId(true), right.getGroupId(false)));
        common.remove(null);
        helper.assertTrue(common.size() == 1, "expected one circuit between joints");
        var circuit =
                (TrackCircuitSegment)
                        Lattice.getBean(RailwayManager.class)
                                .getData()
                                .getSegment(
                                        SignalModule.INSULATOR_SEGMENT_ID,
                                        common.iterator().next());
        helper.assertTrue(
                circuit != null && !circuit.isAbnormal()
                        && circuit.hasOccupied() == !owners.isEmpty()
                        && circuit.getOwners().equals(owners),
                "wrong circuit owners: "
                        + (circuit == null ? "missing circuit" : circuit.getOwners())
                        + ", expected "
                        + owners);
        System.out.println("WHEEL_SHUNT owners=" + owners);
        return circuit;
    }

    private static void verifyAxes(
            GameTestHelper helper,
            ServerSubLevel body,
            int spacing,
            TrackCircuitSegment circuit,
            boolean inside) {
        var lookup = Lattice.getBean(CustomSegmentUtil.class);
        var type = SignalModule.INSULATOR.getEdgePoint().getEntry();
        for (var offset : new int[] {0, spacing}) {
            var bogey = bogey(helper.getLevel(), body, offset);
            for (boolean front : new boolean[] {true, false}) {
                var axle = bogey.getAxle(front);
                var graph = axle.getTrackGraph();
                var point = axle.getTrackPoint();
                helper.assertTrue(
                        axle.hasTrack() && graph != null && point != null && point.edge != null,
                        "expected every axle to have rail contact");
                double x =
                        axle.getTrackFrame().position().x()
                                - RailTestTrack.fixtureOrigin(helper).getX();
                helper.assertTrue(
                        inside ? x > -5 && x < 5 : (offset == 0 ? x > 5.5 : x < -5),
                        "unexpected measured axle position " + x);
                var reverse = graph.getConnectionsFrom(point.node2).get(point.node1);
                for (var boundary : point.edge.getEdgeData().getPoints()) {
                    if (boundary.getType() != type) continue;
                    var joint = (TrackInsulator) boundary;
                    var expected =
                            Lattice.getBean(RailwayManager.class)
                                    .getData()
                                    .getSegment(
                                            SignalModule.INSULATOR_SEGMENT_ID,
                                            joint.getGroupId(true));
                    helper.assertTrue(
                            expected != null
                                    && lookup.getSegment(
                                                    graph,
                                                    point.edge,
                                                    type,
                                                    joint.getLocationOn(point.edge))
                                            == expected
                                    && lookup.getSegment(
                                                    graph,
                                                    reverse,
                                                    type,
                                                    joint.getLocationOn(reverse))
                                            == expected,
                            "exact joint contact must select the same side in both directions");
                }
                var forwardHit = lookup.getSegment(graph, point.edge, type, point.position);
                var reverseHit =
                        lookup.getSegment(
                                graph, reverse, type, point.edge.getLength() - point.position);
                helper.assertTrue(
                        forwardHit != null
                                && forwardHit == reverseHit
                                && (forwardHit == circuit) == inside,
                        "opposite edge orientations must identify the same circuit");
            }
        }
        System.out.println("WHEEL_SHUNT axles=4 inside=" + inside + " reverseLookup=passed");
    }
}
