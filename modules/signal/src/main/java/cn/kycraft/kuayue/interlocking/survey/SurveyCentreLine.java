package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** A temporary construction line in plan coordinates. Only individual rail points are saved. */
record SurveyCentreLine(Point first, double span, Vec3 end, List<Point> points) {
    private static Point firstCrossed(SurveyRails map, Vec3 from, Vec3 to) {
        return crossings(map, from, to).stream()
                .min(Comparator.comparingDouble(p -> Math.hypot(p.xyz().x - from.x, p.xyz().z - from.z)))
                .orElse(null);
    }

    private static Vec3 normal(SurveyRails map, Point first) {
        var tangent = map.tangent(first);
        return new Vec3(-tangent.z, 0, tangent.x).normalize();
    }

    /** Latch the first rail crossed, then project the pointer onto its horizontal normal. */
    static SurveyCentreLine extend(SurveyRails map, SurveyCentreLine line, Vec3 from, Vec3 to) {
        var first = line == null ? firstCrossed(map, from, to) : line.first();
        if (first == null) return null;
        return across(map, first, to.subtract(first.xyz()).dot(normal(map, first)));
    }

    static SurveyCentreLine across(SurveyRails map, Point first, double span) {
        if (!Double.isFinite(span)) throw new IllegalArgumentException("请重新划定站中心");
        var end = first.xyz().add(normal(map, first).scale(span));
        var points = new LinkedHashMap<String, Point>();
        points.put(first.key(), first);
        for (var p : crossings(map, first.xyz(), end)) points.putIfAbsent(p.key(), p);
        return new SurveyCentreLine(first, span, end, List.copyOf(points.values()));
    }

    private static List<Point> crossings(SurveyRails map, Vec3 from, Vec3 to) {
        var points = new ArrayList<Point>();
        double dx = to.x - from.x, dz = to.z - from.z;
        for (var rail : map.rails) {
            var shape = rail.shape();
            for (int i = 1; i < shape.size(); i++) {
                var a = shape.get(i - 1);
                var b = shape.get(i);
                double vx = b.x - a.x, vz = b.z - a.z;
                double det = dx * vz - dz * vx;
                if (Math.abs(det) < EPS) continue;
                double x = a.x - from.x, z = a.z - from.z;
                double along = (x * vz - z * vx) / det;
                double fraction = (x * dz - z * dx) / det;
                if (along < -EPS || along > 1 + EPS || fraction < -EPS || fraction > 1 + EPS) continue;
                double part = (i - 1 + Math.clamp(fraction, 0, 1)) / (shape.size() - 1);
                points.add(rail.point(rail.lo() + part * (rail.hi() - rail.lo())));
            }
        }
        return points;
    }
}
