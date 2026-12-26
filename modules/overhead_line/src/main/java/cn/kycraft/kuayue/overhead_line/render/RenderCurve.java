package cn.kycraft.kuayue.overhead_line.render;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class RenderCurve {
    private static final double MIN_LIGHT_SPACING = 4.0;
    private static final int MAX_EXTRA_LIGHT_STRIPS = 64;

    private final List<Segment> segments;
    private final List<WireRun> wireRuns;
    private final int wireColor;
    private final double wireHalfWidth;
    private final double wireLightSpacing;
    private final AABB bounds;

    RenderCurve(List<Segment> segments, Vec3 origin) {
        this.segments = List.copyOf(segments);
        this.wireRuns = List.of();
        this.wireColor = 0;
        this.wireHalfWidth = 0.0;
        this.wireLightSpacing = MIN_LIGHT_SPACING;
        AABB box = new AABB(origin, origin);
        for (Segment segment : segments) {
            for (int i = 0; i < 8; i++) {
                Vec3 p = segment.corner(i);
                box = box.minmax(new AABB(p, p));
            }
        }
        this.bounds = box;
    }

    RenderCurve(List<WireRun> wireRuns, Vec3 origin, int color, double halfWidth) {
        this.segments = List.of();
        this.wireRuns = List.copyOf(wireRuns);
        this.wireColor = color;
        this.wireHalfWidth = halfWidth;
        double totalLength = 0.0;
        double minX = origin.x, minY = origin.y, minZ = origin.z;
        double maxX = origin.x, maxY = origin.y, maxZ = origin.z;
        for (WireRun run : wireRuns) {
            Vec3 from = run.from();
            Vec3 to = run.to();
            double x = halfWidth * (Math.abs(run.right().x) + Math.abs(run.up().x));
            double y = halfWidth * (Math.abs(run.right().y) + Math.abs(run.up().y));
            double z = halfWidth * (Math.abs(run.right().z) + Math.abs(run.up().z));
            minX = Math.min(minX, Math.min(from.x, to.x) - x);
            minY = Math.min(minY, Math.min(from.y, to.y) - y);
            minZ = Math.min(minZ, Math.min(from.z, to.z) - z);
            maxX = Math.max(maxX, Math.max(from.x, to.x) + x);
            maxY = Math.max(maxY, Math.max(from.y, to.y) + y);
            maxZ = Math.max(maxZ, Math.max(from.z, to.z) + z);
            totalLength += run.length();
        }
        this.bounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
        // Widen the gaps between light samples when necessary to bound added geometry on long spans.
        this.wireLightSpacing = Math.max(MIN_LIGHT_SPACING, totalLength / MAX_EXTRA_LIGHT_STRIPS);
    }

    public AABB bounds() {
        return bounds;
    }

    List<Segment> segments() {
        return segments;
    }

    List<WireRun> wireRuns() {
        return wireRuns;
    }

    int wireColor() {
        return wireColor;
    }

    double wireHalfWidth() {
        return wireHalfWidth;
    }

    int lightStrips(WireRun run) {
        return Math.max(1, (int) Math.ceil(run.length() / wireLightSpacing));
    }

    // Centres of the two end faces of a contiguous run of tangent-aligned cubes.
    record WireRun(Vec3 from, Vec3 to, Vec3 tangent, Vec3 right, Vec3 up) {
        double length() {
            return from.distanceTo(to);
        }
    }

    static final class Segment {
        private final Vec3[] corners = new Vec3[8];
        final Vec3 tangent;
        final Vec3 right;
        final Vec3 up;
        final BlockPos lightPos;

        Segment(Vec3 from, Vec3 to, Vec3 tangent, double halfWidth) {
            this.tangent = tangent;
            this.right = Math.abs(tangent.y) > 0.9999
                    ? new Vec3(0, 0, 1).cross(tangent).normalize()
                    : new Vec3(tangent.z, 0, -tangent.x).normalize();
            this.up = tangent.cross(right);
            this.lightPos = BlockPos.containing(from.lerp(to, 0.5));
            Vec3 side = right.scale(halfWidth);
            Vec3 top = up.scale(halfWidth);
            setRing(from, side, top, 0);
            setRing(to, side, top, 4);
        }

        private void setRing(Vec3 center, Vec3 side, Vec3 top, int base) {
            corners[base] = center.subtract(side).subtract(top);
            corners[base + 1] = center.add(side).subtract(top);
            corners[base + 2] = center.add(side).add(top);
            corners[base + 3] = center.subtract(side).add(top);
        }

        Vec3 corner(int index) {
            return corners[index];
        }
    }
}
