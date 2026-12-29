package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjData.LineDirection.*;
import static cn.kycraft.kuayue.interlocking.survey.LkjSurveyImportTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.LkjRuntime;
import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import org.junit.jupiter.api.Test;

public class LkjReverseJourneyTest {
    /** A compiled-data fixture shared with the workspace and duty-card tests. */
    public static Project fixture() {
        return fixture(papers());
    }

    private static Project fixture(List<SurveyDocument> docs) {
        for (var d : docs) {
            var gates = new ArrayList<>(d.map.gates);
            for (var rail : d.map.rails) {
                boolean forward = rail.edge().equals("up");
                gates.add(new SurveyRails.Gate(rail.point(rail.lo() + (forward ? 100 : 10)), forward,
                        SurveyRails.SignalKind.EXIT, UUID.randomUUID(), "反出" + d.name));
                gates.add(new SurveyRails.Gate(rail.point(rail.lo() + 55), forward,
                        SurveyRails.SignalKind.BLOCK, UUID.randomUUID(), "反通" + d.name));
            }
            d.map = new SurveyRails(d.map.rails, gates, d.map.turns);
        }
        var originals = docs.stream().map(SurveyDocument::copy).toList();
        var p = append(Project.empty("双线"), docs);
        assertEquals(originals, docs);
        assertEquals(List.of(1, 2), p.journeys().stream().map(Journey::number).toList());
        for (var r : p.routes())
            p = LkjProjectEdits.edit(p, r.id(), LkjProjectEdits.Kind.LIMIT, -1,
                    Map.of("from", "0", "to", Double.toString(r.length()), "kmh", r.number() == 1 ? "100" : "60"));
        return LkjProjectEdits.renumber(p, p.journeys().getFirst().id(), "11", "12");
    }

    @Test
    void handWrittenJourneySkipsUsedAdjacentNumbersAndSupportsAnEmptyReverse() {
        var p = fixture();
        var manual = LkjProjectEdits.edit(p, null, LkjProjectEdits.Kind.ROUTE, -1,
                Map.of("number", "10", "name", "手编", "length", "300", "direction", "FORWARD"));
        var base = manual.journeys().get(2);
        var pair = manual.reverseOf(base.id()).orElseThrow();
        assertEquals(13, pair.number());
        assertEquals(UP, manual.route(pair.upRouteId()).orElseThrow().lineDirection());
        assertEquals(DOWN, manual.route(base.downRouteId()).orElseThrow().lineDirection());
        var off = LkjProjectEdits.renumber(manual, base.id(), "10", "");
        assertTrue(LkjCompileScope.prepare(off).route(pair.upRouteId()).isEmpty());
        assertEquals(p.journeys(), off.journeys().subList(0, 2));
    }

    @Test
    void compileAndRunOppositePhysicalTrackWithItsOwnExitsAndSignals() throws Exception {
        var p = fixture();
        var loaded = LkjDataCodec.load(LkjDataCodec.compile(p));
        assertTrue(loaded.valid(), () -> loaded.issues().toString());
        var data = loaded.data();
        for (var direction : LineDirection.values()) {
            var normal = data.route(11, direction.opposite()).orElseThrow();
            var reverse = data.route(12, direction).orElseThrow();
            assertTrue(data.reverse(reverse));
            assertFalse(data.reverse(normal));
            assertEquals(normal.lineId(), reverse.lineId());
            assertEquals(normal.startStationId(), reverse.endStationId());
            assertEquals(normal.length(), reverse.length());
            assertEquals(60, reverse.limits().getFirst().kmh());
            assertEquals(100, normal.limits().getFirst().kmh());
            for (double at : List.of(0d, 25d, 80d, reverse.length()))
                assertEquals(normal.kilometre(normal.length() - at), reverse.kilometre(at), 1e-8);
            var start = data.stations().stream().filter(s -> s.id().equals(reverse.startStationId()))
                    .findFirst().orElseThrow();
            var rt = new LkjRuntime(data);
            assertTrue(rt.configure(11, start.number(), 60, direction).accepted());
            assertTrue(rt.start(0, 0).accepted());
            assertTrue(rt.configure(12, start.number(), 60, direction).accepted());
            assertFalse(rt.positioned());
            assertTrue(rt.start(5, 0).accepted());
            assertEquals(direction == UP ? 90 : 100, rt.position());
            assertEquals(4, rt.signals().size());
            assertTrue(rt.signals().stream().allMatch(s -> s.number().startsWith("反")));
        }
    }

    @Test
    void clearingReverseIsReversibleButNotExported() throws Exception {
        var p = fixture();
        var normal = p.journeys().getFirst();
        var pair = p.reverseOf(normal.id()).orElseThrow();
        var off = LkjProjectEdits.renumber(p, normal.id(), "11", "");
        var reopened = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(off));
        assertEquals(off, reopened);
        assertTrue(reopened.reverseOf(normal.id()).orElseThrow().inactive());
        var data = LkjDataCodec.load(LkjDataCodec.compile(reopened)).data();
        assertEquals(1, data.journeys().size());
        assertEquals(2, data.routes().size());
        assertTrue(data.route(12, UP).isEmpty());
        assertTrue(data.route(0, DOWN).isEmpty());
        assertTrue(data.route(11, UP).isPresent());
        var restored = LkjProjectEdits.renumber(reopened, normal.id(), "15", "33");
        var enabled = LkjDataCodec.load(LkjDataCodec.compile(restored)).data();
        var same = enabled.route(33, UP).orElseThrow();
        assertEquals(pair.upRouteId(), same.id());
        assertEquals(60, same.limits().getFirst().kmh());
        assertTrue(enabled.route(12, UP).isEmpty());
        assertEquals(15, enabled.route(15, DOWN).orElseThrow().number());
    }

    @Test
    void clearingANumberNeverRedirectsConnectionsToAnotherJourneyReusingIt() throws Exception {
        var p = fixture();
        var normal = p.journeys().getFirst();
        var reverse = p.reverseOf(normal.id()).orElseThrow();
        var source = p.route(normal.downRouteId()).orElseThrow();
        var signals = source.signals().stream().filter(s -> s.direction() == Direction.FORWARD).toList();
        p = LkjProjectEdits.edit(p, source.id(), LkjProjectEdits.Kind.CONNECTION, -1,
                Map.of("previousSignal", signals.getFirst().id().toString(),
                        "switchSignal", signals.getLast().id().toString(),
                        "kind", "SIDING", "defaultNumber", "1"));
        p = LkjProjectEdits.edit(p, source.id(), LkjProjectEdits.Kind.CHOICE, -1,
                Map.of("connection", "1", "number", "1", "name", "去反向",
                        "route", reverse.downRouteId().toString(), "entryAt", "0", "direction", "FORWARD"));
        assertTrue(LkjDataCodec.load(LkjDataCodec.compile(p)).valid());
        var off = LkjProjectEdits.renumber(p, normal.id(), "12", "");
        assertTrue(LkjBranches.targetRoute(off, 0, DOWN).isEmpty());
        var failure = assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.compile(off));
        assertTrue(failure.getMessage().contains("可选径路未包含在输出中"));
        var changed = LkjProjectEdits.renumber(off, normal.id(), "12", "55");
        var data = LkjDataCodec.load(LkjDataCodec.compile(changed)).data();
        var choice = data.route(12, DOWN).orElseThrow().connections().getFirst().choices().getFirst();
        assertEquals(data.route(55, DOWN).orElseThrow().id(), choice.routeId());
    }

    @Test
    void renumberBothDirectionsAsOneOperationAndRejectCollisions() {
        var p = append(fixture(), papers());
        var base = p.journeys().getFirst().id();
        assertEquals(List.of(11, 12, 13, 14), p.journeys().stream().map(Journey::number).toList());
        for (var value : List.of("11", "13", "14", "0", "-1", "abc", "100000000"))
            assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.renumber(p, base, "11", value));
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.renumber(p, base, "", "12"));
        var swap = LkjProjectEdits.renumber(p, base, "12", "11");
        for (var r : swap.routes())
            assertEquals(swap.journeyFor(r.id()).orElseThrow().number(), r.number());
        assertEquals(12, swap.journey(base).orElseThrow().number());
        assertEquals(11, swap.reverseOf(base).orElseThrow().number());
    }

    @Test
    void refreshBothDirectionsPreservesAnEmptyNumberAndOnlyTheEditedRecords() throws Exception {
        var docs = papers();
        var p = fixture(docs);
        var normal = p.journeys().getFirst();
        var pair = p.reverseOf(normal.id()).orElseThrow();
        var reverse = p.route(pair.upRouteId()).orElseThrow();
        var block = reverse.signals().stream().filter(s -> s.number().equals("反通甲")).findFirst().orElseThrow();
        p = LkjProjectEdits.edit(p, reverse.id(), LkjProjectEdits.Kind.SIGNAL, reverse.signals().indexOf(block),
                Map.of("number", "手编", "at", Double.toString(block.at()),
                        "kind", "BLOCK", "direction", block.direction().name(), "station", ""));
        p = LkjProjectEdits.renumber(p, normal.id(), "11", "");
        p = append(p, docs);
        var other = p.journeys().get(2);
        var otherDown = p.route(other.downRouteId()).orElseThrow();
        var original = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(p));
        assertEquals(p, original);
        for (var d : docs) {
            var gates = d.map.gates.stream().map(g -> new SurveyRails.Gate(
                    g.point(), g.forward(), g.kind(), g.id(), "新" + g.number())).toList();
            d.map = new SurveyRails(d.map.rails, gates, d.map.turns);
        }
        var fresh = refresh(original, docs, normal.id());
        assertEquals(original.journeys(), fresh.journeys());
        assertEquals(original.routes().size(), fresh.routes().size());
        assertEquals(otherDown, fresh.route(otherDown.id()).orElseThrow());
        assertTrue(fresh.reverseOf(normal.id()).orElseThrow().inactive());
        var current = fresh.route(reverse.id()).orElseThrow();
        assertEquals(60, current.limits().getFirst().kmh());
        assertTrue(current.signals().stream().anyMatch(s -> s.number().equals("手编")));
        assertTrue(current.signals().stream().anyMatch(s -> s.number().equals("新反通乙")));
        assertTrue(fresh.route(normal.downRouteId()).orElseThrow().signals().stream()
                .anyMatch(s -> s.number().equals("新反通甲")));
        assertThrows(IllegalArgumentException.class, () -> refresh(original, papers(), normal.id()));
    }

    private static Project refresh(Project p, List<SurveyDocument> docs, UUID normal) {
        var options = LkjSurveyImport.options(docs);
        var up = options.stream().filter(o -> o.direction() == UP).findFirst().orElseThrow();
        var down = options.stream().filter(o -> o.direction() == DOWN).findFirst().orElseThrow();
        return LkjSurveyImport.refresh(reviewed(p, docs), up.id(), down.id(), normal);
    }

    @Test
    void twoMainPathsOnTheSameCardRetainAllReverseStockPathsAcrossRefresh() throws Exception {
        var docs = LkjStockImportTest.papers(80);
        for (var d : docs) {
            var side = d.map.rails.get(2);
            var up = d.routes.getLast();
            var legs = new ArrayList<>(up.adopted.path);
            legs.set(1, new SurveyRails.Leg(side.edge(), side.hi(), side.lo()));
            up.adopted.path = legs;
            up.centres.clear();
            up.centres.add(new SurveyDocument.Located(side.point(40)));
        }
        var p = append(Project.empty("同卡异线"), docs);
        var normal = p.journeys().getFirst();
        var reverse = p.reverseOf(normal.id()).orElseThrow();
        assertEquals(12, p.routes().size());
        for (var direction : LineDirection.values()) {
            var source = p.route(normal.routeId(direction.opposite())).orElseThrow();
            var target = p.route(reverse.routeId(direction)).orElseThrow();
            assertEquals(direction == UP ? 280 : 240, target.length());
            assertEquals(source.length(), target.length());
            assertEquals(4, target.tracks().size());
            for (var track : target.tracks()) {
                var path = p.route(track.pathRouteId()).orElseThrow();
                assertEquals(reverse.id(), path.journeyId());
                assertEquals(direction, path.lineDirection());
                assertNotNull(track.exitSignalId());
                assertEquals(track.mainLine() ? target.length() : 260, path.length());
            }
        }
        var changed = refresh(p, docs, normal.id());
        assertEquals(p.routes().stream().map(Route::id).toList(),
                changed.routes().stream().map(Route::id).toList());
        for (var r : changed.routes())
            changed = LkjProjectEdits.edit(changed, r.id(), LkjProjectEdits.Kind.LIMIT, -1,
                    Map.of("from", "0", "to", Double.toString(r.length()), "kmh", "80"));
        var loaded = LkjDataCodec.load(LkjDataCodec.compile(changed));
        assertTrue(loaded.valid(), () -> loaded.issues().toString());
        assertEquals(12, loaded.data().routes().size());
        var rt = new LkjRuntime(loaded.data());
        var start = changed.stations().stream().filter(s -> s.id().equals(docs.getLast().stationId()))
                .findFirst().orElseThrow();
        assertTrue(rt.configure(reverse.number(), start.number(), 10, UP).accepted());
        assertTrue(rt.start(0, 20).accepted());
        for (int tick = 1; tick <= 38; tick++) rt.speed(tick, 20);
        double position = rt.position();
        assertTrue(rt.choose(ChoiceKind.SIDING, 3).accepted());
        assertEquals(position, rt.position());
        var blank = LkjProjectEdits.renumber(changed, normal.id(), "7", "");
        var off = LkjDataCodec.load(LkjDataCodec.compile(blank)).data();
        assertEquals(6, off.routes().size());
        assertTrue(off.routes().stream().allMatch(r -> r.journeyId().equals(normal.id()) && r.number() == 7));
    }

    @Test
    void deletingOnePhysicalLineAlsoCleansItsUnnumberedReverseButRetainsTheOtherLine() {
        var p = fixture();
        var normal = p.journeys().getFirst();
        var pair = p.reverseOf(normal.id()).orElseThrow();
        p = LkjProjectEdits.renumber(p, normal.id(), "11", "");
        for (var id : List.of(normal.upRouteId(), normal.downRouteId())) {
            p = LkjProjectEdits.delete(p, id, LkjProjectEdits.Kind.ROUTE,
                    p.routes().indexOf(p.route(id).orElseThrow()));
            if (id.equals(normal.upRouteId())) {
                assertTrue(p.route(pair.downRouteId()).isEmpty());
                assertTrue(p.route(pair.upRouteId()).isPresent());
                assertTrue(p.route(normal.downRouteId()).isPresent());
            }
        }
        assertTrue(p.routes().isEmpty());
        assertTrue(p.journeys().isEmpty());
    }

    @Test
    void gradeAndCurveUsePhysicalTrackInTheOppositeSense() {
        var docs = papers();
        var d = docs.getFirst();
        var rail = d.map.rails.getFirst();
        var bent = new SurveyRails.Rail(rail.edge(), rail.a(), rail.b(), rail.lo(), rail.hi(),
                List.of(rail.shape().getFirst(), new Vec3(50, 1, 2), rail.shape().getLast()));
        d.map = new SurveyRails(List.of(bent, d.map.rails.getLast()), d.map.gates, d.map.turns);
        var p = fixture(docs);
        var down = p.route(p.journeys().getFirst().downRouteId()).orElseThrow();
        var up = p.route(p.journeys().getLast().upRouteId()).orElseThrow();
        assertFalse(down.grades().isEmpty());
        assertEquals(down.grades().size(), up.grades().size());
        for (int i = 0; i < up.grades().size(); i++) {
            var a = down.grades().reversed().get(i);
            var b = up.grades().get(i);
            assertEquals(down.length() - a.to(), b.from(), 1e-6);
            assertEquals(down.length() - a.from(), b.to(), 1e-6);
            assertEquals(-a.perMille(), b.perMille(), 1e-6);
        }
        var a = down.curves().getFirst();
        var b = up.curves().getLast();
        assertEquals(a.radius(), b.radius(), 1e-6);
        assertNotEquals(a.right(), b.right());
        assertEquals(down.length() - a.to(), b.from(), 1e-6);
        assertEquals(down.length() - a.from(), b.to(), 1e-6);
    }
}
