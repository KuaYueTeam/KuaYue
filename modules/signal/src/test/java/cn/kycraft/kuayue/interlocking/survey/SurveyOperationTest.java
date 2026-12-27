package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.RouteService.Direction.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyFixtures.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class SurveyOperationTest {
    @Test
    void repairTargetsBelongToTheSelectedObjectEvenWhenLabelsRepeat() {
        var doc = parallelApproaches();
        var route = new SurveyDocument.Route(new RouteService(doc.selection.line, DOWN, 0));
        route.adopted = new SurveyDocument.RoutePlan();
        var stock = doc.stocks.getFirst();
        stock.pending = true;
        var via = new SurveyDocument.Waypoint(stock.point);
        via.name = stock.name;
        via.stock = stock.id;
        via.pending = true;
        route.adopted.via.add(via);
        route.adopted.start = new SurveyDocument.Waypoint();
        route.adopted.start.pending = true;
        doc.routes.add(route);
        var directory = new SurveyDirectory(new SurveyEditorView(
                1, 2, doc, List.of(), null, null, "", "", List.of()));
        assertEquals(3, directory.repairs.size());
        assertEquals(3, directory.repairs.stream().map(SurveyDirectory.Repair::title).distinct().count());
        assertTrue(directory.repairs.stream().noneMatch(r -> r.title().contains(PaperNetwork.shortId(r.id()))));
        var start = directory.repairs.stream().filter(r -> r.id().equals(route.start().id)).findFirst().orElseThrow();
        assertTrue(directory.nextOnRoute(directory.repairs.getFirst()).isEmpty());
        var sheet = new StationSheet(doc);
        sheet.annotate(StationSheet.Mark.REBIND, stock.point, via.id.toString(), null, false);
        var updated = new SurveyDirectory(new SurveyEditorView(1, 3, sheet.document, List.of(), null, null, "", "", List.of()));
        var repaired = directory.repairs.stream().filter(r -> r.id().equals(via.id)).findFirst().orElseThrow();
        assertEquals(start.id(), updated.nextOnRoute(repaired).orElseThrow().id());
        assertTrue(sheet.document.stocks.getFirst().pending);
        assertFalse(sheet.document.routes.getFirst().via().getFirst().pending);
    }

    @Test
    void spatialOrderDoesNotMutateTheSurvey() {
        var doc = parallelApproaches();
        var first = doc.stocks.getFirst();
        var north = new SurveyDocument.Stock();
        north.point = new Point("north", 5, new net.minecraft.world.phys.Vec3(0, 0, -50));
        doc.stocks.add(north);
        assertSame(north, SurveyDirectory.orderedStocks(doc).getFirst());
        assertSame(first, doc.stocks.getFirst());
    }

    @Test
    void indexRetainsParentWhileFilteringAndReplacesSavedRouteWithLiveDraft() {
        var doc = parallelApproaches();
        var route = new SurveyDocument.Route(new RouteService(doc.selection.line, DOWN, 0));
        doc.routes.add(route);
        var original = doc.copy();
        var index = new SurveyDirectory(new SurveyEditorView(
                1, 1, doc, List.of(), null, null, "", "", List.of()));
        var lines = SurveyDirectory.Group.LINES;
        assertEquals(2, index.entries(lines, "实测线").size());
        assertSame(route, index.entries(lines, "下行").getLast().target());
        assertSame(doc.lines.getFirst(), index.entries(lines, "下行").getFirst().target());
        assertEquals(2, index.entries(SurveyDirectory.Group.GATES, "STOCK").size());
        var row = new SurveyEditorView.Row(route.id, doc.stocks.getFirst().id, route.service,
                List.of(), "X", "S", false, true);
        var drawing = new SurveyDirectory(new SurveyEditorView(
                1, 2, doc, List.of(row), null, route.id, "", "", List.of()));
        assertEquals(1, drawing.entries(lines, "").size());
        assertSame(row, drawing.entries(SurveyDirectory.Group.DRAW, "").getFirst().target());
        assertEquals(original, doc);
    }

    @Test
    void fieldAndDiagramShareDraftIncludingUndoAndSingleEndCorrection() {
        var d = parallelApproaches();
        var saved = d.copy();
        var op = new SurveyOperation();
        var row = op.begin(new StationSheet(d), d.stocks.getFirst().point, null);
        var p = d.map.pointAt("detour", 10);
        op.select(row, SurveyTarget.of(d.map, p).resolve(d.map));
        assertNotEquals("待选", row.end(true));
        assertEquals("待选", row.end(false));
        assertSame(row, op.undo(row));
        assertEquals(d.stocks.getFirst().path, row.path());
        op.select(row, p);
        op.select(row, d.map.pointAt("out", 12));
        var baseline = op.commit(d).document;
        assertEquals(saved, d);
        var reopen = new SurveyOperation();
        var edit = reopen.begin(new StationSheet(baseline), d.stocks.getFirst().point, null);
        var prior = edit.path();
        reopen.change(edit, "start");
        assertEquals(row.end(false), edit.end(false));
        assertEquals("待选", edit.end(true));
        reopen.select(edit, d.map.pointAt("straight", 11));
        assertTrue(edit.complete());
        assertNotEquals(prior, edit.path());
        reopen.undo(edit);
        reopen.undo(edit);
        assertEquals(prior, edit.path());
        assertEquals(prior, baseline.routes.getFirst().path());
    }

    @Test
    void branchLossOnlyReopensItsOwnThroat() {
        var d = parallelApproaches();
        var op = new SurveyOperation();
        var row = op.begin(new StationSheet(d), d.stocks.getFirst().point, null);
        op.select(row, d.map.pointAt("detour", 12));
        op.select(row, d.map.pointAt("out", 15));
        var end = row.end(false);
        var removed =
                new SurveyRails(
                        d.map.rails.stream().filter(r -> !r.edge().equals("detour")).toList(),
                        d.map.gates,
                        d.map.turns);
        var next = SurveyCapture.refresh(d, removed);
        assertTrue(op.rebase(row, next).contains("起端"));
        assertEquals(end, row.end(false));
        assertEquals("待选", row.end(true));
        assertTrue(row.path().stream().noneMatch(l -> l.edge().equals("straight")));
        assertThrows(IllegalArgumentException.class, () -> op.commit(next));
        op.select(row, next.map.pointAt("straight", 7));
        assertTrue(op.ready());
        assertEquals(170, length(op.commit(next).document.routes.getFirst().path()), EPS);
    }

    @Test
    void twoServicesAreVisibleAndCommitTogetherOrNotAtAll() {
        var d = parallelApproaches();
        var op = new SurveyOperation();
        var id = d.stocks.getFirst().id;
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        op.beginLine(
                                new StationSheet(d),
                                d.selection.line,
                                0,
                                Map.of(DOWN, id, UP, UUID.randomUUID())));
        assertTrue(op.rows().isEmpty());
        op.beginLine(new StationSheet(d), d.selection.line, 0, Map.of(DOWN, id, UP, id));
        for (var row : op.rows()) {
            assertThrows(IllegalArgumentException.class, () -> op.commit(d));
            boolean down = row.route.service.direction() == DOWN;
            var a = d.map.pointAt("straight", 12);
            var b = d.map.pointAt("out", 12);
            op.select(row, down ? a : b);
            op.select(row, down ? b : a);
        }
        var result = op.commit(d).document;
        assertTrue(d.routes.isEmpty());
        var edit = new SurveyOperation();
        var both = new java.util.LinkedHashMap<RouteService.Direction, UUID>();
        both.put(UP, id);
        both.put(DOWN, id);
        var active = edit.beginLine(new StationSheet(result), d.selection.line, 0, both);
        assertEquals(UP, active.route.service.direction());
        assertEquals(DOWN, edit.rows().iterator().next().route.service.direction());
        var replacement = UUID.randomUUID();
        var picks = SurveyLinePreview.of(result, d.selection.line, 0, Map.of(DOWN, replacement, UP, id));
        assertEquals(Map.of(new RouteService(d.selection.line, DOWN, 0), replacement), picks.changes());
        for (var saved : result.routes) assertEquals(saved.service.direction() == DOWN, picks.replaces(saved));
        assertTrue(SurveyLinePreview.of(result, d.selection.line, 0, Map.of(DOWN, id)).changes().isEmpty());
        assertEquals(1, SurveyLinePreview.of(result, d.selection.line, 1, Map.of(DOWN, id)).changes().size());
        var visible = StockPreview.of(result, d.selection.line, null, null, null, null);
        assertEquals(
                2,
                visible.paths().stream()
                        .filter(p -> p.role() == StockPreview.Role.MAINLINE)
                        .count());
        var concurrent = d.copy();
        concurrent.routes.add(result.routes.getLast());
        var before = concurrent.copy();
        assertThrows(IllegalArgumentException.class, () -> op.commit(concurrent));
        assertEquals(before, concurrent);
    }

    @Test
    void retrofitPreservesIdsNumbersAndPendingWorkButDoesNotMutateScan() throws Exception {
        var d = parallelApproaches();
        d.seed = d.map.pointAt("in", 8);
        d.extensions.add(d.map.pointAt("out", 8));
        var oldGate = d.map.gates.getFirst();
        d.map = SurveySignalNumbers.rename(d.map, oldGate.id(), "X");
        var file = SurveyDocumentCodec.encodeScan(List.of(d.freeze()), null);
        var row = SurveyDraft.mainline(d, d.stocks.getFirst().point);
        row.select(d.map.pointAt("detour", 3));
        var gates = new ArrayList<>(d.map.gates);
        var terminal = new Terminal(UUID.randomUUID(), oldGate.id(), null, false, "自定方向");
        gates.set(
                0,
                new Gate(
                        oldGate.point(), true, SignalKind.ENTRY, oldGate.id(), "", null, terminal));
        var physical = new SurveyRails(d.map.rails, gates, d.map.turns);
        var updated = SurveyCapture.refresh(d, physical);
        assertTrue(SurveyCapture.changes(d.map, updated.map).contains("X 新增端子箱"));
        assertEquals("", row.rebase(updated));
        assertEquals(1, row.steps());
        row.select(d.map.pointAt("out", 10));
        assertTrue(
                row.commit(updated, "").document.routes.getFirst().path().stream()
                        .anyMatch(l -> l.edge().equals("detour")));
        var sealed = SurveyScan.read(file).getFirst();
        assertTrue(sealed.sealed);
        assertEquals(d.extensions, sealed.extensions);
        assertNull(sealed.map.gates.getFirst().terminal());
        assertSame(sealed, SurveyCapture.refresh(sealed, physical));
        assertThrows(IllegalArgumentException.class, () -> row.commit(sealed, ""));
        assertEquals(d.id, updated.id);
        assertEquals(d.station, updated.station);
        gates.removeFirst();
        var openBoundary = new SurveyRails(d.map.rails, gates, d.map.turns);
        assertThrows(
                IllegalArgumentException.class, () -> SurveyCapture.refresh(updated, openBoundary));
    }

    @Test
    void targetRequiresAnActualPointOnTheSuppliedRail() {
        var m = parallelApproaches().map;
        for (double x : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY, 999}) {
            assertThrows(IllegalArgumentException.class, () -> new SurveyTarget(0, x).resolve(m));
        }
        assertThrows(IllegalArgumentException.class, () -> new SurveyTarget(-1, 0).resolve(m));
    }
}
