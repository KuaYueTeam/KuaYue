package cn.kycraft.kuayue.content.scheduling.dmis;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.dispatch.StationFeed;
import cn.kycraft.kuayue.storage.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Supplier;

class DeskLoginTest {
    static final class MutableComputer implements Workstation {
        private final Workstation.Session session = new Workstation.Session();

        public <T> T shared(Class<T> type, Supplier<T> create) {
            return session.get(type, create);
        }

        final UUID disk;
        final BlockPos pos;
        List<ServerRacks.Rack> racks;
        UUID selected;

        MutableComputer(BlockPos pos, List<ServerRacks.Rack> racks, UUID selected) {
            this(pos, racks, selected, UUID.randomUUID());
        }

        MutableComputer(BlockPos pos, List<ServerRacks.Rack> racks, UUID selected, UUID disk) {
            this.disk = disk;
            this.pos = pos;
            this.racks = racks;
            this.selected = selected;
        }

        public UUID diskId() {
            return disk;
        }

        public BlockPos position() {
            return pos;
        }

        public List<ServerRacks.Rack> racks() {
            return racks;
        }

        public UUID selectedRack() {
            return selected;
        }

        public void selectRack(UUID id) {
            selected = id;
        }

        public void clearSelectedRack() {
            selected = null;
        }

        public boolean connected() {
            return true;
        }

        public boolean valid(ServerPlayer player) {
            return true;
        }

        public WorkVolume volume() {
            throw new UnsupportedOperationException();
        }

        public String selectedScan() {
            return "";
        }

        public List<String> scans() {
            return List.of();
        }

        public byte[] scan() {
            throw new UnsupportedOperationException();
        }

        public void selectScan(String path) {
            throw new UnsupportedOperationException();
        }

        public Reader reader() {
            return null;
        }

        public void printSheets(int count, Supplier<List<ItemStack>> job) {
            throw new UnsupportedOperationException();
        }
    }

    record Computer(List<ServerRacks.Rack> racks, UUID selectedRack) implements Workstation {
        public boolean connected() {
            return true;
        }

        public boolean valid(ServerPlayer player) {
            return true;
        }

        public WorkVolume volume() {
            throw new UnsupportedOperationException();
        }

        public String selectedScan() {
            return "";
        }

        public List<String> scans() {
            return List.of();
        }

        public byte[] scan() {
            throw new UnsupportedOperationException();
        }

        public void selectScan(String path) {
            throw new UnsupportedOperationException();
        }

        public Reader reader() {
            return null;
        }

        public void printSheets(int count, Supplier<List<ItemStack>> job) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void journalAndInboxPagesBelongToTheComputerEvenOnTheSameCentre() {
        var rack = new ServerRacks().place(new BlockPos(0, 64, 0), UUID.randomUUID(), null);
        var a = new MutableComputer(new BlockPos(2, 64, 0), List.of(rack), rack.id());
        var b = new MutableComputer(new BlockPos(4, 64, 0), List.of(rack), rack.id());
        var first = DeskConnection.Pages.on(a);
        first.category = "阶段计划";
        first.mailPage = 2;
        first.journalPage = 3;
        assertSame(first, DeskConnection.Pages.on(a));
        var other = DeskConnection.Pages.on(b);
        assertEquals("", other.category);
        assertEquals(0, other.mailPage);
        assertEquals(0, other.journalPage);
        other.journalPage = 8;
        assertEquals(3, DeskConnection.Pages.on(a).journalPage);
    }

    @Test
    void loginDisplaysOnlyWiredCabinetsAndSelectionSurvivesReordering() {
        var all = new ServerRacks();
        var user = UUID.randomUUID();
        var a = all.place(BlockPos.ZERO, user, null);
        var b = all.place(BlockPos.ZERO.north(), user, null);
        var c = all.place(BlockPos.ZERO.south(), user, null);
        a.install("dmis");
        a.power("dmis", true);
        b.install("dmis");
        var pc = new Computer(List.of(a, b), a.id());
        assertTrue(WiredStations.needsChoice(pc));
        var choices = DeskConnection.choices(pc);
        assertEquals(2, choices.size());
        assertTrue(choices.getFirst().label().contains("运行"));
        assertTrue(choices.getLast().label().contains("停止"));
        assertNotEquals(choices.getFirst().label(), choices.getLast().label());
        String longName = "京广高铁南段中心调度服务器一号机柜";
        a.rename(longName);
        b.rename(longName);
        var renamed = DeskConnection.choices(pc);
        assertEquals(longName, renamed.getFirst().name());
        assertEquals(longName, renamed.getLast().name());
        assertNotEquals(renamed.getFirst().position(), renamed.getLast().position());
        assertEquals(choices.getFirst().id(), renamed.getFirst().id());
        assertEquals(
                b,
                WiredStations.selected(
                        new Computer(List.of(b, a), a.id()), choices.getLast().id()));
        assertThrows(IllegalArgumentException.class, () -> WiredStations.selected(pc, c.id()));
        assertEquals(a.id(), pc.selectedRack());
    }

    @Test
    void removingTheSelectedWireCannotSilentlyRedirectAStation() {
        var all = new ServerRacks();
        var a = all.place(BlockPos.ZERO, UUID.randomUUID(), null);
        var original = new Computer(List.of(a), null);
        assertFalse(WiredStations.needsChoice(original));
        assertSame(a, WiredStations.selected(original, null));
        var b = all.place(BlockPos.ZERO.north(), UUID.randomUUID(), null);
        var swapped = new Computer(List.of(b), a.id());
        assertTrue(WiredStations.needsChoice(swapped));
        assertThrows(IllegalArgumentException.class, () -> WiredStations.selected(swapped, null));
        assertThrows(IllegalArgumentException.class, () -> WiredStations.selected(swapped, a.id()));
        assertSame(b, WiredStations.selected(swapped, b.id()));
    }

    @Test
    void statementAndNeighbourValidationEnforcesBounds() {
        assertTrue(
                DeskConnection.formatStatement("乙站", List.of("速报表", "G123", "Ⅰ", "正常"))
                        .contains("速报表"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DeskConnection.formatStatement("乙站", List.of("速报表")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        DeskConnection.formatStatement(
                                "乙站", List.of("速报表", "G123", "Ⅰ", "正常", "多余")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        DeskConnection.formatStatement(
                                "乙站", List.of("速报表", "G123", "Ⅰ", "x".repeat(400))));

        assertTrue(
                DeskConnection.formatNeighbour("乙站", List.of("1", "G123", "预告"))
                        .contains("G123"));
        assertThrows(
                IllegalArgumentException.class,
                () -> DeskConnection.formatNeighbour("乙站", List.of("1", "G123")));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        DeskConnection.formatNeighbour(
                                "乙站", List.of("1", "G123", "x".repeat(400))));
    }

    @Test
    void windowOrdersKeepsUnsignedWithinLimit() {
        var all = new LinkedHashMap<UUID, Map<String, DeskConnection.Status>>();
        var unsigned = new ArrayList<UUID>();
        for (int i = 0; i < 300; i++) {
            var id = UUID.randomUUID();
            boolean isUnsigned = i < 5;
            if (isUnsigned) unsigned.add(id);
            all.put(
                    id,
                    Map.of(
                            "乙站",
                            new DeskConnection.Status(
                                    1000L + i,
                                    0,
                                    0,
                                    1000L + i,
                                    isUnsigned ? 0 : 2000L + i,
                                    isUnsigned ? "" : "乙",
                                    true)));
        }
        var windowed = DeskConnection.windowOrders(all);
        assertEquals(256, windowed.size());
        for (var id : unsigned) assertTrue(windowed.containsKey(id));
    }

    private static StationFeed.Board board(String name) {
        return new StationFeed.Board(
                UUID.randomUUID(),
                name,
                UUID.randomUUID(),
                new BlockPos(1, 64, 1),
                "A",
                new byte[0]);
    }

    @Test
    void survivalRackRemovalPreservesOfflineStpcAndWaitingReportsAndSupportsManualUnbind() {
        var racks = new ServerRacks();
        var stations = new WiredStations();
        var owner = UUID.randomUUID();
        var rackA = racks.place(new BlockPos(0, 64, 0), owner, null);
        var rackB = racks.place(new BlockPos(4, 64, 0), owner, null);
        rackA.install(DispatchCentre.SERVICE);
        rackA.power(DispatchCentre.SERVICE, true);
        rackB.install(DispatchCentre.SERVICE);
        rackB.power(DispatchCentre.SERVICE, true);

        var pc = new MutableComputer(new BlockPos(2, 64, 2), List.of(rackA), rackA.id());
        var b = board("乙站");
        var terminal = stations.open(racks, rackA, pc, List.of(b), 1000L);
        var pending = new DispatchCentre.Event();
        pending.key = "ev-1";
        pending.in = "G123";
        terminal.queueManual(pending, true);

        // Survival break: rack is removed from world but retained in ServerRacks for relocation.
        racks.remove(rackA);
        pc.racks = List.of(rackB);

        assertNotNull(racks.find(rackA.id()));
        assertTrue(WiredStations.isOfflineBinding(terminal, pc, racks));
        assertTrue(WiredStations.isKnownBinding(terminal, pc, null, racks));
        assertSame(rackA, WiredStations.resolveRack(terminal, pc, null, racks));
        assertEquals(1, terminal.waiting.size());

        // Switching to another rack while old rack still exists and has waiting reports stays blocked.
        var ex =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> stations.open(racks, rackB, pc, List.of(b), 2000L));
        assertEquals("原站有报点待补传，请先接回原机柜", ex.getMessage());

        // Rack B cannot remove a terminal belonging to still-existing Rack A.
        assertTrue(stations.list(null, racks, rackB).isEmpty());
        assertThrows(
                IllegalArgumentException.class,
                () -> stations.removeOffline(null, racks, rackB, pc.diskId()));

        // Operator can manually unbind the STPC terminal (e.g. if the dropped rack item was lost).
        assertEquals("乙站", stations.unbind(pc));
        assertNull(stations.local(pc));
        assertNull(pc.selectedRack());
        assertSame(rackB, WiredStations.resolveRack(null, pc, null, racks));
    }

    @Test
    void creativeRackPurgeUnblocksStpcAndAllowsListingRemovalAndMigration() {
        var racks = new ServerRacks();
        var stations = new WiredStations();
        var owner = UUID.randomUUID();
        var rackA = racks.place(new BlockPos(0, 64, 0), owner, null);
        var rackB = racks.place(new BlockPos(4, 64, 0), owner, null);
        rackA.install(DispatchCentre.SERVICE);
        rackA.power(DispatchCentre.SERVICE, true);
        rackB.install(DispatchCentre.SERVICE);
        rackB.power(DispatchCentre.SERVICE, true);

        var unregister = ServerRacks.onPurge((level, id) -> stations.onRackPurged(id));
        try {
            var cleanPc = new MutableComputer(new BlockPos(2, 64, 2), List.of(rackA), rackA.id());
            var pendingPc =
                    new MutableComputer(new BlockPos(6, 64, 2), List.of(rackA), rackA.id());
            var cleanBoard = board("甲站");
            var pendingBoard = board("乙站");

            stations.open(racks, rackA, cleanPc, List.of(cleanBoard), 1000L);
            var pendingTerminal =
                    stations.open(racks, rackA, pendingPc, List.of(pendingBoard), 1000L);
            var pending = new DispatchCentre.Event();
            pending.key = "ev-2";
            pending.in = "K101";
            pendingTerminal.queueManual(pending, true);

            // Creative break purges rackA permanently and fires purge hook.
            racks.purge(rackA);
            assertNull(racks.find(rackA.id()));

            // Clean terminal with no pending state is removed automatically.
            assertNull(stations.local(cleanPc));
            // Terminal with pending state stays inspectable as orphaned without breaking STPC.
            assertSame(pendingTerminal, stations.local(pendingPc));

            // Unwired STPC never enters broken offline branch or throws "未找到本站机柜".
            pendingPc.racks = List.of();
            assertFalse(WiredStations.isOfflineBinding(pendingTerminal, pendingPc, racks));
            assertFalse(WiredStations.isKnownBinding(pendingTerminal, pendingPc, null, racks));
            var noWire =
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> WiredStations.resolveRack(pendingTerminal, pendingPc, null, racks));
            assertEquals("请用信号线接入服务器机柜", noWire.getMessage());

            // DMIS Maint on rackB lists the orphaned terminal clearly and can remove it.
            var listed = stations.list(null, racks, rackB);
            assertEquals(1, listed.size());
            assertEquals(pendingPc.diskId(), listed.getFirst().disk());
            assertFalse(listed.getFirst().online());
            assertTrue(listed.getFirst().detail().contains("原机柜已清除"));

            // Re-wired STPC can select rackB and migrate without being blocked by stale waiting reports.
            pendingPc.racks = List.of(rackB);
            assertTrue(WiredStations.needsChoice(pendingPc));
            assertSame(rackB, WiredStations.resolveRack(pendingTerminal, pendingPc, rackB.id(), racks));
            var migrated = stations.open(racks, rackB, pendingPc, List.of(pendingBoard), 2000L);
            assertSame(pendingTerminal, migrated);
            assertEquals(rackB.id(), migrated.cabinet);
            assertEquals(1, migrated.waiting.size());
            assertSame(pending, migrated.waiting.get("ev-2"));

            // Also verify manual removal of an orphaned terminal from DMIS Maint on another rack.
            var orphanPc = new MutableComputer(new BlockPos(8, 64, 2), List.of(rackB), rackB.id());
            var orphanTerminal =
                    stations.open(racks, rackB, orphanPc, List.of(board("丙站")), 3000L);
            orphanTerminal.queueManual(pending, true);
            var rackC = racks.place(new BlockPos(10, 64, 0), owner, null);
            rackC.install(DispatchCentre.SERVICE);
            rackC.power(DispatchCentre.SERVICE, true);
            racks.purge(rackB);
            assertEquals("丙站", stations.removeOffline(null, racks, rackC, orphanPc.diskId()));
            assertNull(stations.local(orphanPc));
        } finally {
            unregister.run();
        }
    }

    @Test
    void singleRackDmisLoginRecordsHandoverAndPersistsWithoutPlanSave() {
        var db = new DispatchCentre();
        LocalDate date = DispatchCentreTest.DATE;
        long now = DispatchCentreTest.T;
        String id = db.publish(DispatchCentreTest.file(60, 0), "编图", now);
        db.enable(id, date, "维护", now);
        var initial = db.day(date);
        assertEquals(0, initial.revision);
        assertEquals(0, initial.shift);

        // Invalid shift arguments are rejected without logging or mutating the plan.
        int auditBefore = db.auditCount();
        assertThrows(
                IllegalArgumentException.class,
                () -> DeskConnection.loginDispatch(db, date, true, List.of(), "甲调度", now + 1));
        assertThrows(
                IllegalArgumentException.class,
                () -> DeskConnection.loginDispatch(db, date, true, List.of("2"), "甲调度", now + 1));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        DeskConnection.loginDispatch(
                                db, date, true, List.of("abc"), "甲调度", now + 1));
        assertEquals(auditBefore, db.auditCount());
        assertEquals(0, db.day(date).revision);

        // Single-rack DMIS login with shift=1 invokes handover atomically on the server.
        var afterFirst =
                DeskConnection.loginDispatch(db, date, true, List.of("1"), "甲调度", now + 10);
        assertSame(db.day(date), afterFirst);
        assertEquals("甲调度", afterFirst.operator);
        assertEquals(1, afterFirst.shift);
        assertEquals(1, afterFirst.revision);
        var audit = db.audit();
        assertTrue(audit.stream().anyMatch(entry -> entry.endsWith("甲调度 接班")));
        assertTrue(audit.stream().anyMatch(entry -> entry.endsWith("甲调度 第2班")));
        assertTrue(audit.stream().noneMatch(entry -> entry.contains("调整")));

        // Persists across snapshot/read even without any subsequent plan save/commit.
        var reloaded = DispatchCentre.read(db.snapshot());
        var persisted = reloaded.day(date);
        assertEquals("甲调度", persisted.operator);
        assertEquals(1, persisted.shift);
        assertEquals(1, persisted.revision);
        assertTrue(reloaded.audit().stream().anyMatch(entry -> entry.endsWith("甲调度 第2班")));

        // Changing back to shift 0 logs a new handover and increments revision.
        var afterSecond =
                DeskConnection.loginDispatch(reloaded, date, true, List.of("0"), "乙调度", now + 20);
        assertEquals("乙调度", afterSecond.operator);
        assertEquals(0, afterSecond.shift);
        assertEquals(2, afterSecond.revision);
        assertTrue(reloaded.audit().stream().anyMatch(entry -> entry.endsWith("乙调度 第1班")));
    }
}
