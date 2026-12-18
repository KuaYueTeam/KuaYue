package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Vector3f;
import org.joml.Matrix4f;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportPreviewTest {
    @Test
    void previewXOffsetMatchesAppliedEastFacingModelAxis() {
        assertPreviewOffsetMatchesAppliedModelAxis(4);
    }

    @Test
    void previewZOffsetMatchesAppliedEastFacingModelAxis() {
        assertPreviewOffsetMatchesAppliedModelAxis(6);
    }

    private static void assertPreviewOffsetMatchesAppliedModelAxis(int control) {
        assertPreviewOffsetMatchesAppliedModelAxis(OverheadSupportType.A1, Direction.EAST, 0, control, .25f);
    }

    @Test
    void previewOffsetsMatchWorldForBothTypesAllHeadingsAndRotatedEdits() {
        for (var type : OverheadSupportType.values()) {
            for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                for (float rotation : new float[]{0, 37, 90, -135}) {
                    for (int control : new int[]{4, 5, 6}) {
                        for (float amount : new float[]{-.25f, .25f}) {
                            assertPreviewOffsetMatchesAppliedModelAxis(type, facing, rotation, control, amount);
                        }
                    }
                }
            }
        }
    }

    @Test
    void blockHeadingCorrectionPreservesTheInitialRenderedModelOrientation() {
        float canonicalYaw = 1f + (float) Math.PI;
        var canonical = new Matrix4f().rotateX(.55f).rotateY(canonicalYaw)
                .mul(OverheadSupportPreviewSource.placement(new float[8]));
        for (var type : OverheadSupportType.values()) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
                try (var source = new OverheadSupportPreviewSource(type, state)) {
                    var viewed = new Matrix4f().rotateX(.55f).rotateY(source.initialYaw(canonicalYaw))
                            .mul(source.previewPlacement());
                    for (var axis : new Vector3f[]{new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1)}) {
                        assertEquals(0, canonical.transformDirection(new Vector3f(axis))
                                .distance(viewed.transformDirection(new Vector3f(axis))), .00001f);
                    }
                }
            }
        }
    }

    private static void assertPreviewOffsetMatchesAppliedModelAxis(OverheadSupportType type, Direction facing,
                                                                   float rotation, int control, float amount) {
        var zero = new float[8];
        zero[7] = rotation;
        var values = new float[8];
        values[7] = rotation;
        values[control] = amount;
        var point = new Vector3f(.3f, .4f, -.2f);
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
        try (var source = new OverheadSupportPreviewSource(type, state)) {
            source.setValues(zero);
            var previewBase = source.previewPlacement();
            source.setValues(values);
            var previewEdit = source.previewPlacement();
            var worldBase = OverheadSupportPose.placement(block.modelYaw(state), OverheadSupportAdjustment.of(zero));
            var worldEdit = OverheadSupportPose.placement(block.modelYaw(state), OverheadSupportAdjustment.of(values));
            assertEquals(0, new Vector3f(worldEdit.transformPosition(new Vector3f(point))).sub(.5f, 0, .5f)
                    .distance(previewEdit.transformPosition(new Vector3f(point))), .00001f,
                    "preview must remove only the block center from actual world placement");
            var previewDelta = previewEdit.transformPosition(new Vector3f(point))
                    .sub(previewBase.transformPosition(new Vector3f(point)));
            var worldDelta = worldEdit.transformPosition(new Vector3f(point))
                    .sub(worldBase.transformPosition(new Vector3f(point)));
            // Compare in each model's unchanged basis, independently of UI camera yaw/pan.
            new Matrix4f(previewBase).invert().transformDirection(previewDelta);
            new Matrix4f(worldBase).invert().transformDirection(worldDelta);
            assertEquals(0, previewDelta.distance(worldDelta), .00001f,
                    type + " " + facing + " rotation " + rotation + " control " + control
                            + " preview displacement " + previewDelta + " applied displacement " + worldDelta);
        }
    }

    @Test
    void packagedModelSolvesAndBothAnchorsMoveInBlocks() throws Exception {
        String path = "assets/kuayue/" + OverheadSupportType.A1.model().getPath();
        try (var stream = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(stream, "resource compiler must package the bbmodel");
            var model = KsgBbModelLoader.loadGeometry(OverheadSupportType.A1.model(),
                    new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            assertTrue(model.getVertices().length > 0);
            assertNotNull(model.getSkeleton().getIkRig());
            assertEquals(7, model.getSkeleton().getIkRig().chains().size());
            try (var instance = ModelInstance.forSimulation(model, new Transform())) {
                var skeleton = instance.getSkeletonInstance();
                for (var chain : model.getSkeleton().getIkRig().chains()) skeleton.setIkEnabled(chain.id(), false);
                instance.updateImmediate();
                var effector = model.getSkeleton().getIkRig().chain("h_arm").orElseThrow().effector();
                var bindEffector = new Vector3f(skeleton.getAbsoluteTransforms().get(effector).getPosition());
                OverheadSupportPreviewSource.pose(instance, new float[8]);
                var first = OverheadSupportPreviewSource.goalPosition(instance, "goal1");
                var third = OverheadSupportPreviewSource.goalPosition(instance, "goal3");
                var solved = new Vector3f(skeleton.getAbsoluteTransforms().get(effector).getPosition());
                assertTrue(bindEffector.distance(solved) > .001f, "IK must change the bind pose");
                assertEquals(7, skeleton.ikResults().size());
                for (var result : skeleton.ikResults().values()) {
                    assertNotEquals(IkSolveStatus.DISABLED, result.status());
                    assertNotEquals(IkSolveStatus.BACKEND_ERROR, result.status());
                    assertTrue(result.positionResidualBlocks().isEmpty()
                            || Double.isFinite(result.positionResidualBlocks().getAsDouble()));
                }
                OverheadSupportPreviewSource.pose(instance, new float[]{.25f, .125f, .1f, -.1f, 0, 0, 0, 0});
                var movedFirst = OverheadSupportPreviewSource.goalPosition(instance, "goal1");
                assertEquals(.25f, movedFirst.x - first.x, .0001f);
                assertEquals(.125f, movedFirst.y - first.y, .0001f);
                assertTrue(OverheadSupportPreviewSource.goalPosition(instance, "goal3").distance(third) > .1f);
                assertTrue(skeleton.getAbsoluteTransforms().get(effector).getPosition().distance(solved) > .01f);
                OverheadSupportPreviewSource.pose(instance, new float[8]);
                var baseContact = OverheadSupportPreviewSource.goalPosition(instance, "goal3");
                var contactEffector = model.getSkeleton().getIkRig().chain("h_arm2_tube4").orElseThrow().effector();
                var baseContactEffector = new Vector3f(skeleton.getAbsoluteTransforms().get(contactEffector).getPosition());
                OverheadSupportPreviewSource.pose(instance, new float[]{0, 0, .1f, -.1f, 0, 0, 0, 0});
                var movedContact = OverheadSupportPreviewSource.goalPosition(instance, "goal3");
                assertEquals(.1f, movedContact.x - baseContact.x, .0001f);
                assertEquals(-.1f, movedContact.y - baseContact.y, .0001f);
                assertTrue(skeleton.getAbsoluteTransforms().get(contactEffector).getPosition().distance(baseContactEffector) > .05f);
                System.out.println("Support IK verification: bind-to-solved=" + bindEffector.distance(solved)
                        + ", goal1 delta=" + new Vector3f(movedFirst).sub(first) + ", results=" + skeleton.ikResults());
            }
        }
    }

    @Test
    void placementHasZZeroHeadingAndAppliesTranslationOnce() {
        var values = new float[]{0, 0, 0, 0, .5f, -.25f, .75f, 0};
        var placed = OverheadSupportPreviewSource.placement(values).transformPosition(new Vector3f(1, 0, 0));
        assertEquals(.5f, placed.x, .0001f);
        assertEquals(-.25f, placed.y, .0001f);
        assertEquals(1.75f, placed.z, .0001f);
        values[7] = 90;
        placed = OverheadSupportPreviewSource.placement(values).transformPosition(new Vector3f(1, 0, 0));
        assertEquals(1.5f, placed.x, .0001f);
        assertEquals(.75f, placed.z, .0001f);
        assertEquals(2.4f, OverheadSupportPreviewSource.GOAL_SIZE * 16, .0001f);
    }
}
