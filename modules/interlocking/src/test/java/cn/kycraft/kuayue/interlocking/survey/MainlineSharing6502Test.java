package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.CarrierBand6502Test.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.StationDesign;

import org.junit.jupiter.api.Test;

import java.util.*;

/** Several line cards may register the same physical mainline at a shared station end. */
class MainlineSharing6502Test {
    private static void addLine(List<SurveyDocument> docs, int document, RouteService.Direction dir, boolean reversed) {
        var doc = docs.get(document);
        var first = doc.routes.getFirst();
        var line = new Line(UUID.randomUUID(), "乙线");
        doc.lines.add(line);
        var copy = new Route(new RouteService(line.id(), dir, 0));
        copy.adopted = first.adopted.copy();
        first.mileage.forEach(m -> copy.mileage.add(m.copy()));
        if (reversed) {
            // keep the drawn path, only the registered mileage direction flips
            var marks = new ArrayList<>(copy.mileage);
            copy.mileage.clear();
            for (int i = 0; i < marks.size(); i++) {
                var m = marks.get(i).copy();
                m.millimetres = marks.get(marks.size() - 1 - i).millimetres;
                copy.mileage.add(m);
            }
        }
        doc.routes.add(copy);
    }

    private static List<SurveyDocument> shared(RouteService.Direction dir, boolean reversed) {
        var docs = corridor(RouteService.Direction.DOWN, false, 2);
        addLine(docs, 0, dir, reversed);
        addLine(docs, 1, dir, reversed);
        return docs;
    }

    @Test
    void twoLinesSameDirectionShareAnEndWithoutErrors() {
        var p = project(shared(RouteService.Direction.DOWN, false));
        for (String number : List.of("X", "XF")) {
            var end = endByNumber(p, number);
            assertEquals(2, end.lineIds().size(), number);
            assertEquals("", end.issue(), number);
            assertEquals("下行", end.departingBand(), number);
            assertEquals("下行", end.receivingBand(), number);
        }
        assertFalse(p.station.problem(endByNumber(p, "X").gate()).contains("多条正线"));
    }

    @Test
    void oppositeDirectionOnTheSameEndIsReported() {
        var p = project(shared(RouteService.Direction.UP, true));
        assertFalse(endByNumber(p, "X").issue().isEmpty());
    }

    @Test
    void singleAndDoubleOnTheSameEndIsReported() {
        var p = project(shared(RouteService.Direction.BOTH, false));
        assertTrue(endByNumber(p, "X").issue().contains("混用"), endByNumber(p, "X").issue());
    }

    @Test
    void sharedEndUsesTheUnionOfServices() {
        var p = project(shared(RouteService.Direction.DOWN, false));
        assertEquals(StationDesign.LineLayout.DOUBLE, endByNumber(p, "X").layout());
    }
}
