package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.LkjRuntime;
import cn.kycraft.kuayue.driving.survey.*;
import cn.kycraft.kuayue.interlocking.survey.LkjJunctionPapers;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import java.util.*;
import org.junit.jupiter.api.Test;

class LkjBranchDiscoveryTest {
    private static Project library(List<SurveyDocument> docs) {
        return Project.empty("路网").withLibrary(docs.stream().map(LkjSurveyData.Drawing::new).toList());
    }

    private static Project create(Project p, SurveyDocument start, SurveyDocument end) {
        var options = LkjJourneyPlan.network(p).options();
        var down = options.stream().filter(o -> o.direction() == LineDirection.DOWN
                && o.startStationId().equals(start.stationId()) && o.endStationId().equals(end.stationId())).findFirst();
        var up = options.stream().filter(o -> o.direction() == LineDirection.UP
                && o.startStationId().equals(end.stationId()) && o.endStationId().equals(start.stationId())).findFirst();
        assertTrue(down.isPresent() && up.isPresent(), () -> options.toString());
        return LkjSurveyImport.append(p, up.get().id(), down.get().id(), "");
    }

    private static LkjBranchDiscovery.Review junction(boolean through, boolean stock) {
        var docs = LkjJunctionPapers.junction(through, stock);
        var a = create(library(docs), docs.getFirst(), docs.get(through ? 2 : 1));
        var both = create(a, docs.get(1), docs.getLast());
        assertEquals(3, both.journeys().size());
        return LkjBranchDiscovery.review(both, Set.of(both.journeys().getLast().id()), true);
    }

    private static Route main(Project p) {
        return p.route(p.journeys().getFirst().downRouteId()).orElseThrow();
    }

    private static Route target(Project p) {
        return p.route(p.journeys().getLast().downRouteId()).orElseThrow();
    }

    @Test
    void lastCommonBlockOwnsTheOnlyBranchAndTheEditorCanExchangeZeroAndOne() {
        var p = library(LkjJunctionPapers.interval());
        var choices = LkjJourneyPlan.complete(p);
        var first = choices.getFirst();
        var second = choices.stream().filter(v -> !v.equals(first) && v.pair().up().equals(first.pair().up()))
                .findFirst().orElseThrow();
        var both = LkjJourneyPlan.append(p, List.of(first, second));
        var changed = both.journeys().stream().filter(j -> !j.reverse()).toList().getLast().id();
        var turns = LkjBranchDiscovery.find(both, Set.of(changed), true);
        assertEquals(1, turns.size(), () -> both.journeys() + " " + main(both).signals());
        var turn = turns.getFirst();
        var connected = LkjBranchEdits.connect(both, turn.owner(), turn.exit(), turn.target(), 1);
        var connection = main(connected).connections().getFirst();
        assertEquals("65", main(both).signals().stream().filter(s -> s.id().equals(connection.switchSignalId()))
                .findFirst().orElseThrow().number());
        var value = connection.choices().getLast();
        var swapped = LkjProjectEdits.edit(connected, turn.owner(), LkjProjectEdits.Kind.CHOICE, 1, Map.of(
                "connection", "1", "number", "00", "name", value.name(), "route", value.routeId().toString(),
                "entryAt", String.valueOf(value.entryAt()), "direction", "FORWARD"));
        var updated = main(swapped).connections().getFirst();
        assertEquals(value.id(), updated.defaultChoiceId());
        assertEquals(turn.target(), updated.choices().getFirst().routeId());
        assertEquals(0, updated.choices().getFirst().number());
        assertEquals(turn.owner(), updated.choices().getLast().routeId());
        assertEquals(1, updated.choices().getLast().number());
        assertTrue(LkjBranchDiscovery.find(swapped, Set.of(changed), true).isEmpty());
    }

    @Test
    void aThroughAndSingleGStartingAtTheCentreRequireOnlyTheSharedDepartureSignal() throws Exception {
        var review = junction(true, false);
        assertEquals(1, review.turns().size(), review.turns().toString());
        var turn = review.turns().getFirst();
        var p = LkjBranchEdits.connect(review.project(), turn.owner(), turn.exit(), turn.target(), turn.number());
        assertEquals(0, target(p).stations().getFirst().at());
        assertTrue(target(p).signals().stream().noneMatch(s -> s.number().equals("A")));
        var connection = main(p).connections().getFirst();
        assertEquals(ChoiceKind.BRANCH, connection.kind());
        assertEquals(List.of(0,1), connection.choices().stream().map(Choice::number).toList());
        assertEquals(50, connection.choices().getLast().entryAt());
        assertEquals(target(p).id(), connection.choices().getLast().routeId());
        var rt = new LkjRuntime(compile(p));
        int start = p.stations().stream().filter(s -> main(p).startStationId().equals(s.id()))
                .findFirst().orElseThrow().number();
        assertTrue(rt.configure(1, start, 10, LineDirection.DOWN).accepted());
        assertTrue(rt.start(0, 20).accepted());
        for (int i = 1; i <= 50; i++) rt.speed(i, 20);
        assertTrue(rt.choose(ChoiceKind.BRANCH, 1).accepted(), () -> rt.position() + " " + rt.permissions());
        assertEquals(0.052, rt.kilometreAt(177), 1e-9);
        assertTrue(rt.choose(ChoiceKind.BRANCH, 0).accepted());
        assertEquals(10.177, rt.kilometreAt(177), 1e-9);
    }

    @Test
    void stationOriginUsesOnlyThePartOfTheStockBeyondItsCentre() {
        var review = junction(true, true);
        var g = target(review.project());
        var stock = g.tracks().getFirst();
        assertTrue(stock.mainLine());
        assertNull(stock.entrySignalId());
        assertNotNull(stock.exitSignalId());
        assertEquals(0, stock.from());
        assertEquals(50, stock.to());
        var issues = LkjValidator.check(review.project()).stream().filter(i ->
                i.location().contains(g.id().toString()) && i.location().contains("股道")).toList();
        assertTrue(issues.isEmpty(), issues.toString());
    }

    private static LoadedData compile(Project p) throws Exception {
        for (var r : p.routes()) {
            p = LkjProjectEdits.edit(p, r.id(), LkjProjectEdits.Kind.LIMIT, -1,
                    Map.of("from", "0", "to", Double.toString(r.length()), "kmh", "80"));
        }
        var result = LkjDataCodec.load(LkjDataCodec.compile(p));
        assertTrue(result.valid(), () -> result.issues().toString());
        return result.data();
    }

    @Test
    void repeatedRefreshKeepsTheTransferAndDoesNotConsumeTheOtherJourneysDrawing() throws Exception {
        var original = junction(false, false).project();
        var normal = original.journeys().getFirst().id();
        var target = original.journeys().getLast().id();
        var p = original;
        for (var id : List.of(target, normal)) {
            var pair = LkjJourneyPlan.network(p).plan().adopted().get(id);
            var next = LkjSurveyImport.refresh(p, pair.up(), pair.down(), id);
            var review = LkjBranchDiscovery.review(next, Set.of(id), false);
            assertTrue(review.turns().isEmpty());
            p = review.project();
            assertEquals(main(original).connections(), main(p).connections());
            assertEquals(175, compile(p).route(main(p).id()).orElseThrow().length());
        }
    }

    @Test
    void endAtCentreHandsOverOnlyAfterExitWithoutChangingEitherDrawing() throws Exception {
        var review = junction(false, false);
        assertTrue(review.turns().isEmpty());
        var p = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(review.project()));
        var c = main(p).connections().getFirst();
        assertEquals(ChoiceKind.TRANSFER, c.kind());
        assertEquals(125, main(p).length());
        assertEquals(0, target(p).kilometre(0));
        var compiled = LkjCompileScope.prepare(p);
        assertEquals(175, main(compiled).length());
        var approach = compiled.survey().path(main(p).id()).orElseThrow();
        var targetPath = p.survey().path(target(p).id()).orElseThrow();
        var points = LkjGpsData.compile(approach).points();
        for (double offset : new double[] {0, 25, 50}) {
            var expected = targetPath.pointAt(offset).orElseThrow().point().xyz();
            assertEquals(0, expected.distanceTo(LkjLineMap.point(points, 125 + offset)), 1e-6);
        }
        assertTrue(p.survey().path(main(p).id()).orElseThrow().pointAt(126).isEmpty());
        var rt = new LkjRuntime(compile(p));
        int station = p.stations().stream().filter(s -> main(p).startStationId().equals(s.id())).findFirst().orElseThrow().number();
        assertTrue(rt.configure(1, station, 10, LineDirection.DOWN).accepted());
        assertTrue(rt.start(0, 0).accepted());
        assertTrue(rt.permissions().isEmpty());
        assertEquals(175, rt.pieces().getFirst().end());
        assertEquals(50, rt.pieces().getLast().entry());
        assertEquals(10.173, rt.kilometreAt(173), 1e-9);
        assertEquals(0.052, rt.kilometreAt(177), 1e-9);
        assertEquals(125, main(p).length());
    }
}
