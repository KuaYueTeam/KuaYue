package cn.kycraft.kuayue.dispatch;

import cn.kycraft.kuayue.dispatch.StationFeed.Notice;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.StationTelemetry.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.dispatch.DmisDiagram.Path;
import cn.kycraft.kuayue.dispatch.DmisDiagram.Window;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class DmisTrackingTest {
    private static final List<Window> WINDOWS =
            List.of(
                    new Window("x", "X", 1, 0, List.of()),
                    new Window("s", "S", 9, 0, List.of()),
                    new Window("i", "ⅠG", 5, 0, List.of("stock")));
    private static final Path IN = new Path("x", "i", "x", List.of("1", "2"), Map.of("p", true));
    private static final Path OUT = new Path("i", "s", "exit", List.of("4", "5"), Map.of());
    private static final DmisDiagram DIAGRAM = new DmisDiagram("A", WINDOWS, List.of(IN, OUT));
    private final DmisTracker book = new DmisTracker(DIAGRAM);

    private static PointSnapshot point(PointPosition pos, boolean inverted) {
        return new PointSnapshot("A", "p", "5号岔", Set.of("p"), pos, ON, OFF, OFF, true, inverted);
    }

    private static StationTelemetrySnapshot observation(String signal, String... occupied) {
        Set<String> red = Set.of(occupied);
        var sections =
                List.of("1", "2", "stock", "4", "5").stream()
                        .map(
                                id ->
                                        new SectionSnapshot(
                                                "A",
                                                id,
                                                id,
                                                red.contains(id) ? ON : OFF,
                                                ON,
                                                ON,
                                                OFF,
                                                true))
                        .toList();
        var signals =
                List.of("x", "exit").stream()
                        .map(
                                id -> {
                                    boolean open = id.equals(signal);
                                    return new SignalSnapshot(
                                            "A",
                                            id,
                                            id,
                                            Set.of(open ? "L" : "H"),
                                            Set.of(open ? "L" : "H"),
                                            ON,
                                            open ? ON : OFF,
                                            true);
                                })
                        .toList();
        return new StationTelemetrySnapshot(
                signals,
                sections,
                List.of(point(PointPosition.REVERSE, false)),
                List.of(),
                List.of(),
                true,
                Set.of());
    }

    @Test
    void onlyAProvedCurrentRouteCanSendAndLossOfCoverageDoesNotReplayOldRoutes() {
        var sent = new ArrayList<String>();
        java.util.function.BiPredicate<String, String> deliver =
                (number, body) -> sent.add(number + " " + body);
        book.report(0, "x", "G123", "甲");
        var clear = observation("x");
        book.tick(observation(""), 1);
        assertFalse(book.advise(observation(""), 1, deliver));
        book.tick(clear, 2);
        assertFalse(book.advise(clear, 2, (no, body) -> false));
        book.tick(observation(""), 3);
        assertFalse(book.advise(observation(""), 22, deliver));
        book.tick(clear, 23);
        assertTrue(book.advise(clear, 23, deliver));
        assertFalse(book.advise(clear, 24, deliver));
        book.tick(null, 25);
        book.tick(clear, 26);
        assertFalse(book.advise(clear, 26, deliver));
        assertEquals(1, sent.size());
        assertTrue(sent.getFirst().contains("G123 接车"));
        assertTrue(sent.getFirst().contains("X → ⅠG"));
        book.report(book.revision, "x", "G124", "乙");
        assertTrue(book.advise(clear, 27, deliver));
        book.tick(observation(""), 28);
        assertTrue(book.advise(observation(""), 28, deliver));
        book.tick(clear, 29);
        assertTrue(book.advise(clear, 29, deliver));
        assertEquals(3, sent.size());
    }

    @Test
    void aRouteBeingReleasedCannotIssueAnAdvisoryEvenIfTheLampIsStillLit() {
        book.report(0, "x", "G123", "甲");
        var clear = observation("x");
        var held = new ArrayList<>(clear.sections());
        held.set(0, new SectionSnapshot("A", "1", "1", OFF, ON, ON, ON, true));
        var releasing =
                new StationTelemetrySnapshot(
                        clear.signals(),
                        held,
                        clear.points(),
                        List.of(),
                        List.of(),
                        true,
                        Set.of());
        book.tick(releasing, 1);
        assertFalse(book.advise(releasing, 1, (n, b) -> fail("route releasing")));
        book.tick(clear, 2);
        assertTrue(book.advise(clear, 2, (n, b) -> true));
    }

    @Test
    void advisoriesRejectConflictingWindowsAndUnknownLocks() {
        book.report(0, "x", "K4", "甲");
        book.report(1, "i", "K5", "乙");
        var clear = observation("x");
        book.tick(clear, 10);
        assertFalse(book.advise(clear, 10, (n, b) -> fail("conflict")));
        book.report(book.revision, "i", "", "乙");
        var sections =
                clear.sections().stream()
                        .map(
                                s ->
                                        new SectionSnapshot(
                                                s.area(),
                                                s.sectionId(),
                                                s.name(),
                                                OFF,
                                                ON,
                                                UNKNOWN,
                                                OFF,
                                                true))
                        .toList();
        var missing =
                new StationTelemetrySnapshot(
                        clear.signals(),
                        sections,
                        clear.points(),
                        List.of(),
                        List.of(),
                        true,
                        Set.of());
        book.tick(missing, 11);
        assertFalse(book.advise(missing, 11, (n, b) -> fail("unknown lock")));
        book.tick(clear, 12);
        assertTrue(book.advise(clear, 12, (n, b) -> true));
    }

    @Test
    void movesOnlyOnOrderedEdgesAndLogsOnceAcrossMidnight() {
        book.report(0, "x", "k711", "甲");
        book.tick(observation("x"), 10);
        book.tick(observation(""), 11);
        assertEquals(0, book.at("x").entered);
        book.tick(observation("x"), 12);
        book.tick(observation("", "1"), 13);
        book.tick(observation("", "1", "2"), 14);
        book.tick(observation("", "2", "stock"), 15);
        assertEquals(0, book.at("x").arrived);
        book.tick(observation("", "stock"), 16);
        assertNull(book.at("x"));
        assertEquals("K711", book.at("i").number);
        assertEquals(16, book.at("i").arrived);
        book.report(book.revision, "i", "K712", "乙");
        book.tick(observation("exit", "stock"), 17);
        book.tick(observation("", "stock", "4"), 86400001);
        assertNull(book.at("i"));
        assertEquals("K712", book.at("s").number);
        book.tick(observation("", "5"), 86400002);
        book.tick(observation(""), 86400003);
        book.tick(observation(""), 86400004);
        assertEquals(1, book.rows.size());
        var r = book.rows.getFirst();
        assertFalse(r.active());
        assertEquals(13, r.entered);
        assertEquals(16, r.arrived);
        assertEquals(86400001, r.departed);
        assertEquals(86400003, r.left);
        assertEquals("K711", r.firstNumber);
        assertFalse(r.through);
    }

    @Test
    void abnormalRedBandDoesNotMoveTheNumberOrIssueAnAdvisory() {
        book.report(0, "x", "K5", "甲");
        var clear = observation("x");
        book.tick(clear, 10);
        var readings = new ArrayList<>(clear.sections());
        var abnormal = new SectionSnapshot("A", "1", "1", UNKNOWN, ON, ON, OFF, true);
        assertEquals(ON, abnormal.occupied());
        assertEquals(OFF, abnormal.valid());
        readings.set(0, abnormal);
        var fault = new StationTelemetrySnapshot(
                clear.signals(), readings, clear.points(), List.of(), List.of(), true, Set.of());
        book.tick(fault, 11);
        assertFalse(book.advise(fault, 11, (n, b) -> fail("abnormal track")));
        book.tick(clear, 12);
        assertEquals(0, book.at("x").entered);
        assertEquals(0, book.at("x").arrived);
    }

    @Test
    void outageAndExistingRedDoNotBecomeArrivals() {
        book.report(0, "x", "K5", "甲");
        book.tick(observation("x", "1"), 10);
        assertEquals(0, book.at("x").entered);
        book.tick(observation("x"), 11);
        book.tick(null, 12);
        book.tick(observation("", "1"), 13);
        assertEquals(0, book.at("x").entered);
        book.tick(observation("x"), 14);
        book.tick(observation("", "1"), 15);
        book.tick(null, 16);
        book.tick(observation("", "stock"), 17);
        assertEquals("待核对", book.at("x").state());
        assertEquals(0, book.at("x").arrived);
    }

    @Test
    void ambiguousOrReversedOrderDoesNotMoveAWindow() {
        var other = new Path("x", "i", "x", List.of("2", "1"), Map.of());
        var ambiguous = new DmisTracker(new DmisDiagram("A", WINDOWS, List.of(IN, other)));
        ambiguous.report(0, "x", "D5", "甲");
        ambiguous.tick(observation("x"), 10);
        ambiguous.tick(observation("", "1"), 11);
        assertEquals(0, ambiguous.at("x").entered);
        book.report(0, "x", "D5", "甲");
        book.tick(observation("x"), 10);
        book.tick(observation("", "1"), 11);
        book.tick(observation("", "stock"), 12);
        assertTrue(book.at("x").check);
        assertNull(book.at("i"));
    }

    @Test
    void throughRequiresRealDepartureAndPriorExitPermission() {
        book.report(0, "x", "D5", "甲");
        book.tick(observation("x"), 10);
        book.tick(observation("", "1"), 11);
        book.tick(observation("", "2"), 12);
        book.tick(observation("exit", "stock"), 13);
        book.tick(observation("", "4"), 14);
        assertEquals("通过", book.at("s").state());
        book.tick(observation("", "5"), 15);
        book.tick(observation(""), 16);
        assertEquals(1, book.rows.size());
        assertTrue(book.rows.getFirst().through);
        assertFalse(book.rows.getFirst().active());
    }

    @Test
    void clearWithoutDepartureEvidenceRequiresReview() {
        book.report(0, "i", "K812", "甲");
        book.tick(observation("", "stock"), 2);
        book.tick(observation("", "4"), 3);
        var row = book.at("i");
        assertTrue(row.check);
        assertEquals(0, row.departed);
        assertEquals(0, row.arrived);
    }

    @Test
    void stockReportDoesNotImplyAnArrivalAndUnidentifiedOccupancyDoesNotAddRows() {
        book.tick(observation("", "stock"), 1);
        assertTrue(book.rows.isEmpty());
        book.report(0, "i", "K812", "甲");
        book.tick(observation("exit", "stock"), 2);
        book.tick(observation("", "4"), 3);
        assertEquals(0, book.at("s").arrived);
        assertEquals(3, book.at("s").departed);
    }

    @Test
    void archivePersistsAndRemainsScopedToHost() {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var store = new DmisStations();
        store.report(a, BlockPos.ZERO, DIAGRAM, "i", 0, "D5", "甲");
        var loaded = DmisStations.load(store.save(new CompoundTag(), null), null);
        assertTrue(loaded.view(b, "A").isEmpty());
        assertTrue(loaded.view(a, "B").isEmpty());
        assertEquals(
                "D5",
                loaded.view(a, "A")
                        .getList("Rows", Tag.TAG_COMPOUND)
                        .getCompound(0)
                        .getString("Number"));
        loaded.report(a, BlockPos.ZERO, DIAGRAM, "i", 1, "D6", "乙");
        assertThrows(
                IllegalArgumentException.class,
                () -> loaded.report(a, BlockPos.ZERO, DIAGRAM, "x", 1, "K2", "乙"));
        assertThrows(
                IllegalArgumentException.class,
                () -> loaded.report(a, BlockPos.ZERO, DIAGRAM, "x", 2, "D6", "甲"));
        assertThrows(
                IllegalArgumentException.class,
                () -> loaded.report(a, BlockPos.ZERO, DIAGRAM, "x", 2, "<script>", "乙"));
        loaded.report(a, BlockPos.ZERO, DIAGRAM, "i", 2, "", "甲");
        assertEquals(
                "已撤销",
                loaded.view(a, "A")
                        .getList("Rows", Tag.TAG_COMPOUND)
                        .getCompound(0)
                        .getString("State"));
    }

    private static StationTelemetrySnapshot released() {
        var sample = observation("");
        return new StationTelemetrySnapshot(
                sample.signals(),
                sample.sections().stream()
                        .map(
                                sec ->
                                        new SectionSnapshot(
                                                "A",
                                                sec.sectionId(),
                                                sec.name(),
                                                OFF,
                                                ON,
                                                OFF,
                                                OFF,
                                                true))
                        .toList(),
                sample.points(),
                List.of(),
                List.of(),
                true,
                Set.of());
    }

    @Test
    void cancelRequiresContinuousProofOfUnusedRouteAndOriginalRecipient() {
        for (String scenario : List.of("cancel", "change", "lost", "entered")) {
            var tracker = new DmisTracker(DIAGRAM);
            tracker.report(0, "x", "G123", "甲");
            var sent = new ArrayList<String>();
            var target = new String[] {"A"};
            java.util.function.BiConsumer<StationTelemetrySnapshot, Integer> advance =
                    (s, t) -> {
                        tracker.tick(s, t);
                        tracker.advise(
                                s,
                                t,
                                (number, track, entry, through, direction) -> new Notice("甲", "停车", false),
                                n -> target[0],
                                (n, body) -> sent.add(body));
                    };
            advance.accept(observation("x"), 1);
            assertEquals(List.of("停车"), sent);
            if (scenario.equals("change")) target[0] = "B";
            if (scenario.equals("lost")) advance.accept(null, 2);
            if (scenario.equals("entered")) advance.accept(observation("", "1"), 2);
            advance.accept(observation(""), 3);
            assertEquals(1, sent.size());
            advance.accept(released(), 4);
            advance.accept(released(), 5);
            assertEquals(scenario.equals("cancel") ? 2 : 1, sent.size(), scenario);
            if (scenario.equals("cancel")) assertTrue(sent.getLast().contains("取消"));
        }
    }

    @Test
    void upgradingThroughRequiresBothProvedRoutesAndDoesNotRepeatExit() {
        book.report(0, "x", "G123", "甲");
        var sent = new ArrayList<String>();
        var x = observation("x");
        var both =
                new StationTelemetrySnapshot(
                        List.of(x.signals().getFirst(), observation("exit").signals().getLast()),
                        x.sections(),
                        x.points(),
                        List.of(),
                        List.of(),
                        true,
                        Set.of());
        int time = 1;
        for (var s :
                List.of(
                        x,
                        both,
                        both,
                        observation("exit", "1"),
                        observation("exit", "2"),
                        observation("exit", "stock"),
                        observation("exit", "stock"))) {
            book.tick(s, time);
            book.advise(
                    s,
                    time++,
                    (n, track, entry, through, direction) ->
                            new Notice("甲", !entry ? "发车" : through ? "通过" : "注意出站", through),
                    n -> "A",
                    (n, body) -> sent.add(body));
        }
        assertEquals(List.of("注意出站", "通过"), sent);
    }

    @Test
    void throughCorrectionRequiresConfirmedExitCancellationAndOriginalRadio() {
        book.report(0, "x", "G123", "甲");
        var sent = new ArrayList<String>();
        var address = new String[] {"A"};
        var time = new long[] {0};
        java.util.function.Consumer<StationTelemetrySnapshot> observe = snap -> {
            book.tick(snap, ++time[0]);
            book.advise(snap, time[0],
                    (n, w, entry, through, direction) -> new Notice("甲", through ? "通过" : "注意出站", through),
                    n -> address[0], (n, body) -> sent.add(body));
        };
        var x = observation("x");
        var both = new StationTelemetrySnapshot(
                List.of(x.signals().getFirst(), observation("exit").signals().getLast()),
                x.sections(), x.points(), List.of(), List.of(), true, Set.of());
        var releasedExit = new StationTelemetrySnapshot(
                x.signals(), x.sections().stream()
                        .map(sec -> OUT.throat().contains(sec.sectionId())
                                ? new SectionSnapshot("A", sec.sectionId(), sec.name(), OFF, ON, OFF, OFF, true)
                                : sec)
                        .toList(),
                x.points(), List.of(), List.of(), true, Set.of());
        observe.accept(both);
        observe.accept(null);
        observe.accept(new StationTelemetrySnapshot(
                List.of(x.signals().getFirst()), releasedExit.sections(), x.points(),
                List.of(), List.of(), true, Set.of()));
        observe.accept(x);
        address[0] = "B";
        observe.accept(releasedExit);
        assertEquals(List.of("通过"), sent);
        address[0] = "A";
        observe.accept(releasedExit);
        observe.accept(releasedExit);
        assertEquals(List.of("通过", "注意出站"), sent);
        observe.accept(both);
        assertEquals(List.of("通过", "注意出站", "通过"), sent);
    }

    @Test
    void interlockingTrackingContinuesWhenStpcRadioNotCollectingAndSuppressesAdvice() {
        var store = new DmisStations();
        var tracker = new DmisTracker(DIAGRAM);
        tracker.report(0, "x", "G123", "甲");
        var sent = new ArrayList<String>();
        DmisTracker.Formatter fmt =
                (n, track, entry, through, direction) -> new Notice("甲", entry ? "接车开放" : "发车开放", false);

        // STPC chunk unloaded (collecting == false): interlocking snapshot STILL drives tracker
        // without marking the moving train 待核对, while suppressing wireless GSM-R advice!
        long t = 100;
        for (var snap :
                List.of(
                        observation("x"),
                        observation("", "1"),
                        observation("", "1", "2"),
                        observation("", "2", "stock"),
                        observation("", "stock"))) {
            store.tickStation(tracker, snap, t, t, false, fmt, n -> "RADIO-A", (n, b) -> sent.add(b));
            t++;
        }
        assertTrue(sent.isEmpty(), "Wireless advice must stay suppressed while collecting == false");
        assertNull(tracker.at("x"));
        var arrived = tracker.at("i");
        assertNotNull(arrived, "Train must advance to ⅠG even while STPC radio is not collecting");
        assertFalse(arrived.check, "Live interlocking tracking must NOT mark train 待核对");
        assertEquals("到达", arrived.state());

        // STPC chunk loads again (collecting == true): wireless advice resumes cleanly!
        var exitOpen = observation("exit", "stock");
        store.tickStation(tracker, exitOpen, t, t, true, fmt, n -> "RADIO-A", (n, b) -> sent.add(b));
        assertEquals(List.of("发车开放"), sent);
    }

    @Test
    void aLostOccupiedStockNeedsReviewButEmptyPreregistrationSurvives() {
        book.report(0, "i", "G123", "甲");
        book.tick(observation(""), 1);
        book.tick(null, 2);
        book.tick(observation(""), 3);
        assertFalse(book.at("i").check);
        book.tick(observation("", "stock"), 4);
        book.tick(null, 5);
        book.tick(observation(""), 6);
        assertTrue(book.at("i").check);
    }

    @Test
    void aLongThroughTrainCanEnterTwoExitSectionsAtOnce() {
        book.report(0, "x", "G123", "甲");
        book.tick(observation("x"), 1);
        book.tick(observation("", "1"), 2);
        book.tick(observation("", "2"), 3);
        book.tick(observation("exit", "2", "stock"), 4);
        book.tick(observation("", "stock", "4", "5"), 5);
        book.tick(observation(""), 6);
        var r = book.rows.getFirst();
        assertFalse(r.check);
        assertTrue(r.through);
        assertEquals(6, r.left);
    }

    @Test
    void failedCancellationRetriesOnlyAtOriginalCabEvenIfPlanDisappeared() {
        book.report(0, "x", "G123", "甲");
        var sent = new ArrayList<String>();
        var first = observation("x");
        book.tick(first, 1);
        book.advise(first, 1, (n, s, a, b, c) -> new Notice("通过村", "通过村站停车", false),
                n -> "A", (n, text) -> sent.add(text));
        var closed = observation("");
        book.tick(closed, 2);
        book.advise(closed, 2, (n, s, a, b, c) -> Notice.NONE, n -> "A", (n, text) -> false);
        book.tick(released(), 3);
        book.advise(released(), 3, (n, s, a, b, c) -> Notice.NONE, n -> "", (n, text) -> false);
        assertFalse(book.alarm().isEmpty());
        book.advise(released(), 24, (n, s, a, b, c) -> Notice.NONE, n -> "A", (n, text) -> sent.add(text));
        assertEquals(2, sent.size());
        assertTrue(sent.getLast().contains("通过村站接车进路已取消"));
        assertEquals("", book.alarm());
    }

    @Test
    void reportsHaveTheirOwnCursorBeyondScreenLimitAndCorruptionIsIsolated() {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var store = new DmisStations();
        for (int i = 0; i < 125; i++) {
            store.report(a, BlockPos.ZERO, DIAGRAM, "i", i * 2, "D5", "甲");
            store.report(a, BlockPos.ZERO, DIAGRAM, "i", i * 2 + 1, "", "甲");
        }
        var ids = new java.util.HashSet<UUID>();
        long cursor = -1;
        for (int i = 0; i < 2; i++) {
            var page = store.reports(a, "A", cursor);
            cursor = page.getLong("Revision");
            for (Tag raw : page.getList("Rows", Tag.TAG_COMPOUND)) {
                var item = (CompoundTag) raw;
                assertTrue(item.getBoolean("Cancelled"));
                assertTrue(ids.add(item.getUUID("Registration")));
            }
        }
        assertEquals(125, ids.size());
        assertEquals(100, store.view(a, "A").getList("Rows", Tag.TAG_COMPOUND).size());
        store.report(b, BlockPos.ZERO, DIAGRAM, "x", 0, "D1", "乙");
        var tag = store.save(new CompoundTag(), null);
        for (Tag raw : tag.getList("Stations", Tag.TAG_COMPOUND))
            if (((CompoundTag) raw).getUUID("Host").equals(b))
                ((CompoundTag) raw).putByteArray("Tracker", new byte[]{13, 14});
        for (int i = 0; i < 2; i++) {
            var loaded = DmisStations.load(tag, null);
            assertFalse(loaded.reports(b, "A", 0).getString("Error").isBlank());
            assertEquals(cursor, loaded.reports(a, "A", cursor).getLong("Revision"));
            tag = loaded.save(new CompoundTag(), null);
            assertEquals(2, tag.getList("Stations", Tag.TAG_COMPOUND).size());
        }
    }

    @Test
    void aCursorBehindTheArchiveReportsTheGapAndContinuesWithRecoverableRows() {
        var host = UUID.randomUUID();
        var store = new DmisStations();
        for (int i = 0; i < 502; i++) {
            store.report(host, BlockPos.ZERO, DIAGRAM, "i", 2L * i, "D5", "甲");
            store.report(host, BlockPos.ZERO, DIAGRAM, "i", 2L * i + 1, "", "甲");
        }
        var saved = DmisStations.load(store.save(new CompoundTag(), null), null);
        var first = saved.reports(host, "A", 1);
        assertTrue(first.getString("Error").contains("2 至 4"));
        assertTrue(first.getBoolean("More"));
        long after = 1;
        int count = 0;
        for (int i = 0; i < 10; i++) {
            var page = saved.reports(host, "A", after);
            count += page.getList("Rows", Tag.TAG_COMPOUND).size();
            after = page.getLong("Revision");
            if (!page.getBoolean("More")) break;
        }
        assertEquals(500, count);
        assertEquals(1004, after);
    }
}
