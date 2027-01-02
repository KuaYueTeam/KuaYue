package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.BuiltInRegistries;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportPreviewTest {
    @Test
    void hSteelWrenchTurnsEverySegmentClockwiseOnEveryFace() {
        var block = BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation
                .fromNamespaceAndPath("kuayue", "overhead_square_pillar_steel"));
        var wrenchable = (com.simibubi.create.content.equipment.wrench.IWrenchable) block;
        for (var type : OverheadPillarBlock.VerticalType.values()) {
            for (var face : Direction.values()) {
                var state = block.defaultBlockState().setValue(OverheadPillarBlock.VERTICAL_TYPE, type)
                        .setValue(OverheadPillarBlock.FACING, Direction.EAST);
                for (var expected : new Direction[]{Direction.SOUTH, Direction.WEST, Direction.NORTH, Direction.EAST}) {
                    state = wrenchable.getRotatedBlockState(state, face);
                    assertEquals(expected, state.getValue(OverheadPillarBlock.FACING));
                    assertEquals(type, state.getValue(OverheadPillarBlock.VERTICAL_TYPE));
                }
            }
        }
    }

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
        for (var type : OverheadSupportType.singleArmTypes()) {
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
    void diagonalSupportPreviewsFollowEachBlockHeadingPlus45Degrees() {
        var point = new Vector3f(.3f, .4f, -.2f);
        for (var type : OverheadSupportType.singleArmTypes()) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                var base = block.defaultBlockState()
                        .setValue(NormalOverheadSupportBlock.FACING, facing)
                        .setValue(ModelledOverheadSupportBlock.DIAGONAL, false);
                var diagonal = base.setValue(ModelledOverheadSupportBlock.DIAGONAL, true);
                assertEquals(45, Math.floorMod(block.modelYaw(diagonal) - block.modelYaw(base), 360),
                        type + " " + facing + " diagonal yaw");
                for (var state : new BlockState[]{base, diagonal}) {
                    int stateYaw = block.modelYaw(state);
                    try (var source = new OverheadSupportPreviewSource(type, state)) {
                        source.setValues(new float[8]);
                        var expected = new Matrix4f().translation(-.5f, 0, -.5f)
                                .mul(OverheadSupportPose.placement(stateYaw, OverheadSupportAdjustment.ZERO))
                                .transformPosition(new Vector3f(point));
                        var actual = source.previewPlacement().transformPosition(new Vector3f(point));
                        assertEquals(0, expected.distance(actual), 1e-5f,
                                type + " " + facing + " yaw " + stateYaw + " preview placement");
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
        for (var type : OverheadSupportType.singleArmTypes()) {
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
            // Preview and world share the same root; displacement must match in the model's local frame.
            assertEquals(0, previewDelta.distance(worldDelta), .00001f,
                    type + " " + facing + " rotation " + rotation + " control " + control
                            + " preview displacement " + previewDelta + " applied displacement " + worldDelta);
        }
    }

    @Test
    void packagedModelSolvesAndBothAnchorsMoveInBlocks() throws Exception {
        for (var type : OverheadSupportType.singleArmTypes()) {
            String path = "assets/kuayue/" + type.model().getPath();
            try (var stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertNotNull(stream, "resource compiler must package the bbmodel: " + path);
                var model = KsgBbModelLoader.loadGeometry(type.model(),
                        new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                assertTrue(model.getVertices().length > 0, type + " vertices");
                assertNotNull(model.getSkeleton().getIkRig(), type + " rig");
                assertEquals(type.chainCount(), model.getSkeleton().getIkRig().chains().size(), type + " chains");
                try (var instance = ModelInstance.forSimulation(model, new Transform())) {
                    var skeleton = instance.getSkeletonInstance();
                    for (var chain : model.getSkeleton().getIkRig().chains()) skeleton.setIkEnabled(chain.id(), false);
                    instance.updateImmediate();
                    var effector = model.getSkeleton().getIkRig().chain(
                            type.chainCount() == 7 ? "h_arm" : "h_arm_tube").orElseThrow().effector();
                    var bindEffector = new Vector3f(skeleton.getAbsoluteTransforms().get(effector).getPosition());
                    OverheadSupportPreviewSource.pose(instance, type, new float[8]);
                    var first = OverheadSupportPreviewSource.goalPosition(instance, type.primaryGoal());
                    var third = OverheadSupportPreviewSource.goalPosition(instance, type.secondaryGoal());
                    var solved = new Vector3f(skeleton.getAbsoluteTransforms().get(effector).getPosition());
                    if (type.chainCount() == 7)
                        assertTrue(bindEffector.distance(solved) > .001f, type + " IK must change the bind pose");
                    assertEquals(type.chainCount(), skeleton.ikResults().size(), type + " results");
                    for (var result : skeleton.ikResults().values()) {
                        assertEquals(IkSolveStatus.SATISFIED, result.status(), type + " " + result);
                        assertNotEquals(IkSolveStatus.DISABLED, result.status());
                        assertNotEquals(IkSolveStatus.BACKEND_ERROR, result.status());
                        assertTrue(result.positionResidualBlocks().isEmpty()
                                || Double.isFinite(result.positionResidualBlocks().getAsDouble()));
                    }
                    OverheadSupportPreviewSource.pose(instance, type, new float[]{.25f, .125f, .1f, -.1f, 0, 0, 0, 0});
                    var movedFirst = OverheadSupportPreviewSource.goalPosition(instance, type.primaryGoal());
                    assertEquals(.25f, movedFirst.x - first.x, .0001f, type + " first x");
                    assertEquals(.125f, movedFirst.y - first.y, .0001f, type + " first y");
                    assertTrue(OverheadSupportPreviewSource.goalPosition(instance, type.secondaryGoal()).distance(third) > .1f,
                            type + " primary slider must also carry the downstream secondary target");
                    assertTrue(skeleton.getAbsoluteTransforms().get(effector).getPosition().distance(solved) > .01f,
                            type + " primary slider must move IK effectors");
                    OverheadSupportPreviewSource.pose(instance, type, new float[8]);
                    var baseContact = OverheadSupportPreviewSource.goalPosition(instance, type.secondaryGoal());
                    var contactChain = type.chainCount() == 7 ? "h_arm2_tube4" : "h_arm_tube";
                    var contactEffector = model.getSkeleton().getIkRig().chain(contactChain).orElseThrow().effector();
                    var baseContactEffector = new Vector3f(skeleton.getAbsoluteTransforms().get(contactEffector).getPosition());
                    OverheadSupportPreviewSource.pose(instance, type, new float[]{0, 0, .1f, -.1f, 0, 0, 0, 0});
                    var movedContact = OverheadSupportPreviewSource.goalPosition(instance, type.secondaryGoal());
                    assertEquals(.1f, movedContact.x - baseContact.x, .0001f, type + " contact x");
                    assertEquals(-.1f, movedContact.y - baseContact.y, .0001f, type + " contact y");
                    assertTrue(skeleton.getAbsoluteTransforms().get(contactEffector).getPosition().distance(baseContactEffector) > .05f,
                            type + " contact slider must move IK effectors");
                    System.out.println("Support IK verification " + type + ": bind-to-solved=" + bindEffector.distance(solved)
                            + ", " + type.primaryGoal() + " delta=" + new Vector3f(movedFirst).sub(first)
                            + ", results=" + skeleton.ikResults());
                }
            }
        }
    }

    @Test
    void packagedSupportBoundsAndDefaultAnchorsAreReasonable() {
        for (var type : OverheadSupportType.singleArmTypes()) {
            var model = OverheadSupportPose.geometry(type);
            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
            for (var vertex : model.getVertices()) {
                var p = vertex.getPosition();
                assertTrue(Float.isFinite(p.x) && Float.isFinite(p.y) && Float.isFinite(p.z), type + " finite vertex");
                minX = Math.min(minX, p.x); minY = Math.min(minY, p.y); minZ = Math.min(minZ, p.z);
                maxX = Math.max(maxX, p.x); maxY = Math.max(maxY, p.y); maxZ = Math.max(maxZ, p.z);
            }
            assertTrue(minX < -1f && maxX > 0f && maxX <= 1f, type + " horizontal extent " + minX + ".." + maxX);
            assertTrue(minY > -1f && maxY > .5f && maxY < 3f, type + " vertical extent " + minY + ".." + maxY);
            assertTrue(minZ >= -1f && maxZ <= 1f, type + " thickness " + minZ + ".." + maxZ);
            try (var instance = ModelInstance.forSimulation(model, new Transform())) {
                OverheadSupportPose.pose(instance, type, OverheadSupportAdjustment.ZERO);
                for (var goal : new String[]{type.primaryGoal(), type.secondaryGoal()}) {
                    var local = OverheadSupportPose.goalPosition(instance, goal);
                    assertTrue(local.isFinite(), type + " " + goal + " finite");
                    assertTrue(Math.abs(local.x) < 4f && Math.abs(local.y) < 2f && Math.abs(local.z) < 1f,
                            type + " " + goal + " reasonable local anchor " + local);
                    var world = OverheadSupportPose.placement(0, OverheadSupportAdjustment.ZERO)
                            .transformPosition(new Vector3f(local));
                    assertTrue(world.isFinite() && Math.abs(world.x) < 6f && Math.abs(world.y) < 3f && Math.abs(world.z) < 4f,
                            type + " " + goal + " reasonable placed anchor " + world);
                }
            }
            System.out.println("Support bounds " + type + ": [" + minX + ", " + minY + ", " + minZ
                    + "] .. [" + maxX + ", " + maxY + ", " + maxZ + "]");
        }
    }

    @Test
    void placementHasZZeroHeadingAndAppliesTranslationOnce() {
        var values = new float[]{0, 0, 0, 0, .5f, -.25f, .75f, 0};
        var scaledX = OverheadSupportPose.MODEL_PIVOT_X
                + OverheadSupportPose.MODEL_SCALE * (1f - OverheadSupportPose.MODEL_PIVOT_X);
        var placed = OverheadSupportPreviewSource.placement(values).transformPosition(new Vector3f(1, 0, 0));
        // SOUTH-facing canonical root: Ry(-90) maps local (x, y, z) to world (-z, y, x).
        // The preset base X offset is part of the local X translation and rotates with heading.
        assertEquals(-.75f, placed.x, .0001f);
        assertEquals(-.25f, placed.y, .0001f);
        assertEquals(scaledX + .5f + OverheadSupportPose.MODEL_BASE_X_OFFSET, placed.z, .0001f);
        values[7] = 90;
        placed = OverheadSupportPreviewSource.placement(values).transformPosition(new Vector3f(1, 0, 0));
        assertEquals(scaledX + .5f + OverheadSupportPose.MODEL_BASE_X_OFFSET, placed.x, .0001f);
        assertEquals(-.25f, placed.y, .0001f);
        assertEquals(.75f, placed.z, .0001f);
        assertEquals(.15f, OverheadSupportPreviewSource.GOAL_SIZE, 0.000001f);
        assertEquals(2.4f, OverheadSupportPreviewSource.GOAL_SIZE * 16, .0001f);
    }

    @Test
    void supportSelectionAndCollisionStayUnitBlockForEveryEditAndHeading() {
        var pos = new net.minecraft.core.BlockPos(3, 64, -5);
        var expected = new net.minecraft.world.phys.AABB(0, 0, 0, 1, 1, 1);
        var edit = new OverheadSupportAdjustment(0, 0, 0, 0, .2f, -.1f, .3f, 37);
        for (var type : OverheadSupportType.singleArmTypes()) {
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
            assertEquals(.5 + OverheadSupportPose.MODEL_PIVOT_X + OverheadSupportPose.MODEL_BASE_X_OFFSET,
                    pivot.x, 1e-5f, type + " base pivot must not drift");
            assertEquals(0, pivot.y, 1e-5f);
            assertEquals(.5, pivot.z, 1e-5f);
        }
    }

    @Test
    void defaultPlacementShiftsWorldXBySharedBaseOffset() {
        var point = new Vector3f(.3f, .4f, -.2f);
        var previous = new Matrix4f().translation(.5f, 0, .5f).mul(OverheadSupportPose.modelScale())
                .transformPosition(new Vector3f(point));
        var placed = OverheadSupportPose.placement(0, OverheadSupportAdjustment.ZERO)
                .transformPosition(new Vector3f(point));
        assertEquals(OverheadSupportPose.MODEL_BASE_X_OFFSET, placed.x - previous.x, 1e-5f);
        assertEquals(0, placed.y - previous.y, 1e-5f);
        assertEquals(0, placed.z - previous.z, 1e-5f);
        assertEquals(.23f, OverheadSupportPose.MODEL_BASE_X_OFFSET, 1e-6f);
        var pos = new net.minecraft.core.BlockPos(4, 64, -7);
        for (var type : OverheadSupportType.singleArmTypes()) {
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                OverheadSupportPose.pose(instance, type, OverheadSupportAdjustment.ZERO);
                var goal = OverheadSupportPose.goalPosition(instance, type.primaryGoal());
                var anchor = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                        "overheadlinewirepoint").orElseThrow();
                var local = new Vector3f((float) (anchor.x - pos.getX()), (float) (anchor.y - pos.getY()),
                        (float) (anchor.z - pos.getZ()));
                var unshifted = new Matrix4f().translation(.5f, 0, .5f).mul(OverheadSupportPose.modelScale())
                        .transformPosition(new Vector3f(goal));
                assertEquals(.23f, local.x - unshifted.x, 2e-4, type + " anchor x");
                assertEquals(0, local.y - unshifted.y, 2e-4, type + " anchor y");
                assertEquals(0, local.z - unshifted.z, 2e-4, type + " anchor z");
            }
        }
    }

    @Test
    void previewRootAppliesSharedScaleAndGoalBoxesFollowAnchors() {
        assertEquals(.15f, OverheadSupportPreviewSource.GOAL_SIZE, 0.000001f);
        for (var type : OverheadSupportType.singleArmTypes()) {
            var values = new float[]{.1f, -.2f, .05f, -.05f, .3f, -.2f, .5f, 37};
            var adjustment = OverheadSupportAdjustment.of(values);
            var pos = new net.minecraft.core.BlockPos(12, 64, -9);
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                OverheadSupportPreviewSource.pose(instance, type, values);
                var goal1 = OverheadSupportPreviewSource.goalPosition(instance, type.primaryGoal());
                var goal3 = OverheadSupportPreviewSource.goalPosition(instance, type.secondaryGoal());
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
    void presetBaseXOffsetMatchesPreviewWorldAndAnchorsForEveryFacing() {
        var point = new Vector3f(.3f, .4f, -.2f);
        var pos = new net.minecraft.core.BlockPos(9, 64, -13);
        for (var type : OverheadSupportType.singleArmTypes()) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            for (float rotation : new float[]{0, 37, 90, -135}) {
                var zero = new OverheadSupportAdjustment(0, 0, 0, 0, 0, 0, 0, rotation);
                try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                    OverheadSupportPose.pose(instance, type, zero);
                    var goal = new Vector3f(OverheadSupportPose.goalPosition(instance, type.primaryGoal()));
                    for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH,
                            Direction.WEST, Direction.NORTH}) {
                        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
                        int heading = block.modelYaw(state);
                        var worldRoot = OverheadSupportPose.placement(heading, zero);
                        var worldPoint = worldRoot.transformPosition(new Vector3f(point));
                        try (var source = new OverheadSupportPreviewSource(type, state)) {
                            source.setValues(zero.values());
                            var previewPoint = source.previewPlacement().transformPosition(new Vector3f(point));
                            assertEquals(0, previewPoint.distance(new Vector3f(worldPoint).sub(.5f, 0, .5f)), 2e-4f,
                                    type + " " + facing + " rot " + rotation + " preview/world base X mismatch");
                        }
                        var placedGoal = worldRoot.transformPosition(new Vector3f(goal));
                        var anchor = OverheadSupportPose.anchor(type, zero, pos, heading,
                                "overheadlinewirepoint").orElseThrow();
                        assertEquals(placedGoal.x + pos.getX(), anchor.x, 2e-4);
                        assertEquals(placedGoal.y + pos.getY(), anchor.y, 2e-4);
                        assertEquals(placedGoal.z + pos.getZ(), anchor.z, 2e-4);
                    }
                }
            }
        }
    }

    @Test
    void concretePunchingPillarLayersMatchStackedStatesAndFixedPositions() {
        var layers = OverheadSupportPreviewSource.pillarLayers();
        var block = (OverheadPillarBlock) BuiltInRegistries.BLOCK.get(OverheadSupportPreviewSource.PILLAR_ID);
        assertEquals(2, layers.size(), "two blocks, one plain column layer each");
        assertEquals(OverheadSupportPreviewSource.PILLAR_BOUNDS,
                new cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds(-.5, 0, .5, .5, 2, 1.5));
        var expectedModel = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                "kuayue", "models/block/overhead_line/overhead_square_pillar_concrete_punching_middle.json");
        for (int i = 0; i < layers.size(); i++) {
            var layer = layers.get(i);
            assertEquals(i, layer.layer());
            assertEquals(Direction.EAST, layer.state().getValue(OverheadPillarBlock.FACING));
            assertEquals(OverheadPillarBlock.VerticalType.MIDDLE,
                    layer.state().getValue(OverheadPillarBlock.VERTICAL_TYPE));
            assertEquals(expectedModel, layer.model());
            assertEquals(block.modelFor(layer.state()), layer.model());
            assertEquals(1, block.modelsFor(layer.state()).size());
            var placed = new cn.kycraft.lattice.rendering.models.mc.scene.ModelBounds(0, 0, 0, 1, 1, 1)
                    .transform(layer.root());
            assertEquals(-.5, placed.minX(), 1e-5);
            assertEquals(.5, placed.maxX(), 1e-5);
            assertEquals(.5, placed.minZ(), 1e-5);
            assertEquals(1.5, placed.maxZ(), 1e-5);
            assertEquals(i, placed.minY(), 1e-5);
            assertEquals(i + 1, placed.maxY(), 1e-5);
        }
    }

    @Test
    void initialFramingCoversFixedPillarReferenceBlocks() {
        var support = new ModelBounds(-.5, 0, -.5, .5, 1, .5);
        var framing = OverheadSupportPreviewSource.initialFraming(support, OverheadSupportPreviewSource.PILLAR_BOUNDS);
        assertTrue(framing.minX() <= -.5);
        assertTrue(framing.maxX() >= .5);
        assertTrue(framing.minY() <= 0);
        assertTrue(framing.maxY() >= 2);
        assertTrue(framing.minZ() <= .5);
        assertTrue(framing.maxZ() >= 1.5);
    }

    private record ExpectedPillar(Direction facing, float centerX, float centerZ,
                                  float minX, float maxX, float minZ, float maxZ) {}

    private static ExpectedPillar expectedPillar(Direction supportFacing) {
        return switch (supportFacing) {
            // The pillar reference keeps the support's relative layout: SOUTH is the +Z canonical cell,
            // other headings turn the same cell around the support block center.
            case EAST -> new ExpectedPillar(Direction.NORTH, 1, 0, .5f, 1.5f, -.5f, .5f);
            case SOUTH -> new ExpectedPillar(Direction.EAST, 0, 1, -.5f, .5f, .5f, 1.5f);
            case WEST -> new ExpectedPillar(Direction.SOUTH, -1, 0, -1.5f, -.5f, -.5f, .5f);
            case NORTH -> new ExpectedPillar(Direction.WEST, 0, -1, -.5f, .5f, -1.5f, -.5f);
            default -> throw new IllegalArgumentException("Unexpected support facing " + supportFacing);
        };
    }

    @Test
    void concretePillarReferencesFollowSupportHeadingAcrossAllTypesAndFacings() {
        var expectedModel = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                "kuayue", "models/block/overhead_line/overhead_square_pillar_concrete_punching_middle.json");
        var supportBounds = new ModelBounds(-.5, 0, -.5, .5, 1, .5);
        for (var type : OverheadSupportType.singleArmTypes()) {
            var supportBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                var state = supportBlock.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
                int stateYaw = supportBlock.modelYaw(state);
                var expected = expectedPillar(facing);
                try (var source = new OverheadSupportPreviewSource(type, state)) {
                    var layers = source.pillars();
                    assertEquals(2, layers.size(), type + " " + facing + " two stacked cells");
                    for (int i = 0; i < layers.size(); i++) {
                        var layer = layers.get(i);
                        var label = type + " " + facing + " layer " + i;
                        assertEquals(i, layer.layer(), label);
                        assertEquals(expected.facing(), layer.state().getValue(OverheadPillarBlock.FACING),
                                label + " pillar block facing");
                        assertEquals(OverheadPillarBlock.VerticalType.MIDDLE,
                                layer.state().getValue(OverheadPillarBlock.VERTICAL_TYPE), label);
                        assertEquals(expectedModel, layer.model(), label);
                        var center = layer.root().transformPosition(new Vector3f(.5f, .5f, .5f));
                        assertEquals(0f, center.distance(new Vector3f(expected.centerX(), i + .5f,
                                expected.centerZ())), 1e-5f, label + " root center " + center);
                        var placed = new ModelBounds(0, 0, 0, 1, 1, 1).transform(layer.root());
                        assertEquals(expected.minX(), placed.minX(), 1e-5, label + " minX");
                        assertEquals(expected.maxX(), placed.maxX(), 1e-5, label + " maxX");
                        assertEquals(expected.minZ(), placed.minZ(), 1e-5, label + " minZ");
                        assertEquals(expected.maxZ(), placed.maxZ(), 1e-5, label + " maxZ");
                        assertEquals(i, placed.minY(), 1e-5, label + " minY");
                        assertEquals(i + 1, placed.maxY(), 1e-5, label + " maxY");
                    }
                    var bounds = source.pillarBounds();
                    assertEquals(expected.minX(), bounds.minX(), 1e-5, type + " " + facing + " bounds minX");
                    assertEquals(expected.maxX(), bounds.maxX(), 1e-5, type + " " + facing + " bounds maxX");
                    assertEquals(expected.minZ(), bounds.minZ(), 1e-5, type + " " + facing + " bounds minZ");
                    assertEquals(expected.maxZ(), bounds.maxZ(), 1e-5, type + " " + facing + " bounds maxZ");
                    assertEquals(0, bounds.minY(), 1e-5, type + " " + facing + " bounds minY");
                    assertEquals(2, bounds.maxY(), 1e-5, type + " " + facing + " bounds maxY");
                    assertEquals(bounds, OverheadSupportPreviewSource.pillarBoundsFor(stateYaw),
                            type + " " + facing + " per-yaw bounds");
                    var framing = OverheadSupportPreviewSource.initialFraming(supportBounds, bounds);
                    assertTrue(framing.minX() <= bounds.minX() + 1e-5, type + " " + facing + " framing minX");
                    assertTrue(framing.maxX() >= bounds.maxX() - 1e-5, type + " " + facing + " framing maxX");
                    assertTrue(framing.minY() <= bounds.minY() + 1e-5, type + " " + facing + " framing minY");
                    assertTrue(framing.maxY() >= bounds.maxY() - 1e-5, type + " " + facing + " framing maxY");
                    assertTrue(framing.minZ() <= bounds.minZ() + 1e-5, type + " " + facing + " framing minZ");
                    assertTrue(framing.maxZ() >= bounds.maxZ() - 1e-5, type + " " + facing + " framing maxZ");
                }
            }
        }
    }

    @Test
    void concretePillarRootsDoNotFollowSliderAdjustmentsOrScale() {
        for (var type : OverheadSupportType.singleArmTypes()) {
            var supportBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                var state = supportBlock.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, facing);
                try (var source = new OverheadSupportPreviewSource(type, state)) {
                    var before = source.pillars().stream()
                            .map(layer -> layer.root().transformPosition(new Vector3f(.5f, .5f, .5f)))
                            .toList();
                    source.setValues(new float[]{.4f, .25f, .1f, -.15f, .9f, -.9f, .9f, 135});
                    var after = source.pillars().stream()
                            .map(layer -> layer.root().transformPosition(new Vector3f(.5f, .5f, .5f)))
                            .toList();
                    assertEquals(before.size(), after.size());
                    for (int i = 0; i < before.size(); i++) {
                        assertEquals(0f, before.get(i).distance(after.get(i)), 0f,
                                type + " " + facing + " pillar " + i + " must stay fixed for edit controls");
                    }
                }
            }
        }
    }

    @Test
    void previewMeshBoundsAreCachedUntilGeometryReload() {
        var first = OverheadSupportPreviewSource.meshBounds(OverheadSupportType.A1);
        assertSame(first, OverheadSupportPreviewSource.meshBounds(OverheadSupportType.A1),
                "repeated snapshots must not rescan the static mesh");
        assertEquals(first.minX(), OverheadSupportPreviewSource.meshBounds(OverheadSupportType.A1).minX(), 0.0);
        OverheadSupportPose.invalidateGeometry();
        OverheadSupportPreviewSource.invalidateMeshBounds();
        var second = OverheadSupportPreviewSource.meshBounds(OverheadSupportType.A1);
        assertNotSame(first, second, "resource refresh recomputes cached framing bounds");
        assertEquals(first.minX(), second.minX(), 1e-6);
        assertEquals(first.maxY(), second.maxY(), 1e-6);
    }
}
