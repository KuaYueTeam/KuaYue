package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WeightCellTest {
    private final WeightCell.Part near = new WeightCell.Part(new BlockPos(0, 4, 0), new AABB(0, 0, 0, .4, 1, 1));
    private final WeightCell.Part far = new WeightCell.Part(new BlockPos(1, 4, 0), new AABB(.6, 0, 0, 1, 1, 1));
    private final Vec3 left = new Vec3(-2, .5, .5);
    private final Vec3 right = new Vec3(2, .5, .5);

    @Test void delayedCleanupRechecksSharedAndRestoredOwners() {
        assertFalse(WeightCell.orphaned(List.of(far), () -> fail("another owner already published")));
        assertFalse(WeightCell.orphaned(List.of(), () -> true));
        assertTrue(WeightCell.orphaned(List.of(), () -> false));
    }

    @Test void sharedCellSelectsNearestAssemblyFromEitherSide() {
        assertEquals(near.owner(), WeightCell.miningOwner(List.of(far, near), left, right));
        assertEquals(far.owner(), WeightCell.miningOwner(List.of(near, far), right, left));
    }

    @Test void missesAndRemovedCellsDoNotBreakAnything() {
        assertNull(WeightCell.miningOwner(List.of(), left, right));
        assertNull(WeightCell.miningOwner(List.of(near), left, new Vec3(-1, .5, .5)));
        assertNull(WeightCell.miningOwner(List.of(near), left.add(0, 2, 0), right.add(0, 2, 0)));
    }

    @Test void cellsStoreClippedSlicesAndShapesStayInsideTheirOwnCell() {
        BlockPos owner = new BlockPos(0, 64, 0);
        AABB whole = new AABB(-0.75, 62.8, -0.25, 1.75, 65.5, 1.25);
        Map<BlockPos, List<WeightCell.Part>> index = new HashMap<>();
        WeightCell.add(index, owner, whole);
        assertFalse(index.isEmpty());
        assertTrue(index.containsKey(owner), "owner cell must be indexed");
        assertTrue(index.containsKey(owner.west()), "adjacent covered cell must be indexed");
        for (var entry : index.entrySet()) {
            BlockPos pos = entry.getKey();
            for (var part : entry.getValue()) {
                assertEquals(owner, part.owner());
                assertTrue(part.box().minX >= pos.getX() - 1.0e-9
                        && part.box().maxX <= pos.getX() + 1 + 1.0e-9, "x clipped in " + pos);
                assertTrue(part.box().minY >= pos.getY() - 1.0e-9
                        && part.box().maxY <= pos.getY() + 1 + 1.0e-9, "y clipped in " + pos);
                assertTrue(part.box().minZ >= pos.getZ() - 1.0e-9
                        && part.box().maxZ <= pos.getZ() + 1 + 1.0e-9, "z clipped in " + pos);
            }
            VoxelShape shape = WeightCell.shape(entry.getValue(), pos);
            assertFalse(shape.isEmpty(), "shape non-empty in " + pos);
            for (AABB box : shape.toAabbs()) {
                assertTrue(box.minX >= -1.0e-9 && box.maxX <= 1 + 1.0e-9, "local x in " + pos);
                assertTrue(box.minY >= -1.0e-9 && box.maxY <= 1 + 1.0e-9, "local y in " + pos);
                assertTrue(box.minZ >= -1.0e-9 && box.maxZ <= 1 + 1.0e-9, "local z in " + pos);
            }
        }
        assertTrue(WeightCell.shape(List.of(), owner).isEmpty());
    }

    @Test void multipleOwnersInOneCellUnionTheirClippedSlices() {
        BlockPos cell = new BlockPos(2, 5, -3);
        var first = new WeightCell.Part(new BlockPos(2, 5, -3), new AABB(2, 5, -3, 2.4, 5.8, -2.5));
        var second = new WeightCell.Part(new BlockPos(3, 5, -3), new AABB(2.6, 5.2, -2.5, 3, 6, -2));
        VoxelShape shape = WeightCell.shape(List.of(first, second), cell);
        assertFalse(shape.isEmpty());
        assertEquals(2, shape.toAabbs().size());
        AABB bounds = shape.bounds();
        assertTrue(bounds.minX >= 0 && bounds.maxX <= 1);
        assertTrue(bounds.minY >= 0 && bounds.maxY <= 1);
        assertTrue(bounds.minZ >= 0 && bounds.maxZ <= 1);
    }
}
