package cn.kycraft.kuayue.parts.interior.client;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelProperties.ExternalHinge;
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
    private final List<Vec3> lights = new ArrayList<>();

    @Test
    void groupsAreStableAcrossZeroAndMutablePositions() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = -3; x <= 3; x++) layout.add(pos.set(x, 0, 0), Direction.SOUTH, ExternalHinge.SINGLE);
        layout.emit(lights::add);
        assertEquals(3, lights.size());
        for (double x : new double[]{-1.5, 1.5, 3.5}) {
            assertTrue(lights.stream().anyMatch(p -> p.x == x && p.z < 0));
        }
    }

    @Test
    void doesNotBridgeGapsOrMergeOppositeSides() {
        layout.add(BlockPos.ZERO, Direction.SOUTH, ExternalHinge.SINGLE);
        layout.add(new BlockPos(2, 0, 0), Direction.SOUTH, ExternalHinge.SINGLE);
        layout.add(BlockPos.ZERO, Direction.NORTH, ExternalHinge.SINGLE);
        layout.emit(lights::add);
        assertEquals(3, lights.size());
    }

    @Test
    void rotatedExtensionsAreDeduplicated() {
        layout.add(new BlockPos(0, 0, 1), Direction.EAST, ExternalHinge.DOUBLE);
        layout.add(BlockPos.ZERO, Direction.EAST, ExternalHinge.LEFT);
        layout.emit(lights::add);
        assertEquals(1, lights.size());
        assertEquals(1.5, lights.getFirst().z);
        assertTrue(lights.getFirst().x < 0);
    }
}
