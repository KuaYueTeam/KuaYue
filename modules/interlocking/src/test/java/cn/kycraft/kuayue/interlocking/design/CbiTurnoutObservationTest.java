package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.StationTelemetry.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.TrackEnd;

import org.junit.jupiter.api.Test;

import java.util.*;

class CbiTurnoutObservationTest {
    private static PointSnapshot point(PointPosition pos, boolean inverted) {
        return new PointSnapshot("A", "p", "5号岔", Set.of("p"), pos, ON, OFF, OFF, true, inverted);
    }

    @Test
    void numberAndPhysicalTurnoutMappingSurviveTheWire() {
        assertEquals("5", CbiTrackDiagram.number("5号岔"));
        assertEquals("07", CbiTrackDiagram.number("07 号道岔"));
        assertEquals("甲5", CbiTrackDiagram.number("甲5"));
        var pos = point(PointPosition.REVERSE, true);
        var data =
                new StationTelemetrySnapshot(
                        List.of(), List.of(), List.of(pos), List.of(), List.of(), true, Set.of());
        var copy = CbiOperatorPackets.readTelemetry(CbiOperatorPackets.writeTelemetry(data));
        assertEquals(pos, copy.points().getFirst());
        var normal = new TrackEnd(false, Map.of("p", false));
        assertTrue(CbiTrackDiagram.connected(normal, "A", Map.of("p", pos)));
        assertFalse(CbiTrackDiagram.connected(normal, "B", Map.of("p", pos)));
        assertFalse(
                CbiTrackDiagram.connected(
                        normal, "A", Map.of("p", point(PointPosition.REVERSE, false))));
        for (var state : List.of(PointPosition.LOST, PointPosition.UNKNOWN))
            assertFalse(CbiTrackDiagram.connected(normal, "A", Map.of("p", point(state, false))));
    }

}
