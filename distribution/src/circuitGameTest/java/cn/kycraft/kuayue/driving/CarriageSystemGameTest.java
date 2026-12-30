package cn.kycraft.kuayue.driving;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.attachment.*;
import cn.kycraft.kuayue.coupling.conductor.TrainConductorScanner;
import cn.kycraft.kuayue.coupling.conductor.TrainConsistOperations;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.diagnostics.*;
import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;
import cn.kycraft.lattice.create.content.train.drive.TrainDynamicsSystem;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.entity.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

public class CarriageSystemGameTest {
    private static Train single(Carriage car) {
        return new Train(
                UUID.randomUUID(),
                null,
                null,
                new ArrayList<>(List.of(car)),
                new ArrayList<>(),
                true,
                0);
    }

    private static Train unit(boolean front, EndPort port) {
        var train =
                single(
                        new Carriage(
                                new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null),
                                null,
                                0));
        var data = new CarriageAdditionalData(1, 1, BlockPos.ZERO);
        data.extremitiesInitialized = true;
        data.ports.install(BlockPos.ZERO, front, port);
        CouplingDeviceSystem.getOrCreate(train).replaceCarriages(List.of(data));
        return train;
    }

    private static void join(GameTestHelper h, Train a, Train b) {
        var left = CouplingDeviceSystem.getOrCreate(a);
        var right = CouplingDeviceSystem.getOrCreate(b);
        var moving = b.carriages.getFirst();
        a.carriages.add(moving);
        a.carriageSpacing.add(4);
        moving.setTrain(a);
        h.assertTrue(
                TrainConsistOperations.mergeCouplingDevices(a.id, left, right, false, false, null),
                "Coupling subsystem accepted the merge");
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void modelSocketsShareTheCarriageScanner(GameTestHelper h) {
        var car =
                new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0);
        var train = single(car);
        var ids =
                List.of(
                        "df11_cowcatcher",
                        "df5_cowcatcher",
                        "hxd3d_cowcatcher",
                        "freight_c70_end_face",
                        "freight_nx70_end_face",
                        "22_coupler",
                        "new_coupler_25k_1",
                        "new_coupler_25k_2");
        int checked = 0;
        for (var id : ids) {
            var key = ResourceLocation.parse("kuayue:" + id);
            var host = BuiltInRegistries.BLOCK.get(key);
            var layout = EndLayout.get(key);
            h.assertTrue(
                    !host.defaultBlockState().isAir()
                            && EndLayout.of(host.defaultBlockState()) == layout,
                    "Loaded train part " + id);
            for (var assembly : Direction.Plane.HORIZONTAL) {
                var blocks = new LinkedHashMap<BlockPos, StructureBlockInfo>();
                for (var end : List.of(assembly, assembly.getOpposite())) {
                    var pos = BlockPos.ZERO.relative(end, 3);
                    var state =
                            host.defaultBlockState()
                                    .setValue(
                                            EndFittingBlock.FACING,
                                            layout.facesIn() ? end.getOpposite() : end);
                    blocks.put(pos, new StructureBlockInfo(pos, state, null));
                }
                var first = TrainConductorScanner.scan(train, car, blocks, assembly, null);
                h.assertTrue(
                        first.ports.all().size() == layout.sockets().size() * 2,
                        "Full socket set on " + id);
                h.assertTrue(
                        first.ports
                                        .mechanical(true)
                                        .pos()
                                        .equals(first.getFirstConductor().getLocalPos())
                                && first.ports
                                        .mechanical(false)
                                        .pos()
                                        .equals(first.getSecondConductor().getLocalPos()),
                        "Both coupler ends agree on " + id);
                var hose =
                        first.ports.all().stream()
                                .filter(m -> m.port().line() == TrainLine.BRAKE && m.leading())
                                .findFirst()
                                .orElseThrow();
                hose.port().toggleValve();
                var hook = new EndPort(TrainLine.COUPLER);
                var tag = new CompoundTag();
                tag.put("Port", hook.save());
                var out = assembly.getOpposite();
                var pos = BlockPos.ZERO.relative(out, 4);
                blocks.put(
                        pos,
                        new StructureBlockInfo(
                                pos,
                                BuiltInRegistries.BLOCK
                                        .get(TrainLine.COUPLER.id())
                                        .defaultBlockState()
                                        .setValue(EndFittingBlock.FACING, out),
                                tag));
                var second =
                        TrainConductorScanner.scan(
                                train, car, blocks.reversed(), assembly, first.ports);
                h.assertTrue(
                        second.ports.all().size() == first.ports.all().size()
                                && second.ports.mechanical(true).port().id().equals(hook.id())
                                && second.getFirstConductor().getLocalPos().equals(pos),
                        "Exactly one explicit head " + id);
                var valve = second.ports.at(hose.pos(), hose.socket().key()).port();
                h.assertTrue(
                        !valve.open() && valve.id().equals(hose.port().id()),
                        "Independent valve preserved on " + id);
                checked++;
            }
        }
        h.assertTrue(checked == 32, "Eight end layouts in four orientations");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void controlJumperAndLocalProtectionFollowActualCarriages(GameTestHelper h) {
        var tail = new EndPort(TrainLine.CONTROL);
        var head = new EndPort(TrainLine.CONTROL);
        var a = unit(false, tail);
        var b = unit(true, head);
        var train = TrainDeviceManager.getManager(a);
        var first = train.carriages().getFirst();
        var rear = TrainDeviceManager.getManager(b).carriages().getFirst();
        var cabinets = rear.getOrCreateSystem(MonitorModule.DEVICE);
        var oldPosition = rear.location(BlockPos.ZERO);
        var cabId = UUID.randomUUID();
        var cab = first.circuit().registerCab(cabId, "A");
        first.circuit().selectCab(cabId);
        cab.submit(new TrainCircuitSystem.CabInput(CabCommand.Reverser.FORWARD, 1, 0, 0, false));
        // Report dynamics before consist merge: cross-train rebinding must clear stale equipment
        // so the rear carriage cannot draw traction until it re-reports on the new consist (A12-020).
        rear.reportDynamics(
                new TrainDynamicsSystem.CarEquipment(
                        40000, List.of(new TrainDynamicsSystem.Axle(80000, 120000)), 0, 400));
        join(h, a, b);
        train.remapConsistIfNeeded();
        tail.toggle(head);
        train.prepareControl(null, 1);
        h.assertTrue(
                rear.equipment() == null
                        && rear.circuit().resolution().command().traction() == 0,
                "Consist change clears stale pre-merge dynamics; no traction without fresh report");
        tail.toggle(head);
        // Re-report powered rear car on the current consist before exercising the control jumper.
        rear.reportDynamics(
                new TrainDynamicsSystem.CarEquipment(
                        40000, List.of(new TrainDynamicsSystem.Axle(80000, 120000)), 0, 400));
        train.prepareControl(null, 2);
        h.assertTrue(
                rear == train.carriages().getLast()
                        && rear.index() == 1
                        && oldPosition.equals(rear.location(BlockPos.ZERO))
                        && rear.getSystem(MonitorModule.DEVICE) == cabinets,
                "CDS identity survives merge");
        h.assertTrue(
                first.circuit().resolution().command().traction() == 1
                        && rear.circuit().resolution().command().traction() == 0,
                "Coupling alone cannot send traction");
        tail.toggle(head);
        train.prepareControl(null, 3);
        h.assertTrue(
                rear.circuit().resolution().command().traction() == 1,
                "Only paired physical control ends pass the request");
        tail.toggle(head);
        train.prepareControl(null, 4);
        h.assertTrue(
                rear.circuit().resolution().command().traction() == 0
                        && first.circuit().resolution().command().traction() == 1,
                "Breaking a single end removes the remote command on the next tick");
        tail.toggle(head);
        var hostId = UUID.randomUUID();
        rear.circuit()
                .registerMonitor(hostId, "LKJ")
                .drive(new TrainCircuitSystem.MonitorOutput(true, 1, true));
        train.prepareControl(null, 5);
        h.assertTrue(
                rear.circuit().resolution().emergency()
                        && !first.circuit().resolution().emergency(),
                "Local LKJ protects its own receiver");
        var separated = single(a.carriages.removeLast());
        a.carriageSpacing.clear();
        train.markConsistDirty();
        h.assertTrue(
                TrainConsistOperations.divideCouplingDevices(
                        a.id,
                        separated.id,
                        CouplingDeviceSystem.getOrCreate(a),
                        CouplingDeviceSystem.getOrCreate(separated),
                        0,
                        false),
                "Separate the trailing unit");
        var back = TrainDeviceManager.getManager(separated);
        back.prepareControl(null, 6);
        h.assertTrue(
                head.mate() == null
                        && tail.mate() == null
                        && back.carriages().getFirst() == rear
                        && train.findCarriage(rear.id()) == null
                        && rear.getSystem(MonitorModule.DEVICE) == cabinets
                        && rear.circuit().resolution().emergency(),
                "Split drops cable and preserves equipment and emergency latch");
        join(h, a, separated);
        train.prepareControl(null, 7);
        h.assertTrue(
                !train.controlConnected(first.id(), rear.id())
                        && CarriagePorts.TYPE.get(rear).at(BlockPos.ZERO).port() == head,
                "Re-coupling retains the original fitting without reconnecting the jumper");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void sharedBlockRetainsEachHalf(GameTestHelper h) {
        var pos = h.absolutePos(BlockPos.ZERO.above());
        var level = h.getLevel();
        var a = new EndPort(TrainLine.BRAKE);
        var b = new EndPort(TrainLine.RESERVOIR);
        b.toggleValve();
        var state =
                EndFittingBlock.of(TrainLine.BRAKE)
                        .defaultBlockState()
                        .setValue(EndFittingBlock.FACING, Direction.EAST);
        level.setBlock(pos, state, 3);
        var mount = (FittingEntity) level.getBlockEntity(pos);
        mount.install(Direction.EAST, a, false);
        mount.install(Direction.WEST, b, true);
        h.assertTrue(a.coupled(b) && !a.passes(b), "Closed cock on a crossed pair");
        h.assertTrue(
                mount.take(Direction.EAST, false) == a, "First half comes back without conversion");
        var survivor = (FittingEntity) level.getBlockEntity(pos);
        h.assertTrue(
                survivor.port(Direction.WEST) == b
                        && !b.open()
                        && b.mate() == null
                        && level.getBlockState(pos).is(EndFittingBlock.of(TrainLine.RESERVOIR)),
                "Surviving half keeps pipe and cock");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 150)
    public static void pneumaticApplicationFollowsTheHose(GameTestHelper h) {
        var tail = new EndPort(TrainLine.BRAKE);
        var head = new EndPort(TrainLine.BRAKE);
        var a = unit(false, tail);
        var b = unit(true, head);
        join(h, a, b);
        var tds = TrainDeviceManager.getManager(a);
        var first = tds.carriages().getFirst();
        var rear = tds.carriages().getLast();
        var id = UUID.randomUUID();
        var cab = first.circuit().registerCab(id, "A");
        first.circuit().selectCab(id);
        cab.submit(TrainCircuitSystem.CabInput.idle());
        var lead = first.circuit().lines();
        var trailing = rear.circuit().lines();
        var pump = lead.provide(COMPRESSOR, () -> 1);
        lead.provide(DISTRIBUTOR, () -> 1);
        trailing.provide(DISTRIBUTOR, () -> 1);
        var supply = new EndPort(TrainLine.RESERVOIR);
        var receiver = new EndPort(TrainLine.RESERVOIR);
        CarriagePorts.TYPE.get(first).install(BlockPos.ZERO.above(), false, supply);
        CarriagePorts.TYPE.get(rear).install(BlockPos.ZERO.above(), true, receiver);
        tail.toggle(head);
        supply.toggle(receiver);
        int tick = 0;
        for (int i = 0; i < 3800; i++) tds.prepareControl(null, ++tick);
        h.assertTrue(
                trailing.read(BRAKE_PIPE) > 499
                        && trailing.read(MAIN_PIPE) > 750
                        && trailing.read(CYLINDER) == 0,
                "Trailed car charges with no electrical connection");
        double p = lead.read(MAIN_RESERVOIR);
        tds.prepareControl(null, tick);
        h.assertTrue(lead.read(MAIN_RESERVOIR) == p, "Two backends cannot double-step");
        head.toggleValve();
        cab.submit(new TrainCircuitSystem.CabInput(CabCommand.Reverser.NEUTRAL, 0, 0, 1, false));
        for (int i = 0; i < 250; i++) tds.prepareControl(null, ++tick);
        h.assertTrue(
                lead.read(CYLINDER) > 345
                        && trailing.read(CYLINDER) == 0
                        && trailing.read(BRAKE_PIPE) > 499
                        && lead.read(BRAKE_PIPE) > 359,
                "One closed cock seals both sides");
        h.assertTrue(
                tds.circuit().carriageBrake(first.id()) > .75
                        && tds.circuit().carriageBrake(rear.id()) == 0,
                "No consist-wide substitution for per-car force");
        cab.submit(TrainCircuitSystem.CabInput.idle());
        for (int i = 0; i < 300; i++) tds.prepareControl(null, ++tick);
        head.toggleValve();
        cab.submit(new TrainCircuitSystem.CabInput(CabCommand.Reverser.NEUTRAL, 0, 0, .5, false));
        tds.prepareControl(null, ++tick);
        h.assertTrue(trailing.read(CYLINDER) == 0, "No instantaneous remote brakes");
        for (int i = 0; i < 180; i++) tds.prepareControl(null, ++tick);
        h.assertTrue(
                trailing.read(CYLINDER) > 169 && trailing.read(CYLINDER) < 181,
                "Service follows train pipe");
        cab.submit(TrainCircuitSystem.CabInput.idle());
        for (int i = 0; i < 300; i++) tds.prepareControl(null, ++tick);
        h.assertTrue(trailing.read(CYLINDER) == 0, "Release on recharge");
        tail.toggle(head);
        for (int i = 0; i < 90; i++) tds.prepareControl(null, ++tick);
        h.assertTrue(
                trailing.read(CYLINDER) > 400 && lead.read(CYLINDER) > 400,
                "Separation vents both open ends");
        var cutout = lead.provide(COMPRESSOR_ENABLE, () -> 0);
        tds.prepareControl(null, ++tick);
        h.assertTrue(lead.read(COMPRESSOR_RUNNING) == 0, "TCS isolation");
        cutout.close();
        pump.close();
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 150)
    public static void rearPressureSurvivesOnlyBehindItsOwnClosedCock(GameTestHelper h) {
        for (int flags = 0; flags < 4; flags++) {
            boolean closeFront = (flags & 1) != 0, closeRear = (flags & 2) != 0;
            var tail = new EndPort(TrainLine.BRAKE);
            var head = new EndPort(TrainLine.BRAKE);
            var a = unit(false, tail);
            var b = unit(true, head);
            join(h, a, b);
            var tds = TrainDeviceManager.getManager(a);
            var first = tds.carriages().getFirst();
            var rear = tds.carriages().getLast();
            var lines = rear.circuit().lines();
            var lead = first.circuit().lines();
            lead.provide(COMPRESSOR, () -> 1);
            lead.provide(DISTRIBUTOR, () -> 1);
            lead.provide(MASTER, () -> 1);
            lines.provide(DISTRIBUTOR, () -> 1);
            tail.toggle(head);
            int tick = 0;
            for (int i = 0; i < 3400; i++) tds.prepareControl(null, ++tick);
            double pressure = lines.read(BRAKE_PIPE);
            h.assertTrue(pressure > 499 && lines.read(AUXILIARY) > 499, "Both reservoirs charged");
            if (closeFront) tail.toggleValve();
            if (closeRear) head.toggleValve();
            var detached = single(a.carriages.removeLast());
            a.carriageSpacing.clear();
            tds.markConsistDirty();
            h.assertTrue(
                    TrainConsistOperations.divideCouplingDevices(
                            a.id,
                            detached.id,
                            CouplingDeviceSystem.getOrCreate(a),
                            CouplingDeviceSystem.getOrCreate(detached),
                            0,
                            false),
                    "Physical split");
            var other = TrainDeviceManager.getManager(detached);
            h.assertTrue(
                    other.carriages().getFirst() == rear
                            && other.getTrain() != a
                            && tds.carriages().size() == 1
                            && head.mate() == null
                            && tail.mate() == null,
                    "One CDS transferred to the new train");
            h.assertTrue(
                    lines.read(BRAKE_PIPE) == pressure,
                    "Split itself must not vent the reservoirs");
            for (int i = 0; i < 600; i++) {
                tds.prepareControl(null, ++tick);
                other.prepareControl(null, tick);
            }
            h.assertTrue(
                    closeRear
                            ? Math.abs(lines.read(BRAKE_PIPE) - pressure) < .01
                                    && lines.read(CYLINDER) == 0
                            : lines.read(BRAKE_PIPE) < 1 && lines.read(CYLINDER) > 350,
                    "Only the rear cock seals the detached coach " + flags);
            h.assertTrue(
                    closeFront ? lead.read(BRAKE_PIPE) > 499 : lead.read(BRAKE_PIPE) < 50,
                    "Each open end exhausts independently " + flags);
            join(h, a, detached);
            tds.prepareControl(null, ++tick);
            h.assertTrue(
                    tds.carriages().getLast() == rear
                            && head.mate() == null
                            && head.open() != closeRear,
                    "Rejoining keeps cock positions and hoses apart");
            if (closeRear)
                h.assertTrue(
                        Math.abs(lines.read(BRAKE_PIPE) - pressure) < .01, "No loss on rejoining");
            tail.toggle(head);
            if (closeFront) tail.toggleValve();
            if (closeRear) head.toggleValve();
            for (int i = 0; i < 1600; i++) tds.prepareControl(null, ++tick);
            h.assertTrue(
                    lines.read(BRAKE_PIPE) > 499
                            && lines.read(CYLINDER) == 0
                            && lines.read(AUXILIARY) > 499,
                    "Recharging releases "
                            + flags
                            + " "
                            + lines.read(BRAKE_PIPE)
                            + "/"
                            + lines.read(CYLINDER)
                            + "/"
                            + lines.read(AUXILIARY));
        }
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void twoClicksAndCableInventory(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(BlockPos.ZERO.above());
        var player =
                new net.neoforged.neoforge.common.util.FakePlayer(
                        level, new com.mojang.authlib.GameProfile(UUID.randomUUID(), "Fitter"));
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + 2);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        var left =
                new net.minecraft.world.phys.BlockHitResult(
                        pos.getCenter().relative(Direction.WEST, .28), Direction.SOUTH, pos, false);
        var right =
                new net.minecraft.world.phys.BlockHitResult(
                        pos.getCenter().relative(Direction.EAST, .28), Direction.SOUTH, pos, false);
        var facing = EndFittingBlock.FACING;
        level.setBlock(
                pos,
                EndFittingBlock.of(TrainLine.BRAKE)
                        .defaultBlockState()
                        .setValue(facing, Direction.EAST),
                3);
        var mount = (FittingEntity) level.getBlockEntity(pos);
        var a = new EndPort(TrainLine.BRAKE);
        var b = new EndPort(TrainLine.RESERVOIR);
        mount.install(Direction.EAST, a, false);
        mount.install(Direction.WEST, b, false);
        var leftHose = new net.minecraft.world.phys.BlockHitResult(
                left.getLocation().add(0, -.30, 0), Direction.SOUTH, pos, false);
        var rightHose = new net.minecraft.world.phys.BlockHitResult(
                right.getLocation().add(0, -.30, 0), Direction.SOUTH, pos, false);
        level.getBlockState(pos).useWithoutItem(level, player, leftHose);
        h.assertTrue(a.mate() == null && b.mate() == null && a.open() && b.open(),
                "Selecting the loose hose must leave both cocks open");
        level.getBlockState(pos).useWithoutItem(level, player, rightHose);
        h.assertTrue(a.passes(b), "Crossed hoses must still pass air");
        level.getBlockState(pos).useWithoutItem(level, player, left);
        h.assertTrue(a.coupled(b) && !a.open() && b.open() && !a.passes(b),
                "Closing a cock must interrupt flow without separating the hoses");
        level.getBlockState(pos).useWithoutItem(level, player, left);
        h.assertTrue(a.passes(b), "Reopening the cock must restore flow");
        player.setShiftKeyDown(true);
        level.getBlockState(pos).useWithoutItem(level, player, left);
        player.setShiftKeyDown(false);
        h.assertTrue(a.mate() == null && b.mate() == null, "Sneak use disconnects both ends");
        level.setBlock(
                pos,
                EndFittingBlock.of(TrainLine.CONTROL)
                        .defaultBlockState()
                        .setValue(facing, Direction.EAST),
                3);
        mount = (FittingEntity) level.getBlockEntity(pos);
        var first = new EndPort(TrainLine.CONTROL);
        var second = new EndPort(TrainLine.CONTROL);
        mount.install(Direction.EAST, first, false);
        mount.install(Direction.WEST, second, false);
        level.getBlockState(pos).useWithoutItem(level, player, left);
        h.assertTrue(
                first.exposed() && !second.exposed() && !first.passes(second),
                "Only the clicked lid opens");
        var cable = new net.minecraft.world.item.ItemStack(EndFittings.CABLE.get(), 2);
        player.setItemInHand(hand, cable);
        level.getBlockState(pos).useItemOn(cable, level, player, hand, left);
        h.assertTrue(
                cable.getCount() == 2 && !first.passes(second), "Loose end belongs to the hand");
        level.getBlockState(pos).useItemOn(cable, level, player, hand, left);
        h.assertTrue(
                cable.getCount() == 2 && first.mate() == null,
                "Selecting the first end again cancels");
        level.getBlockState(pos).useItemOn(cable, level, player, hand, left);
        level.getBlockState(pos).useItemOn(cable, level, player, hand, right);
        h.assertTrue(
                cable.getCount() == 1 && first.passes(second),
                "Only a finished jumper takes a cable");
        player.getInventory().selected = 1;
        level.getBlockState(pos).useWithoutItem(level, player, right);
        h.assertTrue(first.passes(second) && player.getInventory().countItem(EndFittings.CABLE.get()) == 1,
                "Ordinary use must keep the jumper in place");
        player.setShiftKeyDown(true);
        level.getBlockState(pos).useWithoutItem(level, player, right);
        player.setShiftKeyDown(false);
        h.assertTrue(
                !first.passes(second)
                        && player.getInventory().countItem(EndFittings.CABLE.get()) == 2,
                "Either side returns exactly one cable");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void testerShowsFlowThroughEachCock(GameTestHelper h) {
        var tail = new EndPort(TrainLine.BRAKE);
        var head = new EndPort(TrainLine.BRAKE);
        var train = unit(false, tail);
        join(h, train, unit(true, head));
        var tds = TrainDeviceManager.getManager(train);
        var first = tds.carriages().getFirst();
        var rear = tds.carriages().getLast();
        var source = first.circuit().lines();
        source.provide(COMPRESSOR, () -> 1);
        source.provide(DISTRIBUTOR, () -> 1);
        source.provide(MASTER, () -> 1);
        var supply = new EndPort(TrainLine.RESERVOIR);
        var receiver = new EndPort(TrainLine.RESERVOIR);
        CarriagePorts.TYPE.get(first).install(BlockPos.ZERO.above(), false, supply);
        CarriagePorts.TYPE.get(rear).install(BlockPos.ZERO.above(), true, receiver);
        tail.toggle(head);
        supply.toggle(receiver);
        int t = 0;
        while (t < 120) tds.prepareControl(null, ++t);
        for (var bus : List.of(VehicleBus.BRAKE, VehicleBus.MAIN)) {
            var out = bus.sample(first).ends().getFirst();
            var in = bus.sample(rear).ends().getFirst();
            h.assertTrue(
                    out.flow() == EndPort.Flow.OUT
                            && in.flow() == EndPort.Flow.IN
                            && out.arrowDirection() == 1
                            && in.arrowDirection() == 1,
                    "Charging moves to the right on both cars");
        }
        while (t < 4000) tds.prepareControl(null, ++t);
        h.assertTrue(
                VehicleBus.BRAKE.sample(rear).ends().getFirst().arrowDirection() == 0
                        && VehicleBus.MAIN.sample(first).ends().getFirst().arrowDirection() == 0,
                "Balanced hoses have no flow arrow");
        source.provide(TRAIN_BRAKE, () -> .7);
        for (int i = 0; i < 10; i++) tds.prepareControl(null, ++t);
        h.assertTrue(
                VehicleBus.BRAKE.sample(first).ends().getFirst().arrowDirection() == -1
                        && VehicleBus.BRAKE.sample(rear).ends().getFirst().arrowDirection() == -1,
                "Brake application reverses train pipe flow");
        head.toggleValve();
        tds.prepareControl(null, ++t);
        h.assertTrue(
                tail.flow() == EndPort.Flow.STILL && head.flow() == EndPort.Flow.STILL,
                "Peer valve blocks both arrows");
        tail.toggle(head);
        head.toggleValve();
        tds.prepareControl(null, ++t);
        h.assertTrue(
                VehicleBus.BRAKE.sample(first).ends().getFirst().arrowDirection() == 1
                        && VehicleBus.BRAKE.sample(rear).ends().getFirst().arrowDirection() == -1,
                "Detached open ends vent outwards");
        supply.toggle(receiver);
        tail.toggle(receiver);
        tds.prepareControl(null, ++t);
        h.assertTrue(
                VehicleBus.BRAKE.sample(first).ends().getFirst().flow() == EndPort.Flow.IN
                        && VehicleBus.MAIN.sample(rear).ends().getFirst().flow()
                                == EndPort.Flow.OUT,
                "Crossed hoses follow actual flow");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void scaleReadsEachCarriageAndHostUsesTotalForceAndMass(GameTestHelper h) {
        var train = unit(false, new EndPort(TrainLine.BRAKE));
        join(h, train, unit(true, new EndPort(TrainLine.BRAKE)));
        var manager = TrainDeviceManager.getManager(train);
        manager.carriages().getFirst().reportDynamics(new TrainDynamicsSystem.CarEquipment(
                40_000, List.of(new TrainDynamicsSystem.Axle(120_000, 180_000)), 0, 0));
        manager.carriages().getLast().reportDynamics(new TrainDynamicsSystem.CarEquipment(
                80_000, List.of(), 0, 0));
        var operator = new LkjPerformanceProbe.Operator(h.getLevel());
        CarriageScale.weigh(operator, manager);
        h.assertTrue(operator.messages.size() == 2, "Scale should give one result per car");
        for (int index = 0; index < 2; index++) {
            var message = operator.messages.get(index).getContents();
            h.assertTrue(message instanceof net.minecraft.network.chat.contents.TranslatableContents text
                    && text.getKey().endsWith(".kg") && text.getArgs()[0].equals(index + 1)
                    && text.getArgs()[1].equals(index == 0 ? "40000.00" : "80000.00"), "Wrong car weight");
        }
        var model = LkjPerformance.automatic(manager, 0,
                cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.Backend.LATTICE, 0);
        h.assertTrue(model.acceleration() == 1 && model.braking() == 1.5, "Incorrect consist ratings");
        System.out.println("LKJ_SCALE two cars 40000 kg + 80000 kg: " + model);
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void vehicleTesterReadsOnlyTheChosenCarriage(GameTestHelper h) {
        EndPort a = new EndPort(TrainLine.BRAKE);
        EndPort b = new EndPort(TrainLine.RESERVOIR);
        var train = unit(false, a);
        join(h, train, unit(true, b));
        a.toggle(b);
        var tds = TrainDeviceManager.getManager(train);
        var front = tds.carriages().getFirst();
        var back = tds.carriages().getLast();
        var sensor = UUID.randomUUID();
        var cab = front.circuit().registerCab(sensor, "调试台");
        var lines = back.circuit().lines();
        var custom = new Line("scope_test");
        var provider = lines.provide(custom, () -> .375);
        h.assertTrue(
                Double.isNaN(VehicleBus.TCS.sample(front).value("scope_test")),
                "TCS leaked from another carriage");
        h.assertTrue(
                VehicleBus.TCS.sample(back).value("scope_test") == .375,
                "Missing extension contact");
        h.assertTrue(
                VehicleBus.TCS.sample(front).devices().stream().anyMatch(d -> d.id().equals(sensor))
                        && VehicleBus.TCS.sample(back).devices().stream()
                                .noneMatch(d -> d.id().equals(sensor)),
                "Cab at wrong end");
        var hose = VehicleBus.BRAKE.sample(front).ends().getFirst();
        h.assertTrue(
                !hose.front() && hose.passes() && hose.peer().equals(TrainLine.RESERVOIR.id()),
                "Crossed pipe not identified");
        b.toggleValve();
        var closed = VehicleBus.MAIN.sample(back).ends().getFirst();
        hose = VehicleBus.BRAKE.sample(front).ends().getFirst();
        h.assertTrue(
                closed.front() && !closed.open() && hose.open() && !hose.passes() && hose.linked(),
                "Valve and continuity are independent");
        var tis =
                new ArrayList<
                        cn.kycraft.lattice.create.content.train.security.CarriageEventBus
                                .Traffic>();
        var stop = front.information().observe(tis::add);
        tds.prepareControl(null, 10);
        h.assertTrue(
                tis.stream()
                        .anyMatch(
                                e ->
                                        e.payload()
                                                instanceof
                                                cn.kycraft.kuayue.coupling.air.CarriageAir.Reading),
                "TIS has no air data");
        stop.run();
        b.toggleValve();
        front.circuit().lines().provide(COMPRESSOR, () -> 1);
        front.circuit().lines().provide(MASTER, () -> 1);
        front.circuit().lines().provide(DISTRIBUTOR, () -> 1);
        for (int i = 11; i < 110; i++) tds.prepareControl(null, i);
        h.assertTrue(
                VehicleBus.MAIN.sample(back).ends().getFirst().flow() == EndPort.Flow.IN,
                "Nonzero flow on packet roundtrip");
        var frame =
                new VehiclePackets.Update(
                        42,
                        back.id(),
                        1,
                        2,
                        false,
                        "清河",
                        List.of(VehicleBus.POWER.id),
                        List.of(VehicleBus.TCS.sample(back), VehicleBus.MAIN.sample(back)),
                        List.of(
                                new VehiclePackets.Event(
                                        VehicleBus.TIS.id,
                                        10,
                                        1,
                                        sensor,
                                        VehicleBus.BRAKE.id,
                                        "诊断")));
        var bytes =
                new net.minecraft.network.RegistryFriendlyByteBuf(
                        io.netty.buffer.Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            VehiclePackets.write(bytes, frame);
            h.assertTrue(
                    frame.equals(VehiclePackets.read(bytes)) && !bytes.isReadable(),
                    "Tester payload must roundtrip");
        } finally {
            bytes.release();
        }
        provider.close();
        cab.close();
        h.assertTrue(
                Double.isNaN(VehicleBus.TCS.sample(back).value("scope_test")),
                "Unplugged extension lingered");
        h.succeed();
    }

    /** A saved index may not move fittings between cars or allow a partial split. */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void splitRequiresThePhysicalCarriageOrder(GameTestHelper h) {
        var cars = new ArrayList<Carriage>();
        var rows = new ArrayList<CarriageAdditionalData>();
        for (int i = 0; i < 2; i++) {
            cars.add(new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
            var data = new CarriageAdditionalData(1, 1, BlockPos.ZERO);
            data.extremitiesInitialized = true;
            rows.add(data);
        }
        var train = new Train(UUID.randomUUID(), null, null, cars, new ArrayList<>(List.of(4)), true, 0);
        var railway = new com.simibubi.create.content.trains.GlobalRailwayManager();
        railway.cleanUp();
        railway.trains.put(train.id, train);
        var system = CouplingDeviceSystem.getOrCreate(train);
        system.replaceCarriages(rows);
        var saved = new CompoundTag();
        system.write(saved);
        system.read(saved);
        h.assertTrue(system.isIndexedFor(train), "A matching saved index survives loading");
        Collections.swap(train.carriages, 0, 1);
        var first = train.carriages.getFirst();
        system.read(saved);
        h.assertTrue(!system.isIndexedFor(train), "Equal count does not imply matching identity");
        var next = TrainConsistOperations.divideCreateTrainsInManager(
                railway, train.id, UUID.randomUUID(), 0, false);
        h.assertTrue(next == null && railway.trains.size() == 1 && train.carriages.size() == 2
                        && train.carriages.getFirst() == first && train.carriageSpacing.equals(List.of(4)),
                "No live bodies to repair index, original consist stays intact");
        h.succeed();
    }

    /** The same physical display must survive two clients joining and leaving out of order. */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void nearbyViewersShareTheLiveScreen(GameTestHelper h) {
        var id = UUID.randomUUID();
        var display = new LkjInstrument(id, new CompoundTag());
        var state = display.state();
        var first = new LkjCurveSync.Receiver();
        var second = new LkjCurveSync.Receiver();
        var screen = display.broadcast();
        var type = BuiltinDevices.LKJ_DISPLAY.id();
        var pos = BlockPos.ZERO;
        state.session.key("settings", new LkjState());
        state.session.focus(1);
        state.session.draft.set(LkjSettings.Field.DRIVER, "328");
        var start = screen.frame(1, Set.of(21), 13, pos, id, type, 1, display);
        var before = readScreen(h, start, first);
        h.assertTrue(before.page() == LkjSession.Page.SETTINGS && before.focus() == 1
                        && "328".equals(before.parameters(true).get(LkjSettings.Field.DRIVER)),
                "First viewer gets the menu, cursor and draft");
        h.assertTrue(state.observers == 0 && state.screenVisible, "Watching grants no controls");
        h.assertTrue(screen.frame(2, Set.of(21), 13, pos, id, type, 1, display) == null,
                "Unchanged screen is not transmitted every tick");
        var joined = screen.frame(3, Set.of(21, 22), 13, pos, id, type, 1, display);
        h.assertTrue(before.dashboard().equals(readScreen(h, joined, second).dashboard())
                        && before.dashboard().equals(readScreen(h, joined, first).dashboard()),
                "Both viewers receive the same baseline");
        state.session.draft.set(LkjSettings.Field.DRIVER, "854");
        var after = readScreen(h, screen.frame(4, Set.of(22), 13, pos, id, type, 1, display), second);
        h.assertTrue(state.screenVisible && "854".equals(after.parameters(true).get(LkjSettings.Field.DRIVER)),
                "Second viewer stays up to date after the first leaves");
        h.assertTrue(screen.frame(5, Set.of(), 13, pos, id, type, 1, display) == null && !state.watching(),
                "Last viewer leaving stops the subscription");
        state.session.key("cancel", new LkjState());
        var back = screen.frame(6, Set.of(21), 13, pos, id, type, 1, display);
        h.assertTrue(readScreen(h, back, new LkjCurveSync.Receiver()).page() == LkjSession.Page.MAIN,
                "Returning viewer gets the current page");
        display.close();
        h.succeed();
    }

    private static LkjDisplayData.View readScreen(GameTestHelper h, CabPackets.Screen frame,
            LkjCurveSync.Receiver receiver) {
        var bytes = new net.minecraft.network.RegistryFriendlyByteBuf(
                io.netty.buffer.Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
        try {
            CabPackets.writeScreen(bytes, frame);
            var delivered = CabPackets.readScreen(bytes);
            h.assertTrue(frame.equals(delivered) && !bytes.isReadable(), "Complete physical display packet");
            bytes.clear();
            bytes.writeBytes(delivered.instrument().data().getByteArray("View"));
            var view = LkjDisplayData.read(bytes).resolve(receiver);
            h.assertTrue(!bytes.isReadable(), "Display packet uses the same codec as the cab menu");
            return view;
        } finally {
            bytes.release();
        }
    }
}
