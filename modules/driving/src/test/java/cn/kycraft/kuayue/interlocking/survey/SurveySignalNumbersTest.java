package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.driving.data.LkjData;
import java.util.*;
import org.junit.jupiter.api.Test;

class SurveySignalNumbersTest {
    @Test void firstSurveyPreservesExistingNumbersAndAssignsOnlyBlankObjectsOnce() {
        var original = LkjStockImportTest.papers(180).getFirst().map;
        var firstId = original.gates.getFirst().id();
        var blank = new SurveyRails(original.rails,original.gates.stream().map(g -> new Gate(g.point(),g.forward(),g.kind(),g.id(),
                g.id().equals(firstId) ? "2" : "")).toList(),original.turns);
        var numbered = SurveySignalNumbers.initialise(null,blank);
        assertEquals("2",numbered.gates.stream().filter(g -> g.id().equals(firstId)).findFirst().orElseThrow().number());
        assertTrue(numbered.gates.stream().noneMatch(g -> g.number().isBlank()));
        assertEquals(numbered.gates.size(),numbered.gates.stream().map(Gate::number).distinct().count());
        assertEquals(numbered,SurveySignalNumbers.initialise(numbered,blank));
        var reordered = new SurveyRails(blank.rails,blank.gates.reversed(),blank.turns);
        var again = SurveySignalNumbers.initialise(numbered,reordered);
        for (var gate : numbered.gates) assertEquals(gate.number(),again.gates.stream().filter(g -> g.id().equals(gate.id())).findFirst().orElseThrow().number());
    }

    @Test void manualUuidRenameSurvivesSaveReopenImportAndResurveyWithoutLeakingToNewDocuments() {
        var docs = LkjStockImportTest.papers(180); var doc = docs.getFirst();
        doc.map = SurveySignalNumbers.initialise(null,doc.map);
        var signal = doc.map.gates.stream().filter(g -> g.kind() == SignalKind.EXIT && g.forward() && g.point().edge().equals("m0")).findFirst().orElseThrow();
        var original = doc.map;
        doc.map = SurveySignalNumbers.rename(doc.map,signal.id(),"SF3");
        var renamed = doc.map.gates.stream().filter(g -> g.id().equals(signal.id())).findFirst().orElseThrow();
        assertEquals("出站-SF3",SurveySignalNumbers.label(renamed));
        var reopened = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(doc));
        assertEquals(doc,reopened); docs.set(0,reopened);
        var project = LkjSurveyImportTest.append(LkjData.Project.empty("一次"),docs);
        var second = LkjSurveyImportTest.append(project,docs);
        assertTrue(second.routes().stream().flatMap(r -> r.signals().stream()).filter(s -> s.id().equals(signal.id())).allMatch(s -> s.number().equals("SF3")));
        var resurvey = SurveySignalNumbers.initialise(reopened.map,original);
        assertEquals("SF3",resurvey.gates.stream().filter(g -> g.id().equals(signal.id())).findFirst().orElseThrow().number());
        var independent = SurveySignalNumbers.initialise(null,original);
        assertEquals(signal.number(),independent.gates.stream().filter(g -> g.id().equals(signal.id())).findFirst().orElseThrow().number());
        assertThrows(IllegalArgumentException.class,() -> SurveySignalNumbers.rename(original,UUID.randomUUID(),"SF3"));
        assertThrows(IllegalArgumentException.class,() -> SurveySignalNumbers.rename(original,signal.id()," "));
    }
}
