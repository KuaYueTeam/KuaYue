package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Read-only network geometry. Each resolved visit is drawn once even when many paths use it. */
public record SurveyOverview(List<Station> stations, List<Stroke> strokes) {
    public static final SurveyOverview EMPTY = new SurveyOverview(List.of(), List.of());

    public SurveyOverview {
        stations = List.copyOf(stations);
        strokes = List.copyOf(strokes);
    }

    public record Station(UUID id, String name, Vec3 point) {}

    /** A null visit identifies the underlying rail, including rails with no selected path. */
    public record Stroke(UUID station, UUID visit, List<Vec3> points) {
        public Stroke {
            points = List.copyOf(points);
        }
    }

    /** Use the same signed-leg projection as the survey atlas, including inferred intervals. */
    public static SurveyOverview of(List<SurveyDocument> documents, List<RailwaySnapshot.Part> parts) {
        var stations = new LinkedHashMap<UUID, Station>();
        var strokes = new ArrayList<Stroke>();
        for (var doc : documents) {
            if (doc.map == null || doc.map.rails.isEmpty()) continue;
            for (var rail : doc.map.rails) strokes.add(new Stroke(doc.station, null, rail.shape()));
            if (doc.station == null) continue;
            var rail = doc.map.rails.getFirst();
            Vec3 point = doc.routes.stream().flatMap(r -> r.centres().stream())
                    .filter(c -> !c.pending() && c.point() != null).map(c -> c.point().xyz())
                    .findFirst().orElseGet(() -> doc.seed != null ? doc.seed.xyz() : rail.xyz((rail.lo() + rail.hi()) / 2));
            stations.putIfAbsent(doc.station, new Station(doc.station, doc.name, point));
        }
        for (var part : parts) {
            strokes.addAll(path(part.document().stationId(), part.source().id(),
                    part.document().map(), part.source().path()));
        }
        return new SurveyOverview(List.copyOf(stations.values()), strokes);
    }

    /** Project a saved directed path independently of the current atlas. */
    public static List<Stroke> path(UUID station, UUID visit, SurveyRails map, List<SurveyRails.Leg> legs) {
        var diagram = new PaperDiagram();
        diagram.draw(map, legs, PaperDiagram.MAIN, 3);
        return diagram.strokes.stream().map(line -> new Stroke(station, visit, line.points())).toList();
    }
}
