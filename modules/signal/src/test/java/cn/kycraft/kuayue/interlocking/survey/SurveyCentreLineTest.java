package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;

class SurveyCentreLineTest {
    private static StationSheet station(Rail... rails) {
        var doc = SurveyFixtures.document(UUID.randomUUID());
        doc.station = UUID.randomUUID();
        doc.map = new SurveyRails(List.of(rails), List.of(), Set.of());
        return new StationSheet(doc);
    }

    @Test
    void diagonalGradeLocksTheFirstCrossingAndRetractingTheStrokeDropsFartherRails() {
        var first = new Rail("I", "a", "b", 0, 30, List.of(Vec3.ZERO, new Vec3(20, 3, 20)));
        var second = new Rail("II", "c", "d", 30, 50,
                List.of(new Vec3(0, 1, 8), new Vec3(6, 1, 14), new Vec3(12, 1, 20)));
        var third = new Rail("III", "e", "f", 0, 10, List.of(new Vec3(0, 0, 16), new Vec3(6, 0, 22)));
        var sheet = station(third, second, first);
        var map = sheet.map();
        var start = new Vec3(14, 0, 6);
        assertNull(SurveyCentreLine.extend(map, null, new Vec3(15, 0, 5), start));
        var pass = new Vec3(1, 0, 19);
        var line = SurveyCentreLine.extend(map, null, start, pass);
        assertEquals(first.point(15), line.first());
        assertEquals(3, line.points().size());
        assertTrue(sheet.document.centres().isEmpty());
        // A large movement along the first rail must not change the original cross section.
        line = SurveyCentreLine.extend(map, line, pass, new Vec3(13, 0, 23));
        assertEquals(first.point(15), line.first());
        assertEquals(5, line.end().x, EPS);
        assertEquals(15, line.end().z, EPS);
        assertEquals(2, line.points().size(), "the middle sample vertex counts only once");
        assertEquals(1, line.points().getLast().xyz().y, EPS);
        assertEquals(40, line.points().getLast().at(), EPS);

        var firstOnServer = SurveyTarget.of(map, line.first()).resolve(map);
        assertEquals(2, sheet.markCentres(firstOnServer, line.span(), "正场"));
        assertEquals(0, sheet.markCentres(firstOnServer, line.span(), "别名"));
        var doc = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(sheet.document));
        assertEquals(2, doc.centres().stream().map(c -> c.id).distinct().count());
        assertEquals("正场", doc.centresOn(List.of(new Leg("II", 50, 30))).getFirst().name);
        assertTrue(doc.centresOn(List.of(new Leg("III", 0, 10))).isEmpty());
        assertTrue(doc.map.gates.isEmpty());
        assertTrue(doc.routes.isEmpty());
    }

    @Test
    void reverseDragStartsOnARailAndStopsAtTheLastTouchedPointOfACurve() {
        var first = new Rail("I", "a", "b", 0, 20, List.of(new Vec3(0, 0, 10), new Vec3(20, 0, 10)));
        var curve = new Rail("loop", "c", "d", 0, 80, List.of(
                new Vec3(5, 0, 8), new Vec3(15, 0, 6), new Vec3(5, 0, 4)));
        var sheet = station(first, curve);
        var anchor = first.point(10);
        sheet.annotate(StationSheet.Mark.CENTRE, anchor, "原标记", Vec3.ZERO, false);
        var line = SurveyCentreLine.extend(sheet.map(), SurveyCentreLine.across(sheet.map(), anchor, 0),
                anchor.xyz(), new Vec3(15, 0, 7));
        assertEquals(-3, line.span(), EPS);
        assertEquals(List.of(anchor, curve.point(20)), line.points());
        assertEquals(1, sheet.markCentres(line.first(), line.span(), "新标记"));
        assertEquals("原标记", sheet.centreAt(anchor).orElseThrow().name);
        assertEquals("新标记", sheet.centreAt(curve.point(20)).orElseThrow().name);
        assertEquals(1, sheet.markCentres(anchor, -6, "远端"));
        assertEquals("远端", sheet.centreAt(curve.point(60)).orElseThrow().name);
        assertThrows(IllegalArgumentException.class, () -> sheet.markCentres(anchor, Double.NaN, ""));
        assertEquals(3, sheet.document.centres().size());
    }
}
