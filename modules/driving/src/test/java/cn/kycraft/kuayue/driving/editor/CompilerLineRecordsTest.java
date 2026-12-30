package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.editor.CompilerLineRecords.*;
import static cn.kycraft.kuayue.driving.editor.CompilerLineRecords.Tool.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.*;
import cn.kycraft.kuayue.driving.survey.LkjLineMap.Vertex;
import cn.kycraft.kuayue.interlocking.survey.LkjJunctionPapers;
import cn.kycraft.kuayue.interlocking.survey.SurveyFixtures;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;

class CompilerLineRecordsTest {
    private static Project example() {
        var p = Project.empty("绘图").withLibrary(SurveyFixtures.papers(true).stream()
                .map(LkjSurveyData.Drawing::new).toList());
        return LkjJourneyPlan.append(p, LkjJourneyPlan.complete(p).subList(0, 1));
    }

    @Test
    void selectingARecordOnTheTableAndMovingItPreservesItsIdAndFields() {
        var p = example();
        var id = p.journeys().getFirst().upRouteId();
        var draft = draft(p.route(id).orElseThrow(), SIGNAL, null, List.of(35.25), null);
        var fields = LkjRecordSchema.displayFields(draft.kind(), draft.values());
        fields.put("number", "TY");
        fields.put("automatic", "true");
        p = LkjProjectEdits.edit(p, id, draft.kind(), -1, fields);
        var route = p.route(id).orElseThrow();
        var graph = LkjLineMap.view(p.withLibrary(List.of()), id);
        var rows = CompilerRows.ordered(p, id, null);
        var record = marks(route, rows).stream().filter(m -> "TY".equals(m.label())).findFirst().orElseThrow();
        var point = LkjLineMap.point(graph.lines().get(id), record.from());
        assertEquals(p.survey().path(id).orElseThrow().pointAt(35.25).orElseThrow().point().xyz(), point);
        var signal = route.signals().get(record.row().index());
        var next = draft(route, moveTool(record.row()), record.row(), List.of(23.5), null);
        var edited = LkjProjectEdits.edit(p, id, next.kind(), next.index(),
                LkjRecordSchema.displayFields(next.kind(), next.values()));
        var moved = edited.route(id).orElseThrow().signals().stream()
                .filter(s -> s.id().equals(signal.id())).findFirst().orElseThrow();
        assertEquals("TY", moved.number());
        assertEquals(23.5, moved.at());
        var revised = edited.route(id).orElseThrow();
        var correction = draft(revised, CORRECTION, null, List.of(), moved.id());
        assertEquals(0, correction.index());
        assertEquals(List.of(moved.id().toString(), "true"), correction.values());
        assertEquals(23.5, revised.corrections().getFirst().at());
        assertEquals(23.5, marks(revised, List.of(correction)).getFirst().from());
    }

    @Test
    void lineToolsUseThePropertySchemaAndPreserveTheDirectedRailAxis() {
        var p = example();
        for (var r : p.routes()) {
            var chart = LkjLineMap.view(p, r.id());
            var vertices = chart.lines().get(r.id());
            var path = p.survey().path(r.id()).orElseThrow();
            for (double at : List.of(0d, 1d, 40d, 55.5, 78d, r.length() - 3.4, r.length())) {
                var expected = path.pointAt(at).orElseThrow().point().xyz();
                var drawn = LkjLineMap.point(vertices, at);
                assertEquals(0, expected.distanceTo(drawn), 1e-7);
                var hits = LkjLineMap.pick(chart.lines(), Vec3::x, Vec3::z, drawn.x, drawn.z, 3);
                assertTrue(hits.stream().anyMatch(h -> h.path().equals(r.id()) && Math.abs(h.at() - at) < 1e-6));
            }
            for (var tool : List.of(TRACK, GRADE, LIMIT, CURVE, MILEAGE, BRIDGE, TUNNEL, NEUTRAL)) {
                var row = draft(r, tool, null, List.of(110d, 26d, 50d, 98.25), null);
                var values = LkjRecordSchema.displayFields(row.kind(), row.values());
                assertEquals("26", values.get("from"));
                assertEquals("110", values.get("to"));
                if (tool == NEUTRAL) assertEquals("50 98.25", values.get("markers"));
                if (tool == BRIDGE || tool == TUNNEL) assertEquals(tool.name(), values.get("kind"));
            }
            var point = draft(r, CROSSING, null, List.of(104d), null);
            assertEquals(List.of("104", "104"), point.values().subList(2, 4));
            var id = r.signals().getFirst().id();
            var correction = draft(r, CORRECTION, null, List.of(), id);
            assertEquals(id.toString(), correction.values().getFirst());
            assertEquals(List.of(id.toString(), "false"), correction.values());
            assertNull(moveTool(correction));
        }
    }

    @Test
    void stockMarksUseTheirActualPathAndContainOnlyTheTraversedRange() {
        var sheets = LkjJunctionPapers.junction(true, true);
        var p = Project.empty("股道").withLibrary(sheets.stream().map(LkjSurveyData.Drawing::new).toList());
        var proposals = LkjJourneyPlan.complete(p);
        var linked = LkjJourneyPlan.append(p, proposals);
        var g = linked.routes().stream().filter(r -> r.startStationId().equals(sheets.get(1).stationId())
                && r.endStationId().equals(sheets.getLast().stationId())).findFirst().orElseThrow();
        var mark = marks(g, CompilerRows.ordered(linked, g.id(), null)).stream()
                .filter(m -> m.row().kind() == LkjProjectEdits.Kind.TRACK).findFirst().orElseThrow();
        assertEquals(g.id(), mark.path());
        assertEquals(0, mark.from());
        assertEquals(50, mark.to());
    }

    @Test
    void repeatedVisitsRemainSelectableButAdjacentVerticesAreDeduplicated() {
        var path = List.of(new Vertex(Vec3.ZERO, 0), new Vertex(new Vec3(25, 1, 0), 30),
                new Vertex(new Vec3(50, 2, 0), 60), new Vertex(Vec3.ZERO, 120));
        var hits = LkjLineMap.pick(Map.of(UUID.randomUUID(), path), Vec3::x, Vec3::z, 25, 0, 2);
        assertEquals(List.of(30d, 90d), hits.stream().map(LkjLineMap.Hit::at).toList());
    }
}
