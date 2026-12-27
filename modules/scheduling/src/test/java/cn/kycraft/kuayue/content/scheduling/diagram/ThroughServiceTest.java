package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainPlannerTest.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

class ThroughServiceTest {
    private static final LocalDate BASE = LocalDate.of(2026, 12, 31);

    private static List<Route> junction() {
        Line a = line();
        var y = a.stations().get(1);
        var b =
                new Line(
                        UUID.randomUUID(),
                        "乙丁线",
                        List.of(
                                new Station(UUID.randomUUID(), "丁", y.tracks(), 0, 1),
                                line().stations().getFirst(),
                                new Station(y.id(), y.name(), y.tracks().reversed(), 1, 0)),
                        List.of(new Section(0, 1000), new Section(0, 3000)));
        return List.of(new Route("a", a), new Route("b", b));
    }

    private static Request through(int dwell) {
        return new Request(
                "K101",
                true,
                FAST,
                DAY_SECONDS - 120 * 72,
                List.of(
                        new Stop(0, 0, 0),
                        new Stop(1, 0, dwell),
                        new Stop(1, 1, 0),
                        new Stop(0, 1, 0)),
                true,
                true,
                List.of(0),
                new Fixed(3, 0, Map.of()),
                0,
                List.of(
                        new Leg(0, 0, 1, "K101"),
                        new Leg(1, 2, 1, "K102"),
                        new Leg(1, 1, 0, "K102")));
    }

    private static Result plan(List<Route> routes, Request request, WorkWindow... windows) {
        return TrainPlanner.plan(
                routes, new Job(BASE.toString(), RULES, List.of(request), List.of(windows)));
    }

    @Test
    void oneRunOneJunctionTwoLocalRowsAndOneThreeDayCycle() {
        var routes = junction();
        var t = through(10);
        var result = plan(routes, t);
        assertEquals(11, result.runs().size());
        var first = result.runs().getFirst();
        assertEquals(4, first.calls().size());
        assertEquals(DAY_SECONDS, first.calls().get(1).arrival());
        assertEquals(DAY_SECONDS + 720, first.calls().get(1).departure());
        assertEquals(DAY_SECONDS + (10 + 220) * 72, first.calls().getLast().arrival());
        assertEquals(1, result.boardings(t.station(routes, 1).id(), BASE.plusDays(31)).size());
        var boarding = result.boardings(t.station(routes, 1).id(), BASE.plusDays(31)).getFirst();
        assertEquals(30, boarding.run().entry().day());
        assertEquals("K102", t.numberAt(boarding.call()));
        assertTrue(result.boardings(t.station(routes, 1).id(), BASE.plusDays(32)).isEmpty());
        var graph = TrainDiagram.from(result);
        var points = graph.trains().getFirst().calls();
        assertEquals(1, points.get(1).row());
        assertEquals(5, points.get(1).outgoing().row());
        assertEquals(1, points.get(1).outgoing().track());
        var axis = new TrainDiagram.Axis(100, DAY_SECONDS, 0.1);
        assertTrue(
                graph.read(axis, 100, 100, p -> p.row() * 100, 0).label().startsWith("K101  乙 到达"));
        assertTrue(
                graph.read(axis, 172, 500, p -> p.row() * 100, 0).label().startsWith("K102  乙 出发"));
        assertTrue(result.conflicts().isEmpty());
        assertEquals(t.legs(), t.withDays(List.of(1)).legs());
        assertEquals(t.legs(), t.withFixed(new Fixed(9, 0, Map.of())).legs());
        var reversed = result.job().reindex(routes, routes.reversed());
        assertEquals(result.runs(), TrainPlanner.plan(routes.reversed(), reversed).runs());
        assertEquals(result.job(), reversed.reindex(routes.reversed(), routes));
        assertTrue(result.job().reindex(routes, List.of(routes.getFirst())).trains().isEmpty());
        assertEquals(
                result.job(),
                DiagramFile.decode(
                                DiagramFile.encode(
                                        new DiagramFile.Workspace("", List.of(), result, "")))
                        .saved()
                        .job());
    }

    @Test
    void throughSpeedAndWindowsFollowTheDepartingLeg() {
        var routes = junction();
        var t = through(0);
        var regular = plan(routes, t);
        assertEquals(DAY_SECONDS + (320 - 120) * 72, regular.runs().getFirst().calls().getLast().arrival());
        var blocked =
                new WorkWindow(
                        1,
                        2,
                        WorkWindow.Side.UP,
                        0,
                        new Interval(80),
                        0,
                        List.of(1),
                        new Fixed(5, 0, Map.of()),
                        1);
        var wrongDirection =
                new WorkWindow(
                        1, 2, WorkWindow.Side.DOWN, 0, new Interval(80), 0, List.of(1), null, 0);
        var actual = plan(routes, t, wrongDirection, blocked);
        assertEquals(regular.runs(), actual.runs());
        assertEquals(
                List.of(0, 15, 30),
                actual.conflicts().stream().map(c -> c.first().entry().day()).toList());
        for (var c : actual.conflicts()) {
            assertEquals(1, c.workIndex());
            assertEquals(1, c.first().call());
            assertEquals(Conflict.Kind.WORK, c.kind());
        }
        var other =
                new Request(
                                "K201",
                                true,
                                FAST,
                                DAY_SECONDS - 10 * 72,
                                List.of(new Stop(2, 0, 0), new Stop(1, 0, 0)),
                                false,
                                true)
                        .onRoute(1);
        var paired = TrainPlanner.plan(routes, new Job(BASE.toString(), RULES, List.of(t, other)));
        assertTrue(paired.conflicts().stream().anyMatch(c -> c.kind() == Conflict.Kind.DEPARTURE));
        assertTrue(paired.conflicts().stream().noneMatch(c -> c.kind() == Conflict.Kind.PLATFORM));
    }

    @Test
    void matchingNameAloneCannotJoinTwoRoutes() {
        var routes = junction();
        assertThrows(
                IllegalArgumentException.class,
                () -> plan(List.of(new Route("x", line()), routes.getLast()), through(0)));
        assertThrows(
                IllegalArgumentException.class, () -> plan(List.of(routes.getFirst()), through(0)));
        var t = through(0);
        var duplicate = train("K102", 0, THROUGH);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        TrainPlanner.plan(
                                routes, new Job(BASE.toString(), RULES, List.of(t, duplicate))));
    }

    @Test
    void lowerLimitOnNextRouteAppliesAtJunctionAndStaysWithRouteOnReorder() {
        var routes = junction();
        var rule =
                new Rules(
                        120,
                        RULES.departureGap(),
                        RULES.arrivalGap(),
                        RULES.platform(),
                        Map.of(1, 36.0));
        var job = new Job(BASE.toString(), rule, List.of(through(0)));
        var runs = TrainPlanner.plan(routes, job).runs();
        var calls = runs.getFirst().calls();
        // 0 -> 20 m/s in 200 m, cruise 1650 m, then 20 -> 10 m/s in 150 m.
        assertEquals(8100, calls.get(1).running());
        assertEquals(300 * 72, calls.get(2).running());
        assertEquals(105 * 72, calls.get(3).running());
        var reordered = job.reindex(routes, routes.reversed());
        assertEquals(Map.of(0, 36.0), reordered.rules().routeSpeeds());
        assertEquals(runs, TrainPlanner.plan(routes.reversed(), reordered).runs());
        assertTrue(job.reindex(routes, List.of(routes.getFirst())).rules().routeSpeeds().isEmpty());
    }

    @Test
    void changeAfterJunctionUsesIncomingLegDistanceAndItsOwnRouteLimit() {
        var routes = junction();
        var request = through(10);
        var rules =
                new Rules(
                        120, new Interval(60), new Interval(60), new Interval(60), Map.of(1, 48.0));
        var r = TrainPlanner.plan(routes, new Job(BASE.toString(), rules, List.of(request)));
        var run = r.runs().getFirst();
        var e = new SectionEdit(r, run, 1, false);
        assertEquals(3000, e.section().metres());
        assertEquals(48, e.section().limit());
        assertTrue(e.section().label().startsWith("K102 "));
        assertThrows(IllegalArgumentException.class, () -> e.speed(50, false));
        var change = e.drag(10, false);
        var projected = TrainPlanner.planForEdit(routes, change.apply(r.job()));
        assertEquals(change.run(), projected.runs().getFirst());
        assertEquals(run.calls().get(1).arrival(), change.run().calls().get(1).arrival());
        assertEquals(run.calls().get(1).departure() + 10, change.run().calls().get(1).departure());
        assertEquals(run.calls().get(2).arrival(), change.run().calls().get(2).arrival());
        assertEquals(run.calls().getLast(), change.run().calls().getLast());
        var reordered = List.of(routes.getLast(), routes.getFirst());
        assertEquals(
                projected.runs(),
                TrainPlanner.planForEdit(reordered, projected.job().reindex(routes, reordered))
                        .runs());
    }

    @Test
    void sameRowsAndUnchangedNumberDoNotRepeatACaptionAtTheJunction() {
        var line = line();
        var parallel = new Line(UUID.randomUUID(), "平行线", line.stations(), line.sections());
        var routes = List.of(new Route("a", line), new Route("b", parallel));
        for (var number : List.of("K101", "K102")) {
            var t =
                    new Request(
                            "K101",
                            true,
                            FAST,
                            0,
                            THROUGH,
                            true,
                            true,
                            List.of(0),
                            null,
                            0,
                            List.of(new Leg(0, 0, 1, "K101"), new Leg(1, 1, 2, number)));
            var series = TrainDiagram.from(plan(routes, t)).trains().getFirst();
            var exit = series.calls().get(1).exit();
            if (number.equals("K101")) assertNull(exit);
            else assertEquals("K102", exit.caption());
        }
    }

    @Test
    void suspensionUsesOriginalDayEvenOnNextPageAfterTheNumberChanges() {
        var routes = junction();
        var plan = through(10);
        var calendar = plan(routes, plan);
        var date = BASE.plusDays(31);
        var next = calendar.forDate(date);
        var shared = plan.station(routes, 1).id();
        var selected = next.boardings(shared, date).getFirst();
        assertEquals("K102", plan.numberAt(selected.call()));
        var entry = selected.run().entry();
        assertEquals(31, entry.windowDay());
        assertEquals(30, entry.day());
        var stopped = next.job().suspend(entry);
        var result = TrainPlanner.planForEdit(routes, stopped);
        assertEquals(Map.of(30, false), stopped.trains().getFirst().fixed().exceptions());
        assertEquals(stopped, stopped.suspend(entry));
        assertTrue(result.boardings(shared, date).isEmpty());
        assertEquals(10, result.runs().size());
        assertEquals(calendar.runs().subList(0, 10), result.runs());
        assertEquals(1, result.boardings(shared, date.plusDays(3)).size());
        assertTrue(stopped.deletePlan(entry.requestIndex()).trains().isEmpty());
    }
}
