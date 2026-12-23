package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.plan.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class RailwayProjectionTest {
    @Test
    void interlockingConsumesFactsWithoutDrawingOrPanelState() {
        var doc = SurveyFixtures.station();
        var snapshot = SurveySnapshots.capture(List.of(doc));
        var before = InterlockingPlan.fromRailway(snapshot, null);
        doc.selection.page = 9;
        doc.selection.filter = UUID.randomUUID();
        var after = InterlockingPlan.build(List.of(doc), null);
        assertEquals(before.devices, after.devices);
        assertEquals(before.ways, after.ways);
        assertEquals(before.warnings, after.warnings);
        doc.map = new SurveyRails(List.of(), List.of(), Set.of());
        assertEquals(before.devices, InterlockingPlan.fromRailway(snapshot, null).devices);
    }
}
