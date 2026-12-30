package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyFixtures.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class SurveyTerritoryTest {
    @Test
    void appendAndRoundTripKeepOneStationWithoutInventingATurnout() {
        var doc = station();
        doc.dimension = "minecraft:overworld";
        var seed = doc.map.rails.getFirst();
        doc.seed = seed.point(seed.lo() + 1);
        var stock = new SurveyDocument.Stock();
        stock.name = "Ⅰ";
        stock.point = doc.map.rails.get(1).point(20);
        stock.path = doc.map.track(stock.point);
        doc.stocks.add(stock);
        var extra = rail("freight", 0, 55, "a", "b", 300, 355);
        var boundary = extra.point(55);
        var addition =
                new SurveyRails(
                        List.of(extra),
                        List.of(),
                        List.of(),
                        Set.of(),
                        Map.of(),
                        List.of(boundary));
        var original = doc.copy();
        var merged = SheetMerge.append(doc, addition, extra.point(10), doc.dimension);
        assertEquals(original, doc);
        assertEquals(doc.stationId(), merged.document.stationId());
        assertEquals(stock, merged.document.stocks.getFirst());
        assertEquals(doc.routes, merged.document.routes);
        var saved = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(merged.document));
        assertEquals(merged.document, saved);
        assertTrue(saved.map.path(List.of(doc.seed, boundary)).isEmpty());
        assertTrue(saved.map.boundaryAt(boundary));
        assertFalse(saved.map.entryAt(boundary));
        assertEquals(doc.map.gates.size(), saved.map.gates.size());
        assertThrows(
                IllegalArgumentException.class,
                () -> SheetMerge.append(doc, addition, extra.point(10), "other"));
        assertThrows(
                IllegalArgumentException.class,
                () -> SheetMerge.append(saved, addition, extra.point(10), doc.dimension));
    }

    @Test
    void sameNamedStocksDoNotOverwriteEachOtherAcrossDisconnectedYards() {
        var originals = papers(false);
        var a = originals.get(0);
        var b = originals.get(1);
        for (var d : List.of(a, b)) {
            d.stationCode = "QH";
            var r = d.map.rails.getFirst();
            var stock = new SurveyDocument.Stock();
            stock.name = "Ⅰ";
            stock.point = r.point(r.lo() + 25);
            stock.path = d.map.track(stock.point);
            d.stocks.add(stock);
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> SheetMerge.merge(new StationSheet(a), new StationSheet(b), true));
        b.routes.clear();
        var merged = SheetMerge.merge(new StationSheet(a), new StationSheet(b), true);
        assertEquals(2, merged.document.stocks.size());
        assertEquals(a.stocks.getFirst().id, merged.document.stocks.getFirst().id);
        assertEquals(b.stocks.getFirst().id, merged.document.stocks.getLast().id);
    }

    private static PaperNetwork infer(List<SurveyDocument> docs) {
        var network = new PaperNetwork(List.of());
        var maps = new LinkedHashMap<StationSheet, SurveyRails>();
        var paths = new LinkedHashMap<PaperNetwork.Visit, List<Leg>>();
        var oriented = RouteMileage.orientAll(docs);
        for (var doc : oriented.documents()) {
            var sheet = new StationSheet(RouteMileage.projectDirected(doc, oriented));
            maps.put(sheet, sheet.map());
            for (var route : sheet.document.routes) {
                var visit = PaperNetwork.Visit.inSnapshot(sheet, route);
                network.visits.add(visit);
                if (!route.path().isEmpty()) paths.put(visit, route.path());
            }
        }
        new IntervalInference(maps, paths).apply(network, paths);
        return network;
    }

    @Test
    void entryFacingControlsInferredIntervalsAndALongerDetourStillRequiresResolution() {
        var docs = papers(false);
        var simple = infer(docs);
        assertTrue(simple.conflicts().isEmpty());
        assertEquals(2, simple.arrivals.size());
        var west = docs.getFirst();
        var gates = new ArrayList<>(west.map.gates);
        var old = gates.get(1);
        gates.set(1, new Gate(old.point(), !old.forward(), old.kind(), old.id(), old.number()));
        west.map = new SurveyRails(west.map.rails, gates, west.map.turns);
        assertTrue(infer(docs).arrivals.isEmpty());
        assertTrue(SavedIntervalRoutes.parts(docs).stream().noneMatch(p -> p.document().stationId() == null));
        var fork = infer(papers(true));
        assertTrue(fork.conflicts().stream().anyMatch(s -> s.contains("多条可行径路")), fork.conflicts().toString());
        assertTrue(fork.arrivals.keySet().stream().noneMatch(v -> v.state().sign() > 0));
    }

    @Test
    void followExplicitRemoteVisitAndDoNotRecombineOtherPasses() {
        var docs = papers(false);
        var origin = docs.get(0).routes.getFirst();
        var dest = docs.get(1);
        var second = dest.routes.getFirst().copy();
        second.id = UUID.randomUUID();
        second.service = new RouteService(second.service.line(), true, 1);
        dest.routes.add(second);
        assertEquals(0, arrivalPass(docs));
        var d = new SurveyDocument.Declaration();
        d.station = dest.station;
        d.local = origin.end();
        d.remote = second.start();
        d.remotePass = 1;
        origin.declarations.add(d);
        assertEquals(1, arrivalPass(docs));
    }

    private int arrivalPass(List<SurveyDocument> docs) {
        var parts = SurveySnapshots.resolved(docs);
        var section =
                parts.stream()
                        .filter(p -> p.document().stationId() == null && p.source().sign() > 0)
                        .findFirst()
                        .orElseThrow();
        var next = parts.stream().filter(p -> SurveySnapshots.connects(section, p)).toList();
        assertEquals(1, next.size());
        return next.getFirst().source().service().pass();
    }
}
