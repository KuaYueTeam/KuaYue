package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;
import java.util.function.ToIntFunction;

/** Compare station drawings before single-track services are projected into both directions. */
public final class SurveyMainlines {
    private SurveyMainlines() {}

    static String drawingFailure(SurveyDocument doc, List<Leg> path, boolean single, UUID replace) {
        if (single) return "";
        for (var other : doc.routes) {
            if (other.id.equals(replace) || other.service.singleTrack() || !usable(other)) continue;
            if (opposes(path, other.path()))
                return "绘制失败，共用段与「" + name(doc, other) + "」的复线正线走向相反";
        }
        return "";
    }

    private static boolean opposes(List<Leg> left, List<Leg> right) {
        for (var a : left) for (var b : right)
            if (a.overlaps(b) && !sameDirection(a, b)) return true;
        return false;
    }

    /** A surveyed transfer joins two cards at one physical station section. */
    static boolean meetsAtCentre(SurveyDocument doc, Route from, Route to) {
        if (doc.station == null || from.service.line().equals(to.service.line())
                || from.sign() == 0 || from.sign() != to.sign()
                || !PaperNetwork.matches(from.endPoint(), to.startPoint())
                || !usable(from) || !usable(to)) return false;
        var a = from.path().getLast();
        var b = to.path().getFirst();
        return sameDirection(a, b) && doc.centresOn(from.path()).stream()
                .anyMatch(c -> PaperNetwork.matches(c.point, from.endPoint()));
    }

    private static boolean usable(Route r) {
        return !r.pending() && !r.editing() && !r.path().isEmpty();
    }

    private static String name(SurveyDocument doc, Route route) {
        return doc.lines.stream().filter(l -> l.id().equals(route.service.line()))
                .map(Line::name).findFirst().orElse("已有正线");
    }

    private static boolean sameGate(SurveyDocument doc, Route a, Route b) {
        for (var p : Arrays.asList(a.startPoint(), a.endPoint()))
            if (p != null && doc.map.entryAt(p)
                    && (PaperNetwork.matches(p, b.startPoint()) || PaperNetwork.matches(p, b.endPoint())))
                return true;
        return false;
    }

    /** Already saved facts have no preferred winner. Never orient one by scan order. */
    public static Map<UUID, String> conflicts(SurveyDocument doc, ToIntFunction<Route> sign) {
        var errors = new LinkedHashMap<UUID, String>();
        if (doc.station == null || doc.map == null) return errors;
        var routes = doc.routes.stream().filter(SurveyMainlines::usable).toList();
        var gradients = routes.stream().mapToInt(sign).toArray();
        for (int i = 0; i < routes.size(); i++) {
            var a = routes.get(i);
            for (int j = 0; j < i; j++) {
                var b = routes.get(j);
                String issue = conflict(doc, a, b, gradients[i], gradients[j]);
                if (issue.isEmpty()) continue;
                String message = issue + " · " + name(doc, a) + " / " + name(doc, b);
                errors.putIfAbsent(a.id, message);
                errors.putIfAbsent(b.id, message);
            }
        }
        return errors;
    }

    private static String conflict(SurveyDocument doc, Route a, Route b, int sa, int sb) {
        boolean single = a.service.singleTrack();
        if (single != b.service.singleTrack() && sameGate(doc, a, b))
            return "站口混用单线与复线正线";
        if (!single && !b.service.singleTrack() && opposes(a.path(), b.path()))
            return "共用复线正常走行方向相反，请核对正线起终点";
        if (sa == 0 || sb == 0) return "";
        for (var left : a.path()) for (var right : b.path()) {
            if (!left.overlaps(right)) continue;
            boolean same = sameDirection(left, right);
            if (same != (sa == sb))
                return "共用正线公里标方向冲突";
        }
        return "";
    }
}
