package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Single source of truth for globally fixed mileage orientation (increasing = DOWN/+1,
 * decreasing = UP/-1), automatic route orientation, cross-sheet propagation for single-track
 * (BOTH) routes, and deterministic projection of oriented BOTH routes into DOWN/UP logical views.
 */
public final class RouteMileage {
    private RouteMileage() {}

    public static final String MISSING_BOTH_MARKS = "单线正线缺少至少两个公里标，无法确定上下行方向";
    public static final String MISSING_BOTH_BAND_MARKS = "单线正线缺少至少两个公里标，无法确定上下行发码方向";
    public static final String CONFLICT_SAME_POS = "同一位置存在冲突的公里标";
    public static final String CONFLICT_DUPLICATE_KM = "不同位置存在相同的公里标，无法确定上下行方向";
    public static final String CONFLICT_NON_MONOTONIC = "公里标非单调变化，无法确定上下行方向";
    public static final String CONFLICT_NEIGHBOR = "相邻图幅的公里标方向冲突，无法确定单线上下行方向";

    public enum Orientation {
        UNKNOWN,
        INCREASING,
        DECREASING,
        CONFLICT
    }

    public record Result(Orientation orientation, List<Leg> path, boolean reversed, String problem) {
        public Result {
            path = path == null ? List.of() : List.copyOf(path);
            problem = problem == null ? "" : problem;
        }

        public boolean oriented() {
            return orientation == Orientation.INCREASING || orientation == Orientation.DECREASING;
        }

        public boolean conflict() {
            return orientation == Orientation.CONFLICT;
        }

        public int sign() {
            return switch (orientation) {
                case INCREASING -> 1;
                case DECREASING -> -1;
                default -> 0;
            };
        }
    }

    public record RouteKey(UUID sheetId, UUID routeId) {}

    public record Oriented(
            List<SurveyDocument> documents,
            Map<RouteKey, Result> results,
            Map<UUID, String> routeProblems) {
        public Result result(SurveyDocument doc, Route route) {
            return results.getOrDefault(
                    new RouteKey(doc.id, route.id),
                    new Result(Orientation.UNKNOWN, List.of(), false, ""));
        }

        public Result result(UUID sheetId, UUID routeId) {
            return results.getOrDefault(
                    new RouteKey(sheetId, routeId),
                    new Result(Orientation.UNKNOWN, List.of(), false, ""));
        }
    }

    public static Orientation desired(RouteService.Direction direction) {
        return direction == RouteService.Direction.UP
                ? Orientation.DECREASING
                : Orientation.INCREASING;
    }

    public static UUID derivedId(UUID routeId, RouteService.Direction direction) {
        if (direction == RouteService.Direction.BOTH)
            throw new IllegalArgumentException("Derived route direction must be DOWN or UP");
        return UUID.nameUUIDFromBytes(
                (routeId + "/" + direction.name()).getBytes(StandardCharsets.UTF_8));
    }

    /** Measure mileage monotonicity strictly along the supplied directed path. */
    public static Result measure(List<Leg> path, List<MileageMark> marks) {
        if (path == null || path.isEmpty() || marks == null || marks.isEmpty())
            return new Result(Orientation.UNKNOWN, path == null ? List.of() : path, false, "");
        var axis = PaperMileage.Axis.of(path);
        record Sample(double pos, long mm) {}
        var raw = new ArrayList<Sample>();
        for (var mark : marks) {
            if (mark.pending || mark.point == null) continue;
            var at = offsets(path, mark.point);
            if (at.size() != 1) continue;
            raw.add(new Sample(axis.position(at.getFirst()), mark.millimetres));
        }
        if (raw.isEmpty()) return new Result(Orientation.UNKNOWN, path, false, "");
        raw.sort(Comparator.comparingDouble(Sample::pos));
        var samples = new ArrayList<Sample>();
        for (var sample : raw) {
            if (!samples.isEmpty() && Math.abs(sample.pos - samples.getLast().pos) <= EPS) {
                if (sample.mm != samples.getLast().mm)
                    return new Result(Orientation.CONFLICT, path, false, CONFLICT_SAME_POS);
                continue;
            }
            samples.add(sample);
        }
        if (samples.size() < 2) return new Result(Orientation.UNKNOWN, path, false, "");
        int trend = 0;
        for (int i = 1; i < samples.size(); i++) {
            int step = Long.compare(samples.get(i).mm, samples.get(i - 1).mm);
            if (step == 0)
                return new Result(Orientation.CONFLICT, path, false, CONFLICT_DUPLICATE_KM);
            if (trend == 0) trend = step;
            else if (step != trend)
                return new Result(Orientation.CONFLICT, path, false, CONFLICT_NON_MONOTONIC);
        }
        return new Result(
                trend > 0 ? Orientation.INCREASING : Orientation.DECREASING, path, false, "");
    }

    /** Orient an adopted route in place to match the globally fixed mileage convention. */
    public static Result orient(Route route) {
        return orient(route, null);
    }

    /**
     * Orient a route in place. Adopted routes reverse start/end/via/path when marks run opposite
     * to the canonical direction; annotation-only interval routes resolve a unique boundary-free
     * path and flip {@code route.section} when present.
     */
    public static Result orient(Route route, SurveyRails map) {
        if (route == null || route.editing() || route.pending())
            return new Result(Orientation.UNKNOWN, List.of(), false, "");
        if (route.adopted != null) {
            if (route.adopted.path.isEmpty())
                return new Result(Orientation.UNKNOWN, List.of(), false, "");
            var measured = measure(route.adopted.path, route.mileage);
            if (!measured.oriented()) return measured;
            var target = desired(route.service.direction());
            if (measured.orientation() == target) return measured;
            reverseInPlace(route);
            return new Result(target, route.adopted.path, true, "");
        }
        if (map == null) return new Result(Orientation.UNKNOWN, List.of(), false, "");
        var found = resolveAnnotation(map, route);
        if (found.conflict()) return found;
        var path = found.path();
        if (path.isEmpty()) return new Result(Orientation.UNKNOWN, List.of(), false, "");
        var measured = measure(path, route.mileage);
        if (!measured.oriented()) return new Result(measured.orientation(), path, false, measured.problem());
        var target = desired(route.service.direction());
        if (measured.orientation() == target) return new Result(target, path, false, "");
        var reversed = SurveyRails.reverse(path);
        if (route.section != null && !route.section.pending())
            route.section = new RouteSection(route.section.end(), route.section.start(), false);
        return new Result(target, reversed, true, "");
    }

    private static Result resolveAnnotation(SurveyRails map, Route route) {
        if (route.section != null) {
            if (route.section.pending())
                return new Result(Orientation.UNKNOWN, List.of(), false, "");
            var path = uniquePath(map, route.section.start(), route.section.end());
            return new Result(Orientation.UNKNOWN, path, false, "");
        }
        var byKey = new LinkedHashMap<String, MileageMark>();
        for (var mark : route.mileage) {
            if (mark.pending || mark.point == null) continue;
            var prior = byKey.putIfAbsent(mark.point.key(), mark);
            if (prior != null && prior.millimetres != mark.millimetres)
                return new Result(Orientation.CONFLICT, List.of(), false, CONFLICT_SAME_POS);
        }
        if (byKey.size() < 2) return new Result(Orientation.UNKNOWN, List.of(), false, "");
        var marks =
                byKey.values().stream()
                        .sorted(Comparator.comparingLong(MileageMark::millimetres))
                        .toList();
        for (int i = 1; i < marks.size(); i++)
            if (marks.get(i).millimetres == marks.get(i - 1).millimetres)
                return new Result(Orientation.CONFLICT, List.of(), false, CONFLICT_DUPLICATE_KM);
        // Fast path: extreme mileage marks span the unique boundary-free track.
        var span = uniquePath(map, marks.getFirst().point, marks.getLast().point);
        if (!span.isEmpty() && coversAll(span, marks))
            return new Result(Orientation.UNKNOWN, span, false, "");
        // Non-monotonic case: check whether any pair spans all marks along one unique simple path.
        for (int i = 0; i < marks.size(); i++)
            for (int j = i + 1; j < marks.size(); j++) {
                var candidate = uniquePath(map, marks.get(i).point, marks.get(j).point);
                if (!candidate.isEmpty() && coversAll(candidate, marks))
                    return new Result(Orientation.UNKNOWN, candidate, false, "");
            }
        return new Result(Orientation.UNKNOWN, List.of(), false, "");
    }

    private static boolean coversAll(List<Leg> path, List<MileageMark> marks) {
        for (var mark : marks) if (offsets(path, mark.point).size() != 1) return false;
        return true;
    }

    private static List<Leg> uniquePath(SurveyRails map, Point start, Point end) {
        var paths = map.paths(start, end, first -> true, last -> true);
        if (paths.size() != 1) return List.of();
        var path = paths.getFirst();
        double total = SurveyRails.length(path);
        for (var cut : map.boundaries())
            for (var at : offsets(path, cut)) if (at > EPS && at < total - EPS) return List.of();
        return path;
    }

    /** Reverse a route's adopted geometry and section endpoints in place, preserving all marks. */
    public static void reverseInPlace(Route route) {
        if (route.adopted != null) {
            var plan = route.adopted;
            var start = plan.start;
            plan.start = plan.end;
            plan.end = start;
            Collections.reverse(plan.via);
            plan.path = List.copyOf(SurveyRails.reverse(plan.path));
        }
        if (route.section != null && !route.section.pending())
            route.section = new RouteSection(route.section.end(), route.section.start(), false);
    }

    /** Copy documents, orient every route locally, and propagate orientation to unoriented BOTH routes. */
    public static Oriented orientAll(List<SurveyDocument> source) {
        var docs = source.stream().map(SurveyDocument::copy).toList();
        var results = new LinkedHashMap<RouteKey, Result>();
        record Entry(SurveyDocument doc, Route route, RouteKey key) {}
        var entries = new ArrayList<Entry>();
        var byKey = new HashMap<RouteKey, Entry>();

        for (var doc : docs) {
            for (var route : doc.routes) {
                var key = new RouteKey(doc.id, route.id);
                var result = orient(route, doc.map);
                results.put(key, result);
                var entry = new Entry(doc, route, key);
                entries.add(entry);
                byKey.put(key, entry);
            }
        }

        // Propagate orientation strictly among BOTH routes on the same dimension and line.
        boolean changed = true;
        while (changed) {
            changed = false;
            var claims = new ArrayList<Claim>();
            for (var a : entries) {
                if (a.route.service.direction() != RouteService.Direction.BOTH) continue;
                var resA = results.get(a.key);
                if (!resA.oriented() || resA.path().isEmpty()) continue;
                var pathA = resA.path();
                var startA = pointOf(a.doc.map, pathA, true);
                var endA = pointOf(a.doc.map, pathA, false);
                boolean startPosA = pathA.getFirst().to() > pathA.getFirst().from();
                boolean endPosA = pathA.getLast().to() > pathA.getLast().from();

                // Direct boundary contact and physical overlap on same dimension & line.
                for (var b : entries) {
                    if (b == a || !a.route.service.equals(b.route.service)
                            || !a.doc.dimension.equals(b.doc.dimension)) continue;
                    var resB = results.get(b.key);
                    if (resB.conflict() || resB.path().isEmpty()) continue;
                    var pathB = resB.path();
                    var startB = pointOf(b.doc.map, pathB, true);
                    var endB = pointOf(b.doc.map, pathB, false);
                    boolean startPosB = pathB.getFirst().to() > pathB.getFirst().from();
                    boolean endPosB = pathB.getLast().to() > pathB.getLast().from();

                    Boolean flip = null;
                    if (continues(a.doc.map, endA, endPosA, b.doc.map, startB, startPosB)) flip = false;
                    else if (continues(a.doc.map, endA, endPosA, b.doc.map, endB, !endPosB)) flip = true;
                    else if (continues(a.doc.map, startA, startPosA, b.doc.map, endB, endPosB)) flip = false;
                    else if (continues(a.doc.map, startA, startPosA, b.doc.map, startB, !startPosB)) flip = true;
                    else {
                        int overlapDir = overlapHeading(pathA, pathB);
                        if (overlapDir > 0) flip = false;
                        else if (overlapDir < 0) flip = true;
                    }
                    if (flip != null) claims.add(new Claim(a.key, b.key, flip));
                }

                // Propagate across unannotated interval sheets in the same dimension.
                propagateThroughIntervals(
                        docs, a.key, results, claims, a.doc, a.route, endA, endPosA, true);
                propagateThroughIntervals(
                        docs, a.key, results, claims, a.doc, a.route, startA, !startPosA, false);
            }

            // Compare all calibrated neighbours before using any of them to orient other sheets.
            // The absolute mileage can jump at a boundary. Only a reversal is contradictory.
            var conflicts = new HashSet<RouteKey>();
            for (var claim : claims) {
                if (claim.flip && results.get(claim.target).oriented()) {
                    conflicts.add(claim.source);
                    conflicts.add(claim.target);
                }
            }
            for (var key : conflicts) {
                var prev = results.get(key);
                results.put(key, new Result(Orientation.CONFLICT, prev.path(), prev.reversed(), CONFLICT_NEIGHBOR));
            }
            var suggestions = new HashMap<RouteKey, Set<Boolean>>();
            for (var claim : claims) {
                var target = results.get(claim.target);
                if (!conflicts.contains(claim.source) && !target.oriented() && !target.conflict())
                    suggestions.computeIfAbsent(claim.target, k -> new HashSet<>()).add(claim.flip);
            }
            for (var entry : suggestions.entrySet()) {
                var key = entry.getKey();
                var set = entry.getValue();
                var target = byKey.get(key);
                var prev = results.get(key);
                if (set.size() > 1) {
                    results.put(key, new Result(Orientation.CONFLICT, prev.path(), false, CONFLICT_NEIGHBOR));
                    changed = true;
                } else if (set.size() == 1) {
                    boolean flip = set.iterator().next();
                    var path = flip ? SurveyRails.reverse(prev.path()) : prev.path();
                    if (flip) reverseInPlace(target.route);
                    results.put(key, new Result(Orientation.INCREASING, path, flip, ""));
                    changed = true;
                }
            }
        }

        var problems = new LinkedHashMap<UUID, String>();
        for (var entry : entries) {
            var res = results.get(entry.key);
            if (res.conflict()) problems.put(entry.route.id, res.problem());
            else if (entry.route.service.direction() == RouteService.Direction.BOTH
                    && !res.oriented()
                    && !entry.route.editing()
                    && !entry.route.pending()
                    && !(isAutoIntervalAnnotation(entry.doc, entry.route, res)
                            && connectedToOrientedBoth(
                                    docs, results, entry.doc, entry.route)))
                problems.put(entry.route.id, MISSING_BOTH_MARKS);
        }
        return new Oriented(List.copyOf(docs), Map.copyOf(results), Map.copyOf(problems));
    }

    private static boolean connectedToOrientedBoth(
            List<SurveyDocument> docs,
            Map<RouteKey, Result> results,
            SurveyDocument targetDoc,
            Route targetRoute) {
        if (targetDoc.map == null || targetDoc.map.boundaries().isEmpty()) return false;
        var line = targetRoute.service.line();
        var orientedEndpoints = new HashSet<String>();
        for (var doc : docs) {
            if (!doc.dimension.equals(targetDoc.dimension) || doc.map == null) continue;
            for (var route : doc.routes) {
                if (route.service.direction() != RouteService.Direction.BOTH
                        || !route.service.line().equals(line)) continue;
                var res = results.get(new RouteKey(doc.id, route.id));
                if (res == null || !res.oriented() || res.path().isEmpty()) continue;
                var start = pointOf(doc.map, res.path(), true);
                var end = pointOf(doc.map, res.path(), false);
                if (start != null) orientedEndpoints.add(start.key());
                if (end != null) orientedEndpoints.add(end.key());
            }
        }
        if (orientedEndpoints.isEmpty()) return false;

        var targetComponents = targetDoc.map.components();
        var markComponents = new HashSet<Integer>();
        for (var mark : targetRoute.mileage) {
            if (mark.pending || mark.point == null) continue;
            var rail = targetDoc.map.rail(mark.point);
            if (rail != null) {
                var comp = targetComponents.get(rail.a());
                if (comp != null) markComponents.add(comp);
            }
        }
        if (markComponents.isEmpty()) return false;

        var queue = new ArrayDeque<Point>();
        var visited = new HashSet<String>();
        for (var boundary : targetDoc.map.boundaries()) {
            var rail = targetDoc.map.rail(boundary);
            if (rail == null || !markComponents.contains(targetComponents.get(rail.a()))) continue;
            if (visited.add(boundary.key())) queue.add(boundary);
        }
        while (!queue.isEmpty()) {
            var current = queue.removeFirst();
            if (orientedEndpoints.contains(current.key())) return true;
            for (var doc : docs) {
                if (doc == targetDoc
                        || doc.stationId() != null
                        || doc.map == null
                        || !doc.dimension.equals(targetDoc.dimension)) continue;
                var start =
                        doc.map.boundaries().stream()
                                .filter(p -> PaperNetwork.matches(p, current))
                                .findFirst()
                                .orElse(null);
                if (start == null) continue;
                var startRail = doc.map.rail(start);
                if (startRail == null) continue;
                var components = doc.map.components();
                var startComp = components.get(startRail.a());
                if (startComp == null) continue;
                for (var end : doc.map.boundaries()) {
                    if (PaperNetwork.matches(end, start)) continue;
                    var endRail = doc.map.rail(end);
                    if (endRail == null || !startComp.equals(components.get(endRail.a()))) continue;
                    if (visited.add(end.key())) queue.add(end);
                }
            }
        }
        return false;
    }

    private record Claim(RouteKey source, RouteKey target, boolean flip) {}

    // Neighbouring sheets can use opposite local coordinates for the same physical boundary.
    private static boolean continues(
            SurveyRails a, Point p, boolean forward, SurveyRails b, Point q, boolean nextForward) {
        if (!PaperNetwork.matches(p, q)) return false;
        if (p.edge().equals(q.edge())) return forward == nextForward;
        var left = a.pointAt(p.edge(), p.at());
        var right = b.pointAt(q.edge(), q.at());
        if (left == null || right == null) return false;
        double dot = a.tangent(left).dot(b.tangent(right));
        return forward == nextForward ? dot > 0 : dot < 0;
    }

    private static void propagateThroughIntervals(
            List<SurveyDocument> docs,
            RouteKey origin,
            Map<RouteKey, Result> results,
            List<Claim> claims,
            SurveyDocument originDoc,
            Route originRoute,
            Point originPoint,
            boolean outgoingPositive,
            boolean fromEnd) {
        if (originPoint == null) return;
        record Step(SurveyRails map, Point point, boolean positive) {}
        var queue = new ArrayDeque<Step>();
        var visited = new HashSet<String>();
        queue.add(new Step(originDoc.map, originPoint, outgoingPositive));
        visited.add(originPoint.key() + "/" + outgoingPositive);
        while (!queue.isEmpty()) {
            var step = queue.removeFirst();
            for (var doc : docs) {
                if (doc.stationId() != null
                        || doc.map == null
                        || !doc.dimension.equals(originDoc.dimension)) continue;
                var start =
                        doc.map.boundaries().stream()
                                .filter(p -> PaperNetwork.matches(p, step.point))
                                .findFirst()
                                .orElse(null);
                if (start == null) continue;
                for (var end : doc.map.boundaries()) {
                    if (PaperNetwork.matches(end, start)) continue;
                    var paths =
                            doc.map.paths(
                                    start,
                                    end,
                                    l ->
                                            l.edge().equals(start.edge())
                                                    && continues(step.map, step.point, step.positive,
                                                            doc.map, start, l.to() > l.from()),
                                    l -> true);
                    if (paths.size() != 1) continue;
                    var path = paths.getFirst();
                    double len = SurveyRails.length(path);
                    if (doc.map.boundaries().stream()
                            .flatMap(p -> offsets(path, p).stream())
                            .anyMatch(at -> at > EPS && at < len - EPS)) continue;
                    var directedPath = fromEnd ? path : SurveyRails.reverse(path);
                    boolean nextPos = path.getLast().to() > path.getLast().from();
                    for (var targetDoc : docs) {
                        if (!targetDoc.dimension.equals(originDoc.dimension)) continue;
                        for (var route : targetDoc.routes) {
                            if (!route.service.equals(originRoute.service)) continue;
                            var key = new RouteKey(targetDoc.id, route.id);
                            if (origin.equals(key)) continue;
                            var res = results.get(key);
                            if (res.conflict() || res.path().isEmpty()) continue;
                            var pathB = res.path();
                            if (targetDoc == doc) {
                                int dir = overlapHeading(directedPath, pathB);
                                if (dir != 0)
                                    claims.add(new Claim(origin, key, dir < 0));
                            } else if (targetDoc != originDoc) {
                                var startB = pointOf(targetDoc.map, pathB, true);
                                var endB = pointOf(targetDoc.map, pathB, false);
                                boolean startPosB = pathB.getFirst().to() > pathB.getFirst().from();
                                boolean endPosB = pathB.getLast().to() > pathB.getLast().from();
                                if (continues(doc.map, end, nextPos, targetDoc.map, startB, startPosB))
                                    claims.add(new Claim(origin, key, !fromEnd));
                                else if (continues(doc.map, end, nextPos, targetDoc.map, endB, !endPosB))
                                    claims.add(new Claim(origin, key, fromEnd));
                            }
                        }
                    }
                    boolean hitsStation =
                            docs.stream()
                                    .anyMatch(
                                            d ->
                                                    d.stationId() != null
                                                            && d.map != null
                                                            && d.dimension.equals(originDoc.dimension)
                                                            && d.map.entryAt(end));
                    String nextKey = end.key() + "/" + nextPos;
                    if (!hitsStation && visited.add(nextKey)) queue.add(new Step(doc.map, end, nextPos));
                }
            }
        }
    }

    private static int overlapHeading(List<Leg> a, List<Leg> b) {
        int seen = 0;
        for (var la : a)
            for (var lb : b) {
                if (!la.edge().equals(lb.edge())) continue;
                double lo = Math.max(Math.min(la.from(), la.to()), Math.min(lb.from(), lb.to()));
                double hi = Math.min(Math.max(la.from(), la.to()), Math.max(lb.from(), lb.to()));
                if (hi - lo <= EPS) continue;
                int dir = (la.to() > la.from()) == (lb.to() > lb.from()) ? 1 : -1;
                if (seen == 0) seen = dir;
                else if (seen != dir) return 0;
            }
        return seen;
    }

    private static Point pointOf(SurveyRails map, List<Leg> path, boolean start) {
        if (map == null || path.isEmpty()) return null;
        var leg = start ? path.getFirst() : path.getLast();
        double at = start ? leg.from() : leg.to();
        for (var boundary : map.boundaries())
            if (boundary.edge().equals(leg.edge()) && Math.abs(boundary.at() - at) <= EPS)
                return boundary;
        return map.pointAt(leg.edge(), at);
    }

    /** Orient and project a single document into directed DOWN/UP routes (idempotent). */
    public static SurveyDocument orientAndProject(SurveyDocument source) {
        var oriented = orientAll(List.of(source));
        return projectDirected(oriented.documents().getFirst(), oriented);
    }

    /**
     * Expand oriented BOTH routes into deterministic DOWN (canonical, +1) and UP (reversed, -1)
     * routes. Unoriented or conflicting BOTH routes are omitted so downstream never guesses, while
     * non-conflicting unsectioned interval mileage annotations are retained for attachment once the
     * interval's physical path and direction are resolved from oriented stations. All output routes
     * have references targeting projected BOTH routes rewritten to the matching derived ID.
     */
    public static SurveyDocument projectDirected(SurveyDocument source, Oriented oriented) {
        var out = source.copy();
        var projectedBothIds = new HashSet<UUID>();
        for (var r : source.routes) {
            if (r.service.direction() != RouteService.Direction.BOTH) continue;
            if (canProjectBoth(source, r, oriented.result(source, r))) projectedBothIds.add(r.id);
        }
        out.routes.clear();
        for (var route : source.routes) {
            if (route.service.direction() != RouteService.Direction.BOTH) {
                var copy = route.copy();
                remapReferences(copy, projectedBothIds, copy.service.direction());
                out.routes.add(copy);
                continue;
            }
            var res = oriented.result(source, route);
            if (!projectedBothIds.contains(route.id)) continue;

            var down = route.copy();
            down.id = derivedId(route.id, RouteService.Direction.DOWN);
            down.service =
                    new RouteService(
                            route.service.line(), RouteService.Direction.DOWN, route.service.pass());
            if (down.adopted != null && res.orientation() == Orientation.DECREASING)
                reverseInPlace(down);
            remapReferences(down, projectedBothIds, RouteService.Direction.DOWN);
            out.routes.add(down);

            var up = route.copy();
            up.id = derivedId(route.id, RouteService.Direction.UP);
            up.service =
                    new RouteService(
                            route.service.line(), RouteService.Direction.UP, route.service.pass());
            if (up.adopted != null && res.orientation() == Orientation.INCREASING)
                reverseInPlace(up);
            else if (up.adopted == null && up.section != null && !up.section.pending()
                    && res.orientation() == Orientation.INCREASING)
                up.section = new RouteSection(up.section.end(), up.section.start(), false);
            remapReferences(up, projectedBothIds, RouteService.Direction.UP);
            out.routes.add(up);
        }
        return out;
    }

    private static boolean canProjectBoth(SurveyDocument source, Route route, Result res) {
        if (res.conflict()) return false;
        if (res.oriented() && !res.path().isEmpty()) return true;
        return isAutoIntervalAnnotation(source, route, res);
    }

    private static boolean isAutoIntervalAnnotation(SurveyDocument source, Route route, Result res) {
        return source.stationId() == null
                && route.adopted == null
                && route.section == null
                && !route.editing()
                && !route.pending()
                && !res.conflict()
                && route.mileage.stream().anyMatch(m -> !m.pending && m.point != null);
    }

    private static void remapReferences(
            Route route, Set<UUID> bothIds, RouteService.Direction direction) {
        for (var ref : route.references)
            if (ref.source != null && ref.source.visit != null && bothIds.contains(ref.source.visit))
                ref.source.visit = derivedId(ref.source.visit, direction);
    }
}
