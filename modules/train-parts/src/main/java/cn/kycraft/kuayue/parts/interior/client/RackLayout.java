package cn.kycraft.kuayue.parts.interior.client;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.ExternalHinge;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** One layout per world or contraption, in that owner's coordinates. */
final class RackLayout {
    // In ceilin_shelf, texture rows 29 and 30 meet at the sloped and flat ceiling seam.
    // In the south-facing model the band spans z ≈ 0.77..2.28 and descends to y ≈ 14.48.
    private static final float STRIP_WIDTH = 1.5f / 16;
    private static final double STRIP_SIDE_OFFSET = (1.525 - 8) / 16;
    private static final double STRIP_HEIGHT_OFFSET = (14.4 - 8) / 16;
    private static final float RANGE = 9f;
    private static final float INTENSITY = 520f;
    private static final float FACE_EMISSION = 3f;
    private static final Method EMISSION = findEmission();

    private record Segment(BlockPos pos, Direction facing) {
        Segment offset(int steps) {
            return new Segment(pos.relative(facing.getClockWise(), steps), facing);
        }
    }

    private final Set<Segment> segments = new HashSet<>();

    void add(BlockPos pos, Direction facing, ExternalHinge hinge) {
        Segment center = new Segment(pos.immutable(), facing);
        segments.add(center);
        if (hinge == ExternalHinge.LEFT || hinge == ExternalHinge.DOUBLE) segments.add(center.offset(1));
        if (hinge == ExternalHinge.RIGHT || hinge == ExternalHinge.DOUBLE) segments.add(center.offset(-1));
    }

    void emit(Consumer<LightSource> output) {
        List<Segment> ordered = new ArrayList<>(segments);
        ordered.sort(Comparator.comparingInt((Segment segment) -> segment.facing.ordinal())
                .thenComparingInt(segment -> segment.pos.getX())
                .thenComparingInt(segment -> segment.pos.getY())
                .thenComparingInt(segment -> segment.pos.getZ()));
        Set<Segment> visited = new HashSet<>();
        for (Segment start : ordered) {
            if (visited.contains(start)) continue;
            Segment previous = start.offset(-1);
            if (segments.contains(previous)) continue;

            List<Segment> run = new ArrayList<>();
            Segment current = start;
            while (segments.contains(current) && visited.add(current)) {
                run.add(current);
                current = current.offset(1);
            }
            if (!run.isEmpty()) output.accept(strip(run));
        }
        for (Segment segment : ordered) {
            if (visited.add(segment)) output.accept(strip(List.of(segment)));
        }
    }

    // Strips are horizontal and cardinal in the owner's coordinates, even on a rotated train.
    static double distanceToStripSqr(Vec3 eye, LightSource strip) {
        boolean alongX = strip.yaw() % 180f == 0;
        double widthX = alongX ? strip.width() : strip.height();
        double widthZ = alongX ? strip.height() : strip.width();
        Vec3 center = new Vec3(strip.x(), strip.y(), strip.z());
        return AABB.ofSize(center, widthX, 0, widthZ).distanceToSqr(eye);
    }

    static boolean supportsEmission() {
        return EMISSION != null;
    }

    private static Method findEmission() {
        try {
            return LightSource.Builder.class.getMethod("emission", float.class);
        } catch (NoSuchMethodException unavailable) {
            return null;
        }
    }

    private static LightSource strip(List<Segment> run) {
        Segment start = run.getFirst();
        Segment end = run.getLast();
        Direction axis = start.facing.getClockWise();
        Vec3 center = start.pos.getCenter().lerp(end.pos.getCenter(), .5)
                .add(STRIP_SIDE_OFFSET * start.facing.getStepX(), STRIP_HEIGHT_OFFSET,
                        STRIP_SIDE_OFFSET * start.facing.getStepZ());
        float yaw = (float) Math.toDegrees(Math.atan2(-axis.getStepZ(), axis.getStepX()));
        float length = (float) start.pos.distManhattan(end.pos) + 1f;
        LightSource.Builder builder = LightSource.area(center.x, center.y, center.z, length, STRIP_WIDTH)
                .rotation(yaw, 90)
                .temperature(3900)
                .range(RANGE)
                .intensity(INTENSITY)
                .shadows(true)
                .medium(0, 0)
                .rainDensity(0);
        if (EMISSION != null) {
            try {
                EMISSION.invoke(builder, FACE_EMISSION);
            } catch (IllegalAccessException | InvocationTargetException failure) {
                throw new IllegalStateException("Cannot configure the rack light emission", failure);
            }
        }
        return builder.build();
    }
}
