package cn.kycraft.kuayue.content.scheduling.dmis;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.dispatch.StationFeed;
import cn.kycraft.kuayue.storage.ServerRacks;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class OrphanTerminalTest {
    @Test
    void unrelatedCentreCannotListOrRemoveOrphan() {
        var fixture = new Fixture();
        try {
            fixture.purgeOriginal();
            assertTrue(fixture.stations.list(null, fixture.racks, fixture.replacement).isEmpty());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> fixture.stations.removeOffline(
                            null, fixture.racks, fixture.replacement, fixture.pc.diskId()));
            assertSame(fixture.terminal, fixture.stations.local(fixture.pc));
        } finally {
            fixture.close();
        }
    }

    @Test
    void sameStationMigrationPreservesLocalAndQueuedReports() {
        var fixture = new Fixture();
        try {
            fixture.purgeOriginal();
            fixture.pc.racks = List.of(fixture.replacement);
            fixture.pc.selectRack(fixture.replacement.id());
            var migrated = fixture.stations.open(
                    fixture.racks, fixture.replacement, fixture.pc, List.of(fixture.board), 2000);
            assertSame(fixture.terminal, migrated);
            assertEquals(fixture.replacement.id(), migrated.cabinet);
            assertEquals(1, migrated.waiting.size());
            assertEquals(1, migrated.local.size());
            assertTrue(migrated.waiting.containsKey("queued"));
            assertEquals("local", migrated.local.getFirst().key);
        } finally {
            fixture.close();
        }
    }

    @Test
    void copiedDiskAndUnwiredTargetCannotRedirectQueuedReports() {
        var fixture = new Fixture();
        try {
            fixture.purgeOriginal();
            assertThrows(
                    IllegalArgumentException.class,
                    () -> fixture.stations.open(
                            fixture.racks, fixture.replacement, fixture.pc,
                            List.of(fixture.board), 2000));
            var copiedDisk = new DeskLoginTest.MutableComputer(
                    new BlockPos(100, 64, 0), List.of(fixture.replacement),
                    fixture.replacement.id(), fixture.pc.diskId());
            assertThrows(
                    IllegalArgumentException.class,
                    () -> fixture.stations.open(
                            fixture.racks, fixture.replacement, copiedDisk,
                            List.of(fixture.board), 2000));
            assertThrows(IllegalArgumentException.class,
                    () -> fixture.stations.unbind(copiedDisk));
            assertEquals(fixture.original.id(), fixture.terminal.cabinet);
            assertEquals(1, fixture.terminal.waiting.size());
        } finally {
            fixture.close();
        }
    }

    @Test
    void originalTerminalCanRecoverLegacyBindingWithoutOwnerField() {
        var fixture = new Fixture();
        try {
            fixture.terminal.owner = null;
            fixture.purgeOriginal();
            assertTrue(fixture.stations.list(null, fixture.racks, fixture.replacement).isEmpty());
            fixture.pc.racks = List.of(fixture.replacement);
            var migrated = fixture.stations.open(
                    fixture.racks, fixture.replacement, fixture.pc,
                    List.of(fixture.board), 2000);
            assertSame(fixture.terminal, migrated);
            assertEquals(1, migrated.waiting.size());
        } finally {
            fixture.close();
        }
    }

    @Test
    void migrationRechecksAutomaticReportAgainstNewCentre() {
        var fixture = new Fixture();
        try {
            String ident = fixture.board.host() + "/A/123/G123";
            var automatic = new DispatchCentre.Event();
            automatic.key = "old-centre-visit";
            automatic.in = "G123";
            fixture.terminal.waiting.put(ident, automatic);
            fixture.terminal.matches.put(ident, automatic.key);
            fixture.purgeOriginal();
            fixture.pc.racks = List.of(fixture.replacement);
            fixture.stations.open(
                    fixture.racks, fixture.replacement, fixture.pc,
                    List.of(fixture.board), 2000);
            assertTrue(fixture.terminal.matches.isEmpty());
            assertEquals(ident, fixture.terminal.waiting.get(ident).key);
            assertEquals(2, fixture.terminal.waiting.size());
        } finally {
            fixture.close();
        }
    }

    private static final class Fixture {
        final ServerRacks racks = new ServerRacks();
        final WiredStations stations = new WiredStations();
        final ServerRacks.Rack original =
                racks.place(new BlockPos(0, 64, 0), UUID.randomUUID(), null);
        final ServerRacks.Rack replacement =
                racks.place(new BlockPos(610, 64, 0), UUID.randomUUID(), null);
        final DeskLoginTest.MutableComputer pc =
                new DeskLoginTest.MutableComputer(
                        new BlockPos(2, 64, 2), List.of(original), original.id());
        final StationFeed.Board board =
                new StationFeed.Board(
                        UUID.randomUUID(),
                        "东河站",
                        UUID.randomUUID(),
                        new BlockPos(1, 64, 1),
                        "A",
                        new byte[0]);
        final WiredStations.Terminal terminal;
        final Runnable unregister;

        Fixture() {
            for (var rack : List.of(original, replacement)) {
                rack.install(DispatchCentre.SERVICE);
                rack.power(DispatchCentre.SERVICE, true);
            }
            unregister = ServerRacks.onPurge((level, id) -> stations.onRackPurged(id));
            terminal = stations.open(racks, original, pc, List.of(board), 1000);
            var queued = new DispatchCentre.Event();
            queued.key = "queued";
            queued.in = "K11";
            terminal.queueManual(queued, true);
            var local = new DispatchCentre.Event();
            local.key = "local";
            local.in = "K13";
            terminal.queueManual(local, false);
        }

        void purgeOriginal() {
            racks.purge(original);
        }

        void close() {
            unregister.run();
        }
    }

    @Test
    void detachRetainsLocalJournalAcrossRestartAndDoesNotGiveItToAnotherCentre() {
        var f = new Fixture();
        try {
            f.stations.unbind(f.pc);
            var copy = WiredStations.read(f.stations.save(new net.minecraft.nbt.CompoundTag(), null), null);
            assertNull(copy.local(f.pc));
            f.pc.racks = List.of(f.replacement);
            var fresh = copy.open(f.racks, f.replacement, f.pc, List.of(f.board), 2000);
            assertTrue(fresh.waiting.isEmpty());
            assertTrue(fresh.local.isEmpty());
            copy.removeOffline(null, f.racks, f.replacement, f.pc.diskId());
            f.pc.racks = List.of(f.original);
            var original = copy.open(f.racks, f.original, f.pc, List.of(f.board), 3000);
            assertEquals(1, original.waiting.size());
            assertEquals("local", original.local.getFirst().key);
            original.waiting.clear();
            f.pc.racks = List.of(f.replacement);
            assertThrows(IllegalArgumentException.class,
                    () -> copy.open(f.racks, f.replacement, f.pc, List.of(f.board), 4000));
        } finally {
            f.close();
        }
    }

    @Test
    void corruptJournalIsNeverResavedAsAnEmptyStation() {
        var f = new Fixture();
        try {
            var tag = f.stations.save(new net.minecraft.nbt.CompoundTag(), null);
            byte[] broken = new byte[]{15, 12, 44};
            tag.getList("Stations", 10).getCompound(0).putByteArray("Events", broken);
            for (int n = 0; n < 2; n++) {
                var copy = WiredStations.read(tag, null);
                assertTrue(copy.local(f.pc).alarm().contains("损坏"));
                tag = copy.save(new net.minecraft.nbt.CompoundTag(), null);
                assertArrayEquals(broken, tag.getList("Stations", 10).getCompound(0).getByteArray("Events"));
            }
        } finally {
            f.close();
        }
    }

    @Test
    void cancelledDetectionIsRemovedFromOfflineQueueAndLocalSaveDoesNotCancelOthers() {
        var f = new Fixture();
        try {
            var row = new net.minecraft.nbt.CompoundTag();
            row.putUUID("Registration", UUID.randomUUID());
            row.putLong("Entered", 42);
            row.putLong("Sequence", 2);
            row.putString("Number", "G123");
            var t = f.terminal;
            t.collect(row);
            assertEquals(2, t.waiting.size());
            row.putBoolean("Cancelled", true);
            t.collect(row);
            assertEquals(1, t.waiting.size());
            var local = new DispatchCentre.Event();
            local.key = "queued";
            t.queueManual(local, false);
            assertEquals("K11", t.waiting.get("queued").in);
        } finally {
            f.close();
        }
    }

    @Test
    void addressedHandoverRequiresAcceptanceAtTheNewCentreAndNeverTransfersSignatures() {
        var f = new Fixture();
        try {
            f.pc.racks = List.of(f.original, f.replacement);
            f.terminal.received.mail.add(new DispatchCentre.Batch());
            f.stations.offer(f.pc, f.replacement.id());
            var data = WiredStations.read(f.stations.save(new net.minecraft.nbt.CompoundTag(), null), null);
            var target = data.open(f.racks, f.replacement, f.pc, List.of(f.board), 2000);
            assertTrue(target.local.isEmpty());
            assertEquals(1, data.offers(target).size());
            data.accept(target, f.original.id());
            assertEquals(1, target.local.size());
            assertTrue(target.waiting.values().iterator().next().conflict);
            assertTrue(target.received.mail.isEmpty());
            assertThrows(IllegalArgumentException.class, () -> data.accept(target, f.original.id()));
        } finally {
            f.close();
        }
    }

    @Test
    void archiveLimitSurvivesSaveAndProtectsPendingAndLocalJournals() {
        var f = new Fixture();
        try {
            f.stations.unbind(f.pc);
            for (int i = 0; i <= WiredStations.MAX_ARCHIVES; i++) {
                var board = new StationFeed.Board(UUID.randomUUID(), "站" + i, UUID.randomUUID(),
                        BlockPos.ZERO, "A", new byte[0]);
                f.stations.open(f.racks, f.original, f.pc, List.of(board), 2000 + i);
                f.stations.unbind(f.pc);
            }
            var tag = f.stations.save(new net.minecraft.nbt.CompoundTag(), null);
            assertEquals(WiredStations.MAX_ARCHIVES, tag.getList("Stations", 10).size());
            var book = WiredStations.read(tag, null);
            var restored = book.open(f.racks, f.original, f.pc, List.of(f.board), 3000);
            assertEquals(1, restored.waiting.size());
            assertEquals("local", restored.local.getFirst().key);
        } finally {
            f.close();
        }
    }

    @Test
    void fullProtectedArchiveLeavesCurrentRegistrationAndHandoverIntact() {
        var f = new Fixture();
        try {
            var current = f.terminal;
            for (int i = 0; i < WiredStations.MAX_ARCHIVES; i++) {
                f.stations.unbind(f.pc);
                var board = new StationFeed.Board(UUID.randomUUID(), "站" + i, UUID.randomUUID(),
                        BlockPos.ZERO, "A", new byte[0]);
                current = f.stations.open(f.racks, f.original, f.pc, List.of(board), 4000 + i);
                current.local.add(new DispatchCentre.Event());
            }
            f.pc.racks = List.of(f.original, f.replacement);
            assertThrows(IllegalArgumentException.class, () -> f.stations.offer(f.pc, f.replacement.id()));
            assertSame(current, f.stations.local(f.pc));
            assertNull(current.destination);
            assertEquals(1, current.local.size());
            current.local.clear();
            var restored = f.stations.open(f.racks, f.original, f.pc, List.of(f.board), 5000);
            assertSame(f.terminal, restored);
        } finally {
            f.close();
        }
    }
}
