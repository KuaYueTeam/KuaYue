package cn.kycraft.kuayue.driving.survey;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.EPS;

import cn.kycraft.kuayue.driving.data.LkjSurveyData;
import cn.kycraft.kuayue.interlocking.survey.SurveyOverview;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.ToDoubleFunction;

/** Distance-labelled rail vertices for one direction of an adopted journey, including stock paths. */
public final class LkjLineMap {
    private LkjLineMap() {}

    /** Distances use the actual travelling axis, including on curves and descending legs. */
    public record Vertex(Vec3 point, double at) {}

    /** One possible distance under the cursor. Repeated visits to a rail stay distinct. */
    public record Hit(UUID path, double at, double pixels) {}

    /** Include only the sheets and paths visible in the selected direction. */
    public static LkjJourneyPlan view(Project project, UUID id) {
        var route = project.route(id).orElseThrow(() -> new IllegalArgumentException("请选择交路径路"));
        var paths = new LinkedHashSet<UUID>();
        paths.add(id);
        for (var track : route.tracks()) if (track.pathRouteId() != null) paths.add(track.pathRouteId());
        var lines = new LinkedHashMap<UUID, List<Vertex>>();
        var diagrams = new LinkedHashMap<UUID, SurveyRails>();
        for (var pathId : paths) {
            var path = project.survey().path(pathId).orElse(null);
            if (path == null) continue;
            for (var section : path.sections())
                diagrams.putIfAbsent(section.drawing().id(), section.drawing().geometry());
            lines.put(pathId, vertices(path));
        }
        var background = diagrams.values().stream().flatMap(m -> m.rails.stream())
                .map(r -> new SurveyOverview.Stroke(null, null, r.shape())).toList();
        return new LkjJourneyPlan(new SurveyOverview(List.of(), background), Map.of(), Map.of(), List.of(),
                List.of(), id, List.of(), lines);
    }

    /** Directed rail samples in metres along the adopted route, including clipped endpoints. */
    public static List<Vertex> vertices(LkjSurveyData.Path path) {
        var vertices = new ArrayList<Vertex>();
        double cursor = 0;
        for (var section : path.sections()) {
            var map = section.drawing().geometry();
            for (var leg : section.legs()) {
                var rail = rail(map, leg);
                if (vertices.isEmpty()) vertices.add(new Vertex(rail.xyz(leg.from()), cursor));
                var shape = rail.shape();
                for (int i = 1; i + 1 < shape.size(); i++) {
                    int index = leg.to() > leg.from() ? i : shape.size() - i - 1;
                    double at = rail.lo() + (rail.hi() - rail.lo()) * index / (shape.size() - 1);
                    if (at > Math.min(leg.from(), leg.to()) + EPS && at < Math.max(leg.from(), leg.to()) - EPS)
                        vertices.add(new Vertex(rail.xyz(at), cursor + Math.abs(at - leg.from())));
                }
                cursor += leg.length();
                vertices.add(new Vertex(rail.xyz(leg.to()), cursor));
            }
        }
        return List.copyOf(vertices);
    }

    private static SurveyRails.Rail rail(SurveyRails map, SurveyRails.Leg leg) {
        return map.rails.stream().filter(r -> r.edge().equals(leg.edge())
                && r.lo() <= Math.min(leg.from(), leg.to()) + EPS && r.hi() >= Math.max(leg.from(), leg.to()) - EPS)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("测绘副本缺少所选钢轨"));
    }

    /** Binary lookup avoids scanning the entire corridor per annotation per frame. */
    public static Vec3 point(List<Vertex> vertices, double at) {
        if (vertices == null || vertices.size() < 2 || !Double.isFinite(at)
                || at < -EPS || at > vertices.getLast().at() + EPS) return null;
        int low = 0, high = vertices.size() - 1;
        while (low + 1 < high) {
            int mid = (low + high) >>> 1;
            if (vertices.get(mid).at() > at) high = mid;
            else low = mid;
        }
        var a = vertices.get(low);
        var b = vertices.get(high);
        return a.point().lerp(b.point(), Math.clamp((at - a.at()) / (b.at() - a.at()), 0, 1));
    }

    /** Return equally close visits. The caller must distinguish a crossing or a repeated traversal. */
    public static List<Hit> pick(Map<UUID, List<Vertex>> paths, ToDoubleFunction<Vec3> x, ToDoubleFunction<Vec3> y,
            double mx, double my, double tolerance) {
        var hits = new ArrayList<Hit>();
        double best = tolerance;
        for (var path : paths.entrySet()) {
            var points = path.getValue();
            for (int i = 1; i < points.size(); i++) {
                var a = points.get(i - 1);
                var b = points.get(i);
                double ax = x.applyAsDouble(a.point()), ay = y.applyAsDouble(a.point());
                double dx = x.applyAsDouble(b.point()) - ax, dy = y.applyAsDouble(b.point()) - ay;
                double square = dx * dx + dy * dy;
                if (square == 0) continue;
                double ratio = Math.clamp(((mx - ax) * dx + (my - ay) * dy) / square, 0, 1);
                double distance = Math.hypot(mx - ax - ratio * dx, my - ay - ratio * dy);
                if (distance > best + EPS) continue;
                if (distance < best - EPS) hits.clear();
                best = distance;
                double at = a.at() + ratio * (b.at() - a.at());
                if (hits.isEmpty() || !hits.getLast().path().equals(path.getKey()) || Math.abs(hits.getLast().at() - at) > EPS)
                    hits.add(new Hit(path.getKey(), at, distance));
            }
        }
        return List.copyOf(hits);
    }
}
