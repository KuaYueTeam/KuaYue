package cn.kycraft.kuayue.overhead_line.block.decorating;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelPose;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OverheadPillarBlockTest {
    private static final String[] DIRECTIONAL_PILLARS = {
            "overhead_square_pillar_concrete_punching",
            "overhead_pillar_steel",
            "overhead_square_pillar_steel"
    };

    @Test
    void directionalPillarPlacementFollowsPlayerFacing() {
        for (Direction playerFacing : Direction.Plane.HORIZONTAL) {
            assertEquals(playerFacing.getOpposite(),
                    OverheadPillarBlock.facingForPlacement(null, true, playerFacing));
        }
        for (Direction playerFacing : Direction.Plane.HORIZONTAL) {
            assertEquals(Direction.EAST,
                    OverheadPillarBlock.facingForPlacement(null, false, playerFacing));
        }
    }

    @Test
    void directionalPillarsRenderFourDistinctModelOrientations() {
        for (String path : DIRECTIONAL_PILLARS) {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:" + path));
            Set<String> orientations = new HashSet<>();
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                var state = block.defaultBlockState().setValue(OverheadPillarBlock.FACING, facing);
                Matrix4f transform = ((OverheadPillarBlock) block)
                        .modelTransform(state, OverheadModelPose.Adjustment.IDENTITY);
                Vector3f direction = transform.transformDirection(new Vector3f(1, 0, 0));
                orientations.add(String.format("%.3f,%.3f", direction.x, direction.z));
            }
            assertEquals(4, orientations.size(), path + " must rotate for all four facings");
        }
    }
}
