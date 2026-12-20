package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.survey.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjSnapshotTest {
    @Test
    void lkjConsumesCapturedRailwayFactsAfterSourceDocumentChanges() {
        var docs = LkjSurveyImportTest.papers();
        var snapshot = SurveySnapshots.capture(docs);
        var selected = new HashSet<UUID>();
        for (var area : snapshot.areas()) for (var route : area.routes()) selected.add(route.id());
        var old = LkjData.Project.empty("snapshot");
        var expected = LkjImportTestAccess.extract(old, docs, selected);
        for (var doc : docs) {
            doc.selection.page = 12;
            doc.routes.clear();
            doc.lines.clear();
        }
        var actual = LkjSurveyImport.extractRailway(old, snapshot.areas(), selected);
        assertEquals(expected.stations(), actual.stations());
        assertEquals(expected.routes(), actual.routes());
        assertFalse(actual.routes().isEmpty());
    }
}
