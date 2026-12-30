package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable;
import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import java.util.*;
import org.junit.jupiter.api.Test;

class RepeatedCircuitTest {
    @Test
    void continuousSpansAreNotRepeatedCircuits() {
        assertTrue(InterlockingPlan.repeatedCircuit(List.of("A", "A", "B", "B")).isEmpty());
        assertEquals(Optional.of("A"), InterlockingPlan.repeatedCircuit(List.of("A", "A", "B", "A")));
    }

    @Test
    void electricallyConnectedBypassMakesTheStraightRouteInvalid() {
        var d = SurveyFixtures.parallelApproaches();
        var straight = d.map.rails.get(1);
        d.map = new SurveyRails(d.map.rails, d.map.gates, List.of(
                new SurveyRails.Insulator(straight.point(5), UUID.randomUUID()),
                new SurveyRails.Insulator(straight.point(25), UUID.randomUUID())), d.map.turns);
        var p = new InterlockingProject(List.of(d), new InterlockingProject.Edits());
        var invalid = p.enabledRoutes.stream().filter(id ->
                !p.station.circuitProblem(p.plan.ways.get(id)).isEmpty()).toList();
        assertFalse(invalid.isEmpty());
        assertTrue(p.check().stream().anyMatch(e -> e.contains("非连续重复经过")));
        var ex = assertThrows(IllegalArgumentException.class, () -> CbiInterlockingTable.generate(p));
        assertTrue(ex.getMessage().contains("非连续重复经过"), ex.getMessage());
        invalid.forEach(p.station::delete);
        p.normalize();
        assertFalse(p.check().stream().anyMatch(e -> e.contains("非连续重复经过")));
    }

    @Test
    void branchesStayWithTheirThroatAcrossInsulatorChanges() {
        for (var positions : List.of(List.<Integer>of(), List.of(10, 90), List.of(6, 92), List.of(13, 82))) {
            var d = SurveyFixtures.parallelApproaches();
            var stock = d.map.rails.get(3);
            d.map = new SurveyRails(d.map.rails, d.map.gates, positions.stream().map(n ->
                    new SurveyRails.Insulator(stock.point(n), UUID.randomUUID())).toList(), d.map.turns);
            d.stocks.clear();
            d = SurveyDraft.stock(d, stock.point(51)).commit(d, "I").document;
            var p = new InterlockingProject(List.of(d), new InterlockingProject.Edits());
            var zones = cn.kycraft.kuayue.interlocking.plan.SwitchZones.decompose(p.plan, d.id().toString());
            assertEquals(2, zones.size());
            assertEquals(List.of(0, 2), zones.stream().map(z -> z.points().size()).sorted().toList());
        }
    }

    @Test
    void exitSignalsAloneDivideTheThroatsEvenWhenTheStockCircuitExtendsPastThem() {
        for (var positions : List.of(List.<Integer>of(), List.of(10, 90), List.of(6, 92), List.of(10), List.of(90))) {
            var d = SurveyFixtures.parallelApproaches();
            var stock = d.map.rails.get(3);
            d.map = new SurveyRails(d.map.rails.stream().filter(r -> !r.edge().equals("detour")).toList(),
                    d.map.gates, positions.stream().map(n ->
                            new SurveyRails.Insulator(stock.point(n), UUID.randomUUID())).toList(), d.map.turns);
            d.stocks.clear();
            var draft = SurveyDraft.stock(d, stock.point(51));
            assertTrue(draft.complete());
            d = draft.commit(d, "I").document;
            var p = new InterlockingProject(List.of(d), new InterlockingProject.Edits());
            var zones = cn.kycraft.kuayue.interlocking.plan.SwitchZones.decompose(p.plan, d.id().toString());
            assertEquals(2, zones.size(), positions::toString);
            assertEquals(positions.size() + 1, p.plan.of(InterlockingPlan.Kind.TRACK).size());
            var board = cn.kycraft.kuayue.interlocking.plan.Td5Layout.generate(d, p.plan, Map.of(), Map.of(), null, Map.of());
            for (var label : List.of("总取消", "总人解"))
                assertEquals(2, board.elements().values().stream().filter(e -> e.name().contains(label)).count());
        }
    }
}
