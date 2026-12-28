package cn.kycraft.kuayue.driving.client;

import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.content.contraptions.render.ContraptionMatrices;

import net.minecraft.core.Direction;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class DriverStationPoseTest {
    @Test
    void seatedDriverLooksAlongTheCabsPhysicalDirection() {
        for (var facing : Direction.Plane.HORIZONTAL) {
            var forward = DriverStationPose.local(facing, 0).transformDirection(new Vector3f(0, 0, 1));
            var direction = facing.getOpposite();
            assertEquals(direction.getStepX(), forward.x, 1e-5f, facing.toString());
            assertEquals(direction.getStepZ(), forward.z, 1e-5f, facing.toString());
        }
    }

    @Test
    void assembledDeskAndSeatsUseTheSameOriginAsWorldBlocks() {
        var matrices = new ContraptionMatrices();
        matrices.getWorld().translation(21, -59, 70);
        for (int x : new int[] {2, 3}) {
            // Create pushes this translation before calling the movement renderer.
            matrices.getModel().pushPose();
            matrices.getModel().translate(x, 1, 0);
            for (var facing : Direction.Plane.HORIZONTAL) {
                for (int inset : new int[] {0, 4}) {
                    var local = DriverStationPose.local(facing, inset);
                    var placed = new Matrix4f().translation(21 + x, -58, 70).mul(local);
                    var mounted = DriverStationPose.actor(matrices).mul(local);
                    assertTrue(placed.equals(mounted, 1e-5f));
                    if (inset == 0) {
                        var center = mounted.transformPosition(new Vector3f());
                        assertEquals(new Vector3f(21.5f + x, -58, 70.5f), center);
                    }
                }
            }
            matrices.getModel().popPose();
        }
    }
}
