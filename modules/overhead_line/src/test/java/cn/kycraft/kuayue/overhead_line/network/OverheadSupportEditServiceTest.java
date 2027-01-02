package cn.kycraft.kuayue.overhead_line.network;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustments;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportEditServiceTest {
    @Test
    void staleSecondPlayerSubmissionIsRejectedAfterAnotherArmWasEdited() {
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        var entity = new OverheadModelBlockEntity(new BlockPos(0, 64, 0), state);

        long openedByFirst = entity.supportRevision();
        long openedBySecond = entity.supportRevision();
        assertTrue(OverheadSupportEditService.revisionCurrent(openedByFirst, entity.supportRevision()));

        var firstEdit = new OverheadSupportAdjustment(.05f, .05f, .02f, -.02f, .3f, 0, 0, 10f);
        var leftDraft = new OverheadSupportAdjustments(firstEdit, OverheadSupportAdjustment.ZERO);
        entity.applySupportAdjustments(leftDraft);

        assertNotEquals(openedByFirst, entity.supportRevision());
        assertFalse(OverheadSupportEditService.revisionCurrent(openedBySecond, entity.supportRevision()),
                "a draft opened before the other player's commit must be rejected");

        // After the second player reopens, their draft includes the committed left arm and only
        // the right arm changes; the committed left edit is preserved.
        var rightEdit = new OverheadSupportAdjustment(0, 0, .03f, .03f, 0, .1f, .1f, -15f);
        var merged = new OverheadSupportAdjustments(entity.supportAdjustments().arm0(), rightEdit);
        long reopened = entity.supportRevision();
        assertTrue(OverheadSupportEditService.revisionCurrent(reopened, entity.supportRevision()));
        entity.applySupportAdjustments(merged);
        assertNotEquals(reopened, entity.supportRevision());
        assertEquals(leftDraft.arm0(), entity.supportAdjustments().arm0());
        assertEquals(rightEdit, entity.supportAdjustments().arm1());
    }
}
