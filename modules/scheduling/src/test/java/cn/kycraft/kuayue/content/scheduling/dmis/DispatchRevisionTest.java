package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentreTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile;
import cn.kycraft.kuayue.content.scheduling.diagram.WorkWindow;

import org.junit.jupiter.api.Test;

import java.util.*;

class DispatchRevisionTest {
    private static final Rules RULES = new Rules(120, new Interval(120), new Interval(120), new Interval(90));

    private static Route route(UUID start, int first) {
        var stations = new ArrayList<Station>();
        for (int i = 0; i < 3; i++) {
            stations.add(new Station(i == 0 ? start : new UUID(first, i), "站" + (first + i),
                    List.of(new Track(new UUID(first + 20, i), "Ⅰ"), new Track(new UUID(first + 30, i), "Ⅱ")), 0, 1));
        }
        return new Route("图" + first,
                new Line(new UUID(first, 9), "线" + first, stations, Collections.nCopies(2, new Section(30, 30))));
    }

    private static final Route LINE = route(new UUID(0, 0), 1);

    private static Request train(String number, int time, int running, int day, int period, int track) {
        var stops = List.of(new Stop(0, track, 0), new Stop(1, track, new Interval(0), Standard.pure(running)),
                new Stop(2, track, new Interval(0), Standard.pure(running)));
        return new Request(number, true, new Stock("客", 72, 1, 1), day * DAY_SECONDS + time,
                stops, true, true, List.of(day), period > 0 ? new Fixed(period, 0, Map.of()) : null, 0);
    }

    private static byte[] data(List<Route> routes, List<Request> requests, List<WorkWindow> works) {
        return DiagramFile.drawing(routes, new Job(DATE.toString(), RULES, requests, works));
    }

    private static DispatchCentre load(byte[] data) {
        var db = new DispatchCentre();
        db.enable(db.publish(data, "编图", T), DATE, "维护", T);
        return db;
    }

    private static DispatchCentre centre(Request... requests) {
        return load(data(List.of(LINE), List.of(requests), List.of()));
    }

    private static DispatchPlan copy(DispatchPlan day) {
        return PlanFile.decode(PlanFile.encode(day));
    }

    @Test
    void twoMidnightsWithAndWithoutOpeningIntermediateDates() {
        var db = centre(train("G123", 80000, 50000, 0, 0, 0));
        var t = db.day(DATE).trains.getFirst();
        var last = read(db.snapshot()).day(DATE.plusDays(2)).trains.getFirst();
        assertEquals(t.runKey, last.runKey);
        assertEquals(t.start().arr - 2880, last.start().arr);
        assertEquals(t.end().key, last.end().key);
        assertEquals(t.start().arrSecond, last.start().arrSecond);
    }

    @Test
    void adjustedRunAlsoUpdatesOpenedDaysAndFollowsDelayAcrossRestart() {
        var db = centre(train("G123", 86160, 120, 0, 0, 0));
        var first = copy(db.day(DATE));
        var old = db.day(DATE.plusDays(1));
        db.day(DATE.plusDays(2));
        var t = first.trains.getFirst();
        t.number = "G999";
        t.end().move(1439);
        db.commit(first, first.revision, "甲", T);
        var second = copy(db.day(DATE.plusDays(1)));
        assertNotEquals(old.revision, second.revision);
        assertEquals("G999", second.trains.getFirst().number);
        second.trains.getFirst().end().move(2);
        db.commit(second, second.revision, "乙", T);
        var restored = read(db.snapshot());
        var last = restored.day(DATE.plusDays(2)).trains.getFirst();
        assertEquals(1, last.end().dep);
        assertEquals(t.runKey, last.runKey);
        assertEquals(last.end().dep + 2880, restored.day(DATE).trains.getFirst().end().dep);
    }

    @Test
    void withdrawnAfterMidnightOnlyReachesSelectedStationInWindow() {
        var db = centre(train("G123", 86340, 120, 0, 0, 0));
        var plan = db.day(DATE);
        var a = plan.sites.get(1).id();
        var b = plan.sites.get(2).id();
        long from = T + DAY_MILLIS, end = from + 900000;
        assertEquals(2, db.issue(plan, Set.of(a, b), from, end, "甲", T));
        for (var site : Set.of(a, b)) {
            db.receive(site, T + 1);
            db.sign(site, db.station(site).lastPlan().id, "值班员", T + 2);
        }
        var next = copy(db.day(DATE.plusDays(1)));
        next.trains.clear();
        db.commit(next, next.revision, "乙", from);
        assertEquals(1, db.issue(next, Set.of(b), from, end, "乙", from));
        assertEquals(1, db.station(b).lastPlan().removed.size());
        assertEquals(1, db.station(a).mail.size());
        assertTrue(db.station(a).lastPlan().signed > 0);
        assertEquals(1, db.issue(next, Set.of(a), from, end, "乙", from));
    }

    @Test
    void longTermRulesFollowServiceDateAndTemplatesHaveNoReportsOrKeys() {
        var db = centre(train("G123", 86340, 120, 0, 1, 0));
        var day = copy(db.day(DATE));
        var extra = PlanFile.copy(day.trains.getFirst());
        extra.number = "K99";
        extra.start().actualArrived = T;
        var period = new DispatchPlan.Period("12/25/2026", "12/27/2026");
        day.extra.put("K99", new DispatchPlan.Extra(period, extra));
        day.suspended.put("G123", period);
        db.commit(day, 0, "甲", T);
        var next = read(db.snapshot()).day(DATE.plusDays(1));
        assertEquals(2, next.trains.size());
        assertEquals(1, next.trains.stream().filter(next::suspended).count());
        var template = next.extra.get("K99").train();
        assertTrue(template.runKey.isEmpty());
        assertTrue(template.calls.stream().allMatch(c -> c.key.isEmpty() && c.actualArrived == 0));
    }

    @Test
    void undoPreservesOtherSeatsAndRefusesOverlappingChanges() {
        var db = centre(train("G123", 100, 120, 0, 0, 0), train("G125", 730, 120, 0, 0, 1));
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var p = copy(db.day(DATE));
        p.trains.getFirst().number = "G111";
        db.adjust(a, p, 0, "甲", T, true);
        var q = copy(p);
        q.trains.getLast().number = "G222";
        q.trains.getFirst().end().note = "保留";
        db.adjust(b, q, 1, "乙", T, true);
        db.undo(a, q, "甲", T);
        var r = copy(db.day(DATE));
        assertEquals("G123", r.trains.getFirst().number);
        assertEquals("保留", r.trains.getFirst().end().note);
        assertEquals("G222", r.trains.getLast().number);
        r.trains.getLast().number = "G333";
        db.adjust(a, r, r.revision, "甲", T, true);
        assertThrows(IllegalArgumentException.class, () -> db.undo(b, r, "乙", T));
        assertSame(r, db.day(DATE));
    }

    @Test
    void splitTransfersDownstreamCallsAndCanBeUndone() {
        var db = load(file(31, 35));
        var d = db.day(DATE);
        var desk = UUID.randomUUID();
        var original = d.trains.getFirst();
        var middle = original.calls.get(1);
        db.split(desk, d, original.runKey, middle.key, "甲", T);
        var split = db.day(DATE);
        var head = split.trains.getFirst();
        var tail = split.trains.getLast();
        assertEquals(2, split.trains.size());
        assertEquals(original.runKey, head.runKey);
        assertNotEquals(head.runKey, tail.runKey);
        assertNotEquals(head.end().key, tail.start().key);
        assertEquals(original.end().key, tail.end().key);
        assertEquals(middle.arrSecond, head.end().depSecond);
        assertEquals(middle.depSecond, tail.start().arrSecond);
        assertTrue(head.terminal && tail.origin);
        db.undo(desk, split, "甲", T);
        assertEquals(1, db.day(DATE).trains.size());
        assertEquals(middle.key, db.day(DATE).trains.getFirst().calls.get(1).key);
    }

    @Test
    void opposingRunsAreReviewedBeforeDispatchAndDoNotPreventConfirmedDelivery() throws Exception {
        var line = cn.kycraft.kuayue.content.scheduling.diagram.SurveyLines.read(
                cn.kycraft.kuayue.interlocking.survey.DiagramAtlas.singleTrack()).getFirst();
        var stops = List.of(new Stop(0, 0, 0), new Stop(1, 0, 0));
        var fast = new Stock("客", 72, 1, 1);
        var trains = List.of(new Request("K1", true, fast, 1200, stops),
                new Request("K2", true, fast, 1200, stops.reversed()));
        var db = load(data(List.of(new Route("单线", line)), trains, List.of()));
        var plan = db.day(DATE);
        var sites = Set.of(line.stations().getFirst().id(), line.stations().get(1).id());
        var release = db.requestRelease(plan, sites, T, T + DAY_MILLIS, "行调", T);
        assertEquals(0, release.count());
        assertTrue(sites.stream().allMatch(id -> db.station(id).mail.isEmpty()));
        var pending = release.pending();
        assertNotNull(pending);
        assertEquals(1, pending.page().rows().size());
        var warning = pending.page().rows().getFirst();
        assertTrue(warning.contains("区间相向") && warning.contains("K1") && warning.contains("K2")
                && warning.contains("重叠") && !warning.contains("要求"), warning);
        assertEquals(2, db.confirm(pending, pending.id().toString(), "行调", T));
        assertTrue(sites.stream().allMatch(id -> db.station(id).mail.size() == 1));

        var adjusted = copy(plan);
        var second = adjusted.trains.stream().filter(t -> t.number.equals("K2")).findFirst().orElseThrow();
        for (var call : second.calls) call.move(500);
        db.commit(adjusted, plan.revision, "行调", T);
        assertTrue(db.review(adjusted, sites, T, T + DAY_MILLIS, 0).rows().isEmpty());
    }

    @Test
    void reviewRequiresAnotherActionAndBecomesStaleAfterEdit() {
        var db = centre(train("G123", 100, 120, 0, 0, 0), train("G125", 730, 120, 0, 0, 1));
        var plan = copy(db.day(DATE));
        for (var c : plan.trains.getLast().calls) c.move(-10);
        db.commit(plan, 0, "行调", T);
        var site = plan.sites.getFirst().id();
        var selected = Set.of(site);
        var page = db.review(plan, selected, T, T + DAY_MILLIS, 0);
        assertTrue(page.rows().stream().anyMatch(row -> row.contains("出发追踪") && row.contains("30 秒")));
        assertTrue(page.rows().stream().anyMatch(row -> row.contains("到达追踪")));
        assertThrows(IllegalArgumentException.class, () -> db.issue(plan, selected, T, T + DAY_MILLIS, "行调", T));
        var release = db.requestRelease(plan, selected, T, T + DAY_MILLIS, "行调", T);
        assertEquals(0, release.count());
        var pending = release.pending();
        assertNotNull(pending);
        assertThrows(IllegalArgumentException.class, () -> db.confirm(pending, "旧确认", "行调", T));
        assertTrue(db.station(site).mail.isEmpty());
        assertEquals(1, db.confirm(pending, pending.id().toString(), "行调", T));
        db.commit(copy(plan), plan.revision, "行调", T);
        assertThrows(IllegalArgumentException.class, () -> db.confirm(pending, pending.id().toString(), "行调", T));
    }

    @Test
    void checkWorkWindowBeyondFirstCalendarPage() {
        var work = new WorkWindow(0, 1, WorkWindow.Side.BOTH, 100, new Interval(400), 31, List.of(0), null);
        var db = load(data(List.of(LINE), List.of(train("G123", 120, 120, 0, 1, 0)), List.of(work)));
        var d = db.day(DATE.plusDays(31));
        long start = T + 31 * DAY_MILLIS;
        var page = db.review(d, Set.of(d.sites.getFirst().id()), start, start + DAY_MILLIS, 0);
        assertTrue(page.rows().getFirst().contains("施工天窗"));
    }

    @Test
    void rejectsCrossingDisconnectedLinesAndAmbiguousStockAtImport() {
        var req = train("G123", 100, 120, 0, 0, 0);
        var db = load(data(List.of(LINE, route(new UUID(5, 0), 5)), List.of(req), List.of()));
        var d = copy(db.day(DATE));
        assertEquals(3, d.generate("K11", 0, 20, false, true, true).calls.size());
        assertEquals(Set.of(d.sites.get(1).id()),
                new HashSet<>(d.network.neighbours(d, d.sites.get(2).id()).values()));
        var t = d.trains.getFirst();
        t.calls.removeLast();
        t.add(3, 12, true);
        assertThrows(IllegalArgumentException.class, () -> db.commit(d, 0, "甲", T));
        assertEquals(0, db.day(DATE).revision);
        assertThrows(IllegalArgumentException.class,
                () -> load(data(List.of(LINE, route(new UUID(0, 0), 5)), List.of(req), List.of())));
    }

    @Test
    void rejectsFutureDuplicateAndInvalidPublicationWhileAllowingCorrection() {
        var duplicate = data(List.of(LINE),
                List.of(train("G123", 120, 120, 0, 7, 0), train("G123", 3800, 120, 1, 8, 0)), List.of());
        assertThrows(IllegalArgumentException.class, () -> load(duplicate));
        var invalidSpeed = data(List.of(LINE), List.of(train("G123", 100, 1, 0, 0, 0)), List.of());
        assertNotNull(DiagramFile.readSaved(invalidSpeed));
        assertThrows(IllegalArgumentException.class, () -> load(invalidSpeed));
        var unknown = RailwayNbt.read(invalidSpeed);
        unknown.putInt("SchemaVersion",999);
        assertThrows(IllegalArgumentException.class, () -> DiagramFile.readSaved(RailwayNbt.write(unknown)));
    }

    @Test
    void incompleteOrOversizedTransferCannotReplaceTheVisiblePage() {
        var input = new DmisMenu.Incoming(5);
        assertNull(input.accept(0, false, new byte[]{1, 2}));
        assertThrows(IllegalArgumentException.class, () -> input.accept(3, true, new byte[]{4}));
        assertThrows(IllegalArgumentException.class, () -> input.accept(2, true, new byte[]{3}));
        assertThrows(IllegalArgumentException.class, () -> input.accept(0, true, new byte[6]));
        assertNull(input.accept(0, false, new byte[]{1, 2}));
        assertArrayEquals(new byte[]{1, 2, 3}, input.accept(2, true, new byte[]{3}));
    }

    @Test
    void rejectionOfExpandedPageDoesNotMutateCentreOrIssuedMail() {
        var db = load(file(60, 0));
        var day = db.day(DATE);
        var site = day.sites.getFirst().id();
        db.issue(day, Set.of(site), T, T + DAY_MILLIS, "甲", T);
        var batch = db.station(site).lastPlan();
        var edit = copy(day);
        edit.notes.put("超限", "x".repeat(PlanFile.MAX));
        long before = db.version();
        assertThrows(IllegalArgumentException.class, () -> db.commit(edit, day.revision, "甲", T));
        assertEquals(before, db.version());
        assertSame(day, db.day(DATE));
        assertSame(batch, db.station(site).lastPlan());
        assertEquals(1, read(db.snapshot()).day(DATE).trains.size());
    }

    @Test
    void undoOneDeletionRestoresIdentityButBulkDeletionHasNoUndo() {
        var db = load(file(60, 0));
        var before = db.day(DATE);
        var first = before.trains.getFirst().start().key;
        var desk = UUID.randomUUID();
        var deleted = copy(before);
        deleted.trains.clear();
        db.adjust(desk, deleted, before.revision, "甲", T, true);
        db.undoDeletion(desk, deleted, "甲", T);
        var restored = db.day(DATE);
        assertEquals(first, restored.trains.getFirst().start().key);
        var bulk = copy(restored);
        bulk.trains.clear();
        db.adjust(desk, bulk, restored.revision, "甲", T, false);
        assertThrows(IllegalArgumentException.class, () -> db.undoDeletion(desk, bulk, "甲", T));
    }

    @Test
    void switchedEditionRetainsInTransitServiceWhenFirstDayWasNeverOpened() {
        var db = centre(train("G123", 86340, 120, 0, 1, 0));
        var next = data(List.of(LINE), List.of(train("G777", 1200, 120, 0, 1, 0)), List.of());
        db.enable(db.publish(next, "编图", T), DATE.plusDays(1), "甲", T);
        var page = db.day(DATE.plusDays(1));
        var dates = new HashMap<String, String>();
        for (var train : page.trains) dates.put(train.number, train.serviceDate);
        assertEquals(Map.of("G123", DATE.toString(), "G777", DATE.plusDays(1).toString()), dates);
    }

    @Test
    void pagedConflictsKeepAllPairsAndFirstOccurrence() {
        var requests = new ArrayList<Request>();
        for (int i = 1; i <= 20; i++) requests.add(train("G" + i, 100, 120, 0, 0, 0));
        var result = DiagramFile.readSaved(data(List.of(LINE), requests, List.of()));
        var index = new cn.kycraft.kuayue.content.scheduling.diagram.Conflict.Index(result);
        var all = result.conflicts();
        assertTrue(all.size() > 64);
        assertEquals(all.size(), index.all().size());
        assertEquals(new HashSet<>(all), new HashSet<>(index.all()));
        var first = index.all().getFirst().first();
        assertEquals(all.stream().filter(c -> first.equals(c.first()) || first.equals(c.second())).count(),
                index.at(first).size());
    }

    @Test
    void replacingAStopWithdrawsItsFormerVisitAndNeverReportsSkippedStationAsNeighbour() {
        var db = load(file(60, 0));
        var old = db.day(DATE);
        var site = old.sites.get(1).id();
        var end = old.sites.getLast().id();
        long until = T + DAY_MILLIS;
        db.issue(old, Set.of(site, end), T, until, "行调", T);
        db.receive(end, T + 1);
        db.sign(end, db.station(end).lastPlan().id, "值班员", T + 2);
        var next = copy(old);
        next.trains.getFirst().calls.remove(1);
        db.commit(next, old.revision, "行调", T + 3);
        var t = next.trains.getFirst();
        assertNull(t.start().outgoing);
        var e = new DispatchCentre.Event();
        e.key = t.start().key;
        e.departed = T + 60000;
        db.report(next.sites.getFirst().id(), e);
        assertFalse(db.adjacent(end).containsKey(t.end().key));
        assertEquals(1, db.issue(next, Set.of(site), T, until, "行调", T + 4));
        assertTrue(db.station(site).lastPlan().removed.contains(old.trains.getFirst().calls.get(1).key));
    }
}
