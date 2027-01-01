package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class SurveyRouteRemovalTest {
    @Test
    void onlyRemovesChosenVisitAndItsDependentReferences() {
        var original = SurveyFixtures.papers(false).getFirst();
        var removed = original.routes.getFirst();
        removed.adopted.pending = true;
        var retained = removed.copy();
        retained.id = UUID.randomUUID();
        retained.adopted.pending = false;
        original.routes.add(retained);
        original.selection.line = removed.service.line();
        original.selection.route = removed.id;
        original.base = new MileageSource();
        original.base.visit = removed.id;
        original.base.point = removed.startPoint();
        var borrowed = new MileageReference();
        borrowed.point = retained.startPoint();
        borrowed.source = original.base.copy();
        retained.references.add(borrowed);
        var expected = original.copy();
        expected.routes.removeFirst();
        expected.routes.getFirst().references.clear();
        expected.selection.route = null;
        expected.base = null;

        var sheet = new StationSheet(original);
        sheet.removeRoute(removed.id);
        assertEquals(expected, sheet.document);
        assertEquals(2, original.routes.size());
        var reloaded = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(sheet.document));
        assertEquals(1, reloaded.routes.size());
        assertEquals(retained.id, reloaded.routes.getFirst().id);
        assertEquals(2, reloaded.routes.getFirst().mileage.size());
        assertTrue(reloaded.routes.getFirst().references.isEmpty());
        assertNull(reloaded.selection.route);
        assertNull(reloaded.base);
    }

    @Test
    void unrelatedSelectionSurvivesAndMissingOrSealedRoutesAreRejected() {
        var doc = SurveyFixtures.papers(false, true).getFirst();
        doc.selection.route = doc.routes.getFirst().id;
        doc.base = new MileageSource();
        doc.base.visit = doc.selection.route;
        var other = doc.routes.getLast().id;
        var sheet = new StationSheet(doc);
        sheet.removeRoute(other);
        var expected = doc.copy();
        expected.routes.removeLast();
        assertThrows(IllegalArgumentException.class, () -> sheet.removeRoute(other));
        assertEquals(expected, sheet.document);
        var sealed = new StationSheet(doc.freeze());
        assertThrows(IllegalArgumentException.class, () -> sealed.removeRoute(other));
        assertEquals(doc.freeze(), sealed.document);
    }
}
