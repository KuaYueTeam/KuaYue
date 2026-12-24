package cn.kycraft.kuayue.content.scheduling.dmis;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.dispatch.StationFeed;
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
}
