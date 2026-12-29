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
    private record Rejected(
            UUID documentId,
            SurveyRails map,
            UUID lineId,
            boolean singleTrack,
            int pass,
            Point start,
            Point end,
            List<Leg> path,
            List<Point> marks,
            boolean conflict) {
        boolean appliesTo(UUID candidateDocId) {
            return conflict || documentId.equals(candidateDocId);
        }

        boolean matchesService(RouteService service) {
            return lineId.equals(service.line());
        }

        boolean blocksStart(Point portStart, RouteService service) {
            if (!matchesService(service)) return false;
            if (pass != service.pass() && !conflict) return false;
            if (path.isEmpty() && start == null && end == null) return marks.isEmpty();
            if (pass != service.pass()) return false;
            if (start != null && PaperNetwork.matches(start, portStart)) return true;
            return singleTrack
                    && end != null
                    && PaperNetwork.matches(end, portStart);
        }

        boolean blocksPath(SurveyRails candidateMap, List<Leg> candidate, RouteService service) {
            if (!matchesService(service)) return false;
            if (pass != service.pass() && !conflict) return false;
            if (!singleTrack && start != null && end != null
                    && matchesEndpoints(end, start, pointAt(candidateMap, candidate, true),
                            pointAt(candidateMap, candidate, false), false)) return false;
            if (!path.isEmpty()
                    && (overlaps(path, candidate)
                            || samePhysicalPath(map, path, candidateMap, candidate, singleTrack)))
                return true;
            if (path.isEmpty() && start != null && end != null && !candidate.isEmpty()) {
                var candStart = pointAt(candidateMap, candidate, true);
                var candEnd = pointAt(candidateMap, candidate, false);
                if (matchesEndpoints(start, end, candStart, candEnd, singleTrack)) return true;
            }
            if (!marks.isEmpty())
                return marks.stream()
                        .anyMatch(
                                p ->
                                        !offsets(candidate, p).isEmpty()
                                                || markOnPath(candidateMap, candidate, p));
            return path.isEmpty() && start == null && end == null;
        }
    }

    private final List<SurveyDocument> documents;
    private final List<Part> stations;
    private final Map<String, List<Rejected>> rejectedByDimension = new HashMap<>();
    private final Set<UUID> conflictingRouteIds = new HashSet<>();
    private final Map<String, Part> resolved = new LinkedHashMap<>();
    private final Map<UUID, Set<UUID>> successors = new HashMap<>();
    private int alternatives;

    record Resolution(List<Part> parts, Map<UUID, Set<UUID>> successors) {}

    private SavedIntervalRoutes(List<SurveyDocument> source) {
        var filtered = source.stream().filter(d -> d.map() != null)
                .sorted(Comparator.comparing(SurveyDocument::id)).toList();
        var oriented = RouteMileage.orientAll(filtered);
        for (var doc : oriented.documents()) {
            var conflicts = SurveyMainlines.conflicts(doc, r -> oriented.result(doc, r).sign());
            if (!conflicts.isEmpty())
                throw new IllegalArgumentException(doc.name() + " · " + conflicts.values().iterator().next());
            for (var route : doc.routes) {
                var res = oriented.result(doc, route);
                boolean conflict = res.conflict();
                if (conflict) conflictingRouteIds.add(route.id);
                boolean omittedManualBoth =
                        route.service.singleTrack()
                                && route.adopted != null
                                && (!res.oriented() || res.path().isEmpty());
                if (!conflict && !omittedManualBoth) continue;
                Point start =
                        route.startPoint() != null
                                ? route.startPoint()
                                : (route.section != null && !route.section.pending()
                                        ? route.section.start()
                                        : null);
                Point end =
                        route.endPoint() != null
                                ? route.endPoint()
                                : (route.section != null && !route.section.pending()
                                        ? route.section.end()
                                        : null);
                var path = res.path().isEmpty() ? route.path() : res.path();
                var marks =
                        route.mileage.stream()
                                .filter(m -> !m.pending && m.point != null)
                                .map(MileageMark::point)
                                .toList();
                rejectedByDimension
                        .computeIfAbsent(doc.dimension, k -> new ArrayList<>())
                        .add(
                                new Rejected(
                                        doc.id,
                                        doc.map,
                                        route.service.line(),
                                        route.service.singleTrack(),
                                        route.service.pass(),
                                        start,
                                        end,
                                        List.copyOf(path),
                                        marks,
                                        conflict));
            }
        }
        rejectedByDimension.replaceAll((dim, list) -> List.copyOf(list));
        documents = oriented.documents().stream()
                .map(d -> RouteMileage.projectDirected(d, oriented)).toList();
        stations = documents.stream().filter(d -> d.stationId() != null).flatMap(d -> d.routes().stream()
                .filter(r -> !conflictingRouteIds.contains(r.id())
                        && !r.path().isEmpty() && r.startPoint() != null && r.endPoint() != null)
                .map(r -> new Part(d,r))).toList();
    }
    public static List<Part> parts(List<SurveyDocument> documents) {
        return resolve(documents).parts();
    }

    static Resolution resolve(List<SurveyDocument> documents) {
        return resolve(documents, false);
    }

    static Resolution resolve(List<SurveyDocument> documents, boolean includeLocal) {
        var builder = new SavedIntervalRoutes(documents);
        for (var station : builder.stations) {
            for (var next : station.document().routes)
                if (!builder.conflictingRouteIds.contains(next.id)
                        && SurveyMainlines.meetsAtCentre(station.document(), station.source(), next))
                    builder.successors.computeIfAbsent(station.source().id, k -> new HashSet<>()).add(next.id);
            var last = station.source().path().getLast();
            builder.follow(station,new Port(station.source().endPoint(),last.to()>last.from()),new HashSet<>(),new ArrayList<>());
        }
        var result = new ArrayList<>(builder.stations);
        result.addAll(builder.resolved.values());
        if (includeLocal) builder.appendLocalIntervals(result);
        builder.successors.replaceAll((id, set) -> Set.copyOf(set));
        return new Resolution(List.copyOf(result), Map.copyOf(builder.successors));
    }

    // Local notice charts may use an adopted interval before either station has been built.
    // They deliberately have no successor edges. Never reinsert a refused route from raw paper.
    private void appendLocalIntervals(List<Part> parts) {
        var ids = new HashSet<UUID>();
        for (var part : parts) ids.add(part.source().id());
        for (var doc : documents) {
            if (doc.stationId() != null) continue;
            for (var route : doc.routes()) {
                if (route.adopted == null || route.pending() || route.editing() || route.path().isEmpty()
                        || conflictingRouteIds.contains(route.id()) || ids.contains(route.id())) continue;
                if (rejectedByDimension.getOrDefault(doc.dimension(), List.of()).stream()
                        .anyMatch(r -> r.appliesTo(doc.id()) && r.blocksPath(doc.map(), route.path(), route.service())))
                    continue;
                ids.add(route.id());
                parts.add(new Part(doc, route));
            }
        }
    }

    private void follow(Part origin, Port from, Set<String> visited, List<Section> chain) {
        String portKey = from.point().key()+"/"+from.positive();
        if (!visited.add(portKey)) return;
        try {
            var arrivals = stations.stream().filter(s -> !s.document().stationId().equals(origin.document().stationId())
                    && s.document().dimension().equals(origin.document().dimension())
                    && (chain.isEmpty() || s.document().map().entryFaces(s.source().startPoint(), from.positive()))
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
            // Adjacent adopted station fragments joined above have no interval to infer.
            if (chain.isEmpty() && !origin.document().map().entryFaces(from.point(), !from.positive())) return;
            // A station boundary cannot be crossed as if it were another interval fragment.
            if (!chain.isEmpty() && stations.stream().anyMatch(s -> PaperNetwork.matches(s.source().startPoint(),from.point())
                    || PaperNetwork.matches(s.source().endPoint(),from.point()))) return;
            for (var document : documents) {
                if (document.stationId()!=null || !document.dimension().equals(origin.document().dimension())) continue;
                var map=document.map();
                var start=map.boundaries().stream()
                        .filter(p -> PaperNetwork.matches(p,from.point())).findFirst().orElse(null);
                if (start==null) continue;
                var rejected =
                        rejectedByDimension.getOrDefault(
                                origin.document().dimension(), List.of());
                if (rejected.stream()
                        .anyMatch(
                                r ->
                                        r.documentId().equals(document.id)
                                                && r.blocksStart(
                                                        start, origin.source().service())))
                    continue;
                var manual=document.routes().stream().filter(r -> !conflictingRouteIds.contains(r.id())
                        && r.service().equals(origin.source().service())
                        && r.adopted!=null && PaperNetwork.matches(r.startPoint(),start)).toList();
                for (var end:map.boundaries().stream()
                        .filter(p -> !PaperNetwork.matches(p,start)).distinct().toList()) {
                    var paths = manual.isEmpty() ? map.paths(start,end,
                            l -> l.edge().equals(start.edge()) && (l.to()>l.from())==from.positive(), l -> true)
                            : manual.stream().filter(r -> PaperNetwork.matches(r.endPoint(),end) && !r.path().isEmpty()
                                    && (r.path().getFirst().to()>r.path().getFirst().from())==from.positive()).map(Route::path).toList();
                    for (var path:paths) {
                        if (rejected.stream()
                                .anyMatch(
                                        r ->
                                                r.appliesTo(document.id)
                                                        && r.blocksPath(
                                                                map,
                                                                path,
                                                                origin.source().service())))
                            continue;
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

    private static boolean samePhysicalPath(
            SurveyRails a,
            List<Leg> left,
            SurveyRails b,
            List<Leg> right,
            boolean singleTrack) {
        if (a == null || b == null) return false;
        return SurveyRails.samePath(a, left, b, right)
                || singleTrack
                        && SurveyRails.samePath(a, SurveyRails.reverse(left), b, right);
    }

    private static Point pointAt(SurveyRails map, List<Leg> path, boolean start) {
        if (map == null || path.isEmpty()) return null;
        var leg = start ? path.getFirst() : path.getLast();
        return map.pointAt(leg.edge(), start ? leg.from() : leg.to());
    }

    private static boolean matchesEndpoints(
            Point start,
            Point end,
            Point candStart,
            Point candEnd,
            boolean singleTrack) {
        if (PaperNetwork.matches(start, candStart) && PaperNetwork.matches(end, candEnd))
            return true;
        return singleTrack
                && PaperNetwork.matches(start, candEnd)
                && PaperNetwork.matches(end, candStart);
    }

    private static boolean markOnPath(SurveyRails map, List<Leg> path, Point mark) {
        if (mark == null || mark.address().isEmpty() || map == null) return false;
        for (var leg : path) {
            double lo = Math.min(leg.from(), leg.to());
            double hi = Math.max(leg.from(), leg.to());
            for (var rail : map.rails) {
                if (!rail.edge().equals(leg.edge()) || rail.source() == null) continue;
                double rLo = Math.max(lo, rail.lo());
                double rHi = Math.min(hi, rail.hi());
                if (rHi - rLo < -EPS) continue;
                double at = Double.NaN;
                if (rail.source().straight()) {
                    var a = rail.xyz(rLo);
                    var delta = rail.xyz(rHi).subtract(a);
                    double lenSqr = delta.lengthSqr();
                    if (lenSqr > EPS) {
                        double f = Math.clamp(mark.xyz().subtract(a).dot(delta) / lenSqr, 0, 1);
                        at = rLo + (rHi - rLo) * f;
                    } else if (rHi - rLo <= EPS) {
                        at = rLo;
                    }
                } else {
                    String sample = rail.point(rLo).key();
                    int slash = sample.lastIndexOf('/');
                    int markSlash = mark.address().lastIndexOf('/');
                    if (slash > 0
                            && markSlash == slash
                            && sample.regionMatches(0, mark.address(), 0, slash + 1)) {
                        try {
                            at = Long.parseLong(mark.address().substring(markSlash + 1)) / 1_000_000d;
                        } catch (NumberFormatException ignored) {
                            continue;
                        }
                    }
                }
                if (!Double.isNaN(at)
                        && at >= rLo - EPS
                        && at <= rHi + EPS
                        && rail.point(at).key().equals(mark.key())) return true;
            }
        }
        return false;
    }

    private static boolean compatible(Part origin, Part destination) {
        var a=origin.source().service();var b=destination.source().service();
        int pass=a.pass();
        for (var declaration:origin.source().declarations)
            if (declaration.station.equals(destination.document().stationId())
                    && PaperNetwork.matches(declaration.local,origin.source().end())) pass=declaration.remotePass;
        return a.line().equals(b.line()) && origin.source().sign()==destination.source().sign() && b.pass()==pass;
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
            var annotations=copy.routes().stream().filter(r -> r.adopted==null && r.service().equals(origin.source().service())
                    && (!r.service().singleTrack() || r.sign() == 0 || r.sign() == origin.source().sign()))
                    .map(r -> new PaperNetwork.Visit(sheet,r)).toList();
            route=RouteAnnotations.forSection(annotations,origin.source().service(),new RouteSection(start,end),path);
            route.id=UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
            route.adopted=new RoutePlan();route.adopted.start=new Waypoint(start);route.adopted.end=new Waypoint(end);route.adopted.path=path;
        }
        route.projectedSign = origin.source().sign();
        var existing=resolved.get(key);
        if (existing!=null) {
            var kept=existing.source();
            for (var mark:route.mileage)
                if (kept.mileage.stream().anyMatch(m -> PaperNetwork.matches(m.point,mark.point) && (m.millimetres != mark.millimetres || !Objects.equals(m.after, mark.after))))
                    throw new IllegalArgumentException("重复区间图的公里标标定冲突");
            var sheet=new StationSheet(copy);
            var merged=RouteAnnotations.forSection(List.of(new PaperNetwork.Visit(sheet,kept),new PaperNetwork.Visit(sheet,route)),
                    route.service(),new RouteSection(start,end),path);
            merged.id=kept.id();merged.adopted=kept.adopted.copy();merged.projectedSign=kept.sign();
            route=merged;
        }
        // Two separately monotone sets of marks can contradict each other after joining.
        var mileage = RouteMileage.measure(route.path(), route.mileage);
        if (mileage.conflict()) throw new IllegalArgumentException(section.document().name() + " · "
                + route.title() + " · " + mileage.problem());
        UUID id=route.id();
        copy.id=UUID.nameUUIDFromBytes((section.document().id()+"/"+id).getBytes(StandardCharsets.UTF_8));
        copy.routes.removeIf(r -> r.id().equals(id));copy.routes.add(route);
        resolved.put(key,new Part(copy, route, section.document().id()));
        return id;
    }
}
