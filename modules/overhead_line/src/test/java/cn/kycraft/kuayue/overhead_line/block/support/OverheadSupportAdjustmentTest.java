package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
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
                assertEquals(block.resolveBoneAnchor(getter,pos,state,"overheadlinewirepoint").orElseThrow(), wire.primary());
                assertEquals(block.resolveBoneAnchor(getter,pos,state,"electronicwire").orElseThrow(), wire.contact());
                var edit = new OverheadSupportAdjustment(.1f,.1f,.05f,-.05f,.3f,-.2f,.5f,37);
                assertEquals(OverheadSupportPose.anchor(type,edit,pos,block.modelYaw(state),"goal3"),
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
        var value = new OverheadSupportAdjustment(.1f,.2f,-.1f,.05f,.25f,-.5f,.75f,90);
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
    @Test void bothAssetsSolveAllSevenChainsByDefault() {
        for (var type : OverheadSupportType.values()) try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
            assertTrue(instance.getModel().getVertices().length > 0);
            OverheadSupportPose.pose(instance, OverheadSupportAdjustment.ZERO);
            assertEquals(7, instance.getSkeletonInstance().ikResults().size());
            for (var result : instance.getSkeletonInstance().ikResults().values()) {
                assertEquals(IkSolveStatus.SATISFIED, result.status(), type + " " + result);
                assertTrue(result.diagnostics().isEmpty(), type + " " + result);
            }
            System.out.println(type + " default goals: " + OverheadSupportPose.goalPosition(instance, "goal1")
                    + " / " + OverheadSupportPose.goalPosition(instance, "goal3"));
        }
    }
    @Test void typeBoundariesStayFiniteAndContactUsesCurrentUpstreamFrame() {
        for (var type : OverheadSupportType.values()) {
            try (var reused = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
            for (int mask = 0; mask < 16; mask++) {
                var values = new float[8];
                for (int i = 0; i < 4; i++) values[i] = (mask & (1 << i)) == 0 ? type.min(i) : type.max(i);
                try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                    OverheadSupportPose.pose(instance, OverheadSupportAdjustment.of(values));
                    OverheadSupportPose.pose(reused, OverheadSupportAdjustment.of(values));
                    assertTrue(OverheadSupportPose.goalPosition(reused, "goal3").distance(OverheadSupportPose.goalPosition(instance, "goal3")) < 2e-4, type + " path dependent mask " + mask);
                    assertTrue(OverheadSupportPose.goalPosition(instance, "goal1").isFinite());
                    assertTrue(OverheadSupportPose.goalPosition(instance, "goal3").isFinite());
                    System.out.println(type + " corner " + mask + " " + instance.getSkeletonInstance().ikResults());
                    for (var result : instance.getSkeletonInstance().ikResults().values()) assertNotEquals(IkSolveStatus.BACKEND_ERROR, result.status());
                }
            }
            }
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                var upstream = new OverheadSupportAdjustment(.1f,.1f,0,0,0,0,0,0);
                OverheadSupportPose.pose(instance, upstream);
                var base = OverheadSupportPose.goalPosition(instance, "goal3");
                var edit = new OverheadSupportAdjustment(.1f,.1f,.05f,-.05f,0,0,0,0);
                OverheadSupportPose.pose(instance, edit);
                var contact = OverheadSupportPose.goalPosition(instance, "goal3");
                assertEquals(.05f, contact.x-base.x, 2e-4);
                assertEquals(-.05f, contact.y-base.y, 2e-4);
            }
        }
    }
    @Test void wireAliasesMatchRenderedIkAfterHeadingTranslationAndYaw() {
        var pos = new BlockPos(30000000, 72, -30000000);
        var edit = new OverheadSupportAdjustment(.1f,.15f,.05f,-.05f,.3f,-.2f,.5f,37);
        for (var type : OverheadSupportType.values()) for (int heading : new int[]{0,90,180,270}) {
            try (var instance = ModelInstance.forSimulation(OverheadSupportPose.geometry(type), new Transform())) {
                OverheadSupportPose.pose(instance, edit);
                var root = OverheadSupportPose.placement(heading, edit);
                var localMessenger = root.transformPosition(OverheadSupportPose.goalPosition(instance, "goal1"));
                var localContact = root.transformPosition(OverheadSupportPose.goalPosition(instance, "goal3"));
                OverheadSupportPose.freeze(instance);
                // The actual renderer places the root after local IK and evaluates again.
                instance.getSkeletonInstance().transformRoot(new Transform().set(root));
                for (int frame = 0; frame < 40; frame++) { instance.updateImmediate(); instance.sample(1); }
                assertTrue(localMessenger.distance(OverheadSupportPose.goalPosition(instance, "goal1")) < 2e-4);
                assertTrue(localContact.distance(OverheadSupportPose.goalPosition(instance, "goal3")) < 2e-4);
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
                OverheadSupportPose.pose(instance, OverheadSupportAdjustment.ZERO);
                var baseGoal1 = OverheadSupportPose.goalPosition(instance, "goal1");
                var baseGoal3 = OverheadSupportPose.goalPosition(instance, "goal3");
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
                    OverheadSupportPose.pose(instance, messengerEdit);
                    var local = OverheadSupportPose.goalPosition(instance, "goal1").sub(baseGoal1);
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
                    OverheadSupportPose.pose(instance, contactEdit);
                    var contactLocal = OverheadSupportPose.goalPosition(instance, "goal3").sub(baseGoal3);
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
                var from = OverheadSupportPose.placement(heading, OverheadSupportAdjustment.ZERO)
                        .transformPosition(new Vector3f(point));
                var to = OverheadSupportPose.placement(heading, offset).transformPosition(new Vector3f(point));
                assertEquals(.5f, to.x - from.x, 2e-4f, type + " point offset x");
                assertEquals(-.25f, to.y - from.y, 2e-4f, type + " point offset y");
                assertEquals(.75f, to.z - from.z, 2e-4f, type + " point offset z");
                for (var bone : new String[]{"overheadlinewirepoint", "contactwirepoint", "electronicwire"}) {
                    var base = OverheadSupportPose.anchor(type, OverheadSupportAdjustment.ZERO, pos, heading, bone).orElseThrow();
                    var moved = OverheadSupportPose.anchor(type, offset, pos, heading, bone).orElseThrow();
                    assertEquals(.5, moved.x - base.x, 2e-4, type + " " + bone + " " + heading);
                    assertEquals(-.25, moved.y - base.y, 2e-4);
                    assertEquals(.75, moved.z - base.z, 2e-4);
                }
            }
        }
    }
}
