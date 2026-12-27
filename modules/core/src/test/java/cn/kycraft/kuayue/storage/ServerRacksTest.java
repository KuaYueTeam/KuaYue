package cn.kycraft.kuayue.storage;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class ServerRacksTest {
    private record Data(CompoundTag snapshot) implements ServerRacks.Database {}

    @Test
    void twoPortsOneIdentityAndOneTimeMove() {
        var racks = new ServerRacks();
        var owner = UUID.randomUUID();
        var guest = UUID.randomUUID();
        var pos = new BlockPos(16, 90, 5);
        var pc = pos.west(260);
        var rack = racks.place(pos, owner, null);
        assertSame(rack, racks.at(pos.above()));
        assertEquals(List.of(rack), racks.connected(pos.above().west(), List.of()));
        assertTrue(racks.connected(pos.above(2), List.of()).isEmpty());
        assertTrue(racks.connected(pc, List.of(pos)).isEmpty());
        rack.wire(pc, true);
        rack.install("test");
        rack.power("test", true);
        rack.grant(guest, "view", true);
        assertFalse(rack.permits(guest, "admin"));
        var saved = ServerRacks.load(racks.save(new CompoundTag(), null), null);
        var old = saved.connected(pc, List.of(pos)).getFirst();
        assertTrue(old.permits(guest, "view"));
        assertTrue(old.running("test"));
        var token = old.transfer();
        saved.remove(old);
        assertFalse(old.running("test"));
        var moved = saved.place(pos.north(5), owner, token);
        assertSame(old, moved);
        assertTrue(moved.wires().isEmpty());
        saved.remove(moved);
        assertNotEquals(moved.id(), saved.place(pos, owner, token).id());
    }

    @Test
    void maintenanceCannotReplaceLiveData() {
        var r = new ServerRacks().place(new BlockPos(0, 75, 0), UUID.randomUUID(), null);
        r.install("a");
        r.power("a", true);
        var state = r.database("a", Data.class, Data::new);
        state.snapshot.putInt("test", 42);
        r.backup("a");
        state.snapshot.putInt("test", 51);
        assertThrows(IllegalArgumentException.class, () -> r.restore("a", Data::new));
        r.uninstall("a");
        r.install("a");
        assertEquals(51, r.database("a", Data.class, Data::new).snapshot.getInt("test"));
        r.restore("a", Data::new);
        assertEquals(42, r.database("a", Data.class, Data::new).snapshot.getInt("test"));
    }

    @Test
    void purgeRemovesRackAndSnapshotsPermanently() {
        var racks = new ServerRacks();
        var owner = UUID.randomUUID();
        var pos = new BlockPos(4, 70, 8);
        var rack = racks.place(pos, owner, null);
        rack.install("dmis");
        rack.database("dmis", Data.class, Data::new).snapshot.putInt("v", 7);
        rack.backup("dmis");
        var transfer = rack.transfer();

        racks.purge(rack);
        assertNull(racks.at(pos));
        assertNull(racks.at(pos.above()));
        assertNull(racks.find(rack.id()));
        assertFalse(rack.present());

        var reloaded = ServerRacks.load(racks.save(new CompoundTag(), null), null);
        assertNull(reloaded.find(rack.id()));
        var fresh = reloaded.place(pos, owner, transfer);
        assertNotEquals(rack.id(), fresh.id());
        assertTrue(fresh.installed().isEmpty());
    }

    @Test
    void placeValidatesInputsAndOccupancyBeforeMutating() {
        var racks = new ServerRacks();
        var owner = UUID.randomUUID();
        var pos = new BlockPos(10, 64, 10);
        assertThrows(NullPointerException.class, () -> racks.place(null, owner, null));
        assertThrows(NullPointerException.class, () -> racks.place(pos, null, null));

        var existing = racks.place(pos, owner, null);
        assertThrows(IllegalArgumentException.class, () -> existing.rename(null));
        var other = racks.place(pos.east(5), owner, null);
        var tokenBefore = other.transfer();
        racks.remove(other);

        // Occupied base or upper half must fail without consuming other's move token.
        assertThrows(IllegalStateException.class, () -> racks.place(pos, owner, tokenBefore));
        assertThrows(IllegalStateException.class, () -> racks.place(pos.above(), owner, tokenBefore));
        assertThrows(IllegalStateException.class, () -> racks.place(pos.below(), owner, tokenBefore));
        assertEquals(tokenBefore, other.transfer());
        assertSame(other, racks.place(pos.north(3), owner, tokenBefore));
    }

    @Test
    void purgeListenerFiresOnlyOnPermanentPurgeAndCanUnregister() {
        var racks = new ServerRacks();
        var owner = UUID.randomUUID();
        var purged = new ArrayList<UUID>();
        var unregister = ServerRacks.onPurge((level, id) -> purged.add(id));
        try {
            var a = racks.place(new BlockPos(1, 64, 1), owner, null);
            var b = racks.place(new BlockPos(5, 64, 1), owner, null);

            // Survival break keeps the rack alive and must not fire purge listeners.
            racks.remove(a);
            assertTrue(purged.isEmpty());
            assertSame(a, racks.find(a.id()));

            // Creative purge fires the listener once.
            racks.purge(a);
            assertEquals(List.of(a.id()), purged);
            racks.purge(a);
            assertEquals(List.of(a.id()), purged);

            unregister.run();
            racks.purge(b);
            assertEquals(List.of(a.id()), purged);
        } finally {
            unregister.run();
        }
    }

    @Test
    void duplicateIdentitiesAndOverlappingCabinetsAreQuarantinedTogether() {
        var racks = new ServerRacks();
        var pos = new BlockPos(9, 10, 11);
        racks.place(pos, UUID.randomUUID(), null);
        racks.place(pos.east(), UUID.randomUUID(), null);
        var good = racks.place(pos.west(), UUID.randomUUID(), null);
        var tag = racks.save(new CompoundTag(), null);
        var rows = tag.getList("Racks", 10);
        var repeated = rows.getCompound(0).copy();
        repeated.putLong("Base", pos.above(10).asLong());
        var overlap = rows.getCompound(1).copy();
        overlap.putUUID("Id", UUID.randomUUID());
        overlap.putLong("Base", pos.east().above().asLong());
        rows.add(repeated);
        rows.add(overlap);
        for (int i = 0; i < 2; i++) {
            var loaded = ServerRacks.load(tag, null);
            assertEquals(4, loaded.conflicts());
            assertNull(loaded.at(pos));
            assertNull(loaded.at(pos.east()));
            assertNull(loaded.find(repeated.getUUID("Id")));
            assertSame(loaded.find(good.id()), loaded.at(pos.west().above()));
            tag = loaded.save(new CompoundTag(), null);
            assertTrue(tag.getList("Quarantined", 10).contains(repeated));
        }
    }
}
