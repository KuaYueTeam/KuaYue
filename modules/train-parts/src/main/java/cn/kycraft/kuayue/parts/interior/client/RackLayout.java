package cn.kycraft.kuayue.parts.interior.client;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.ExternalHinge;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

/** One layout per world or contraption, in that owner's coordinates. */
final class RackLayout {
    private record Segment(BlockPos pos, Direction facing) {
        Segment offset(int steps) {
            return new Segment(pos.relative(facing.getClockWise(), steps), facing);
        }

        // Anchor groups to the grid, not the camera or the first loaded block.
        int group() {
            return Math.floorDiv(facing.getClockWise().getAxis().choose(pos.getX(), pos.getY(), pos.getZ()), 3);
        }
    }

    private final Set<Segment> segments = new HashSet<>();

    void add(BlockPos pos, Direction facing, ExternalHinge hinge) {
        Segment center = new Segment(pos.immutable(), facing);
        segments.add(center);
        if (hinge == ExternalHinge.LEFT || hinge == ExternalHinge.DOUBLE) segments.add(center.offset(1));
        if (hinge == ExternalHinge.RIGHT || hinge == ExternalHinge.DOUBLE) segments.add(center.offset(-1));
    }

    static LightSource light(Vec3 p) {
        // Broad downlight in the rack's local frame; no beam, fog or rain scattering.
        return LightSource.spot(p.x, p.y, p.z).rotation(0, 90).cone(48, 71)
                .temperature(4100).range(4.5f).intensity(32f).shadows(true)
                .medium(0, 0).rainDensity(0).build();
    }

    void emit(Consumer<Vec3> output) {
        for (Segment start : segments) {
            Segment previous = start.offset(-1);
            if (previous.group() == start.group() && segments.contains(previous)) continue;
            Segment end = start;
            Segment next = start.offset(1);
            while (next.group() == start.group() && segments.contains(next)) {
                end = next;
                next = end.offset(1);
            }
            Vec3 center = start.pos.getCenter().lerp(end.pos.getCenter(), .5);
            output.accept(center.add(-.55 * start.facing.getStepX(), -.16, -.55 * start.facing.getStepZ()));
        }
    }
}
