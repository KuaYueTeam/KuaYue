package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.storage.*;
import cn.kycraft.lattice.core.vfs.backend.InMemoryVfs;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;

class LkjDutyTest {
    private static final LocalDateTime START = LocalDateTime.of(2000, 1, 1, 0, 0),
            END = LocalDateTime.of(2099, 12, 31, 23, 59);
    private static final DutyCard.Duty duty =
            new DutyCard.Duty(
                    "36001",
                    "000123",
                    "1",
                    1,
                    1,
                    LkjData.LineDirection.DOWN,
                    true,
                    false,
                    "800",
                    "12",
                    "100");

    static IckglNotice limit(int command, String from, String to, int speed) {
        return new IckglNotice(
                command,
                1,
                IckglNotice.Direction.DOWN,
                new IckglNotice.Point(new BigDecimal(from), false, ""),
                new IckglNotice.Point(new BigDecimal(to), false, ""),
                new BigDecimal("0.000"),
                START,
                END,
                speed + 10,
                speed,
                false);
    }

    static DutyCard issue(LkjRuntime rt, IckglNotice... orders) {
        var r = rt.data().routes().getFirst();
        return new DutyCard(
                UUID.randomUUID(),
                duty,
                Arrays.stream(orders)
                        .map(n -> new DutyCard.Entry(r.lineId(), r.lineName(), n))
                        .toList());
    }

    @Test
    void cardAndVfsRoundTripSurviveFileTransferAndErase(@TempDir Path root) throws Exception {
        var rig = new LkjHostEventTest.Rig();
        try (var fs = new InMemoryVfs("test:duty")) {
            var volume = new VfsWorkVolume(UUID.randomUUID(), fs);
            volume.publish("output", rig.host.fileArea());
            var desk = new DutyDesk(volume);
            var rows = desk.catalog("output", duty, false);
            assertTrue(rows.contains("D\t" + duty.encode()));
            assertTrue(new DutyDesk(volume).catalog("output", null, false).containsAll(rows));
            assertEquals("无", duty.settings().display(LkjSettings.Field.TRAIN_TYPE));
            assertEquals("000123", duty.settings().get(LkjSettings.Field.DRIVER));
            assertEquals(110, duty.settings().trainLengthMeters());
            assertTrue(duty.settings().invalidField().isEmpty());
            var order = limit(101, "1.400", "1.800", 45);
            desk.save("运行揭示", List.of(order));
            assertEquals(order, IckglNotice.decode(desk.open("运行揭示").getFirst()));
            var issue = desk.issue("output", duty, List.of(order, order.edit(2, "上行")));
            assertEquals(1, issue.notices().size());
            var manual = order.edit(1, "732");
            var unbound = desk.issue("output", duty, List.of(manual));
            assertEquals(manual, DutyCard.read(unbound.save()).notices().getFirst().notice());
            assertNull(unbound.notices().getFirst().line());
            var path = root.resolve("card.nbt");
            LkjCardFile.write(path, rig.host.fileArea());
            LkjCardFile.writeDuty(path, issue);
            assertTrue(LkjDataCodec.load(LkjCardFile.read(path)).valid());
            LkjCardFile.write(path, new WorkFiles());
            assertEquals(issue, LkjCardFile.readDuty(path));
            LkjCardFile.erase(path);
            assertNull(LkjCardFile.readDuty(path));
        }
    }

    @Test
    void pairedOrdersFollowPhysicalTrackWhenChangingJourneyAtStation() throws Exception {
        var p = cn.kycraft.kuayue.interlocking.survey.LkjReverseJourneyTest.fixture();
        var files = LkjDataCodec.compile(p);
        var data = LkjDataCodec.load(files).data();
        int station = data.stations().getFirst().number();
        var issue = new DutyCard.Duty("K712", "000123", "1", 11, station, LkjData.LineDirection.UP,
                true, false, "800", "12", "100");
        // The imported UP and DOWN lines receive independent physical line numbers 1 and 2.
        var order = new IckglNotice(42, 2, IckglNotice.Direction.DOWN,
                new IckglNotice.Point(new BigDecimal("10.090"), false, ""),
                new IckglNotice.Point(new BigDecimal("10.040"), false, ""),
                BigDecimal.ZERO, START, END, 55, 45, true);
        try (var fs = new InMemoryVfs("test:paired-duty")) {
            var volume = new VfsWorkVolume(UUID.randomUUID(), fs);
            volume.publish("output", files);
            var desk = new DutyDesk(volume);
            desk.catalog("output", issue, false);
            var card = desk.issue("output", issue, List.of(order, order.edit(18, "正向"), order.edit(2, "上行")));
            assertEquals(List.of(order), card.notices().stream().map(DutyCard.Entry::notice).toList());
            var notices = new LkjNotices(DutyCard.read(card.save()));
            var rt = new LkjRuntime(data);
            for (int number : List.of(11, 12, 11)) {
                assertTrue(rt.configure(number, station, 60, LkjData.LineDirection.UP).accepted());
                assertTrue(rt.start(0, 0).accepted());
                rt.notices(notices, true, START);
                assertEquals(number == 12 ? 1 : 0, notices.view().current().size());
            }
        }
    }

    @Test
    void lateStartOverlapAndTailReleaseUseChosenTrainCategory() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var rt = rig.host.runtime();
        var card = issue(rt, limit(12, "1.200", "1.300", 45), limit(13, "1.250", "1.400", 65));
        var orders = new LkjNotices(card);
        rt.configure(1, 1, 110);
        rt.start(0, 20);
        rt.notices(orders, true, START.minusMinutes(1));
        assertTrue(orders.view().current().isEmpty());
        rt.notices(orders, true, START);
        assertEquals(45, rt.targets().getFirst().speedKph());
        assertEquals(200, rt.targets().getFirst().routePositionMeters());
        for (int i = 1; i <= 210; i++) rt.speed(i, 20);
        rt.notices(orders, true, START);
        assertEquals(45, rt.occupiedLimit(), "head past, tail still on the limit");
        rt.notices(orders, false, START);
        assertEquals(55, rt.occupiedLimit());
        for (int i = 211; i <= 311; i++) rt.speed(i, 20);
        rt.notices(orders, false, START);
        assertTrue(orders.view().all().getFirst().passed());
        assertEquals(75, rt.occupiedLimit());
        rt.notices(orders, false, END);
        assertEquals(100, rt.occupiedLimit());
    }

    @Test
    void displaySelectionCancellationAndPersistenceAreOwnedByHost() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var host = rig.host;
        var card =
                issue(
                        host.runtime(),
                        limit(42, "1.200", "1.300", 45),
                        limit(42, "1.200", "1.300", 65));
        assertTrue(host.applySettings(rig.a, duty.settings(), card).accepted());
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertEquals(45, host.runtime().targets().getFirst().speedKph());
        var orders = host.memory().notices;
        var panel = new LkjPanels();
        panel.notices.update(orders.view(), false, 100, 1);
        panel.open(LkjPanels.Page.NOTICES);
        var actions = new ArrayList<LkjNotices.Release>();
        for (String key : List.of("1", "3", "1", "8", "confirm"))
            panel.notices.key(key, 0, false, actions::add);
        assertTrue(actions.isEmpty());
        assertEquals(LkjNoticePanel.Mode.ORDER, panel.view().notices().mode());
        panel.notices.key("confirm", 0, false, actions::add);
        var request = actions.getFirst();
        assertEquals(List.of(0), request.indices());
        assertEquals("18", request.order());
        for (var display : List.of(rig.displayB, rig.displayA)) {
            display.emit(
                    LkjHostEvents.REQUEST,
                    new LkjHostEvents.Request(
                            UUID.randomUUID(),
                            host.id(),
                            LkjHostEvents.Action.RELEASE_NOTICE,
                            List.of(),
                            0,
                            Map.of(),
                            null,
                            request),
                    rig.tick + 1);
            rig.cycle(0);
            if (display == rig.displayB) assertTrue(orders.released().isEmpty());
        }
        assertEquals(Map.of(0, "18"), orders.released());
        assertEquals(65, host.runtime().targets().getFirst().speedKph());
        assertTrue(host.applySettings(rig.a, duty.settings(), card).accepted());
        assertEquals(65, host.runtime().targets().getFirst().speedKph());
        var loaded = new LkjMonitorHost(host.id(), host.save());
        assertEquals(Map.of(0, "18"), loaded.memory().notices.released());
        assertTrue(host.applySettings(rig.a, duty.settings(), issue(host.runtime())).accepted());
        assertTrue(host.memory().notices.view().all().isEmpty());
        assertEquals("route_end", host.runtime().targets().getFirst().id());
    }

    @Test
    void shortcutUsesDisplayedOrdinalAndWireRoundTrips() throws Exception {
        var rt = new LkjHostEventTest.Rig().host.runtime();
        var card = issue(rt, limit(45, "1.800", "1.900", 40), limit(46, "1.300", "1.400", 70));
        rt.start(0, 0);
        var notices = new LkjNotices(card);
        rt.notices(notices, true, START);
        var session = new LkjSession();
        session.panels.notices.update(notices.view(), false, rt.position(), 1);
        var releases = new ArrayList<LkjNotices.Release>();
        for (var key : List.of("store", "1", "2", "8", "confirm", "confirm"))
            session.panels.notices.key(key, 0, true, releases::add);
        var change = releases.getFirst();
        assertEquals(List.of(1), change.indices());
        assertTrue(change.shortcut());
        var buf =
                new RegistryFriendlyByteBuf(
                        io.netty.buffer.Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            var packet =
                    new LkjDisplayData.Snapshot(
                            0,
                            LkjDisplayData.View.of(new LkjState(), session, false, 0),
                            new LkjCurveSync.Sender());
            LkjDisplayData.write(buf, packet);
            assertEquals(packet.dashboard(), LkjDisplayData.read(buf).dashboard());
        } finally {
            buf.release();
        }
        assertTrue(notices.release(change).accepted());
        rt.notices(notices, true, START);
        assertFalse(notices.release(change).accepted());
        assertFalse(new LkjNotices(issue(rt)).release(change).accepted());
    }

    @Test
    void directionOnlyOffersTheTwoJourneysAndKeepsDiskNumbers() {
        var state = new LkjState();
        var field = LkjSettings.Field.DIRECTION;
        assertEquals(List.of("下行", "上行"), state.settings.choices(field));
        assertEquals(LkjData.LineDirection.DOWN, state.settings.direction());
        assertFalse(state.settings.set(field, "2"));
        for (var dir : LkjData.LineDirection.values()) {
            var trip =
                    new DutyCard.Duty(
                            "K841", "001247", "001362", 12, 103, dir, false, false, "960", "16",
                            "343");
            state.settings = trip.settings();
            assertEquals(dir, state.settings.direction());
            var disk = state.save();
            assertEquals(
                    dir == LkjData.LineDirection.DOWN ? "1" : "2", disk.getString("DIRECTION"));
            assertEquals(dir, LkjState.read(disk).settings.direction());
        }
    }

    @Test
    void manualConfirmationIsSharedWithoutTransferringAnyNotices() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var a = new LkjDisplayState();
        var b = new LkjDisplayState();
        rig.displayA.close();
        rig.displayB.close();
        a.observers = b.observers = 1;
        a.display.connect(rig.host, rig.location, rig.a);
        b.display.connect(rig.host, rig.location, rig.b);
        rig.cycle(0);
        var s = a.session;
        s.key("settings", rig.host.state());
        s.draft.set(LkjSettings.Field.DRIVER, "456");
        s.draft.set(LkjSettings.Field.STATION, "2");
        a.display.submit(s, rig.tick + 1);
        assertEquals(LkjNoticePanel.Mode.NONE, s.panels.view().notices().mode());
        rig.cycle(0);
        var confirmed = s.panels.view().confirmation();
        assertEquals("B", confirmed.station());
        assertTrue(confirmed.changed(LkjSettings.Field.DRIVER));
        assertTrue(confirmed.changed(LkjSettings.Field.STATION));
        assertFalse(confirmed.changed(LkjSettings.Field.SECTION));
        assertFalse(confirmed.changed(LkjSettings.Field.CARS));
        assertEquals(confirmed, b.session.panels.view().confirmation());
        assertEquals(LkjNoticePanel.Mode.NONE, s.panels.view().notices().mode());
        s.key("settings", rig.host.state());
        s.draft.set(LkjSettings.Field.STATION, "99");
        a.display.submit(s, rig.tick + 1);
        rig.cycle(0);
        assertEquals(confirmed, s.panels.view().confirmation(), "rejected draft");
        a.display.request(LkjHostEvents.Action.START, 0, List.of(), rig.tick + 1);
        rig.cycle(0);
        assertTrue(rig.host.runtime().positioned());
        assertFalse(a.session.panels.view().confirmation().visible());
        assertFalse(b.session.panels.view().confirmation().visible());
        a.display.close();
        b.display.close();
    }

    @Test
    void settingPageNavigatesDirectionAndRemovingCardDropsOnlyTheDraft() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var s = new LkjSession();
        s.key("settings", rig.host.state());
        s.duty = issue(rig.host.runtime());
        s.draft = duty.settings();
        s.focus(LkjSettings.Field.SPEED_CLASS.ordinal());
        s.key("down", rig.host.state());
        assertEquals(LkjSession.DIRECTION_FOCUS, s.focus);
        for (String k : List.of("confirm", "down", "confirm")) s.key(k, rig.host.state());
        assertEquals(LkjData.LineDirection.UP, s.draft.direction());
        assertFalse(
                rig.host.applySettings(rig.a, s.draft, s.duty).accepted(),
                "this journey has no up data");
        s.cardRemoved();
        assertNull(s.duty);
        assertEquals(LkjSession.Page.MAIN, s.page);
        assertEquals("123", rig.host.state().settings.get(LkjSettings.Field.DRIVER));
        assertTrue(s.panels.messageVisible());
    }

    @Test
    void conditionsAndNoticeReceiptsDoNotReplaceDepartureParameters() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var session = new LkjSession();
        var p = session.panels;
        p.confirmation = rig.host.memory().confirmation;
        var accepted = p.view().confirmation();
        assertTrue(accepted.visible());
        session.key("query", rig.host.state());
        session.key("2", rig.host.state());
        assertEquals(LkjPanels.Page.CONDITIONS, p.view().page());
        assertEquals(accepted, p.view().confirmation());
        session.key("confirm", rig.host.state());
        assertEquals(LkjPanels.Page.NONE, p.view().page());
        p.notices.sending(0);
        p.notices.received(0);
        p.notices.tick(12);
        assertEquals(LkjNoticePanel.Mode.COUNT, p.view().notices().mode());
        p.notices.key("confirm", 0, false, c -> fail());
        assertEquals(accepted, p.view().confirmation());
        var buf =
                new RegistryFriendlyByteBuf(
                        io.netty.buffer.Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            var view = LkjDisplayData.View.of(rig.host.state(), session, true, 0);
            var packet = new LkjDisplayData.Snapshot(1, view, new LkjCurveSync.Sender());
            LkjDisplayData.write(buf, packet);
            assertEquals(packet.dashboard(), LkjDisplayData.read(buf).dashboard());
        } finally {
            buf.release();
        }
        p.confirmation = LkjSettings.Confirmation.NONE;
        p.notices.sending(20);
        assertFalse(p.view().confirmation().visible());
    }

    @Test
    void physicalDisplayWaitsForHostBeforeShowingReceiptAndAllNotices() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var screen = new LkjDisplayState();
        screen.observers = 2;
        rig.displayA.close();
        screen.display.connect(rig.host, rig.location, rig.a);
        rig.cycle(0);
        assertTrue(screen.display.ready());
        var s = screen.session;
        s.key("settings", rig.host.state());
        s.duty = issue(rig.host.runtime(), limit(87, "1.200", "1.500", 45));
        s.draft = duty.settings();
        screen.display.submit(s, rig.tick + 1);
        assertEquals(LkjNoticePanel.Mode.SENDING, s.panels.view().notices().mode());
        rig.cycle(0);
        assertEquals(LkjSession.Page.MAIN, s.page);
        assertEquals("000123", rig.host.state().settings.get(LkjSettings.Field.DRIVER));
        var confirmed = s.panels.view().confirmation();
        assertEquals("A", confirmed.station());
        assertEquals(LkjNoticePanel.Mode.SENDING, s.panels.view().notices().mode());
        for (int i = 0; i < 12; i++) rig.cycle(0);
        screen.display.syncNotices(rig.tick);
        var panel = s.panels.notices;
        assertEquals(LkjNoticePanel.Mode.COUNT, s.panels.view().notices().mode());
        assertEquals(1, s.panels.view().notices().count());
        for (int i = 0; i < 2; i++) panel.key("confirm", 0, false, r -> fail());
        assertEquals(LkjPanels.Page.NOTICES, s.panels.page());
        assertEquals(87, s.panels.view().notices().rows().getFirst().notice().command());
        panel.key("0", 0, false, r -> fail());
        assertEquals(confirmed, s.panels.view().confirmation());
        assertEquals(LkjNoticePanel.Mode.NONE, s.panels.view().notices().mode());
        screen.display.close();
    }

    @Test
    void savingAndReopeningOrdersPreservesTheEnteredNumberWithoutACatalog() throws Exception {
        try (var fs = new InMemoryVfs("test:export")) {
            var volume = new VfsWorkVolume(UUID.randomUUID(), fs);
            var desk = new DutyDesk(volume);
            var record = limit(1, "1.200", "1.300", 45).edit(1, "137");
            desk.save("卡内揭示", List.of(record));
            assertEquals(List.of(record.encode()), desk.open("卡内揭示"));
            assertTrue(volume.listMeta("lkj/ickgl").isEmpty());
        }
    }

    @Test
    void zeroReceiptAndMovingShortcutDoNotOpenFileMaintenance() throws Exception {
        var panel = new LkjPanels();
        panel.notices.sending(10);
        panel.notices.tick(39);
        assertEquals(LkjNoticePanel.Mode.SENDING, panel.view().notices().mode());
        panel.notices.received(0);
        panel.notices.tick(40);
        assertEquals(LkjNoticePanel.Mode.COUNT, panel.view().notices().mode());
        assertTrue(panel.notices.key("confirm", 0, false, r -> fail()));
        assertEquals(LkjNoticePanel.Mode.NONE, panel.view().notices().mode());
        assertEquals(LkjPanels.Page.NONE, panel.page());
        var rig = new LkjHostEventTest.Rig();
        var card = issue(rig.host.runtime(), limit(88, "1.200", "1.300", 45));
        assertTrue(rig.host.applySettings(rig.a, duty.settings(), card).accepted());
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        rig.cycle(15);
        var orders = rig.host.memory().notices;
        panel.notices.update(orders.view(), false, rig.host.runtime().position(), 1);
        for (String k : List.of("store", "1", "1", "9", "confirm", "confirm")) {
            assertTrue(
                    panel.notices.key(
                            k,
                            0,
                            true,
                            change -> {
                                rig.displayA.emit(
                                        LkjHostEvents.REQUEST,
                                        new LkjHostEvents.Request(
                                                UUID.randomUUID(),
                                                rig.host.id(),
                                                LkjHostEvents.Action.RELEASE_NOTICE,
                                                List.of(),
                                                0,
                                                Map.of(),
                                                null,
                                                change),
                                        rig.tick + 1);
                            }));
        }
        rig.cycle(15);
        assertEquals(Map.of(0, "19"), orders.released());
        assertTrue(orders.view().current().isEmpty());
        assertEquals("route_end", rig.host.runtime().targets().getFirst().id());
    }

    @Test
    void twoOccurrencesOfSameKilometreSurviveCompilationCardAndRuntime(@TempDir Path dir)
            throws Exception {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var id = UUID.randomUUID();
        var r =
                new LkjData.Route(
                        id,
                        1,
                        "清河线",
                        1000,
                        LkjData.Direction.FORWARD,
                        a,
                        b,
                        List.of(
                                new LkjData.Mileage(0, 500, 10, 1),
                                new LkjData.Mileage(500, 1000, 10.2, 1)),
                        List.of(),
                        List.of(new LkjData.SpeedLimit(0, 1000, 100)),
                        List.of(),
                        List.of(
                                new LkjData.StationPoint(a, 100, 100),
                                new LkjData.StationPoint(b, 900, 900)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        var files =
                LkjDataCodec.compile(
                        new LkjData.Project(
                                UUID.randomUUID(),
                                "清河",
                                "output",
                                List.of(
                                        new LkjData.Station(a, 1, "清河"),
                                        new LkjData.Station(b, 2, "石桥")),
                                List.of(r),
                                Set.of(id)));
        try (var fs = new InMemoryVfs("test:chain")) {
            var volume = new VfsWorkVolume(UUID.randomUUID(), fs);
            volume.publish("output", files);
            var desk = new DutyDesk(volume);
            desk.catalog("output", duty, false);
            var n = limit(1117, "0", "0", 45).withRange(r, 300, 600);
            assertEquals(n.start().kilometre(), n.end().kilometre());
            assertEquals("A", n.end().sequence());
            assertEquals(new BigDecimal("0.300"), n.length());
            var card = dir.resolve("card.nbt");
            LkjCardFile.writeDuty(card, desk.issue("output", duty, List.of(n)));
            var rt = new LkjRuntime(LkjDataCodec.load(files).data());
            var notices = new LkjNotices(LkjCardFile.readDuty(card));
            assertTrue(rt.configure(1, 1, 50).accepted());
            assertTrue(rt.start(0, 20).accepted());
            rt.notices(notices, true, START);
            assertEquals(300, rt.targets().getFirst().routePositionMeters());
            for (int i = 1; i <= 450; i++) rt.speed(i, 20);
            rt.notices(notices, true, START);
            assertEquals(45, rt.occupiedLimit());
            for (int i = 451; i <= 551; i++) rt.speed(i, 20);
            rt.notices(notices, true, START);
            assertEquals(100, rt.occupiedLimit());
        }
    }
}
