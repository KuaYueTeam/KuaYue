package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

class DispatchCentreTest {
    static final LocalDate DATE = LocalDate.of(2026, 12, 24);
    static final long T = midnight(DATE.toString());

    static byte[] file(int time, int dwell) {
        var stations =
                List.of("甲", "乙", "甲").stream()
                        .map(
                                name ->
                                        new Station(
                                                UUID.randomUUID(),
                                                name,
                                                List.of(
                                                        new Track(UUID.randomUUID(), "Ⅰ"),
                                                        new Track(UUID.randomUUID(), "Ⅱ")),
                                                0,
                                                1))
                        .toList();
        var line =
                new Line(
                        UUID.randomUUID(),
                        "本线",
                        stations,
                        Collections.nCopies(2, new Section(2000, 2000)));
        var req =
                new Request(
                        "G123",
                        true,
                        new Stock("客", 72, 1, 1),
                        time,
                        List.of(new Stop(0, 0, 0), new Stop(1, 0, dwell), new Stop(2, 0, 0)));
        var job = new Job(DATE.toString(), new Rules(120, 60, 90, 15), List.of(req));
        return cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile.drawing(List.of(new Route("本线", line)), job);
    }

    private static DispatchCentre setup(int time, int dwell) {
        var db = new DispatchCentre();
        byte[] file = file(time, dwell);
        var id = db.publish(file, "编图", T);
        assertEquals(id, db.publish(file, "编图", T));
        assertThrows(IllegalArgumentException.class, () -> db.day(DATE));
        db.enable(id, DATE, "维护", T);
        return db;
    }

    @Test
    void signedPlanAndReportsSurviveRestart() {
        var db = setup(31, 30);
        var day = db.day(DATE);
        assertEquals(3, day.sites.size());
        assertEquals(3, new HashSet<>(day.names()).size());
        var site = day.sites.get(1).id();
        var first = day.sites.getFirst().id();
        var call = day.trains.getFirst().calls.get(1);
        assertEquals(31, call.arrSecond);
        assertEquals(2, db.issue(day, Set.of(first, site), T, T + DispatchCentre.DAY_MILLIS, "调度", T));
        assertEquals(0, db.issue(day, Set.of(first, site), T, T + DispatchCentre.DAY_MILLIS, "调度", T));
        var office = db.station(site);
        var batch = office.lastPlan();
        assertEquals(0, batch.received);
        assertThrows(IllegalArgumentException.class, () -> db.sign(site, batch.id, "值班员", T));
        assertTrue(db.receive(site, T));
        assertFalse(db.receive(site, T + 1));
        assertTrue(office.signed.isEmpty());
        db.sign(site, batch.id, "值班员", T + 2);
        db.sign(site, batch.id, "其他", T + 3);
        assertEquals("值班员", batch.signer);
        var visit = office.signed.get(call.key);
        assertEquals(Kind.STOP, visit.kind());
        assertEquals(visit, office.effective("G123", visit.arr()));
        assertTrue(WiredStations.advice(visit, "乙", "G123", "Ⅰ", true, true, "").contains("停车"));
        assertTrue(WiredStations.advice(visit, "乙", "G123", "Ⅱ", true, true, "").isEmpty());
        assertEquals(0, call.actualArrived);
        var e = new Event();
        e.key = call.key;
        e.arrived = e.changed = visit.arr() + 3000;
        db.report(site, e);
        db.report(site, e);
        assertEquals(1, day.revision);
        assertEquals(0, call.actualDeparted);
        assertEquals(0, db.original(day.date).trains.getFirst().calls.get(1).actualArrived);
        assertTrue(db.adjacent(first).isEmpty());
        db.receive(first, T);
        db.sign(first, db.station(first).lastPlan().id, "甲", T + 3);
        var next = read(db.snapshot());
        assertEquals(e.arrived, next.day(DATE).trains.getFirst().calls.get(1).actualArrived);
        assertEquals(visit, next.station(site).effective("G123", visit.arr()));
        assertEquals(
                e.arrived, next.adjacent(first).get(day.trains.getFirst().start().key).arrival());
    }

    @Test
    void changedPlanBlocksOnlyAffectedAdviceAndRejectsStaleRevision() {
        var db = setup(10, 0);
        var day = db.day(DATE);
        var site = day.sites.get(1).id();
        db.issue(day, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T);
        db.receive(site, T);
        var office = db.station(site);
        var old = office.lastPlan();
        db.sign(site, old.id, "乙", T);
        var visit = office.signed.values().iterator().next();
        assertTrue(WiredStations.advice(visit, "乙", "G123", "Ⅰ", true, false, "").contains("注意出站"));
        assertTrue(WiredStations.advice(visit, "乙", "G123", "Ⅰ", true, true, "").contains("通过"));
        var copy = PlanFile.decode(PlanFile.encode(day));
        copy.trains.getFirst().calls.get(1).track = "Ⅱ";
        db.commit(copy, 0, "调度", T + 10);
        assertThrows(IllegalArgumentException.class, () -> db.commit(day, 0, "另一席", T + 20));
        assertEquals(1, db.issue(copy, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T + 30));
        assertNull(office.effective("G123", visit.arr()));
        assertTrue(old.obsolete());
        assertEquals("Ⅰ", office.lastPlan().replaced.get(visit.key()).track());
        assertEquals("Ⅱ", office.lastPlan().entries.get(visit.key()).track());
        db.receive(site, T + 40);
        db.sign(site, office.lastPlan().id, "乙", T + 50);
        assertEquals("Ⅱ", office.effective("G123", visit.arr()).track());
        db.message(site, "调度命令", "本线", "调度", "正文", T + 60);
        assertTrue(db.receive(site, T + 61));
        assertEquals(1, office.signed.size());
    }

    @Test
    void offlineTerminalMatchesOnlyItsLastReceivedAndSignedVisit() {
        var db = setup(10, 0);
        var day = db.day(DATE);
        var site = day.sites.get(1).id();
        db.issue(day, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T);
        var office = db.station(site);
        assertTrue(office.receivedCopy().mail.isEmpty());
        db.receive(site, T + 1);
        var previous = office.receivedCopy();
        db.sign(site, office.lastPlan().id, "乙", T + 2);
        var initial = office.signed.values().iterator().next();
        assertNull(previous.effective("G123", initial.arr()));
        var offline = office.receivedCopy();
        var edited = PlanFile.decode(PlanFile.encode(day));
        edited.trains.getFirst().calls.get(1).track = "Ⅱ";
        db.commit(edited, 0, "调度", T + 3);
        db.issue(edited, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T + 4);
        assertEquals(initial, offline.effective("G123", initial.arr()));
        assertNull(office.effective("G123", initial.arr()));
        assertEquals(1, office.receivedCopy().mail.size());
        db.receive(site, T + 5);
        assertNull(office.receivedCopy().effective("G123", initial.arr()));
    }

    @Test
    void revertingAnUnsignedAdjustmentStillNeedsANewSignature() {
        var db = setup(10, 0);
        var day = db.day(DATE);
        var site = day.sites.get(1).id();
        var office = db.station(site);
        db.issue(day, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T);
        db.receive(site, T + 1);
        db.sign(site, office.lastPlan().id, "乙", T + 2);
        var initial = office.signed.values().iterator().next();
        for (String track : List.of("Ⅱ", initial.track())) {
            var edited = PlanFile.decode(PlanFile.encode(db.day(DATE)));
            edited.trains.getFirst().calls.get(1).track = track;
            db.commit(edited, edited.revision, "调度", T + 3);
            db.issue(edited, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T + 4);
            db.receive(site, T + 5);
            assertNull(office.effective("G123", initial.arr()));
        }
        db.sign(site, office.lastPlan().id, "乙", T + 6);
        assertEquals(initial, office.effective("G123", initial.arr()));
    }

    @Test
    void exclusionFromAdjustmentIsNotACancellation() {
        var db = setup(60, 0);
        var day = db.day(DATE);
        var site = day.sites.get(1).id();
        var train = day.trains.getFirst();
        train.exclude = true;
        day.suspended.put(train.number, new DispatchPlan.Period("12/25/2026", "12/26/2026"));
        assertEquals(1, db.issue(day, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T));
        day.suspended.put(train.number, new DispatchPlan.Period("12/24/2026", "12/25/2026"));
        assertEquals(1, db.issue(day, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T + 1));
        assertTrue(db.station(site).lastPlan().removed.contains(train.calls.get(1).key));
    }

    @Test
    void platformIntervalKeepsSecondsFromThePublishedFile() {
        var day = setup(60, 0).day(DATE);
        var train = day.trains.getFirst();
        var call = train.calls.get(1);
        var other = PlanFile.copy(train);
        other.number = "G125";
        day.trains.add(other);
        var next = other.calls.get(1);
        assertTrue(day.conflict(train, call));
        int start = call.dep * 60 + call.depSecond + day.platformSeconds;
        next.arr = next.dep = start / 60;
        next.arrSecond = next.depSecond = start % 60;
        assertFalse(day.conflict(train, call));
        next.arr = (start - 1) / 60;
        next.arrSecond = (start - 1) % 60;
        assertTrue(day.conflict(train, call));
    }

    @Test
    void midnightKeepsRunIdentity() {
        var db = setup(86341, 0);
        var today = db.day(DATE).trains.getFirst();
        var tomorrow =
                db.day(DATE.plusDays(1)).trains.stream()
                        .filter(t -> t.runKey.equals(today.runKey))
                        .toList();
        assertEquals(1, tomorrow.size());
        assertEquals(today.end().key, tomorrow.getFirst().end().key);
        assertEquals(today.end().arr - 1440, tomorrow.getFirst().end().arr);
        read(db.snapshot());
    }

    @Test
    void sameNumberAndReplacementAreDifferentFromAReplay() {
        var db = setup(60, 0);
        var day = db.day(DATE);
        var site = day.sites.get(1).id();
        db.issue(day, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "行调", T);
        var first = db.station(site).lastPlan();
        var v = first.entries.values().iterator().next();
        assertEquals(day.sites.get(1).trackIds().getFirst(), v.stock());
        var drop = PlanFile.decode(PlanFile.encode(day));
        drop.trains.clear();
        db.commit(drop, 0, "调度", T + 1);
        assertEquals(
                0, db.issue(drop, Set.of(day.sites.getFirst().id()), T, T + 10000, "调度", T + 2));
        assertSame(first, db.station(site).lastPlan());
        assertEquals(0, db.issue(drop, Set.of(site), T, T + 10000, "调度", T + 2));
        assertEquals(1, db.issue(drop, Set.of(site), T, T + DAY_MILLIS, "调度", T + 2));
        assertTrue(db.station(site).lastPlan().removed.contains(v.key()));
        assertEquals(v, db.station(site).lastPlan().withdrawn.get(v.key()));
        db.receive(site, T + 3);
        assertThrows(IllegalArgumentException.class, () -> db.sign(site, first.id, "甲", T + 4));
        var id = UUID.randomUUID();
        for (int n = 0; n < 2; n++) db.message(site, "调度命令", "本线", "甲", "命令", T + 5, id);
        db.message(site, "阶段记事", "本线", "甲", "注意", T + 5);
        db.receive(site, T + 6);
        var items = db.station(site).mail;
        assertEquals(4, items.size());
        db.sign(site, items.getLast().id, "乙", T + 7);
        assertEquals(0, items.get(2).signed);
    }

    @Test
    void stockCodeIsOnlyStrippedFromRadioWording() {
        var v =
                new Visit(
                        "1",
                        "K101",
                        "K102",
                        "3G",
                        T,
                        T + 1000,
                        Kind.STOP,
                        UUID.randomUUID(),
                        false,
                        true,
                        "本线");
        assertEquals(
                "K101次，柳庄站3道停车，进站信号已开放。",
                WiredStations.advice(v, "柳庄", "K101", "3G", true, true, ""));
        assertEquals(
                "K102次，柳庄站3道，往东平方向，出站信号已开放。",
                WiredStations.advice(v, "柳庄站", "K102", "3G", false, false, "东平"));
        assertTrue(WiredStations.advice(v, "柳庄", "K101", "3G", false, false, "东平").isEmpty());
    }

    @Test
    void auditAndOfficeMessagesAreBoundedRingBuffers() {
        var db = new DispatchCentre();
        for (int i = 0; i < MAX_AUDIT + 120; i++) db.log(T + i, "op-" + i);
        assertEquals(MAX_AUDIT, db.auditCount());
        assertEquals(50, db.audit().size());
        assertTrue(db.audit().getLast().endsWith("op-" + (MAX_AUDIT + 119)));

        var site = UUID.randomUUID();
        var office = db.station(site);
        for (int i = 0; i < MAX_MESSAGES + 50; i++) office.addMessage("msg-" + i);
        assertEquals(MAX_MESSAGES, office.messages.size());
        assertEquals("msg-50", office.messages.getFirst());
        assertEquals("msg-" + (MAX_MESSAGES + 49), office.messages.getLast());
        assertEquals(MAX_MESSAGES, office.receivedCopy().messages.size());

        var restored = read(db.snapshot());
        assertEquals(MAX_AUDIT, restored.auditCount());
        assertEquals(MAX_MESSAGES, restored.station(site).messages.size());
    }

    @Test
    void projectHandlesFarFutureDateWithoutIntOverflow() {
        var data = cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile.readSaved(file(60, 0));
        var far = LocalDate.of(2100, 1, 1);
        // 2100-01-01 is >24855 days after 2026-06-01, which previously overflowed int (days * 86400).
        var projected = project(data, far);
        assertEquals("2100-01-01", projected.date);
        assertEquals(0, projected.trains.size());
        PlanFile.decode(PlanFile.encode(projected));
    }

    @Test
    void carryKeepsEveryServiceBeyondFiveHundred() {
        var db = setup(86341, 0);
        var day1 = PlanFile.decode(PlanFile.encode(db.day(DATE)));
        var template = day1.trains.getFirst();
        for (int i = 1; i < 501; i++) {
            var extra = PlanFile.copy(template);
            extra.number = "G" + (1000 + i);
            extra.initialNumber = extra.number;
            extra.runKey = "carry-" + i;
            for (int k = 0; k < extra.calls.size(); k++)
                extra.calls.get(k).key = extra.runKey + "/" + k;
            day1.trains.add(extra);
        }
        db.commit(day1, 0, "行调", T);
        assertEquals(501, day1.trains.size());
        var day2 = db.day(DATE.plusDays(1));
        var want = day1.trains.stream().map(t -> t.runKey).collect(java.util.stream.Collectors.toSet());
        var reread = read(db.snapshot()).day(DATE.plusDays(1));
        for (var page : List.of(PlanFile.decode(PlanFile.encode(day2)), reread)) {
            assertEquals(501,page.trains.size());
            assertEquals(want,page.trains.stream().map(t -> t.runKey).collect(java.util.stream.Collectors.toSet()));
            for (var t : page.trains) {
                var from = day1.trains.stream().filter(v -> v.runKey.equals(t.runKey)).findFirst().orElseThrow();
                assertEquals(from.calls.stream().map(c -> c.key).toList(),t.calls.stream().map(c -> c.key).toList());
            }
        }
    }

    @Test
    void renamedTrainMatchesSignedVisitAndWaitingDeduplicates() {
        var db = setup(60, 0);
        var day = db.day(DATE);
        var site = day.sites.get(1).id();
        db.issue(day, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T);
        db.receive(site, T + 1);
        var office = db.station(site);
        db.sign(site, office.lastPlan().id, "乙", T + 2);
        var visit = office.signed.values().iterator().next();

        var terminal = new WiredStations.Terminal();
        terminal.board =
                new cn.kycraft.kuayue.dispatch.StationFeed.Board(
                        site,
                        "乙",
                        UUID.randomUUID(),
                        net.minecraft.core.BlockPos.ZERO,
                        "A",
                        new byte[0]);
        terminal.received = office.receivedCopy();

        var auto = new Event();
        auto.in = "K999";
        auto.out = "G123";
        auto.changed = visit.arr();
        auto.stock = "track-1";
        String matched =
                terminal.match(
                        "ident-1",
                        auto,
                        terminal.received,
                        (area, stock, win) -> stock.equals(visit.stock()) && "track-1".equals(win));
        assertEquals(visit.key(), matched);

        auto.key = matched;
        terminal.queueAuto("ident-1", auto);
        assertEquals(1, terminal.waiting.size());

        var manual = new Event();
        manual.key = visit.key();
        manual.in = "G123";
        manual.out = "G123";
        manual.changed = auto.changed + 1000;
        terminal.queueManual(manual, true);
        assertEquals(1, terminal.waiting.size());
        assertSame(manual, terminal.waiting.get(visit.key()));

        // A stale automatic snapshot must not overwrite or duplicate a newer manual edit.
        terminal.queueAuto("ident-1", auto);
        assertEquals(1, terminal.waiting.size());
        assertSame(manual, terminal.waiting.get(visit.key()));
    }

    @Test
    void reverseIsPerPhysicalIntervalAndSurvivesPublishAdjustmentAndReload() throws Exception {
        var lines = cn.kycraft.kuayue.content.scheduling.diagram.SurveyLines.read(
                cn.kycraft.kuayue.interlocking.survey.DiagramAtlas.scan());
        var routes = lines.stream().map(l -> new Route("清平线", l)).toList();
        var legs = List.of(new Leg(0, 0, 1, "K701"), new Leg(1, 1, 2, "K701"), new Leg(0, 2, 3, "K701"));
        var stops = List.of(new Stop(0, 0, 0), new Stop(1, 0, 0), new Stop(2, 1, 0), new Stop(3, 0, 0));
        var train = new Request("K701", true, new Stock("客", 144, 1, 1), 0, stops,
                true, true, List.of(0), null, 0, legs);
        var job = new Job(DATE.toString(), new Rules(160, 60, 90, 15), List.of(train));
        var bytes = cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile.drawing(routes, job);
        var db = new DispatchCentre();
        db.enable(db.publish(bytes, "编图", T), DATE, "维护", T);
        var plan = db.day(DATE);
        var t = plan.trains.getFirst();
        assertFalse(plan.reverseRunning(t, 0));
        assertTrue(plan.reverseRunning(t, 1));
        assertFalse(plan.reverseRunning(t, 2));
        assertFalse(plan.reverseRunning(t, 3));
        assertFalse(plan.sidingThrough(t, 1));
        assertFalse(plan.sidingThrough(t, 2));
        assertEquals(lines.getLast().path().id(), t.calls.get(1).outgoing.id());
        assertFalse(t.calls.get(1).up);
        var site = plan.sites.get(t.calls.get(1).row).id();
        assertEquals(1, db.issue(plan, Set.of(site), T, T + DispatchCentre.DAY_MILLIS, "调度", T));
        db.receive(site, T);
        var office = db.station(site);
        db.sign(site, office.lastPlan().id, "值班员", T);
        var visit = office.signed.get(t.calls.get(1).key);
        assertFalse(visit.up());
        assertEquals(lines.getLast().pathName(), visit.line());

        var edit = PlanFile.decode(PlanFile.encode(plan));
        var c = edit.trains.getFirst().calls.get(1);
        c.track = "Ⅱ";
        c.outgoing = null;
        edit.trains.getFirst().start().outgoing = new DispatchPlan.IntervalPath(UUID.randomUUID(), c.key, true);
        db.commit(edit, 0, "调度", T + 1);
        var loaded = read(db.snapshot()).day(DATE);
        assertFalse(loaded.reverseRunning(loaded.trains.getFirst(), 0));
        assertTrue(loaded.reverseRunning(loaded.trains.getFirst(), 1));

        var shortened = PlanFile.decode(PlanFile.encode(edit));
        shortened.trains.getFirst().calls.remove(2);
        // Both parallel lines are now possible. The dispatcher must choose the path.
        assertThrows(IllegalArgumentException.class, () -> db.commit(shortened, 1, "调度", T + 2));
        assertSame(edit, db.day(DATE));
    }

    @Test
    void aMainDirectionChangeFlipsOnlyTheMatchingPathAndBothIsNormal() throws Exception {
        var line = cn.kycraft.kuayue.content.scheduling.diagram.SurveyLines.read(
                cn.kycraft.kuayue.interlocking.survey.DiagramAtlas.scan()).getFirst();
        for (boolean up : List.of(true, false)) {
            var stops = List.of(new Stop(0, 0, 0), new Stop(1, 0, 0));
            var train = new Request("K71", true, new Stock("客", 72, 1, 1), 0, up ? stops.reversed() : stops);
            var job = new Job(DATE.toString(), new Rules(120, 60, 90, 15), List.of(train));
            for (var primary : Primary.values()) {
                var data = cn.kycraft.kuayue.content.scheduling.diagram.TrainPlanner.plan(
                        List.of(new Route("清平线", line, primary)), job);
                var plan = DispatchCentre.project(data, DATE);
                assertEquals(up ? primary == Primary.INCREASING : primary == Primary.DECREASING,
                        plan.reverseRunning(plan.trains.getFirst(), 0));
                assertEquals(up, plan.trains.getFirst().start().up);
            }
        }
    }

    @Test
    void throughMarkFollowsSurveyedStockIdentityAndActualDwellSeconds() {
        var a = new Track(UUID.randomUUID(), "3道");
        var b = new Track(UUID.randomUUID(), "Ⅰ");
        var s = new Station(UUID.randomUUID(), "乙", List.of(a, b), 0, 0);
        var plan = new DispatchPlan();
        plan.sites = List.of(new DispatchPlan.Site(s.id(), s.name(), List.of(a.name(), b.name()), List.of(a.id(), b.id())));
        var train = new DispatchPlan.Train("G123");
        for (int i = 0; i < 3; i++) train.calls.add(new DispatchPlan.Call(0, 60 + i));
        var c = train.calls.get(1);
        c.mainTracks = DispatchCentre.mainTracks(s, false, s, true);
        c.track = "3道";
        assertFalse(plan.sidingThrough(train, 1));
        c.track = "Ⅰ";
        assertTrue(plan.sidingThrough(train, 1));
        c.depSecond = 5;
        assertFalse(plan.sidingThrough(train, 1));
        c.depSecond = 0;
        c.mainTracks = Set.of();
        assertFalse(plan.sidingThrough(train, 1));
    }

    private static byte[] changingNumber(String initial, String next, int day) {
        var example = cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile.readSaved(file(100, 30));
        var original = example.job().trains().getFirst();
        var request = new Request(initial, true, original.stock(), day * 86400 + 100,
                original.stops(), true, true, List.of(day), null, 0,
                List.of(new Leg(0, 0, 1, initial), new Leg(0, 1, 2, next)));
        var job = new Job(DATE.toString(), new Rules(120, 60, 90, 15), List.of(request));
        return cn.kycraft.kuayue.content.scheduling.diagram.DiagramFile.drawing(example.routes(), job);
    }

    @Test
    void publicationChecksUnprojectedDatesAndEveryRenumbering() {
        var centre = new DispatchCentre();
        var id = centre.publish(changingNumber(" g001 ", "临1", 0), "编图", T);
        for (int day : List.of(0, 1)) {
            assertThrows(IllegalArgumentException.class,
                    () -> centre.publish(changingNumber("G-12", "G-12", day), "编图", T));
            var failure = assertThrows(IllegalArgumentException.class,
                    () -> centre.publish(changingNumber("G123", "G-12", day), "编图", T));
            assertTrue(failure.getMessage().contains("乙"));
        }
        assertEquals(1, centre.versions().size());
        centre.enable(id, DATE, "台", T);
        var plan = centre.day(DATE);
        assertEquals("G001", plan.trains.getFirst().number);
        var call = plan.trains.getFirst().calls.get(1);
        assertEquals("临1", call.departureNumber);
        call.departureNumber = "K1/2";
        assertDoesNotThrow(() -> PlanFile.decode(PlanFile.encode(plan)));
        call.departureNumber = "G-12";
        assertThrows(IllegalArgumentException.class, () -> PlanFile.decode(PlanFile.encode(plan)));
    }

    @Test
    void reportsUseCentreVersionsPreserveManualFieldsAndRequireAcceptanceOfOutstandingPoints() {
        var db = setup(10, 60);
        var day = db.day(DATE);
        var site = day.sites.get(1).id();
        var call = day.trains.getFirst().calls.get(1);
        var auto = new Event();
        auto.key = call.key;
        auto.source = "registration";
        auto.sequence = 2;
        auto.arrived = auto.changed = T + 30000;
        auto.entered = T + 10000;
        auto.stock = "stock";
        auto.track = "Ⅰ";
        db.acceptance(false, "调度员", T);
        assertEquals(DispatchCentre.Result.APPLIED, db.report(site, auto));
        assertEquals(0, call.actualArrived);
        db.acceptance(true, "调度员", T);
        assertEquals(0, call.actualArrived);
        var before = db.station(site).events.get(call.key);
        var correction = JSON.fromJson(JSON.toJson(before), Event.class);
        correction.source = "";
        correction.note = "更正";
        correction.arrived = T + 29000;
        correction.changed = T - 5000;
        correction.manual(before);
        assertEquals(DispatchCentre.Result.APPLIED, db.report(site, correction));
        assertEquals(DispatchCentre.Result.DUPLICATE, db.report(site, correction));
        assertThrows(IllegalArgumentException.class, () -> db.accept(site, call.key, before.version, "调度", T));
        var stale = new Event();
        stale.key = call.key;
        stale.manual(before);
        assertEquals(DispatchCentre.Result.CONFLICT, db.report(site, stale));
        auto.sequence++;
        auto.left = T + 70000;
        auto.departed = T + 50000;
        assertEquals(DispatchCentre.Result.APPLIED, db.report(site, auto));
        assertEquals(DispatchCentre.Result.DUPLICATE, db.report(site, auto));
        assertEquals(0, call.actualArrived);
        var saved = read(db.snapshot());
        var e = saved.station(site).events.get(call.key);
        assertEquals("更正", e.note);
        assertEquals("stock", e.stock);
        assertEquals(auto.left, e.left);
        saved.accept(site, call.key, e.version, "调度", T);
        var updated = saved.day(DATE).trains.getFirst().calls.get(1);
        assertEquals(correction.arrived, updated.actualArrived);
        assertEquals(auto.departed, updated.actualDeparted);
        var invalid = new Event();
        invalid.arrived = e.departed + 1;
        invalid.departed = e.departed;
        assertThrows(IllegalArgumentException.class, () -> invalid.manual(e));
    }

    @Test
    void staleOrderDraftNeverReplacesAnEditedCommandAndHistoryRetainsIssuedBody() {
        var db = setup(10, 60);
        var plan = db.day(DATE);
        var sites = new ArrayList<DispatchPlan.Site>();
        for (var site : plan.sites) sites.add(new DispatchPlan.Site(site.id(),
                sites.size() == 2 ? "甲 (1)" : "甲", site.tracks(), site.trackIds()));
        plan.sites = sites;
        assertEquals(3, new HashSet<>(plan.names()).size());
        var id = plan.sites.getLast().id();
        var target = plan.stationKey(plan.names().getLast());
        assertEquals(id, plan.siteId(target));
        var book = new DispatchOrders();
        var disk = UUID.randomUUID();
        var radio = new cn.kycraft.kuayue.radio.RadioDispatch();
        var order = new DispatchPlan.Order(23, "调度命令", "甲令", List.of(target), "甲", "G123", "", false);
        var edit = new DispatchOrders.Edit(null, order, "", true, Map.of());
        edit.apply(plan);
        db.message(id, "调度命令", "站", "甲", order.text(), T, order.revision());
        book.issued(disk, plan, order, false, true, null, "甲", T);
        db.receive(id, T + 1);
        assertEquals(1, book.page(disk, plan, db, radio, 1, 0, "", "", "").rows().size());
        assertTrue(book.page(disk, plan, db, radio, 2, 0, "", "", "").rows().isEmpty());
        db.sign(id, db.station(id).mail.getFirst().id, "乙", T + 2);
        var next = new DispatchPlan.Order(23, "调度命令", "乙令", List.of(target), "甲", "G123", "", false, order.id());
        var update = new DispatchOrders.Edit(order.revision(), next, "", false, Map.of());
        plan.trains.getFirst().number = "K13";
        update.apply(plan);
        assertEquals("K13", plan.trains.getFirst().number);
        assertThrows(IllegalArgumentException.class, () -> update.apply(plan));
        assertThrows(IllegalArgumentException.class, () -> edit.apply(plan));
        var loaded = DispatchOrders.load(book.save(new net.minecraft.nbt.CompoundTag(), null), null);
        var history = loaded.page(disk, plan, db, radio, 3, 0, "", "", "");
        assertTrue(history.changed().contains(order.id()));
        assertTrue(history.rows().getFirst().complete());
        assertEquals("甲令", history.rows().getFirst().order().text());
        assertEquals("乙令", plan.orders.getFirst().text());
        assertTrue(db.station(plan.sites.getFirst().id()).mail.isEmpty());
        assertEquals("乙", history.rows().getFirst().sites().get(target).signer());
        loaded.issued(disk, plan, order, true, false, null, "调度员", T + 3);
        assertTrue(loaded.page(disk, plan, db, radio, 2, 0, "", "", "").rows().isEmpty());
    }

    @Test
    void handoverInvalidatesOnlyDepartingTourAndDoesNotReviveAfterSwitchingBack() {
        var db = new DispatchCentre();
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        db.join(a, DATE, 0, "甲");
        db.join(b, DATE, 0, "乙");
        assertEquals("甲", db.duty(a, DATE));
        db.join(b, DATE, 1, "乙");
        assertEquals("", db.duty(a, DATE));
        db.join(b, DATE, 0, "丙");
        assertEquals("", db.duty(a, DATE));
        assertEquals("丙", db.duty(b, DATE));
        db.leave(b);
        assertTrue(db.duty(b, DATE).isEmpty());
    }

    @Test
    void queryFiltersAndPagesIssuedCopiesEvenWithNoRemainingDrafts() {
        var db = setup(10, 60);
        var plan = db.day(DATE);
        var id = plan.sites.getLast().id();
        var disk = UUID.randomUUID();
        var book = new DispatchOrders();
        var radio = new cn.kycraft.kuayue.radio.RadioDispatch();
        for (int n = 1; n <= 26; n++) {
            var order = new DispatchPlan.Order(n, "命令", "正文 " + n, List.of(id.toString()), "甲", "G123", "", false);
            db.message(id, "调度命令", "本线", "甲", order.text(), T + n, order.revision());
            book.issued(disk, plan, order, false, false, null, "甲", T + n);
        }
        var loaded = DispatchOrders.load(book.save(new net.minecraft.nbt.CompoundTag(), null), null);
        var page = loaded.page(disk, plan, db, radio, 1, 2, "", "", "");
        assertEquals(3, page.pages());
        assertEquals(2, page.rows().size());
        assertEquals("正文 1", page.rows().getLast().order().text());
        var search = loaded.page(disk, plan, db, radio, 1, 0, "正文 19", "", "");
        assertEquals(1, search.rows().size());
        assertEquals(19, search.rows().getFirst().order().number());
        assertTrue(loaded.page(UUID.randomUUID(), plan, db, radio, 1, 0, "", "", "").rows().isEmpty());
    }

    @Test
    void newRunAndVisitsReceiveServerIdentities() {
        var db = setup(10, 60);
        var day = db.day(DATE);
        var t = day.trains.getFirst();
        var key = t.calls.get(1).key;
        var incoming = PlanFile.decode(PlanFile.encode(day));
        var extra = PlanFile.copy(t);
        extra.number = "K321";
        extra.runKey = UUID.randomUUID().toString();
        extra.calls.forEach(c -> c.key = "other/" + c.key);
        incoming.trains.add(extra);
        var copied = extra.calls.get(1).key;
        db.commit(incoming, day.revision, "甲", T);
        assertNotEquals(copied, extra.calls.get(1).key);
        assertNotEquals(key, extra.calls.get(1).key);
    }
}
