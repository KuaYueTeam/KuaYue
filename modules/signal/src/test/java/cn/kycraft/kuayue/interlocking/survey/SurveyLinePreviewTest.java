package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyFixtures.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;

class SurveyLinePreviewTest {
    /** Two independent choices. The second has an alternative terminus. */
    private static StationSheet junction() {
        var d = parallelApproaches();
        var rails = new ArrayList<>(d.map.rails);
        var tail = rails.removeLast();
        var left = rail("left", 0, 20, tail.a(), "l", 150, 170);
        var right = rail("right", 0, 20, tail.a(), "r", 150, 170);
        rails.addAll(List.of(left, right));
        var gates = new ArrayList<>(d.map.gates);
        gates.removeLast();
        gates.add(gate(left, 20, false, SignalKind.ENTRY));
        gates.add(gate(right, 20, false, SignalKind.ENTRY));
        var turns = new HashSet<>(d.map.turns);
        turns.addAll(List.of("stock+>left+", "stock+>right+", "left->stock-", "right->stock-"));
        d.map = new SurveyRails(rails, gates, turns);
        return new StationSheet(d);
    }

    @Test
    void dragClickAndEndpointFirstResolveIdenticalPhysicalChoices() {
        var sheet = junction();
        var m = sheet.map();
        var start = m.pointAt("in", 0);
        var end = m.pointAt("right", 20);
        var drag = new SurveyLinePreview(sheet, start);
        assertEquals(2, drag.arms().size());
        assertEquals(20, length(drag.path()), EPS);
        assertTrue(drag.drag(m.pointAt("detour", 4)));
        assertEquals(2, drag.arms().size());
        assertEquals(170, length(drag.path()), EPS);
        assertTrue(drag.drag(m.pointAt("right", 2)));
        assertTrue(drag.complete());
        assertEquals(end, drag.tip());

        var click = new SurveyLinePreview(sheet, start);
        click.finish(end);
        assertEquals(2, click.arms().size());
        assertFalse(click.complete());
        click.choose(click.arms().getFirst().getFirst().edge().equals("detour") ? 0 : 1);
        assertEquals(drag.path(), click.path());
        assertEquals(drag.choices(), click.choices());
        assertTrue(click.undo());
        assertEquals(end, click.target());
        assertEquals(20, length(click.path()), EPS);
        assertTrue(click.drag(m.pointAt("detour", 3)));
        var replay = SurveyLinePreview.replay(sheet, start, click.choices(), end);
        assertEquals(drag.path(), replay.path());
        var saved = replay.adopt(sheet.selectedService(), null);
        sheet.revalidate(m);
        assertFalse(saved.pending());
        assertEquals(190, length(saved.path()), EPS);
    }

    @Test
    void targetFiltersTheCanvasAndUndoRestoresOnlyThePreviousChoices() {
        var sheet = junction();
        var map = sheet.map();
        var line = new SurveyLinePreview(sheet, map.pointAt("in", 0));
        var other = map.pointAt("left", 10);
        var detour = map.pointAt("detour", 5);
        var straight = map.pointAt("straight", 5);
        assertTrue(line.visible(other));
        line.finish(map.pointAt("right", 20));
        assertFalse(line.visible(other));
        assertTrue(line.visible(straight));
        assertTrue(line.visible(detour));
        assertTrue(line.clip(List.of(new Leg("left", 0, 20))).isEmpty());
        assertTrue(line.drag(detour));
        assertFalse(line.visible(straight));
        assertTrue(line.visible(detour));
        assertTrue(line.undo());
        assertTrue(line.visible(straight));
        assertFalse(line.visible(other));
        assertTrue(line.undo());
        assertTrue(line.visible(other));
        assertTrue(line.drag(detour));
        assertTrue(line.drag(map.pointAt("right", 7)));
        line.finish(line.tip());
        assertFalse(line.visible(other));
        assertTrue(line.undo());
        assertEquals(2, line.arms().size());
    }

    @Test
    void retractThroughTwoSwitchesThenContinueWithoutReleasing() {
        var sheet = junction();
        var map = sheet.map();
        var stroke = new SurveyLinePreview(sheet, map.pointAt("in", 0));
        assertTrue(stroke.drag(map.pointAt("straight", 12)));
        assertTrue(stroke.drag(map.pointAt("left", 10)));
        assertTrue(stroke.drag(map.pointAt("stock", 80)));
        assertEquals(150, length(stroke.path()), EPS);
        assertTrue(stroke.drag(map.pointAt("in", 17)));
        assertEquals(20, length(stroke.path()), EPS);
        assertFalse(stroke.undo());
        assertTrue(stroke.drag(map.pointAt("detour", 12)));
        assertTrue(stroke.drag(map.pointAt("right", 8)));
        assertEquals(190, length(stroke.path()), EPS);
        assertTrue(stroke.undo());
        assertEquals(170, length(stroke.path()), EPS);
        assertTrue(stroke.undo());
        assertEquals(20, length(stroke.path()), EPS);
        assertTrue(sheet.document.routes.isEmpty());
    }

    @Test
    void parallelRailsRequireSeparateCentrePicksEvenAtTheSameCrossSection() {
        var a = rail("I", 0, 100, "a", "b", 0, 100);
        var b = new Rail("II", "c", "d", 0, 100, List.of(new Vec3(0, 0, 5), new Vec3(100, 0, 5)));
        var d = document(UUID.randomUUID());
        d.station = UUID.randomUUID();
        d.selection.line = d.lines.getFirst().id();
        d.map = new SurveyRails(List.of(a, b), List.of(
                gate(a, 0, true, SignalKind.ENTRY), gate(a, 100, false, SignalKind.ENTRY),
                gate(b, 0, true, SignalKind.ENTRY), gate(b, 100, false, SignalKind.ENTRY)), Set.of());
        var sheet = new StationSheet(d);
        sheet.annotate(StationSheet.Mark.CENTRE, a.point(50), "一场", Vec3.ZERO, false);
        assertEquals("一场", sheet.endpointName(a.point(50)));
        assertEquals("待核对", sheet.endpointName(b.point(50)));
        assertTrue(sheet.endpoint(a.point(50)));
        assertFalse(sheet.endpoint(b.point(50)));
        assertThrows(IllegalArgumentException.class, () -> new SurveyLinePreview(sheet, b.point(50)));
        var stroke = new SurveyLinePreview(sheet, b.point(0));
        assertThrows(IllegalArgumentException.class, () -> stroke.finish(b.point(50)));
        assertTrue(sheet.document.centresOn(List.of(new Leg("II", 100, 0))).isEmpty());
        assertTrue(sheet.document.centresOn(List.of(new Leg("I", 51, 100))).isEmpty());
        assertEquals(1, sheet.document.centresOn(List.of(new Leg("I", 100, 50))).size());

        sheet.annotate(StationSheet.Mark.CENTRE, b.point(50), "", Vec3.ZERO, false);
        stroke.finish(b.point(50));
        stroke.adopt(sheet.selectedService(), null);
        var saved = new StationSheet(SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(sheet.document)));
        saved.revalidate(d.map);
        assertEquals(2, saved.document.centres().size());
        assertEquals("一场", saved.endpointName(a.point(50)));
        assertEquals("站中心", saved.endpointName(b.point(50)));
        var route = SurveySnapshots.area(saved.document).routes().getFirst();
        assertEquals(1, route.centres().size());
        assertEquals(b.point(50), route.centres().getFirst().point());
        saved.centreAt(b.point(50)).orElseThrow().pending = true;
        assertFalse(saved.endpoint(b.point(50)));
        assertTrue(saved.document.centresOn(route.path()).isEmpty());
    }

    @Test
    void centreCanPrecedeRegistrationAndEndsWithoutCuttingTheStock() {
        var sheet = junction();
        var map = sheet.map();
        var mid = map.pointAt("stock", 45);
        sheet.activate(null);
        sheet.annotate(StationSheet.Mark.CENTRE, mid, "中心", Vec3.ZERO, false);
        assertEquals(1, sheet.document.centres().size());
        assertTrue(sheet.document.routes.isEmpty());
        var original = sheet.document.stocks();
        var start = map.pointAt("right", 20);
        var stroke = new SurveyLinePreview(sheet, start);
        stroke.finish(mid);
        assertTrue(stroke.complete());
        assertEquals(75, length(stroke.path()), EPS);
        assertEquals(mid, stroke.tip());
        assertFalse(stroke.visible(map.pointAt("stock", 44)));
        assertTrue(stroke.visible(mid));
        assertEquals(55, length(stroke.clip(List.of(new Leg("stock", 0, 100)))), EPS);
        assertEquals(original, sheet.document.stocks());
        assertTrue(stroke.undo());
        assertFalse(stroke.complete());
        var back = new SurveyLinePreview(sheet, mid);
        back.finish(start);
        assertEquals(75, length(back.path()), EPS);
        assertEquals(start, back.tip());
        assertTrue(back.complete());
        assertEquals(back.path(), SurveyLinePreview.replay(sheet, mid, back.choices(), start).path());
    }

    @Test
    void reversedSharedDoubleFailsBeforeSavingAndCanBeUndone() {
        var sheet = new StationSheet(parallelApproaches());
        var map = sheet.map();
        var west = map.pointAt("in", 0);
        var east = map.pointAt("out", 20);
        var first = new SurveyLinePreview(sheet, west);
        assertTrue(first.drag(map.pointAt("straight", 10)));
        var base = first.adopt(sheet.selectedService(), null);
        var other = java.util.UUID.randomUUID();
        sheet.document.lines.add(new SurveyDocument.Line(other, "乙线"));
        var second = new SurveyLinePreview(sheet, east);
        assertTrue(second.drag(map.pointAt("straight", 10)));
        assertTrue(second.failure(false, null).contains("绘制失败"));
        assertTrue(second.failure(false, null).contains("实测线"));
        assertTrue(second.failure(true, null).isEmpty());
        assertEquals(east, second.start);
        assertTrue(second.undo());
        assertFalse(second.complete());
        assertTrue(second.drag(map.pointAt("detour", 10)));
        var replay = SurveyLinePreview.replay(sheet, east, second.choices(), west);
        var before = sheet.snapshot();
        var error = assertThrows(IllegalArgumentException.class,
                () -> replay.adopt(new RouteService(other, false, 0), null));
        assertEquals(second.failure(false, null), error.getMessage());
        assertEquals(before, sheet.snapshot());
        assertEquals(170, length(base.path()), EPS);
        var allowed = new SurveyLinePreview(sheet, west);
        assertTrue(allowed.drag(map.pointAt("detour", 10)));
        assertEquals(190, length(allowed.adopt(new RouteService(other, false, 0), null).path()), EPS);
    }

    @Test
    void divisionCannotBecomeAHandPickedEndpoint() {
        var d = parallelApproaches();
        var cut = d.map.pointAt("stock", 55);
        d.map = new SurveyRails(d.map.rails, d.map.gates, List.of(), d.map.turns, Map.of(), List.of(cut));
        var sheet = new StationSheet(d);
        assertEquals("管界", sheet.endpointName(cut));
        assertThrows(IllegalArgumentException.class, () -> new SurveyLinePreview(sheet, cut));
        var stroke = new SurveyLinePreview(sheet, d.map.pointAt("in", 0));
        assertThrows(IllegalArgumentException.class, () -> stroke.finish(cut));
        assertTrue(stroke.drag(d.map.pointAt("straight", 4)));
        assertFalse(stroke.complete());
        assertTrue(stroke.blocked());
    }
}
