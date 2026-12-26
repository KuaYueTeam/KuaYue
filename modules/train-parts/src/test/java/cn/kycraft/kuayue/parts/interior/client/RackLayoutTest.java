package cn.kycraft.kuayue.parts.interior.client;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.ExternalHinge;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
            assertEquals(.18f, light.height());
            assertEquals(90f, light.pitch());
            assertTrue(light.shadows());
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
