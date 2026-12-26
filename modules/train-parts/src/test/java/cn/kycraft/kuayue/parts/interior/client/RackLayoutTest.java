package cn.kycraft.kuayue.parts.interior.client;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.ExternalHinge;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RackLayoutTest {
    private final RackLayout layout = new RackLayout();
    private final List<LightSource> lights = new ArrayList<>();

    @Test
    void mergesEachContinuousSideIntoOneFullLengthStrip() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = -3; x <= 3; x++) {
            layout.add(pos.set(x, 0, 0), Direction.SOUTH, ExternalHinge.SINGLE);
            layout.add(pos.set(x, 0, 4), Direction.NORTH, ExternalHinge.SINGLE);
        }

        layout.emit(lights::add);

        assertEquals(2, lights.size());
        for (LightSource light : lights) {
            assertEquals(LightSource.Type.AREA, light.type());
            assertEquals(7f, light.width());
            assertEquals(1.5f / 16, light.height());
            assertEquals(90f, light.pitch());
            assertTrue(light.shadows());
        }
    }

    @Test
    void positionsTheUpperStripForEveryFacing() {
        BlockPos origin = new BlockPos(4, 10, -2);
        for (Direction facing : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            RackLayout oriented = new RackLayout();
            List<LightSource> orientedLights = new ArrayList<>();
            oriented.add(origin, facing, ExternalHinge.SINGLE);
            oriented.emit(orientedLights::add);

            assertEquals(1, orientedLights.size());
            LightSource light = orientedLights.getFirst();
            assertEquals(1.5f / 16, light.height());
            // South-facing model coordinates, in sixteenths of a block. Rotation about
            // the block center should keep the strip on the painted ceiling seam.
            assertEquals(14.4, (light.y() - origin.getY()) * 16, 1e-5);
            double x = (light.x() - origin.getX()) * 16;
            double z = (light.z() - origin.getZ()) * 16;
            double along = (x - 8) * facing.getStepX() + (z - 8) * facing.getStepZ() + 8;
            double across = (x - 8) * facing.getStepZ() - (z - 8) * facing.getStepX() + 8;
            assertEquals(1.525, along, 1e-5);
            assertEquals(8, across, 1e-5);
            assertEquals(0, Math.cos(Math.toRadians(light.yaw())) * facing.getStepX()
                    - Math.sin(Math.toRadians(light.yaw())) * facing.getStepZ(), 1e-5);
        }
    }

    @Test
    void measuresDistanceFromBothEndsOfALongStripForEveryFacing() {
        for (Direction facing : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            RackLayout oriented = new RackLayout();
            List<LightSource> strips = new ArrayList<>();
            Direction axis = facing.getClockWise();
            for (int i = 0; i < 24; i++) {
                oriented.add(BlockPos.ZERO.relative(axis, i), facing, ExternalHinge.SINGLE);
            }
            oriented.emit(strips::add);

            assertEquals(1, strips.size());
            LightSource strip = strips.getFirst();
            Vec3 center = new Vec3(strip.x(), strip.y(), strip.z());
            for (int sign : List.of(-1, 1)) {
                Vec3 end = center.relative(axis, sign * 12).add(0, -2, 0);
                assertTrue(end.distanceToSqr(center) > 100);
                assertEquals(4, RackLayout.distanceToStripSqr(end, strip), 1e-6);
                Vec3 outside = end.relative(axis, sign * 3).relative(facing, 1 + strip.height() / 2);
                assertEquals(14, RackLayout.distanceToStripSqr(outside, strip), 1e-6);
            }
        }
    }

    @Test
    void doesNotBridgeGapsOrMergeOppositeSides() {
        layout.add(BlockPos.ZERO, Direction.SOUTH, ExternalHinge.SINGLE);
        layout.add(new BlockPos(2, 0, 0), Direction.SOUTH, ExternalHinge.SINGLE);
        layout.add(BlockPos.ZERO, Direction.NORTH, ExternalHinge.SINGLE);

        layout.emit(lights::add);

        assertEquals(3, lights.size());
        assertTrue(lights.stream().allMatch(light -> light.width() == 1f));
    }

    @Test
    void rotatedExtensionsAreDeduplicated() {
        layout.add(new BlockPos(0, 0, 1), Direction.EAST, ExternalHinge.DOUBLE);
        layout.add(BlockPos.ZERO, Direction.EAST, ExternalHinge.LEFT);

        layout.emit(lights::add);

        assertEquals(1, lights.size());
        assertEquals(3f, lights.getFirst().width());
        assertEquals(-90f, lights.getFirst().yaw());
        assertEquals(1.5, lights.getFirst().z(), 1e-6);
    }
}
