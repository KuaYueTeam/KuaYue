package cn.kycraft.kuayue.interlocking.survey;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Camera-independent railway marks and camera-facing text frames, kept separately. */
final class SurveyPreviewGeometry {
    static final Vec3 UP = new Vec3(0, 1, 0);
    private static final double EPS = 1e-9;
    record Stroke(Vec3 a, Vec3 b) {}
    record Frame(Vec3 right, Vec3 up, Vec3 normal) {}
    record Sample(Vec3 position, Vec3 tangent, double distance, String edge, double at) {}

    static Vec3 unit(Vec3 value, Vec3 fallback) {
        return value != null && value.lengthSqr() > EPS ? value.normalize() : fallback;
    }

    /** Decide once for a whole word; a near-end-on observer retains the previous order. */
    static int readingDirection(Vec3 tangent, Vec3 towardEye, int previous) {
        var t = unit(tangent, new Vec3(1, 0, 0));
        var side = unit(t.cross(UP), new Vec3(0, 0, 1));
        double lateral = side.dot(unit(towardEye, side));
        if (Math.abs(lateral) < .12) return previous == -1 ? -1 : 1;
        return lateral < 0 ? -1 : 1;
    }

    static Frame textFrame(Vec3 tangent, Vec3 towardEye, int readingDirection) {
        var right = unit(tangent, new Vec3(1, 0, 0)).scale(readingDirection < 0 ? -1 : 1);
        var normal = towardEye.subtract(right.scale(towardEye.dot(right)));
        var fallback = unit(right.cross(UP), new Vec3(0, 0, 1));
        // During the whole-word reversal dead zone, never roll through an upside-down frame.
        // A viewer exactly end-on sees the label edge until its reading direction changes.
        double side = normal.dot(fallback);
        if (side < 0) normal = normal.subtract(fallback.scale(side));
        normal = unit(normal, fallback);
        return new Frame(right, unit(normal.cross(right), UP), normal);
    }

    /** Transport the word's facing plane, without per-character reversal on a curve. */
    static Frame glyphFrame(Vec3 tangent, Frame word, int readingDirection) {
        int sign = readingDirection < 0 ? -1 : 1;
        var right = unit(tangent, word.right().scale(sign)).scale(sign);
        var normal = unit(word.normal().subtract(right.scale(word.normal().dot(right))), word.normal());
        return new Frame(right, unit(normal.cross(right), word.up()), normal);
    }

    static Vec3 lineOffset(Vec3 canonicalTangent, StockPreview.Role role, boolean overlap) {
        var side = unit(canonicalTangent.cross(UP), new Vec3(0, 0, 1));
        return new Vec3(0, .20, 0).add(overlap ? side.scale(role == StockPreview.Role.MAINLINE || role == StockPreview.Role.ACTIVE ? -.11 : .11) : Vec3.ZERO);
    }

    /** Labels repeat by physical distance, with separate along-track slots for overlapping roles. */
    static List<Double> labelCentres(double length, double wordWidth, StockPreview.Role role) {
        if (length <= 0) return List.of();
        double width = Math.min(wordWidth, length * .4);
        double spacing = Math.max(10, width * 2 + 4);
        double phase = role == StockPreview.Role.MAINLINE || role == StockPreview.Role.ACTIVE ? .25 : .75;
        if (length < spacing) return List.of(length * phase);
        var centres = new ArrayList<Double>();
        for (double at = spacing * phase; at + width / 2 <= length; at += spacing) centres.add(at);
        return List.copyOf(centres);
    }

    static List<Stroke> marker(StockPreview.MarkerKind kind, Vec3 anchor, Vec3 controlTangent) {
        return marker(kind, anchor, controlTangent, 0);
    }

    static List<Stroke> marker(StockPreview.MarkerKind kind, Vec3 anchor, Vec3 controlTangent, int layer) {
        var forward = unit(controlTangent, new Vec3(1, 0, 0));
        var up = unit(UP.subtract(forward.scale(UP.dot(forward))), UP);
        var lines = new ArrayList<Stroke>();
        if (kind == StockPreview.MarkerKind.SIGNAL) {
            double lift = layer * 1.05;
            var lower = anchor.add(up.scale(.78 + lift));
            var upper = anchor.add(up.scale(1.30 + lift));
            var tip = anchor.add(up.scale(1.04 + lift)).add(forward.scale(.60));
            lines.add(new Stroke(anchor, upper));
            lines.add(new Stroke(upper, tip));
            lines.add(new Stroke(tip, lower));
            lines.add(new Stroke(lower, upper));
        } else if (kind == StockPreview.MarkerKind.DIVISION) {
            for (int i = 0; i < 4; i++)
                lines.add(new Stroke(anchor.add(up.scale(i * .3)), anchor.add(up.scale(i * .3 + .2))));
        } else if (kind == StockPreview.MarkerKind.STATION) {
            var centre = anchor.add(up.scale(1.08));
            lines.add(new Stroke(anchor, centre.add(up.scale(-.26))));
            for (double radius : new double[] {.26, .16}) {
                for (int i = 0; i < 32; i++) {
                    double a = i * Math.PI / 16, b = (i + 1) * Math.PI / 16;
                    lines.add(new Stroke(centre.add(forward.scale(Math.cos(a) * radius)).add(up.scale(Math.sin(a) * radius)),
                            centre.add(forward.scale(Math.cos(b) * radius)).add(up.scale(Math.sin(b) * radius))));
                }
            }
        } else {
            var origin = anchor.add(up.scale(.42));
            lines.add(new Stroke(anchor, origin));
            for (double start : new double[] {-.93, .27}) {
                for (int i = 0; i < 3; i++) {
                    double x = start + i * .22;
                    var a = origin.add(forward.scale(x));
                    var b = origin.add(forward.scale(x + .11)).add(up.scale(.22));
                    var c = origin.add(forward.scale(x + .22));
                    lines.add(new Stroke(a, b));
                    lines.add(new Stroke(b, c));
                }
            }
            for (double x : new double[] {-.18, .03}) lines.add(new Stroke(
                    origin.add(forward.scale(x)).add(up.scale(-.06)),
                    origin.add(forward.scale(x + .13)).add(up.scale(.28))));
        }
        return List.copyOf(lines);
    }

    static final class Path {
        private final List<Sample> samples;
        final double length;
        Path(SurveyRails map, List<SurveyRails.Leg> legs) {
            var points = new ArrayList<Sample>();
            double distance = 0;
            for (var leg : legs) {
                int steps = Math.max(1, (int) Math.ceil(leg.length() / .5));
                for (int i = 0; i <= steps; i++) {
                    double at = leg.from() + (leg.to() - leg.from()) * i / steps;
                    var point = map.pointAt(leg.edge(), at);
                    if (point == null) continue;
                    points.add(new Sample(point.xyz(), map.tangent(point).scale(leg.to() >= leg.from() ? 1 : -1),
                            distance + leg.length() * i / steps, leg.edge(), at));
                }
                distance += leg.length();
            }
            samples = List.copyOf(points);
            length = distance;
        }
        List<Sample> samples() { return samples; }
        Sample at(double distance) {
            if (samples.isEmpty()) return null;
            distance = Math.clamp(distance, 0, length);
            int low = 0, high = samples.size() - 1;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (samples.get(mid).distance() < distance) low = mid + 1;
                else high = mid;
            }
            if (low == 0) return samples.getFirst();
            var a = samples.get(low - 1);
            var b = samples.get(low);
            if (!a.edge().equals(b.edge()) || b.distance() - a.distance() < EPS) return b;
            double fraction = (distance - a.distance()) / (b.distance() - a.distance());
            return new Sample(a.position().lerp(b.position(), fraction),
                    unit(a.tangent().lerp(b.tangent(), fraction), a.tangent()), distance, a.edge(), a.at() + (b.at() - a.at()) * fraction);
        }
    }
}
