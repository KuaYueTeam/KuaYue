package cn.kycraft.kuayue.coupling.attachment;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.List;

class EndLayoutTest {
    private static EndLayout layout(String name) {
        return EndLayout.get(ResourceLocation.parse("kuayue:" + name));
    }

    @Test
    void separateSlotsOnOneBlockSurviveReorderRescanReversalAndLoad() {
        var pos = new BlockPos(0, 2, 5);
        var p = new CarriagePorts();
        var end = layout("df11_cowcatcher");
        p.installSockets(pos, false, end, null, true);
        assertNull(p.at(pos));
        var mains = p.all().stream().filter(f -> f.port().line() == TrainLine.RESERVOIR).toList();
        assertEquals(2, mains.size());
        var first = mains.getFirst();
        first.port().toggleValve();
        var next = new CarriagePorts();
        next.installSockets(pos, false, end, p, true);
        assertSame(first.port(), next.at(pos, first.socket().key()).port());
        var peer = new EndPort(TrainLine.RESERVOIR);
        peer.toggle(first.port());
        var rev = pos.north(10);
        next.reverse(old -> rev);
        var tag = new CompoundTag();
        next.write(tag);
        var restored = new CarriagePorts();
        restored.read(tag);
        var moved = restored.at(rev, first.socket().key());
        assertTrue(moved.leading());
        assertFalse(moved.port().open());
        assertTrue(moved.port().coupled(peer));
        assertTrue(restored.at(rev, mains.getLast().socket().key()).port().open());
        assertEquals(5, restored.all().size());
        var before = first.outlet(Direction.NORTH).subtract(pos.getCenter());
        var after = moved.outlet(Direction.NORTH).subtract(rev.getCenter());
        assertEquals(-before.x, after.x, 1e-8);
        assertEquals(before.y, after.y, 1e-8);
        assertEquals(-before.z, after.z, 1e-8);
    }

    @Test
    void mixedEndsMatchByServiceAndOnlyHooksJoinAutomatically() {
        var pos = BlockPos.ZERO;
        var left = new CarriagePorts();
        var right = new CarriagePorts();
        left.installSockets(pos, false, layout("hxd3d_cowcatcher"), null, true);
        right.installSockets(pos, true, layout("new_coupler_25k_2"), null, true);
        left.joinMechanical(right);
        assertTrue(left.passesTo(right, TrainLine.COUPLER));
        for (var line : List.of(TrainLine.BRAKE, TrainLine.RESERVOIR)) {
            assertFalse(left.passesTo(right, line));
            var a =
                    left.all().stream()
                            .filter(f -> f.port().line() == line)
                            .findFirst()
                            .orElseThrow();
            var b =
                    right.all().stream()
                            .filter(f -> f.port().line() == line)
                            .findFirst()
                            .orElseThrow();
            a.port().toggle(b.port());
            assertTrue(left.passesTo(right, line));
        }
        left.disconnect(false);
        right.disconnect(true);
        left.joinMechanical(right);
        assertFalse(left.passesTo(right, TrainLine.BRAKE));
        assertFalse(left.passesTo(right, TrainLine.RESERVOIR));
        assertFalse(left.passesTo(right, TrainLine.CONTROL));
    }

    @Test
    void socketOffsetsUseTheModelNotTheHostCentre() {
        for (String id :
                List.of(
                        "df11_cowcatcher",
                        "df5_cowcatcher",
                        "hxd3d_cowcatcher",
                        "freight_c70_end_face",
                        "freight_nx70_end_face",
                        "22_coupler",
                        "new_coupler_25k_1",
                        "new_coupler_25k_2")) {
            var end = layout(id);
            var ports = new CarriagePorts();
            ports.installSockets(BlockPos.ZERO, false, end, null, true);
            for (var dir : Direction.Plane.HORIZONTAL) {
                assertEquals(
                        end.sockets().size(),
                        ports.all().stream().map(m -> m.outlet(dir)).distinct().count());
                var brake =
                        ports.all().stream()
                                .filter(m -> m.port().line() == TrainLine.BRAKE)
                                .findFirst()
                                .orElseThrow();
                var centre = brake.socket().anchor(BlockPos.ZERO, dir);
                assertTrue(
                        centre.subtract(new Vec3(.5, 0, .5))
                                        .dot(
                                                Vec3.atLowerCornerOf(
                                                        dir.getCounterClockWise().getNormal()))
                                > 0);
                assertEquals(
                        3.4 / 16,
                        brake.outlet(dir)
                                .subtract(centre)
                                .dot(Vec3.atLowerCornerOf(dir.getNormal())),
                        1e-8);
            }
        }
    }
}
