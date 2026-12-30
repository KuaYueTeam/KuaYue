package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import cn.kycraft.kuayue.overhead_line.pantograph.config.PantographConfig;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMechanism;
import cn.kycraft.kuayue.overhead_line.pantograph.block.PantographBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SlidingContactTest {
    @Test void recessedRoofLowersBothFrameAndContactExactlyHalfABlock() {
        var state = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("kuayue:hxd3d_pantograph")).defaultBlockState();
        for (var facing : Direction.Plane.HORIZONTAL) {
            var block = state.setValue(PantographBlock.FACING, facing);
            var origin = new BlockPos(6, 70, 14);
            var full = PantographFrames.forPlacedBlock(block.setValue(PantographBlock.RECESSED, false), origin);
            var roof = PantographFrames.forPlacedBlock(block.setValue(PantographBlock.RECESSED, true), origin);
            assertEquals(70, full.origin().y);
            assertEquals(full.origin().add(0, -.5, 0), roof.origin());
            assertEquals(roof.forward(), full.forward());
        }
    }

    @Test void contactUsesConfiguredSurfaceOffsetExactlyOnce() {
        var config = PantographConfig.HXD3D;
        var mechanism = new PantographMechanism(config.toMechanismParameters());
        var offset = config.bowContact().bowHeadOffset();
        var min = config.limits().minHeight();
        var max = config.limits().maxHeight();
        for (double h : new double[]{min, (min + max) / 2, max}) {
            var pose = mechanism.poseForHeight(h);
            var anchor = pose.bowHead().pivot();
            var contact = pose.solution().contactPoint();
            assertEquals(0, pose.base().pivot().y(), 1e-8);
            assertEquals(0, pose.base().pivot().z(), 1e-8);
            assertEquals(pose.solution().bowHeadPivot(), anchor);
            assertEquals(h, contact.y(), 1e-6);
            assertEquals(anchor.x() + offset.x(), contact.x(), 1e-8);
            assertEquals(anchor.y() + offset.y(), contact.y(), 1e-8);
            assertEquals(anchor.z() + offset.z(), contact.z(), 1e-8);
        }
    }
}
