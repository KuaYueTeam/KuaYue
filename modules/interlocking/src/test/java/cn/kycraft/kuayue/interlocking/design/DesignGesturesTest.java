package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Op.*;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import java.util.*;
import org.junit.jupiter.api.Test;

class DesignGesturesTest {
    @Test
    void comparisonShortensOnlyTheUnchangedFieldsAndRetainsAnAnchorForInsertions() {
        var oldValue = "进站 X HT [2,4] 440m";
        assertEquals(new SurveyComparison.Compared("HT", "LY"), SurveyComparison.compareFields(
                oldValue, "进站 X LY [2,4] 440m"));
        assertEquals(new SurveyComparison.Compared("X", "X HT"), SurveyComparison.compareFields(
                "进站 X [2,4] 440m", oldValue));
        assertEquals(new SurveyComparison.Compared("长岭镇", "长岭"), SurveyComparison.compareFields("长岭镇", "长岭"));
        assertEquals(new SurveyComparison.Compared("3号岔定", "3号岔反"), SurveyComparison.compareFields(
                "1号岔定、3号岔定、5号岔反 1G、2G", "1号岔定、3号岔反、5号岔反 1G、2G"));
        assertEquals(new SurveyComparison.Compared("1G", "1G、2G"), SurveyComparison.compareFields(
                "1G、3G", "1G、2G、3G"));
        assertEquals(new SurveyComparison.Compared(oldValue, oldValue), SurveyComparison.compareFields(oldValue, oldValue));
    }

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
    void framingShowsAnAdjacentConnectedNodeButNeverChasesADistantSink() {
        var graph = new LogicGraph();
        var read = graph.add(READ, "X", "开", 0, 0);
        var extra = graph.addState(read, "关");
        var gate = graph.add(AND, "", "", 249, 0);
        gate.sources.set(0, extra);
        graph.add(OR, "", "", -120, 0);
        var frame = LogicPlacement.frame(graph, read, Map.of(), 360, 220);
        assertTrue(frame.left() <= 0);
        assertTrue(frame.left() + frame.width() >= gate.x + LogicPlacement.width(gate));
        assertTrue(frame.width() <= 360 * 1.26);
        var far = Map.of(gate.id, new LogicPlacement.Point(249, 2400));
        var jump = LogicPlacement.frame(graph, read, far, 360, 220);
        assertEquals(360f, jump.width());
        assertTrue(jump.top() <= 0 && jump.top() + jump.height() >= LogicPlacement.height(read));
    }

    @Test
    void templateSiblingsLeaveRoomForConnectorsAndHonorAnExplicitDrop() {
        var t = new CombinationTemplate();
        for (int i = 0; i < 6; i++) {
            var slot = LogicPlacement.roleSlot(t, 0, 0);
            assertEquals(i < 4 ? 148 : 248, slot.y());
            assertTrue(t.roles.values().stream().noneMatch(r ->
                    Math.abs(slot.x() - r.x()) < 150 && Math.abs(slot.y() - r.y()) < 68));
            t.addRole(new CombinationTemplate.Role("R" + i, "角色",
                    cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.POINTS, "", slot.x(), slot.y()));
        }
        assertEquals(new LogicPlacement.Point(53, 177), LogicPlacement.roleSlot(t, 53, 177));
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

    @Test
    void aPaletteClickAvoidsNodesCopperAndTheActualBendsOfDigitalWires() {
        var c = new CircuitBoard.Circuit();
        var first = c.logic.add(READ, "甲", "允许发车", 240, 140);
        var to = CircuitPlacement.free(c, c.points, 240, 140, 240, 140);
        assertEquals(240, to.x());
        assertTrue(to.y() > first.y + 35);
        c.connect(c.point(20, to.y()), c.point(445, to.y()));
        var again = CircuitPlacement.free(c, c.points, 240, 140, 240, 140);
        assertTrue(again.y() < first.y - 35);
        var other = c.logic.add(AND, "", "", 110, 12);
        c.logic.wire(first.id, other, 0);
        var bend = CircuitPlacement.free(c, c.points, 165, 76, 160, 140);
        assertTrue(Math.abs(bend.y() - 76) > 20 || bend.x() < 46 || bend.x() > 289);
        assertEquals(List.of(first.id, 0), other.sources);
        assertEquals(1, c.wires.size());
    }
}
