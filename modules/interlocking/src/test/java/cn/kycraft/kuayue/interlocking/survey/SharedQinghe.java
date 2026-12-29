package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** The same Qinghe rails and device identities for every revision of the two line cards. */
public final class SharedQinghe {
    private final SurveyDocument base;
    private final Line second = new Line(UUID.randomUUID(), "乙线");

    public SharedQinghe() throws Exception {
        var doc = Phase1MultiAreaTest.qinghe("清河", 0, "");
        for (var stock : doc.stocks) stock.pins = List.of(stock.point);
        Station6502Test.registerMainLines(doc);
        base = doc.freeze();
    }

    public SurveyDocument base() {
        return base;
    }

    public SurveyDocument revision(boolean through, boolean bothTracks, double offset) {
        var doc = base.copyForRevision();
        doc.lines.add(second);
        for (var a : List.copyOf(doc.routes)) {
            boolean down = a.service.direction() == RouteService.Direction.DOWN;
            if (!bothTracks && !down) continue;
            var path = a.path();
            var middle = doc.map.along(path, length(path) / 2);
            var boundary = doc.map.along(path, length(path) / 2 + (down ? offset : -offset));
            var b = new Route(new RouteService(second.id(), a.service.direction(), 0));
            setPath(doc, b, down ? boundary : a.startPoint(), down ? a.endPoint() : boundary);
            b.centres.add(new Located(boundary));
            doc.routes.add(b);
            if (!through) setPath(doc, a, down ? a.startPoint() : middle, down ? middle : a.endPoint());
            a.centres.add(new Located(middle));
        }
        return doc.freeze();
    }

    public SurveyDocument missingThroat() {
        var doc = base.copyForRevision();
        var route = doc.routes.getFirst();
        setPath(doc, route, doc.map.along(route.path(), 10), route.endPoint());
        return doc.freeze();
    }

    private static void setPath(SurveyDocument doc, Route route, Point from, Point to) {
        route.adopted = new RoutePlan();
        route.adopted.start = new Waypoint(from);
        route.adopted.end = new Waypoint(to);
        route.adopted.path = doc.map.path(List.of(from, to));
        route.mileage.clear();
        Station6502Test.markEnds(route);
    }
}
