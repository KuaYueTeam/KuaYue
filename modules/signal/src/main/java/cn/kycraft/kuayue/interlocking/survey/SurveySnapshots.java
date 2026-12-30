package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** Boundary from editable paper documents into railway facts and resolved railway paths. */
public final class SurveySnapshots {
    private SurveySnapshots() {}

    public static RailwaySnapshot capture(List<SurveyDocument> documents) {
        return new RailwaySnapshot(documents.stream().map(SurveySnapshots::area).toList());
    }

    public static RailwaySnapshot.Area area(SurveyDocument source) {
        var doc =
                source.routes().stream()
                                .anyMatch(r -> r.service().singleTrack() && r.projectedSign == 0)
                        ? RouteMileage.orientAndProject(source)
                        : source.copy();
        return new RailwaySnapshot.Area(
                doc.id(),
                doc.stationId(),
                doc.name(),
                doc.dimension(),
                doc.map(),
                doc.lines().stream()
                        .map(
                                l ->
                                        new RailwaySnapshot.Line(
                                                l.id(), l.name(), l.approvalId(), l.approvalName()))
                        .toList(),
                doc.stocks().stream()
                        .map(
                                s ->
                                        new RailwaySnapshot.Stock(
                                                s.id(), s.name(), s.point(), s.pending(), s.path()))
                        .toList(),
                doc.centres().stream().map(SurveySnapshots::location).toList(),
                doc.routes().stream()
                        .filter(r -> !r.path().isEmpty())
                        .map(r -> route(doc, r))
                        .toList());
    }

    private static RailwaySnapshot.Location location(SurveyDocument.Located p) {
        return new RailwaySnapshot.Location(
                p.id(),
                p.name(),
                p.point(),
                p.pending(),
                p instanceof SurveyDocument.Waypoint w ? w.stockId() : null);
    }

    private static RailwaySnapshot.Route route(SurveyDocument doc, SurveyDocument.Route route) {
        return new RailwaySnapshot.Route(
                route.id(),
                route.service(),
                route.startPoint(),
                route.endPoint(),
                route.path(),
                route.waypoints().stream().map(SurveySnapshots::location).toList(),
                doc.centresOn(route.path()).stream().map(SurveySnapshots::location).toList(),
                SurveyRoutes.mileageBreaks(route),
                SurveyRoutes.mileage(doc, route),
                route.mileage.stream()
                        .map(m -> new RailwaySnapshot.Mark(location(m), m.millimetres, m.after))
                        .toList(),
                route.references.stream()
                        .filter(r -> r.source != null)
                        .map(
                                r ->
                                        new RailwaySnapshot.Reference(
                                                location(r), r.source.visit, location(r.source)))
                        .toList());
    }

    /**
     * Revisit an already selected physical path from its other end. This is a private copy for
     * directional survey consumers. It adds no connections or operating authority to the atlas.
     */
    public static RailwaySnapshot.Part opposite(RailwaySnapshot.Part part) {
        var doc = document(part.document());
        for (var route : doc.routes) {
            RouteMileage.reverseInPlace(route);
        }
        var area = area(doc);
        var reversed = area.routes().stream().filter(r -> r.id().equals(part.source().id()))
                .findFirst().orElseThrow();
        return new RailwaySnapshot.Part(area, reversed, part.sheetId(), Optional.empty());
    }

    /** True when two selected surveys traverse the very same physical line in opposite order. */
    public static boolean sameLineReversed(List<RailwaySnapshot.Part> a, List<RailwaySnapshot.Part> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            var left = a.get(i);
            var right = b.get(b.size() - i - 1);
            if (!left.source().service().line().equals(right.source().service().line())
                    || !left.document().dimension().equals(right.document().dimension())
                    || !Objects.equals(left.document().stationId(), right.document().stationId())
                    || !SurveyRails.samePath(left.document().map(), left.source().path(),
                            right.document().map(), SurveyRails.reverse(right.source().path()))) return false;
        }
        return true;
    }

    /** Reproject accepted railway annotations onto an alternative physical stock path. */
    public static RailwaySnapshot.Area withAlternative(
            RailwaySnapshot.Area area, RailwaySnapshot.Route source, UUID id, List<Leg> path) {
        var doc = document(area);
        var original =
                doc.routes.stream().filter(r -> r.id.equals(source.id())).findFirst().orElseThrow();
        return area(SurveyRoutes.withAlternative(doc, original, id, path));
    }

    private static void copyLocation(
            RailwaySnapshot.Location source, SurveyDocument.Located target) {
        target.id = source.id();
        target.name = source.name();
        target.point = source.point();
        target.pending = source.pending();
        if (target instanceof SurveyDocument.Waypoint waypoint) waypoint.stock = source.stockId();
    }

    private static SurveyDocument document(RailwaySnapshot.Area area) {
        var doc = new SurveyDocument();
        doc.id = area.id();
        doc.station = area.stationId();
        doc.name = area.name();
        doc.dimension = area.dimension();
        doc.map = area.map();
        for (var line : area.lines())
            doc.lines.add(
                    new SurveyDocument.Line(
                            line.id(), line.name(), line.approvalId(), line.approvalName()));
        for (var source : area.stocks()) {
            var stock = new SurveyDocument.Stock();
            stock.id = source.id();
            stock.name = source.name();
            stock.point = source.point();
            stock.pending = source.pending();
            stock.path = source.path();
            doc.stocks.add(stock);
        }
        for (var centre : area.centres()) {
            var point = new SurveyDocument.Located();
            copyLocation(centre, point);
            doc.centres.add(point);
        }
        for (var source : area.routes()) {
            var route = new SurveyDocument.Route(source.service());
            route.id = source.id();
            route.projectedSign = source.sign();
            route.adopted = new SurveyDocument.RoutePlan();
            route.adopted.start = new SurveyDocument.Waypoint(source.startPoint());
            route.adopted.end = new SurveyDocument.Waypoint(source.endPoint());
            route.adopted.path = source.path();
            for (var via : source.waypoints()) {
                var point = new SurveyDocument.Waypoint();
                copyLocation(via, point);
                route.adopted.via.add(point);
            }
            for (var mark : source.marks()) {
                var point = new SurveyDocument.MileageMark();
                copyLocation(mark.location(), point);
                point.millimetres = mark.millimetres();
                point.after = mark.after();
                route.mileage.add(point);
            }
            for (var reference : source.references()) {
                var point = new SurveyDocument.MileageReference();
                copyLocation(reference.location(), point);
                point.source = new SurveyDocument.MileageSource();
                copyLocation(reference.source(), point.source);
                point.source.visit = reference.sourceRoute();
                route.references.add(point);
            }
            doc.routes.add(route);
        }
        return doc;
    }

    public static List<List<Leg>> paths(RailwaySnapshot.Area area, RailwaySnapshot.Route route) {
        var first = route.path().getFirst();
        var last = route.path().getLast();
        return area.map()
                .paths(
                        route.startPoint(),
                        route.endPoint(),
                        leg -> heading(leg, first),
                        leg -> heading(leg, last));
    }

    private static boolean heading(Leg a, Leg b) {
        return a.edge().equals(b.edge())
                && Math.signum(a.to() - a.from()) == Math.signum(b.to() - b.from());
    }

    public static List<RailwaySnapshot.Part> resolved(List<SurveyDocument> documents) {
        return snapshots(SavedIntervalRoutes.resolve(documents));
    }

    /** Notice charts include valid standalone intervals without granting them connections. */
    public static List<RailwaySnapshot.Part> forNotices(List<SurveyDocument> documents) {
        return snapshots(SavedIntervalRoutes.resolve(documents, true));
    }

    private static List<RailwaySnapshot.Part> snapshots(SavedIntervalRoutes.Resolution resolved) {
        var captured = new IdentityHashMap<SurveyDocument, RailwaySnapshot.Area>();
        return resolved.parts().stream()
                .map(
                        p -> {
                            var area =
                                    captured.computeIfAbsent(p.document(), SurveySnapshots::area);
                            return new RailwaySnapshot.Part(
                                    area,
                                    area.routes().stream()
                                            .filter(r -> r.id().equals(p.source().id()))
                                            .findFirst()
                                            .orElseThrow(),
                                    p.sheetId(),
                                    Optional.of(resolved.successors().getOrDefault(p.source().id(), Set.of())));
                        })
                .toList();
    }

    /** Both services must cross the same physical boundary in the same heading. */
    public static boolean connects(RailwaySnapshot.Part last, RailwaySnapshot.Part next) {
        var a = last.source();
        var b = next.source();
        boolean transfer = !a.service().line().equals(b.service().line());
        if (transfer && (a.sign() == 0 || last.document().stationId() == null
                || !last.sheetId().equals(next.sheetId())
                || a.centres().stream().noneMatch(c -> PaperNetwork.matches(c.point(), a.endPoint()))
                || b.centres().stream().noneMatch(c -> PaperNetwork.matches(c.point(), b.startPoint()))))
            return false;
        if (a.sign() != b.sign()
                || !last.document().dimension().equals(next.document().dimension())
                || !PaperNetwork.matches(a.endPoint(), b.startPoint())) return false;
        if (last.successors().isPresent() != next.successors().isPresent()) return false;
        if (last.successors().isPresent()) {
            if (!last.successors().get().contains(b.id())) return false;
        } else if (!transfer && a.service().pass() != b.service().pass()) return false;
        var outgoing = a.path().getLast();
        var incoming = b.path().getFirst();
        return (outgoing.to() > outgoing.from()) == (incoming.to() > incoming.from());
    }
}
