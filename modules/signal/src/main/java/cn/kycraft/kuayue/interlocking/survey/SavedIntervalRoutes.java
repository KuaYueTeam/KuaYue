package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Import-time routing of saved interval geometry. Enumerates physical alternatives, never shortest paths. */
public final class SavedIntervalRoutes {
    /** Resolved interval copies have per-route ids. Keep the physical sheet id for other consumers. */
    public record Part(SurveyDocument document, SurveyDocument.Route source, UUID sheetId) {
        public Part(SurveyDocument document, SurveyDocument.Route source) {
            this(document, source, document.id());
        }
    }
    private record Port(Point point, boolean positive) {}
    private record Section(SurveyDocument document, List<Leg> path, Route manual) {}
    private final List<SurveyDocument> documents;
    private final List<Part> stations;
    private final Map<String, Part> resolved = new LinkedHashMap<>();
    private final Map<UUID, Set<UUID>> successors = new HashMap<>();
    private int alternatives;

    record Resolution(List<Part> parts, Map<UUID, Set<UUID>> successors) {}

    private SavedIntervalRoutes(List<SurveyDocument> source) {
        var filtered = source.stream().filter(d -> d.map() != null)
                .sorted(Comparator.comparing(SurveyDocument::id)).toList();
        var oriented = RouteMileage.orientAll(filtered);
        documents = oriented.documents().stream()
                .map(d -> RouteMileage.projectDirected(d, oriented)).toList();
        stations = documents.stream().filter(d -> d.stationId() != null).flatMap(d -> d.routes().stream()
                .filter(r -> !r.path().isEmpty() && r.startPoint() != null && r.endPoint() != null)
                .map(r -> new Part(d,r))).toList();
    }
    public static List<Part> parts(List<SurveyDocument> documents) {
        return resolve(documents).parts();
    }

    static Resolution resolve(List<SurveyDocument> documents) {
        var builder = new SavedIntervalRoutes(documents);
        for (var station : builder.stations) {
            var last = station.source().path().getLast();
            builder.follow(station,new Port(station.source().endPoint(),last.to()>last.from()),new HashSet<>(),new ArrayList<>());
        }
        var result = new ArrayList<>(builder.stations);
        result.addAll(builder.resolved.values());
        builder.successors.replaceAll((id, set) -> Set.copyOf(set));
        return new Resolution(List.copyOf(result), Map.copyOf(builder.successors));
    }

    private void follow(Part origin, Port from, Set<String> visited, List<Section> chain) {
        String portKey = from.point().key()+"/"+from.positive();
        if (!visited.add(portKey)) return;
        try {
            var arrivals = stations.stream().filter(s -> !s.document().stationId().equals(origin.document().stationId())
                    && s.document().dimension().equals(origin.document().dimension())
                    && compatible(origin,s) && PaperNetwork.matches(s.source().startPoint(),from.point())
                    && (s.source().path().getFirst().to()>s.source().path().getFirst().from()) == from.positive()).toList();
            if (!arrivals.isEmpty()) {
                if (!chain.isEmpty() && ++alternatives > 1024) throw new IllegalArgumentException("已保存路线候选过多");
                UUID last = origin.source().id();
                for (var section : chain) {
                    var next = materialise(origin, section);
                    successors.computeIfAbsent(last, k -> new HashSet<>()).add(next);
                    last = next;
                }
                for (var arrival : arrivals)
                    successors.computeIfAbsent(last, k -> new HashSet<>()).add(arrival.source().id());
                return;
            }
            // A station boundary cannot be crossed as if it were another interval fragment.
            if (!chain.isEmpty() && stations.stream().anyMatch(s -> PaperNetwork.matches(s.source().startPoint(),from.point())
                    || PaperNetwork.matches(s.source().endPoint(),from.point()))) return;
            for (var document : documents) {
                if (document.stationId()!=null || !document.dimension().equals(origin.document().dimension())) continue;
                var map=document.map();
                var start=map.boundaries().stream()
                        .filter(p -> PaperNetwork.matches(p,from.point())).findFirst().orElse(null);
                if (start==null) continue;
                var manual=document.routes().stream().filter(r -> r.service().equals(origin.source().service())
                        && r.adopted!=null && PaperNetwork.matches(r.startPoint(),start)).toList();
                for (var end:map.boundaries().stream()
                        .filter(p -> !PaperNetwork.matches(p,start)).distinct().toList()) {
                    var paths = manual.isEmpty() ? map.paths(start,end,
                            l -> l.edge().equals(start.edge()) && (l.to()>l.from())==from.positive(), l -> true)
                            : manual.stream().filter(r -> PaperNetwork.matches(r.endPoint(),end) && !r.path().isEmpty()
                                    && (r.path().getFirst().to()>r.path().getFirst().from())==from.positive()).map(Route::path).toList();
                    for (var path:paths) {
                        double length=StationSheet.length(path);
                        if (map.boundaries().stream().flatMap(p -> offsets(path,p).stream())
                                .anyMatch(at -> at>EPS && at<length-EPS)) continue;
                        var last=path.getLast();
                        var existing=manual.stream().filter(r -> SurveyRails.samePath(map,r.path(),map,path)).findFirst().orElse(null);
                        chain.add(new Section(document,path,existing));
                        follow(origin,new Port(end,last.to()>last.from()),visited,chain);
                        chain.removeLast();
                    }
                }
            }
        } finally { visited.remove(portKey); }
    }

    private static boolean compatible(Part origin, Part destination) {
        var a=origin.source().service();var b=destination.source().service();
        int pass=a.pass();
        for (var declaration:origin.source().declarations)
            if (declaration.station.equals(destination.document().stationId())
                    && PaperNetwork.matches(declaration.local,origin.source().end())) pass=declaration.remotePass;
        return a.line().equals(b.line()) && a.direction()==b.direction() && b.pass()==pass;
    }
    private UUID materialise(Part origin, Section section) {
        var map=section.document().map();var path=section.path();
        String physical=SurveyRails.continuousLegs(path).stream().map(l -> map.pointAt(l.edge(),l.from()).key()+">"+map.pointAt(l.edge(),l.to()).key())
                .collect(java.util.stream.Collectors.joining("/"));
        String key=origin.source().service()+"/"+physical;
        var first=path.getFirst();var last=path.getLast();
        var start=map.pointAt(first.edge(),first.from());var end=map.pointAt(last.edge(),last.to());
        var copy=section.document().copy();
        Route route;
        if (section.manual()!=null) route=section.manual().copy();
        else {
            var sheet=new StationSheet(copy);
            var annotations=copy.routes().stream().filter(r -> r.adopted==null && r.service().equals(origin.source().service()))
                    .map(r -> new PaperNetwork.Visit(sheet,r)).toList();
            route=RouteAnnotations.forSection(annotations,origin.source().service(),new RouteSection(start,end),path);
            route.id=UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
            route.adopted=new RoutePlan();route.adopted.start=new Waypoint(start);route.adopted.end=new Waypoint(end);route.adopted.path=path;
        }
        var existing=resolved.get(key);
        if (existing!=null) {
            var kept=existing.source();
            for (var mark:route.mileage)
                if (kept.mileage.stream().anyMatch(m -> PaperNetwork.matches(m.point,mark.point) && m.millimetres!=mark.millimetres))
                    throw new IllegalArgumentException("重复区间图的公里标标定冲突");
            var sheet=new StationSheet(copy);
            var merged=RouteAnnotations.forSection(List.of(new PaperNetwork.Visit(sheet,kept),new PaperNetwork.Visit(sheet,route)),
                    route.service(),new RouteSection(start,end),path);
            merged.id=kept.id();merged.adopted=kept.adopted.copy();
            route=merged;
        }
        UUID id=route.id();
        copy.id=UUID.nameUUIDFromBytes((section.document().id()+"/"+id).getBytes(StandardCharsets.UTF_8));
        copy.routes.removeIf(r -> r.id().equals(id));copy.routes.add(route);
        resolved.put(key,new Part(copy, route, section.document().id()));
        return id;
    }
}
