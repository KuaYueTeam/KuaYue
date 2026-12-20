package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.driving.survey.NoticeSurvey;
import cn.kycraft.kuayue.driving.survey.NoticeSurvey.Point;

import java.util.*;

/** XZ plan fitted to the visible stretch, with the direction of travel running across the page. */
final class SurveyPlan {
    record Pixel(double x, double y) {}

    record Segment(Pixel a, Pixel b, double from, double to) {}

    private final double originX, originZ, cos, sin, scale, shiftX, shiftY;
    final List<Segment> path = new ArrayList<>();
    final List<Segment> context = new ArrayList<>();
    private final List<Point> points;

    SurveyPlan(NoticeSurvey.Chart chart, double start, double end) {
        points = chart.path();
        double lo = Math.min(start, end), hi = Math.max(start, end);
        var a = point(start);
        var b = point(end);
        originX = a.x();
        originZ = a.z();
        double angle = Math.atan2(b.z() - originZ, b.x() - originX);
        cos = Math.cos(angle);
        sin = Math.sin(angle);
        double minX = 0, maxX = 0, minY = 0, maxY = 0;
        var visible = new ArrayList<Point>();
        visible.add(point(lo));
        for (var v : points) if (v.metres() > lo && v.metres() < hi) visible.add(v);
        visible.add(point(hi));
        for (var v : visible) {
            double u = across(v.x(), v.z()), w = down(v.x(), v.z());
            minX = Math.min(u, minX);
            maxX = Math.max(u, maxX);
            minY = Math.min(w, minY);
            maxY = Math.max(w, maxY);
        }
        scale = Math.min(854 / Math.max(1, maxX - minX), 132 / Math.max(1, maxY - minY));
        shiftX = 476 - (minX + maxX) * .5 * scale;
        shiftY = 110 - (minY + maxY) * .5 * scale;
        for (int i = 1; i < visible.size(); i++) {
            var p = visible.get(i - 1);
            var q = visible.get(i);
            path.add(new Segment(pixel(p.x(), p.z()), pixel(q.x(), q.z()), p.metres(), q.metres()));
        }
        for (var r : chart.rails()) {
            var v = pixel(r.x(), r.z());
            var w = pixel(r.endX(), r.endZ());
            var clipped = clip(v, w);
            if (clipped != null) context.add(clipped);
        }
    }

    private double across(double x, double z) {
        return cos * (x - originX) + sin * (z - originZ);
    }

    private double down(double x, double z) {
        return -sin * (x - originX) + cos * (z - originZ);
    }

    private Pixel pixel(double x, double z) {
        return new Pixel(shiftX + across(x, z) * scale, shiftY + down(x, z) * scale);
    }

    Pixel at(double metres) {
        var v = point(metres);
        return pixel(v.x(), v.z());
    }

    private Point point(double metres) {
        int l = 0, r = points.size() - 1;
        while (r - l > 1) {
            int mid = (l + r) >>> 1;
            if (points.get(mid).metres() <= metres) l = mid;
            else r = mid;
        }
        var a = points.get(l);
        var b = points.get(r);
        double t = Math.clamp((metres - a.metres()) / (b.metres() - a.metres()), 0, 1);
        return new Point(metres, a.x() + t * (b.x() - a.x()), a.z() + t * (b.z() - a.z()));
    }

    // Clip neighbouring rails to the drawing area before handing them to the renderer.
    private static Segment clip(Pixel a, Pixel b) {
        double dx = b.x - a.x, dy = b.y - a.y, lo = 0, hi = 1;
        if (dx == 0 && (a.x < 6 || a.x > 946) || dy == 0 && (a.y < 4 || a.y > 211)) return null;
        if (dx != 0) {
            double t0 = (6 - a.x) / dx, t1 = (946 - a.x) / dx;
            lo = Math.max(lo, Math.min(t0, t1));
            hi = Math.min(hi, Math.max(t0, t1));
        }
        if (dy != 0) {
            double t0 = (4 - a.y) / dy, t1 = (211 - a.y) / dy;
            lo = Math.max(lo, Math.min(t0, t1));
            hi = Math.min(hi, Math.max(t0, t1));
        }
        if (hi <= lo) return null;
        return new Segment(
                new Pixel(a.x + dx * lo, a.y + dy * lo),
                new Pixel(a.x + dx * hi, a.y + dy * hi),
                0,
                0);
    }

    /** The segment parameter interpolates measured distance, not the length of its projection. */
    double nearest(double x, double y) {
        double best = 22 * 22, hit = Double.NaN;
        for (var s : path) {
            double dx = s.b.x - s.a.x, dy = s.b.y - s.a.y;
            double l2 = dx * dx + dy * dy;
            if (l2 < 1e-12) continue;
            double t = Math.clamp(((x - s.a.x) * dx + (y - s.a.y) * dy) / l2, 0, 1);
            double ex = x - s.a.x - t * dx, ey = y - s.a.y - t * dy, d2 = ex * ex + ey * ey;
            if (d2 <= best) {
                best = d2;
                hit = s.from + t * (s.to - s.from);
            }
        }
        return hit;
    }

    double pixelScale() {
        return scale;
    }
}
