package cn.kycraft.kuayue.driving.survey;

import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.survey.RailwaySnapshot.Part;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.survey.LkjSurveyImport.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Builds stock geometry from the saved snapshot; no live track or implicit shortest route choice. */
final class LkjStockImport {
    private static final double EPS = 1e-6;
    private LkjStockImport() {}

    static List<LkjData.Route> attach(Candidate chosen, LkjData.Route main, UUID journeyId, int number,
            Adoption adoption) {
        var paths = new ArrayList<LkjData.Route>(List.of(main));
        var tracks = new ArrayList<Track>();
        double prefix = 0;
        for (int partIndex = 0; partIndex < chosen.parts().size(); partIndex++) {
            var part = chosen.parts().get(partIndex);
            var doc = part.document();
            var source = part.source();
            if (doc.stationId() == null) { prefix += StationSheet.length(source.path()); continue; }
            var entry = StockMeasurements.directionalGate(doc.map(), source.path(), SurveyRails.SignalKind.ENTRY);
            var mainExit = StockMeasurements.directionalGate(doc.map(), source.path(), SurveyRails.SignalKind.EXIT);
            int stockNumber = 0;
            for (var stock : doc.stocks()) {
                if (!stock.hasUsablePath()
                        && source.waypoints().stream().anyMatch(w -> stock.id().equals(w.stockId())))
                    throw new IllegalArgumentException(doc.name() + " " + stock.name() + "道待重绑，请核对正线经由");
                if (!sameComponent(doc.map(), source.path(), stock.path())) continue;
                // Keep the stock's fallback number reserved while the surveyor rebinds it.
                stockNumber++;
                if (!stock.hasUsablePath()) continue;
                boolean onMain = SurveyRails.overlaps(source.path(), stock.path());
                // A line starting or ending inside a stock owns only the traversed part.
                // There is no arrival (departure) fan from which to reach other stocks.
                if (!onMain && (entry == null && partIndex == 0
                        && main.stations().stream().anyMatch(s -> s.at() < EPS && s.stationId().equals(doc.stationId()))
                        || mainExit == null && partIndex == chosen.parts().size() - 1
                        && main.stations().stream().anyMatch(s -> Math.abs(main.length() - s.at()) < EPS
                                && s.stationId().equals(doc.stationId())))) continue;
                var stockPath = onMain ? source.path() : stockPath(part, stock);
                var exit = StockMeasurements.stockExit(doc.map(), stockPath, stock.path());
                var corridor = new ArrayList<>(source.path());
                corridor.addAll(stockPath);
                Double correction = StockMeasurements.correction(doc.map(), corridor, entry, mainExit, exit)
                        .map(StockMeasurements.Distances::correction).orElse(null);
                LkjData.Route actual = null;
                if (!stockPath.isEmpty()) {
                    if (onMain) actual = main;
                    else {
                        UUID alternativeId = stable(main.id() + "/stock/" + stock.id());
                        var copy = SurveySnapshots.withAlternative(doc, source, alternativeId, stockPath);
                        var alternate = copy.routes().stream().filter(r -> r.id().equals(alternativeId))
                                .findFirst().orElseThrow();
                        var parts = new ArrayList<>(chosen.parts());
                        parts.set(partIndex, new Part(copy, alternate));
                        var option = chosen.option();
                        var stockOption = new ImportOption(option.id(), option.lineId(), option.lineName(), option.direction(),
                                option.startStationId(), option.startStationName(), option.endStationId(), option.endStationName(),
                                option.pathName() + " · " + doc.name() + " " + stock.name() + "道", option.length());
                        actual = LkjSurveyImport.compose(new Candidate(stockOption, parts), journeyId, number, alternativeId);
                        actual = stockCentres(doc, main, actual, doc.stationId(), entry, exit, correction);
                        adoption.record(actual.id(), chosen, parts);
                        paths.add(actual);
                    }
                }
                Double from = stockEnd(stockPath, stock.path(), false), to = stockEnd(stockPath, stock.path(), true);
                Double entryAt = offset(stockPath, entry), exitAt = offset(stockPath, exit);
                var turnouts = doc.map().turnouts(stockPath);
                Double entryTurnout = from == null || entryAt == null ? null : turnouts.stream()
                        .filter(at -> at >= entryAt - EPS && at <= from + EPS).max(Double::compare).orElse(null);
                Double exitTurnout = to == null || exitAt == null ? null : turnouts.stream()
                        .filter(at -> at >= to - EPS && at >= exitAt - EPS).min(Double::compare).orElse(null);
                tracks.add(new Track(stable(main.id() + "/record/" + stock.id()), stock.id(), doc.stationId(),
                        stockNumber(stock.name(), stockNumber), stock.name(), onMain, id(doc, entry), id(doc, exit), id(doc, mainExit),
                        plus(entryTurnout, prefix), plus(exitTurnout, prefix),
                        entryTurnout == null ? null : entryTurnout - entryAt,
                        exitTurnout == null ? null : exitTurnout - exitAt, correction,
                        plus(from, prefix), plus(to, prefix), actual == null ? null : actual.id()));
            }
            prefix += StationSheet.length(source.path());
        }
        var result = new ArrayList<LkjData.Route>();
        for (var route : paths) {
            var connections = new ArrayList<>(route.connections());
            var groups = tracks.stream().filter(t -> t.entrySignalId() != null)
                    .collect(java.util.stream.Collectors.groupingBy(Track::entrySignalId));
            for (var group : groups.entrySet()) {
                var switchSignal = route.signals().stream().filter(s -> s.id().equals(group.getKey())).findFirst().orElse(null);
                if (switchSignal == null) continue;
                var previous = route.signals().stream().filter(s -> s.direction() == route.direction()
                        && s.at() < switchSignal.at() - EPS).max(Comparator.comparingDouble(Signal::at)).orElse(null);
                if (previous == null) continue;
                var choices = new ArrayList<Choice>();
                UUID defaultChoice = null;
                for (var track : group.getValue()) {
                    if (track.pathRouteId() == null || track.exitSignalId() == null) continue;
                    var target = paths.stream().filter(r -> r.id().equals(track.pathRouteId())).findFirst().orElse(null);
                    if (target == null) continue;
                    var b = target.signals().stream().filter(s -> s.id().equals(group.getKey())).findFirst().orElse(null);
                    if (b == null) continue;
                    UUID choiceId = stable(main.id() + "/choice/" + track.stockId());
                    choices.add(new Choice(choiceId, track.number(), track.name(), target.id(), b.at(), target.direction(), b.id()));
                    if (track.mainLine()) defaultChoice = choiceId;
                }
                if (defaultChoice != null && choices.size() > 1)
                    connections.add(new Connection(stable(main.id() + "/siding/" + group.getKey()), previous.id(),
                            group.getKey(), ChoiceKind.SIDING, defaultChoice, choices));
            }
            result.add(copy(route, route.id().equals(main.id()) ? tracks : List.of(), connections));
        }
        return List.copyOf(result);
    }

    /** Reconstruct the stock's station centre using the agreed same-entry correction distance. */
    private static LkjData.Route stockCentres(RailwaySnapshot.Area doc, LkjData.Route main, LkjData.Route stock,
            UUID station, Gate entry, Gate exit, Double correction) {
        if (entry == null || exit == null || correction == null) return stock;
        UUID entryId = id(doc, entry), exitId = id(doc, exit);
        var mainEntry = main.signals().stream().filter(s -> s.id().equals(entryId)).findFirst().orElse(null);
        var stockEntry = stock.signals().stream().filter(s -> s.id().equals(entryId)).findFirst().orElse(null);
        var stockExit = stock.signals().stream().filter(s -> s.id().equals(exitId)).findFirst().orElse(null);
        if (mainEntry == null || stockEntry == null || stockExit == null) return stock;
        var centres = new ArrayList<>(stock.stations().stream()
                .filter(s -> !s.stationId().equals(station)).toList());
        for (var centre : main.stations()) {
            if (!centre.stationId().equals(station)) continue;
            double at = stockEntry.at() + (centre.at() - mainEntry.at()) + correction;
            centres.add(new StationPoint(station, at, stockExit.at(), stockExit.id()));
        }
        centres.sort(Comparator.comparingDouble(StationPoint::at));
        return new LkjData.Route(stock.id(), stock.number(), stock.name(), stock.length(), stock.direction(),
                stock.startStationId(), stock.endStationId(), stock.mileage(), stock.grades(), stock.limits(),
                stock.signals(), centres, stock.boundaries(), stock.neutralSections(), stock.curves(),
                stock.facilities(), stock.corrections(), stock.connections(), stock.journeyId(),
                stock.lineDirection(), stock.lineId(), stock.lineName(), stock.tracks(), stock.combinations());
    }

    private static List<Leg> stockPath(Part part, RailwaySnapshot.Stock stock) {
        var main = part.source();
        var saved = part.document().routes().stream().filter(r -> r.service().line().equals(main.service().line())
                && r.service().direction() == main.service().direction() && r.startPoint() != null && r.endPoint() != null
                && PaperNetwork.matches(r.startPoint(), main.startPoint()) && PaperNetwork.matches(r.endPoint(), main.endPoint())
                && StockMeasurements.containsStock(r.path(), stock.path())).map(RailwaySnapshot.Route::path).distinct().toList();
        if (saved.size() == 1) return saved.getFirst();
        if (saved.size() > 1 || stock.path().isEmpty()) return List.of();
        var candidates = SurveySnapshots.paths(part.document(), main).stream()
                .filter(path -> StockMeasurements.containsStock(path, stock.path())).toList();
        return candidates.size() == 1 ? candidates.getFirst() : List.of();
    }

    private static boolean sameComponent(SurveyRails map, List<Leg> main, List<Leg> stock) {
        if (stock.isEmpty()) return true; // unlocated stocks still reserve their ordinal
        var components = map.components();
        var mainRail = map.rails.stream().filter(r -> r.edge().equals(main.getFirst().edge())).findFirst().orElse(null);
        var stockRail = map.rails.stream().filter(r -> r.edge().equals(stock.getFirst().edge())).findFirst().orElse(null);
        return mainRail == null || stockRail == null || Objects.equals(components.get(mainRail.a()), components.get(stockRail.a()));
    }

    private static Double stockEnd(List<Leg> path, List<Leg> stock, boolean end) {
        if (path.isEmpty() || stock.isEmpty()) return null;
        var positions = new ArrayList<Double>();
        double cursor = 0;
        for (var leg : path) {
            for (var s : stock) if (leg.edge().equals(s.edge())) {
                double lo = Math.max(Math.min(leg.from(), leg.to()), Math.min(s.from(), s.to()));
                double hi = Math.min(Math.max(leg.from(), leg.to()), Math.max(s.from(), s.to()));
                if (hi >= lo) { positions.add(cursor + Math.abs(lo - leg.from())); positions.add(cursor + Math.abs(hi - leg.from())); }
            }
            cursor += leg.length();
        }
        return positions.stream().min(end ? Comparator.reverseOrder() : Comparator.naturalOrder()).orElse(null);
    }

    private static Double offset(List<Leg> path, Gate gate) {
        if (gate == null) return null;
        var offsets = SurveyRails.offsets(path, gate.point());
        return offsets.size() == 1 ? offsets.getFirst() : null;
    }
    private static Double plus(Double value, double offset) { return value == null ? null : value + offset; }
    private static UUID id(RailwaySnapshot.Area doc, Gate gate) {
        return gate == null ? null : LkjSurveyImport.signalId(doc, gate);
    }
    private static UUID stable(String value) { return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)); }
    private static int stockNumber(String name, int fallback) {
        try { return Integer.parseInt(name); } catch (NumberFormatException ignored) { }
        return switch (name) { case "I", "Ⅰ" -> 1; case "II", "Ⅱ" -> 2; case "III", "Ⅲ" -> 3;
            case "IV", "Ⅳ" -> 4; case "V", "Ⅴ" -> 5; default -> fallback; };
    }
    private static LkjData.Route copy(LkjData.Route r, List<Track> tracks, List<Connection> connections) {
        return new LkjData.Route(r.id(), r.number(), r.name(), r.length(), r.direction(), r.startStationId(), r.endStationId(),
                r.mileage(), r.grades(), r.limits(), r.signals(), r.stations(), r.boundaries(), r.neutralSections(), r.curves(),
                r.facilities(), r.corrections(), connections, r.journeyId(), r.lineDirection(), r.lineId(), r.lineName(), tracks, r.combinations());
    }
}
