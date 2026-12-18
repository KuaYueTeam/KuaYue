package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class LkjStockBoundaryTest {
    @Test void exitBoundariesStopBothDirectionsAndInteriorPickDoesNotChangePhysicalStock() {
        var map = LkjStockImportTest.papers(180).getFirst().map;
        var rail = map.rails.stream().filter(r -> r.edge().equals("s0")).findFirst().orElseThrow();
        for (double pick : List.of(11d,90d,169d)) {
            var path = map.track(rail.point(pick));
            assertEquals(160,StationSheet.length(path));
            assertTrue(path.stream().allMatch(l -> l.edge().equals("s0")));
            assertEquals(List.of(new Leg("s0",10,170)),SurveyRails.continuousLegs(path));
        }
        assertTrue(map.track(rail.point(10)).isEmpty());
    }
    @Test void missingExitStopsAtMergeBeforePublicThroatEvenWithOnlyOneForwardContinuation() {
        var full = LkjStockImportTest.papers(180).getFirst().map;
        var map = new SurveyRails(full.rails,full.gates.stream().filter(g -> !g.point().edge().equals("s0") || !g.forward()).toList(),full.turns);
        var rail = map.rails.stream().filter(r -> r.edge().equals("s0")).findFirst().orElseThrow();
        var path = map.track(rail.point(90));
        assertEquals(170,StationSheet.length(path));
        assertTrue(path.stream().allMatch(l -> l.edge().equals("s0")));
        assertEquals(180,path.getLast().to());
    }
}
