package cn.kycraft.kuayue.overhead_line.block.support.variants;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.EmptyBlockGetter;
import cn.kycraft.kuayue.overhead_line.block.support.WeightCell;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EndWeightShapeTest {
    @Test
    void endWeightShapeIsAlwaysAUnitCube() {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:overhead_line_end_weight"));
        assertTrue(block instanceof ModelledOverheadSupportBlock, "end_weight must be a modelled support");
        var pos = new BlockPos(0, 64, 0);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
            var shape = state.getShape(EmptyBlockGetter.INSTANCE, pos);
            var collision = state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos);
            for (var current : new net.minecraft.world.phys.shapes.VoxelShape[]{shape, collision}) {
                assertFalse(current.isEmpty(), "owner block shape must not depend on WeightCell index for " + facing);
                var bounds = current.bounds();
                assertEquals(0, bounds.minX, 1.0e-9);
                assertEquals(0, bounds.minY, 1.0e-9);
                assertEquals(0, bounds.minZ, 1.0e-9);
                assertEquals(1, bounds.maxX, 1.0e-9);
                assertEquals(1, bounds.maxY, 1.0e-9);
                assertEquals(1, bounds.maxZ, 1.0e-9);
            }
        }
    }

    @Test
    void endWeightModelIsRotatedHalfTurnRelativeToStateFacing() {
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(
                ResourceLocation.parse("kuayue:overhead_line_end_weight"));
        Direction[] cardinals = {Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH};
        for (int i = 0; i < cardinals.length; i++) {
            var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, cardinals[i]);
            assertEquals(Math.floorMod(180 + i * 90, 360), block.modelYaw(state),
                    "end_weight model yaw for " + cardinals[i]);
        }
    }

    @Test
    void endWeightCellNoLongerExpandsSelectionOrCollision() {
        var cell = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:end_weight_cell"));
        assertTrue(cell instanceof WeightCell, "end_weight_cell should remain registered only as a retired internal block");
        var state = cell.defaultBlockState();
        var pos = new BlockPos(0, 64, 0);
        assertTrue(state.getShape(EmptyBlockGetter.INSTANCE, pos).isEmpty());
        assertTrue(state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos).isEmpty());
    }
}
