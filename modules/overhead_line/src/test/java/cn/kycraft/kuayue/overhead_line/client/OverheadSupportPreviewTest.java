package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import cn.kycraft.kuayue.overhead_line.block.decorating.OverheadPillarBlock;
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
        var scaledX = OverheadSupportPose.MODEL_PIVOT_X
                + OverheadSupportPose.MODEL_SCALE * (1f - OverheadSupportPose.MODEL_PIVOT_X);
        var placed = OverheadSupportPreviewSource.placement(values).transformPosition(new Vector3f(1, 0, 0));
        assertEquals(.5f, placed.x, .0001f);
        assertEquals(-.25f, placed.y, .0001f);
        assertEquals(.75f + OverheadSupportPose.MODEL_BASE_Z_OFFSET + scaledX, placed.z, .0001f);
        values[7] = 90;
        placed = OverheadSupportPreviewSource.placement(values).transformPosition(new Vector3f(1, 0, 0));
        assertEquals(.5f + scaledX, placed.x, .0001f);
        assertEquals(-.25f, placed.y, .0001f);
        assertEquals(.75f + OverheadSupportPose.MODEL_BASE_Z_OFFSET, placed.z, .0001f);
        assertEquals(.15f, OverheadSupportPreviewSource.GOAL_SIZE, 0.000001f);
        assertEquals(2.4f, OverheadSupportPreviewSource.GOAL_SIZE * 16, .0001f);
    }

    @Test
    void supportSelectionAndCollisionStayUnitBlockForEveryEditAndHeading() {
        var pos = new net.minecraft.core.BlockPos(3, 64, -5);
        var expected = new net.minecraft.world.phys.AABB(0, 0, 0, 1, 1, 1);
        var edit = new OverheadSupportAdjustment(0, 0, 0, 0, .2f, -.1f, .3f, 37);
        for (var type : OverheadSupportType.values()) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            var extremes = new OverheadSupportAdjustment(type.min(0), type.max(1), type.max(2), type.min(3),
                    1f, 1f, 1f, 180f);
            for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
                for (var adjustment : new OverheadSupportAdjustment[]{
                        OverheadSupportAdjustment.ZERO, edit, extremes}) {
                    var entity = new cn.kycraft.kuayue.overhead_line.block.support.OverheadModelBlockEntity(pos, state);
                    entity.applySupportAdjustment(adjustment);
                    var getter = new net.minecraft.world.level.BlockGetter() {
                        public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(
                                net.minecraft.core.BlockPos ignored) { return entity; }
                        public net.minecraft.world.level.block.state.BlockState getBlockState(
                                net.minecraft.core.BlockPos ignored) { return state; }
                        public net.minecraft.world.level.material.FluidState getFluidState(
                                net.minecraft.core.BlockPos ignored) {
                            return net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState();
                        }
                        public int getHeight() { return 384; }
                        public int getMinBuildHeight() { return -64; }
                    };
                    var context = net.minecraft.world.phys.shapes.CollisionContext.empty();
                    assertEquals(expected, state.getShape(getter, pos, context).bounds(),
                            type + " selection " + facing + " " + adjustment);
                    assertEquals(expected, state.getCollisionShape(getter, pos, context).bounds(),
                            type + " collision " + facing + " " + adjustment);
                }
            }
            var pivot = OverheadSupportPose.placement(0, OverheadSupportAdjustment.ZERO)
                    .transformPosition(new Vector3f(OverheadSupportPose.MODEL_PIVOT_X, 0, 0));
            assertEquals(.5 + OverheadSupportPose.MODEL_PIVOT_X, pivot.x, 1e-5f, type + " base pivot must not drift");
            assertEquals(0, pivot.y, 1e-5f);
            assertEquals(.5 + OverheadSupportPose.MODEL_BASE_Z_OFFSET, pivot.z, 1e-5f);
        }
    }

    @Test
    void defaultPlacementShiftsWorldZBySharedBaseOffset() {
        var point = new Vector3f(.3f, .4f, -.2f);
        var previous = new Matrix4f().translation(.5f, 0, .5f).mul(OverheadSupportPose.modelScale())
                .transformPosition(new Vector3f(point));
        var placed = OverheadSupportPose.placement(0, OverheadSupportAdjustment.ZERO)
                .transformPosition(new Vector3f(point));
        assertEquals(0, placed.x - previous.x, 1e-5f);
        assertEquals(0, placed.y - previous.y, 1e-5f);
        assertEquals(OverheadSupportPose.MODEL_BASE_Z_OFFSET, placed.z - previous.z, 1e-5f);
        assertEquals(.23f, OverheadSupportPose.MODEL_BASE_Z_OFFSET, 1e-6f);
        var pos = new net.minecraft.core.BlockPos(4, 64, -7);
        for (var type : OverheadSupportType.values()) {
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                OverheadSupportPose.pose(instance, OverheadSupportAdjustment.ZERO);
                var goal = OverheadSupportPose.goalPosition(instance, "goal1");
                var anchor = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                        "overheadlinewirepoint").orElseThrow();
                var local = new Vector3f((float) (anchor.x - pos.getX()), (float) (anchor.y - pos.getY()),
                        (float) (anchor.z - pos.getZ()));
                var unshifted = new Matrix4f().translation(.5f, 0, .5f).mul(OverheadSupportPose.modelScale())
                        .transformPosition(new Vector3f(goal));
                assertEquals(0, local.x - unshifted.x, 2e-4, type + " anchor x");
                assertEquals(0, local.y - unshifted.y, 2e-4, type + " anchor y");
                assertEquals(.23f, local.z - unshifted.z, 2e-4, type + " anchor z");
            }
        }
    }

    @Test
    void previewRootAppliesSharedScaleAndGoalBoxesFollowAnchors() {
        assertEquals(.15f, OverheadSupportPreviewSource.GOAL_SIZE, 0.000001f);
        for (var type : OverheadSupportType.values()) {
            var values = new float[]{.1f, -.2f, .05f, -.05f, .3f, -.2f, .5f, 37};
            var adjustment = OverheadSupportAdjustment.of(values);
            var pos = new net.minecraft.core.BlockPos(12, 64, -9);
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                OverheadSupportPreviewSource.pose(instance, values);
                var goal1 = OverheadSupportPreviewSource.goalPosition(instance, "goal1");
                var goal3 = OverheadSupportPreviewSource.goalPosition(instance, "goal3");
                Matrix4f previewRoot;
                try (var source = new OverheadSupportPreviewSource(type)) {
                    source.setValues(values);
                    previewRoot = source.previewPlacement();
                }
                var worldRoot = OverheadSupportPose.placement(90, adjustment);
                var preview1 = previewRoot.transformPosition(new Vector3f(goal1));
                var preview3 = previewRoot.transformPosition(new Vector3f(goal3));
                var world1 = worldRoot.transformPosition(new Vector3f(goal1));
                var world3 = worldRoot.transformPosition(new Vector3f(goal3));
                assertEquals(0, preview1.distance(new Vector3f(world1).sub(.5f, 0, .5f)), 2e-4);
                assertEquals(0, preview3.distance(new Vector3f(world3).sub(.5f, 0, .5f)), 2e-4);
                var anchor1 = OverheadSupportPose.anchor(type, adjustment, pos, 90, "overheadlinewirepoint").orElseThrow();
                var anchor3 = OverheadSupportPose.anchor(type, adjustment, pos, 90, "contactwirepoint").orElseThrow();
                assertEquals(world1.x, anchor1.x - pos.getX(), 2e-4);
                assertEquals(world1.y, anchor1.y - pos.getY(), 2e-4);
                assertEquals(world1.z, anchor1.z - pos.getZ(), 2e-4);
                assertEquals(world3.x, anchor3.x - pos.getX(), 2e-4);
                assertEquals(world3.y, anchor3.y - pos.getY(), 2e-4);
                assertEquals(world3.z, anchor3.z - pos.getZ(), 2e-4);
            }
        }
    }

    @Test
    void concretePunchingPillarLayersMatchStackedStatesAndFixedPositions() {
        var layers = OverheadSupportPreviewSource.pillarLayers();
        var block = (OverheadPillarBlock) BuiltInRegistries.BLOCK.get(OverheadSupportPreviewSource.PILLAR_ID);
        assertEquals(3, layers.size(), "bottom body + bottom base + top");
        assertEquals(OverheadSupportPreviewSource.PILLAR_BOUNDS,
                new cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds(-.5, 0, .5, .5, 2, 1.5));
        int bottom = 0, top = 0;
        for (int i = 0; i < layers.size(); i++) {
            var layer = layers.get(i);
            assertEquals(i, layer.layer());
            assertEquals(Direction.EAST, layer.state().getValue(OverheadPillarBlock.FACING));
            assertTrue(block.modelsFor(layer.state()).contains(layer.model()));
            var placed = new cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds(0, 0, 0, 1, 1, 1)
                    .transform(layer.root());
            assertEquals(-.5, placed.minX(), 1e-5);
            assertEquals(.5, placed.maxX(), 1e-5);
            assertEquals(.5, placed.minZ(), 1e-5);
            assertEquals(1.5, placed.maxZ(), 1e-5);
            if (layer.state().getValue(OverheadPillarBlock.VERTICAL_TYPE)
                    == OverheadPillarBlock.VerticalType.BOTTOM) {
                bottom++;
                assertEquals(0, placed.minY(), 1e-5);
                assertEquals(1, placed.maxY(), 1e-5);
            } else {
                top++;
                assertEquals(OverheadPillarBlock.VerticalType.TOP,
                        layer.state().getValue(OverheadPillarBlock.VERTICAL_TYPE));
                assertEquals(1, placed.minY(), 1e-5);
                assertEquals(2, placed.maxY(), 1e-5);
            }
        }
        assertEquals(2, bottom);
        assertEquals(1, top);
    }

    @Test
    void initialFramingCoversFixedPillarReferenceBlocks() {
        var support = new cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds(-.5, 0, -.5, .5, 1, .5);
        var framing = OverheadSupportPreviewSource.initialFraming(support, OverheadSupportPreviewSource.PILLAR_BOUNDS);
        assertTrue(framing.minX() <= -.5);
        assertTrue(framing.maxX() >= .5);
        assertTrue(framing.minY() <= 0);
        assertTrue(framing.maxY() >= 2);
        assertTrue(framing.minZ() <= .5);
        assertTrue(framing.maxZ() >= 1.5);
    }
}
