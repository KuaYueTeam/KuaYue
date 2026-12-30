package cn.kycraft.kuayue.overhead_line.wire;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AllwiresTest {
    @Test
    void weightCellOwnerRedirectsAGenericSupportClickButKeepsFallback() {
        BlockPos clickedCell = new BlockPos(-3, 70, 8);
        BlockPos owner = new BlockPos(-2, 70, 8);
        assertEquals(owner, Allwires.resolveSupportPos(clickedCell, owner));
        assertEquals(clickedCell, Allwires.resolveSupportPos(clickedCell, null));
    }
}
