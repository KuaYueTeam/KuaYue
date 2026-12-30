package cn.kycraft.kuayue.overhead_line.render;

import cn.kycraft.kuayue.overhead_line.wire.WireDiameter;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class WireMeshGenerator {
    private static final double DIRECTION_EPSILON_SQUARED = 1.0e-24;
    private static final double POSITION_EPSILON = 1.0e-8;
    private static final double POSITION_EPSILON_SQUARED = POSITION_EPSILON * POSITION_EPSILON;

    private WireMeshGenerator() {}

    public static RenderCurve generate(List<Vec3> centerline, int color) {
        return generate(centerline, color, WireDiameter.DEFAULT);
    }

    /**
     * Places tangent-aligned cubes of the wire diameter on an arc-length grid starting half a cube
     * from the first node. Every point lies within half a side length of a sample along the arc,
     * including at bends and on a short tail. A span shorter than a cube gets one cube at its
     * arc-length midpoint. Contiguous cubes on a straight line share one exterior shell.
     */
    public static RenderCurve generate(List<Vec3> centerline, int color, double wireDia) {
        double half = WireDiameter.requireValid(wireDia) / 2.0;
        Vec3 origin = centerline.isEmpty() ? Vec3.ZERO : centerline.getFirst();
        if (!isFinite(origin)) return new RenderCurve(List.of(), Vec3.ZERO, color, half);

        double length = 0.0;
        Vec3 previous = origin;
        for (Vec3 point : centerline) {
            if (!isFinite(point)) return new RenderCurve(List.of(), origin, color, half);
            length += previous.distanceTo(point);
            previous = point;
        }
        if (!(length > 0.0) || !Double.isFinite(length)) {
            return new RenderCurve(List.of(), origin, color, half);
        }

        List<RenderCurve.WireRun> runs = new ArrayList<>();
        double firstCenter = Math.min(half, length / 2.0);
        double endCenter = length - firstCenter;
        double arcStart = 0.0;
        double nextIndex = 0.0;
        previous = origin;
        for (Vec3 point : centerline) {
            Vec3 start = previous;
            previous = point;
            double edgeLength = start.distanceTo(point);
            if (edgeLength == 0.0) continue;
            double arcEnd = arcStart + edgeLength;

            // Solve for the first and last cube on this edge without visiting its individual cubes.
            double limit = Math.min(arcEnd, endCenter);
            double lastIndex = Math.floor((limit - firstCenter) / wireDia);
            boolean finalSample = endCenter <= arcEnd;
            if (lastIndex >= nextIndex || finalSample) {
                double first = Math.min(Math.fma(nextIndex, wireDia, firstCenter), limit);
                // The residual cube may overlap the preceding sample. Its side length stays fixed.
                double last = finalSample ? endCenter : Math.fma(lastIndex, wireDia, firstCenter);
                Vec3 tangent = new Vec3((point.x - start.x) / edgeLength, (point.y - start.y) / edgeLength,
                        (point.z - start.z) / edgeLength);
                double from = Math.clamp(first - arcStart, 0.0, edgeLength) - half;
                double to = Math.clamp(Math.min(last, limit) - arcStart, 0.0, edgeLength) + half;
                appendRun(runs, pointOnLine(start, tangent, from), pointOnLine(start, tangent, to), tangent, wireDia);
            }
            if (finalSample) break;
            nextIndex = Math.max(nextIndex, lastIndex + 1.0);
            arcStart = arcEnd;
        }
        return new RenderCurve(runs, origin, color, half);
    }

    /**
     * Removes the conductor between two fitting sockets. The centre and unit axis use world
     * coordinates, and halfLength measures the distance from the centre to each socket in blocks.
     */
    public static RenderCurve cut(RenderCurve curve, Vec3 centre, Vec3 axis, double halfLength) {
        var kept = new ArrayList<RenderCurve.WireRun>();
        for (var run : curve.wireRuns()) {
            double a = run.from().subtract(centre).dot(axis);
            double b = run.to().subtract(centre).dot(axis);
            if (Math.max(a, b) <= -halfLength || Math.min(a, b) >= halfLength) {
                kept.add(run);
                continue;
            }
            if (Math.abs(a) > halfLength) {
                var end = run.from().lerp(run.to(), (Math.copySign(halfLength, a) - a) / (b - a));
                kept.add(new RenderCurve.WireRun(run.from(), end, run.tangent(), run.right(), run.up()));
            }
            if (Math.abs(b) > halfLength) {
                var start = run.from().lerp(run.to(), (Math.copySign(halfLength, b) - a) / (b - a));
                kept.add(new RenderCurve.WireRun(start, run.to(), run.tangent(), run.right(), run.up()));
            }
        }
        return new RenderCurve(kept, centre, curve.wireColor(), curve.wireHalfWidth());
    }

    private static Vec3 pointOnLine(Vec3 start, Vec3 tangent, double distance) {
        return new Vec3(Math.fma(tangent.x, distance, start.x), Math.fma(tangent.y, distance, start.y),
                Math.fma(tangent.z, distance, start.z));
    }

    private static void appendRun(List<RenderCurve.WireRun> runs, Vec3 from, Vec3 to, Vec3 tangent, double wireDia) {
        if (!runs.isEmpty()) {
            var preceding = runs.getLast();
            if (isNearlyVertical(tangent) == isNearlyVertical(preceding.tangent())
                    && tangent.distanceToSqr(preceding.tangent()) <= DIRECTION_EPSILON_SQUARED) {
                Vec3 gap = from.subtract(preceding.to());
                double along = gap.dot(tangent);
                if (along <= POSITION_EPSILON && along >= -wireDia
                        && gap.cross(tangent).lengthSqr() <= POSITION_EPSILON_SQUARED) {
                    runs.set(runs.size() - 1, new RenderCurve.WireRun(
                            preceding.from(), to, preceding.tangent(), preceding.right(), preceding.up()));
                    return;
                }
            }
        }
        Vec3 right = (isNearlyVertical(tangent)
                ? new Vec3(-tangent.y, tangent.x, 0.0)
                : new Vec3(tangent.z, 0.0, -tangent.x)).normalize();
        runs.add(new RenderCurve.WireRun(from, to, tangent, right, tangent.cross(right)));
    }

    private static boolean isNearlyVertical(Vec3 tangent) {
        return Math.abs(tangent.y) > 0.9999;
    }

    private static boolean isFinite(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }
}
