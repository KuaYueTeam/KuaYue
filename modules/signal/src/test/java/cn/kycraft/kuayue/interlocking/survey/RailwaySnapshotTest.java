package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class RailwaySnapshotTest {
    @Test
    void captureOwnsAcceptedFactsAndExcludesDrawingStateAndRouteDrafts() {
        var doc = SurveyFixtures.papers(false).getFirst();
        var snapshot = SurveySnapshots.capture(List.of(doc));
        var facts = snapshot.areas().getFirst();
        var route = facts.routes().getFirst();
        var start = route.mileage().at(0);
        doc.selection.page = 8;
        doc.selection.pageCount = 12;
        doc.selection.filter = UUID.randomUUID();
        doc.routes.add(new SurveyDocument.Route(doc.routes.getFirst().service()));
        var after = SurveySnapshots.area(doc);
        assertEquals(facts.id(), after.id());
        assertEquals(facts.map(), after.map());
        assertEquals(facts.routes().size(), after.routes().size());
        assertEquals(route.path(), after.routes().getFirst().path());
        doc.routes.getFirst().adopted.path = List.of();
        doc.routes.getFirst().mileage.clear();
        doc.lines.clear();
        assertFalse(route.path().isEmpty());
        assertEquals(start, route.mileage().at(0));
        assertFalse(facts.lines().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> facts.routes().clear());
        assertThrows(UnsupportedOperationException.class, () -> route.path().clear());
    }
}
