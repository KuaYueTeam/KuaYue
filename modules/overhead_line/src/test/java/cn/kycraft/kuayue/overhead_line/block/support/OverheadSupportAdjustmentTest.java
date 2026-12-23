package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportAdjustmentTest {
    @Test void blockAndWireLookupUseTheSharedPoseWithoutClientRendering() {
        var pos = new BlockPos(20,64,-30);
        for (var type : OverheadSupportType.values()) {
            var block = (cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock)
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : new net.minecraft.core.Direction[]{net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.SOUTH,
                    net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.NORTH}) {
                var state = block.defaultBlockState().setValue(
                        cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock.FACING, facing);
                var getter = new net.minecraft.world.level.BlockGetter() {
                    public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos ignored) { return null; }
                    public net.minecraft.world.level.block.state.BlockState getBlockState(BlockPos ignored) { return state; }
                    public net.minecraft.world.level.material.FluidState getFluidState(BlockPos ignored) { return net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState(); }
                    public int getHeight() { return 384; }
                    public int getMinBuildHeight() { return -64; }
                };
                var endpoint = new cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint(net.minecraft.world.level.Level.OVERWORLD,
                        pos, "overheadlinewirepoint", "contactwirepoint");
                var wire = cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.resolve(getter, state, endpoint,
                        cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE);
                assertNotNull(wire);
                boolean bType = type == OverheadSupportType.B1 || type == OverheadSupportType.B2;
                assertEquals(bType, wire.contactOnly());
                var arm = block.resolveBoneAnchor(getter,pos,state,type.primaryGoal()).orElseThrow();
                assertNotEquals(arm, wire.contact());
                assertEquals(bType ? wire.contact() : arm, wire.primary());
                assertEquals(block.resolveBoneAnchor(getter,pos,state,"electronicwire").orElseThrow(), wire.contact());
                var edit = new OverheadSupportAdjustment(.1f,.1f,.05f,-.05f,.3f,-.2f,.5f,37);
                assertEquals(OverheadSupportPose.anchor(type,edit,pos,block.modelYaw(state),type.secondaryGoal()),
                        block.resolveEditedAnchor(pos,state,"contactwirepoint",edit));
            }
        }
    }
    @Test void specificationsAndUntrustedParameters() {
        float[] a1Min = {-.4f,-.1f,-.2f,-.1f,-1,-1,-1,-180};
        float[] a1Max = {.3f,.5f,.1f,.1f,1,1,1,180};
        for (int i = 0; i < 8; i++) {
            assertEquals(a1Min[i], OverheadSupportType.A1.min(i));
            assertEquals(a1Max[i], OverheadSupportType.A1.max(i));
        }
        assertNotEquals(OverheadSupportType.A1.max(1), OverheadSupportType.A2.max(1));
        assertEquals(7, OverheadSupportType.A1.chainCount());
        assertEquals(7, OverheadSupportType.A2.chainCount());
        assertEquals(5, OverheadSupportType.B1.chainCount());
        assertEquals(5, OverheadSupportType.B2.chainCount());
        assertEquals("kuayue:overhead_line_support_b", OverheadSupportType.B1.blockId().toString());
        assertEquals("kuayue:overhead_line_support_b2", OverheadSupportType.B2.blockId().toString());
        assertEquals("kuayue:models/block/overhead_line/overhead_line_support_b1.bbmodel",
                OverheadSupportType.B1.model().toString());
        assertEquals("kuayue:models/block/overhead_line/overhead_line_support_b2.bbmodel",
                OverheadSupportType.B2.model().toString());
        for (var type : new OverheadSupportType[]{OverheadSupportType.B1, OverheadSupportType.B2}) {
            assertEquals(-.08f, type.min(2), "b/b2 contact x min");
            assertEquals(.15f, type.max(2), "b/b2 contact x max");
            assertEquals(-.15f, type.min(3), "b/b2 contact y min");
            assertEquals(.15f, type.max(3), "b/b2 contact y max");
            assertEquals(-.4f, type.min(0));
            assertEquals(.4f, type.max(0));
            assertEquals(-.4f, type.min(1));
            assertEquals(.4f, type.max(1));
            var contactLow = new float[]{0, 0, -.08f, -.15f, 0, 0, 0, 0};
            var contactHigh = new float[]{0, 0, .15f, .15f, 0, 0, 0, 0};
            var contactTooLow = new float[]{0, 0, -.09f, 0, 0, 0, 0, 0};
            var contactTooHigh = new float[]{0, 0, .16f, 0, 0, 0, 0, 0};
            assertTrue(type.accepts(type.blockId(), OverheadSupportAdjustment.of(contactLow)));
            assertTrue(type.accepts(type.blockId(), OverheadSupportAdjustment.of(contactHigh)));
            assertFalse(type.accepts(type.blockId(), OverheadSupportAdjustment.of(contactTooLow)));
            assertFalse(type.accepts(type.blockId(), OverheadSupportAdjustment.of(contactTooHigh)));
        }
        for (var type : OverheadSupportType.values())
            assertFalse(type.name().equals("C1") || type.name().equals("C2"), "no C1/C2 support types remain");
        assertEquals("goal1", OverheadSupportType.A1.primaryGoal());
        assertEquals("goal3", OverheadSupportType.A1.secondaryGoal());
        assertEquals("goal_arm", OverheadSupportType.B1.primaryGoal());
        assertEquals("goal", OverheadSupportType.B1.secondaryGoal());
        assertEquals("messenger_x", OverheadSupportType.A1.captionKey(0));
        assertEquals("messenger_y", OverheadSupportType.A2.captionKey(1));
        assertEquals("control_x", OverheadSupportType.B1.captionKey(0));
        assertEquals("control_y", OverheadSupportType.B1.captionKey(1));
        assertEquals("contact_x", OverheadSupportType.B1.captionKey(2));
        assertEquals("contact_y", OverheadSupportType.B2.captionKey(3));
        assertEquals("offset_z", OverheadSupportType.B1.captionKey(6));
        assertEquals("rotation_y", OverheadSupportType.B2.captionKey(7));
        for (var type : OverheadSupportType.values()) {
            assertEquals("messenger_x", type.key(0));
            assertEquals("contact_y", type.key(3));
        }
        for (var type : OverheadSupportType.values()) {
            assertTrue(type.accepts(type.blockId(), OverheadSupportAdjustment.ZERO));
            assertFalse(type.accepts(type == OverheadSupportType.A1 ? OverheadSupportType.A2.blockId() : OverheadSupportType.A1.blockId(), OverheadSupportAdjustment.ZERO));
            for (int i = 0; i < 8; i++) for (float invalid : new float[]{Float.NaN, Float.POSITIVE_INFINITY, type.max(i)+.01f, type.min(i)-.01f}) {
                var values = new float[8]; values[i] = invalid;
                assertFalse(type.accepts(type.blockId(), OverheadSupportAdjustment.of(values)));
            }
        }
    }
    @Test void nbtRoundTripAndOldOrCorruptSaves() {
        var value = new OverheadSupportAdjustment(.1f,.2f,-.05f,.05f,.25f,-.5f,.75f,90);
        for (var type : OverheadSupportType.values()) {
            assertEquals(value, OverheadSupportAdjustment.load(value.save(), type));
            assertEquals(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.load(new CompoundTag(), type));
            var corrupt = value.save(); corrupt.putFloat("messenger_x", Float.NaN);
            assertEquals(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.load(corrupt, type));
            corrupt.putFloat("messenger_x", 100);
            assertEquals(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.load(corrupt, type));
            corrupt.putString("messenger_x", "bad");
            assertEquals(OverheadSupportAdjustment.ZERO, OverheadSupportAdjustment.load(corrupt, type));
        }
    }
    @Test void allAssetsSolveExpectedChainsByDefault() {
        for (var type : OverheadSupportType.values()) try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
            assertTrue(instance.getModel().getVertices().length > 0);
            assertEquals(type.chainCount(), instance.getModel().getSkeleton().getIkRig().chains().size());
            OverheadSupportPose.pose(instance, type, OverheadSupportAdjustment.ZERO);
            assertEquals(type.chainCount(), instance.getSkeletonInstance().ikResults().size());
            for (var result : instance.getSkeletonInstance().ikResults().values()) {
                assertEquals(IkSolveStatus.SATISFIED, result.status(), type + " " + result);
                assertTrue(result.diagnostics().isEmpty(), type + " " + result);
            }
            System.out.println(type + " default goals: " + OverheadSupportPose.goalPosition(instance, type.primaryGoal())
                    + " / " + OverheadSupportPose.goalPosition(instance, type.secondaryGoal()));
        }
    }
    @Test void typeBoundariesStayFiniteAndContactUsesCurrentUpstreamFrame() {
        for (var type : OverheadSupportType.values()) {
            try (var reused = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
            for (int mask = 0; mask < 16; mask++) {
                var values = new float[8];
                for (int i = 0; i < 4; i++) values[i] = (mask & (1 << i)) == 0 ? type.min(i) : type.max(i);
                try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                    OverheadSupportPose.pose(instance, type, OverheadSupportAdjustment.of(values));
                    OverheadSupportPose.pose(reused, type, OverheadSupportAdjustment.of(values));
                    assertTrue(OverheadSupportPose.goalPosition(reused, type.secondaryGoal()).distance(OverheadSupportPose.goalPosition(instance, type.secondaryGoal())) < 2e-4, type + " path dependent mask " + mask);
                    assertTrue(OverheadSupportPose.goalPosition(reused, type.primaryGoal()).distance(OverheadSupportPose.goalPosition(instance, type.primaryGoal())) < 2e-4, type + " primary path dependent mask " + mask);
                    assertTrue(OverheadSupportPose.goalPosition(instance, type.primaryGoal()).isFinite());
                    assertTrue(OverheadSupportPose.goalPosition(instance, type.secondaryGoal()).isFinite());
                    System.out.println(type + " corner " + mask + " " + instance.getSkeletonInstance().ikResults());
                    for (var result : instance.getSkeletonInstance().ikResults().values()) assertNotEquals(IkSolveStatus.BACKEND_ERROR, result.status());
                }
            }
            }
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                var upstream = new OverheadSupportAdjustment(.1f,.1f,0,0,0,0,0,0);
                OverheadSupportPose.pose(instance, type, upstream);
                var base = OverheadSupportPose.goalPosition(instance, type.secondaryGoal());
                var edit = new OverheadSupportAdjustment(.1f,.1f,.05f,-.05f,0,0,0,0);
                OverheadSupportPose.pose(instance, type, edit);
                var contact = OverheadSupportPose.goalPosition(instance, type.secondaryGoal());
                assertEquals(.05f, contact.x-base.x, 2e-4);
                assertEquals(-.05f, contact.y-base.y, 2e-4);
            }
        }
    }
    @Test void anchorAliasesFollowTypeTargets() {
        var pos = new BlockPos(8, 64, -4);
        for (var type : OverheadSupportType.values()) {
            var primary = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                    "overheadlinewirepoint").orElseThrow();
            var secondary = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                    "contactwirepoint").orElseThrow();
            assertEquals(primary, OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                    type.primaryGoal()).orElseThrow(), type + " primary bone alias");
            assertEquals(secondary, OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                    type.secondaryGoal()).orElseThrow(), type + " secondary bone alias");
            assertEquals(secondary, OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                    "electronicwire").orElseThrow());
            assertEquals(secondary, OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                    "electronicwire1").orElseThrow());
            assertTrue(OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                    "not_a_real_bone").isEmpty());
            if (type == OverheadSupportType.B1 || type == OverheadSupportType.B2) {
                assertEquals(primary, OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                        "arm_goal").orElseThrow(), type + " target id alias");
                assertTrue(OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                        "goal1").isEmpty(), type + " must not accept A primary bone");
                assertTrue(OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                        "goal3").isEmpty(), type + " must not accept A secondary bone");
            }
        }
    }

    @Test void wireAliasesMatchRenderedIkAfterHeadingTranslationAndYaw() {
        var pos = new BlockPos(30000000, 72, -30000000);
        var edit = new OverheadSupportAdjustment(.1f,.15f,.05f,-.05f,.3f,-.2f,.5f,37);
        for (var type : OverheadSupportType.values()) for (int heading : new int[]{0,90,180,270}) {
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                OverheadSupportPose.pose(instance, type, edit);
                var root = OverheadSupportPose.placement(heading, edit);
                var localMessenger = root.transformPosition(OverheadSupportPose.goalPosition(instance, type.primaryGoal()));
                var localContact = root.transformPosition(OverheadSupportPose.goalPosition(instance, type.secondaryGoal()));
                OverheadSupportPose.freeze(instance);
                // The actual renderer places the root after local IK and evaluates again.
                instance.getSkeletonInstance().transformRoot(new Transform().set(root));
                for (int frame = 0; frame < 40; frame++) { instance.updateImmediate(); instance.sample(1); }
                assertTrue(localMessenger.distance(OverheadSupportPose.goalPosition(instance, type.primaryGoal())) < 2e-4);
                assertTrue(localContact.distance(OverheadSupportPose.goalPosition(instance, type.secondaryGoal())) < 2e-4);
                for (var bone : new String[]{"overheadlinewirepoint","contactwirepoint","electronicwire"}) {
                    var actual = OverheadSupportPose.anchor(type, edit, pos, heading, bone).orElseThrow();
                    var expected = bone.equals("overheadlinewirepoint") ? localMessenger : localContact;
                    assertEquals((double) pos.getX()+expected.x, actual.x, 2e-4);
                    assertEquals((double) pos.getY()+expected.y, actual.y, 2e-4);
                    assertEquals((double) pos.getZ()+expected.z, actual.z, 2e-4);
                }
            }
        }
        var south = OverheadSupportPose.placement(90, OverheadSupportAdjustment.ZERO).transformDirection(new Vector3f(1,0,0));
        assertEquals(OverheadSupportPose.MODEL_SCALE, south.z, 1e-5);
    }

    @Test void slidersStayModelLocalAndWorldAnchorsFollowSharedScale() {
        var pos = new BlockPos(7, 72, -11);
        for (var type : OverheadSupportType.values()) {
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                OverheadSupportPose.pose(instance, type, OverheadSupportAdjustment.ZERO);
                var baseGoal1 = OverheadSupportPose.goalPosition(instance, type.primaryGoal());
                var baseGoal3 = OverheadSupportPose.goalPosition(instance, type.secondaryGoal());
                var baseAnchor = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                        "overheadlinewirepoint").orElseThrow();
                var baseWorld = OverheadSupportPose.placement(0, OverheadSupportAdjustment.ZERO)
                        .transformPosition(new Vector3f(baseGoal1));
                assertEquals(baseWorld.x, baseAnchor.x - pos.getX(), 2e-4, type + " default goal1 root mismatch");
                assertEquals(baseWorld.y, baseAnchor.y - pos.getY(), 2e-4);
                assertEquals(baseWorld.z, baseAnchor.z - pos.getZ(), 2e-4);
                var baseContactAnchor = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, 0,
                        "contactwirepoint").orElseThrow();
                var baseContactWorld = OverheadSupportPose.placement(0, OverheadSupportAdjustment.ZERO)
                        .transformPosition(new Vector3f(baseGoal3));
                assertEquals(baseContactWorld.x, baseContactAnchor.x - pos.getX(), 2e-4);
                assertEquals(baseContactWorld.y, baseContactAnchor.y - pos.getY(), 2e-4);
                assertEquals(baseContactWorld.z, baseContactAnchor.z - pos.getZ(), 2e-4);

                for (int heading : new int[]{0, 90, 180, 270}) {
                    var messengerEdit = new OverheadSupportAdjustment(.1f, .05f, 0, 0, 0, 0, 0, 0);
                    OverheadSupportPose.pose(instance, type, messengerEdit);
                    var local = OverheadSupportPose.goalPosition(instance, type.primaryGoal()).sub(baseGoal1);
                    assertEquals(.1f, local.x, 2e-4);
                    assertEquals(.05f, local.y, 2e-4);
                    var axisX = OverheadSupportPose.placement(heading, OverheadSupportAdjustment.ZERO)
                            .transformDirection(new Vector3f(1, 0, 0));
                    var axisY = OverheadSupportPose.placement(heading, OverheadSupportAdjustment.ZERO)
                            .transformDirection(new Vector3f(0, 1, 0));
                    var anchor = OverheadSupportPose.anchor(type, messengerEdit, pos, heading,
                            "overheadlinewirepoint").orElseThrow();
                    var baseHeading = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, heading,
                            "overheadlinewirepoint").orElseThrow();
                    assertEquals(axisX.x * .1f + axisY.x * .05f, anchor.x - baseHeading.x, 2e-4, type + " x " + heading);
                    assertEquals(axisX.y * .1f + axisY.y * .05f, anchor.y - baseHeading.y, 2e-4, type + " y " + heading);
                    assertEquals(axisX.z * .1f + axisY.z * .05f, anchor.z - baseHeading.z, 2e-4, type + " z " + heading);
                    assertEquals(.1f * OverheadSupportPose.MODEL_SCALE,
                            Math.hypot(anchor.x - baseHeading.x, anchor.z - baseHeading.z), 2e-4);
                    assertEquals(.05f * OverheadSupportPose.MODEL_SCALE, anchor.y - baseHeading.y, 2e-4);

                    var contactEdit = new OverheadSupportAdjustment(0, 0, .1f, -.05f, 0, 0, 0, 0);
                    OverheadSupportPose.pose(instance, type, contactEdit);
                    var contactLocal = OverheadSupportPose.goalPosition(instance, type.secondaryGoal()).sub(baseGoal3);
                    assertEquals(.1f, contactLocal.x, 3e-4);
                    assertEquals(-.05f, contactLocal.y, 3e-4);
                    var contactAnchor = OverheadSupportPose.anchor(type, contactEdit, pos, heading,
                            "contactwirepoint").orElseThrow();
                    var baseContactHeading = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, heading,
                            "contactwirepoint").orElseThrow();
                    assertEquals(axisX.x * .1f - axisY.x * .05f, contactAnchor.x - baseContactHeading.x, 3e-4);
                    assertEquals(axisX.y * .1f - axisY.y * .05f, contactAnchor.y - baseContactHeading.y, 3e-4);
                    assertEquals(axisX.z * .1f - axisY.z * .05f, contactAnchor.z - baseContactHeading.z, 3e-4);
                    assertEquals(.1f * OverheadSupportPose.MODEL_SCALE, Math.hypot(contactAnchor.x - baseContactHeading.x,
                            contactAnchor.z - baseContactHeading.z), 3e-4);
                    assertEquals(-.05f * OverheadSupportPose.MODEL_SCALE, contactAnchor.y - baseContactHeading.y, 3e-4);
                }
            }
        }
    }

    @Test void externalOffsetStaysOneToOneOutsideSharedModelScale() {
        var pos = new BlockPos(17, 64, -23);
        var point = new Vector3f(.3f, .4f, -.2f);
        var offset = new OverheadSupportAdjustment(0, 0, 0, 0, .5f, -.25f, .75f, 0);
        var pivot = new Vector3f(OverheadSupportPose.MODEL_PIVOT_X, OverheadSupportPose.MODEL_PIVOT_Y,
                OverheadSupportPose.MODEL_PIVOT_Z);
        var scaledPoint = OverheadSupportPose.modelScale().transformPosition(new Vector3f(point));
        assertEquals(pivot.x + OverheadSupportPose.MODEL_SCALE * (point.x - pivot.x), scaledPoint.x, 1e-6f);
        assertEquals(pivot.y + OverheadSupportPose.MODEL_SCALE * (point.y - pivot.y), scaledPoint.y, 1e-6f);
        assertEquals(pivot.z + OverheadSupportPose.MODEL_SCALE * (point.z - pivot.z), scaledPoint.z, 1e-6f);
        for (var type : OverheadSupportType.values()) {
            for (int heading : new int[]{0, 90, 180, 270}) {
                var expected = expectedLocalOffset(heading, offset.offsetX(), offset.offsetY(), offset.offsetZ());
                var from = OverheadSupportPose.placement(heading, OverheadSupportAdjustment.ZERO)
                        .transformPosition(new Vector3f(point));
                var to = OverheadSupportPose.placement(heading, offset).transformPosition(new Vector3f(point));
                assertEquals(expected.x, to.x - from.x, 2e-4f, type + " point offset x " + heading);
                assertEquals(expected.y, to.y - from.y, 2e-4f, type + " point offset y " + heading);
                assertEquals(expected.z, to.z - from.z, 2e-4f, type + " point offset z " + heading);
                for (var bone : new String[]{"overheadlinewirepoint", "contactwirepoint", "electronicwire"}) {
                    var base = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, heading, bone).orElseThrow();
                    var moved = OverheadSupportPose.anchor(type, offset, pos, heading, bone).orElseThrow();
                    assertEquals(expected.x, moved.x - base.x, 2e-4, type + " " + bone + " " + heading);
                    assertEquals(expected.y, moved.y - base.y, 2e-4);
                    assertEquals(expected.z, moved.z - base.z, 2e-4);
                }
            }
        }
    }

    /** World displacement of a local offset after Ry(-headingDegrees). */
    private static Vector3f expectedLocalOffset(float headingDegrees, float x, float y, float z) {
        double radians = Math.toRadians(-headingDegrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        return new Vector3f((float) (cos * x + sin * z), y, (float) (-sin * x + cos * z));
    }

    @Test void offsetsFollowFacingAndOverallRotationInTheLocalFrame() {
        var blockFaces = new net.minecraft.core.Direction[]{
                net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.SOUTH,
                net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.NORTH};
        var point = new Vector3f(.3f, .4f, -.2f);
        var zDirections = new java.util.ArrayList<Vector3f>();
        for (var type : OverheadSupportType.values()) {
            var block = (cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock)
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(type.blockId());
            for (var facing : blockFaces) {
                var state = block.defaultBlockState().setValue(
                        cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock.FACING, facing);
                int heading = block.modelYaw(state);
                for (float rotation : new float[]{0, 37, 90, -135}) {
                    for (int control : new int[]{4, 5, 6}) {
                        var local = new Vector3f(control == 4 ? .25f : 0, control == 5 ? .25f : 0,
                                control == 6 ? .25f : 0);
                        var zero = new OverheadSupportAdjustment(0, 0, 0, 0, 0, 0, 0, rotation);
                        var edit = new OverheadSupportAdjustment(0, 0, 0, 0, local.x, local.y, local.z, rotation);
                        var baseRoot = OverheadSupportPose.placement(heading, zero);
                        var editRoot = OverheadSupportPose.placement(heading, edit);
                        var basePoint = baseRoot.transformPosition(new Vector3f(point));
                        var worldDelta = editRoot.transformPosition(new Vector3f(point)).sub(basePoint);
                        var expected = expectedLocalOffset(heading - rotation, local.x, local.y, local.z);
                        assertEquals(0, worldDelta.distance(expected), 2e-4f,
                                type + " " + facing + " heading " + heading + " rot " + rotation
                                        + " control " + control + " delta " + worldDelta);
                        // Undoing the heading/overall rotation returns the same local offset for every facing.
                        var localDelta = new Matrix4f().rotationY((float) Math.toRadians(heading - rotation))
                                .transformDirection(new Vector3f(worldDelta));
                        assertEquals(0, localDelta.distance(local), 2e-4f,
                                type + " " + facing + " heading " + heading + " rot " + rotation
                                        + " local control " + control);
                        if (rotation == 0 && control == 6) {
                            var dir = new Vector3f(worldDelta).normalize();
                            var modelAxis = new Matrix4f(baseRoot).transformDirection(new Vector3f(0, 0, 1)).normalize();
                            assertEquals(0, dir.distance(modelAxis), 2e-4f,
                                    type + " " + facing + " offset Z must follow the model axis");
                            if (type == OverheadSupportType.A1) zDirections.add(dir);
                        }
                    }
                }
            }
        }
        // The same local +Z offset points in four distinct world directions across cardinals.
        assertEquals(4, zDirections.size());
        for (int facing = 0; facing < zDirections.size(); facing++) {
            for (int other = facing + 1; other < zDirections.size(); other++) {
                assertTrue(zDirections.get(facing).distance(zDirections.get(other)) > .5f,
                        "offset Z must rotate with facing: " + zDirections);
            }
        }
    }

    @Test void presetBaseXOffsetFollowsFacingAndStacksWithLocalOffsets() {
        var blockFaces = new net.minecraft.core.Direction[]{
                net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.SOUTH,
                net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.NORTH};
        var point = new Vector3f(.3f, .4f, -.2f);
        for (var type : OverheadSupportType.values()) {
            var block = (cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock)
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(type.blockId());
            var baseDirections = new java.util.ArrayList<Vector3f>();
            for (var facing : blockFaces) {
                var state = block.defaultBlockState().setValue(
                        cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock.FACING, facing);
                int heading = block.modelYaw(state);
                for (float rotation : new float[]{0, 37, 90, -135}) {
                    var zero = new OverheadSupportAdjustment(0, 0, 0, 0, 0, 0, 0, rotation);
                    // Removing the preset through the local offsetX keeps every other term identical.
                    var cancel = new OverheadSupportAdjustment(0, 0, 0, 0,
                            -OverheadSupportPose.MODEL_BASE_X_OFFSET, 0, 0, rotation);
                    var baseRoot = OverheadSupportPose.placement(heading, zero);
                    var placedZero = baseRoot.transformPosition(new Vector3f(point));
                    var placedCancel = OverheadSupportPose.placement(heading, cancel)
                            .transformPosition(new Vector3f(point));
                    var baseDelta = new Vector3f(placedZero).sub(placedCancel);
                    var expectedBase = expectedLocalOffset(heading - rotation,
                            OverheadSupportPose.MODEL_BASE_X_OFFSET, 0, 0);
                    assertEquals(0, baseDelta.distance(expectedBase), 2e-4f,
                            type + " " + facing + " heading " + heading + " rot " + rotation
                                    + " base X delta " + baseDelta);
                    var modelAxis = baseRoot.transformDirection(new Vector3f(1, 0, 0)).normalize();
                    assertEquals(0, new Vector3f(baseDelta).normalize().distance(modelAxis), 2e-4f,
                            type + " " + facing + " rot " + rotation + " base X must follow the model +X axis");
                    var edit = new OverheadSupportAdjustment(0, 0, 0, 0, .2f, -.1f, .25f, rotation);
                    var placedEdit = OverheadSupportPose.placement(heading, edit).transformPosition(new Vector3f(point));
                    var expectedEdit = expectedLocalOffset(heading - rotation, .2f, -.1f, .25f);
                    assertEquals(0, new Vector3f(placedEdit).sub(placedZero).distance(expectedEdit), 2e-4f,
                            type + " " + facing + " heading " + heading + " rot " + rotation
                                    + " offsets must stack with the base X offset in the local frame");
                    if (rotation == 0) baseDirections.add(new Vector3f(baseDelta).normalize());
                }
            }
            // The preset base X offset points in four distinct world directions across cardinals.
            assertEquals(4, baseDirections.size());
            for (int facing = 0; facing < baseDirections.size(); facing++) {
                for (int other = facing + 1; other < baseDirections.size(); other++) {
                    assertTrue(baseDirections.get(facing).distance(baseDirections.get(other)) > .5f,
                            type + " base X offset must rotate with facing: " + baseDirections);
                }
            }
        }
    }
}
