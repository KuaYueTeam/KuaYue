package cn.kycraft.kuayue.parts.interior.client;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.ExternalHinge;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
    private static final float STRIP_WIDTH = .18f;
    private static final float RANGE = 9f;
    private static final float INTENSITY = 60f;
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
                .add(-.55 * start.facing.getStepX(), -.16, -.55 * start.facing.getStepZ());
        float yaw = (float) Math.toDegrees(Math.atan2(-axis.getStepZ(), axis.getStepX()));
        float length = (float) start.pos.distManhattan(end.pos) + 1f;
        LightSource.Builder builder = LightSource.area(center.x, center.y, center.z, length, STRIP_WIDTH)
                .rotation(yaw, 90)
                .temperature(4100)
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
