package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class LkjSparseGradesTest {
    private static Project project(List<Grade> grades, Direction direction) {
        var p=LkjFilePipelineTest.project();var r=p.routes().getFirst();
        var route=new Route(r.id(),r.number(),r.name(),r.length(),direction,r.startStationId(),r.endStationId(),
                r.mileage(),grades,r.limits(),r.signals(),r.stations(),r.boundaries(),r.neutralSections(),r.curves(),
                r.facilities(),r.corrections(),r.connections(),r.journeyId(),r.lineDirection(),r.lineId(),r.lineName(),r.tracks(),r.combinations());
        return new Project(p.id(),p.name(),p.outputDirectory(),p.stations(),List.of(route),p.journeys());
    }

    @Test void exactAdjacencyAndEqualityOnlyAndBothZeroSignsAreOmitted() {
        var grades=List.of(new Grade(0,10,5),new Grade(10,20,5),new Grade(20,30,-0d),new Grade(30,40,5),
                new Grade(50,60,5),new Grade(60,70,Math.nextUp(5d)),new Grade(70,80,0));
        var expected=List.of(new Grade(0,20,5),new Grade(30,40,5),new Grade(50,60,5),new Grade(60,70,Math.nextUp(5d)));
        assertEquals(expected,project(grades,Direction.FORWARD).routes().getFirst().grades());
        var reversed=new ArrayList<>(expected);Collections.reverse(reversed);
        assertEquals(reversed,project(grades,Direction.REVERSE).routes().getFirst().grades());
        assertEquals(2,project(List.of(new Grade(0,10,5),new Grade(Math.nextUp(10d),20,5)),Direction.FORWARD).routes().getFirst().grades().size());
    }

    @Test void previouslyValidFloatingSeamDoesNotPreventDroppingExactZero() {
        assertTrue(project(List.of(new Grade(0,201.19110016942966,0),
                new Grade(201.19110016942963,1000,0)),Direction.FORWARD).routes().getFirst().grades().isEmpty());
    }

    @Test void nonzeroOverlapWithinOldCoverageToleranceCannotCompile() {
        var p=project(List.of(new Grade(0,50,1),new Grade(49.9999995,100,2)),Direction.FORWARD);
        assertEquals(2,p.routes().getFirst().grades().size(),"retain exact malformed values for correction");
        assertTrue(LkjValidator.check(p).stream().anyMatch(i->i.severity()==Severity.ERROR&&i.message().contains("重叠区间")));
        assertThrows(IllegalArgumentException.class,()->LkjDataCodec.compile(p));
    }

    @Test void manualEditsSaveAndCompileUseTheSameSparseRepresentation() throws Exception {
        var p=project(List.of(new Grade(0,1000,0)),Direction.FORWARD);var id=p.routes().getFirst().id();
        assertTrue(p.routes().getFirst().grades().isEmpty());
        p=LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.GRADE, -1, java.util.Map.ofEntries(java.util.Map.entry("from", "0"), java.util.Map.entry("to", "100"), java.util.Map.entry("perMille", "7.125")));
        p=LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.GRADE, -1, java.util.Map.ofEntries(java.util.Map.entry("from", "100"), java.util.Map.entry("to", "200"), java.util.Map.entry("perMille", "7.125")));
        p=LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.GRADE, -1, java.util.Map.ofEntries(java.util.Map.entry("from", "200"), java.util.Map.entry("to", "300"), java.util.Map.entry("perMille", "0")));
        assertEquals(List.of(new Grade(0,200,7.125)),p.routes().getFirst().grades());
        assertEquals(p,LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(p)));
        var loaded=LkjDataCodec.load(LkjDataCodec.compile(p));assertTrue(loaded.valid(),loaded.issues().toString());
        assertEquals(p.routes(),loaded.data().routes());
        p=LkjProjectEdits.edit(p, id, LkjProjectEdits.Kind.GRADE, 0, java.util.Map.ofEntries(java.util.Map.entry("from", "0"), java.util.Map.entry("to", "200"), java.util.Map.entry("perMille", "0")));
        assertTrue(p.routes().getFirst().grades().isEmpty());
        assertTrue(LkjDataCodec.load(LkjDataCodec.compile(p)).valid());
    }

    @Test void malformedZeroAndUnknownSegmentsAreNotSilentlyDropped() {
        for(var grades:List.of(List.of(new Grade(-1,10,0)),List.of(new Grade(-1e-7,10,0)),List.of(new Grade(0,1001,0)),
                List.of(new Grade(5,5,0)),List.of(new Grade(0,20,5),new Grade(10,30,0)),
                List.of(new Grade(0,100,Double.NaN)))) {
            var p=project(grades,Direction.FORWARD);
            assertFalse(p.routes().getFirst().grades().isEmpty());
            assertTrue(LkjValidator.check(p).stream().anyMatch(i -> i.severity()==Severity.ERROR));
        }
    }
}
