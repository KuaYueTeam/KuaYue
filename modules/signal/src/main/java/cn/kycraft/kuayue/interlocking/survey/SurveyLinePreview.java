package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/**
 * One continuous stroke. Only the initial direction and actual forks require input.
 * Extending to the following fork belongs to the same undo step as choosing its arm.
 */
final class SurveyLinePreview {
    private record Step(List<Leg> path, Point target, List<List<Leg>> routes, boolean fork) {}
    private record Decision(int offset, int arm) {}

    private final StationSheet sheet;
    private final SurveyRails map;
    final Point start;
    private final List<Step> history = new ArrayList<>();
    private List<Leg> path = List.of();
    private List<List<Leg>> arms = List.of();
    private Point target;
    private Map<String, List<Leg>> visible = Map.of();
    private List<List<Leg>> routes = List.of();

    SurveyLinePreview(StationSheet sheet, Point start) {
        this.sheet = sheet;
        this.map = sheet.map();
        if (!sheet.isStation() || !sheet.endpoint(start))
            throw new IllegalArgumentException("请从进站信号机或站中心开始");
        this.start = start;
        advance();
        if (path.isEmpty() && arms.isEmpty()) throw new IllegalArgumentException("起端没有可通行的钢轨");
    }

    List<Leg> path() { return path; }
    List<List<Leg>> arms() { return arms; }
    Point target() { return target; }

    Point lastFork() {
        if (history.isEmpty() || !history.getLast().fork) return null;
        return tip(history.getLast().path);
    }

    private Point tip(List<Leg> legs) {
        if (legs.isEmpty()) return start;
        var last = legs.getLast();
        return map.pointAt(last.edge(), last.to());
    }

    Point tip() { return tip(path); }

    boolean complete() {
        if (path.isEmpty()) return false;
        return target == null ? map.entryAt(tip()) : PaperNetwork.matches(target, tip());
    }

    boolean blocked() { return !complete() && arms.isEmpty(); }

    /** A selected end only filters outgoing arms. It never decides between two viable routes. */
    private void advance() {
        extend();
        updateVisible();
    }

    // Index the union of complete walks still consistent with the pencil. An endpoint
    // inside a rail clips that rail too. Recompute only on a choice or undo, never on pan.
    private void updateVisible() {
        if (target == null) {
            visible = Map.of();
            return;
        }
        var ranges = new LinkedHashMap<String, List<Leg>>();
        for (var route : routes) {
            if (route.size() < path.size() || !route.subList(0, path.size()).equals(path)) continue;
            for (var leg : route) {
                var parts = ranges.computeIfAbsent(leg.edge(), k -> new ArrayList<>());
                // All walks use the same split graph, so intervals are identical or disjoint.
                var span = leg.from() < leg.to() ? leg : new Leg(leg.edge(), leg.to(), leg.from());
                if (!parts.contains(span)) parts.add(span);
            }
        }
        ranges.values().forEach(parts -> parts.sort(Comparator.comparingDouble(Leg::from)));
        visible = ranges;
    }

    boolean visible(Point p) {
        return target == null || visible.getOrDefault(p.edge(), List.of()).stream().anyMatch(l -> l.contains(p));
    }

    List<Leg> clip(List<Leg> legs) {
        if (target == null) return legs;
        var result = new ArrayList<Leg>();
        for (var leg : legs) {
            boolean forward = leg.from() < leg.to();
            var ranges = visible.getOrDefault(leg.edge(), List.of());
            for (var range : forward ? ranges : ranges.reversed()) {
                if (!leg.overlaps(range)) continue;
                double a = Math.max(Math.min(leg.from(), leg.to()), range.from());
                double b = Math.min(Math.max(leg.from(), leg.to()), range.to());
                result.add(new Leg(leg.edge(), forward ? a : b, forward ? b : a));
            }
        }
        return result;
    }

    private void extend() {
        while (!complete()) {
            var next = map.arms(start, path);
            if (target != null) {
                int index = path.size();
                next = next.stream().filter(arm -> routes.stream().anyMatch(route ->
                        route.size() > index && route.subList(0, index).equals(path)
                                && sameDirection(route.get(index), arm.getFirst()))).toList();
            }
            arms = next;
            if (arms.size() != 1) return;
            append(arms.getFirst());
        }
        arms = List.of();
    }

    private void append(List<Leg> arm) {
        var next = new ArrayList<>(path);
        for (var leg : arm) {
            if (target != null && leg.contains(target) && Math.abs(leg.from() - target.at()) > EPS) {
                next.add(new Leg(leg.edge(), leg.from(), target.at()));
                break;
            }
            next.add(leg);
        }
        path = List.copyOf(next);
    }

    void choose(int index) {
        if (index < 0 || index >= arms.size()) throw new IllegalArgumentException("接线已变化，请重新拖动");
        history.add(new Step(path, target, routes, true));
        append(arms.get(index));
        advance();
    }

    boolean drag(Point hit) {
        if (hit == null) return false;
        if (!history.isEmpty()) {
            var step = history.getLast();
            if (step.fork && offsets(step.path, hit).stream().anyMatch(d -> d < length(step.path) - EPS))
                return undo();
        }
        int index = -1;
        for (int i = 0; i < arms.size(); i++) {
            if (offsets(arms.get(i), hit).stream().noneMatch(d -> d > EPS)) continue;
            if (index >= 0) return false;
            index = i;
        }
        if (index < 0) return false;
        choose(index);
        return true;
    }

    void finish(Point end) {
        if (end == null || PaperNetwork.matches(start, end) || target != null && PaperNetwork.matches(target, end))
            return;
        if (!sheet.endpoint(end) || !map.entryAt(start) && !map.entryAt(end))
            throw new IllegalArgumentException("正线须连接两架进站机，或一架进站机与站中心");
        var before = new Step(path, target, routes, false);
        if (complete() && PaperNetwork.matches(tip(), end)) {
            // Releasing on the entry reached by a drag must not consume an extra undo.
            target = end;
            routes = List.of(path);
            updateVisible();
            return;
        }
        var at = offsets(path, end);
        if (at.size() == 1 && at.getFirst() > EPS) {
            path = List.of();
            target = end;
            append(before.path);
            routes = List.of(path);
            advance();
        } else {
            var viable = map.paths(start, end, first -> first.edge().equals(start.edge())
                                    && (!map.entryAt(start) || map.entryFaces(start, first.to() > first.from())),
                            last -> last.edge().equals(end.edge())).stream()
                    .filter(r -> r.size() > path.size() && r.subList(0, path.size()).equals(path))
                    .filter(r -> map.boundaries().stream().flatMap(p -> offsets(r, p).stream())
                            .noneMatch(d -> d > EPS && d < length(r) - EPS)).toList();
            if (viable.isEmpty()) throw new IllegalArgumentException("所选径路无法到达此终端");
            routes = viable;
            target = end;
            advance();
            if (blocked()) {
                restore(before);
                throw new IllegalArgumentException("所选径路无法到达此终端");
            }
        }
        history.add(before);
    }

    private void restore(Step step) {
        path = step.path;
        target = step.target;
        routes = step.routes;
        advance();
    }

    boolean undo() {
        if (history.isEmpty()) return false;
        restore(history.removeLast());
        return true;
    }

    /** Encode the traversed forks independently of which ones were resolved by an end click. */
    private List<Decision> decisions() {
        var result = new ArrayList<Decision>();
        for (int i = 0; i < path.size();) {
            var choices = map.arms(start, path.subList(0, i));
            int index = 0;
            while (index < choices.size() && !sameDirection(choices.get(index).getFirst(), path.get(i))) index++;
            if (index == choices.size()) throw new IllegalArgumentException("接线已变化，请重新拖动");
            if (choices.size() > 1) result.add(new Decision(i, index));
            i += choices.get(index).size();
        }
        return result;
    }

    String choices() {
        return decisions().stream().map(s -> Integer.toString(s.arm))
                .collect(java.util.stream.Collectors.joining(","));
    }

    /** Rebuild against the revision held by the server, never accept a path sent by the client. */
    static SurveyLinePreview replay(StationSheet sheet, Point start, String choices, Point end) {
        var stroke = new SurveyLinePreview(sheet, start);
        if (!choices.isEmpty())
            for (var choice : choices.split(",")) stroke.choose(Integer.parseInt(choice));
        stroke.finish(end);
        if (!stroke.complete() || !PaperNetwork.matches(stroke.tip(), end))
            throw new IllegalArgumentException("终端与所选径路不一致");
        return stroke;
    }

    String failure(boolean single, UUID replace) {
        return SurveyMainlines.drawingFailure(sheet.document, path, single, replace);
    }

    Route adopt(RouteService service, UUID replace) {
        var doc = sheet.document;
        if (!complete()) throw new IllegalArgumentException("正线尚未接通");
        if (doc.lines.stream().noneMatch(l -> l.id().equals(service.line())))
            throw new IllegalArgumentException("请先登记线路");
        Route route = replace == null ? new Route(service) : doc.routes.stream()
                .filter(r -> r.id.equals(replace) && r.service.line().equals(service.line())).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("原正线已改变，请重新选择")).copy();
        var error = failure(service.singleTrack(), replace);
        if (!error.isEmpty()) throw new IllegalArgumentException(error);
        if (doc.routes.stream().anyMatch(r -> !r.path().isEmpty() && !r.id.equals(route.id)
                && r.service.line().equals(service.line()) && r.service.pass() == service.pass()
                && (samePath(doc.map, r.path(), doc.map, path)
                    || (service.singleTrack() || r.service.singleTrack())
                            && samePath(doc.map, r.path(), doc.map, reverse(path)))))
            throw new IllegalArgumentException("该次经过已登记此正线");
        var plan = new RoutePlan();
        plan.start = new Waypoint(start);
        plan.end = new Waypoint(tip());
        plan.path = List.copyOf(path);
        for (var fork : decisions()) {
            var leg = path.get(fork.offset);
            plan.via.add(new Waypoint(map.pointAt(leg.edge(), (leg.from() + leg.to()) / 2)));
        }
        if (RouteMileage.overlapHeading(route.path(), path) < 0)
            RouteMileage.reverseInPlace(route);
        route.service = service;
        route.adopted = plan;
        route.draft = null;
        route.section = null;
        for (var mark : route.mileage)
            if (mark.point != null && offsets(path, mark.point).isEmpty()) mark.pending = true;
        for (var ref : route.references)
            if (ref.point != null && offsets(path, ref.point).isEmpty()) ref.pending = true;
        route.declarations.removeIf(d -> !PaperNetwork.matches(d.local, start) && !PaperNetwork.matches(d.local, tip()));
        var candidate = doc.copy();
        candidate.routes.removeIf(r -> r.id.equals(route.id));
        candidate.routes.add(route);
        var conflict = SurveyMainlines.conflicts(candidate, Route::sign).get(route.id);
        if (conflict != null) throw new IllegalArgumentException(conflict);
        doc.routes.removeIf(r -> r.id.equals(route.id));
        doc.routes.add(route);
        sheet.restoreChoice(service);
        doc.selection.route = route.id;
        return route;
    }
}
