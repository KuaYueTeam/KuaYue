package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyFixtures.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class SurveyBranchChoiceTest {
    @Test
    void eitherSideOfCutCanBeAnEndpointButCannotBeCrossed() {
        var left = rail("m", 0, 50, "a", "L", 0, 50);
        var right = rail("m", 50, 100, "R", "b", 50, 100);
        for (var rails : List.of(List.of(left, right), List.of(right, left))) {
            var map = new SurveyRails(rails, List.of(), Set.of());
            var cut = left.point(50);
            assertEquals(1, map.paths(cut, right.point(100), l -> l.to() > l.from(), l -> true).size());
            assertEquals(1, map.paths(right.point(100), cut, l -> true, l -> l.to() < l.from()).size());
            assertEquals(1, map.paths(cut, left.point(0), l -> true, l -> true).size());
            assertTrue(map.paths(left.point(0), right.point(100), l -> true, l -> true).isEmpty());
        }
    }

    @Test
    void selectedBranchSurvivesArchiveAndRevalidationInEitherDirection() throws Exception {
        for (var chosen : List.of("straight", "detour")) {
            for (boolean reverse : List.of(false, true)) {
                var d = parallelApproaches();
                var draft = SurveyDraft.mainline(d, d.stocks.getFirst().point);
                var branch = d.map.pointAt(chosen, 15);
                var other = d.map.pointAt("out", 10);
                draft.select(reverse ? other : branch);
                draft.select(reverse ? branch : other);
                assertTrue(draft.complete());
                var saved = draft.commit(d, "");
                var copy = new StationSheet(SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(saved.document)));
                var prior = copy.document.routes.getFirst().path();
                copy.revalidate(copy.map());
                var route = copy.document.routes.getFirst();
                assertFalse(route.pending(), chosen + " reverse=" + reverse);
                assertTrue(samePath(d.map, prior, copy.map(), route.path()));
                assertTrue(route.path().stream().anyMatch(l -> l.edge().equals(chosen)));
            }
        }
    }

    @Test
    void removedDetourCannotSilentlyBecomeStraight() {
        var d = parallelApproaches();
        var draft = SurveyDraft.mainline(d, d.stocks.getFirst().point);
        draft.select(d.map.pointAt("detour", 15));
        draft.select(d.map.pointAt("out", 10));
        var saved = draft.commit(d, "");
        saved.revalidate(new SurveyRails(d.map.rails.stream().filter(r -> !r.edge().equals("detour")).toList(),
                d.map.gates, d.map.turns));
        assertTrue(saved.document.routes.getFirst().pending());
    }

    @Test
    void conflictingMarkPreventsCommittingAnAdoptedMainline() {
        var d = parallelApproaches();
        var route = new SurveyDocument.Route(new RouteService(d.selection.line, RouteService.Direction.DOWN, 0));
        d.routes.add(route);
        route.mileage.add(mark(d.map.pointAt("stock", 25), 10_000));
        route.mileage.add(mark(d.map.pointAt("stock", 50), 90_000));
        route.mileage.add(mark(d.map.pointAt("stock", 75), 60_000));
        var draft = SurveyDraft.mainline(d, d.stocks.getFirst().point);
        draft.select(d.map.pointAt("detour", 15));
        draft.select(d.map.pointAt("out", 10));
        var error = assertThrows(IllegalArgumentException.class, () -> draft.commit(d, ""));
        assertTrue(error.getMessage().contains(RouteMileage.CONFLICT_NON_MONOTONIC));
        assertTrue(draft.complete());
        assertNull(route.adopted);
    }
}
