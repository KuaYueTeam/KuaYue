package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustments;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportCompositePreviewTest {
    @Test
    void armPlacementsFollowEachHangerEditAndLateralOffset() {
        var point = new Vector3f(.3f, .4f, -.2f);
        var leftEdit = new OverheadSupportAdjustment(.1f, .2f, .03f, -.04f, .25f, -.1f, .2f, 30f);
        var rightEdit = new OverheadSupportAdjustment(-.1f, .1f, .02f, .05f, -.2f, .15f, -.1f, -20f);
        var pair = new OverheadSupportAdjustments(leftEdit, rightEdit);
        var zero = new OverheadSupportAdjustments(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.ZERO);
        for (var type : OverheadSupportType.compositeTypes()) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
                int stateYaw = block.modelYaw(state);
                try (var leftSource = new OverheadSupportPreviewSource(type, state, 0);
                     var rightSource = new OverheadSupportPreviewSource(type, state, 1)) {
                    assertEquals(2, type.armCount());
                    leftSource.setAdjustments(pair);
                    rightSource.setAdjustments(pair);
                    assertEquals(leftSource.initialYaw(1f + (float) Math.PI),
                            rightSource.initialYaw(1f + (float) Math.PI));
                    for (int arm = 0; arm < 2; arm++) {
                        var expected = new Matrix4f().translation(-.5f, 0, -.5f)
                                .mul(OverheadSupportPose.placement(stateYaw, pair.arm(arm),
                                        type.arm(arm).lateralOffset()));
                        var actual = (arm == 0 ? leftSource : rightSource).armPlacement(arm);
                        var expectedPoint = expected.transformPosition(new Vector3f(point));
                        var actualPoint = actual.transformPosition(new Vector3f(point));
                        assertEquals(0, expectedPoint.distance(actualPoint), 1e-6f,
                                type + " " + facing + " arm " + arm + " placement");
                    }
                    assertEquals(leftSource.armPlacement(0).transformPosition(new Vector3f(point)),
                            leftSource.previewPlacement().transformPosition(new Vector3f(point)));
                    assertEquals(rightSource.armPlacement(1).transformPosition(new Vector3f(point)),
                            rightSource.previewPlacement().transformPosition(new Vector3f(point)));

                    // Editing only the left arm moves the left preview root and leaves the right root fixed.
                    var rightBefore = rightSource.armPlacement(1).transformPosition(new Vector3f(point));
                    var leftBefore = leftSource.armPlacement(0).transformPosition(new Vector3f(point));
                    var leftOnly = new OverheadSupportAdjustments(
                            new OverheadSupportAdjustment(.1f, .2f, .03f, -.04f, .5f, -.1f, .2f, 30f),
                            OverheadSupportAdjustment.ZERO);
                    leftSource.setAdjustments(leftOnly);
                    assertTrue(leftSource.armPlacement(0).transformPosition(new Vector3f(point))
                            .distance(leftBefore) > .1f);
                    assertEquals(rightBefore, rightSource.armPlacement(1).transformPosition(new Vector3f(point)));

                    // Zero defaults still place the two hangers symmetrically around the block center.
                    leftSource.setAdjustments(zero);
                    var leftZero = leftSource.armPlacement(0).transformPosition(new Vector3f(0, 0, 0));
                    var rightZero = rightSource.armPlacement(1).transformPosition(new Vector3f(0, 0, 0));
                    assertTrue(leftZero.distance(rightZero) > .5f);
                }
            }
        }
    }

    @Test
    void compositePassesDrawOpaqueActiveBeforeSharedDepthFadedInactive() {
        assertEquals(List.of(
                        new CompositeSupportPreview.Layer(0, false, 1f),
                        new CompositeSupportPreview.Layer(1, true, .35f)),
                CompositeSupportPreview.layers(0, .35f));
        assertEquals(List.of(
                        new CompositeSupportPreview.Layer(1, false, 1f),
                        new CompositeSupportPreview.Layer(0, true, .35f)),
                CompositeSupportPreview.layers(1, .35f));
        assertThrows(IllegalArgumentException.class, () -> CompositeSupportPreview.layers(2, .35f));
        assertThrows(IllegalArgumentException.class, () -> CompositeSupportPreview.layers(0, 0f));
        assertThrows(IllegalArgumentException.class, () -> CompositeSupportPreview.layers(0, 1.1f));
        assertEquals(0x68C586, WirePlacementBoxRenderer.GREEN_COLOR,
                "world connectable marker reuses the editor glue-box green");
        assertNotEquals(WirePlacementBoxRenderer.GREEN_COLOR, WirePlacementBoxRenderer.RED_COLOR);
        assertNotEquals(WirePlacementBoxRenderer.YELLOW_COLOR, WirePlacementBoxRenderer.RED_COLOR);
    }

    @Test
    void filteredSourceAcceptsOnlyKnownHangers() {
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var state = block.defaultBlockState();
        assertThrows(IllegalArgumentException.class,
                () -> new OverheadSupportPreviewSource(OverheadSupportType.C, state, 2));
        try (var source = new OverheadSupportPreviewSource(OverheadSupportType.A1, state, 1)) {
            assertNotNull(source);
        }
    }
}
