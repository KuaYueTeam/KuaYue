package cn.kycraft.kuayue.interlocking.plan;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.AreaKind;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.ToDoubleFunction;

/**
 * Pure graph-theoretic decomposition of a managed {@link AreaKind#STATION} sheet into connected
 * components of {@code G \ E_stock}. Interval sheets produce zero zones.
 */
public final class SwitchZones {
    private SwitchZones() {}

    public record SwitchZone(
            String id,
            String area,
            int index,
            String name,
            Set<String> vertices,
            Set<String> spans,
            Set<String> tracks,
            Set<String> points,
            Set<String> signals,
            Set<String> stockVertices,
            Set<String> outerVertices,
            Map<String, Integer> distStock,
            Map<String, Integer> distOuter) {
        public SwitchZone {
            vertices = Set.copyOf(vertices);
            spans = Set.copyOf(spans);
            tracks = Set.copyOf(tracks);
            points = Set.copyOf(points);
            signals = Set.copyOf(signals);
            stockVertices = Set.copyOf(stockVertices);
            outerVertices = Set.copyOf(outerVertices);
            distStock = Map.copyOf(distStock);
            distOuter = Map.copyOf(distOuter);
        }

        public int distStock(String vertex) {
            return distStock.getOrDefault(vertex, Integer.MAX_VALUE / 4);
        }

        public int distOuter(String vertex) {
            return distOuter.getOrDefault(vertex, Integer.MAX_VALUE / 4);
        }
    }

    private record RawZone(
            String minKey,
            Set<String> vertices,
            Set<String> spans,
            Set<String> tracks,
            Set<String> points,
            Set<String> signals,
            Set<String> stockVertices,
            Set<String> outerVertices,
            Map<String, Integer> distStock,
            Map<String, Integer> distOuter,
            double sortX) {}

    public static List<SwitchZone> decompose(InterlockingPlan plan, String area) {
        return decompose(plan, area, "", null);
    }

    public static List<SwitchZone> decompose(
            InterlockingPlan plan, String area, String prefix, ToDoubleFunction<Vec3> xOf) {
        if (plan.areaKinds.get(area) != AreaKind.STATION) return List.of();
        ToDoubleFunction<Vec3> proj = xOf != null ? xOf : defaultProjection(plan, area);

        var stockTracks = new HashSet<String>();
        for (var d : plan.devices.values())
            if (d.kind() == Kind.STOCK && area.equals(d.area()))
                stockTracks.addAll(plan.members.getOrDefault(d.id(), List.of()));

        var fullAdj = new LinkedHashMap<String, Set<String>>();
        var nonStockAdj = new LinkedHashMap<String, List<String>>();
        var stockVerticesAll = new HashSet<String>();
        var allVertices = new LinkedHashSet<String>();
        var vertexPos = new HashMap<String, Vec3>();

        for (var span : plan.spans.values()) {
            if (!area.equals(span.area())) continue;
            var ends = plan.ends.get(span.id());
            if (ends == null) continue;
            allVertices.add(ends.a());
            allVertices.add(ends.b());
            if (!span.line().isEmpty()) {
                vertexPos.putIfAbsent(ends.a(), span.line().getFirst());
                vertexPos.putIfAbsent(ends.b(), span.line().getLast());
            }
            fullAdj.computeIfAbsent(ends.a(), k -> new LinkedHashSet<>()).add(span.id());
            fullAdj.computeIfAbsent(ends.b(), k -> new LinkedHashSet<>()).add(span.id());
            if (stockTracks.contains(span.track())) {
                stockVerticesAll.add(ends.a());
                stockVerticesAll.add(ends.b());
            } else {
                nonStockAdj.computeIfAbsent(ends.a(), k -> new ArrayList<>()).add(span.id());
                nonStockAdj.computeIfAbsent(ends.b(), k -> new ArrayList<>()).add(span.id());
            }
        }

        var pointsByVertex = new LinkedHashMap<String, List<String>>();
        var signalsByVertex = new LinkedHashMap<String, List<String>>();
        for (var d : plan.devices.values()) {
            if (!area.equals(d.area())) continue;
            String site = plan.sites.get(d.id());
            if (site == null) continue;
            if (d.kind() == Kind.POINTS) {
                pointsByVertex.computeIfAbsent(site, k -> new ArrayList<>()).add(d.id());
                allVertices.add(site);
                vertexPos.putIfAbsent(site, d.point());
            } else if (d.kind() == Kind.SIGNAL && !plan.external.contains(d.id())) {
                signalsByVertex.computeIfAbsent(site, k -> new ArrayList<>()).add(d.id());
                allVertices.add(site);
                vertexPos.putIfAbsent(site, d.point());
            }
        }

        var seenVertices = new HashSet<String>();
        var raw = new ArrayList<RawZone>();
        for (var seed : allVertices) {
            if (!seenVertices.add(seed)) continue;
            var vertices = new LinkedHashSet<String>();
            var spans = new LinkedHashSet<String>();
            var queue = new ArrayDeque<String>();
            queue.add(seed);
            vertices.add(seed);
            while (!queue.isEmpty()) {
                var v = queue.poll();
                for (var spanId : nonStockAdj.getOrDefault(v, List.of())) {
                    spans.add(spanId);
                    var ends = plan.ends.get(spanId);
                    var next = ends.a().equals(v) ? ends.b() : ends.a();
                    if (seenVertices.add(next)) {
                        vertices.add(next);
                        queue.add(next);
                    }
                }
            }
            var points = new LinkedHashSet<String>();
            var signals = new LinkedHashSet<String>();
            for (var v : vertices) {
                points.addAll(pointsByVertex.getOrDefault(v, List.of()));
                signals.addAll(signalsByVertex.getOrDefault(v, List.of()));
            }
            if (points.isEmpty()
                    && spans.isEmpty()
                    && signals.stream().noneMatch(sig -> plan.signals.get(sig).entry())) continue;

            var tracks = new LinkedHashSet<String>();
            for (var s : spans) tracks.add(plan.spans.get(s).track());

            var stockV = new LinkedHashSet<String>();
            for (var v : vertices) if (stockVerticesAll.contains(v)) stockV.add(v);
            if (stockV.isEmpty())
                for (var sig : signals)
                    if (plan.signals.get(sig).kind() == SignalKind.EXIT)
                        stockV.add(plan.sites.get(sig));

            var outerV = new LinkedHashSet<String>();
            for (var v : vertices) {
                if (stockV.contains(v)) continue;
                boolean hasEntry =
                        signalsByVertex.getOrDefault(v, List.of()).stream()
                                .anyMatch(sig -> plan.signals.get(sig).entry());
                boolean deadEnd = fullAdj.getOrDefault(v, Set.of()).size() <= 1;
                if (hasEntry || deadEnd) outerV.add(v);
            }

            var distStock = bfs(vertices, nonStockAdj, plan, stockV);
            var distOuter = bfs(vertices, nonStockAdj, plan, outerV);

            String minKey =
                    java.util.stream.Stream.concat(points.stream(), signals.stream())
                            .min(String::compareTo)
                            .orElse(seed);
            double sumX = 0;
            int countX = 0;
            for (var v : vertices) {
                var pos = vertexPos.get(v);
                if (pos != null) {
                    sumX += proj.applyAsDouble(pos);
                    countX++;
                }
            }
            double sortX = countX == 0 ? 0 : sumX / countX;
            raw.add(
                    new RawZone(
                            minKey,
                            vertices,
                            spans,
                            tracks,
                            points,
                            signals,
                            stockV,
                            outerV,
                            distStock,
                            distOuter,
                            sortX));
        }

        raw.sort(Comparator.comparingDouble(RawZone::sortX).thenComparing(RawZone::minKey));
        var result = new ArrayList<SwitchZone>(raw.size());
        String pfx = prefix == null || prefix.isBlank() ? "" : prefix + " ";
        for (int i = 0; i < raw.size(); i++) {
            var r = raw.get(i);
            String label = raw.size() == 1 ? pfx + "方向组合" : pfx + "岔区 " + (i + 1);
            result.add(
                    new SwitchZone(
                            InterlockingPlan.key(area + "/zone/" + r.minKey),
                            area,
                            i,
                            label,
                            r.vertices,
                            r.spans,
                            r.tracks,
                            r.points,
                            r.signals,
                            r.stockVertices,
                            r.outerVertices,
                            r.distStock,
                            r.distOuter));
        }
        return List.copyOf(result);
    }

    /** True when the zone's stock-track vertices sit to the left of its outer vertices. */
    public static boolean stockLeft(
            SwitchZone zone, InterlockingPlan plan, ToDoubleFunction<Vec3> xOf) {
        if (zone.stockVertices().isEmpty() || zone.outerVertices().isEmpty()) return false;
        ToDoubleFunction<Vec3> proj = xOf != null ? xOf : defaultProjection(plan, zone.area());
        var pos = vertexPositions(plan, zone.area());
        double stockX = meanX(zone.stockVertices(), pos, proj);
        double outerX = meanX(zone.outerVertices(), pos, proj);
        if (Double.isNaN(stockX) || Double.isNaN(outerX)) return false;
        return stockX < outerX;
    }

    public static ToDoubleFunction<Vec3> defaultProjection(InterlockingPlan plan, String area) {
        var axis = stockAxis(plan, area);
        return p -> p.dot(axis);
    }

    private static Vec3 stockAxis(InterlockingPlan plan, String area) {
        var stockTracks = new HashSet<String>();
        for (var d : plan.devices.values())
            if (d.kind() == Kind.STOCK && area.equals(d.area()))
                stockTracks.addAll(plan.members.getOrDefault(d.id(), List.of()));
        Vec3 best = Vec3.ZERO;
        double bestLen = 0;
        for (var span : plan.spans.values()) {
            if (!area.equals(span.area()) || span.line().size() < 2) continue;
            if (!stockTracks.isEmpty() && !stockTracks.contains(span.track())) continue;
            var delta = span.line().getLast().subtract(span.line().getFirst());
            double len = delta.length();
            if (len > bestLen) {
                bestLen = len;
                best = delta;
            }
        }
        if (bestLen > 1e-6) {
            var n = best.normalize();
            if (Math.abs(n.x) >= Math.abs(n.z) ? n.x < 0 : n.z < 0) n = n.scale(-1);
            return n;
        }
        return new Vec3(1, 0, 0);
    }

    private static Map<String, Vec3> vertexPositions(InterlockingPlan plan, String area) {
        var pos = new HashMap<String, Vec3>();
        for (var span : plan.spans.values()) {
            if (!area.equals(span.area()) || span.line().isEmpty()) continue;
            var ends = plan.ends.get(span.id());
            if (ends == null) continue;
            pos.putIfAbsent(ends.a(), span.line().getFirst());
            pos.putIfAbsent(ends.b(), span.line().getLast());
        }
        for (var d : plan.devices.values()) {
            if (!area.equals(d.area())) continue;
            var site = plan.sites.get(d.id());
            if (site != null) pos.putIfAbsent(site, d.point());
        }
        return pos;
    }

    private static double meanX(
            Set<String> vertices, Map<String, Vec3> pos, ToDoubleFunction<Vec3> proj) {
        double sum = 0;
        int n = 0;
        for (var v : vertices) {
            var p = pos.get(v);
            if (p != null) {
                sum += proj.applyAsDouble(p);
                n++;
            }
        }
        return n == 0 ? Double.NaN : sum / n;
    }

    private static Map<String, Integer> bfs(
            Set<String> vertices,
            Map<String, List<String>> adj,
            InterlockingPlan plan,
            Set<String> seeds) {
        var dist = new LinkedHashMap<String, Integer>();
        var queue = new ArrayDeque<String>();
        for (var s : seeds)
            if (vertices.contains(s) && dist.putIfAbsent(s, 0) == null) queue.add(s);
        while (!queue.isEmpty()) {
            var v = queue.poll();
            int nextDist = dist.get(v) + 1;
            for (var spanId : adj.getOrDefault(v, List.of())) {
                var ends = plan.ends.get(spanId);
                var next = ends.a().equals(v) ? ends.b() : ends.a();
                if (vertices.contains(next) && dist.putIfAbsent(next, nextDist) == null)
                    queue.add(next);
            }
        }
        return dist;
    }
}
