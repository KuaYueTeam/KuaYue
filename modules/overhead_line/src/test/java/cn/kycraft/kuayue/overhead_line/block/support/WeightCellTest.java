package cn.kycraft.kuayue.overhead_line.block.support;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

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
}
