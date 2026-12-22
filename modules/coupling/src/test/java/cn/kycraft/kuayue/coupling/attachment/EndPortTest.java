package cn.kycraft.kuayue.coupling.attachment;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.List;

class EndPortTest {
    private static CarriagePorts reload(CarriagePorts original) {
        var tag = new CompoundTag();
        original.write(tag);
        var result = new CarriagePorts();
        result.read(tag);
        return result;
    }

    @Test
    void aClosedValveIsNotAnUncoupledHose() {
        var a = new EndPort(TrainLine.BRAKE);
        var b = new EndPort(TrainLine.BRAKE);
        var x = new EndPort(TrainLine.RESERVOIR);
        assertTrue(a.line().fits(x.line()));
        assertThrows(IllegalArgumentException.class, () -> a.toggle(a));
        a.toggle(b);
        b.toggleValve();
        assertTrue(a.open());
        assertFalse(b.open());
        assertTrue(b.coupled(a));
        assertFalse(a.passes(b));
        var restored = EndPort.read(b.save());
        assertTrue(restored.coupled(a));
        assertFalse(restored.open());
        restored.toggleValve();
        assertTrue(a.passes(restored));
        restored.toggle(a);
        assertFalse(a.coupled(restored));
        assertFalse(a.coupled(b));
        assertTrue(restored.open());
    }

    @Test
    void communicationIsIndependentAndEachJointMustBePaired() {
        var cars = List.of(new CarriagePorts(), new CarriagePorts(), new CarriagePorts());
        for (int i = 0; i < 2; i++) {
            var a = new EndPort(TrainLine.INFORMATION);
            var b = new EndPort(TrainLine.INFORMATION);
            cars.get(i).install(BlockPos.ZERO, false, a);
            cars.get(i + 1).install(BlockPos.ZERO.east(), true, b);
            if (i == 1) assertFalse(CarriagePorts.reachable(cars, 0, 2, TrainLine.INFORMATION));
            a.toggle(b);
        }
        var loaded = cars.stream().map(EndPortTest::reload).toList();
        assertTrue(CarriagePorts.reachable(loaded, 2, 0, TrainLine.INFORMATION));
        assertFalse(CarriagePorts.reachable(loaded, 0, 2, TrainLine.CONTROL));
        loaded.get(1).disconnect(true);
        loaded.get(0).disconnect(false);
        assertFalse(CarriagePorts.reachable(loaded, 0, 2, TrainLine.INFORMATION));
        assertTrue(CarriagePorts.reachable(loaded, 2, 1, TrainLine.INFORMATION));
    }

    @Test
    void aFlippedCarriageKeepsTheFittingAndValveOnTheSamePhysicalEnd() {
        var mounts = new CarriagePorts();
        var position = new BlockPos(2, 4, 1);
        var valve = new EndPort(TrainLine.BRAKE);
        valve.toggleValve();
        mounts.install(position, true, valve);
        mounts.reverse(p -> p.offset(-4, 0, -2));
        var saved = reload(mounts);
        assertNull(saved.at(position));
        var moved = saved.at(new BlockPos(-2, 4, -1));
        assertFalse(moved.leading());
        assertEquals(valve.id(), moved.port().id());
        assertFalse(moved.port().open());
    }

    @Test
    void mechanicalCouplingNeverCreatesAnAirOrControlConnection() {
        var first = new CarriagePorts();
        var second = new CarriagePorts();
        int row = 0;
        for (var line : TrainLine.types()) {
            var slot = BlockPos.ZERO.above(row++);
            first.install(slot, false, new EndPort(line));
            second.install(slot, true, new EndPort(line));
        }
        first.joinMechanical(second);
        first.joinMechanical(second);
        for (var line : TrainLine.types())
            assertEquals(line.mechanical(), first.passesTo(second, line));
        first.disconnect(false);
        second.disconnect(true);
        for (var line : TrainLine.types()) assertFalse(first.passesTo(second, line));
    }

    @Test
    void allThreeCarriageControlHoseAndValveCombinations() {
        for (int mask = 0; mask < 256; mask++) {
            var cars = List.of(new CarriagePorts(), new CarriagePorts(), new CarriagePorts());
            for (int joint = 0; joint < 2; joint++) {
                int bits = (mask >> (joint * 4)) & 15;
                var a = new EndPort(TrainLine.BRAKE);
                var b = new EndPort(TrainLine.BRAKE);
                var x = new EndPort(TrainLine.CONTROL);
                var y = new EndPort(TrainLine.CONTROL);
                if ((bits & 1) != 0) x.toggle(y);
                if ((bits & 2) != 0) a.toggle(b);
                if ((bits & 4) != 0) a.toggleValve();
                if ((bits & 8) != 0) b.toggleValve();
                cars.get(joint).install(BlockPos.ZERO.east(), false, a);
                cars.get(joint).install(BlockPos.ZERO.east().above(), false, x);
                cars.get(joint + 1).install(BlockPos.ZERO.west(), true, b);
                cars.get(joint + 1).install(BlockPos.ZERO.west().above(), true, y);
            }
            assertEquals(
                    (mask & 0x11) == 0x11, CarriagePorts.reachable(cars, 0, 2, TrainLine.CONTROL));
            assertEquals(
                    (mask & 0xee) == 0x22, CarriagePorts.reachable(cars, 2, 0, TrainLine.BRAKE));
        }
    }

    @Test
    void twoCrossingsRestoreTheLineAndClosedCocksInterruptBothDirections() {
        var cars = List.of(new CarriagePorts(), new CarriagePorts(), new CarriagePorts());
        for (int i = 0; i < 2; i++) {
            var a = new EndPort(i == 0 ? TrainLine.BRAKE : TrainLine.RESERVOIR);
            var b = new EndPort(i == 0 ? TrainLine.RESERVOIR : TrainLine.BRAKE);
            cars.get(i).install(BlockPos.ZERO, false, a);
            cars.get(i + 1).install(BlockPos.ZERO.east(), true, b);
            a.toggle(b);
        }
        var saved = cars.stream().map(EndPortTest::reload).toList();
        assertTrue(CarriagePorts.reachable(saved, 0, 2, TrainLine.BRAKE));
        assertTrue(CarriagePorts.reachable(saved, 1, TrainLine.RESERVOIR, 0, TrainLine.BRAKE));
        assertFalse(CarriagePorts.reachable(saved, 1, 0, TrainLine.BRAKE));
        saved.get(1).at(BlockPos.ZERO.east()).port().toggleValve();
        assertFalse(CarriagePorts.reachable(saved, 2, 0, TrainLine.BRAKE));
    }

    @Test
    void sameShellDifferentPinsCanMateButDoNotConduct() {
        var a = new EndPort(TrainLine.CONTROL);
        for (var other : List.of(TrainLine.INFORMATION, TrainLine.POWER, TrainLine.BRAKE))
            assertThrows(IllegalArgumentException.class, () -> a.toggle(new EndPort(other)));
        assertFalse(TrainLine.POWER.fits(TrainLine.INFORMATION));
        var incompatible =
                new TrainLine(
                        net.minecraft.resources.ResourceLocation.parse("test:future_pinout"),
                        false,
                        false,
                        TrainLine.CONTROL.connector());
        var b = new EndPort(incompatible);
        a.toggle(b);
        assertTrue(a.coupled(b));
        assertFalse(a.passes(b));
        assertFalse(b.passes(a));
        assertThrows(IllegalStateException.class, () -> a.toggle(new EndPort(TrainLine.CONTROL)));
    }

    @Test
    void coarseSearchRadiusIsNotContact() {
        var a = net.minecraft.world.phys.Vec3.ZERO;
        var front = a.add(1, 0, 0);
        var back = front.scale(-1);
        assertTrue(
                cn.kycraft.kuayue.coupling.conductor.TrainCollisionPhysics.knucklesMeet(
                        a, front, a.add(-.095, 0, 0), back));
        assertFalse(
                cn.kycraft.kuayue.coupling.conductor.TrainCollisionPhysics.knucklesMeet(
                        a, front, a.add(.906, 0, 0), back));
        assertFalse(
                cn.kycraft.kuayue.coupling.conductor.TrainCollisionPhysics.knucklesMeet(
                        a, front, a.add(.05, 0, .4), back));
        assertFalse(
                cn.kycraft.kuayue.coupling.conductor.TrainCollisionPhysics.knucklesMeet(
                        a, front, a, front));
    }

    @Test
    void lidPlugAndCircuitRemainDistinctAcrossReload() {
        var a = new EndPort(TrainLine.CONTROL);
        var b = new EndPort(TrainLine.CONTROL);
        assertFalse(a.exposed());
        assertThrows(IllegalStateException.class, () -> a.installCable(b, true));
        a.toggleLid();
        assertTrue(EndPort.read(a.save()).exposed());
        assertFalse(a.passes(b));
        a.installCable(b, true);
        assertTrue(a.passes(b));
        var x = EndPort.read(a.save());
        var y = EndPort.read(b.save());
        assertTrue(y.passes(x));
        assertTrue(y.exposed());
        assertFalse(y.takeCable());
        assertTrue(x.takeCable());
        assertFalse(x.takeCable());
        y.toggle(x);
        assertFalse(y.passes(x));
        assertTrue(x.exposed());
        x.toggleLid();
        assertFalse(x.exposed());
        assertTrue(y.exposed());
    }

    @Test
    void creativeAndIncompatibleJumperDoNotMintItems() {
        var a = new EndPort(TrainLine.CONTROL);
        var b = new EndPort(TrainLine.INFORMATION);
        a.toggleLid();
        assertThrows(IllegalArgumentException.class, () -> a.installCable(b, true));
        assertFalse(a.takeCable());
        assertNull(b.mate());
        var other = new EndPort(TrainLine.CONTROL);
        a.installCable(other, false);
        assertTrue(a.passes(other));
        assertFalse(a.takeCable() | other.takeCable());
    }

    @Test
    void cleanOrphanDropsDanglingCableAndMateOnlyWhenNotCoupledOpposite() {
        var a = new EndPort(TrainLine.CONTROL);
        var b = new EndPort(TrainLine.CONTROL);
        var unrelated = new EndPort(TrainLine.CONTROL);
        a.toggleLid();
        a.installCable(b, true);

        int[] refunds = {0};
        // Coupled opposite port stays untouched.
        assertFalse(FittingEntity.cleanOrphan(a, b, () -> refunds[0]++));
        assertEquals(0, refunds[0]);
        assertTrue(a.coupled(b));

        // Half-assembled / non-overlapping landing (no opposite port).
        assertTrue(FittingEntity.cleanOrphan(a, null, () -> refunds[0]++));
        assertEquals(1, refunds[0]);
        assertNull(a.mate());
        assertFalse(a.takeCable());

        // Mismatched opposite port also clears dangling mate on the other side.
        assertTrue(FittingEntity.cleanOrphan(b, unrelated, () -> refunds[0]++));
        assertEquals(1, refunds[0]);
        assertNull(b.mate());

        // Clean single port is a no-op.
        assertFalse(FittingEntity.cleanOrphan(a, null, () -> refunds[0]++));
    }

    @Test
    void reversePreservesBothSlotsOfNativeDualPortFitting() {
        var mounts = new CarriagePorts();
        var pos = new BlockPos(3, 1, 2);
        var primary = new EndPort(TrainLine.BRAKE);
        var secondary = new EndPort(TrainLine.BRAKE);
        var peer = new EndPort(TrainLine.BRAKE);
        primary.toggle(peer);
        secondary.toggleValve();

        mounts.installNativeSlot(pos, "", true, primary);
        mounts.installNativeSlot(pos, "other", false, secondary);
        assertEquals(2, mounts.all().size());

        mounts.reverse(p -> p.offset(-6, 0, -4));
        var movedPos = new BlockPos(-3, 1, -2);
        assertEquals(2, mounts.all().size(), "both dual-port slots must survive reverse()");
        var revMain = mounts.at(movedPos, "");
        var revOther = mounts.at(movedPos, "other");
        assertNotNull(revMain);
        assertNotNull(revOther);
        assertFalse(revMain.leading());
        assertTrue(revOther.leading());
        assertEquals(primary.id(), revMain.port().id());
        assertEquals(secondary.id(), revOther.port().id());
        assertTrue(revMain.port().coupled(peer), "primary port mate must survive reverse()");
        assertFalse(revOther.port().open(), "secondary port valve state must survive reverse()");
    }
}
