package cn.kycraft.kuayue.interlocking.signal;

import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounterBlockEntity;

import com.lycoris.loconautics.trainphysics.SableTrain;
import com.lycoris.loconautics.trainphysics.drive.SableTrainDriver;
import com.lycoris.loconautics.trainphysics.spawn.SableTrainSpawner;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.track.*;

import cn.kycraft.lattice.create.compat.drive.LoconauticsDriveAdapter;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.drive.TrainDrivingControl;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class AxleCounterGameTest {
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 1800)
    public static void fourAxlesAcrossUnloadedCounter(GameTestHelper helper) {
        new Run(helper).start();
    }

    private static final class Run {
        final GameTestHelper helper;
        final ServerLevel level;
        final BlockPos origin, rail, block;
        final Set<ChunkPos> tickets = new HashSet<>();
        final UUID cab = UUID.randomUUID();
        SableTrain cart;
        TrainDrivingControl controls;
        AxleCounter counter, opposite;
        boolean positive;

        Run(GameTestHelper helper) {
            this.helper = helper;
            level = helper.getLevel();
            origin = RailTestTrack.fixtureOrigin(helper).offset(520, 16, 520);
            rail = origin.south(9).below();
            block = rail.east(2).above();
        }

        void start() {
            helper.onEachTick(
                    () -> {
                        if (counter != null)
                            AxleCounterTrace.sample(
                                    helper,
                                    cart.isGhost() ? "loconautics_ghost" : "loconautics_reload",
                                    "head",
                                    counter,
                                    loaded());
                    });
            for (int z = -75; z <= 75; z++) {
                var pos = origin.south(z).below();
                force(new ChunkPos(pos));
                level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(
                        pos,
                        AllBlocks.TRACK
                                .getDefaultState()
                                .setValue(TrackBlock.SHAPE, TrackShape.ZO));
            }
            helper.startSequence()
                    .thenIdle(40)
                    .thenExecute(
                            () -> {
                                for (int i = 0; i < 2; i++) {
                                    var pos = block.south(i);
                                    level.setBlockAndUpdate(
                                            pos,
                                            SignalModule.AXLE_COUNTER
                                                    .getBlock()
                                                    .getEntry()
                                                    .defaultBlockState());
                                    var detector =
                                            (AxleCounterBlockEntity) level.getBlockEntity(pos);
                                    RailTestTrack.bind(
                                            level,
                                            pos,
                                            rail.south(i),
                                            detector.getBehaviour(TrackTargetingBehaviour.TYPE),
                                            i == 0);
                                }
                                var template =
                                        level.getStructureManager()
                                                .get(
                                                        ResourceLocation.parse(
                                                                "loconautics:default_cart"))
                                                .orElseThrow();
                                template.placeInWorld(
                                        level,
                                        origin,
                                        origin,
                                        new StructurePlaceSettings(),
                                        level.random,
                                        3);
                                level.addFreshEntity(
                                        new SuperGlueEntity(
                                                level,
                                                new AABB(origin)
                                                        .minmax(
                                                                new AABB(
                                                                        origin.south(4).above()))));
                                cart =
                                        SableTrainSpawner.assembleAt(
                                                level,
                                                origin,
                                                new Vec3(0, 0, 1),
                                                null,
                                                "Axle counter test");
                            })
                    .thenIdle(15)
                    .thenExecute(
                            () -> {
                                counter = be().counter();
                                opposite =
                                        ((AxleCounterBlockEntity)
                                                        level.getBlockEntity(block.south()))
                                                .counter();
                                helper.assertTrue(
                                        counter != null
                                                && cart != null
                                                && cart.car().bogeys().size() == 2,
                                        "Missing sensor or train");
                                SableTrainDriver.controllerIn(cart).setCurrentPower(10);
                                controls = LoconauticsDriveAdapter.controls(cart).orElseThrow();
                                command(0, -4);
                                controls.select(cab);
                            })
                    .thenWaitUntil(
                            () ->
                                    helper.assertTrue(
                                            cart.ghostCruise() > 0, "Waiting for drivetrain"))
                    .thenExecute(this::release)
                    .thenWaitUntil(
                            () ->
                                    helper.assertTrue(
                                            cart.isGhost() && !loaded(),
                                            "Waiting for sensor chunk and body to unload"))
                    .thenExecute(
                            () -> {
                                counts(0, 0);
                                command(1, 1);
                            })
                    .thenWaitUntil(
                            () ->
                                    helper.assertTrue(
                                            axleZ() > rail.getZ() + 5,
                                            "Waiting for four forward crossings"))
                    .thenExecute(
                            () -> {
                                helper.assertTrue(
                                        cart.isGhost() && !loaded(),
                                        "Counter was reloaded to count");
                                positive = counter.forward() == 4;
                                counts(positive ? 4 : 0, positive ? 0 : 4);
                                command(0, -4);
                            })
                    .thenWaitUntil(
                            () -> helper.assertTrue(cart.speed() == 0, "Waiting for standstill"))
                    .thenIdle(10)
                    .thenExecute(
                            () -> {
                                counts(positive ? 4 : 0, positive ? 0 : 4);
                                command(-1, 1);
                            })
                    .thenWaitUntil(
                            () ->
                                    helper.assertTrue(
                                            axleZ() < rail.getZ() - 6,
                                            "Waiting for four reverse crossings"))
                    .thenExecute(
                            () -> {
                                counts(4, 4);
                                helper.assertTrue(
                                        !loaded() && cart.isGhost(),
                                        "Expected offline counts before reloading");
                                command(0, -4);
                            })
                    .thenWaitUntil(
                            () -> helper.assertTrue(cart.speed() == 0, "Waiting to re-embody"))
                    .thenExecute(
                            () -> {
                                var axle =
                                        new ChunkPos(
                                                BlockPos.containing(
                                                        cart.car()
                                                                .bogeys()
                                                                .getFirst()
                                                                .rail()
                                                                .leadingPos()));
                                var sensor = new ChunkPos(block);
                                for (int z = Math.min(axle.z, sensor.z);
                                        z <= Math.max(axle.z, sensor.z);
                                        z++) force(new ChunkPos(sensor.x, z));
                                for (int x = -2; x <= 2; x++)
                                    for (int z = -2; z <= 2; z++)
                                        force(new ChunkPos(axle.x + x, axle.z + z));
                            })
                    .thenWaitUntil(
                            () ->
                                    helper.assertTrue(
                                            !cart.isGhost()
                                                    && be() != null
                                                    && be().counter() != null
                                                    && SableTrainDriver.controllerIn(cart) != null,
                                            "Waiting for restored body and wayside block"))
                    .thenExecute(
                            () -> {
                                counter = be().counter();
                                opposite =
                                        ((AxleCounterBlockEntity)
                                                        level.getBlockEntity(block.south()))
                                                .counter();
                                counts(4, 4);
                                var saved = new CompoundTag();
                                var dimensions = new DimensionPalette();
                                counter.write(saved, level.registryAccess(), dimensions);
                                var restored = new AxleCounter();
                                restored.read(saved, level.registryAccess(), false, dimensions);
                                helper.assertTrue(
                                        restored.forward() == counter.forward()
                                                && restored.reverse() == counter.reverse(),
                                        "Graph NBT lost counts");
                                System.out.println(
                                        "AXLE_COUNTER ghost outward=4 return=4; re-embodiment,"
                                                + " opposite orientation and graph NBT verified");
                                NativeTestControls.controls(cart).release();
                                SableTrainSpawner.remove(cart);
                                level.removeBlock(block, false);
                                level.removeBlock(block.south(), false);
                                release();
                            })
                    .thenSucceed();
        }

        void counts(long forward, long reverse) {
            helper.assertTrue(
                    opposite != null
                            && opposite.forward() == reverse
                            && opposite.reverse() == forward,
                    "Oppositely oriented detector disagrees; expected "
                            + reverse
                            + "/"
                            + forward
                            + ", observed "
                            + (opposite == null
                                    ? "missing"
                                    : opposite.forward() + "/" + opposite.reverse()));
            helper.assertTrue(
                    counter.forward() == forward && counter.reverse() == reverse,
                    "Expected "
                            + forward
                            + "/"
                            + reverse
                            + ", observed "
                            + counter.forward()
                            + "/"
                            + counter.reverse());
        }

        double axleZ() {
            return cart.car().bogeys().getFirst().rail().leadingPos().z;
        }

        AxleCounterBlockEntity be() {
            return (AxleCounterBlockEntity) level.getBlockEntity(block);
        }

        boolean loaded() {
            var c = new ChunkPos(block);
            return level.getChunkSource().getChunkNow(c.x, c.z) != null;
        }

        void command(int direction, int notch) {
            controls = NativeTestControls.controls(cart);
            var reverser =
                    direction == 0
                            ? CabCommand.Reverser.NEUTRAL
                            : direction > 0
                                    ? CabCommand.Reverser.FORWARD
                                    : CabCommand.Reverser.REVERSE;
            controls.submit(cab, new CabCommand(reverser, notch, 4, 4));
            controls.select(cab);
        }

        void force(ChunkPos c) {
            if (level.setChunkForced(c.x, c.z, true)) tickets.add(c);
        }

        void release() {
            for (var c : tickets) level.setChunkForced(c.x, c.z, false);
            tickets.clear();
        }
    }
}
