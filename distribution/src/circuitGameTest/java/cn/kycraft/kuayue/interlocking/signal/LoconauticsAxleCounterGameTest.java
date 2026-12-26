package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounterBlockEntity;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulatorBlockEntity;

import com.lycoris.loconautics.compat.computercraft.CcControl;
import com.lycoris.loconautics.content.schedule.LocomotiveHardware;
import com.lycoris.loconautics.content.schedule.SableScheduleRuntime;
import com.lycoris.loconautics.content.schedule.Schedule;
import com.lycoris.loconautics.content.schedule.ScheduleEntry;
import com.lycoris.loconautics.content.schedule.destination.DestinationInstruction;
import com.lycoris.loconautics.content.transmission.TransmissionBlockEntity;
import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.drive.SableTrainDriver;
import com.lycoris.loconautics.trainphysics.signal.TrainSignals;
import com.lycoris.loconautics.trainphysics.spawn.SableTrainSpawner;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity;
import com.simibubi.create.content.trains.signal.SignalBlockEntity;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.TrackBlock;
import com.simibubi.create.content.trains.track.TrackShape;
import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;

import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.event.PhysicalRailContactsEvent;
import cn.kycraft.lattice.create.content.train.event.RailContactOwner;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public class LoconauticsAxleCounterGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 3500)
    public static void scheduledTrainCrossesCounter(GameTestHelper helper) {
        var level = helper.getLevel();
        var start = RailTestTrack.fixtureOrigin(helper).offset(720, 16, 720);
        var forced = new HashSet<ChunkPos>();
        for (int z = -110; z <= 22; z++) {
            var rail = start.south(z).below();
            var chunk = new ChunkPos(rail);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            level.setBlockAndUpdate(rail.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(
                    rail,
                    AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.ZO));
        }
        var cab = UUID.randomUUID();
        var coasting = new boolean[1];
        var heldTicks = new int[1];
        var released = new boolean[1];
        var stations = new StationBlockEntity[2];
        var joints = new TrackTargetingBehaviour<?>[2];
        var shortSection = new TrackCircuitSegment[1];
        var wheelPresent = new boolean[1];
        var sweptOnly = new int[1];

        var train = new SableTrain[1];
        var runtime = new SableScheduleRuntime[1];
        // Compare the actual wheel sample with the final reading after committed movement.
        Consumer<PhysicalRailContactsEvent> contacts =
                event -> wheelPresent[0] = shortSection[0].hasOccupied();
        Consumer<ServerTickEvent.Post> finished = event -> {
            if (!wheelPresent[0] && shortSection[0].getOwners().contains(RailContactOwner.create(train[0].id())))
                sweptOnly[0]++;
        };
        String destination = "Counter terminus " + start.asLong();
        helper.runAtTickTime(
                40,
                () -> {
                    var detectorRail = start.north(16).below();
                    var detectorPos = detectorRail.above().east(2);
                    level.setBlockAndUpdate(
                            detectorPos,
                            SignalModule.AXLE_COUNTER.getBlock().getEntry().defaultBlockState());
                    var detector = (AxleCounterBlockEntity) level.getBlockEntity(detectorPos);
                    RailTestTrack.bind(
                            level,
                            detectorPos,
                            detectorRail,
                            detector.getBehaviour(TrackTargetingBehaviour.TYPE),
                            true);
                    for (int i = 0; i < 2; i++) {
                        var jointRail = start.north(20 + i).below();
                        var jointPos = jointRail.above().west(3);
                        level.setBlockAndUpdate(jointPos.below(), Blocks.STONE.defaultBlockState());
                        level.setBlockAndUpdate(jointPos,
                                SignalModule.INSULATOR.getBlock().getEntry().defaultBlockState());
                        var joint = (TrackInsulatorBlockEntity) level.getBlockEntity(jointPos);
                        joints[i] = joint.getBehaviour(TrackTargetingBehaviour.TYPE);
                        RailTestTrack.bind(level, jointPos, jointRail, joints[i], true);
                        var signalRail = start.north(48).below();
                        var signalPos = signalRail.above().east(i == 0 ? 2 : -2);
                        level.setBlockAndUpdate(
                                signalPos, AllBlocks.TRACK_SIGNAL.getDefaultState());
                        var signal = (SignalBlockEntity) level.getBlockEntity(signalPos);
                        RailTestTrack.bind(level, signalPos, signalRail, signal.edgePoint, i == 0);
                        level.setBlockAndUpdate(
                                signalPos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                        var rail = start.north(88 + 4 * i).below();
                        var pos = rail.above().east(2);
                        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                        level.setBlockAndUpdate(pos, AllBlocks.TRACK_STATION.getDefaultState());
                        stations[i] = (StationBlockEntity) level.getBlockEntity(pos);
                        RailTestTrack.bind(level, pos, rail, stations[i].edgePoint, i == 0);
                    }
                    var cart =
                            level.getStructureManager()
                                    .get(ResourceLocation.parse("loconautics:default_cart"))
                                    .orElseThrow();
                    cart.placeInWorld(
                            level, start, start, new StructurePlaceSettings(), level.random, 3);
                    var seat = start.above().south();
                    level.setBlockAndUpdate(
                            seat,
                            AllBlocks.BLAZE_BURNER
                                    .getDefaultState()
                                    .setValue(
                                            BlazeBurnerBlock.HEAT_LEVEL,
                                            BlazeBurnerBlock.HeatLevel.SMOULDERING));
                    ((BlazeBurnerBlockEntity) level.getBlockEntity(seat)).hat = true;
                    level.addFreshEntity(
                            new SuperGlueEntity(
                                    level,
                                    new AABB(start).minmax(new AABB(start.south(4).above()))));
                });
        helper.runAtTickTime(
                135,
                () -> {
                    for (var station : stations) station.getStation().name = destination;
                    train[0] =
                            SableTrainSpawner.assembleAt(
                                    level, start, new Vec3(0, 0, 1), null, "Counter timetable");
                    helper.assertTrue(
                            train[0] != null && train[0].car().bogeys().size() == 2,
                            "expected assembled driving cart");
                    shortSection[0] = WheelShuntGameTest.check(helper, joints, Set.of());
                    NeoForge.EVENT_BUS.addListener(EventPriority.LOW, PhysicalRailContactsEvent.class, contacts);
                    NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, finished);
                });
        var transmission = new TransmissionBlockEntity[1];
        helper.runAtTickTime(
                155,
                () -> {
                    var cart = train[0];
                    transmission[0] =
                            LocomotiveHardware.drivetrain(SableTrainDriver.axleSub(cart))
                                    .transmission();
                    var cc = CcControl.claim(cart.id());
                    cc.setTargetSpeed(-.1);
                    cc.setAccel(0d);
                });
        helper.runAtTickTime(
                170,
                () -> {
                    helper.assertTrue(
                            transmission[0].isComputerDriven()
                                    && transmission[0].isComputerReversed(),
                            "CC did not engage reverse on the cart transmission");
                    var controls = LoconauticsDriveAdapter.controls(train[0]).orElseThrow();
                    controls.submit(cab, new CabCommand(CabCommand.Reverser.FORWARD, 1, 4, 4));
                    controls.select(cab);
                });
        helper.runAtTickTime(
                179,
                () -> {
                    helper.assertTrue(
                            !transmission[0].isComputerDriven()
                                    && !transmission[0].isComputerReversed(),
                            "CC transmission drive survived TDS takeover");
                    LoconauticsDriveAdapter.controls(train[0]).orElseThrow().release();
                    NativeTestControls.mode(
                            train[0],
                            cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TractionMode
                                    .NATIVE);
                });
        helper.runAtTickTime(
                191,
                () -> {
                    helper.assertTrue(
                            transmission[0].isComputerDriven()
                                    && transmission[0].isComputerReversed(),
                            "CC did not regain control after release");
                    CcControl.release(train[0].id());
                });
        helper.runAtTickTime(
                200,
                () -> {
                    var instruction = new DestinationInstruction();
                    instruction.getData().putString("Text", destination);
                    var schedule =
                            new Schedule(
                                    List.of(new ScheduleEntry(instruction, List.of())), false, 0);
                    runtime[0] = SableScheduleRuntime.assign(train[0].id(), schedule);
                });
        helper.onEachTick(
                () -> {
                    if (runtime[0] == null || runtime[0].train() == null) return;
                    var cart = train[0];
                    var sensor =
                            ((AxleCounterBlockEntity) level.getBlockEntity(start.north(16).east(2)))
                                    .counter();
                    AxleCounterTrace.sample(helper, "loconautics_live", "head", sensor, true);
                    double travelled = start.getZ() - cart.car().carriage().center().z;
                    if (travelled < 10) return;
                    var controls = LoconauticsDriveAdapter.controls(cart).orElseThrow();
                    if (!coasting[0]) {
                        NativeTestControls.mode(
                                cart,
                                cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                        .TractionMode.LATTICE);
                        controls.submit(cab, new CabCommand(CabCommand.Reverser.NEUTRAL, 0, 4, 4));
                        controls.select(cab);
                        coasting[0] = true;
                    }
                    if (!released[0]) {
                        for (var bogey : cart.car().bogeys()) {
                            var rail = bogey.rail();
                            helper.assertTrue(
                                    Math.min(rail.leadingPos().z, rail.trailingPos().z)
                                            > start.getZ() - 48,
                                    "TDS coast passed the red signal");
                        }
                        boolean held =
                                runtime[0].heldAtSignal() || TrainSignals.consistHeldAtRed(cart);
                        heldTicks[0] =
                                held && travelled > 25 && Math.abs(cart.speed()) < .001
                                        ? heldTicks[0] + 1
                                        : 0;
                        if (heldTicks[0] < 10) return;
                        controls.release();
                        NativeTestControls.mode(
                                cart,
                                cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem
                                        .TractionMode.NATIVE);
                        for (int side : new int[] {-2, 2})
                            level.removeBlock(start.north(48).east(side).above(), false);
                        released[0] = true;
                        return;
                    }
                    if (travelled < 54) return;
                    NeoForge.EVENT_BUS.unregister(contacts);
                    NeoForge.EVENT_BUS.unregister(finished);
                    helper.assertTrue(!cart.isGhost(), "Expected an embodied crossing");
                    helper.assertTrue(sweptOnly[0] > 0, "missed the committed sweep of a short circuit");
                    WheelShuntGameTest.check(helper, joints, Set.of());
                    System.out.println("LOCONAUTICS_SWEEP sweptOnlyTicks=" + sweptOnly[0]);
                    helper.assertTrue(
                            Math.max(sensor.forward(), sensor.reverse()) == 4
                                    && Math.min(sensor.forward(), sensor.reverse()) == 0,
                            "Expected four embodied axles, observed "
                                    + sensor.forward()
                                    + "/"
                                    + sensor.reverse());
                    System.out.println("AXLE_COUNTER embodied timetable outward=4");
                    SableScheduleRuntime.clear(cart.id());
                    SableTrainSpawner.remove(cart);
                    for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
                    helper.succeed();
                });
    }
}
