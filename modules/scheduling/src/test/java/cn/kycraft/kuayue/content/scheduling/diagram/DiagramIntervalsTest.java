package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainPlannerTest.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;

class DiagramIntervalsTest {
    @Test
    void intervalAndStopTimesKeepIndividualRailwaySeconds() {
        var standard = new Standard(new Interval(721), new Interval(7), new Interval(13));
        var stops =
                List.of(
                        THROUGH.getFirst(),
                        new Stop(1, 0, new Interval(1), standard),
                        new Stop(2, 0, new Interval(0), standard));
        var a = train("A", 0, stops);
        var b = train("B", 0, stops);
        var gaps = new Rules(120, new Interval(37), new Interval(38), new Interval(1));
        var job = new Job("2026-12-31", gaps, List.of(a, b));
        var r = TrainPlanner.plan("test", line(), job);
        var runs = r.runs();
        var calls = runs.getFirst().calls();
        assertEquals(741, calls.get(1).arrival());
        assertEquals(742, calls.get(1).departure());
        assertEquals(1483, calls.getLast().arrival());
        assertEquals(calls, runs.getLast().calls());
        assertTrue(
                r.conflicts().stream()
                        .anyMatch(
                                c ->
                                        c.kind() == Conflict.Kind.ARRIVAL
                                                && c.required() == 38
                                                && c.actual() == 0));
    }

    @Test
    void oldInputsInRealSecondsAndNewOnesRoundTripWithoutRescaling() {
        var job =
                new Job(
                        "2026-12-31",
                        RULES,
                        List.of(
                                train(
                                        "A",
                                        0,
                                        List.of(
                                                THROUGH.getFirst(),
                                                new Stop(1, 0, 120, new Standard(105, 16, 50)),
                                                THROUGH.getLast()))));
        var result = TrainPlanner.plan("test", line(), job);
        var w =
                new DiagramFile.Workspace(
                        "test", List.of(result.routes().getFirst().line()), result, "");
        var json = new String(DiagramFile.encode(w), java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(json.contains("\"opposing\""));
        assertFalse(json.contains("\"shared\""));
        // A previous worksheet stored both inferred sharing and a fourth minimum interval.
        json =
                json.replace("\"downMetres\":", "\"shared\":true,\"downMetres\":")
                        .replace("\"platform\":", "\"opposing\":60,\"platform\":");
        for (int value : List.of(0, 15, 16, 30, 50, 60, 90, 105, 120)) {
            json =
                    json.replace(
                            "{\"railwaySeconds\":" + (value * 72) + "}", Integer.toString(value));
        }
        assertFalse(json.contains("railwaySeconds"));
        var original = DiagramFile.decode(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(
                8640,
                original.saved().job().trains().getFirst().stops().get(1).dwell().railwaySeconds());
        assertEquals(w, original);
        assertEquals(w, DiagramFile.decode(DiagramFile.encode(original)));
    }
}
