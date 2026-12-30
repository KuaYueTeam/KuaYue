package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.driving.*;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.*;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.*;

import java.util.*;

public class CabPortGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 1000)
    public static void cabDrivesBrakesAndPersistsOnAssembledTrain(GameTestHelper helper) {
        var level = helper.getLevel();
        var start = RailTestTrack.fixtureOrigin(helper).offset(300, 24, 300);
        var chunks = new HashSet<ChunkPos>();
        for (int x = -90; x <= 90; x++) {
            var rail = start.east(x).below();
            var chunk = new ChunkPos(rail);
            if (level.setChunkForced(chunk.x, chunk.z, true)) chunks.add(chunk);
            level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(
                    rail,
                    AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }
        var station = new StationBlockEntity[1];
        var train = new Train[1];
        var cab = new CabDevice[1];
        var cabId = new UUID[1];
        var protection =
                new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.MonitorConnection[1];
        helper.startSequence()
                .thenIdle(40)
                .thenExecute(
                        () -> {
                            var p = start.south(2);
                            level.setBlockAndUpdate(p, AllBlocks.TRACK_STATION.getDefaultState());
                            station[0] = (StationBlockEntity) level.getBlockEntity(p);
                            RailTestTrack.bind(level, p, start.below(), station[0].edgePoint, true);
                        })
                .thenIdle(65)
                .thenExecute(
                        () -> {
                            helper.assertTrue(station[0].enterAssemblyMode(null), "enter assembly");
                            var direction = station[0].getAssemblyDirection();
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
                            var console = bogey.above().relative(direction);
                            level.setBlockAndUpdate(
                                    console,
                                    CabModule.CAB
                                            .get()
                                            .defaultBlockState()
                                            .setValue(CabBlock.FACING, direction));
                            var desk = (CabBlockEntity) level.getBlockEntity(console);
                            var data = desk.controlData();
                            data.put("DriverKey", CabModule.KEY.toStack().save(level.registryAccess()));
                            desk.controlData(data);
                            var unit = MonitorModule.CONTROLLER.get();
                            var pos = console.above();
                            level.setBlockAndUpdate(pos, unit.defaultBlockState());
                            unit.setPlacedBy(level, pos, level.getBlockState(pos), null, unit.asItem().getDefaultInstance());
                            level.addFreshEntity(
                                    new SuperGlueEntity(
                                            level, new AABB(bogey).minmax(new AABB(pos))));
                            station[0].assemble(UUID.randomUUID());
                            station[0].exitAssemblyMode();
                        })
                .thenIdle(45)
                .thenExecute(
                        () -> {
                            train[0] = station[0].getStation().getPresentTrain();
                            helper.assertTrue(train[0] != null, "train assembly");
                            var manager = TrainDeviceManager.getManager(train[0]);
                            cab[0] = manager.carriages().getFirst().getOrCreateSystem(CabModule.DEVICE);
                            helper.assertTrue(
                                    !cab[0].cabs().isEmpty(),
                                    "mounted cab discovered without opening UI");
                            cabId[0] = cab[0].cabs().iterator().next();
                            helper.assertTrue(manager.circuit().devices().stream().anyMatch(d ->
                                    d.id().equals(cabId[0]) && d.selected()), "mounted key selects its own cab");
                            protection[0] =
                                    manager.circuit()
                                            .registerMonitor(UUID.randomUUID(), "GameTest monitor");
                            cab[0].control(cabId[0], 1, 0);
                            cab[0].control(cabId[0], 0, 8);
                        })
                .thenIdle(80)
                .thenExecute(
                        () -> {
                            helper.assertTrue(
                                    train[0].speed > .01,
                                    "cab power accelerates actual Create train");
                            // Keep the power handle open: protection must override it through TCS.
                            protection[0].drive(
                                    new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                            .MonitorOutput(true, 1, false));
                        })
                .thenWaitUntil(
                        () ->
                                helper.assertTrue(
                                        train[0].speed == 0,
                                        "TCS monitor stops the train despite the power handle"
                                                + " remaining open"))
                .thenExecute(
                        () -> {
                            helper.assertTrue(
                                    TrainDeviceManager.getManager(train[0])
                                                    .circuit()
                                                    .resolution()
                                                    .controlled()
                                            && TrainDeviceManager.getManager(train[0]).beforeSpeed().isEmpty(),
                                    "TCS owns execution; cab cannot return a speed");
                            var owner = TrainDeviceManager.getManager(train[0]).carriages().getFirst();
                            var tag = owner.store().write().getCompound(CabModule.DEVICE.id().toString());
                            var restored = new CabDevice(owner);
                            restored.loadCarriage(tag);
                            helper.assertTrue(
                                    restored.state(cabId[0]).power == 8
                                            && restored.state(cabId[0]).brakeI == 0
                                            && restored.state(cabId[0]).brakeD == 0,
                                    "handles survive device serialization");
                            protection[0].drive(
                                    cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                            .MonitorOutput.clear());
                            cab[0].control(cabId[0], 2, 0);
                            cab[0].control(cabId[0], 3, 0);
                            cab[0].control(cabId[0], 1, 2);
                            cab[0].control(cabId[0], 0, 8);
                        })
                .thenIdle(40)
                .thenExecute(
                        () -> {
                            helper.assertTrue(
                                    train[0].speed < -.005, "reverse handle reverses actual train");
                            // Keep the power handle open: protection must override it through TCS.
                            protection[0].drive(
                                    new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                            .MonitorOutput(true, 1, false));
                            for (var c : chunks) level.setChunkForced(c.x, c.z, false);
                            System.out.println(
                                    "LKJ TRAIN PASS: assembly, traction, independent brakes, zero"
                                            + " takeover, reverse, save");
                        })
                .thenSucceed();
    }
}
