package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Op.*;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import java.util.*;
import org.junit.jupiter.api.Test;

class DesignGesturesTest {
    @Test
    void aStrokeCommitsOneObjectAndOnePathOnlyWhenFinished() {
        var board = new Td5Layout("甲", 12, 5, new LinkedHashMap<>(), new ArrayList<>(),
                List.of(), List.of(), List.of(), List.of());
        var pen = new BandStroke(board, "");
        var at = new XY(1.13, 1.32);
        assertEquals(at, BandStroke.target(board, at, true));
        assertNull(BandStroke.target(board, new XY(13, 2), false));
        pen.append(BandStroke.target(board, at, false));
        pen.append(new XY(1.25, 1.25));
        assertEquals(1, pen.points().size());
        pen.append(new XY(3, 3));
        pen.step(false);
        pen.step(true);
        pen.append(new XY(6, 3));
        assertTrue(board.elements().isEmpty());
        assertTrue(board.strips().isEmpty());
        String id = pen.apply(board);
        assertEquals(1, board.elements().size());
        assertEquals(List.of(new Strip(id, "", List.of(new XY(1.25, 1.25),
                new XY(3, 3), new XY(6, 3)))), board.strips());
        var extend = new BandStroke(board, id);
        extend.append(new XY(6, 3));
        extend.append(new XY(6, 4));
        assertEquals(id, extend.apply(board));
        assertEquals(1, board.elements().size());
        assertEquals(2, board.strips().size());
    }

    @Test
    void drawingAnOverlappingTemplateDoesNotChangeItsGraphOrWires() {
        var g = new LogicGraph();
        var field = g.add(READ, "X", "开", 0, 0);
        int extra = g.addState(field, "关");
        var result = g.add(RESULT, "out", "pin", 340, 7);
        var gate = g.add(AND, "", "", 0, 0);
        result.sources.set(0, gate.id);
        gate.sources.set(0, field.id);
        gate.sources.set(1, extra);
        var positions = LogicPlacement.display(g);
        assertEquals(positions, LogicPlacement.display(g));
        assertTrue(positions.get(field.id).x() < positions.get(gate.id).x());
        assertTrue(positions.get(gate.id).x() < positions.get(result.id).x());
        assertEquals(0, gate.x);
        assertEquals(0, gate.y);
        assertEquals(List.of(field.id, extra), gate.sources);
        assertEquals(List.of(gate.id), result.sources);
        gate.x = 170;
        assertTrue(LogicPlacement.display(g).isEmpty());
    }

    @Test
    void incompleteAndCyclicDraftsStillGetAStableLayoutWithEveryNodePresent() {
        var g = new LogicGraph();
        var a = g.add(AND, "", "", 0, 0);
        var b = g.add(NOT, "", "", 0, 0);
        a.sources.set(0, b.id);
        b.sources.set(0, a.id);
        for (int i = 0; i < 24; i++) g.add(READ, "", "", 0, 0);
        var display = LogicPlacement.display(g);
        assertEquals(g.nodes.size(), display.size());
        for (var left : g.nodes) for (var right : g.nodes) {
            if (left == right) continue;
            var l = display.get(left.id);
            var r = display.get(right.id);
            assertTrue(l.x() + LogicPlacement.width(left) <= r.x()
                    || r.x() + LogicPlacement.width(right) <= l.x()
                    || l.y() + LogicPlacement.height(left) <= r.y()
                    || r.y() + LogicPlacement.height(right) <= l.y());
        }
    }
}
