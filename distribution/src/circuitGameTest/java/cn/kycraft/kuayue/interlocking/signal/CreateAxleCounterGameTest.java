package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounterBlockEntity;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;

import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.drive.TrainDynamicsSystem;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

public class CreateAxleCounterGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 1000)
    public static void assembledTrainReversesAcrossCounter(GameTestHelper helper) {
        var level = helper.getLevel();
        var start = RailTestTrack.fixtureOrigin(helper).offset(120, 24, 120);
        var tickets = new HashSet<ChunkPos>();
        for (int x = -55; x <= 55; x++) {
            var rail = start.east(x).below();
            var chunk = new ChunkPos(rail);
            if (level.setChunkForced(chunk.x, chunk.z, true)) tickets.add(chunk);
            level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(
                    rail,
                    AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }
        var station = new StationBlockEntity[1];
        var train = new Train[1];
        var heads = new AxleCounterBlockEntity[2];
        var used = new AxleCounter[1];
        var terminals = new StationBlockEntity[4];
        var destination = new GlobalStation[1];
        var peakSpeed = new double[1];
        var slowed = new boolean[1];
        var demand = new double[1];
        helper.onEachTick(
                () -> {
                    if (train[0] == null) return;
                    if (destination[0] != null) {
                        double speed = Math.abs(train[0].speed);
                        peakSpeed[0] = Math.max(peakSpeed[0], speed);
                        if (train[0].navigation.destination != null
                                && train[0].navigation.distanceToDestination < 8
                                && speed > 0
                                && speed < peakSpeed[0] * .8) slowed[0] = true;
                        return;
                    }
                    for (int i = 0; i < heads.length; i++)
                        AxleCounterTrace.sample(
                                helper,
                                "create",
                                i == 0 ? "west" : "east",
                                heads[i].counter(),
                                true);
                    train[0].manualTick = true;
                    train[0].targetSpeed = demand[0];
                    train[0].approachTargetSpeed(1);
                });
        helper.startSequence()
                .thenIdle(40)
                .thenExecute(
                        () -> {
                            var pos = start.south(2);
                            level.setBlockAndUpdate(pos, AllBlocks.TRACK_STATION.getDefaultState());
                            station[0] = (StationBlockEntity) level.getBlockEntity(pos);
                            RailTestTrack.bind(
                                    level, pos, start.below(), station[0].edgePoint, true);
                            for (int i = 0; i < terminals.length; i++) {
                                var rail =
                                        start.east((i < 2 ? 1 : -1) * (33 + (i % 2) * 4)).below();
                                var terminal = rail.above().south(2);
                                level.setBlockAndUpdate(
                                        terminal, AllBlocks.TRACK_STATION.getDefaultState());
                                terminals[i] = (StationBlockEntity) level.getBlockEntity(terminal);
                                RailTestTrack.bind(
                                        level, terminal, rail, terminals[i].edgePoint, i % 2 == 0);
                            }
                            for (int i = 0; i < 2; i++) {
                                var rail = start.east(i == 0 ? -7 : 7).below();
                                pos = rail.above().south(2);
                                level.setBlockAndUpdate(
                                        pos,
                                        SignalModule.AXLE_COUNTER
                                                .getBlock()
                                                .getEntry()
                                                .defaultBlockState());
                                heads[i] = (AxleCounterBlockEntity) level.getBlockEntity(pos);
                                RailTestTrack.bind(
                                        level,
                                        pos,
                                        rail,
                                        heads[i].getBehaviour(TrackTargetingBehaviour.TYPE),
                                        true);
                            }
                        })
                .thenIdle(65)
                .thenExecute(
                        () -> {
                            var be = station[0];
                            helper.assertTrue(
                                    be.enterAssemblyMode(null),
                                    "Station failed to enter assembly mode");
                            var direction = be.getAssemblyDirection();
                            var bogey = start.relative(direction);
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
                                            .setValue(
                                                    BlockStateProperties.HORIZONTAL_FACING,
                                                    direction));
                            var burner = bogey.above().relative(direction);
                            level.setBlockAndUpdate(
                                    burner,
                                    AllBlocks.BLAZE_BURNER
                                            .getDefaultState()
                                            .setValue(
                                                    BlazeBurnerBlock.HEAT_LEVEL,
                                                    BlazeBurnerBlock.HeatLevel.SMOULDERING));
                            level.addFreshEntity(
                                    new SuperGlueEntity(
                                            level, new AABB(bogey).minmax(new AABB(burner))));
                            be.assemble(UUID.randomUUID());
                            be.exitAssemblyMode();
                        })
                .thenIdle(45)
                .thenExecute(
                        () -> {
                            train[0] = station[0].getStation().getPresentTrain();
                            helper.assertTrue(train[0] != null, "Station failed to assemble train");
                            demand[0] = .2;
                        })
                .thenWaitUntil(
                        () -> {
                            for (var head : heads) {
                                var counter = head.counter();
                                if (counter != null && counter.forward() + counter.reverse() == 2)
                                    used[0] = counter;
                            }
                            helper.assertTrue(
                                    used[0] != null,
                                    "Single Create bogey has not crossed with both axles");
                        })
                .thenExecute(() -> demand[0] = -.2)
                .thenWaitUntil(
                        () ->
                                helper.assertTrue(
                                        used[0].forward() == 2 && used[0].reverse() == 2,
                                        "Expected two return axle passages"))
                .thenExecute(() -> demand[0] = 0)
                .thenWaitUntil(
                        () -> helper.assertTrue(train[0].speed == 0, "Waiting for native stop"))
                .thenIdle(10)
                .thenExecute(
                        () -> {
                            helper.assertTrue(
                                    used[0].forward() == 2 && used[0].reverse() == 2,
                                    "Stopped train changed count");
                            System.out.println("CREATE_AXLE_COUNTER outward=2 return=2");
                            var cart = train[0];
                            helper.assertTrue(
                                    cart.hasForwardConductor(),
                                    "Missing Create conductor at controls");
                            var candidates = new ArrayList<GlobalStation>();
                            for (var terminal : terminals) candidates.add(terminal.getStation());
                            var route = cart.navigation.findPathTo(candidates, Double.MAX_VALUE);
                            helper.assertTrue(
                                    route != null && route.distance > 0,
                                    "No station approach route");
                            destination[0] = route.destination;
                            destination[0].name = "Counter arrival " + start.asLong();
                            var instruction = new DestinationInstruction();
                            instruction.getData().putString("Text", destination[0].name);
                            var delay = new ScheduledDelay();
                            delay.getData().putInt("Value", 200);
                            cart.runtime.setSchedule(
                                    new Schedule(
                                            List.of(
                                                    new ScheduleEntry(
                                                            instruction, List.of(List.of(delay)))),
                                            false,
                                            0),
                                    false);
                            var tds = TrainDeviceManager.getManager(cart);
                            var dynamics = tds.getOrCreateSystem(TrainDynamicsSystem.TYPE);
                            dynamics.report(
                                    TrainAssemblies.carriageIds(cart).getFirst(),
                                    new TrainDynamicsSystem.CarEquipment(
                                            1000,
                                            List.of(new TrainDynamicsSystem.Axle(10_000, 10_000)),
                                            0,
                                            0));
                            var cab = UUID.randomUUID();
                            tds.drivingControl()
                                    .at(
                                            new cn.kycraft.lattice.create.content.train.device
                                                    .TrainDeviceLocation(
                                                    cart.id,
                                                    0,
                                                    TrainAssemblies.carriageIds(cart).getFirst(),
                                                    BlockPos.ZERO))
                                    .submit(
                                            cab,
                                            new CabCommand(CabCommand.Reverser.FORWARD, 4, 4, 4));
                            tds.drivingControl()
                                    .at(
                                            new cn.kycraft.lattice.create.content.train.device
                                                    .TrainDeviceLocation(
                                                    cart.id,
                                                    0,
                                                    TrainAssemblies.carriageIds(cart).getFirst(),
                                                    BlockPos.ZERO))
                                    .select(cab);
                        })
                .thenWaitUntil(
                        () ->
                                helper.assertTrue(
                                        train[0].getCurrentStation() == destination[0],
                                        "Waiting for Create station arrival"))
                .thenIdle(6)
                .thenExecute(
                        () -> {
                            helper.assertTrue(
                                    slowed[0]
                                            && train[0].speed == 0
                                            && train[0].getCurrentStation() == destination[0],
                                    "Station braking under full TDS power: peak="
                                            + peakSpeed[0]
                                            + " speed="
                                            + train[0].speed
                                            + " slowed="
                                            + slowed[0]);
                            TrainDeviceManager.getManager(train[0])
                                    .drivingControl()
                                    .at(
                                            new cn.kycraft.lattice.create.content.train.device
                                                    .TrainDeviceLocation(
                                                    train[0].id,
                                                    0,
                                                    TrainAssemblies.carriageIds(train[0])
                                                            .getFirst(),
                                                    BlockPos.ZERO))
                                    .release();
                            var direction = station[0].getAssemblyDirection();
                            train[0].disassemble(
                                    direction == null ? Direction.EAST : direction, start);
                            train[0] = null;
                            for (var chunk : tickets) level.setChunkForced(chunk.x, chunk.z, false);
                        })
                .thenSucceed();
    }
}
