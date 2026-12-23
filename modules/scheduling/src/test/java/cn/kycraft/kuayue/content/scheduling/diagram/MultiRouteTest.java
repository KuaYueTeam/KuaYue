package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainPlannerTest.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.DiagramAtlas;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

class MultiRouteTest {
    private static final String DATE = "2026-12-21";

    private static List<Route> parallel() throws Exception {
        var lines = SurveyLines.read(DiagramAtlas.twoLineCards());
        return lines.stream()
                .sorted(Comparator.comparingInt(l -> l.stations().getFirst().downTrack()))
                .map(l -> new Route("清平", l))
                .toList();
    }

    private static Request second() {
        return train("B", 0, List.of(new Stop(0, 1, 0), new Stop(1, 1, 0), new Stop(2, 1, 0)))
                .onRoute(1);
    }

    private static WorkWindow work() {
        return new WorkWindow(
                0, 1, WorkWindow.Side.DOWN, 0, new Interval(3600), 0, List.of(0), null, 1);
    }

    @Test
    void parallelDeparturesUseOwnDistanceAndOnlyTheChosenLineIsClosed() throws Exception {
        var routes = parallel();
        var job = new Job(DATE, RULES, List.of(train("A", 0, THROUGH), second()));
        var result = TrainPlanner.plan(routes, job);
        assertTrue(result.conflicts().isEmpty());
        assertEquals(670 * 72, result.runs().getFirst().calls().getLast().arrival());
        assertEquals(50580, result.runs().getLast().calls().getLast().arrival());
        var closed = TrainPlanner.plan(routes, job.withWorks(List.of(work())));
        assertEquals(result.runs(), closed.runs());
        assertEquals(1, closed.conflicts().size());
        var conflict = closed.conflicts().getFirst();
        assertEquals(1, conflict.first().entry().requestIndex());
        assertEquals(Conflict.Kind.WORK, conflict.kind());
        var graph = TrainDiagram.from(closed);
        assertEquals(5, graph.rows().size());
        assertEquals(2, graph.trains().size());
        assertEquals(1, graph.trains().getLast().calls().getFirst().track());
        assertEquals("清平货线 下行", graph.closures().getFirst().direction());
        assertEquals(2, closed.departures(0, LocalDate.parse(DATE)).size());
    }

    @Test
    void sameTrackComparedByUuidEvenWhenStationAndTrackOrderDiffer() {
        var a = line();
        var byId =
                a.stations().reversed().stream()
                        .map(s -> new Station(s.id(), s.name(), s.tracks().reversed(), 1, 0))
                        .toList();
        var b = new Line(UUID.randomUUID(), "反序", byId, a.sections());
        var routes = List.of(new Route("a", a), new Route("b", b));
        var other = train("B", 0, second().stops().reversed()).onRoute(1);
        var r =
                TrainPlanner.plan(
                        routes,
                        new Job(
                                DATE,
                                RULES,
                                List.of(train("A", 0, THROUGH), other),
                                List.of(work())));
        assertEquals(3, r.conflicts().size());
        assertTrue(r.conflicts().stream().allMatch(c -> c.kind() == Conflict.Kind.PLATFORM));
        var graph = TrainDiagram.from(r);
        assertEquals(3, graph.rows().size());
        assertEquals(graph.trains().getFirst().calls(), graph.trains().getLast().calls());
        assertEquals(1, graph.closures().getFirst().from());
        assertEquals(2, graph.closures().getFirst().to());
        assertEquals(2, r.departures(a.stations().getFirst().id(), LocalDate.parse(DATE)).size());
    }

    @Test
    void identicalNamesDoNotMergeUnrelatedStationsOrRows() {
        var routes = List.of(new Route("a", line()), new Route("b", line()));
        var job =
                new Job(
                        DATE,
                        RULES,
                        List.of(train("A", 0, THROUGH), train("B", 0, THROUGH).onRoute(1)),
                        List.of(work()));
        var r = TrainPlanner.plan(routes, job);
        var graph = TrainDiagram.from(r);
        assertEquals(6, graph.rows().size());
        assertEquals(3, graph.trains().getLast().calls().getFirst().row());
        assertEquals(3, graph.closures().getFirst().from());
        assertEquals(0, graph.rows().get(3).metres());
        assertEquals(1, r.conflicts().size());
        assertEquals(1, r.departures(0, LocalDate.parse(DATE)).size());
    }

    @Test
    void editingCalendarRemovingAndReorderingPreserveRouteIdentity() throws Exception {
        var routes = parallel();
        var fixed = second().withDays(List.of(0, 1)).withFixed(new Fixed(1, 0, Map.of()));
        var job = new Job(DATE, RULES, List.of(train("A", 0, THROUGH), fixed), List.of(work()));
        var later = TrainPlanner.plan(routes, job).forDate(LocalDate.parse(DATE).plusDays(35));
        assertEquals(routes.getLast().line(), later.line(later.runs().getFirst()));
        var reversed = job.reindex(routes, routes.reversed());
        assertEquals(0, reversed.works().getFirst().route());
        assertEquals(1, reversed.trains().getFirst().route());
        assertEquals(job, reversed.reindex(routes.reversed(), routes));
        var trimmed = job.reindex(routes, List.of(routes.getLast()));
        assertEquals(List.of(fixed.onRoute(0)), trimmed.trains());
        assertEquals(List.of(work().onRoute(0)), trimmed.works());
        assertThrows(
                IllegalArgumentException.class,
                () -> TrainPlanner.plan(List.of(routes.getFirst()), job));
        assertThrows(
                IllegalArgumentException.class,
                () -> TrainPlanner.plan(routes, job.withWorks(List.of(work().onRoute(-1)))));
    }
}
