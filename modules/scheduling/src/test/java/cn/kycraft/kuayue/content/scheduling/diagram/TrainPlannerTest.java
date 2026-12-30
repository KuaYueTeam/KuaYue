package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.DiagramAtlas;

import org.junit.jupiter.api.Test;

import java.util.*;

class TrainPlannerTest {
    static final Stock FAST = new Stock("客", 72, 1, 1);
    static final Rules RULES = new Rules(120, 60, 90, 15);
    static final List<Stop> THROUGH =
            List.of(new Stop(0, 0, 0), new Stop(1, 0, 0), new Stop(2, 0, 0));

    static Line line() {
        var stations =
                List.of("甲", "乙", "丙").stream()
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
        return new Line(
                UUID.randomUUID(), "测试", stations, Collections.nCopies(2, new Section(2000, 2000)));
    }

    static Request train(String number, int start, List<Stop> stops) {
        return new Request(number, true, FAST, start, stops);
    }

    static List<Run> run(Request... trains) {
        return TrainPlanner.plan("test", line(), new Job("2026-12-31", RULES, List.of(trains)))
                .runs();
    }

    @Test
    void atlas() throws Exception {
        var lines = SurveyLines.read(DiagramAtlas.scan());
        assertEquals(2, lines.size());
        var down = lines.getFirst();
        var up = lines.getLast();
        assertEquals(down.id(), up.id());
        assertNotEquals(down.path().id(), up.path().id());
        assertEquals(Primary.INCREASING, down.path().surveyed());
        assertEquals(Primary.DECREASING, up.path().surveyed());
        assertEquals(5, down.stations().size());
        assertEquals(new Section(7000, 7000), down.sections().getFirst());
        assertEquals(new Section(7350, 7350), up.sections().getFirst());
        assertEquals(0, down.stations().getLast().main(true));
        assertEquals(1, up.stations().getLast().main(false));
        assertEquals(down.stations().getFirst().mainTracks(), up.stations().getFirst().mainTracks());
        assertEquals(2, down.stations().getFirst().mainTracks().size());
    }

    @Test
    void aCentreShiftOrOmissionAffectsOnlyTheRailUsedByThatDirection() throws Exception {
        var shifted = SurveyLines.read(DiagramAtlas.upCentre(25d));
        assertEquals(2, shifted.size());
        assertEquals(new Section(7000, 7000), shifted.getFirst().sections().getFirst());
        assertEquals(new Section(7375, 7375), shifted.getLast().sections().getFirst());
        var unmarked = SurveyLines.read(DiagramAtlas.upCentre(null));
        assertEquals(1, unmarked.size());
        assertEquals(Primary.INCREASING, unmarked.getFirst().path().surveyed());
        assertEquals(new Section(7000, 7000), unmarked.getFirst().sections().getFirst());
    }

    @Test
    void bothDirectionsOfOnePhysicalLineDefaultToNormal() throws Exception {
        var lines = SurveyLines.read(DiagramAtlas.singleTrack());
        assertEquals(1, lines.size());
        var r = new Route("单线", lines.getFirst());
        assertEquals(Primary.BOTH, r.primary());
        assertFalse(r.reverse(false));
        assertFalse(r.reverse(true));
        var changed = new Route("单线", r.line(), Primary.DECREASING);
        assertTrue(changed.reverse(false));
        assertFalse(changed.reverse(true));
    }

    @Test
    void singleBidirectionalSurveyOffersOneChoiceForBothDirections() throws Exception {
        var lines = SurveyLines.read(DiagramAtlas.bidirectionalSurvey());
        assertEquals(1, lines.size());
        var route = new Route("单线", lines.getFirst());
        assertEquals(Primary.BOTH, route.primary());
        assertFalse(route.reverse(true));
        assertFalse(route.reverse(false));
        assertEquals(new Section(7000, 7000), route.line().sections().getFirst());
    }

    @Test
    void twoCardsForTheSameStationsAndDirectionRemainIndependent() throws Exception {
        var lines = SurveyLines.read(DiagramAtlas.twoLineCards());
        assertEquals(2, lines.size());
        var first = lines.stream().filter(l -> l.name().equals("清平线")).findFirst().orElseThrow();
        var second = lines.stream().filter(l -> l.name().equals("清平货线")).findFirst().orElseThrow();
        assertNotEquals(first.id(), second.id());
        assertEquals(
                first.stations().stream().map(Station::id).toList(),
                second.stations().stream().map(Station::id).toList());
        assertEquals(new Section(7000, 7000), first.sections().getFirst());
        assertEquals(new Section(7350, 7350), second.sections().getFirst());
        assertEquals(0, first.stations().getFirst().downTrack());
        assertEquals(1, second.stations().getFirst().downTrack());
    }

    @Test
    void midnightAndStopAllowances() {
        var nonStop = run(train("K1", 86340, THROUGH)).getFirst().calls();
        assertEquals(86340 + 110 * 72, nonStop.get(1).arrival());
        assertEquals(86340 + 220 * 72, nonStop.getLast().arrival());
        var stop =
                run(train(
                                "K1",
                                0,
                                List.of(THROUGH.getFirst(), new Stop(1, 0, 30), THROUGH.getLast())))
                        .getFirst();
        assertEquals(270 * 72, stop.calls().getLast().arrival());
    }

    @Test
    void oneMinuteOfTravelAdvancesTheClockByOneHourAndTwelveMinutes() {
        var train =
                new Request(
                        "K1",
                        true,
                        new Stock("客", 120, 1, 1),
                        23 * 3600,
                        List.of(THROUGH.getFirst(), THROUGH.get(1)),
                        false,
                        false);
        var call = run(train).getFirst().calls().getLast();
        assertEquals(4320, call.running());
        assertEquals("+1日 00:12:00", TrainDiagram.clock(call.arrival(), true));
    }

    @Test
    void roundAfterConvertingToDiagramTime() {
        var train = new Request("K1", true, new Stock("客", 90, 1, 1), 0, THROUGH, false, false);
        var path =
                new Line(
                        UUID.randomUUID(),
                        "短区间",
                        line().stations(),
                        Collections.nCopies(2, new Section(6.25, 6.25)));
        assertArrayEquals(new int[] {0, 18, 18}, TrainPlanner.runningSeconds(path, train, 120));
    }

    @Test
    void catchUpAtFarEndIsReportedWithoutMovingEitherTrain() {
        var slower = new Request("1001", false, new Stock("货", 36, 1, 1), 0, THROUGH);
        var fast = train("K1", 60 * 72, THROUGH);
        var r =
                TrainPlanner.plan(
                        "test", line(), new Job("2026-12-31", RULES, List.of(fast, slower)));
        assertEquals(280 * 72, r.runs().getFirst().calls().getLast().arrival());
        assertEquals(410 * 72, r.runs().getLast().calls().getLast().arrival());
        var passage =
                r.conflicts().stream()
                        .filter(c -> c.kind() == Conflict.Kind.PASS)
                        .findFirst()
                        .orElseThrow();
        assertEquals(1, passage.first().entry().requestIndex());
        assertEquals(0, passage.second().entry().requestIndex());
        assertEquals(-35 * 72, passage.actual());
        assertEquals(90 * 72, passage.required());
        var depart =
                r.conflicts().stream().filter(c -> c.kind() == Conflict.Kind.DEPARTURE).toList();
        assertEquals(1, depart.size());
        assertEquals(1, depart.getFirst().first().call());
        assertEquals(35 * 72, depart.getFirst().actual());
    }

    @Test
    void opposingRunsShareTheMeasuredIntervalEvenWhenTheScheduledPrimaryChanges() throws Exception {
        var line = SurveyLines.read(DiagramAtlas.singleTrack()).getFirst();
        var stops = List.of(new Stop(0, 0, 0), new Stop(1, 0, 0));
        var down = train("K1", 0, stops);
        var up = train("K2", 0, stops.reversed());
        for (var primary : Primary.values()) {
            var routes = List.of(new Route("test", line, primary));
            var r = TrainPlanner.plan(routes, new Job("2026-12-31", RULES, List.of(down, up)));
            assertTrue(r.runs().stream().allMatch(run -> run.calls().getFirst().departure() == 0));
            var conflict = assertSingleOpposing(r);
            assertEquals(0, conflict.time());
            int duration = r.runs().getFirst().calls().getLast().arrival();
            assertEquals(duration, conflict.actual());
            var later = train("K2", duration, stops.reversed());
            var meet = TrainPlanner.plan(routes, new Job("2026-12-31", RULES, List.of(down, later)));
            assertTrue(meet.conflicts().stream().noneMatch(c -> c.kind() == conflict.kind()));
        }
    }

    private static Conflict assertSingleOpposing(Result result) {
        var opposing = result.conflicts().stream().filter(c -> c.kind() == Conflict.Kind.OPPOSING).toList();
        assertEquals(1, opposing.size());
        var c = opposing.getFirst();
        assertNotNull(c.second());
        assertNotEquals(c.first().entry(), c.second().entry());
        assertTrue(new Conflict.Index(result).at(c.second()).contains(c));
        return c;
    }

    @Test
    void opposingCheckUsesThePhysicalLineAndActualOverlapAcrossMidnight() throws Exception {
        var line = SurveyLines.read(DiagramAtlas.singleTrack()).getFirst();
        var a = new Route("甲图", line);
        var b = new Route("乙图", new Line(line.id(), line.name(), line.stations(), line.sections(),
                new PhysicalPath(UUID.randomUUID(), Primary.BOTH)));
        var stops = List.of(new Stop(0, 0, 0), new Stop(1, 0, 0));
        var first = train("K1", DAY_SECONDS - 60, stops);
        var second = train("K2", DAY_SECONDS + 60, stops.reversed()).onRoute(1);
        var job = new Job("2026-12-31", RULES, List.of(first, second));
        assertTrue(TrainPlanner.plan(List.of(a, b), job).conflicts().isEmpty());
        var same = TrainPlanner.plan(List.of(a, new Route("另一扫描件", line)), job);
        var conflict = assertSingleOpposing(same);
        assertEquals(DAY_SECONDS + 60, conflict.time());
        assertEquals(same.runs().getFirst().calls().getLast().arrival() - conflict.time(), conflict.actual());
        assertNull(Conflict.firstPublicationBlocker(same));

        // A later possession on the second entry must survive grouping and the advisory.
        var work = new WorkWindow(0, 1, WorkWindow.Side.UP, 120, new Interval(60), 0, List.of(1), null, 1);
        var closed = TrainPlanner.plan(same.routes(), job.withWorks(List.of(work)));
        assertEquals(List.of(Conflict.Kind.OPPOSING, Conflict.Kind.WORK),
                closed.conflicts().stream().map(Conflict::kind).toList());
        assertEquals(Conflict.Kind.OPPOSING, Conflict.first(closed).kind());
        assertEquals(Conflict.Kind.WORK, Conflict.firstPublicationBlocker(closed).kind());
    }

    @Test
    void occupiedPlatformShowsBothTrainsAndNoOverlapAfterManualTrackChange() {
        var first =
                train("A", 0, List.of(THROUGH.getFirst(), new Stop(1, 1, 300), THROUGH.getLast()));
        var second =
                train("B", 0, List.of(new Stop(2, 1, 0), new Stop(1, 1, 30), new Stop(0, 1, 0)));
        var job = new Job("2026-12-31", RULES, List.of(first, second));
        var r = TrainPlanner.plan("test", line(), job);
        assertEquals(120 * 72, r.runs().getLast().calls().get(1).arrival());
        assertEquals(1, r.conflicts().size());
        assertEquals(Conflict.Kind.PLATFORM, r.conflicts().getFirst().kind());
        var moved =
                train("B", 0, List.of(new Stop(2, 1, 0), new Stop(1, 0, 30), new Stop(0, 1, 0)));
        var clear = TrainPlanner.plan(r.routes(), job.withTrains(List.of(first, moved)));
        assertTrue(clear.conflicts().isEmpty());
        assertEquals(r.runs().getFirst(), clear.runs().getFirst());
        assertThrows(IllegalArgumentException.class, () -> run(second, second));
    }

    @Test
    void standardTimesApplyAtTheRightEndOnly() {
        Standard table = new Standard(90, 15, 20);
        var passing =
                List.of(THROUGH.getFirst(), new Stop(1, 0, 0, table), new Stop(2, 0, 0, table));
        var times = TrainPlanner.runningSeconds(line(), train("K1", 0, passing), 120);
        assertArrayEquals(new int[] {0, 105 * 72, 110 * 72}, times);
        var boundary = new Request("K1", true, FAST, 0, passing, false, false);
        assertArrayEquals(
                new int[] {0, 90 * 72, 90 * 72},
                TrainPlanner.runningSeconds(line(), boundary, 120));
        var nonStop = new Request("K2", true, FAST, 0, THROUGH, false, false);
        assertArrayEquals(
                new int[] {0, 100 * 72, 100 * 72},
                TrainPlanner.runningSeconds(line(), nonStop, 120));
        var stops =
                List.of(THROUGH.getFirst(), new Stop(1, 0, 30, table), new Stop(2, 0, 0, table));
        assertArrayEquals(
                new int[] {0, 125 * 72, 125 * 72},
                TrainPlanner.runningSeconds(line(), train("K1", 0, stops), 120));
    }

    @Test
    void reversingInputOrderDoesNotChangeAnyTimesOrHideAnAdditionalConflict() {
        var a = train("A", 0, THROUGH);
        var b = train("B", 1, THROUGH);
        var c = train("C", 2, THROUGH);
        var job = new Job("2026-12-31", RULES, List.of(a, b, c));
        var r = TrainPlanner.plan("test", line(), job);
        var reversed = TrainPlanner.plan(r.routes(), job.withTrains(List.of(c, b, a)));
        assertEquals(21, r.conflicts().size());
        assertEquals(r.conflicts().size(), reversed.conflicts().size());
        assertEquals(r.runs().getFirst().calls(), reversed.runs().getLast().calls());
        assertEquals(r.runs().getLast().calls(), reversed.runs().getFirst().calls());
    }

    @Test
    void chartDayAndScale() {
        int midnight = 86400;
        assertEquals("+1日 00:00:03", TrainDiagram.clock(midnight + 3, true));
        var axis = new TrainDiagram.Axis(50, 86340, .5);
        assertEquals(midnight, axis.timeAt(axis.x(midnight)));
        assertEquals(midnight, axis.zoom(80, 2).timeAt(80));
        assertEquals(0, TrainDiagram.distance(40, 30, 20, 10, 60, 50));
        assertEquals(
                java.time.LocalDate.of(2027, 1, 1),
                cn.kycraft.kuayue.content.scheduling.transportancy.dispatch.log.GameTime.planned(
                                java.time.LocalDate.of(2026, 12, 31), midnight)
                        .dateTime()
                        .toLocalDate());
    }

    @Test
    void intervalSheetBridgesARealGapOnlyWhenPresent() throws Exception {
        var separated = SurveyLines.read(DiagramAtlas.scan(true, false));
        assertTrue(separated.stream().noneMatch(l -> l.stations().size() == 5));
        var complete = SurveyLines.read(DiagramAtlas.scan(true, true));
        assertEquals(2, complete.size());
        assertTrue(complete.stream().allMatch(l -> l.stations().size() == 5));
        assertEquals(new Section(7000, 7000), complete.getFirst().sections().getFirst());
        assertEquals(new Section(7350, 7350), complete.getLast().sections().getFirst());
    }
}
