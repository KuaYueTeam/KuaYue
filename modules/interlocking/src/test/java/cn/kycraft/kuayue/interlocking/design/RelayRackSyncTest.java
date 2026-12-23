package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class RelayRackSyncTest {
    @Test
    void bitmapRoundTrip() {
        for (int changedRows = 1; changedRows <= 10; changedRows++) {
            var d = new RelayRackSync.Delta();
            for (int y = 10 - changedRows; y < 10; y++) {
                d.changed(y, true, true);
                d.changed(y, true, false);
                for (int x = 0; x < 10; x++) {
                    int v = (x + y) % 3;
                    if (v != 0) d.put(y, x, v == 2);
                }
            }
            var id = UUID.randomUUID();
            var origin = new BlockPos(-16, 74, 255);
            var buf = new FriendlyByteBuf(Unpooled.buffer());
            try {
                RelayRackSync.CODEC.encode(buf, new RelayRackSync(origin, Direction.EAST, id, d));
                assertEquals(
                        8 + 16 + 1 + 4 + Math.ceilDiv(20 * changedRows, 8), buf.readableBytes());
                var packet = RelayRackSync.CODEC.decode(buf);
                assertEquals(id, packet.rack());
                assertEquals(origin, packet.origin());
                assertEquals(Direction.EAST, packet.front());
                assertEquals(0, buf.readableBytes());
                var decoded = packet.delta();
                assertEquals(changedRows, decoded.pickup);
                assertEquals(changedRows, decoded.release);
                for (int y = 0; y < 10; y++)
                    for (int x = 0; x < 10; x++)
                        assertEquals(y < 10 - changedRows ? -1 : (x + y) % 3, decoded.status(y, x));
            } finally {
                buf.release();
            }
        }
    }

    @Test
    void gradesIncludeExactlyEightSoundsForEachDirection() {
        assertEquals(0, RelayRackSync.grade(0));
        int[] max = {1, 2, 3, 5, 8, 12, 20, 100};
        int count = 0;
        for (int i = 0; i < max.length; i++) {
            while (count < max[i]) assertEquals(i + 1, RelayRackSync.grade(++count));
            assertEquals(
                    "relay/pickup_" + (i + 1), RelayRackSync.PICKUP[i].getLocation().getPath());
            assertEquals(
                    "relay/release_" + (i + 1), RelayRackSync.RELEASE[i].getLocation().getPath());
        }
    }

    @Test
    void sameTickBothDirectionsTwoRacksAndSilentInsertion() throws Exception {
        var plan = new RelayPlan(RelayPlantTest.station("清河列车进路"));
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "test", plan);
        for (int i = 0; i < 2; i++)
            plant.install(
                    RelayPlant.Kind.RACK, new BlockPos(15, 64, 10 + i), Direction.SOUTH, 2, 3);
        var row = plan.rackSockets.get(0);
        var left = row.getFirst();
        var right = row.get(9);
        var next = row.get(10);
        var other = plan.rackSockets.get(1).getFirst();
        assertEquals(10, right.hole());
        assertEquals(left.layer(), right.layer());
        var sim = plant.sim;
        // Supply settled outputs to exercise the transport independently of any particular route.
        sim.due = Long.MAX_VALUE;
        for (var socket : java.util.List.of(left, right, next, other))
            sim.installed.set(socket.index());
        sim.up.set(right.index());
        sim.up.set(next.index());
        plant.tick(0);
        for (var d : plant.rackChanges.values()) {
            assertEquals(0, d.pickup);
            assertEquals(0, d.release);
        }
        sim.up.clear(right.index());
        sim.up.set(left.index());
        sim.up.set(other.index());
        plant.refresh = true;
        plant.tick(1);
        assertEquals(2, plant.rackChanges.size());
        var a = plant.rackChanges.get(0);
        var b = plant.rackChanges.get(1);
        assertEquals(1, a.pickup);
        assertEquals(1, a.release);
        assertEquals(2, a.status(left.layer() - 1, 0));
        assertEquals(1, a.status(left.layer() - 1, 9));
        assertEquals(-1, a.status(next.layer() - 1, 0));
        assertEquals(1, b.pickup);
        assertEquals(0, b.release);
        sim.installed.clear(left.index());
        sim.up.clear(left.index());
        plant.refresh = true;
        plant.tick(2);
        var removal = plant.rackChanges.get(0);
        assertEquals(0, removal.release);
        assertEquals(0, removal.status(left.layer() - 1, 0));
        assertEquals(1, removal.status(left.layer() - 1, 9));
        plant.refresh = true;
        plant.tick(3);
        assertTrue(plant.rackChanges.isEmpty());
        assertFalse(plant.tick(4));
    }
}
