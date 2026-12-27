package cn.kycraft.kuayue.parts.interior;

import cn.kycraft.kuayue.parts.core.panel.TrainPanelBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CarriageInteriorTest {
    @Test
    void quartzPanelsKeepTheirItemAndCollisionAgainstTheCorrectFace() {
        checkPanel("smooth_quartz_panel_4", 4);
        checkPanel("smooth_quartz_panel_half", 8);
        checkPanel("smooth_quartz_angle_22_up", 6.75);
    }

    private static void checkPanel(String name, double thickness) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("kuayue", name);
        Block block = BuiltInRegistries.BLOCK.get(id);
        assertTrue(block instanceof TrainPanelBlock, name);
        assertEquals(id, BuiltInRegistries.ITEM.getKey(block.asItem()));
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockState state = block.defaultBlockState().setValue(TrainPanelBlock.FACING, facing);
            VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            Direction.Axis axis = facing.getAxis();
            double start = facing.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 - thickness / 16 : 0;
            assertEquals(start, shape.min(axis), 1e-6, state::toString);
            assertEquals(start + thickness / 16, shape.max(axis), 1e-6, state::toString);
        }
    }
}
